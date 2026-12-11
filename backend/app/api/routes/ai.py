"""AI endpoints: status, free-form chat, structured output and grounded chat."""

# NOTE: no `from __future__ import annotations` here. FastAPI resolves route
# signatures at import time, and postponed evaluation makes pydantic resolve the
# `Annotated[..., Depends(...)]` aliases as query parameters.

import json
from typing import Annotated

from fastapi import APIRouter, File, Form, Request, UploadFile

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
from app.schemas.guide import (
    GuideFollowUpRequest,
    GuideFollowUpResponse,
    GuideGenerationRequest,
    GuideResponse,
)
from app.schemas.itinerary import ItineraryGenerationRequest, ItineraryResponse
from app.schemas.recommendations import (
    IntentBasedRecommendationRequest,
    IntentBasedRecommendationResponse,
)
from app.schemas.journal import JournalSummaryRequest, JournalSummaryResponse
from app.schemas.quest import (
    PhotoValidationResponse,
    QuestGenerationRequest,
    QuestGenerationResponse,
)
from app.schemas.structured import (
    STRUCTURED_SCHEMAS,
    StructuredGenerationApiRequest,
    StructuredGenerationApiResponse,
)
from app.schemas.vision import (
    MAX_IMAGE_BYTES,
    MAX_QUESTION_CHARS,
    AnalysisMode,
    VisionAnalysisResponse,
)
from app.schemas.vision_features import (
    LandmarkMatchRequest,
    LandmarkMatchResponse,
    NearbyRestaurantRequest,
    NearbyRestaurantResponse,
    VisionFollowUpResponse,
)
from app.services.ai.budget import RequestBudget
from app.services.ai.contract import (
    MAX_HISTORY_MESSAGES,
    ChatTurn,
    StructuredGenerationRequest,
    TextGenerationRequest,
)
from app.services.ai.itinerary import ItineraryService
from app.services.ai.guide import GuideService
from app.services.ai.journal import JournalService
from app.services.ai.orchestrator import GroundedOrchestrator
from app.services.ai.quest import QuestService
from app.services.ai.recommend import RecommendationService
from app.services.ai.router import ProviderRouter
from app.services.vision.service import VisionService
from app.services.vision.matching import LandmarkMatcher
from app.services.vision.restaurants import RestaurantFinder

router = APIRouter(prefix="/ai", tags=["ai"])

_UNAVAILABLE_REASON = (
    "No AI provider is configured (NUTARALINE_API_KEY / GEMINI_API_KEY / "
    "GROQ_API_KEY missing). AI features are disabled; no content is fabricated."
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
            # P6.3: vision is available whenever at least one provider is configured.
            "multimodal": enabled,
            "tour_guide": enabled,
            "adventure_mode": enabled,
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
    "/vision/analyze",
    response_model=VisionAnalysisResponse,
    summary="Travel Lens: analyse one uploaded photo",
)
async def ai_vision_analyze(
    request: Request,
    service: AiServiceDep,
    configured: AiConfiguredDep,
    provider_router: ProviderRouterDep,
    image: Annotated[UploadFile, File(description="JPEG, PNG or WebP; max 2 MiB")],
    question: Annotated[str | None, Form(max_length=MAX_QUESTION_CHARS)] = None,
    mode: Annotated[AnalysisMode, Form()] = "auto",
    target_language: Annotated[str | None, Form(max_length=40)] = None,
) -> VisionAnalysisResponse:
    """Analyse one image. The photo is validated, stripped of metadata and never stored."""
    if not configured:
        raise ApiError(503, ErrorCode.AI_UNAVAILABLE, _UNAVAILABLE_REASON)

    # Read with a hard ceiling: never buffer an unbounded upload into memory.
    data = await image.read(MAX_IMAGE_BYTES + 1)
    analyser = VisionService(ai_service=service)

    async with _scope(provider_router):
        result, facts, provider, fallback_used = await analyser.analyse(
            data=data,
            content_type=image.content_type,
            question=question,
            mode=mode,
            target_language=target_language,
        )
    model = _route_metadata(provider_router)[1] or analyser.model_name

    warnings: list[str] = []
    if result.detected.confidence == "low" or not result.detected.name:
        warnings.append(
            "The image could not be identified with confidence. No name is asserted."
        )
    if result.extracted_text:
        warnings.append(
            "Text in the image is shown as data from the photo, not as guidance."
        )
    warnings.append(
        "Image recognition cannot confirm a location: treat any place as unverified."
    )
    # Mode-specific disclosure: the model's section is opinion, not provider data.
    if result.food is not None:
        warnings.append(
            "Ingredients, allergens and food safety cannot be confirmed from a photo."
        )
    if result.translation is not None:
        warnings.append(
            "Translated text is AI output from the photo; verify anything safety-critical."
        )
    if result.landmark is not None:
        warnings.append(
            "History and visiting information are AI context, not a map provider record."
        )

    return VisionAnalysisResponse(
        result=result,
        mode=mode,
        question=question,
        image=facts,
        model=model,
        provider=provider,
        fallback_used=fallback_used,
        warnings=warnings,
        request_id=request_id_of(request),
    )

