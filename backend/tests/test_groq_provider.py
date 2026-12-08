"""Groq adapter tests: stages, tool calling, usage mapping, error typing."""

from __future__ import annotations

import json

import pytest

from app.core.errors import ApiError
from app.schemas.structured import TravelTipList
from app.services.ai.contract import (
    ChatTurn,
    StructuredGenerationRequest,
    TextGenerationRequest,
    ToolCall,
    ToolExchange,
    ToolResultPayload,
    ToolTurnRequest,
)
from app.services.ai.groq import (
    GroqAiService,
    GroqProvider,
    UnavailableGroqService,
    build_groq_service,
)
from tests.conftest import make_settings
from tests.fake_groq import (
    FakeAsyncGroq,
    bad_request_error,
    connection_error,
    empty_content_outcome,
    json_outcome,
    malformed_tool_outcome,
    rate_limit_error,
    server_error,
    text_outcome,
    timeout_error,
    tool_outcome,
)


def _provider(fake: FakeAsyncGroq, **kwargs: object) -> GroqProvider:
    return GroqProvider(
        api_key="gsk_test_key_0000000000000000000000000000000000000000",
        model_name=str(kwargs.get("model_name", "openai/gpt-oss-120b")),
        timeout_seconds=5.0,
        max_output_tokens=int(kwargs.get("max_output_tokens", 1024)),  # type: ignore[call-overload]
        reasoning_effort=str(kwargs.get("reasoning_effort", "low")),
        client=fake,  # type: ignore[arg-type]
    )


# --------------------------------------------------------------- text stage
async def test_text_generation_maps_text_and_usage() -> None:
    fake = FakeAsyncGroq([text_outcome("Borobudur is in Java.", reasoning=7)])
    provider = _provider(fake)

    result = await provider.generate_text(
        prompt="Where is Borobudur?", system_instruction="Be brief.", history=[], temperature=0.3
    )

    assert result.text == "Borobudur is in Java."
    assert result.model == "openai/gpt-oss-120b"
    assert result.usage is not None
    assert result.usage.prompt_tokens == 10
    assert result.usage.output_tokens == 5
    # Groq reasoning tokens map to thought_tokens.
    assert result.usage.thought_tokens == 7
    assert result.usage.total_tokens == 15
    call = fake.calls[0]
    assert call["model"] == "openai/gpt-oss-120b"
    assert call["messages"][0]["role"] == "system"
    assert call["messages"][-1]["content"] == "Where is Borobudur?"


async def test_output_budget_has_a_floor_for_reasoning_models() -> None:
    fake = FakeAsyncGroq([text_outcome("ok")])
    provider = _provider(fake, max_output_tokens=16)

    await provider.generate_text(
        prompt="hi", system_instruction="", history=[], temperature=0.0
    )

    # Reasoning models need headroom, so a tiny configured value is raised.
    assert fake.calls[0]["max_completion_tokens"] >= 256


async def test_history_roles_are_mapped_to_chat_roles() -> None:
    fake = FakeAsyncGroq([text_outcome("ok")])
    provider = _provider(fake)
    history = [
        ChatTurn(role="user", text="Find cafes."),
        ChatTurn(role="model", text="Two found."),
    ]

    await provider.generate_text(
        prompt="Only walking distance.", system_instruction="", history=history, temperature=0.2
    )

    roles = [message["role"] for message in fake.calls[0]["messages"]]
    assert roles == ["system", "user", "assistant", "user"]


async def test_empty_content_from_reasoning_is_an_error_not_empty_text() -> None:
    fake = FakeAsyncGroq([empty_content_outcome()])
    provider = _provider(fake)

    with pytest.raises(ApiError) as excinfo:
        await provider.generate_text(
            prompt="hi", system_instruction="", history=[], temperature=0.0
        )
    assert excinfo.value.code == "ai_invalid_response"
    assert excinfo.value.details["reasoning_tokens"] == 16


