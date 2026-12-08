"""Structured output tests: schema conversion, parsing and validation."""

from __future__ import annotations

import pytest
from pydantic import BaseModel, Field, ValidationError

from app.schemas.structured import STRUCTURED_SCHEMAS, LandmarkSummary, TravelTipList
from app.services.ai.contract import StructuredGenerationRequest
from app.services.ai.schema import (
    UnsupportedSchemaError,
    pydantic_to_gemini_schema,
    schema_fingerprint,
    to_gemini_schema_object,
)
from tests.conftest import (
    FAKE_API_KEY,
    client_with,
    make_gemini_service,
    make_unavailable_service,
)
from tests.fakes import FakeGeminiClient, json_response, text_response


from tests.conftest import StubApiClient as _ApiClientStub


# --------------------------------------------------------------- schema layer
def test_pydantic_schema_is_converted_for_gemini() -> None:
    schema = pydantic_to_gemini_schema(LandmarkSummary, _ApiClientStub())

    assert schema["type"] == "object"
    assert set(schema["required"]) == {"name", "summary"}
    assert schema["properties"]["practical_tips"]["type"] == "array"
    assert "$defs" not in schema
    # The model's own JSON schema must not be mutated by the converter.
    assert "$defs" not in LandmarkSummary.model_json_schema()


def test_schema_types_match_field_annotations() -> None:
    schema = pydantic_to_gemini_schema(TravelTipList, _ApiClientStub())
    assert schema["properties"]["tips"]["items"]["type"] == "string"


def test_converted_schema_round_trips_to_sdk_type() -> None:
    schema = pydantic_to_gemini_schema(TravelTipList, _ApiClientStub())
    typed = to_gemini_schema_object(schema)
    assert str(typed.type) == "Type.OBJECT" or typed.type == "OBJECT"


def test_fingerprint_is_stable() -> None:
    a = pydantic_to_gemini_schema(TravelTipList, _ApiClientStub())
    b = pydantic_to_gemini_schema(TravelTipList, _ApiClientStub())
    assert schema_fingerprint(a) == schema_fingerprint(b)


class _UnionModel(BaseModel):
    value: int | str = Field(description="either")


class _DateTimeModel(BaseModel):
    when: str = Field(description="ISO-8601", json_schema_extra={"format": "date-time"})


@pytest.mark.parametrize("model", [_UnionModel, _DateTimeModel])
def test_unsupported_schemas_are_rejected_explicitly(model: type[BaseModel]) -> None:
    with pytest.raises(UnsupportedSchemaError):
        pydantic_to_gemini_schema(model, _ApiClientStub())


def test_schema_registry_is_server_side_only() -> None:
    assert set(STRUCTURED_SCHEMAS) == {"landmark_summary", "travel_tips"}


# ------------------------------------------------------------ provider layer
async def test_structured_generation_parses_valid_json() -> None:
    fake = FakeGeminiClient(
        [json_response({"topic": "Monsoon", "tips": ["Carry a poncho"], "caution": "Floods"})]
    )
    service = make_gemini_service(fake)

    result = await service.generate_structured(
        StructuredGenerationRequest(prompt="Monsoon tips", response_model=TravelTipList)
    )

    assert isinstance(result.data, TravelTipList)
    assert result.data.tips == ["Carry a poncho"]
    assert result.usage is not None and result.usage.total_tokens == 42
    config = fake.calls[0]["config"]
    assert config.response_mime_type == "application/json"
    assert config.response_schema["type"] == "object"


async def test_structured_generation_rejects_malformed_json() -> None:
    from app.core.errors import ApiError

    service = make_gemini_service(FakeGeminiClient([text_response("not json at all")]))
    with pytest.raises(ApiError) as excinfo:
        await service.generate_structured(
            StructuredGenerationRequest(prompt="x", response_model=TravelTipList)
        )
    assert excinfo.value.code == "ai_invalid_response"
    assert excinfo.value.status_code == 502


