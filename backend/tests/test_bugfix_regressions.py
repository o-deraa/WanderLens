"""Regression tests for bugs identified in the WanderLens audit."""

from __future__ import annotations

import asyncio
import io
import json
from typing import Any

import httpx
import pytest
from PIL import Image
from pydantic import BaseModel, ValidationError

from app.core.deadline import _DEADLINE_PATHS
from app.core.errors import ApiError, ErrorCode
from app.main import create_app
from app.schemas.guide import GuideAnswer, GuideBody, GuideGenerationRequest, GuidePlaceInput
from app.schemas.itinerary import DestinationInput, ItineraryGenerationRequest
from app.schemas.recommendations import IntentBasedRecommendationRequest
from app.schemas.vision import VisionAnalysisResult
from app.schemas.vision_features import NearbyRestaurantRequest
from app.schemas.vision_modes import FollowUpAnswer, LandmarkDetails
from app.services.ai.circuit import CircuitBreaker
from app.services.ai.contract import (
    ModelTurn,
    MultimodalGenerationResult,
    StructuredGenerationResult,
    TextGenerationRequest,
    TextGenerationResult,
    TokenUsage,
)
from app.services.ai.groq import UnavailableGroqService
from app.services.ai.guide import GuideService
from app.services.ai.itinerary import ItineraryService, explicit_minutes
from app.services.ai.quest import _QuestListBody
from app.services.ai.quota_store import QuotaStore
from app.services.ai.recommend import RecommendationService
from app.services.ai.router import ProviderRouter
from app.services.ai.schema import UnsupportedSchemaError, pydantic_to_json_schema
from app.services.geoapify.models import GeoPoint, RouteInfo, RouteLegInfo, VerifiedPlace
from app.services.vision.restaurants import RestaurantFinder
from tests.conftest import make_geo_client, make_settings


def _jpeg_bytes() -> bytes:
    buf = io.BytesIO()
    Image.new("RGB", (24, 24), color=(10, 120, 200)).save(buf, format="JPEG")
    return buf.getvalue()


class _RouterStub:
    def __init__(
        self,
        name: str = "gemini",
        model: str = "gemini-3.8-flash",
        *,
        available: bool = True,
        vision_model: str = "qwen/qwen3.8-27b",
        outcomes: list[Any] | None = None,
        delay: float = 0.0,
    ) -> None:
        self.name = name
        self.model_name = model
        self.vision_model_name = vision_model
        self.available = available
        self.outcomes = list(outcomes or [])
        self.delay = delay
        self.calls = 0

    async def _next(self, default: Any) -> Any:
        self.calls += 1
        if self.delay:
            await asyncio.sleep(self.delay)
        item = self.outcomes.pop(0) if self.outcomes else default
        if isinstance(item, BaseException):
            raise item
        return item

    async def generate_text(self, request: Any) -> TextGenerationResult:
        return await self._next(
            TextGenerationResult(
                text=f"from {self.name}",
                model=self.model_name,
                usage=TokenUsage(total_tokens=20),
            )
        )

    async def generate_structured(self, request: Any) -> StructuredGenerationResult:
        item = await self._next(None)
        if callable(item):
            item = item(request)
        return StructuredGenerationResult(
            data=item,
            model=self.model_name,
            usage=TokenUsage(total_tokens=15),
        )

    async def tool_turn(self, request: Any) -> ModelTurn:
        return await self._next(
            ModelTurn(text=f"from {self.name}", usage=TokenUsage(total_tokens=12))
        )

    async def generate_multimodal(self, request: Any) -> MultimodalGenerationResult:
        return await self._next(
            MultimodalGenerationResult(
                text=json.dumps({"answer": "Looks like a monument.", "confidence": "medium"}),
                model=self.vision_model_name,
                usage=TokenUsage(total_tokens=30),
            )
        )


