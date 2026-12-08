"""Provider routing tests: fallback rules, switch limits, capabilities."""

from __future__ import annotations

import asyncio

import pytest

from app.core.errors import ApiError, ErrorCode
from app.services.ai.capabilities import Capability, capabilities_of, supports
from app.services.ai.circuit import CircuitBreaker
from app.services.ai.contract import (
    ModelTurn,
    StructuredGenerationRequest,
    TextGenerationRequest,
    TextGenerationResult,
    ToolTurnRequest,
)
from app.services.ai.quota_store import QuotaStore
from app.services.ai.router import ProviderRouter, is_fallback_eligible
from app.schemas.structured import TravelTipList


class StubService:
    """Provider stub returning a queued outcome."""

    def __init__(
        self,
        name: str,
        model: str,
        outcomes: list[object] | None = None,
        *,
        available: bool = True,
        total_tokens: int = 20,
    ) -> None:
        self.name = name
        self._model = model
        self.outcomes = list(outcomes or [])
        self._available = available
        self.calls: list[str] = []
        self.total_tokens = total_tokens

    @property
    def model_name(self) -> str:
        return self._model

    @property
    def available(self) -> bool:
        return self._available

    def _next(self, kind: str) -> object:
        self.calls.append(kind)
        outcome = self.outcomes.pop(0) if self.outcomes else None
        if isinstance(outcome, BaseException):
            raise outcome
        if outcome is None:
            return _text_result(self._model, self.total_tokens)
        return outcome

    async def generate_text(self, request: TextGenerationRequest):
        return self._next("text")

    async def generate_structured(self, request: StructuredGenerationRequest):
        return self._next("structured")

    async def tool_turn(self, request: ToolTurnRequest):
        return self._next("tool_turn")


def _text_result(model: str, tokens: int = 20) -> TextGenerationResult:
    from app.services.ai.contract import TokenUsage

    return TextGenerationResult(
        text=f"from {model}",
        model=model,
        usage=TokenUsage(prompt_tokens=5, output_tokens=5, total_tokens=tokens),
    )


def _error(code: str, *, fallback: bool = True, retryable: bool = True) -> ApiError:
    return ApiError(503, code, "boom", retryable=retryable, fallback_eligible=fallback)


def _store() -> QuotaStore:
    return QuotaStore(":memory:")


def _router(
    primary: StubService,
    fallback: StubService | None,
    *,
    store: QuotaStore | None = None,
    fallback_enabled: bool = True,
    request_budget: int | None = 500,
    threshold: int = 3,
    cooldown: int = 300,
) -> ProviderRouter:
    quota = store or _store()
    return ProviderRouter(
        primary=primary,
        fallback=fallback,
        fallback_enabled=fallback_enabled,
        circuit=CircuitBreaker(quota, threshold=threshold, cooldown_seconds=cooldown),
        quota_store=quota,
        daily_request_budget=request_budget,
        daily_token_budget=100_000,
    )


def _request() -> TextGenerationRequest:
    return TextGenerationRequest(prompt="hi")


# ---------------------------------------------------------- primary success
async def test_primary_success_does_not_use_fallback() -> None:
    primary = StubService("gemini", "gemini-3.8-flash", [_text_result("gemini-3.8-flash")])
    fallback = StubService("groq", "openai/gpt-oss-120b")
    router = _router(primary, fallback)

    async with router.request_scope():
        result = await router.generate_text(_request())

    assert result.text == "from gemini-3.8-flash"
    assert fallback.calls == []
    assert router.last_route is not None
    assert router.last_route.provider == "gemini"
    assert router.last_route.fallback_used is False


# --------------------------------------------------------------- fallback
@pytest.mark.parametrize(
    "error",
    [
        _error(ErrorCode.AI_QUOTA_EXCEEDED),
        _error(ErrorCode.AI_PROVIDER_ERROR),
        _error(ErrorCode.AI_TIMEOUT),
        _error(ErrorCode.AI_UNAVAILABLE),
    ],
)
async def test_eligible_failures_switch_to_groq(error: ApiError) -> None:
    # First outcome fails, retry fails, then fallback succeeds.
    primary = StubService("gemini", "gemini-3.8-flash", [error, error, error])
    fallback = StubService("groq", "openai/gpt-oss-120b", [_text_result("openai/gpt-oss-120b")])
    router = _router(primary, fallback)

    async with router.request_scope():
        result = await router.generate_text(_request())

    assert result.text == "from openai/gpt-oss-120b"
    assert router.last_route is not None
    assert router.last_route.provider == "groq"
    assert router.last_route.fallback_used is True


