"""Fake Gemini client objects mirroring the ``google.genai`` async surface.

Only the attributes the provider touches are implemented:
``client.aio.models.generate_content`` and ``client._api_client``.
"""

from __future__ import annotations

import asyncio
import json
from typing import Any

from google.genai import types


class _StubApiClient:
    """Attributes the SDK schema transformer consults (ML Dev / non-Vertex)."""

    vertexai = False


class _Models:
    def __init__(self, parent: FakeAsyncSurface) -> None:
        self._parent = parent

    async def generate_content(self, *, model: str, contents: Any, config: Any) -> Any:
        self._parent.calls.append({"model": model, "contents": contents, "config": config})
        outcome = self._parent.outcomes.pop(0) if self._parent.outcomes else None
        if callable(outcome):
            outcome = outcome()
        if isinstance(outcome, BaseException):
            raise outcome
        if outcome is None and self._parent.delay_seconds:
            await asyncio.sleep(self._parent.delay_seconds)
        return outcome


class FakeAsyncSurface:
    def __init__(self) -> None:
        self.calls: list[dict[str, Any]] = []
        self.outcomes: list[Any] = []
        self.delay_seconds = 0.0
        self.models = _Models(self)


class FakeGeminiClient:
    """Drop-in replacement for ``genai.Client`` in provider tests."""

    def __init__(self, outcomes: list[Any] | None = None) -> None:
        self.aio = FakeAsyncSurface()
        self.aio.outcomes = list(outcomes or [])
        self._api_client = _StubApiClient()

    @property
    def calls(self) -> list[dict[str, Any]]:
        return self.aio.calls


def text_response(
    text: str = "Bonjour",
    *,
    finish_reason: str = "STOP",
    total_tokens: int = 42,
    thought_part: str | None = None,
) -> types.GenerateContentResponse:
    parts = []
    if thought_part is not None:
        parts.append(types.Part(text=thought_part, thought=True))
    parts.append(types.Part(text=text))
    return types.GenerateContentResponse(
        candidates=[
            types.Candidate(
                content=types.Content(role="model", parts=parts),
                finish_reason=types.FinishReason(finish_reason),
            )
        ],
        usage_metadata=types.GenerateContentResponseUsageMetadata(
            prompt_token_count=10,
            candidates_token_count=20,
            thoughts_token_count=5,
            total_token_count=total_tokens,
        ),
    )


def json_response(payload: dict[str, Any]) -> types.GenerateContentResponse:
    return text_response(json.dumps(payload))


def blocked_response() -> types.GenerateContentResponse:
    """A response with no text parts, e.g. a safety block."""
    return types.GenerateContentResponse(
        candidates=[types.Candidate(content=types.Content(role="model", parts=[]))]
    )


def tool_call_response(
    name: str, args: dict[str, Any], *, call_id: str | None = None
) -> types.GenerateContentResponse:
    """A model turn that asks for one tool call."""
    return types.GenerateContentResponse(
        candidates=[
            types.Candidate(
                content=types.Content(
                    role="model",
                    parts=[
                        types.Part(
                            function_call=types.FunctionCall(
                                name=name, args=args, id=call_id
                            )
                        )
                    ],
                ),
                finish_reason=types.FinishReason("STOP"),
            )
        ],
        usage_metadata=types.GenerateContentResponseUsageMetadata(
            prompt_token_count=20, candidates_token_count=8, total_token_count=28
        ),
    )


class FakeAiService:
    """Stands in for ``AiService`` in orchestrator tests.

    Returns queued ``ModelTurn`` objects and records every request it receives.
    """

    def __init__(self, turns: list[Any], *, model_name: str = "gemini-3.8-flash") -> None:
        from app.services.ai.contract import ModelTurn, ToolCall

        self._turns: list[ModelTurn] = []
        for turn in turns:
            if isinstance(turn, ModelTurn):
                self._turns.append(turn)
            elif isinstance(turn, dict):
                self._turns.append(
                    ModelTurn(
                        text=turn.get("text"),
                        tool_calls=[
                            ToolCall(name=c["name"], arguments=c.get("arguments", {}))
                            for c in turn.get("tool_calls", [])
                        ],
                    )
                )
            else:  # pragma: no cover - defensive
                raise TypeError(f"unsupported turn: {turn!r}")
        self._model_name = model_name
        self.requests: list[Any] = []

    @property
    def model_name(self) -> str:
        return self._model_name

    @property
    def available(self) -> bool:
        return True

    async def generate_text(self, request: Any) -> Any:  # pragma: no cover
        raise AssertionError("generate_text is not used by the orchestrator")

    async def generate_structured(self, request: Any) -> Any:  # pragma: no cover
        raise AssertionError("generate_structured is not used by the orchestrator")

    async def tool_turn(self, request: Any) -> Any:
        from app.services.ai.contract import ModelTurn

        self.requests.append(request)
        if not self._turns:
            return ModelTurn(text="No further turns queued.")
        return self._turns.pop(0)
