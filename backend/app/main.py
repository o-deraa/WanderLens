"""FastAPI application factory and local entry point.

Run locally with::

    backend\\.venv\\Scripts\\python.exe -m uvicorn app.main:app --reload --port 8000

from the ``backend/`` directory. The server binds to 127.0.0.1 by default and
must not be exposed publicly.
"""

from __future__ import annotations

import logging
import uuid
from contextlib import asynccontextmanager
from typing import AsyncIterator

from fastapi import Depends, FastAPI, Request, Response

from app.api.auth_dependencies import require_authenticated

from app import __version__
from app.api.routes import ai, auth, health
from app.config import Settings, get_settings
from app.core.deadline import AiRequestDeadlineMiddleware
from app.core.handlers import register_exception_handlers
from app.core.logging import configure_logging
from app.core.redaction import register_secret
from app.services.ai.providers import build_quota_store, build_router
from app.services.auth.db import AuthStore
from app.services.auth.service import AuthService
from app.services.geoapify.client import GeoapifyClient
from app.services.geoapify.quota import GeoapifyBudget

logger = logging.getLogger(__name__)

API_PREFIX = "/api/v1"


def create_app(settings: Settings | None = None) -> FastAPI:
    """Build the application. ``settings`` is injectable for tests."""
    resolved = settings or get_settings()
    configure_logging(resolved.log_level)
    register_secret(resolved.api_key)
    register_secret(resolved.geoapify_key)
    register_secret(resolved.groq_key)
    register_secret(resolved.nutaraline_key)

    @asynccontextmanager
    async def lifespan(app: FastAPI) -> AsyncIterator[None]:
        quota_store = build_quota_store(resolved)
        router = build_router(resolved, quota_store)
        app.state.quota_store = quota_store
        app.state.provider_router = router
        app.state.ai_service = router
        app.state.ai_configured = router.available

        budget = GeoapifyBudget(resolved.geoapify_daily_credit_budget)
        client = GeoapifyClient(
            api_key=resolved.geoapify_key,
            base_url=resolved.geoapify_base_url,
            timeout_seconds=resolved.geoapify_timeout_seconds,
            budget=budget,
            max_results=resolved.geoapify_max_results,
            max_waypoints=resolved.geoapify_max_waypoints,
        )
        app.state.geoapify_budget = budget
        app.state.geoapify_client = client

        logger.info(
            "%s %s starting: primary=%s fallback=%s geospatial=%s",
            resolved.app_name,
            __version__,
            resolved.ai_primary_provider,
            resolved.ai_fallback_provider if resolved.ai_fallback_enabled else "disabled",
            "enabled" if resolved.geospatial_enabled else "disabled",
        )
        if not resolved.geospatial_enabled:
            logger.warning(
                "GEOAPIFY_API_KEY is not set; geospatial tools will report themselves "
                "unavailable. Answers will not invent place data."
            )
        try:
            yield
        finally:
            await client.aclose()
            logger.info("%s stopping", resolved.app_name)

    app = FastAPI(
        title=resolved.app_name,
        version=__version__,
        description="WanderLens local AI backend. Free-tier Gemini only; no paid fallback.",
        lifespan=lifespan,
    )

    @app.middleware("http")
    async def attach_request_id(request: Request, call_next) -> Response:  # type: ignore[no-untyped-def]
        request_id = request.headers.get("x-request-id") or uuid.uuid4().hex
        request.state.request_id = request_id[:64]
        response: Response = await call_next(request)
        response.headers["x-request-id"] = request.state.request_id
        return response

    # Accounts live in their own database, opened once per app. Initialisation only applies
    # pending migrations: existing accounts are never dropped or reset on startup.
    auth_store = AuthStore(resolved.auth_db_path)
    app.state.auth_store = auth_store
    app.state.auth_service = AuthService(auth_store)

    register_exception_handlers(app)
    # Outermost guard: one deadline for a whole AI request, across tool execution,
    # retries and provider fallback. Provider timeouts remain inner bounds.
    app.add_middleware(
        AiRequestDeadlineMiddleware, seconds=resolved.ai_request_deadline_seconds
    )
    app.include_router(health.router, prefix=API_PREFIX)
    app.include_router(auth.router, prefix=API_PREFIX)
    # Every AI route is behind a valid session: authentication happens before any
    # provider work, so an anonymous caller cannot spend provider quota.
    app.include_router(
        ai.router, prefix=API_PREFIX, dependencies=[Depends(require_authenticated)]
    )
    return app


app = create_app()