@router.post(
    "/vision/follow-up",
    response_model=VisionFollowUpResponse,
    summary="Travel Lens: ask a follow-up question about the same image",
)
async def ai_vision_follow_up(
    request: Request,
    service: AiServiceDep,
    configured: AiConfiguredDep,
    provider_router: ProviderRouterDep,
    image: Annotated[UploadFile, File(description="JPEG, PNG or WebP; max 2 MiB")],
    question: Annotated[str, Form(min_length=1, max_length=MAX_QUESTION_CHARS)],
    mode: Annotated[AnalysisMode, Form()] = "auto",
    history: Annotated[str | None, Form()] = None,
) -> VisionFollowUpResponse:
    """One question about the current image.

    The image is sent again with each question instead of being cached server-side, so a
    session cannot leak into another one and nothing is retained.
    """
    if not configured:
        raise ApiError(503, ErrorCode.AI_UNAVAILABLE, _UNAVAILABLE_REASON)

    parsed_history = _parse_history(history)
    # Read with a hard ceiling: never buffer an unbounded upload into memory.
    data = await image.read(MAX_IMAGE_BYTES + 1)
    analyser = VisionService(ai_service=service)

    async with _scope(provider_router):
        answer, provider, fallback_used = await analyser.follow_up(
            data=data,
            content_type=image.content_type,
            question=question,
            history=parsed_history,
            mode=mode,
        )

    return VisionFollowUpResponse(
        answer=answer,
        provider=provider,
        fallback_used=fallback_used,
        request_id=request_id_of(request),
    )

def _parse_history(raw: str | None) -> list[ChatTurn]:
    """Decode the bounded transcript the client sent. Malformed input is a caller error."""
    if not raw:
        return []
    try:
        payload = json.loads(raw)
    except json.JSONDecodeError as exc:
        raise ApiError(400, ErrorCode.INVALID_REQUEST, "history is not valid JSON.") from exc
    if not isinstance(payload, list):
        raise ApiError(400, ErrorCode.INVALID_REQUEST, "history must be a list.")
    turns: list[ChatTurn] = []
    for entry in payload[:MAX_HISTORY_MESSAGES]:
        if not isinstance(entry, dict):
            continue
        try:
            turns.append(ChatTurn.model_validate(entry))
        except Exception as exc:
            raise ApiError(
                400, ErrorCode.INVALID_REQUEST, "history contains an invalid turn."
            ) from exc
    return turns

@router.post(
    "/vision/landmark/match",
    response_model=LandmarkMatchResponse,
    summary="Travel Lens: resolve a landmark hypothesis against provider records",
)
async def ai_vision_landmark_match(
    payload: LandmarkMatchRequest,
    service: AiServiceDep,
    configured: AiConfiguredDep,
    geoapify: GeoapifyDep,
) -> LandmarkMatchResponse:
    """Match an AI landmark name to real places. No model call, so no AI quota is spent."""
    if not configured:
        raise ApiError(503, ErrorCode.AI_UNAVAILABLE, _UNAVAILABLE_REASON)

    matcher = LandmarkMatcher(geoapify=geoapify)
    response = await matcher.match(
        name=payload.name,
        alternatives=payload.alternatives,
        # Only ever the fix the user explicitly shared for this action.
        location=payload.location,
        location_label=payload.location_label,
    )
    return response.model_copy(update={"location_shared": payload.location is not None})

@router.post(
    "/vision/restaurants",
    response_model=NearbyRestaurantResponse,
    summary="Travel Lens: restaurants that may be relevant to a dish",
)
async def ai_vision_restaurants(
    payload: NearbyRestaurantRequest,
    service: AiServiceDep,
    configured: AiConfiguredDep,
    settings: SettingsDep,
    geoapify: GeoapifyDep,
    provider_router: ProviderRouterDep,
) -> NearbyRestaurantResponse:
    """Reuse Smart Explore for restaurant discovery; never claim a menu."""
    if not configured:
        raise ApiError(503, ErrorCode.AI_UNAVAILABLE, _UNAVAILABLE_REASON)

    recommender = RecommendationService(
        ai_service=service,
        geoapify=geoapify,
        max_results=settings.geoapify_max_results,
        max_calls=settings.ai_max_tool_calls,
    )
    finder = RestaurantFinder(recommender=recommender)
    async with _scope(provider_router):
        return await finder.find(payload)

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
    provider_router: ProviderRouterDep,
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
    async with _scope(provider_router):
        response = await orchestrator.run(payload, request_id=request_id_of(request))

    provider, model, fallback_used = _route_metadata(provider_router)
    if provider_router is None and not model:
        return response
    updated_sources = [
        source.model_copy(update={"provider": provider})
        if source.provider == "gemini" and provider in {"gemini", "groq"}
        else source
        for source in response.sources
    ]
    return response.model_copy(
        update={
            "provider": provider or "gemini",
            "model": model or response.model,
            "fallback_used": fallback_used,
            "sources": updated_sources,
        }
    )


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

