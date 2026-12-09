"""Persistent account storage.

A **separate** SQLite database from the provider quota file: accounts must never be
collateral damage of a quota reset, and deleting an account must never refund provider
budget.

Rules kept here on purpose:

* versioned schema via ``PRAGMA user_version`` with an explicit migration list — no
  destructive fallback and no automatic reset on startup;
* foreign keys enforced on every connection;
* one transaction per logical write (a user cannot exist without its first session);
* parameterized SQL only.

The standard library is enough: no ORM, no new dependency.
"""

from __future__ import annotations

import sqlite3
import threading
import uuid
from collections.abc import Iterator
from contextlib import contextmanager
from dataclasses import dataclass
from datetime import UTC, datetime
from pathlib import Path

#: Bump this and add a migration below whenever the schema changes. Never edit a
#: shipped migration: existing accounts must survive the upgrade.
SCHEMA_VERSION = 1

_MIGRATION_V1 = """
CREATE TABLE IF NOT EXISTS users (
    id            TEXT PRIMARY KEY,
    email         TEXT NOT NULL UNIQUE,
    password_hash TEXT NOT NULL,
    created_at    TEXT NOT NULL,
    updated_at    TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS auth_sessions (
    id         TEXT PRIMARY KEY,
    user_id    TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash TEXT NOT NULL UNIQUE,
    created_at TEXT NOT NULL,
    expires_at TEXT NOT NULL,
    revoked_at TEXT
);

CREATE INDEX IF NOT EXISTS idx_auth_sessions_user ON auth_sessions(user_id);
CREATE INDEX IF NOT EXISTS idx_auth_sessions_expiry ON auth_sessions(expires_at);

CREATE TABLE IF NOT EXISTS auth_throttle (
    scope        TEXT NOT NULL,
    key          TEXT NOT NULL,
    window_start TEXT NOT NULL,
    attempts     INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (scope, key, window_start)
);
"""

#: target version -> DDL. Each migration runs exactly once, in ascending order.
_MIGRATIONS: dict[int, str] = {1: _MIGRATION_V1}


def utcnow() -> datetime:
    return datetime.now(UTC)


def iso(moment: datetime) -> str:
    """Stored timestamp format. Fixed width, so it is also sortable."""
    return moment.astimezone(UTC).isoformat(timespec="microseconds")


def parse_iso(value: str) -> datetime:
    parsed = datetime.fromisoformat(value)
    return parsed if parsed.tzinfo else parsed.replace(tzinfo=UTC)


@dataclass(frozen=True)
class UserRecord:
    id: str
    email: str
    password_hash: str
    created_at: str
    updated_at: str

    @property
    def created_at_datetime(self) -> datetime:
        return parse_iso(self.created_at)


@dataclass(frozen=True)
class SessionRecord:
    id: str
    user_id: str
    created_at: str
    expires_at: str
    revoked_at: str | None

    def is_active(self, now: datetime | None = None) -> bool:
        if self.revoked_at is not None:
            return False
        return parse_iso(self.expires_at) > (now or utcnow())


