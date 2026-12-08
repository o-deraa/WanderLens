"""In-process request budget and bounded concurrency.

The free tier has hard per-minute/day quotas. This guard stops WanderLens from
burning them: at most ``max_concurrency`` provider calls run at once and at
most ``max_requests`` are allowed per process lifetime. There is no paid
fallback -- once the budget is gone the AI feature reports itself unavailable
until the backend is restarted.
"""

from __future__ import annotations

import asyncio


class RequestBudgetExhausted(RuntimeError):
    """The configured lifetime request budget has been consumed."""

    def __init__(self, max_requests: int) -> None:
        super().__init__(
            f"Local AI request budget of {max_requests} requests is exhausted. "
            "Restart the backend to reset it."
        )
        self.max_requests = max_requests


class RequestBudget:
    """Async concurrency limiter with a hard request ceiling."""

    def __init__(self, max_requests: int, max_concurrency: int) -> None:
        if max_requests <= 0:
            raise ValueError("max_requests must be positive")
        if max_concurrency <= 0:
            raise ValueError("max_concurrency must be positive")
        self._max_requests = max_requests
        self._max_concurrency = max_concurrency
        self._used = 0
        self._semaphore = asyncio.Semaphore(max_concurrency)
        self._lock = asyncio.Lock()

    @property
    def max_requests(self) -> int:
        return self._max_requests

    @property
    def max_concurrency(self) -> int:
        return self._max_concurrency

    @property
    def used(self) -> int:
        return self._used

    @property
    def remaining(self) -> int:
        return max(self._max_requests - self._used, 0)

    def exhausted(self) -> bool:
        return self.remaining == 0

    async def acquire(self) -> None:
        """Reserve one request and a concurrency slot.

        Raises:
            RequestBudgetExhausted: when the lifetime request ceiling is reached.
        """
        async with self._lock:
            if self._used >= self._max_requests:
                raise RequestBudgetExhausted(self._max_requests)
            self._used += 1
        try:
            await self._semaphore.acquire()
        except BaseException:  # pragma: no cover - cancellation path
            async with self._lock:
                self._used -= 1
            raise

    def release(self) -> None:
        self._semaphore.release()

    async def __aenter__(self) -> RequestBudget:
        await self.acquire()
        return self

    async def __aexit__(self, *_exc: object) -> None:
        self.release()
