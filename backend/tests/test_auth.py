"""Authentication tests (P10.1).

Covered: registration and normalized-email uniqueness, password policy and Argon2id
hashing, login success and failure, session issuance/expiry/revocation, logout,
password change invalidating old sessions, throttling, protected endpoint access,
persistence across a restart, and redaction.

Every database here is an isolated temporary file, and no test uses a real credential.
"""

from __future__ import annotations

import logging
import sqlite3
import tempfile
from collections.abc import Iterator
from contextlib import closing
from datetime import timedelta
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from app.config import Settings
from app.core.errors import ErrorCode
from app.main import create_app
from app.services.auth.db import AuthStore, iso, utcnow
from app.services.auth.security import (
    SESSION_LIFETIME_DAYS,
    hash_password_sync,
    mint_token,
    normalize_email,
    token_hash,
    validate_password,
)
from app.services.auth.service import AuthService
from app.services.auth.throttle import expiry_after

PASSWORD = "correct horse battery staple"
NEW_PASSWORD = "another long passphrase for tests"


@pytest.fixture
def auth_db() -> Iterator[Path]:
    """An isolated on-disk auth database, removed afterwards."""
    with tempfile.TemporaryDirectory() as tmp:
        yield Path(tmp) / "auth_test.sqlite3"


@pytest.fixture
def client(auth_db: Path) -> Iterator[TestClient]:
    app = create_app(_settings(auth_db))
    with TestClient(app) as client:
        yield client


def _settings(db: Path) -> Settings:
    return Settings(
        _env_file=None,  # type: ignore[call-arg]
        gemini_api_key=None,
        geoapify_api_key=None,
        auth_db_path=str(db),
        environment="test",
        log_level="WARNING",
    )


def register(client: TestClient, email: str = "Traveler@Example.COM", password: str = PASSWORD):
    return client.post("/api/v1/auth/register", json={"email": email, "password": password})


def login(client: TestClient, email: str = "Traveler@Example.COM", password: str = PASSWORD):
    return client.post("/api/v1/auth/login", json={"email": email, "password": password})


def bearer(token: str) -> dict[str, str]:
    return {"Authorization": f"Bearer {token}"}


# ------------------------------------------------------------------- registration

def test_register_creates_account_and_issues_a_session(client: TestClient) -> None:
    response = register(client)

    assert response.status_code == 201
    body = response.json()
    assert body["token_type"] == "bearer"
    assert len(body["token"]) >= 40
    # The email is stored normalized: lower case after trimming.
    assert body["user"]["email"] == "traveler@example.com"
    assert body["user"]["id"]
    assert "password" not in response.text.lower() or "password_changed" not in response.text


def test_register_never_returns_hashes(client: TestClient) -> None:
    body = register(client).json()

    assert set(body) == {"token", "token_type", "expires_at", "user"}
    assert set(body["user"]) == {"id", "email", "created_at", "updated_at"}


def test_normalized_email_is_unique(client: TestClient) -> None:
    assert register(client, "Traveler@Example.COM").status_code == 201
    duplicate = register(client, "  traveler@example.com  ")

    assert duplicate.status_code == 409
    assert duplicate.json()["error"]["code"] == ErrorCode.EMAIL_ALREADY_REGISTERED


def test_register_rejects_a_short_password(client: TestClient) -> None:
    response = register(client, password="short")

    assert response.status_code == 422
    assert response.json()["error"]["code"] == ErrorCode.INVALID_REQUEST


def test_register_rejects_an_overlong_password(client: TestClient) -> None:
    response = register(client, password="x" * 200)

    assert response.status_code == 422


def test_register_accepts_a_unicode_passphrase_with_spaces(client: TestClient) -> None:
    response = register(client, password="kata sandi yang panjang ñ 日本")

    assert response.status_code == 201


def test_register_rejects_a_malformed_email(client: TestClient) -> None:
    assert register(client, "not-an-email").status_code == 422


