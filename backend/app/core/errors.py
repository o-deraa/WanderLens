"""Single API error type plus a consistent JSON error envelope.

Every failure returns ``{"error": {...}, "request_id": "..."}`` so the Android
client can branch on a stable ``code`` instead of parsing prose.
"""

from __future__ import annotations

from http import HTTPStatus

from fastapi import Request
from fastapi.responses import JSONResponse

from app.core.redaction import redact_secrets


class ErrorCode:
    """Stable machine-readable error codes shared with the Android client."""

    AI_UNAVAILABLE = "ai_unavailable"
    AI_TIMEOUT = "ai_timeout"
    AI_QUOTA_EXCEEDED = "ai_quota_exceeded"
    AI_REQUEST_BUDGET_EXHAUSTED = "ai_request_budget_exhausted"
    AI_PROVIDER_ERROR = "ai_provider_error"
    AI_INVALID_RESPONSE = "ai_invalid_response"
    AI_SCHEMA_VIOLATION = "ai_schema_violation"

    INVALID_REQUEST = "invalid_request"
    NOT_FOUND = "not_found"
    METHOD_NOT_ALLOWED = "method_not_allowed"
    INTERNAL_ERROR = "internal_error"

    # --- Authentication (P10.1) ------------------------------------------
    #: Same answer for a wrong password and an unknown email: no account enumeration.
    INVALID_CREDENTIALS = "invalid_credentials"
    EMAIL_ALREADY_REGISTERED = "email_already_registered"
    UNAUTHENTICATED = "unauthenticated"
    SESSION_EXPIRED = "session_expired"
    RATE_LIMITED = "rate_limited"

    #: Every configured provider is exhausted or circuit-broken.
    AI_PROVIDERS_UNAVAILABLE = "ai_providers_unavailable"
    #: The caller aborted the request; never retried or re-routed.
    AI_CANCELLED = "ai_cancelled"


class ApiError(Exception):
    """Application error rendered by the global exception handler.

    ``fallback_eligible`` marks failures that another AI provider may be able to
    serve (quota, transient 5xx, timeout, network, missing credentials). It is
    deliberately False for anything caused by the caller (invalid request), by a
    safety refusal, by cancellation, or by an unsupported/unauthorized data
    request -- switching providers must never paper over those.
    """

    def __init__(
        self,
        status_code: int,
        code: str,
        message: str,
        *,
        retryable: bool = False,
        fallback_eligible: bool = False,
        details: dict[str, object] | None = None,
    ) -> None:
        super().__init__(message)
        self.status_code = status_code
        self.code = code
        self.message = message
        self.retryable = retryable
        self.fallback_eligible = fallback_eligible
        self.details = details or {}

    def to_envelope(self, request_id: str) -> dict[str, object]:
        error: dict[str, object] = {
            "code": self.code,
            "message": redact_secrets(self.message),
            "retryable": self.retryable,
        }
        if self.details:
            error["details"] = _redact_details(self.details)
        return {"error": error, "request_id": request_id}


def _redact_details(details: dict[str, object]) -> dict[str, object]:
    """Redact strings in nested detail structures."""
    redacted: dict[str, object] = {}
    for key, value in details.items():
        if isinstance(value, str):
            redacted[key] = redact_secrets(value)
        elif isinstance(value, dict):
            redacted[key] = _redact_details(value)  # type: ignore[arg-type]
        elif isinstance(value, list):
            redacted[key] = [
                redact_secrets(item) if isinstance(item, str) else item for item in value
            ]
        else:
            redacted[key] = value
    return redacted


def request_id_of(request: Request) -> str:
    return getattr(request.state, "request_id", "unavailable")


def error_response(
    request: Request,
    status_code: int,
    code: str,
    message: str,
    *,
    retryable: bool = False,
    details: dict[str, object] | None = None,
) -> JSONResponse:
    error = ApiError(
        status_code=status_code,
        code=code,
        message=message,
        retryable=retryable,
        details=details,
    )
    return JSONResponse(status_code=status_code, content=error.to_envelope(request_id_of(request)))


_STATUS_CODES: dict[int, str] = {
    404: ErrorCode.NOT_FOUND,
    405: ErrorCode.METHOD_NOT_ALLOWED,
}


def reason_phrase(status_code: int) -> str:
    try:
        return HTTPStatus(status_code).phrase
    except ValueError:  # pragma: no cover - defensive
        return "Error"
