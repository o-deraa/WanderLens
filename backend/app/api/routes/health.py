"""Health endpoint: liveness of the backend itself, never of the provider."""

from __future__ import annotations

from fastapi import APIRouter

from app import __version__
from app.api.dependencies import SettingsDep
from app.schemas.ai import HealthResponse

router = APIRouter(tags=["health"])


@router.get("/health", response_model=HealthResponse, summary="Backend liveness")
async def health(settings: SettingsDep) -> HealthResponse:
    return HealthResponse(
        status="ok",
        service=settings.app_name,
        version=__version__,
        environment=settings.environment,
    )