def test_register_forbids_extra_fields(client: TestClient) -> None:
    response = client.post(
        "/api/v1/auth/register",
        json={"email": "a@b.co", "password": PASSWORD, "is_admin": True},
    )

    assert response.status_code == 422


# ---------------------------------------------------------------------- passwords

def test_common_password_is_rejected() -> None:
    with pytest.raises(Exception) as excinfo:
        validate_password("123456789012345")

    assert excinfo.value.code == ErrorCode.INVALID_REQUEST


def test_passwords_are_never_truncated() -> None:
    long_passphrase = "a" * 128
    assert validate_password(long_passphrase) == long_passphrase


def test_hash_is_argon2id_and_salted() -> None:
    first = hash_password_sync(PASSWORD)
    second = hash_password_sync(PASSWORD)

    assert first.startswith("$argon2id$")
    assert "$m=19456,t=2,p=1$" in first
    # Library-generated random salt: the same password never hashes the same twice.
    assert first != second


def test_stored_password_is_a_hash_not_the_password(auth_db: Path) -> None:
    store = AuthStore(auth_db)
    store.create_user("x@example.com", hash_password_sync(PASSWORD))

    with closing(sqlite3.connect(auth_db)) as conn:
        row = conn.execute("SELECT password_hash FROM users").fetchone()

    assert PASSWORD not in row[0]
    assert row[0].startswith("$argon2id$")


def test_email_normalization_is_case_and_whitespace_insensitive() -> None:
    assert normalize_email("  Foo@Bar.COM ") == normalize_email("foo@bar.com")


# --------------------------------------------------------------------------- login

def test_login_success_returns_a_fresh_session(client: TestClient) -> None:
    first = register(client).json()["token"]
    response = login(client)

    assert response.status_code == 200
    assert response.json()["token"] != first
    assert response.json()["user"]["email"] == "traveler@example.com"


def test_login_accepts_any_email_casing(client: TestClient) -> None:
    register(client, "Traveler@Example.COM")
    assert login(client, "TRAVELER@example.com").status_code == 200


def test_login_with_wrong_password_is_401_and_does_not_reveal_existence(
    client: TestClient,
) -> None:
    register(client)
    response = login(client, password="a-wrong-but-long-password")

    assert response.status_code == 401
    assert response.json()["error"]["code"] == ErrorCode.INVALID_CREDENTIALS


def test_login_for_unknown_email_is_the_same_401(client: TestClient) -> None:
    response = login(client, "nobody@example.com")

    assert response.status_code == 401
    assert response.json()["error"]["code"] == ErrorCode.INVALID_CREDENTIALS


# ------------------------------------------------------------------------ sessions

def test_me_returns_the_authenticated_account(client: TestClient) -> None:
    token = register(client).json()["token"]
    response = client.get("/api/v1/auth/me", headers=bearer(token))

    assert response.status_code == 200
    assert response.json()["email"] == "traveler@example.com"


def test_me_without_a_token_is_401(client: TestClient) -> None:
    response = client.get("/api/v1/auth/me")

    assert response.status_code == 401
    assert response.json()["error"]["code"] == ErrorCode.UNAUTHENTICATED


def test_malformed_and_unknown_tokens_are_401(client: TestClient) -> None:
    assert client.get("/api/v1/auth/me", headers=bearer("nonsense")).status_code == 401
    assert client.get(
        "/api/v1/auth/me", headers={"Authorization": "Basic dXNlcjpwYXNz"}
    ).status_code == 401


def test_session_token_is_stored_only_as_a_hash(auth_db: Path) -> None:
    token = mint_token()
    store = AuthStore(auth_db)
    user = store.create_user("y@example.com", hash_password_sync(PASSWORD))
    store.create_session(user.id, token_hash(token), expiry_after(SESSION_LIFETIME_DAYS))

    with closing(sqlite3.connect(auth_db)) as conn:
        stored = conn.execute("SELECT token_hash FROM auth_sessions").fetchone()[0]

    assert stored != token
    assert len(stored) == 64


