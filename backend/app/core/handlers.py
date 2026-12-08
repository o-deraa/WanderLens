"""Global exception handlers that always answer with the API error envelope."""

from __future__ import annotations

import logging

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from starlette.exceptions import HTTPException as StarletteHTTPException

from app.core.errors import (
    _STATUS_CODES,
    ApiError,
    ErrorCode,
    error_response,
    reason_phrase,
)

logger = logging.getLogger(__name__)


async def api_error_handler(request: Request, exc: Exception) -> JSONResponse:
    assert isinstance(exc, ApiError)
    if exc.status_code >= 500:
        logger.warning("API error %s on %s: %s", exc.code, request.url.path, exc.message)
    return JSONResponse(
        status_code=exc.status_code,
        content=exc.to_envelope(getattr(request.state, "request_id", "unavailable")),
    )


async def validation_error_handler(request: Request, exc: Exception) -> JSONResponse:
    assert isinstance(exc, RequestValidationError)
    fields = []
    for item in exc.errors():
        location = ".".join(str(part) for part in item.get("loc", ()) if part != "body")
        fields.append({"field": location or "body", "message": str(item.get("msg", ""))})
    return error_response(
        request,
        422,
        ErrorCode.INVALID_REQUEST,
        "The request body or parameters are invalid.",
        details={"fields": fields},
    )


async def http_exception_handler(request: Request, exc: Exception) -> JSONResponse:
    assert isinstance(exc, StarletteHTTPException)
    code = _STATUS_CODES.get(exc.status_code, ErrorCode.INTERNAL_ERROR)
    message = exc.detail if isinstance(exc.detail, str) else reason_phrase(exc.status_code)
    return error_response(request, exc.status_code, code, message)


async def unhandled_exception_handler(request: Request, exc: Exception) -> JSONResponse:
    # The logger applies redaction, so provider messages cannot leak the key.
    logger.error("Unhandled %s on %s: %s", type(exc).__name__, request.url.path, str(exc))
    return error_response(
        request,
        500,
        ErrorCode.INTERNAL_ERROR,
        "An unexpected server error occurred.",
    )


def register_exception_handlers(app: FastAPI) -> None:
    app.add_exception_handler(ApiError, api_error_handler)
    app.add_exception_handler(RequestValidationError, validation_error_handler)
    app.add_exception_handler(StarletteHTTPException, http_exception_handler)
    app.add_exception_handler(Exception, unhandled_exception_handler)
