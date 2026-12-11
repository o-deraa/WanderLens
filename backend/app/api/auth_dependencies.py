"""Authentication dependencies.

Two entry points:

* :func:`current_user` — for routes that need the account itself (``/auth/me``,
  password change, logout).
* :func:`require_authenticated` — for the expensive AI routes, which only need a valid
  session and reject the request before any provider work starts.

Both answer 401 with the stable ``unauthenticated`` / ``session_expired`` codes so the
Android client can distinguish "log in again" from "the backend is down".
"""

from __future__ import annotations

from typing import Annotated

from fastapi import Depends, Request

from app.core.errors import ApiError, ErrorCode
from app.services.auth.db import AuthStore, SessionRecord, UserRecord
from app.services.auth.security import token_hash
from app.services.auth.service import AuthService


def get_auth_store(request: Request) -> AuthStore:
    store = getattr(request.app.state, "auth_store", None)
    if store is None:  # pragma: no cover - lifespan always sets this
        raise RuntimeError("Authentication store is not initialized")
    return store


def get_auth_service(request: Request) -> AuthService:
    service = getattr(request.app.state, "auth_service", None)
    if service is None:  # pragma: no cover - lifespan always sets this
        raise RuntimeError("Authentication service is not initialized")
    return service


AuthServiceDep = Annotated[AuthService, Depends(get_auth_service)]


def _bearer_token(request: Request) -> str:
    """Extract a bearer token. Anything else is a 401, never a 403 or a 500."""
    header = request.headers.get("authorization") or ""
    scheme, _, credentials = header.partition(" ")
    if scheme.lower() != "bearer" or not credentials.strip():
        raise ApiError(
            401,
            ErrorCode.UNAUTHENTICATED,
            "A bearer token is required.",
            details={"www_authenticate": "Bearer"},
        )
    return credentials.strip()


def _session_of(request: Request) -> SessionRecord:
    store = get_auth_store(request)
    token = _bearer_token(request)
    session = store.session_by_token_hash(token_hash(token))
    if session is None:
        # Malformed, unknown and long-revoked tokens are indistinguishable on purpose.
        raise ApiError(401, ErrorCode.UNAUTHENTICATED, "Sign in to continue.")
    if session.revoked_at is not None:
        raise ApiError(401, ErrorCode.SESSION_EXPIRED, "This session has ended. Sign in again.")
    if not session.is_active():
        raise ApiError(401, ErrorCode.SESSION_EXPIRED, "This session expired. Sign in again.")
    return session


def current_session(request: Request) -> SessionRecord:
    """The validated session behind the request."""
    session = _session_of(request)
    # Cached so route handlers can read the user without a second query.
    request.state.session = session
    return session


def current_user(request: Request) -> UserRecord:
    """The authenticated account."""
    session = current_session(request)
    user = get_auth_store(request).user_by_id(session.user_id)
    if user is None:  # pragma: no cover - FK cascade makes this unreachable
        raise ApiError(401, ErrorCode.UNAUTHENTICATED, "Sign in to continue.")
    return user


async def require_authenticated(request: Request) -> None:
    """Gate for every AI route: valid session or 401, before any provider work."""
    _session_of(request)


SessionDep = Annotated[SessionRecord, Depends(current_session)]
CurrentUserDep = Annotated[UserRecord, Depends(current_user)]
AuthenticatedDep = Annotated[None, Depends(require_authenticated)]
