"""One end-to-end deadline for a whole AI user request.

Why a middleware and not a per-call timeout: a grounded request makes several provider
round-trips, retries and up to five geospatial tool calls, and can switch providers in the
middle. Per-call timeouts bound each hop but not the total, so a slow chain could run far
longer than any individual limit suggests.

This wraps the *whole* request handler in a single deadline. Provider timeouts stay as
inner bounds; the outer deadline is the last word and always wins.

Cancellation is preserved: the handler runs as a task and is cancelled on timeout, so
`CancelledError` propagates through httpx/AsyncGroq exactly as a client disconnect would.
"""

from __future__ import annotations

import asyncio
import logging

from starlette.responses import JSONResponse
from starlette.types import ASGIApp, Message, Receive, Scope, Send

from app.core.errors import ErrorCode

logger = logging.getLogger(__name__)

#: Paths governed by the deadline. Only AI generation is slow and unbounded-ish.
_DEADLINE_PATHS: frozenset[str] = frozenset(
    {
        "/api/v1/ai/chat",
        "/api/v1/ai/structured",
        "/api/v1/ai/grounded",
        "/api/v1/ai/recommendations",
        "/api/v1/ai/itinerary",
        "/api/v1/ai/vision/analyze",
        "/api/v1/ai/vision/follow-up",
        "/api/v1/ai/vision/landmark/match",
        "/api/v1/ai/vision/restaurants",
        "/api/v1/ai/guide/generate",
        "/api/v1/ai/guide/follow-up",
        "/api/v1/ai/quests/generate",
        "/api/v1/ai/quests/validate-photo",
        "/api/v1/ai/journal/summarise",
    }
)


class AiRequestDeadlineMiddleware:
    """Caps total wall-clock time for AI generation endpoints."""

    def __init__(self, app: ASGIApp, *, seconds: float) -> None:
        self.app = app
        self.seconds = seconds

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] != "http" or scope.get("path") not in _DEADLINE_PATHS:
            await self.app(scope, receive, send)
            return

        response_started = False

        async def guarded_send(message: Message) -> None:
            nonlocal response_started
            if message["type"] == "http.response.start":
                response_started = True
            await send(message)

        try:
            await asyncio.wait_for(
                self.app(scope, receive, guarded_send), timeout=self.seconds
            )
        except (asyncio.TimeoutError, TimeoutError):
            logger.warning(
                "ai request exceeded %.1fs deadline: %s", self.seconds, scope.get("path")
            )
            # Nothing has been sent yet, so a clean error envelope is still possible.
            if response_started:  # pragma: no cover - defensive
                return
            body = JSONResponse(
                status_code=504,
                content={
                    "error": {
                        "code": ErrorCode.AI_TIMEOUT,
                        "message": (
                            f"The AI request exceeded its {self.seconds:.0f}-second "
                            "deadline. Try a narrower request or retry."
                        ),
                        "retryable": True,
                    }
                },
            )
            await body(scope, receive, send)
