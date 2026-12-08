"""Integration tests: persistence, config, API metadata, fallback mid-tool-loop."""

from __future__ import annotations

import httpx
import pytest

from app.api.dependencies import get_ai_configured, get_geoapify_budget, get_geoapify_client
from app.config import Settings
from app.core.errors import ApiError, ErrorCode
from app.core.redaction import redact_secrets, register_secret
from app.schemas.grounded import ConversationContext, GroundedChatRequest, PlaceReference
from app.services.ai.capabilities import normalize_provider_name
from app.services.ai.contract import ModelTurn, TextGenerationResult, TokenUsage, ToolCall
from app.services.ai.orchestrator import GroundedOrchestrator
from app.services.ai.quota_store import QuotaStore
from app.services.ai.router import ProviderRouter
from app.services.geoapify.quota import GeoapifyBudget
from tests.conftest import client_with, make_geo_client, make_settings, make_unavailable_service
from tests.fakes import FakeAiService

SURABAYA = {"latitude": -7.2575, "longitude": 112.7521}


# --------------------------------------------------------------------- config
def test_grok_typo_is_normalized_to_groq() -> None:
    """A real .env contained AI_FALLBACK_PROVIDER=grok."""
    assert normalize_provider_name("grok") == "groq"
    assert normalize_provider_name("Groq") == "groq"
    assert normalize_provider_name("gemini") == "gemini"


def test_settings_accept_typo_without_failing() -> None:
    settings = make_settings(ai_fallback_provider="grok")
    assert settings.ai_fallback_provider == "groq"


def test_settings_reject_unknown_provider() -> None:
    from pydantic import ValidationError

    with pytest.raises(ValidationError):
        make_settings(ai_primary_provider="openai")


def test_settings_defaults_match_approved_configuration() -> None:
    settings = make_settings()
    assert settings.ai_primary_provider == "gemini"
    assert settings.ai_fallback_provider == "groq"
    assert settings.groq_model == "openai/gpt-oss-120b"
    assert settings.groq_vision_model == "qwen/qwen3.8-27b"
    assert settings.groq_daily_request_budget == 500
    assert settings.groq_daily_token_budget == 100_000
    assert settings.ai_circuit_breaker_threshold == 3
    assert settings.ai_circuit_breaker_cooldown_seconds == 300


def test_groq_key_is_secret() -> None:
    settings = make_settings(groq_api_key="gsk_realsecret_0000000000000000")
    assert "gsk_realsecret_0000000000000000" not in repr(settings)
    assert settings.groq_key == "gsk_realsecret_0000000000000000"
    assert settings.groq_enabled is True


def test_blank_groq_key_disables_provider() -> None:
    assert make_settings(groq_api_key="  ").groq_key is None


# ---------------------------------------------------------------- persistence
def test_quota_persists_across_store_instances(tmp_path) -> None:
    db = tmp_path / "quota.sqlite3"
    first = QuotaStore(db)
    first.record_request("groq", "openai/gpt-oss-120b")
    first.record_request("groq", "openai/gpt-oss-120b")
    first.add_tokens("groq", "openai/gpt-oss-120b", tokens=500)

    second = QuotaStore(db)
    usage = second.usage("groq", "openai/gpt-oss-120b")
    assert usage.requests == 2
    assert usage.tokens == 500


def test_counters_are_separate_per_provider_and_model(tmp_path) -> None:
    store = QuotaStore(tmp_path / "q.sqlite3")
    store.record_request("gemini", "gemini-3.8-flash", tokens=10)
    store.record_request("groq", "openai/gpt-oss-120b", tokens=20)
    store.record_request("groq", "qwen/qwen3.8-27b", tokens=30)

    assert store.usage("gemini", "gemini-3.8-flash").requests == 1
    assert store.usage("groq", "openai/gpt-oss-120b").tokens == 20
    assert store.usage("groq", "qwen/qwen3.8-27b").tokens == 30
    assert len(store.all_usage()) == 3


def test_circuit_state_persists(tmp_path) -> None:
    db = tmp_path / "c.sqlite3"
    first = QuotaStore(db)
    first.record_failure("gemini", threshold=3, cooldown_seconds=300)

    second = QuotaStore(db)
    assert second.circuit("gemini").consecutive_failures == 1
    assert second.circuit("gemini").open_until is None


def test_secret_redaction_covers_groq_keys() -> None:
    key = "gsk_abcdefghijklmnopqrstuvwxyz0123456789"
    register_secret(key)
    assert key not in redact_secrets(f"failed with {key}")


