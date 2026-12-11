"""Builds the provider chain and the router used by the HTTP layer.

Kept separate from ``main.py`` so tests can construct the same chain without
starting the app.
"""

from __future__ import annotations

import logging

from app.config import Settings
from app.services.ai.circuit import CircuitBreaker
from app.services.ai.gemini import build_gemini_service
from app.services.ai.groq import build_groq_service, build_nutaraline_service
from app.services.ai.quota_store import QuotaStore
from app.services.ai.router import ProviderRouter

logger = logging.getLogger(__name__)


def build_quota_store(settings: Settings) -> QuotaStore:
    return QuotaStore(settings.quota_db_path)


def build_router(settings: Settings, store: QuotaStore | None = None) -> ProviderRouter:
    """Construct primary + fallback services and wrap them in a router."""
    quota_store = store or build_quota_store(settings)
    circuit = CircuitBreaker(
        quota_store,
        threshold=settings.ai_circuit_breaker_threshold,
        cooldown_seconds=settings.ai_circuit_breaker_cooldown_seconds,
    )

    primary_name = settings.ai_primary_provider
    fallback_name = settings.ai_fallback_provider
    services = {
        "gemini": build_gemini_service,
        "groq": build_groq_service,
        "nutaraline": build_nutaraline_service,
    }
    # ProviderRouter owns retry and fallback policy, so disable stacked SDK retries
    # on routed providers.
    routed_settings = settings.model_copy(update={"ai_max_retries": 0})
    primary = services[primary_name](routed_settings)
    fallback = (
        services[fallback_name](routed_settings)
        if settings.ai_fallback_enabled and fallback_name != primary_name
        else None
    )

    if settings.ai_fallback_enabled and fallback is not None:
        logger.info(
            "provider routing: primary=%s fallback=%s", primary_name, fallback_name
        )
    else:
        logger.info("provider routing: primary=%s (fallback disabled)", primary_name)

    return ProviderRouter(
        primary=primary,
        fallback=fallback,
        fallback_enabled=settings.ai_fallback_enabled,
        circuit=circuit,
        quota_store=quota_store,
        daily_request_budget=settings.groq_daily_request_budget,
        daily_token_budget=settings.groq_daily_token_budget,
        primary_name=primary_name,
        fallback_name=fallback_name,
    )
