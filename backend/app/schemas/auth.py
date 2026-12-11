"""Authentication wire contracts (P10.1).

Passwords arrive as plain strings and are never echoed back. No response model in this
module has a field for a password hash or a session token hash, which is the cheapest
possible guarantee that neither can be leaked by accident.
"""

from typing import Annotated

from pydantic import BaseModel, Field

from app.services.auth.security import (
    MAX_EMAIL_LENGTH,
    MAX_PASSWORD_LENGTH,
    MIN_PASSWORD_LENGTH,
)


class RegisterRequest(BaseModel):
    email: Annotated[str, Field(min_length=3, max_length=MAX_EMAIL_LENGTH)]
    password: Annotated[
        str, Field(min_length=MIN_PASSWORD_LENGTH, max_length=MAX_PASSWORD_LENGTH)
    ]

    model_config = {"extra": "forbid"}


class LoginRequest(BaseModel):
    email: Annotated[str, Field(min_length=3, max_length=MAX_EMAIL_LENGTH)]
    password: Annotated[str, Field(min_length=1, max_length=MAX_PASSWORD_LENGTH)]

    model_config = {"extra": "forbid"}


class ChangePasswordRequest(BaseModel):
    current_password: Annotated[str, Field(min_length=1, max_length=MAX_PASSWORD_LENGTH)]
    new_password: Annotated[
        str, Field(min_length=MIN_PASSWORD_LENGTH, max_length=MAX_PASSWORD_LENGTH)
    ]

    model_config = {"extra": "forbid"}


class UserResponse(BaseModel):
    """The authenticated account. No hash, no token, no profile: only identity."""

    id: str
    email: str
    created_at: str
    updated_at: str


class SessionResponse(BaseModel):
    """A minted session.

    ``token`` is the only place the bearer secret ever appears; it is stored nowhere on
    the server but as a SHA-256 hash, and the client keeps it in the Keystore.
    """

    token: str
    token_type: str = "bearer"
    expires_at: str
    user: UserResponse


class MessageResponse(BaseModel):
    message: str