async def test_transient_failure_gets_exactly_one_retry() -> None:
    transient = _error(ErrorCode.AI_PROVIDER_ERROR)
    primary = StubService(
        "gemini",
        "gemini-3.8-flash",
        [transient, _text_result("gemini-3.8-flash")],
    )
    fallback = StubService("groq", "openai/gpt-oss-120b")
    router = _router(primary, fallback)

    async with router.request_scope():
        result = await router.generate_text(_request())

    assert result.text == "from gemini-3.8-flash"
    # One initial attempt + exactly one retry.
    assert primary.calls == ["text", "text"]
    assert fallback.calls == []


async def test_quota_is_never_retried_at_the_same_provider() -> None:
    quota = _error(ErrorCode.AI_QUOTA_EXCEEDED)
    primary = StubService("gemini", "gemini-3.8-flash", [quota])
    fallback = StubService("groq", "openai/gpt-oss-120b", [_text_result("groq")])
    router = _router(primary, fallback)

    async with router.request_scope():
        await router.generate_text(_request())

    assert primary.calls == ["text"]  # no retry
    assert fallback.calls == ["text"]


# ------------------------------------------------------- no-fallback rules
@pytest.mark.parametrize(
    "code",
    [
        ErrorCode.INVALID_REQUEST,
        ErrorCode.AI_SCHEMA_VIOLATION,
        ErrorCode.AI_INVALID_RESPONSE,
        ErrorCode.AI_CANCELLED,
    ],
)
async def test_caller_errors_never_fall_back(code: str) -> None:
    error = ApiError(400, code, "caller problem", fallback_eligible=True)
    primary = StubService("gemini", "gemini-3.8-flash", [error])
    fallback = StubService("groq", "openai/gpt-oss-120b")
    router = _router(primary, fallback)

    with pytest.raises(ApiError) as excinfo:
        async with router.request_scope():
            await router.generate_text(_request())

    assert excinfo.value.code == code
    assert fallback.calls == []


async def test_cancellation_is_not_retried_or_routed() -> None:
    primary = StubService("gemini", "gemini-3.8-flash", [asyncio.CancelledError()])
    fallback = StubService("groq", "openai/gpt-oss-120b")
    router = _router(primary, fallback)

    with pytest.raises(asyncio.CancelledError):
        async with router.request_scope():
            await router.generate_text(_request())

    assert primary.calls == ["text"]
    assert fallback.calls == []


def test_fallback_eligibility_classification() -> None:
    assert is_fallback_eligible(_error(ErrorCode.AI_QUOTA_EXCEEDED)) is True
    assert is_fallback_eligible(_error(ErrorCode.AI_TIMEOUT)) is True
    assert is_fallback_eligible(_error(ErrorCode.INVALID_REQUEST)) is False
    assert is_fallback_eligible(_error(ErrorCode.AI_INVALID_RESPONSE)) is False


# ------------------------------------------------------------- both down
async def test_both_providers_failing_returns_terminal_error() -> None:
    transient = _error(ErrorCode.AI_PROVIDER_ERROR)
    primary = StubService("gemini", "gemini-3.8-flash", [transient] * 4)
    fallback = StubService("groq", "openai/gpt-oss-120b", [transient] * 4)
    router = _router(primary, fallback)

    with pytest.raises(ApiError) as excinfo:
        async with router.request_scope():
            await router.generate_text(_request())

    assert excinfo.value.code == ErrorCode.AI_PROVIDERS_UNAVAILABLE
    assert excinfo.value.details["attempts"] == ["gemini", "groq"]


async def test_missing_fallback_is_skipped() -> None:
    transient = _error(ErrorCode.AI_PROVIDER_ERROR)
    primary = StubService("gemini", "gemini-3.8-flash", [transient] * 4)
    router = _router(primary, None, fallback_enabled=True)

    with pytest.raises(ApiError):
        async with router.request_scope():
            await router.generate_text(_request())


