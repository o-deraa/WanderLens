"""Fixed-window attempt throttling for registration and login.

Deliberately simple: a counter per ``(scope, key, window)`` in the same authentication
database, so limits survive a restart. Two keys are tracked for the same action — the
source IP and the (normalized) email — because either one alone is trivially evaded.

The source is the transport peer address. ``X-Forwarded-For`` is never trusted: this
backend binds to loopback and must not let a header forge a different identity.
"""

from __future__ import annotations

from dataclasses import dataclass
from datetime import UTC, datetime, timedelta

from app.services.auth.db import AuthStore, iso, utcnow


@dataclass(frozen=True)
class Limit:
    """Allow ``max_attempts`` failures within ``window_seconds``."""

    max_attempts: int
    window_seconds: int


#: Failures are what counts: a legitimate user rarely retries, so the ceiling can be low.
REGISTER_IP = Limit(max_attempts=10, window_seconds=3600)
REGISTER_EMAIL = Limit(max_attempts=5, window_seconds=3600)
LOGIN_IP = Limit(max_attempts=20, window_seconds=900)
LOGIN_EMAIL = Limit(max_attempts=8, window_seconds=900)


def window_start(limit: Limit, now: datetime | None = None) -> str:
    """Start of the current fixed window, aligned to the epoch."""
    moment = now or utcnow()
    seconds = int(moment.timestamp())
    aligned = seconds - (seconds % limit.window_seconds)
    return iso(datetime.fromtimestamp(aligned, tz=moment.tzinfo or UTC))


def retry_after_seconds(limit: Limit, now: datetime | None = None) -> int:
    """Seconds until the current window closes, at least 1."""
    moment = now or utcnow()
    remaining = limit.window_seconds - (int(moment.timestamp()) % limit.window_seconds)
    return max(int(remaining), 1)


def expiry_after(days: int) -> str:
    return iso(utcnow() + timedelta(days=days))


class Throttle:
    """Counts attempts in the auth database and reports when a limit is reached."""

    def __init__(self, store: AuthStore) -> None:
        self._store = store

    def exceeded(self, scope: str, key: str, limit: Limit) -> bool:
        return self._store.attempts(scope, key, window_start(limit)) >= limit.max_attempts

    def record(self, scope: str, key: str, limit: Limit) -> int:
        return self._store.bump_attempts(scope, key, window_start(limit))