# ---------------------------------------------------- grounded + fallback
class _FailingAfterFirstTurn:
    """Primary provider that serves one turn, then fails transiently."""

    def __init__(self) -> None:
        self.calls = 0

    @property
    def model_name(self) -> str:
        return "gemini-3.8-flash"

    @property
    def available(self) -> bool:
        return True

    async def generate_text(self, request):  # pragma: no cover
        raise AssertionError("not used")

    async def generate_structured(self, request):  # pragma: no cover
        raise AssertionError("not used")

    async def tool_turn(self, request):
        self.calls += 1
        if self.calls == 1:
            return ModelTurn(
                tool_calls=[
                    ToolCall(
                        name="find_nearby_places",
                        arguments={**SURABAYA, "categories": ["cafe"]},
                    )
                ]
            )
        raise ApiError(
            503,
            ErrorCode.AI_PROVIDER_ERROR,
            "gemini overloaded",
            retryable=True,
            fallback_eligible=True,
        )


class _GroqLikeFallback:
    def __init__(self) -> None:
        self.calls = 0
        self.seen_exchanges: list[int] = []

    @property
    def model_name(self) -> str:
        return "openai/gpt-oss-120b"

    @property
    def available(self) -> bool:
        return True

    async def generate_text(self, request):  # pragma: no cover
        raise AssertionError("not used")

    async def generate_structured(self, request):  # pragma: no cover
        raise AssertionError("not used")

    async def tool_turn(self, request):
        self.calls += 1
        self.seen_exchanges.append(len(request.exchanges))
        return ModelTurn(text="Cafe One is nearby.")


async def test_fallback_mid_tool_loop_does_not_repeat_geospatial_calls() -> None:
    geo_requests: list[httpx.Request] = []

    def handler(request: httpx.Request) -> httpx.Response:
        geo_requests.append(request)
        return httpx.Response(
            200,
            json={
                "type": "FeatureCollection",
                "features": [
                    {
                        "type": "Feature",
                        "properties": {
                            "place_id": "p1",
                            "name": "Cafe One",
                            "lat": -7.2575,
                            "lon": 112.7521,
                        },
                        "geometry": {"type": "Point", "coordinates": [112.7521, -7.2575]},
                    }
                ],
            },
        )

    primary = _FailingAfterFirstTurn()
    fallback = _GroqLikeFallback()
    router = ProviderRouter(
        primary=primary,
        fallback=fallback,
        quota_store=QuotaStore(":memory:"),
    )
    orchestrator = GroundedOrchestrator(
        ai_service=router, geoapify=make_geo_client(handler)
    )

    async with router.request_scope():
        result = await orchestrator.run(
            GroundedChatRequest(prompt="Find cafes"), request_id="r1"
        )

    # Exactly one Geoapify call: the tool ran once and its result was reused.
    assert len(geo_requests) == 1
    # The fallback received the completed tool exchange rather than re-running it.
    assert fallback.seen_exchanges == [1]
    assert result.answer == "Cafe One is nearby."
    assert [p.place_id for p in result.places] == ["p1"]
    assert router.last_route is not None
    assert router.last_route.provider == "groq"
    assert router.last_route.fallback_used is True


async def test_context_is_preserved_across_a_provider_switch() -> None:
    class Primary:
        @property
        def model_name(self) -> str:
            return "gemini-3.8-flash"

        @property
        def available(self) -> bool:
            return True

        async def generate_text(self, request):
            raise ApiError(429, ErrorCode.AI_QUOTA_EXCEEDED, "quota", retryable=True)

        async def generate_structured(self, request):  # pragma: no cover
            raise AssertionError

        async def tool_turn(self, request):  # pragma: no cover
            raise AssertionError

    captured: dict[str, object] = {}

    class Fallback:
        @property
        def model_name(self) -> str:
            return "openai/gpt-oss-120b"

        @property
        def available(self) -> bool:
            return True

        async def generate_text(self, request):
            captured["history"] = request.history
            captured["prompt"] = request.prompt
            return TextGenerationResult(
                text="ok",
                model="openai/gpt-oss-120b",
                usage=TokenUsage(total_tokens=5),
            )

        async def generate_structured(self, request):  # pragma: no cover
            raise AssertionError

        async def tool_turn(self, request):  # pragma: no cover
            raise AssertionError

    from app.services.ai.contract import ChatTurn, TextGenerationRequest

    router = ProviderRouter(
        primary=Primary(), fallback=Fallback(), quota_store=QuotaStore(":memory:")
    )
    request = TextGenerationRequest(
        prompt="follow up",
        history=[ChatTurn(role="user", text="first"), ChatTurn(role="model", text="answer")],
    )

    async with router.request_scope():
        await router.generate_text(request)

    # The neutral contract, not provider-specific state, carried the context.
    assert [turn.role for turn in captured["history"]] == ["user", "model"]
    assert captured["prompt"] == "follow up"


