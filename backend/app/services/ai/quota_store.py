"""Persistent, provider-scoped quota accounting and circuit-breaker state.

Uses the standard library ``sqlite3`` (no new dependency). State survives a
backend restart, which matters because free-tier quotas are daily and a restart
must not silently reset the counters.

Counters are keyed by ``(provider, model, window)`` so Gemini and Groq never share
a budget, and so a model switch within a provider is tracked separately.

Every dispatched provider request is counted -- including retries and each
tool-loop iteration -- because each one consumes real provider quota.
"""

from __future__ import annotations

import sqlite3
import threading
from collections.abc import Iterator
from contextlib import contextmanager
from dataclasses import dataclass
from datetime import UTC, datetime, timedelta
from pathlib import Path

_SCHEMA = """
CREATE TABLE IF NOT EXISTS provider_usage (
    provider     TEXT NOT NULL,
    model        TEXT NOT NULL,
    window_start TEXT NOT NULL,
    requests     INTEGER NOT NULL DEFAULT 0,
    tokens       INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (provider, model, window_start)
);

CREATE TABLE IF NOT EXISTS circuit_state (
    provider            TEXT PRIMARY KEY,
    consecutive_failures INTEGER NOT NULL DEFAULT 0,
    open_until          TEXT,
    last_failure_kind   TEXT
);
"""


@dataclass(frozen=True)
class UsageSnapshot:
    """Point-in-time usage for one provider/model."""

    provider: str
    model: str
    requests: int
    tokens: int
    window_start: str

    def as_dict(self) -> dict[str, object]:
        return {
            "provider": self.provider,
            "model": self.model,
            "requests": self.requests,
            "tokens": self.tokens,
            "window_start": self.window_start,
        }


@dataclass(frozen=True)
class CircuitSnapshot:
    """Circuit-breaker state for one provider."""

    provider: str
    consecutive_failures: int
    open_until: str | None
    last_failure_kind: str | None

    def is_open(self, now: datetime | None = None) -> bool:
        if self.open_until is None:
            return False
        moment = now or datetime.now(UTC)
        return _parse(self.open_until) > moment

    def seconds_remaining(self, now: datetime | None = None) -> int:
        if self.open_until is None:
            return 0
        moment = now or datetime.now(UTC)
        remaining = (_parse(self.open_until) - moment).total_seconds()
        return max(int(remaining), 0)


def _parse(value: str) -> datetime:
    parsed = datetime.fromisoformat(value)
    return parsed if parsed.tzinfo else parsed.replace(tzinfo=UTC)


def _utc_day_start(now: datetime | None = None) -> datetime:
    moment = now or datetime.now(UTC)
    return moment.replace(hour=0, minute=0, second=0, microsecond=0)