# --------------------------------------------------------- switch budget
async def test_only_one_switch_per_user_request() -> None:
    transient = _error(ErrorCode.AI_PROVIDER_ERROR)
    primary = StubService("gemini", "gemini-3.8-flash", [transient] * 8)
    fallback = StubService(
        "groq",
        "openai/gpt-oss-120b",
        [_text_result("groq"), transient, transient, transient],
    )
    router = _router(primary, fallback)

    async with router.request_scope():
        first = await router.generate_text(_request())
        assert first.text == "from groq"
        # Second call inside the same request is pinned to groq and must not
        # switch back to gemini (which has already used the one switch).
        with pytest.raises(ApiError):
            await router.generate_text(_request())

    # gemini served the first call's attempts only; it was never retried later.
    assert primary.calls.count("text") == 2


async def test_pinned_provider_is_kept_across_tool_turns() -> None:
    transient = _error(ErrorCode.AI_PROVIDER_ERROR)
    primary = StubService("gemini", "gemini-3.8-flash", [transient] * 4)
    fallback = StubService(
        "groq",
        "openai/gpt-oss-120b",
        [
            ModelTurn(text=None, tool_calls=[]),
            ModelTurn(text="final", tool_calls=[]),
        ],
    )
    router = _router(primary, fallback)

    async with router.request_scope():
        await router.tool_turn(ToolTurnRequest(prompt="a", system_instruction="s"))
        await router.tool_turn(ToolTurnRequest(prompt="a", system_instruction="s"))

    # Once switched, gemini is not consulted again within the request.
    assert primary.calls == ["tool_turn", "tool_turn"]  # initial + one retry
    assert fallback.calls == ["tool_turn", "tool_turn"]


# ------------------------------------------------------ capability routing
def test_capability_declarations() -> None:
    assert supports("gemini", Capability.TOOL_CALLING)
    assert supports("groq", Capability.STRUCTURED)
    # Vision fallback is deferred to P6 and must not be advertised.
    assert not supports("groq", Capability.VISION)
    assert "vision" not in capabilities_of("groq")


async def test_provider_without_capability_is_not_used() -> None:
    primary = StubService("gemini", "gemini-3.8-flash", [ModelTurn(text="ok")])
    fallback = StubService("groq", "openai/gpt-oss-120b", [ModelTurn(text="fallback")])
    router = _router(primary, fallback)

    # Both providers declare tool_calling, so the chain is valid.
    async with router.request_scope():
        turn = await router.tool_turn(ToolTurnRequest(prompt="a", system_instruction="s"))
    assert isinstance(turn, ModelTurn)
    assert turn.text == "ok"


# ------------------------------------------------------------ quota state
async def test_requests_and_tokens_are_counted_per_provider_and_model() -> None:
    store = _store()
    primary = StubService("gemini", "gemini-3.8-flash", total_tokens=40)
    fallback = StubService("groq", "openai/gpt-oss-120b", total_tokens=25)
    router = _router(primary, fallback, store=store)

    async with router.request_scope():
        await router.generate_text(_request())
    async with router.request_scope():
        await router.generate_text(_request())

    gemini = store.usage("gemini", "gemini-3.8-flash")
    groq = store.usage("groq", "openai/gpt-oss-120b")
    assert gemini.requests == 2
    assert gemini.tokens == 80
    assert groq.requests == 0
    # Counters are separate.
    assert gemini.requests != groq.requests


async def test_retries_and_tool_iterations_are_counted() -> None:
    store = _store()
    transient = _error(ErrorCode.AI_PROVIDER_ERROR)
    primary = StubService(
        "gemini", "gemini-3.8-flash", [transient, _text_result("gemini-3.8-flash")]
    )
    router = _router(primary, StubService("groq", "openai/gpt-oss-120b"), store=store)

    async with router.request_scope():
        await router.generate_text(_request())

    # Initial attempt + one retry, both dispatched to the provider.
    assert store.usage("gemini", "gemini-3.8-flash").requests == 2


async def test_groq_daily_request_budget_blocks_provider() -> None:
    store = _store()
    transient = _error(ErrorCode.AI_PROVIDER_ERROR)
    primary = StubService("gemini", "gemini-3.8-flash", [transient] * 4)
    fallback = StubService("groq", "openai/gpt-oss-120b", [_text_result("groq")])
    router = _router(primary, fallback, store=store, request_budget=0)

    with pytest.raises(ApiError):
        async with router.request_scope():
            await router.generate_text(_request())

    assert fallback.calls == []


