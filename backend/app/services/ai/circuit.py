"""Circuit breaker guarding each AI provider.

* Opens after ``threshold`` consecutive transient failures.
* Stays open for ``cooldown`` seconds, or longer when the provider sent a
  ``Retry-After`` / known quota-reset hint.
* Allows at most **one** recovery probe at a time, so a burst of concurrent
  requests cannot produce a retry storm when the cooldown expires.
"""

from __future__ import annotations

import asyncio
import logging
from dataclasses import dataclass

from app.services.ai.quota_store import QuotaStore

logger = logging.getLogger(__name__)


@dataclass(frozen=True)
class CircuitDecision:
    """Whether a provider may be called right now."""

    allowed: bool
    reason: str | None = None
    retry_after_seconds: int | None = None


class CircuitBreaker:
    """Per-provider breaker backed by the persistent :class:`QuotaStore`."""

    def __init__(
        self,
        store: QuotaStore,
        *,
        threshold: int = 3,
        cooldown_seconds: int = 300,
    ) -> None:
        self._store = store
        self._threshold = threshold
        self._cooldown = cooldown_seconds
        #: Providers with an in-flight recovery probe.
        self._probing: set[str] = set()
        self._lock = asyncio.Lock()

    @property
    def threshold(self) -> int:
        return self._threshold

    @property
    def cooldown_seconds(self) -> int:
        return self._cooldown

    async def check(self, provider: str) -> CircuitDecision:
        """Decide whether ``provider`` may be used.

        * Healthy (never failed, or reset): allowed.
        * Cooldown still running: blocked, with the remaining seconds.
        * Cooldown elapsed but the circuit is still tripped (half-open): exactly
          one recovery probe is allowed; concurrent callers are blocked so a
          burst cannot become a retry storm.
        """
        state = self._store.circuit(provider)
        if state.open_until is None:
            return CircuitDecision(True)
        if state.is_open():
            return CircuitDecision(
                False,
                reason="circuit_open",
                retry_after_seconds=state.seconds_remaining(),
            )

        # Half-open: allow a single probe.
        async with self._lock:
            if provider in self._probing:
                return CircuitDecision(
                    False,
                    reason="recovery_probe_in_flight",
                    retry_after_seconds=self._cooldown,
                )
            self._probing.add(provider)
        logger.info("circuit half-open for %s; allowing one recovery probe", provider)
        return CircuitDecision(True, reason="recovery_probe")

    async def release_probe(self, provider: str) -> None:
        """Release the probe slot once the probe attempt finished."""
        async with self._lock:
            self._probing.discard(provider)

    def record_success(self, provider: str) -> None:
        self._store.record_success(provider)

    def record_failure(
        self,
        provider: str,
        *,
        failure_kind: str | None = None,
        retry_after_seconds: int | None = None,
    ):
        state = self._store.record_failure(
            provider,
            threshold=self._threshold,
            cooldown_seconds=self._cooldown,
            failure_kind=failure_kind,
            retry_after_seconds=retry_after_seconds,
        )
        if state.is_open():
            logger.warning(
                "circuit opened for %s after %d consecutive failures (%ss)",
                provider,
                state.consecutive_failures,
                state.seconds_remaining(),
            )
        return state

    def is_open(self, provider: str) -> bool:
        return self._store.circuit(provider).is_open()

    def snapshot(self, provider: str) -> dict[str, object]:
        state = self._store.circuit(provider)
        return {
            "open": state.is_open(),
            "consecutive_failures": state.consecutive_failures,
            "cooldown_remaining_seconds": state.seconds_remaining(),
            "last_failure_kind": state.last_failure_kind,
        }