class QuotaStore:
    """SQLite-backed provider quota + circuit state.

    For file-backed stores a short-lived connection is opened per operation, so
    the store is safe to use from any thread or event loop without sharing a
    connection across ``asyncio`` tasks. An in-memory store keeps one connection
    alive, because a new ``:memory:`` connection would get a fresh empty database.
    """

    def __init__(self, path: str | Path = "backend_quota.sqlite3") -> None:
        self._path = str(path)
        self._lock = threading.Lock()
        self._memory_conn: sqlite3.Connection | None = None
        if self._path == ":memory:":
            self._memory_conn = sqlite3.connect(
                ":memory:", timeout=5.0, check_same_thread=False
            )
            self._memory_conn.row_factory = sqlite3.Row
            self._memory_conn.executescript(_SCHEMA)
            self._memory_conn.commit()
            return
        parent = Path(self._path).parent
        if str(parent) not in ("", "."):
            parent.mkdir(parents=True, exist_ok=True)
        with self._connect() as conn:
            conn.executescript(_SCHEMA)

    @contextmanager
    def _connect(self) -> Iterator[sqlite3.Connection]:
        with self._lock:
            if self._memory_conn is not None:
                try:
                    yield self._memory_conn
                    self._memory_conn.commit()
                except sqlite3.Error:
                    self._memory_conn.rollback()
                    raise
                return
            conn = sqlite3.connect(self._path, timeout=5.0)
            try:
                conn.row_factory = sqlite3.Row
                yield conn
                conn.commit()
            finally:
                conn.close()

    # ------------------------------------------------------------------ usage
    def record_request(
        self,
        provider: str,
        model: str,
        *,
        tokens: int = 0,
        now: datetime | None = None,
    ) -> UsageSnapshot:
        """Count one dispatched request (and any tokens it consumed)."""
        window = _utc_day_start(now).isoformat()
        with self._connect() as conn:
            conn.execute(
                """
                INSERT INTO provider_usage (provider, model, window_start, requests, tokens)
                VALUES (?, ?, ?, 1, ?)
                ON CONFLICT(provider, model, window_start) DO UPDATE SET
                    requests = requests + 1,
                    tokens   = tokens + excluded.tokens
                """,
                (provider, model, window, max(tokens, 0)),
            )
            row = conn.execute(
                "SELECT * FROM provider_usage WHERE provider=? AND model=? AND window_start=?",
                (provider, model, window),
            ).fetchone()
        return UsageSnapshot(
            provider=row["provider"],
            model=row["model"],
            requests=row["requests"],
            tokens=row["tokens"],
            window_start=row["window_start"],
        )

    def add_tokens(
        self,
        provider: str,
        model: str,
        *,
        tokens: int,
        now: datetime | None = None,
    ) -> UsageSnapshot:
        """Add tokens after a response arrives (request already counted)."""
        window = _utc_day_start(now).isoformat()
        with self._connect() as conn:
            conn.execute(
                """
                INSERT INTO provider_usage (provider, model, window_start, requests, tokens)
                VALUES (?, ?, ?, 0, ?)
                ON CONFLICT(provider, model, window_start) DO UPDATE SET
                    tokens = tokens + excluded.tokens
                """,
                (provider, model, window, max(tokens, 0)),
            )
            row = conn.execute(
                "SELECT * FROM provider_usage WHERE provider=? AND model=? AND window_start=?",
                (provider, model, window),
            ).fetchone()
        return UsageSnapshot(
            provider=row["provider"],
            model=row["model"],
            requests=row["requests"],
            tokens=row["tokens"],
            window_start=row["window_start"],
        )

    def usage(self, provider: str, model: str, *, now: datetime | None = None) -> UsageSnapshot:
        window = _utc_day_start(now).isoformat()
        with self._connect() as conn:
            row = conn.execute(
                "SELECT * FROM provider_usage WHERE provider=? AND model=? AND window_start=?",
                (provider, model, window),
            ).fetchone()
        if row is None:
            return UsageSnapshot(provider, model, 0, 0, window)
        return UsageSnapshot(
            provider=row["provider"],
            model=row["model"],
            requests=row["requests"],
            tokens=row["tokens"],
            window_start=row["window_start"],
        )

    def all_usage(self, *, now: datetime | None = None) -> list[UsageSnapshot]:
        window = _utc_day_start(now).isoformat()
        with self._connect() as conn:
            rows = conn.execute(
                "SELECT * FROM provider_usage WHERE window_start=? ORDER BY provider, model",
                (window,),
            ).fetchall()
        return [
            UsageSnapshot(
                provider=row["provider"],
                model=row["model"],
                requests=row["requests"],
                tokens=row["tokens"],
                window_start=row["window_start"],
            )
            for row in rows
        ]

    def reset_usage(self) -> None:
        with self._connect() as conn:
            conn.execute("DELETE FROM provider_usage")

    # ---------------------------------------------------------------- circuit
    def circuit(self, provider: str) -> CircuitSnapshot:
        with self._connect() as conn:
            row = conn.execute(
                "SELECT * FROM circuit_state WHERE provider=?", (provider,)
            ).fetchone()
        if row is None:
            return CircuitSnapshot(provider, 0, None, None)
        return CircuitSnapshot(
            provider=row["provider"],
            consecutive_failures=row["consecutive_failures"],
            open_until=row["open_until"],
            last_failure_kind=row["last_failure_kind"],
        )

    def record_failure(
        self,
        provider: str,
        *,
        threshold: int,
        cooldown_seconds: int,
        failure_kind: str | None = None,
        retry_after_seconds: int | None = None,
        now: datetime | None = None,
    ) -> CircuitSnapshot:
        """Count a transient failure and open the circuit at the threshold.

        ``retry_after_seconds`` (from a provider ``Retry-After`` header or a known
        quota-reset time) wins over the default cooldown when it is longer.
        """
        moment = now or datetime.now(UTC)
        with self._connect() as conn:
            row = conn.execute(
                "SELECT * FROM circuit_state WHERE provider=?", (provider,)
            ).fetchone()
            prev_failures = row["consecutive_failures"] if row is not None else 0
            prev_open_until = row["open_until"] if row is not None else None
            failures = prev_failures + 1
            open_until: str | None = prev_open_until
            if failures >= threshold:
                cooldown = max(cooldown_seconds, retry_after_seconds or 0)
                open_until = (moment + timedelta(seconds=cooldown)).isoformat()
            conn.execute(
                """
                INSERT INTO circuit_state
                    (provider, consecutive_failures, open_until, last_failure_kind)
                VALUES (?, ?, ?, ?)
                ON CONFLICT(provider) DO UPDATE SET
                    consecutive_failures = excluded.consecutive_failures,
                    open_until           = excluded.open_until,
                    last_failure_kind    = excluded.last_failure_kind
                """,
                (provider, failures, open_until, failure_kind),
            )
        return CircuitSnapshot(provider, failures, open_until, failure_kind)

    def record_success(self, provider: str) -> CircuitSnapshot:
        with self._connect() as conn:
            conn.execute(
                """
                INSERT INTO circuit_state
                    (provider, consecutive_failures, open_until, last_failure_kind)
                VALUES (?, 0, NULL, NULL)
                ON CONFLICT(provider) DO UPDATE SET
                    consecutive_failures = 0,
                    open_until           = NULL,
                    last_failure_kind    = NULL
                """,
                (provider,),
            )
        return CircuitSnapshot(provider, 0, None, None)

    def reset_circuits(self) -> None:
        with self._connect() as conn:
            conn.execute("DELETE FROM circuit_state")

    def close(self) -> None:
        """No persistent handle is kept; provided for symmetry with other services."""