def test_c1_vision_follow_up_accepts_multipart_image_upload(tmp_path) -> None:
    from fastapi.testclient import TestClient

    settings = make_settings(
        gemini_api_key="AIzaTestKey000000000000000000000000000",
        ai_quota_db_path=str(tmp_path / "q.sqlite3"),
    )
    app = create_app(settings=settings)
    with TestClient(app) as client:
        router = ProviderRouter(primary=_RouterStub())
        app.state.provider_router = router
        app.state.ai_service = router
        app.state.ai_configured = True
        response = client.post(
            "/api/v1/ai/vision/follow-up",
            files={"image": ("photo.jpg", _jpeg_bytes(), "image/jpeg")},
            data={"question": "What is this?", "mode": "auto", "history": "[]"},
        )
    assert response.status_code == 200
    assert "monument" in response.json()["answer"]["answer"]


async def test_c2_vision_restaurants_maps_place_recommendations() -> None:
    place = VerifiedPlace(
        place_id="p1",
        name="Warung Test",
        point=GeoPoint(latitude=-7.25, longitude=112.75),
        categories=["catering.restaurant"],
        formatted_address="Jl. Test 1",
    )

    class _StubGeo:
        available = True

        async def find_nearby_places(self, query: Any) -> list[VerifiedPlace]:
            return [place]

    def _payload(req: Any) -> Any:
        if req.response_model.__name__ == "_IntentExtraction":
            return req.response_model(categories=["restaurant"], keywords=["nasi goreng"])
        return req.response_model(ranked=[{"place_id": "p1", "reason": "Tasty", "confidence": 0.9}])

    rec_svc = RecommendationService(
        ai_service=_RouterStub(outcomes=[_payload, _payload]),
        geoapify=_StubGeo(),  # type: ignore[arg-type]
    )
    finder = RestaurantFinder(recommender=rec_svc)
    res = await finder.find(
        NearbyRestaurantRequest(
            prompt="Nasi Goreng",
            location=GeoPoint(latitude=-7.25, longitude=112.75),
        )
    )
    assert res.status == "ok"
    assert len(res.items) == 1
    assert res.items[0].place_id == "p1"
    assert res.items[0].serves_dish_confirmed is False


def test_h2_quests_generate_preserves_destination_and_objective_names(tmp_path) -> None:
    from fastapi.testclient import TestClient

    p_a = VerifiedPlace(
        place_id="id_a",
        name="Museum A",
        point=GeoPoint(latitude=-7.25, longitude=112.75),
        categories=["tourism.museum"],
        formatted_address="Addr A",
    )
    p_b = VerifiedPlace(
        place_id="id_b",
        name="Park B",
        point=GeoPoint(latitude=-7.26, longitude=112.76),
        categories=["leisure.park"],
        formatted_address="Addr B",
    )

    class _MultiGeo:
        available = True

        async def search_places(self, *, text: str, **kwargs: Any) -> list[VerifiedPlace]:
            if "Museum" in text:
                return [p_a]
            if "Park" in text:
                return [p_b]
            return []

    def _quest_payload(req: Any) -> Any:
        return req.response_model(
            quests=[
                {
                    "title": "City Walk",
                    "description": "Visit two spots.",
                    "difficulty": "easy",
                    "objectives": [
                        {"description": "Go to Museum A", "target_place_name": "Museum A"},
                        {"description": "Go to Park B", "target_place_name": "Park B"},
                    ],
                }
            ]
        )

    settings = make_settings(
        gemini_api_key="AIzaTestKey000000000000000000000000000",
        geoapify_api_key="geotestkey00000000000000000000aa",
        ai_quota_db_path=str(tmp_path / "q.sqlite3"),
    )
    app = create_app(settings=settings)
    with TestClient(app) as client:
        router = ProviderRouter(primary=_RouterStub(outcomes=[_quest_payload]))
        app.state.provider_router = router
        app.state.ai_service = router
        app.state.ai_configured = True
        app.state.geoapify_client = _MultiGeo()
        res = client.post(
            "/api/v1/ai/quests/generate",
            json={"location": {"latitude": -7.25, "longitude": 112.75}},
        )

    assert res.status_code == 200
    q0 = res.json()["quests"][0]
    assert q0["provider_destination"]["formatted_address"] == "Addr A"
    assert q0["provider_destination"]["categories"] == ["tourism.museum"]
    assert q0["objectives"][0]["target_place_name"] == "Museum A"
    assert q0["objectives"][1]["target_place_name"] == "Park B"