# -------------------------------------------------------------- API contract
def _api_client(ai_service, *, configured: bool = True):
    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(
            200,
            json={
                "type": "FeatureCollection",
                "features": [
                    {
                        "type": "Feature",
                        "properties": {
                            "place_id": "p1",
                            "name": "Cafe",
                            "lat": -7.25,
                            "lon": 112.75,
                        },
                        "geometry": {"type": "Point", "coordinates": [112.75, -7.25]},
                    }
                ],
            },
        )

    client = client_with(ai_service)
    client.app.dependency_overrides[get_ai_configured] = lambda: configured
    client.app.dependency_overrides[get_geoapify_client] = lambda: make_geo_client(handler)
    client.app.dependency_overrides[get_geoapify_budget] = lambda: GeoapifyBudget(500)
    return client


class _TextStub:
    """Minimal AiService stand-in that serves text generation only."""

    def __init__(self, text: str = "hello", model: str = "gemini-3.8-flash") -> None:
        self._text = text
        self._model = model

    @property
    def model_name(self) -> str:
        return self._model

    @property
    def available(self) -> bool:
        return True

    async def generate_text(self, request):
        return TextGenerationResult(
            text=self._text,
            model=self._model,
            usage=TokenUsage(prompt_tokens=3, output_tokens=2, total_tokens=5),
        )

    async def generate_structured(self, request):  # pragma: no cover
        raise AssertionError("not used")

    async def tool_turn(self, request):  # pragma: no cover
        raise AssertionError("not used")


def test_chat_response_reports_provider_and_fallback_metadata() -> None:
    with _api_client(_TextStub("hello")) as client:
        response = client.post("/api/v1/ai/chat", json={"prompt": "hi"})

    body = response.json()
    assert response.status_code == 200
    # Backward-compatible fields are still present.
    assert body["text"] == "hello"
    assert body["model"]
    assert body["request_id"]
    # New metadata.
    assert body["provider"] == "gemini"
    assert body["fallback_used"] is False


def test_grounded_response_carries_provider_metadata() -> None:
    ai = FakeAiService(
        [
            {"tool_calls": [{"name": "find_nearby_places", "arguments": {**SURABAYA, "categories": ["cafe"]}}]},
            {"text": "One cafe."},
        ]
    )
    with _api_client(ai) as client:
        response = client.post(
            "/api/v1/ai/grounded", json={"prompt": "Find cafes", "context": {"location": SURABAYA}}
        )

    body = response.json()
    assert response.status_code == 200
    assert body["grounding"] == "verified"
    assert body["provider"] == "gemini"
    assert "fallback_used" in body


def test_status_reports_providers_when_router_present() -> None:
    from app.services.ai.quota_store import QuotaStore as Store

    primary = FakeAiService([{"text": "x"}], model_name="gemini-3.8-flash")
    router = ProviderRouter(
        primary=primary, fallback=None, quota_store=Store(":memory:")
    )
    with _api_client(router) as client:
        body = client.get("/api/v1/ai/status").json()

    assert body["providers"]["primary"] == "gemini"
    assert body["providers"]["fallback"] == "groq"
    assert body["limits"]["max_provider_switches"] == 1
    assert body["limits"]["circuit_breaker_threshold"] == 3
    assert body["features"]["provider_fallback"] is True


def test_status_without_ai_reports_unavailable() -> None:
    with client_with(make_unavailable_service()) as client:
        body = client.get("/api/v1/ai/status").json()
    assert body["status"] == "unavailable"
    assert body["reason"]


def test_grounded_context_place_references_survive_routing() -> None:
    ai = FakeAiService([{"text": "Second place is Cafe Two."}])
    with _api_client(ai) as client:
        response = client.post(
            "/api/v1/ai/grounded",
            json={
                "prompt": "Route to the second place",
                "context": {
                    "known_places": [
                        {"place_id": "a", "name": "Cafe One"},
                        {"place_id": "b", "name": "Cafe Two"},
                    ]
                },
            },
        )
    assert response.status_code == 200
    assert response.json()["answer"].startswith("Second place")
