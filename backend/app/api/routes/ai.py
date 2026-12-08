"""AI endpoints: status, free-form chat, structured output and grounded chat."""

# NOTE: no `from __future__ import annotations` here. FastAPI resolves route
# signatures at import time, and postponed evaluation makes pydantic resolve the
# `Annotated[..., Depends(...)]` aliases as query parameters.

from fastapi import APIRouter, Request

from app.api.dependencies import (
    AiConfiguredDep,
    AiServiceDep,
    GeoapifyBudgetDep,
    GeoapifyDep,
    ProviderRouterDep,
    SettingsDep,
)
from app.core.errors import ApiError, ErrorCode, request_id_of
from app.schemas.ai import (
    AiChatRequest,
    AiChatResponse,
    AiStatusResponse,
    ModelInfo,
    TokenUsageResponse,
)
from app.schemas.grounded import GroundedChatRequest, GroundedChatResponse
from app.schemas.itinerary import ItineraryGenerationRequest, ItineraryResponse
from app.schemas.recommendations import (
    IntentBasedRecommendationRequest,
    IntentBasedRecommendationResponse,
)
from app.schemas.structured import (
    STRUCTURED_SCHEMAS,
    StructuredGenerationApiRequest,
    StructuredGenerationApiResponse,
)
from app.services.ai.budget import RequestBudget
from app.services.ai.contract import StructuredGenerationRequest, TextGenerationRequest
from app.services.ai.itinerary import ItineraryService
from app.services.ai.orchestrator import GroundedOrchestrator
from app.services.ai.recommend import RecommendationService
from app.services.ai.router import ProviderRouter

router = APIRouter(prefix="/ai", tags=["ai"])

_UNAVAILABLE_REASON = (
    "No AI provider is configured (GEMINI_API_KEY / GROQ_API_KEY missing). AI "
    "features are disabled; no content is fabricated."
)


def _budget_of(service: object) -> RequestBudget | None:
    return getattr(service, "budget", None)


def _scope(provider_router: ProviderRouter | None):
    """Per-user-request provider scope (limits switching to one)."""
    if provider_router is None:
        return _NullScope()
    return provider_router.request_scope()


class _NullScope:
    async def __aenter__(self) -> None:
        return None

    async def __aexit__(self, *_exc: object) -> None:
        return None


def _route_metadata(provider_router: ProviderRouter | None) -> tuple[str, str, bool]:
    """(provider, model, fallback_used) for the request that just finished."""
    route = getattr(provider_router, "last_route", None) if provider_router else None
    if route is None:
        return "gemini", "", False
    return route.provider, route.model, route.fallback_used


@router.get("/status", response_model=AiStatusResponse, summary="AI feature status")
async def ai_status(
    request: Request,
    service: AiServiceDep,
    configured: AiConfiguredDep,
    settings: SettingsDep,
    geoapify: GeoapifyDep,
    geo_budget: GeoapifyBudgetDep,
    provider_router: ProviderRouterDep,
) -> AiStatusResponse:
    budget = _budget_of(service)
    enabled = configured and not (budget and budget.exhausted())
    geospatial = geoapify.available and not geo_budget.exhausted()

    limits = {
        "timeout_seconds": int(settings.ai_request_timeout_seconds),
        "max_output_tokens": settings.ai_max_output_tokens,
        "max_concurrent_requests": settings.ai_max_concurrent_requests,
        "request_budget": budget.max_requests if budget else settings.ai_request_budget,
        "requests_remaining": budget.remaining if budget else 0,
        "max_tool_calls": settings.ai_max_tool_calls,
        "max_tool_iterations": settings.ai_max_tool_iterations,
        "max_history_messages": settings.ai_max_history_messages,
        "geoapify_daily_credit_budget": geo_budget.budget,
        "geoapify_credits_remaining": geo_budget.remaining,
        "max_provider_switches": 1,
        "circuit_breaker_threshold": settings.ai_circuit_breaker_threshold,
        "circuit_breaker_cooldown_seconds": settings.ai_circuit_breaker_cooldown_seconds,
    }

    reason: str | None = None
    if not configured:
        reason = _UNAVAILABLE_REASON
    elif budget and budget.exhausted():
        reason = "The local AI request budget is exhausted. Restart the backend to reset it."

    provider_state = provider_router.status() if provider_router is not None else None

    return AiStatusResponse(
        status="available" if enabled else "unavailable",
        model=ModelInfo(
            identifier=service.model_name,
            provider=settings.ai_primary_provider,  # type: ignore[arg-type]
        ),
        features={
            "chat": enabled,
            "structured_generation": enabled,
            "grounded_chat": enabled and geospatial,
            # Contracts ready, endpoint deferred to P6.
            "multimodal": False,
            "provider_fallback": enabled and settings.ai_fallback_enabled,
        },
        limits=limits,
        reason=reason,
        geospatial=_geospatial_status(geoapify, geo_budget),
        providers=provider_state,
    )