def test_h6_grounded_discloses_fallback_provider_and_model(tmp_path) -> None:
    from fastapi.testclient import TestClient

    settings = make_settings(
        gemini_api_key="AIzaTestKey000000000000000000000000000",
        groq_api_key="gsk_test000000000000000000000000000",
        ai_quota_db_path=str(tmp_path / "q.sqlite3"),
    )
    app = create_app(settings=settings)
    with TestClient(app) as client:
        err = ApiError(429, ErrorCode.AI_QUOTA_EXCEEDED, "429", fallback_eligible=True)
        router = ProviderRouter(
            primary=_RouterStub("gemini", "gemini-3.8-flash", outcomes=[err]),
            fallback=_RouterStub("groq", "openai/gpt-oss-120b"),
            fallback_enabled=True,
        )
        app.state.provider_router = router
        app.state.ai_service = router
        app.state.ai_configured = True
        res = client.post("/api/v1/ai/grounded", json={"prompt": "Hello"})

    assert res.status_code == 200
    body = res.json()
    assert body["provider"] == "groq"
    assert body["model"] == "openai/gpt-oss-120b"
    assert body["fallback_used"] is True
    assert any(s["provider"] == "groq" for s in body["sources"])


async def test_h5_single_provider_preserves_429_and_non_transient_400_skips_circuit(
    tmp_path,
) -> None:
    store = QuotaStore(tmp_path / "q.sqlite3")
    cb = CircuitBreaker(store, threshold=3, cooldown_seconds=300)
    err_429 = ApiError(
        429,
        ErrorCode.AI_QUOTA_EXCEEDED,
        "rate limited",
        fallback_eligible=True,
        details={"retry_after_seconds": 42},
    )
    router = ProviderRouter(
        primary=_RouterStub("gemini", outcomes=[err_429]),
        fallback=UnavailableGroqService("not configured"),
        fallback_enabled=True,
        circuit=cb,
        quota_store=store,
    )
    with pytest.raises(ApiError) as exc_info:
        async with router.request_scope():
            await router.generate_text(TextGenerationRequest(prompt="hi"))
    assert exc_info.value.status_code == 429
    assert exc_info.value.code == ErrorCode.AI_QUOTA_EXCEEDED
    assert exc_info.value.details.get("retry_after_seconds") == 42

    err_400 = ApiError(400, ErrorCode.INVALID_REQUEST, "bad", fallback_eligible=False)
    router_400 = ProviderRouter(
        primary=_RouterStub("gemini", outcomes=[err_400, err_400, err_400]),
        circuit=cb,
        quota_store=store,
    )
    for _ in range(3):
        with pytest.raises(ApiError):
            async with router_400.request_scope():
                await router_400.generate_text(TextGenerationRequest(prompt="hi"))
    assert store.circuit("gemini").is_open() is False


