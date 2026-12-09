"""Convert Pydantic models into Gemini-compatible response schemas.

The SDK's own converter expects a raw JSON-schema ``dict`` and mutates it in
place, so the Pydantic JSON schema is deep-copied before processing. Any
construct the Gemini schema dialect cannot express (unions, ``allOf`` chains,
``format: date-time``) raises :class:`UnsupportedSchemaError` instead of being
silently dropped.
"""

from __future__ import annotations

import copy
import json
from typing import Any

from google.genai import _transformers, types
from pydantic import BaseModel

_UNSUPPORTED_KEYWORDS = (
    "oneOf",
    "anyOf",
    "allOf",
    "not",
    "patternProperties",
    "if",
    "then",
    "else",
    "dependentSchemas",
    "unevaluatedProperties",
    "prefixItems",
)
_UNSUPPORTED_FORMATS = {"date-time", "time", "duration", "uri", "email", "uuid", "byte"}


class UnsupportedSchemaError(ValueError):
    """The Pydantic model cannot be expressed as a Gemini response schema."""


def pydantic_to_gemini_schema(model: type[BaseModel], api_client: Any) -> dict[str, Any]:
    """Return a Gemini ``response_schema`` dict for ``model``."""
    raw = copy.deepcopy(model.model_json_schema())
    _assert_supported(raw, path=model.__name__)
    _transformers.process_schema(raw, api_client)
    return raw


def schema_fingerprint(schema: dict[str, Any]) -> str:
    """Stable identifier for a schema, useful for logs and caching later."""
    return json.dumps(schema, sort_keys=True, separators=(",", ":"))


def _assert_supported(node: Any, *, path: str) -> None:
    if isinstance(node, list):
        for index, item in enumerate(node):
            _assert_supported(item, path=f"{path}[{index}]")
        return
    if not isinstance(node, dict):
        return

    for keyword in _UNSUPPORTED_KEYWORDS:
        if keyword in node:
            raise UnsupportedSchemaError(
                f"{path}: '{keyword}' is not supported by the Gemini response schema."
            )
    node_format = node.get("format")
    if isinstance(node_format, str) and node_format in _UNSUPPORTED_FORMATS:
        raise UnsupportedSchemaError(
            f"{path}: format '{node_format}' is not supported; use a string with a "
            "description (for example ISO-8601) instead."
        )

    properties = node.get("properties")
    if isinstance(properties, dict):
        for name, subschema in properties.items():
            _assert_supported(subschema, path=f"{path}.{name}")
    defs = node.get("$defs")
    if isinstance(defs, dict):
        for name, subschema in defs.items():
            _assert_supported(subschema, path=f"{path}.$defs.{name}")
    if "items" in node:
        _assert_supported(node["items"], path=f"{path}[]")
    additional = node.get("additionalProperties")
    if isinstance(additional, dict):
        _assert_supported(additional, path=f"{path}{{}}")


def to_gemini_schema_object(schema: dict[str, Any]) -> types.Schema:
    """Wrap a processed schema dict for callers that need a typed object."""
    return types.Schema.model_validate(schema)


def pydantic_to_json_schema(model: type[BaseModel]) -> dict[str, Any]:
    """Return a strict, self-contained JSON schema for Groq structured output.

    Groq's strict ``json_schema`` mode requires every object to declare
    ``additionalProperties: false`` and to list all properties as ``required``.
    ``$defs``/``$ref`` are inlined because the strict validator rejects them.
    """
    raw = copy.deepcopy(model.model_json_schema())
    _assert_supported(raw, path=model.__name__)
    inlined = _inline_refs(raw)
    return _make_strict(inlined)


def _inline_refs(node: Any, defs: dict[str, Any] | None = None) -> Any:
    """Replace ``$ref`` pointers with their definitions (recursively)."""
    if isinstance(node, list):
        return [_inline_refs(item, defs) for item in node]
    if not isinstance(node, dict):
        return node

    current_defs = defs if defs is not None else node.get("$defs", {})
    ref = node.get("$ref")
    if isinstance(ref, str) and ref.startswith("#/$defs/"):
        name = ref.split("/")[-1]
        target = current_defs.get(name)
        if isinstance(target, dict):
            merged = _inline_refs(target, current_defs)
            for key, value in node.items():
                if key != "$ref":
                    merged[key] = value
            return merged

    result: dict[str, Any] = {}
    for key, value in node.items():
        if key == "$defs":
            continue
        result[key] = _inline_refs(value, current_defs)
    return result


def _make_strict(node: Any) -> Any:
    """Apply strict-mode requirements to every object schema."""
    if isinstance(node, list):
        return [_make_strict(item) for item in node]
    if not isinstance(node, dict):
        return node

    result = {key: _make_strict(value) for key, value in node.items()}
    properties = result.get("properties")
    if isinstance(properties, dict):
        result["additionalProperties"] = False
        # Strict mode requires every declared property to be listed as required.
        result["required"] = list(properties)
    return result
