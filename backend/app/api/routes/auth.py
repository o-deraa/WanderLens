"""Authentication endpoints (P10.1).

Local accounts only: no OAuth, no email delivery, no MFA. The client IP used for
throttling is the transport peer address — forwarded headers are never trusted, because
this backend binds to loopback and a header would otherwise let anyone forge an identity.
"""

from __future__ import annotations

from fastapi import APIRouter, Request

from app.api.auth_dependencies import AuthServiceDep, CurrentUserDep, SessionDep
from app.schemas.auth import (
    ChangePasswordRequest,
    LoginRequest,
    MessageResponse,
    RegisterRequest,
    SessionResponse,
    UserResponse,
)

router = APIRouter(prefix="/auth", tags=["auth"])


def _client_ip(request: Request) -> str:
    return request.client.host if request.client else "unknown"


@router.post(
    "/register",
    response_model=SessionResponse,
    status_code=201,
    summary="Create an account and sign in",
)
async def register(
    payload: RegisterRequest,
    request: Request,
    service: AuthServiceDep,
) -> SessionResponse:
    return await service.register(payload.email, payload.password, _client_ip(request))


@router.post("/login", response_model=SessionResponse, summary="Sign in")
async def login(
    payload: LoginRequest,
    request: Request,
    service: AuthServiceDep,
) -> SessionResponse:
    return await service.login(payload.email, payload.password, _client_ip(request))


@router.post("/logout", response_model=MessageResponse, summary="Revoke this session")
async def logout(session: SessionDep, service: AuthServiceDep) -> MessageResponse:
    return service.logout(session)


@router.get("/me", response_model=UserResponse, summary="The authenticated account")
async def me(user: CurrentUserDep, service: AuthServiceDep) -> UserResponse:
    return service.me(user)


@router.post(
    "/change-password",
    response_model=SessionResponse,
    summary="Change the password and replace this session",
)
async def change_password(
    payload: ChangePasswordRequest,
    session: SessionDep,
    service: AuthServiceDep,
) -> SessionResponse:
    return await service.change_password(
        session, payload.current_password, payload.new_password
    )
