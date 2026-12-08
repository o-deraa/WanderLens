"""Endpoint-specific Geoapify credit accounting for the backend.

IMPORTANT — shared quota limitation: the Geoapify free tier meters credits per
**account**, not per client. The Android app keeps its own key and the backend
has its own key, but both belong to the same account, so the same daily credit
pool is consumed by both. The backend therefore keeps a deliberately
conservative local ceiling (``GEOAPIFY_DAILY_CREDIT_BUDGET``, default 500 of the
3,000 daily credits) and leaves the remainder to the app. The local counter can
only see backend traffic; it cannot see credits spent by the Android app, so the
real remaining balance is always lower than reported here.

Credits are estimated at 1 per request, matching the existing Android
``QuotaTracker`` convention. There is no paid overage path.
"""

from __future__ import annotations

import threading
from collections import defaultdict
from datetime import UTC, date, datetime


class GeoapifyBudgetExhausted(RuntimeError):
    """The backend's conservative daily credit budget is spent."""

    def __init__(self, budget: int) -> None:
        super().__init__(
            f"Backend Geoapify budget of {budget} estimated credits is exhausted for "
            "today. The app's own key draws on the same account quota."
        )
        self.budget = budget


class GeoapifyBudget:
    """Thread-safe, per-UTC-day, per-endpoint credit counter."""

    def __init__(self, daily_credit_budget: int) -> None:
        if daily_credit_budget <= 0:
            raise ValueError("daily_credit_budget must be positive")
        self._budget = daily_credit_budget
        self._lock = threading.Lock()
        self._day: date = datetime.now(UTC).date()
        self._used = 0
        self._by_endpoint: dict[str, int] = defaultdict(int)

    @property
    def budget(self) -> int:
        return self._budget

    @property
    def used(self) -> int:
        with self._lock:
            self._roll_over()
            return self._used

    @property
    def remaining(self) -> int:
        return max(self._budget - self.used, 0)

    def usage_by_endpoint(self) -> dict[str, int]:
        with self._lock:
            self._roll_over()
            return dict(self._by_endpoint)

    def exhausted(self) -> bool:
        return self.remaining <= 0

    def can_afford(self, credits: int = 1) -> bool:
        return self.remaining >= credits

    def charge(self, endpoint: str, credits: int = 1) -> None:
        """Reserve credits before a request. Raises when the budget is spent."""
        with self._lock:
            self._roll_over()
            if self._used + credits > self._budget:
                raise GeoapifyBudgetExhausted(self._budget)
            self._used += credits
            self._by_endpoint[endpoint] += credits

    def reset(self) -> None:
        with self._lock:
            self._day = datetime.now(UTC).date()
            self._used = 0
            self._by_endpoint.clear()

    def _roll_over(self) -> None:
        today = datetime.now(UTC).date()
        if today != self._day:
            self._day = today
            self._used = 0
            self._by_endpoint.clear()
