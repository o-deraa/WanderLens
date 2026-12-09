"""Account and session logic (P10.1).

One class owns registration, login, logout, identity lookup and password change, so the
routes stay thin and the security rules live in one testable place.

Decisions worth keeping:

* A wrong password and an unknown email produce the *same* error and spend the same
  hashing work, so neither message nor timing reveals whether an account exists.
* Changing the password revokes every other session and issues a replacement, so a
  stolen token dies with the old password.
"""

from __future__ import annotations

import sqlite3

from app.core.errors import ApiError, ErrorCode
from app.schemas.auth import MessageResponse, SessionResponse, UserResponse
from app.services.auth.db import AuthStore, SessionRecord, UserRecord
from app.services.auth.security import (
    SESSION_LIFETIME_DAYS,
    hash_password,
    mint_token,
    needs_rehash,
    normalize_email,
    spend_dummy_verification,
    token_hash,
    validate_password,
    verify_password,
)
from app.services.auth.throttle import (
    LOGIN_EMAIL,
    LOGIN_IP,
    REGISTER_EMAIL,
    REGISTER_IP,
    Limit,
    Throttle,
    expiry_after,
    retry_after_seconds,
)

_INVALID_CREDENTIALS = "The email or password is incorrect."
_EMAIL_TAKEN = "An account already exists for that email address."


class AuthService:
    def __init__(self, store: AuthStore) -> None:
        self._store = store
        self._throttle = Throttle(store)

    # ------------------------------------------------------------------ register
    async def register(self, email_raw: str, password: str, client_ip: str) -> SessionResponse:
        email = normalize_email(email_raw)
        password = validate_password(password)
        _refuse_if_limited(
            self._throttle, "register_ip", client_ip, REGISTER_IP, "register_email", email,
            REGISTER_EMAIL,
        )

        password_hash = await hash_password(password)
        try:
            user = self._store.create_user(email, password_hash)
        except sqlite3.IntegrityError as exc:
            # The UNIQUE constraint is the real duplicate check: it also wins a race
            # between two simultaneous registrations of the same address.
            self._throttle.record("register_email", email, REGISTER_EMAIL)
            raise ApiError(409, ErrorCode.EMAIL_ALREADY_REGISTERED, _EMAIL_TAKEN) from exc

        return self._issue(user)

    # --------------------------------------------------------------------- login
    async def login(self, email_raw: str, password: str, client_ip: str) -> SessionResponse:
        email = normalize_email(email_raw)
        _refuse_if_limited(
            self._throttle, "login_ip", client_ip, LOGIN_IP, "login_email", email, LOGIN_EMAIL
        )

        user = self._store.user_by_email(email)
        if user is None:
            await spend_dummy_verification(password)
            self._record_failure(client_ip, email)
            raise ApiError(401, ErrorCode.INVALID_CREDENTIALS, _INVALID_CREDENTIALS)

        if not await verify_password(user.password_hash, password):
            self._record_failure(client_ip, email)
            raise ApiError(401, ErrorCode.INVALID_CREDENTIALS, _INVALID_CREDENTIALS)

        if needs_rehash(user.password_hash):
            # Transparent upgrade: hasher parameters can change without invalidating accounts.
            self._store.update_password(user.id, await hash_password(password))

        return self._issue(user)

    # -------------------------------------------------------------------- logout
    def logout(self, session: SessionRecord) -> MessageResponse:
        self._store.revoke_session(session.id)
        return MessageResponse(message="Signed out.")

    # ----------------------------------------------------------- change password
    async def change_password(
        self,
        session: SessionRecord,
        current_password: str,
        new_password: str,
    ) -> SessionResponse:
        user = self._store.user_by_id(session.user_id)
        if user is None:  # pragma: no cover - the session FK makes this unreachable
            raise ApiError(401, ErrorCode.UNAUTHENTICATED, "Sign in again.")

        if not await verify_password(user.password_hash, current_password):
            raise ApiError(
                401, ErrorCode.INVALID_CREDENTIALS, "The current password is incorrect."
            )

        validated = validate_password(new_password)
        if validated == current_password:
            raise ApiError(
                422, ErrorCode.INVALID_REQUEST, "The new password must be different."
            )

        self._store.update_password(user.id, await hash_password(validated))
        # Every other session dies; the caller gets a fresh token so it stays signed in.
        self._store.revoke_user_sessions(user.id)
        return self._issue(user)

    # ------------------------------------------------------------------ identity
    def me(self, user: UserRecord) -> UserResponse:
        return _user_response(user)

    # ---------------------------------------------------------------- internals
    def _issue(self, user: UserRecord) -> SessionResponse:
        token = mint_token()
        expires_at = expiry_after(SESSION_LIFETIME_DAYS)
        self._store.create_session(user.id, token_hash(token), expires_at)
        return SessionResponse(
            token=token,
            expires_at=expires_at,
            user=_user_response(user),
        )

    def _record_failure(self, client_ip: str, email: str) -> None:
        self._throttle.record("login_ip", client_ip, LOGIN_IP)
        self._throttle.record("login_email", email, LOGIN_EMAIL)


def _refuse_if_limited(
    throttle: Throttle,
    ip_scope: str,
    client_ip: str,
    ip_limit: Limit,
    email_scope: str,
    email: str,
    email_limit: Limit,
) -> None:
    """Refuse with a typed 429 before any password hashing work is done."""
    limit = ip_limit if throttle.exceeded(ip_scope, client_ip, ip_limit) else None
    if limit is None and throttle.exceeded(email_scope, email, email_limit):
        limit = email_limit
    if limit is not None:
        raise ApiError(
            429,
            ErrorCode.RATE_LIMITED,
            "Too many attempts. Wait a moment and try again.",
            retryable=True,
            details={"retry_after_seconds": retry_after_seconds(limit)},
        )


def _user_response(user: UserRecord) -> UserResponse:
    return UserResponse(
        id=user.id,
        email=user.email,
        created_at=user.created_at,
        updated_at=user.updated_at,
    )