async def test_text_stage_sends_no_tools_and_no_response_format() -> None:
    fake = FakeAsyncGroq([text_outcome("ok")])
    await _provider(fake).generate_text(
        prompt="hi", system_instruction="", history=[], temperature=0.0
    )
    call = fake.calls[0]
    assert "tools" not in call
    assert "response_format" not in call


# --------------------------------------------------------- structured stage
async def test_structured_generation_validates_json() -> None:
    fake = FakeAsyncGroq([json_outcome({"topic": "Monsoon", "tips": ["Poncho"], "caution": ""})])
    provider = _provider(fake)

    result = await provider.generate_structured(
        StructuredGenerationRequest(prompt="Monsoon tips", response_model=TravelTipList)
    )

    assert isinstance(result.data, TravelTipList)
    assert result.data.tips == ["Poncho"]
    call = fake.calls[0]
    assert call["response_format"]["type"] == "json_schema"
    assert call["response_format"]["json_schema"]["strict"] is True
    schema = call["response_format"]["json_schema"]["schema"]
    # Strict mode requirements.
    assert schema["additionalProperties"] is False
    assert set(schema["required"]) == {"topic", "tips", "caution"}
    assert "$defs" not in json.dumps(schema)


async def test_structured_stage_sends_no_tools() -> None:
    """Tool calling and strict structured output must never be combined."""
    fake = FakeAsyncGroq([json_outcome({"topic": "x", "tips": ["y"], "caution": ""})])
    await _provider(fake).generate_structured(
        StructuredGenerationRequest(prompt="x", response_model=TravelTipList)
    )
    assert "tools" not in fake.calls[0]


async def test_structured_malformed_json_is_reported() -> None:
    fake = FakeAsyncGroq([text_outcome("not json")])
    with pytest.raises(ApiError) as excinfo:
        await _provider(fake).generate_structured(
            StructuredGenerationRequest(prompt="x", response_model=TravelTipList)
        )
    assert excinfo.value.code == "ai_invalid_response"


async def test_structured_schema_violation_is_reported() -> None:
    fake = FakeAsyncGroq([json_outcome({"topic": "x"})])
    with pytest.raises(ApiError) as excinfo:
        await _provider(fake).generate_structured(
            StructuredGenerationRequest(prompt="x", response_model=TravelTipList)
        )
    assert excinfo.value.code == "ai_schema_violation"


# ------------------------------------------------------------ tool-call stage
async def test_native_function_call_is_parsed() -> None:
    fake = FakeAsyncGroq([tool_outcome("find_nearby_places", {"latitude": -7.25, "longitude": 112.75})])
    turn = await _provider(fake).generate_turn(
        ToolTurnRequest(prompt="Find cafes", system_instruction="rules")
    )

    assert len(turn.tool_calls) == 1
    assert turn.tool_calls[0].name == "find_nearby_places"
    assert turn.tool_calls[0].arguments == {"latitude": -7.25, "longitude": 112.75}
    assert turn.text is None


async def test_tool_stage_sends_no_response_format() -> None:
    fake = FakeAsyncGroq([tool_outcome("search_places", {"text": "cafe"})])
    await _provider(fake).generate_turn(
        ToolTurnRequest(prompt="x", system_instruction="rules")
    )
    call = fake.calls[0]
    assert "response_format" not in call
    assert call["tools"][0]["type"] == "function"
    # Only the five allowlisted tools are ever declared.
    assert len(call["tools"]) == 5


async def test_tool_exchanges_are_reconstructed_from_the_neutral_contract() -> None:
    fake = FakeAsyncGroq([text_outcome("Done")])
    exchange = ToolExchange(
        calls=[ToolCall(name="search_places", arguments={"text": "cafe"})],
        results=[
            ToolResultPayload(
                name="search_places",
                response={"status": "ok", "places": [{"place_id": "p1"}]},
            )
        ],
    )

    await _provider(fake).generate_turn(
        ToolTurnRequest(prompt="next", system_instruction="rules", exchanges=[exchange])
    )

    messages = fake.calls[0]["messages"]
    assistant = next(m for m in messages if m["role"] == "assistant")
    tool_message = next(m for m in messages if m["role"] == "tool")
    # Rebuilt from our own contract, not from a provider-specific id blob.
    assert assistant["tool_calls"][0]["function"]["name"] == "search_places"
    assert json.loads(tool_message["content"])["places"][0]["place_id"] == "p1"