async def test_structured_generation_rejects_schema_violation() -> None:
    from app.core.errors import ApiError

    service = make_gemini_service(FakeGeminiClient([json_response({"topic": "x"})]))
    with pytest.raises(ApiError) as excinfo:
        await service.generate_structured(
            StructuredGenerationRequest(prompt="x", response_model=TravelTipList)
        )
    assert excinfo.value.code == "ai_schema_violation"
    assert excinfo.value.details["errors"]


async def test_structured_generation_rejects_unsupported_model_as_500() -> None:
    from app.core.errors import ApiError

    service = make_gemini_service(FakeGeminiClient([json_response({"value": 1})]))
    with pytest.raises(ApiError) as excinfo:
        await service.generate_structured(
            StructuredGenerationRequest(prompt="x", response_model=_UnionModel)
        )
    assert excinfo.value.status_code == 500
    assert excinfo.value.code == "ai_schema_violation"


# --------------------------------------------------------------- HTTP layer
def test_structured_endpoint_success() -> None:
    service = make_gemini_service(
        FakeGeminiClient(
            [
                json_response(
                    {
                        "name": "Borobudur",
                        "city": "Magelang",
                        "summary": "9th-century Buddhist temple.",
                        "best_time_to_visit": "Sunrise",
                        "practical_tips": ["Arrive early"],
                    }
                )
            ]
        )
    )
    with client_with(service) as client:
        response = client.post(
            "/api/v1/ai/structured",
            json={"prompt": "Summarize Borobudur", "schema_name": "landmark_summary"},
        )

    assert response.status_code == 200
    body = response.json()
    assert body["schema_name"] == "landmark_summary"
    assert body["data"]["name"] == "Borobudur"
    assert body["model"] == "gemini-3.8-flash"
    assert body["usage"]["total_tokens"] == 42
    assert body["request_id"]


def test_structured_endpoint_rejects_unknown_schema_name() -> None:
    service = make_gemini_service(FakeGeminiClient([json_response({})]))
    with client_with(service) as client:
        response = client.post(
            "/api/v1/ai/structured", json={"prompt": "x", "schema_name": "rm -rf"}
        )

    assert response.status_code == 400
    body = response.json()
    assert body["error"]["code"] == "invalid_request"
    assert body["error"]["details"]["allowed"] == ["landmark_summary", "travel_tips"]


def test_structured_endpoint_rejects_client_supplied_schema() -> None:
    service = make_gemini_service(FakeGeminiClient([json_response({})]))
    with client_with(service) as client:
        response = client.post(
            "/api/v1/ai/structured",
            json={
                "prompt": "x",
                "schema_name": "travel_tips",
                "response_schema": {"type": "object"},
            },
        )
    assert response.status_code == 422


def test_structured_endpoint_without_credentials_returns_503() -> None:
    with client_with(make_unavailable_service()) as client:
        response = client.post(
            "/api/v1/ai/structured", json={"prompt": "x", "schema_name": "travel_tips"}
        )
    assert response.status_code == 503
    assert response.json()["error"]["code"] == "ai_unavailable"


# ------------------------------------------------------- multimodal contract
def test_multimodal_contract_is_ready_but_unexposed() -> None:
    from app.services.ai.contract import ImageInput, MultimodalGenerationRequest

    request = MultimodalGenerationRequest(
        prompt="What landmark is this?",
        images=[ImageInput(mime_type="image/jpeg", data_base64="aGVsbG8=")],
    )
    assert request.images[0].mime_type == "image/jpeg"

    with client_with(make_unavailable_service()) as client:
        # No image endpoint exists yet (deferred to P6).
        assert client.post("/api/v1/ai/vision", json={}).status_code == 404


def test_api_key_not_used_by_schema_layer() -> None:
    from app.core.redaction import redact_secrets

    assert FAKE_API_KEY not in redact_secrets(f"key {FAKE_API_KEY}")