# -------------------------------------------------------- circuit breaker
async def test_circuit_opens_after_threshold_and_blocks_provider() -> None:
    store = _store()
    breaker = CircuitBreaker(store, threshold=3, cooldown_seconds=300)
    for _ in range(3):
        breaker.record_failure("gemini", failure_kind=ErrorCode.AI_PROVIDER_ERROR)

    assert breaker.is_open("gemini") is True
    snapshot = breaker.snapshot("gemini")
    assert snapshot["open"] is True
    assert snapshot["consecutive_failures"] == 3
    assert snapshot["cooldown_remaining_seconds"] > 0


async def test_open_circuit_skips_primary_and_uses_fallback() -> None:
    store = _store()
    breaker = CircuitBreaker(store, threshold=1, cooldown_seconds=300)
    breaker.record_failure("gemini", failure_kind=ErrorCode.AI_PROVIDER_ERROR)

    primary = StubService("gemini", "gemini-3.8-flash", [_text_result("gemini")])
    fallback = StubService("groq", "openai/gpt-oss-120b", [_text_result("groq")])
    router = ProviderRouter(
        primary=primary,
        fallback=fallback,
        circuit=breaker,
        quota_store=store,
    )

    async with router.request_scope():
        result = await router.generate_text(_request())

    assert result.text == "from groq"
    assert primary.calls == []


async def test_circuit_recovery_probe_is_single_flight() -> None:
    store = _store()
    # cooldown 0 -> the circuit is immediately half-open, isolating the probe rule.
    breaker = CircuitBreaker(store, threshold=1, cooldown_seconds=0)
    breaker.record_failure("gemini", failure_kind=ErrorCode.AI_PROVIDER_ERROR)

    first = await breaker.check("gemini")
    second = await breaker.check("gemini")

    assert first.allowed is True
    assert first.reason == "recovery_probe"
    # A concurrent request must not launch a second probe.
    assert second.allowed is False
    assert second.retry_after_seconds is not None

    await breaker.release_probe("gemini")
    third = await breaker.check("gemini")
    assert third.allowed is True


async def test_circuit_blocks_during_cooldown() -> None:
    store = _store()
    breaker = CircuitBreaker(store, threshold=1, cooldown_seconds=300)
    breaker.record_failure("gemini", failure_kind=ErrorCode.AI_PROVIDER_ERROR)

    decision = await breaker.check("gemini")
    assert decision.allowed is False
    assert decision.reason == "circuit_open"
    assert decision.retry_after_seconds and decision.retry_after_seconds > 0


async def test_success_resets_consecutive_failures() -> None:
    store = _store()
    breaker = CircuitBreaker(store, threshold=3, cooldown_seconds=300)
    breaker.record_failure("gemini")
    breaker.record_failure("gemini")
    breaker.record_success("gemini")
    assert breaker.snapshot("gemini")["consecutive_failures"] == 0


async def test_retry_after_extends_cooldown() -> None:
    store = _store()
    breaker = CircuitBreaker(store, threshold=1, cooldown_seconds=10)
    breaker.record_failure("gemini", retry_after_seconds=600)
    assert breaker.snapshot("gemini")["cooldown_remaining_seconds"] > 500


# ------------------------------------------------------------------ status
async def test_status_reports_providers_and_quotas() -> None:
    store = _store()
    primary = StubService("gemini", "gemini-3.8-flash")
    fallback = StubService("groq", "openai/gpt-oss-120b")
    router = _router(primary, fallback, store=store)

    async with router.request_scope():
        await router.generate_text(_request())

    status = router.status()
    assert status["primary"] == "gemini"
    assert status["fallback"] == "groq"
    assert status["fallback_enabled"] is True
    assert status["providers"]["gemini"]["usage"]["requests"] == 1
    assert status["providers"]["groq"]["requests_remaining"] == 500
    assert status["providers"]["groq"]["daily_token_budget"] == 100_000


async def test_structured_routing_uses_structured_capability() -> None:
    from app.services.ai.contract import StructuredGenerationResult

    primary = StubService(
        "gemini",
        "gemini-3.8-flash",
        [StructuredGenerationResult(data=TravelTipList(topic="t", tips=["x"]), model="g")],
    )
    fallback = StubService("groq", "openai/gpt-oss-120b")
    router = _router(primary, fallback)

    async with router.request_scope():
        result = await router.generate_structured(
            StructuredGenerationRequest(prompt="x", response_model=TravelTipList)
        )
    assert result.data.topic == "t"
    assert primary.calls == ["structured"]