def test_expired_session_is_rejected(client: TestClient) -> None:
    token = register(client).json()["token"]
    store = client.app.state.auth_store  # type: ignore[attr-defined]
    session = store.session_by_token_hash(token_hash(token))
    # Rewrite the expiry to the past, exactly as an aged session would be.
    store.create_session(  # a second, expired session for the same user
        session.user_id, token_hash("expired-token"), iso(utcnow() - timedelta(days=1))
    )

    response = client.get("/api/v1/auth/me", headers=bearer("expired-token"))

    assert response.status_code == 401
    assert response.json()["error"]["code"] == ErrorCode.SESSION_EXPIRED


def test_logout_revokes_the_session(client: TestClient) -> None:
    token = register(client).json()["token"]

    assert client.post("/api/v1/auth/logout", headers=bearer(token)).status_code == 200
    assert client.get("/api/v1/auth/me", headers=bearer(token)).status_code == 401


def test_logout_is_idempotent_from_the_client_view(client: TestClient) -> None:
    token = register(client).json()["token"]
    client.post("/api/v1/auth/logout", headers=bearer(token))
    second = client.post("/api/v1/auth/logout", headers=bearer(token))

    # The session no longer authenticates, so the second call is simply unauthorized.
    assert second.status_code == 401


# --------------------------------------------------------------- change password

def test_change_password_replaces_the_session_and_kills_the_old_one(
    client: TestClient,
) -> None:
    first = register(client).json()["token"]

    response = client.post(
        "/api/v1/auth/change-password",
        headers=bearer(first),
        json={"current_password": PASSWORD, "new_password": NEW_PASSWORD},
    )

    assert response.status_code == 200
    replacement = response.json()["token"]
    assert replacement != first
    assert client.get("/api/v1/auth/me", headers=bearer(first)).status_code == 401
    assert client.get("/api/v1/auth/me", headers=bearer(replacement)).status_code == 200
    assert login(client, password=PASSWORD).status_code == 401
    assert login(client, password=NEW_PASSWORD).status_code == 200


def test_change_password_requires_the_current_password(client: TestClient) -> None:
    token = register(client).json()["token"]
    response = client.post(
        "/api/v1/auth/change-password",
        headers=bearer(token),
        json={"current_password": "wrong password here", "new_password": NEW_PASSWORD},
    )

    assert response.status_code == 401
    assert response.json()["error"]["code"] == ErrorCode.INVALID_CREDENTIALS


def test_change_password_enforces_the_policy(client: TestClient) -> None:
    token = register(client).json()["token"]
    response = client.post(
        "/api/v1/auth/change-password",
        headers=bearer(token),
        json={"current_password": PASSWORD, "new_password": "short"},
    )

    assert response.status_code == 422


# ---------------------------------------------------------------------- throttling

def test_login_throttle_returns_a_typed_429_with_retry_information(
    client: TestClient,
) -> None:
    register(client)
    for _ in range(8):  # LOGIN_EMAIL.max_attempts
        login(client, password="wrong password for throttling")

    blocked = login(client, password="wrong password for throttling")

    assert blocked.status_code == 429
    error = blocked.json()["error"]
    assert error["code"] == ErrorCode.RATE_LIMITED
    assert error["retryable"] is True
    assert error["details"]["retry_after_seconds"] >= 1


def test_a_correct_password_does_not_clear_the_throttle(client: TestClient) -> None:
    """The counter is per window, so the limit holds for the whole window."""
    register(client)
    for _ in range(8):
        login(client, password="wrong password for throttling")

    assert login(client).status_code == 429


def test_throttle_state_survives_a_restart(auth_db: Path) -> None:
    with TestClient(create_app(_settings(auth_db))) as client:
        register(client)
        for _ in range(8):
            login(client, password="wrong password for throttling")

    with TestClient(create_app(_settings(auth_db))) as restarted:
        assert login(restarted).status_code == 429


# ------------------------------------------------------------ protected endpoints