async def test_h5_m3_concurrent_last_route_retry_tokens_and_vision_budget(tmp_path) -> None:
    store = QuotaStore(tmp_path / "q.sqlite3")
    err_502 = ApiError(
        502, ErrorCode.AI_PROVIDER_ERROR, "boom", retryable=True, fallback_eligible=True
    )
    router = ProviderRouter(
        primary=_RouterStub(
            "gemini",
            "gemini-3.8-flash",
            outcomes=[
                err_502,
                TextGenerationResult(
                    text="ok", model="gemini-3.8-flash", usage=TokenUsage(total_tokens=45)
                ),
            ],
            delay=0.02,
        ),
        fallback=_RouterStub("groq", "openai/gpt-oss-120b"),
        fallback_enabled=True,
        quota_store=store,
        daily_request_budget=500,
        daily_token_budget=25,
    )
    async with router.request_scope():
        await router.generate_text(TextGenerationRequest(prompt="hi"))
    # Tokens on retry must be accounted.
    assert store.usage("gemini", "gemini-3.8-flash").tokens == 45

    # Concurrent tasks do not overwrite each other's last_route.
    r_race = ProviderRouter(
        primary=_RouterStub("gemini", "gemini-3.8-flash", delay=0.01),
        fallback=_RouterStub("groq", "openai/gpt-oss-120b"),
        fallback_enabled=True,
    )

    async def task_primary():
        async with r_race.request_scope():
            await r_race.generate_text(TextGenerationRequest(prompt="a"))
            await asyncio.sleep(0.04)
            return r_race.last_route

    async def task_fallback():
        await asyncio.sleep(0.02)
        r_race._primary = _RouterStub(
            "gemini",
            "gemini-3.8-flash",
            outcomes=[ApiError(504, ErrorCode.AI_TIMEOUT, "timeout", fallback_eligible=True)],
        )
        async with r_race.request_scope():
            await r_race.generate_text(TextGenerationRequest(prompt="b"))
            return r_race.last_route

    ra, rb = await asyncio.gather(task_primary(), task_fallback())
    assert ra is not None and ra.provider == "gemini" and ra.fallback_used is False
    assert rb is not None and rb.provider == "groq" and rb.fallback_used is True

    # Vision token budget blocks vision fallback when qwen token budget exhausted.
    store.record_request("groq", "qwen/qwen3.8-27b", tokens=30)
    router_v = ProviderRouter(
        primary=_RouterStub(
            "gemini",
            "gemini-3.8-flash",
            outcomes=[ApiError(429, ErrorCode.AI_QUOTA_EXCEEDED, "429", fallback_eligible=True)],
        ),
        fallback=_RouterStub("groq", "openai/gpt-oss-120b", vision_model="qwen/qwen3.8-27b"),
        fallback_enabled=True,
        quota_store=store,
        daily_request_budget=500,
        daily_token_budget=25,
    )
    import base64

    from app.services.ai.contract import ImageInput, MultimodalGenerationRequest

    with pytest.raises(ApiError) as exc_v:
        async with router_v.request_scope():
            await router_v.generate_multimodal(
                MultimodalGenerationRequest(
                    prompt="what?",
                    images=[
                        ImageInput(
                            mime_type="image/jpeg",
                            data_base64=base64.b64encode(_jpeg_bytes()).decode("ascii"),
                        )
                    ],
                )
            )
    assert exc_v.value.status_code == 429


async def test_h7_recommend_normalises_short_currency_and_rank_failure_is_partial() -> None:
    place = VerifiedPlace(
        place_id="p1",
        name="Warung",
        point=GeoPoint(latitude=-7.25, longitude=112.75),
        categories=["catering.restaurant"],
        formatted_address="Jl. Test",
    )

    class _StubGeo:
        available = True

        async def find_nearby_places(self, query: Any) -> list[VerifiedPlace]:
            return [place]

    def _extract_rp(req: Any) -> Any:
        return req.response_model(
            categories=["restaurant"], budget_currency="Rp", budget_amount=50000.0
        )

    rank_err = ApiError(502, ErrorCode.AI_PROVIDER_ERROR, "rank failed")
    svc = RecommendationService(
        ai_service=_RouterStub(outcomes=[_extract_rp, rank_err]),
        geoapify=_StubGeo(),  # type: ignore[arg-type]
    )
    res = await svc.recommend(
        IntentBasedRecommendationRequest(
            prompt="food under Rp 50000",
            location=GeoPoint(latitude=-7.25, longitude=112.75),
        )
    )
    assert res.intent.budget_currency == "IDR"
    assert res.status == "partial"
    assert res.grounding == "unverified"
    assert res.recommendations == []