def _geospatial_status(geoapify, geo_budget) -> dict[str, object]:
    """Geoapify availability, including the shared-account caveat."""
    if not geoapify.available:
        return {
            "status": "unavailable",
            "reason": (
                "GEOAPIFY_API_KEY is not configured on the backend; place and route "
                "data are unavailable."
            ),
            "daily_credit_budget": geo_budget.budget,
            "credits_remaining": 0,
            "shared_account_quota": True,
        }
    if geo_budget.exhausted():
        return {
            "status": "unavailable",
            "reason": "The backend Geoapify credit budget for today is exhausted.",
            "daily_credit_budget": geo_budget.budget,
            "credits_remaining": 0,
            "shared_account_quota": True,
        }
    return {
        "status": "available",
        "reason": None,
        "daily_credit_budget": geo_budget.budget,
        "credits_remaining": geo_budget.remaining,
        "shared_account_quota": True,
        "note": (
            "Backend and Android app share one Geoapify account quota; the backend "
            "counts only its own requests."
        ),
    }


@router.post("/chat", response_model=AiChatResponse, summary="Travel text generation")
async def ai_chat(
    payload: AiChatRequest,
    request: Request,
    service: AiServiceDep,
    configured: AiConfiguredDep,
    provider_router: ProviderRouterDep,
) -> AiChatResponse:
    if not configured:
        raise ApiError(503, ErrorCode.AI_UNAVAILABLE, _UNAVAILABLE_REASON)

    async with _scope(provider_router):
        result = await service.generate_text(
            TextGenerationRequest(
                prompt=payload.prompt,
                system_instruction=payload.system_instruction,
                history=payload.history,
                temperature=payload.temperature,
            )
        )
    provider, model, fallback_used = _route_metadata(provider_router)
    return AiChatResponse(
        text=result.text,
        model=model or result.model,
        usage=TokenUsageResponse(**result.usage.model_dump()) if result.usage else None,
        finish_reason=result.finish_reason,
        request_id=request_id_of(request),
        provider=provider,
        fallback_used=fallback_used,
    )


@router.post(
    "/structured",
    response_model=StructuredGenerationApiResponse,
    summary="Schema-validated structured generation",
)
async def ai_structured(
    payload: StructuredGenerationApiRequest,
    request: Request,
    service: AiServiceDep,
    configured: AiConfiguredDep,
    provider_router: ProviderRouterDep,
) -> StructuredGenerationApiResponse:
    if not configured:
        raise ApiError(503, ErrorCode.AI_UNAVAILABLE, _UNAVAILABLE_REASON)

    response_model = STRUCTURED_SCHEMAS.get(payload.schema_name)
    if response_model is None:
        raise ApiError(
            400,
            ErrorCode.INVALID_REQUEST,
            f"Unknown schema_name '{payload.schema_name}'.",
            details={"allowed": sorted(STRUCTURED_SCHEMAS)},
        )

    async with _scope(provider_router):
        result = await service.generate_structured(
            StructuredGenerationRequest(
                prompt=payload.prompt,
                response_model=response_model,
                system_instruction=payload.system_instruction,
                temperature=payload.temperature,
            )
        )
    provider, model, fallback_used = _route_metadata(provider_router)
    return StructuredGenerationApiResponse(
        data=result.data.model_dump(),
        schema_name=payload.schema_name,
        model=model or result.model,
        usage=TokenUsageResponse(**result.usage.model_dump()) if result.usage else None,
        finish_reason=result.finish_reason,
        request_id=request_id_of(request),
        provider=provider,
        fallback_used=fallback_used,
    )