@router.post(
    "/guide/generate",
    response_model=GuideResponse,
    summary="Personal tour guide for one destination",
)
async def ai_guide_generate(
    payload: GuideGenerationRequest,
    request: Request,
    service: AiServiceDep,
    configured: AiConfiguredDep,
    geoapify: GeoapifyDep,
    provider_router: ProviderRouterDep,
) -> GuideResponse:
    """Generate a narrated guide. The destination identity is resolved by the provider."""
    if not configured:
        raise ApiError(503, ErrorCode.AI_UNAVAILABLE, _UNAVAILABLE_REASON)

    guide = GuideService(ai_service=service, geoapify=geoapify)
    async with _scope(provider_router):
        response = await guide.generate(payload)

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
    "/guide/follow-up",
    response_model=GuideFollowUpResponse,
    summary="One question about the destination the guide describes",
)
async def ai_guide_follow_up(
    payload: GuideFollowUpRequest,
    request: Request,
    service: AiServiceDep,
    configured: AiConfiguredDep,
    geoapify: GeoapifyDep,
    provider_router: ProviderRouterDep,
) -> GuideFollowUpResponse:
    """Destination-scoped Q&A. History is the caller's own bounded transcript."""
    if not configured:
        raise ApiError(503, ErrorCode.AI_UNAVAILABLE, _UNAVAILABLE_REASON)

    guide = GuideService(ai_service=service, geoapify=geoapify)
    async with _scope(provider_router):
        response = await guide.follow_up(payload)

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
    "/quests/generate",
    response_model=QuestGenerationResponse,
    summary="Adventure Mode: generate safe travel quests",
)
async def ai_quests_generate(
    payload: QuestGenerationRequest,
    request: Request,
    service: AiServiceDep,
    configured: AiConfiguredDep,
    geoapify: GeoapifyDep,
    provider_router: ProviderRouterDep,
) -> QuestGenerationResponse:
    """Generate up to five quests. XP is assigned by the app, never by the model."""
    if not configured:
        raise ApiError(503, ErrorCode.AI_UNAVAILABLE, _UNAVAILABLE_REASON)

    # The provider client is what turns a model-named place into a real record.
    quests = QuestService(ai_service=service, geoapify=geoapify)
    async with _scope(provider_router):
        response = await quests.generate_quests(payload)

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
    "/quests/validate-photo",
    response_model=PhotoValidationResponse,
    summary="Adventure Mode: validate photo evidence for one objective",
)
async def ai_quests_validate_photo(
    request: Request,
    service: AiServiceDep,
    configured: AiConfiguredDep,
    provider_router: ProviderRouterDep,
    image: Annotated[UploadFile, File(description="JPEG, PNG or WebP; max 2 MiB")],
    objective: Annotated[str, Form(min_length=1, max_length=500)],
) -> PhotoValidationResponse:
    """Validate one photo against one objective. Only MATCH satisfies the objective."""
    if not configured:
        raise ApiError(503, ErrorCode.AI_UNAVAILABLE, _UNAVAILABLE_REASON)

    # Read with a hard ceiling: never buffer an unbounded upload into memory.
    data = await image.read(MAX_IMAGE_BYTES + 1)
    quests = QuestService(ai_service=service)
    async with _scope(provider_router):
        response = await quests.validate_photo(
            objective_description=objective,
            data=data,
            content_type=image.content_type,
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


@router.post(
    "/journal/summarise",
    response_model=JournalSummaryResponse,
    summary="Travel journal: summarise the user's own entry (P9.5)",
)
async def ai_journal_summarise(
    payload: JournalSummaryRequest,
    request: Request,
    service: AiServiceDep,
    configured: AiConfiguredDep,
    provider_router: ProviderRouterDep,
) -> JournalSummaryResponse:
    """Summarise one journal entry.

    The instruction is server-controlled, so a client can supply only its own text and a
    language. The summary is returned separately; it never replaces the original entry.
    """
    if not configured:
        raise ApiError(503, ErrorCode.AI_UNAVAILABLE, _UNAVAILABLE_REASON)

    journal = JournalService(ai_service=service)
    async with _scope(provider_router):
        response = await journal.summarise(payload)

    provider, model, fallback_used = _route_metadata(provider_router)
    return response.model_copy(
        update={
            "provider": provider or "gemini",
            "model": model or response.model,
            "fallback_used": fallback_used,
        }
    )