async def test_malformed_tool_arguments_degrade_to_empty_dict() -> None:
    fake = FakeAsyncGroq([malformed_tool_outcome("search_places", "{not json")])
    turn = await _provider(fake).generate_turn(
        ToolTurnRequest(prompt="x", system_instruction="rules")
    )
    # The executor will reject missing required args; the adapter must not crash.
    assert turn.tool_calls[0].arguments == {}


# ---------------------------------------------------------------- error typing
async def test_rate_limit_maps_to_quota_error_with_retry_after() -> None:
    fake = FakeAsyncGroq([rate_limit_error(retry_after="42")])
    with pytest.raises(ApiError) as excinfo:
        await _provider(fake).generate_text(
            prompt="x", system_instruction="", history=[], temperature=0.0
        )
    assert excinfo.value.code == "ai_quota_exceeded"
    assert excinfo.value.details["retry_after_seconds"] == 42


async def test_timeout_and_connection_errors_are_transient() -> None:
    for outcome, code in ((timeout_error(), "ai_timeout"), (connection_error(), "ai_provider_error")):
        fake = FakeAsyncGroq([outcome])
        with pytest.raises(ApiError) as excinfo:
            await _provider(fake).generate_text(
                prompt="x", system_instruction="", history=[], temperature=0.0
            )
        assert excinfo.value.code == code
        assert excinfo.value.fallback_eligible is True


async def test_server_error_is_transient_and_fallback_eligible() -> None:
    fake = FakeAsyncGroq([server_error()])
    with pytest.raises(ApiError) as excinfo:
        await _provider(fake).generate_text(
            prompt="x", system_instruction="", history=[], temperature=0.0
        )
    assert excinfo.value.code == "ai_provider_error"
    assert excinfo.value.fallback_eligible is True


async def test_bad_request_is_not_fallback_eligible() -> None:
    fake = FakeAsyncGroq([bad_request_error("invalid tool schema")])
    with pytest.raises(ApiError) as excinfo:
        await _provider(fake).generate_text(
            prompt="x", system_instruction="", history=[], temperature=0.0
        )
    assert excinfo.value.code == "invalid_request"
    assert excinfo.value.fallback_eligible is False


# ------------------------------------------------------------ service wrapper
async def test_service_wrapper_delegates() -> None:
    fake = FakeAsyncGroq([text_outcome("hi")])
    service = GroqAiService(_provider(fake))
    result = await service.generate_text(TextGenerationRequest(prompt="hi"))
    assert result.text == "hi"
    assert service.available is True
    assert service.name == "groq"


async def test_unavailable_service_raises_unavailable() -> None:
    service = UnavailableGroqService("openai/gpt-oss-120b")
    assert service.available is False
    with pytest.raises(ApiError) as excinfo:
        await service.generate_text(TextGenerationRequest(prompt="hi"))
    assert excinfo.value.code == "ai_unavailable"


def test_build_service_without_key_returns_unavailable() -> None:
    service = build_groq_service(make_settings(groq_api_key=None))
    assert isinstance(service, UnavailableGroqService)
    assert service.available is False


def test_build_service_with_key_uses_configured_model() -> None:
    service = build_groq_service(
        make_settings(groq_api_key="gsk_x" * 10, groq_model="openai/gpt-oss-120b")
    )
    assert isinstance(service, GroqAiService)
    assert service.model_name == "openai/gpt-oss-120b"


def test_secret_never_appears_in_service_repr() -> None:
    settings = make_settings(groq_api_key="gsk_supersecret_value_1234567890")
    assert "gsk_supersecret_value_1234567890" not in repr(settings)
    assert settings.groq_key == "gsk_supersecret_value_1234567890"