def test_ai_endpoints_require_a_session(client: TestClient) -> None:
    response = client.post("/api/v1/ai/chat", json={"prompt": "hi"})

    assert response.status_code == 401
    assert response.json()["error"]["code"] == ErrorCode.UNAUTHENTICATED


def test_every_ai_route_is_gated(client: TestClient) -> None:
    assert client.get("/api/v1/ai/status").status_code == 401
    for path in (
        "/api/v1/ai/chat",
        "/api/v1/ai/grounded",
        "/api/v1/ai/recommendations",
        "/api/v1/ai/itinerary",
        "/api/v1/ai/guide/generate",
        "/api/v1/ai/quests/generate",
        "/api/v1/ai/journal/summarise",
    ):
        assert client.post(path, json={}).status_code == 401, path


def test_health_is_public(client: TestClient) -> None:
    assert client.get("/api/v1/health").status_code == 200


def test_authenticated_ai_request_reaches_the_endpoint(client: TestClient) -> None:
    token = register(client).json()["token"]
    response = client.post("/api/v1/ai/chat", headers=bearer(token), json={"prompt": "hi"})

    # No provider key in this test: the request is authenticated but AI is unavailable.
    assert response.status_code == 503
    assert response.json()["error"]["code"] == ErrorCode.AI_UNAVAILABLE


# ---------------------------------------------------------------------- durability

def test_accounts_survive_a_backend_restart(auth_db: Path) -> None:
    with TestClient(create_app(_settings(auth_db))) as client:
        token = register(client).json()["token"]

    with TestClient(create_app(_settings(auth_db))) as restarted:
        assert login(restarted).status_code == 200
        # The session minted by the previous process is still valid: it is stored, not held.
        assert restarted.get("/api/v1/auth/me", headers=bearer(token)).status_code == 200


def test_migrations_are_versioned_and_idempotent(auth_db: Path) -> None:
    first = AuthStore(auth_db)
    first.create_user("keep@example.com", hash_password_sync(PASSWORD))

    # Re-opening applies nothing: the schema is already at the current version.
    second = AuthStore(auth_db)

    assert second.schema_version == first.schema_version
    assert second.user_by_email("keep@example.com") is not None


def test_foreign_keys_are_enforced(auth_db: Path) -> None:
    store = AuthStore(auth_db)

    with pytest.raises(sqlite3.IntegrityError):
        store.create_session("no-such-user", token_hash("t"), expiry_after(1))


# ------------------------------------------------------------------------ redaction

def test_password_is_not_logged(client: TestClient, caplog: pytest.LogCaptureFixture) -> None:
    """Nothing the auth flow logs may contain a password or a token."""
    caplog.set_level(logging.DEBUG)
    token = register(client).json()["token"]
    login(client)
    client.get("/api/v1/auth/me", headers=bearer(token))

    for record in caplog.records:
        message = record.getMessage()
        assert PASSWORD not in message
        assert token not in message


def test_no_token_or_password_is_echoed_by_any_auth_response(client: TestClient) -> None:
    registration = register(client)
    token = registration.json()["token"]

    responses = [
        registration,
        login(client),
        client.get("/api/v1/auth/me", headers=bearer(token)),
        client.post("/api/v1/auth/logout", headers=bearer(token)),
    ]

    for response in responses:
        assert PASSWORD not in response.text
        assert "password_hash" not in response.text
        assert "token_hash" not in response.text


def test_auth_service_rejects_a_reused_old_password(auth_db: Path) -> None:
    """Changing to the same password is refused rather than silently accepted."""
    service = AuthService(AuthStore(auth_db))
    store = service._store
    user = store.create_user("z@example.com", hash_password_sync(PASSWORD))
    session = store.create_session(
        user.id, token_hash(mint_token()), expiry_after(SESSION_LIFETIME_DAYS)
    )

    import asyncio

    with pytest.raises(Exception) as excinfo:
        asyncio.run(service.change_password(session, PASSWORD, PASSWORD))

    assert "different" in str(excinfo.value)
