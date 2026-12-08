"""Shared FastAPI dependencies.

Services are built once at startup and published on ``app.state``; tests
override these dependencies so no network call is ever made.
"""

from __future__ import annotations

from typing import Annotated

from fastapi import Depends, Request

from app.config import Settings, get_settings
from app.services.ai.contract import AiService
from app.services.ai.router import ProviderRouter
from app.services.geoapify.client import GeoapifyClient
from app.services.geoapify.quota import GeoapifyBudget

SettingsDep = Annotated[Settings, Depends(get_settings)]


def get_ai_service(request: Request) -> AiService:
    service = getattr(request.app.state, "ai_service", None)
    if service is None:  # pragma: no cover - lifespan always sets this
        raise RuntimeError("AI service is not initialized")
    return service


def get_ai_configured(request: Request) -> bool:
    """Whether at least one real provider is wired in."""
    return getattr(request.app.state, "ai_configured", None) is True


def get_provider_router(request: Request) -> ProviderRouter | None:
    """The multi-provider router, when the app was built with one."""
    return getattr(request.app.state, "provider_router", None)


def get_geoapify_client(request: Request) -> GeoapifyClient:
    client = getattr(request.app.state, "geoapify_client", None)
    if client is None:  # pragma: no cover - lifespan always sets this
        raise RuntimeError("Geoapify client is not initialized")
    return client


def get_geoapify_budget(request: Request) -> GeoapifyBudget:
    budget = getattr(request.app.state, "geoapify_budget", None)
    if budget is None:  # pragma: no cover - lifespan always sets this
        raise RuntimeError("Geoapify budget is not initialized")
    return budget


AiServiceDep = Annotated[AiService, Depends(get_ai_service)]
AiConfiguredDep = Annotated[bool, Depends(get_ai_configured)]
ProviderRouterDep = Annotated[ProviderRouter | None, Depends(get_provider_router)]
GeoapifyDep = Annotated[GeoapifyClient, Depends(get_geoapify_client)]
GeoapifyBudgetDep = Annotated[GeoapifyBudget, Depends(get_geoapify_budget)]