class AuthStore:
    """File-backed SQLite store for users, sessions and throttle counters.

    A short-lived connection is opened per operation, so the store is safe from any
    thread or event loop without sharing a connection across ``asyncio`` tasks. An
    in-memory store keeps one connection alive, because a fresh ``:memory:`` connection
    would get an empty database.
    """

    def __init__(self, path: str | Path = "backend_auth.sqlite3") -> None:
        self._path = str(path)
        self._lock = threading.Lock()
        self._memory_conn: sqlite3.Connection | None = None
        if self._path == ":memory:":
            self._memory_conn = sqlite3.connect(
                ":memory:", timeout=5.0, check_same_thread=False
            )
            self._memory_conn.row_factory = sqlite3.Row
            self._memory_conn.execute("PRAGMA foreign_keys = ON")
        else:
            parent = Path(self._path).parent
            if str(parent) not in ("", "."):
                parent.mkdir(parents=True, exist_ok=True)
        self.initialize()

    # ------------------------------------------------------------------ plumbing
    @contextmanager
    def _connect(self) -> Iterator[sqlite3.Connection]:
        if self._memory_conn is not None:
            yield self._memory_conn
            return
        conn = sqlite3.connect(self._path, timeout=5.0)
        conn.row_factory = sqlite3.Row
        conn.execute("PRAGMA foreign_keys = ON")
        try:
            yield conn
            conn.commit()
        except Exception:
            conn.rollback()
            raise
        finally:
            conn.close()

    def initialize(self) -> None:
        """Apply pending migrations. Existing accounts are never dropped."""
        with self._lock, self._connect() as conn:
            current = int(conn.execute("PRAGMA user_version").fetchone()[0])
            for version in sorted(_MIGRATIONS):
                if version <= current:
                    continue
                conn.executescript(_MIGRATIONS[version])
                # PRAGMA does not accept parameters; the value is from our own table.
                conn.execute(f"PRAGMA user_version = {version}")
            if self._memory_conn is not None:
                conn.commit()

    @property
    def schema_version(self) -> int:
        with self._connect() as conn:
            return int(conn.execute("PRAGMA user_version").fetchone()[0])

    # --------------------------------------------------------------------- users
    def create_user(self, email: str, password_hash: str) -> UserRecord:
        """Insert a user. Raises ``sqlite3.IntegrityError`` on a duplicate email."""
        now = iso(utcnow())
        user_id = str(uuid.uuid4())
        with self._lock, self._connect() as conn:
            conn.execute(
                "INSERT INTO users (id, email, password_hash, created_at, updated_at) "
                "VALUES (?, ?, ?, ?, ?)",
                (user_id, email, password_hash, now, now),
            )
        return UserRecord(user_id, email, password_hash, now, now)

    def user_by_email(self, email: str) -> UserRecord | None:
        with self._connect() as conn:
            row = conn.execute(
                "SELECT * FROM users WHERE email = ?", (email,)
            ).fetchone()
        return _user(row) if row else None

    def user_by_id(self, user_id: str) -> UserRecord | None:
        with self._connect() as conn:
            row = conn.execute("SELECT * FROM users WHERE id = ?", (user_id,)).fetchone()
        return _user(row) if row else None

    def update_password(self, user_id: str, password_hash: str) -> None:
        with self._lock, self._connect() as conn:
            conn.execute(
                "UPDATE users SET password_hash = ?, updated_at = ? WHERE id = ?",
                (password_hash, iso(utcnow()), user_id),
            )

    # ------------------------------------------------------------------ sessions
    def create_session(self, user_id: str, token_hash: str, expires_at: str) -> SessionRecord:
        session_id = str(uuid.uuid4())
        created = iso(utcnow())
        with self._lock, self._connect() as conn:
            conn.execute(
                "INSERT INTO auth_sessions "
                "(id, user_id, token_hash, created_at, expires_at, revoked_at) "
                "VALUES (?, ?, ?, ?, ?, NULL)",
                (session_id, user_id, token_hash, created, expires_at),
            )
        return SessionRecord(session_id, user_id, created, expires_at, None)

    def session_by_token_hash(self, token_hash: str) -> SessionRecord | None:
        with self._connect() as conn:
            row = conn.execute(
                "SELECT * FROM auth_sessions WHERE token_hash = ?", (token_hash,)
            ).fetchone()
        return _session(row) if row else None

    def revoke_session(self, session_id: str) -> None:
        with self._lock, self._connect() as conn:
            conn.execute(
                "UPDATE auth_sessions SET revoked_at = ? "
                "WHERE id = ? AND revoked_at IS NULL",
                (iso(utcnow()), session_id),
            )

    def revoke_user_sessions(self, user_id: str, *, keep_session_id: str | None = None) -> None:
        """Revoke every active session for a user, optionally keeping the current one."""
        now = iso(utcnow())
        with self._lock, self._connect() as conn:
            if keep_session_id is None:
                conn.execute(
                    "UPDATE auth_sessions SET revoked_at = ? "
                    "WHERE user_id = ? AND revoked_at IS NULL",
                    (now, user_id),
                )
            else:
                conn.execute(
                    "UPDATE auth_sessions SET revoked_at = ? "
                    "WHERE user_id = ? AND revoked_at IS NULL AND id != ?",
                    (now, user_id, keep_session_id),
                )

    # ------------------------------------------------------------------ throttle
    def bump_attempts(self, scope: str, key: str, window_start: str) -> int:
        """Count one attempt in the current window and return the running total."""
        with self._lock, self._connect() as conn:
            conn.execute(
                "INSERT INTO auth_throttle (scope, key, window_start, attempts) "
                "VALUES (?, ?, ?, 1) "
                "ON CONFLICT(scope, key, window_start) "
                "DO UPDATE SET attempts = attempts + 1",
                (scope, key, window_start),
            )
            row = conn.execute(
                "SELECT attempts FROM auth_throttle "
                "WHERE scope = ? AND key = ? AND window_start = ?",
                (scope, key, window_start),
            ).fetchone()
        return int(row["attempts"]) if row else 0

    def attempts(self, scope: str, key: str, window_start: str) -> int:
        with self._connect() as conn:
            row = conn.execute(
                "SELECT attempts FROM auth_throttle "
                "WHERE scope = ? AND key = ? AND window_start = ?",
                (scope, key, window_start),
            ).fetchone()
        return int(row["attempts"]) if row else 0


def _user(row: sqlite3.Row) -> UserRecord:
    return UserRecord(
        id=row["id"],
        email=row["email"],
        password_hash=row["password_hash"],
        created_at=row["created_at"],
        updated_at=row["updated_at"],
    )


def _session(row: sqlite3.Row) -> SessionRecord:
    return SessionRecord(
        id=row["id"],
        user_id=row["user_id"],
        created_at=row["created_at"],
        expires_at=row["expires_at"],
        revoked_at=row["revoked_at"],
    )