async def test_m1_m2_itinerary_and_guide_fixes() -> None:
    assert explicit_minutes("cafes within 500m") is None
    assert explicit_minutes("an hour and a half") == 90

    geo_fail = make_geo_client(lambda request: httpx.Response(503, json={"message": "down"}))
    itin = ItineraryService(ai_service=_RouterStub(), geoapify=geo_fail)
    res = await itin.generate(
        ItineraryGenerationRequest(
            prompt="visit",
            origin=GeoPoint(latitude=-7.25, longitude=112.75),
            destinations=[
                DestinationInput(
                    place_id="c1",
                    name="Claimed Spot",
                    point=GeoPoint(latitude=-7.26, longitude=112.76),
                    origin="claimed",
                )
            ],
            recalculate_only=True,
        )
    )
    assert res.status == "unroutable"
    assert res.grounding == "unverified"
    assert res.stops[0].attribution == ""

    def _guide_payload(req: Any) -> Any:
        return req.response_model(
            introduction="Intro",
            history_and_culture="History",
            narration=[{"title": "Intro", "text": "Hello"}],
        )

    geo_empty = make_geo_client(lambda request: httpx.Response(404, json={"message": "not found"}))
    guide_svc = GuideService(ai_service=_RouterStub(outcomes=[_guide_payload]), geoapify=geo_empty)
    g_res = await guide_svc.generate(
        GuideGenerationRequest(
            place=GuidePlaceInput(
                place_id="unknown",
                name="Unknown Spot",
                point=GeoPoint(latitude=-7.25, longitude=112.75),
            )
        )
    )
    assert g_res.destination.origin == "claimed"
    assert g_res.sources == []


def test_m4_m5_m7_l1_schema_coercion_defs_deadline_and_inf() -> None:
    ans = FollowUpAnswer(answer="x" * 1500)
    assert len(ans.answer) == 1200

    lm = LandmarkDetails(
        architectural_characteristics=[f"a{i}" for i in range(10)],
        historical_context="h" * 1000,
    )
    assert len(lm.architectural_characteristics) == 6
    assert len(lm.historical_context) == 800

    vr = VisionAnalysisResult.model_validate(
        {"detected": {"type": "sign", "name": None}, "description": None, "observations": None}
    )
    assert vr.detected.name == ""
    assert vr.description == ""
    assert vr.observations == []

    gb = GuideBody(introduction="i" * 1000, narration=[{"title": "t" * 200, "text": "b" * 1500}])
    assert len(gb.introduction) == 800
    assert len(gb.narration[0].title) == 120
    assert len(gb.narration[0].text) == 1200
    assert len(GuideAnswer(answer="a" * 1500).answer) == 1200

    # _QuestListBody is Gemini & Groq strict-schema safe even with $defs recursion enabled.
    schema = pydantic_to_json_schema(_QuestListBody)
    assert "anyOf" not in json.dumps(schema)

    class _NestedOptional(BaseModel):
        value: str | None = None

    class _Outer(BaseModel):
        inner: _NestedOptional

    with pytest.raises(UnsupportedSchemaError):
        pydantic_to_json_schema(_Outer)

    assert "/api/v1/ai/journal/summarise" in _DEADLINE_PATHS

    with pytest.raises(ValidationError):
        ItineraryGenerationRequest(prompt="hi", budget_amount=float("inf"))
    with pytest.raises(ValidationError):
        RouteInfo(
            mode="walk",
            distance_meters=float("inf"),
            duration_seconds=10.0,
            straight_line_distance_meters=10.0,
            legs=[RouteLegInfo(distance_meters=10.0, duration_seconds=10.0)],
            waypoints=[
                GeoPoint(latitude=-7.25, longitude=112.75),
                GeoPoint(latitude=-7.26, longitude=112.76),
            ],
        )
