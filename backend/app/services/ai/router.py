"""Provider router: primary Gemini with automatic Groq fallback.

Routing rules (approved):

Fallback **is** allowed on
  * quota exhaustion / HTTP 429 on the primary,
  * transient provider 5xx,
  * network failures and timeouts,
  * missing primary credentials.

Fallback is **never** allowed on
  * invalid user requests (``400``/``422`` caused by the caller),
  * safety refusals,
  * user cancellation,
  * unsupported or unauthorized data disclosure.

Hard limits: at most **one** provider switch per user request and at most **one**
retry for transient failures. SDK-level retries are disabled in the adapters so
this module is the only retry authority.

Fallback is capability-aware: a request only goes to a provider that declares the
capability it needs.

The router implements the same ``AiService`` protocol as a single provider, so
routes, the orchestrator and the tool executor are unchanged.
"""

from __future__ import annotations

import asyncio
import logging
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from contextvars import ContextVar
from dataclasses import dataclass, field
from typing import Any

from app.core.errors import ApiError, ErrorCode
from app.services.ai.capabilities import Capability, supports
from app.services.ai.circuit import CircuitBreaker, CircuitDecision
from app.services.ai.contract import (
    ModelTurn,
    MultimodalGenerationRequest,
    MultimodalGenerationResult,
    StructuredGenerationRequest,
    StructuredGenerationResult,
    TextGenerationRequest,
    TextGenerationResult,
    ToolTurnRequest,
)
from app.services.ai.quota_store import QuotaStore

logger = logging.getLogger(__name__)

#: Error codes that justify switching providers.
FALLBACK_CODES: frozenset[str] = frozenset(
    {
        ErrorCode.AI_QUOTA_EXCEEDED,
        ErrorCode.AI_TIMEOUT,
        ErrorCode.AI_PROVIDER_ERROR,
        ErrorCode.AI_UNAVAILABLE,
        ErrorCode.AI_REQUEST_BUDGET_EXHAUSTED,
    }
)

#: Error codes that must never trigger a switch.
NO_FALLBACK_CODES: frozenset[str] = frozenset(
    {
        ErrorCode.INVALID_REQUEST,
        ErrorCode.AI_SCHEMA_VIOLATION,
        ErrorCode.AI_INVALID_RESPONSE,
        ErrorCode.AI_CANCELLED,
        ErrorCode.NOT_FOUND,
    }
)


def is_fallback_eligible(error: ApiError) -> bool:
    """True when another provider may be able to serve this request."""
    if error.code in NO_FALLBACK_CODES:
        return False
    if error.code in FALLBACK_CODES:
        return True
    # Unknown codes only fall back when the error explicitly opted in.
    return bool(getattr(error, "fallback_eligible", False))


#: Remaining provider switches for the current user request (max one).
_SWITCH_BUDGET: ContextVar[int] = ContextVar("ai_switch_budget", default=1)
#: Provider pinned by an earlier turn of the same request (keeps tool loops stable).
_PINNED_PROVIDER: ContextVar[str | None] = ContextVar("ai_pinned_provider", default=None)


@dataclass
class RouteMetadata:
    """Which provider actually served a request."""

    provider: str
    model: str
    fallback_used: bool = False
    attempts: list[str] = field(default_factory=list)

    def as_dict(self) -> dict[str, Any]:
        return {
            "provider": self.provider,
            "model": self.model,
            "fallback_used": self.fallback_used,
            "attempts": list(self.attempts),
        }