@router.post(
    "/grounded",
    response_model=GroundedChatResponse,
    summary="Tool-verified travel answers (places, routes)",
)
async def ai_grounded(
    payload: GroundedChatRequest,
    request: Request,
    service: AiServiceDep,
    configured: AiConfiguredDep,
    settings: SettingsDep,
    geoapify: GeoapifyDep,
) -> GroundedChatResponse:
    if not configured:
        raise ApiError(503, ErrorCode.AI_UNAVAILABLE, _UNAVAILABLE_REASON)

    orchestrator = GroundedOrchestrator(
        ai_service=service,
        geoapify=geoapify,
        max_tool_calls=settings.ai_max_tool_calls,
        max_iterations=settings.ai_max_tool_iterations,
        max_context_chars=settings.ai_max_context_chars,
        max_results=settings.geoapify_max_results,
        max_waypoints=settings.geoapify_max_waypoints,
    )
    return await orchestrator.run(payload, request_id=request_id_of(request))


@router.post(
    "/recommendations",
    response_model=IntentBasedRecommendationResponse,
    summary="Smart Explore: intent-based place recommendations",
)
async def ai_recommendations(
    payload: IntentBasedRecommendationRequest,
    request: Request,
    service: AiServiceDep,
    configured: AiConfiguredDep,
    settings: SettingsDep,
    geoapify: GeoapifyDep,
    provider_router: ProviderRouterDep,
) -> IntentBasedRecommendationResponse:
    if not configured:
        raise ApiError(503, ErrorCode.AI_UNAVAILABLE, _UNAVAILABLE_REASON)

    recommender = RecommendationService(
        ai_service=service,
        geoapify=geoapify,
        max_results=settings.geoapify_max_results,
        max_calls=settings.ai_max_tool_calls,
    )
    async with _scope(provider_router):
        response = await recommender.recommend(payload)

    provider, model, fallback_used = _route_metadata(provider_router)
    return response.model_copy(
        update={
            "request_id": request_id_of(request),
            "provider": provider or "gemini",
            "model": model or response.model,
            "fallback_used": fallback_used,
        }
    )


@router.post(
    "/itinerary",
    response_model=ItineraryResponse,
    summary="Single-day itinerary over verified destinations",
)
async def ai_itinerary(
    payload: ItineraryGenerationRequest,
    request: Request,
    service: AiServiceDep,
    configured: AiConfiguredDep,
    settings: SettingsDep,
    geoapify: GeoapifyDep,
    provider_router: ProviderRouterDep,
) -> ItineraryResponse:
    if not configured:
        raise ApiError(503, ErrorCode.AI_UNAVAILABLE, _UNAVAILABLE_REASON)

    planner = ItineraryService(
        ai_service=service,
        geoapify=geoapify,
        max_waypoints=settings.geoapify_max_waypoints,
        max_tool_calls=settings.ai_max_tool_calls,
    )
    async with _scope(provider_router):
        response = await planner.generate(payload)

    if payload.recalculate_only:
        # No model was involved, so no provider is reported. Attributing a route refresh to
        # whichever provider answered an earlier request would be false disclosure.
        return response.model_copy(
            update={
                "request_id": request_id_of(request),
                "provider": "",
                "model": "",
                "fallback_used": False,
            }
        )

    provider, model, fallback_used = _route_metadata(provider_router)
    return response.model_copy(
        update={
            "request_id": request_id_of(request),
            "provider": provider or "gemini",
            "model": model or response.model,
            "fallback_used": fallback_used,
        }
    )