class ProviderRouter:
    """Implements ``AiService`` on top of an ordered provider chain."""

    def __init__(
        self,
        *,
        primary: Any,
        fallback: Any | None = None,
        fallback_enabled: bool = True,
        circuit: CircuitBreaker | None = None,
        quota_store: QuotaStore | None = None,
        daily_request_budget: int | None = None,
        daily_token_budget: int | None = None,
        primary_name: str = "gemini",
        fallback_name: str = "groq",
    ) -> None:
        self._primary = primary
        self._fallback = fallback
        self._fallback_enabled = fallback_enabled
        self._circuit = circuit
        self._store = quota_store
        self._daily_request_budget = daily_request_budget
        self._daily_token_budget = daily_token_budget
        self._primary_name = primary_name
        self._fallback_name = fallback_name
        #: Per-request metadata for the most recent call (read by the HTTP layer).
        self._last_route_var: ContextVar[RouteMetadata | None] = ContextVar(
            f"ai_last_route_{id(self)}", default=None
        )
        self._last_route: RouteMetadata | None = None

    @property
    def last_route(self) -> RouteMetadata | None:
        return self._last_route_var.get() or self._last_route

    @last_route.setter
    def last_route(self, value: RouteMetadata | None) -> None:
        self._last_route_var.set(value)
        self._last_route = value

    # ------------------------------------------------------------- properties
    @property
    def primary(self) -> Any:
        return self._primary

    @property
    def fallback(self) -> Any | None:
        return self._fallback

    @property
    def fallback_enabled(self) -> bool:
        return self._fallback_enabled and self._fallback is not None

    @property
    def available(self) -> bool:
        return bool(self._primary.available) or (
            self.fallback_enabled and bool(getattr(self._fallback, "available", False))
        )

    @property
    def model_name(self) -> str:
        """Model of the primary provider (kept for backward compatibility)."""
        return str(getattr(self._primary, "model_name", "unknown"))

    @property
    def quota_store(self) -> QuotaStore | None:
        return self._store

    @property
    def circuit(self) -> CircuitBreaker | None:
        return self._circuit

    # -------------------------------------------------------------- public API
    @asynccontextmanager
    async def request_scope(self) -> AsyncIterator[ProviderRouter]:
        """Scope one *user* request so at most one provider switch happens.

        Inside the scope the first successful provider is pinned, so subsequent
        tool-loop turns keep talking to the same provider and cannot switch a
        second time.
        """
        budget_token = _SWITCH_BUDGET.set(1)
        pinned_token = _PINNED_PROVIDER.set(None)
        self._last_route_var.set(None)
        try:
            yield self
        finally:
            _PINNED_PROVIDER.reset(pinned_token)
            _SWITCH_BUDGET.reset(budget_token)

    async def generate_text(self, request: TextGenerationRequest) -> TextGenerationResult:
        async def run(service: Any) -> TextGenerationResult:
            return await service.generate_text(request)

        return await self._dispatch(Capability.TEXT, run)

    async def generate_structured(
        self, request: StructuredGenerationRequest
    ) -> StructuredGenerationResult:
        async def run(service: Any) -> StructuredGenerationResult:
            return await service.generate_structured(request)

        return await self._dispatch(Capability.STRUCTURED, run)

    async def tool_turn(self, request: ToolTurnRequest) -> ModelTurn:
        async def run(service: Any) -> ModelTurn:
            return await service.tool_turn(request)

        return await self._dispatch(Capability.TOOL_CALLING, run)

    async def generate_multimodal(
        self, request: MultimodalGenerationRequest
    ) -> MultimodalGenerationResult:
        """Vision: routed by capability, so a text-only model can never receive an image."""

        async def run(service: Any) -> MultimodalGenerationResult:
            return await service.generate_multimodal(request)

        return await self._dispatch(Capability.VISION, run)

    # --------------------------------------------------------------- internals
    async def _dispatch(self, capability: Capability, operation: Any) -> Any:
        """Try the primary, then (once) the fallback if the failure allows it."""
        candidates = self._candidate_chain(capability)
        pinned = _PINNED_PROVIDER.get()
        if pinned is not None:
            # Prefer the provider that already served this request, but keep the
            # other candidates so a mid-request failure can still use the one
            # remaining switch.
            candidates = [item for item in candidates if item[0] == pinned] + [
                item for item in candidates if item[0] != pinned
            ]

        attempts: list[str] = []
        last_error: ApiError | None = None

        for index, (name, service) in enumerate(candidates):
            attempts.append(name)

            if not self._has_capacity(name, capability):
                logger.info("%s skipped: daily budget exhausted", name)
                # Overwrite, not `or`: the terminal error should describe the last
                # candidate considered, otherwise the user is told the wrong provider is
                # the problem.
                last_error = ApiError(
                    429,
                    ErrorCode.AI_QUOTA_EXCEEDED,
                    f"The {name} daily budget is exhausted.",
                    retryable=True,
                    fallback_eligible=True,
                )
                continue

            decision = await self._acquire_slot(name)
            if not decision.allowed:
                # Not called at all: no provider call, no switch budget spent, so the next
                # candidate still gets its chance. This is a *wait*, not a fault, so it is
                # reported as a rate limit carrying the breaker's remaining cooldown. Before
                # this it surfaced as a generic "provider error", which the app rendered as
                # "The analysis service had a problem" with no hint that retrying would work.
                logger.info("%s skipped: %s", name, decision.reason)
                last_error = ApiError(
                    429,
                    ErrorCode.AI_QUOTA_EXCEEDED,
                    f"The {name} provider is cooling down after repeated failures.",
                    retryable=True,
                    fallback_eligible=True,
                    details={"retry_after_seconds": decision.retry_after_seconds,
                             "all_cooling_down": True},
                )
                continue
            slot = decision.reason == "recovery_probe"

            try:
                result = await self._call_with_retry(name, service, operation, capability)
            except ApiError as error:
                if _is_circuit_failure(error):
                    self._record_failure(name, error)
                await self._release(name, slot)
                last_error = error
                if not is_fallback_eligible(error):
                    # Caller error, safety refusal or cancellation: never re-route.
                    raise
                if index >= len(candidates) - 1:
                    # Last candidate: fall through to the terminal error below.
                    break
                if _SWITCH_BUDGET.get() <= 0:
                    logger.warning(
                        "%s failed (%s) but the one-switch budget is spent",
                        name,
                        error.code,
                    )
                    raise
                _SWITCH_BUDGET.set(_SWITCH_BUDGET.get() - 1)
                logger.warning(
                    "primary %s failed (%s); switching to fallback", name, error.code
                )
                continue
            except asyncio.CancelledError:
                # Cancellation is never retried or re-routed.
                await self._release(name, slot)
                raise
            else:
                self._record_success(name)
                await self._release(name, slot)
                _PINNED_PROVIDER.set(name)
                self.last_route = RouteMetadata(
                    provider=name,
                    model=self._model_of(service, capability),
                    fallback_used=name != self._primary_name,
                    attempts=attempts,
                )
                return result

        raise self._terminal_error(attempts, last_error)

    def _candidate_chain(self, capability: Capability) -> list[tuple[str, Any]]:
        chain: list[tuple[str, Any]] = []
        if (
            self._primary is not None
            and bool(getattr(self._primary, "available", True))
            and supports(self._primary_name, capability)
        ):
            chain.append((self._primary_name, self._primary))
        if (
            self.fallback_enabled
            and self._fallback is not None
            and bool(getattr(self._fallback, "available", True))
            and supports(self._fallback_name, capability)
        ):
            chain.append((self._fallback_name, self._fallback))
        if not chain:
            raise ApiError(
                503,
                ErrorCode.AI_PROVIDERS_UNAVAILABLE,
                f"No configured provider supports the '{capability.value}' capability.",
            )
        return chain

    async def _call_with_retry(
        self, name: str, service: Any, operation: Any, capability: Capability
    ) -> Any:
        """One retry for transient failures; 429 is never retried."""
        self._record_request(name, service, capability)
        try:
            result = await operation(service)
        except ApiError as error:
            if not _is_transient(error) or not error.retryable:
                raise
            logger.info("%s transient failure (%s); one retry", name, error.code)
            self._record_request(name, service, capability)
            result = await operation(service)
            self._record_tokens(name, service, result, capability)
            return result
        else:
            self._record_tokens(name, service, result, capability)
            return result

    def _model_of(self, service: Any, capability: Capability) -> str:
        """The model actually used, which differs per capability on Groq.

        Vision on Groq runs on ``qwen/qwen3.8-27b`` while text runs on
        ``openai/gpt-oss-120b``; recording vision quota against the text model would
        understate the vision budget and mislabel ``/ai/status``.
        """
        if capability is Capability.VISION:
            vision = getattr(service, "vision_model_name", None)
            if vision:
                return str(vision)
        return str(getattr(service, "model_name", "unknown"))

    # ------------------------------------------------------------ quota guards
    def _has_capacity(self, provider: str, capability: Capability = Capability.TEXT) -> bool:
        if self._store is None or provider != self._fallback_name:
            return True
        if self._daily_request_budget is None and self._daily_token_budget is None:
            return True
        model = self._model_of(self._fallback, capability)
        usage = self._store.usage(provider, model)
        if self._daily_request_budget is not None and usage.requests >= self._daily_request_budget:
            return False
        if self._daily_token_budget is not None and usage.tokens >= self._daily_token_budget:
            return False
        return True

    def _record_request(
        self, provider: str, service: Any, capability: Capability = Capability.TEXT
    ) -> None:
        if self._store is None:
            return
        model = self._model_of(service, capability)
        self._store.record_request(provider, model)

    def _record_tokens(
        self,
        provider: str,
        service: Any,
        result: Any,
        capability: Capability = Capability.TEXT,
    ) -> None:
        if self._store is None:
            return
        usage = getattr(result, "usage", None)
        total = getattr(usage, "total_tokens", None) if usage else None
        if not total:
            return
        model = self._model_of(service, capability)
        self._store.add_tokens(provider, model, tokens=int(total))

    def _record_success(self, provider: str) -> None:
        if self._circuit is not None:
            self._circuit.record_success(provider)

    def _record_failure(self, provider: str, error: ApiError) -> None:
        if self._circuit is None:
            return
        retry_after = None
        details = getattr(error, "details", None) or {}
        raw = details.get("retry_after_seconds")
        if isinstance(raw, int):
            retry_after = raw
        self._circuit.record_failure(
            provider, failure_kind=error.code, retry_after_seconds=retry_after
        )

    async def _acquire_slot(self, provider: str) -> CircuitDecision:
        """Decide whether [provider] may be called.

        Returns the breaker's decision rather than a bare bool: the decision carries
        ``retry_after_seconds``, and dropping it is what made a cooling-down provider look
        like an unspecified "provider problem" instead of a wait.
        """
        if self._circuit is None:
            return CircuitDecision(True)
        return await self._circuit.check(provider)

    async def _release(self, provider: str, probe: bool) -> None:
        if probe and self._circuit is not None:
            await self._circuit.release_probe(provider)

    def _terminal_error(self, attempts: list[str], last_error: ApiError | None) -> ApiError:
        if last_error is None:
            return ApiError(
                503,
                ErrorCode.AI_PROVIDERS_UNAVAILABLE,
                "All configured AI providers are currently unavailable. No content was "
                "fabricated.",
                retryable=True,
                details={"attempts": attempts},
            )
        # Every candidate has been tried, so the code of the last failure is the real story.
        # Collapsing a 429 into "providers unavailable" was a reported defect: the client could
        # not tell a rate limit from an outage, and showed a generic "unavailable" message.
        details = dict(last_error.details)
        details["attempts"] = attempts
        if details.get("all_cooling_down"):
            # No provider was actually called: the user is waiting on a cooldown, not facing a
            # broken service. Say that plainly and keep the remaining wait.
            return ApiError(
                429,
                ErrorCode.AI_QUOTA_EXCEEDED,
                "Both AI providers are temporarily rate limited or cooling down after "
                "repeated failures. Try again shortly; no paid fallback is enabled.",
                retryable=True,
                details=details,
            )
        return ApiError(
            last_error.status_code,
            last_error.code,
            last_error.message,
            retryable=last_error.retryable,
            details=details,
        )

    # ------------------------------------------------------------------- status
    def status(self) -> dict[str, Any]:
        """Provider availability, capabilities and quota state for /ai/status."""
        providers: dict[str, Any] = {}
        for name, service in (
            (self._primary_name, self._primary),
            (self._fallback_name, self._fallback),
        ):
            if service is None:
                continue
            entry: dict[str, Any] = {
                "available": bool(getattr(service, "available", False)),
                "model": str(getattr(service, "model_name", "unknown")),
            }
            if self._circuit is not None:
                entry["circuit"] = self._circuit.snapshot(name)
            if self._store is not None:
                usage = self._store.usage(name, entry["model"])
                entry["usage"] = usage.as_dict()
                vision_model = getattr(service, "vision_model_name", None)
                if vision_model and vision_model != entry["model"]:
                    entry["vision_usage"] = self._store.usage(name, str(vision_model)).as_dict()
                budget = (
                    self._daily_request_budget if name == self._fallback_name else None
                )
                if budget:
                    entry["daily_request_budget"] = budget
                    entry["requests_remaining"] = max(budget - usage.requests, 0)
                if name == self._fallback_name and self._daily_token_budget:
                    entry["daily_token_budget"] = self._daily_token_budget
                    entry["tokens_remaining"] = max(
                        self._daily_token_budget - usage.tokens, 0
                    )
            providers[name] = entry
        return {
            "primary": self._primary_name,
            "fallback": self._fallback_name,
            "fallback_enabled": self.fallback_enabled,
            "providers": providers,
        }


def _is_transient(error: ApiError) -> bool:
    """Transient = worth exactly one more attempt at the same provider."""
    return error.code in (ErrorCode.AI_PROVIDER_ERROR, ErrorCode.AI_TIMEOUT)


def _is_circuit_failure(error: ApiError) -> bool:
    """Only transient/quota/availability faults should trip a provider circuit."""
    return error.code in {
        ErrorCode.AI_PROVIDER_ERROR,
        ErrorCode.AI_TIMEOUT,
        ErrorCode.AI_QUOTA_EXCEEDED,
        ErrorCode.AI_UNAVAILABLE,
    }
