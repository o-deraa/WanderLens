"""Smart Explore: intent extraction, typed recommendations, and the P5 hardening.

Covers the guarantees that matter for correctness rather than styling:

* unknown constraints stay unknown and defaults are disclosed,
* recommendations only ever reference provider-returned places,
* verified attributes are never synthesised,
* inferred suitability is kept separate from fact,
* the AI request deadline cuts a hung handler, and
* a route over client-claimed coordinates downgrades grounding.
"""

from __future__ import annotations

import httpx
import pytest

from app.core.errors import ApiError, ErrorCode
from app.schemas.recommendations import (
    InferredAttributes,
    IntentBasedRecommendationRequest,
    PlaceRecommendation,
    VerifiedAttributes,
)
from app.services.ai.contract import StructuredGenerationResult, TokenUsage
from app.services.ai.recommend import RecommendationService
from app.services.geoapify.models import GeoPoint
from tests.conftest import make_geo_client

SURABAYA = {"latitude": -7.2575, "longitude": 112.7521}


# ----------------------------------------------------------------------- fakes
class _StructuredAi:
    """Returns queued structured payloads; records the prompts it was given."""

    def __init__(self, payloads: list[dict]) -> None:
        self._payloads = list(payloads)
        self.prompts: list[str] = []

    @property
    def model_name(self) -> str:
        return "test-model"

    async def generate_structured(self, request) -> StructuredGenerationResult:  # type: ignore[no-untyped-def]
        self.prompts.append(request.prompt)
        data = self._payloads.pop(0) if self._payloads else {}
        model = request.response_model.model_validate(data)
        return StructuredGenerationResult(
            data=model, model="test-model", usage=TokenUsage(total_tokens=1)
        )


def _places(*names: str) -> list[dict]:
    return [{"place_id": f"id-{name}", "name": name} for name in names]


def _collection(features: list[tuple[str, str, float, float]]) -> dict:
    return {
        "type": "FeatureCollection",
        "features": [
            {
                "type": "Feature",
                "properties": {
                    "place_id": place_id,
                    "name": name,
                    "formatted": f"{name} Street",
                    "categories": ["catering.cafe"],
                    "city": "Surabaya",
                },
                "geometry": {"type": "Point", "coordinates": [lon, lat]},
            }
            for place_id, name, lat, lon in features
        ],
    }


# ------------------------------------------------------------------ intent
@pytest.mark.asyncio
async def test_unknown_constraints_stay_unknown() -> None:
    """A vague prompt must not invent a budget, duration or accessibility need."""
    ai = _StructuredAi([{"activities": ["grab coffee"], "categories": ["cafe"]}])
    geo = make_geo_client(lambda request: httpx.Response(200, json=_collection([])))
    service = RecommendationService(ai_service=ai, geoapify=geo)

    intent, _ = await service.extract_intent(
        prompt="find me coffee", location=None, location_label=None
    )

    assert intent.budget_amount is None
    assert intent.available_minutes is None
    assert intent.budget_currency is None
    assert intent.accessibility == []
    # ...and the absence is explicitly reported rather than silently defaulted.
    assert "budget_amount" in intent.unknown
    assert "available_minutes" in intent.unknown


@pytest.mark.asyncio
async def test_defaults_are_disclosed_as_assumptions() -> None:
    ai = _StructuredAi([{"categories": ["cafe"]}])
    geo = make_geo_client(lambda request: httpx.Response(200, json=_collection([])))
    service = RecommendationService(ai_service=ai, geoapify=geo)

    intent, _ = await service.extract_intent(prompt="coffee", location=None, location_label=None)

    assert intent.search_radius_meters is not None
    assert intent.transport == "walk"
    # Every filled-in value must say it was a default, not something the user said.
    joined = " ".join(intent.assumptions)
    assert "search_radius_meters" in joined
    assert "transport" in joined
    assert "area" in joined


@pytest.mark.asyncio
async def test_client_transport_is_not_reported_as_a_default() -> None:
    """A mode the client sent must not be disclosed as "user gave no preference".

    Live regression: the itinerary sent ``bicycle``, routed bicycle, and still reported
    ``transport=walk (default: user gave no preference)``.
    """
    ai = _StructuredAi([{"categories": ["cafe"]}])
    geo = make_geo_client(lambda request: httpx.Response(200, json=_collection([])))
    service = RecommendationService(ai_service=ai, geoapify=geo)

    intent = service._build_intent(  # noqa: SLF001
        await service._extract("a cafe and a museum", candidates=None),  # noqa: SLF001
        None,
        None,
        "bicycle",
    )

    assert intent.transport == "bicycle"
    assert not any("transport=" in a for a in intent.assumptions)

@pytest.mark.asyncio
async def test_explicit_location_is_marked_user_selected() -> None:
    ai = _StructuredAi([{"categories": ["cafe"]}])
    geo = make_geo_client(lambda request: httpx.Response(200, json=_collection([])))
    service = RecommendationService(ai_service=ai, geoapify=geo)

    intent, _ = await service.extract_intent(
        prompt="coffee", location=(-7.2575, 112.7521), location_label="Here"
    )

    assert intent.area is not None
    assert intent.area.origin == "user_selected"
    assert intent.area.center.latitude == pytest.approx(-7.2575)
    assert not any("area=" in a for a in intent.assumptions)


@pytest.mark.asyncio
async def test_user_stated_values_are_kept_verbatim() -> None:
    ai = _StructuredAi(
        [
            {
                "categories": ["street_food"],
                "available_minutes": 45,
                "budget_amount": 50_000,
                "budget_currency": "IDR",
                "transport": "walk",
                "preferences": ["cheap"],
                "accessibility": ["wheelchair_accessible"],
            }
        ]
    )
    geo = make_geo_client(lambda request: httpx.Response(200, json=_collection([])))
    service = RecommendationService(ai_service=ai, geoapify=geo)

    intent, _ = await service.extract_intent(
        prompt="cheap street food for 45 min, budget 50k IDR, wheelchair", location=None,
        location_label=None,
    )

    assert intent.available_minutes == 45
    assert intent.budget_amount == 50_000
    assert intent.budget_currency == "IDR"
    assert intent.accessibility == ["wheelchair_accessible"]
    assert "cheap" in intent.preferences


# --------------------------------------------------------- recommendations
async def test_a_request_naming_no_category_returns_nothing() -> None:
    """Regression: a nonsense query must not silently become a cafe search.

    A default category used to be filled in when extraction found none, so "xyzzy"
    returned real cafes. Reporting "I could not tell what you want" is the honest answer.
    """
    ai = _StructuredAi([{}])  # extraction produced no categories at all
    calls = {"n": 0}

    def handler(request: httpx.Request) -> httpx.Response:
        calls["n"] += 1
        return httpx.Response(200, json=_collection([("id-A", "Cafe A", -7.25, 112.75)]))

    geo = make_geo_client(handler)
    service = RecommendationService(ai_service=ai, geoapify=geo)

    result = await service.recommend(IntentBasedRecommendationRequest(prompt="xyzzy"))

    assert result.status == "empty"
    assert result.recommendations == []
    assert result.intent.categories == []
    assert result.intent.assumptions == [
        a for a in result.intent.assumptions if "categories=" not in a
    ]
    assert result.limitations and "could not tell" in result.limitations[0]
    # No provider search should have been issued for an unknown category.
    assert calls["n"] == 0


@pytest.mark.asyncio
async def test_a_named_category_word_survives_an_empty_extraction() -> None:
    """If the model extracts nothing but the user typed a real category word, honour it.

    The extraction model is flaky; silently returning nothing for "hotel" is worse than
    mapping the literal word the user typed onto its category and searching. This is a
    lookup, not invention: an unknown word (see the xyzzy test) still returns nothing.
    """
    ai = _StructuredAi([{}])  # model produced no categories
    calls = {"n": 0}

    def handler(request: httpx.Request) -> httpx.Response:
        calls["n"] += 1
        return httpx.Response(200, json=_collection([("id-H", "Hotel H", -7.25, 112.75)]))

    geo = make_geo_client(handler)
    service = RecommendationService(ai_service=ai, geoapify=geo)

    result = await service.recommend(IntentBasedRecommendationRequest(prompt="a hotel"))

    assert result.intent.categories == ["accommodation"]
    # A real provider search was issued instead of short-circuiting on the empty extraction.
    assert calls["n"] >= 1


async def test_every_recommendation_carries_a_reason() -> None:
    """Regression: unranked places must not be padded in with an empty explanation.

    Padding produced cards whose "why it matches" block was blank, implying a match the
    model never claimed.
    """
    ai = _StructuredAi(
        [
            {"categories": ["cafe"]},
            # Only one of the two candidates is ranked.
            {"ranked": [{"place_id": "id-A", "reason": "quiet", "confidence": 0.9}]},
        ]
    )
    geo = make_geo_client(
        lambda request: httpx.Response(
            200,
            json=_collection(
                [("id-A", "Cafe A", -7.25, 112.75), ("id-B", "Cafe B", -7.26, 112.76)]
            ),
        )
    )
    service = RecommendationService(ai_service=ai, geoapify=geo)

    result = await service.recommend(IntentBasedRecommendationRequest(prompt="quiet cafe"))

    assert [r.place_id for r in result.recommendations] == ["id-A"]
    assert all(r.inferred.reason for r in result.recommendations)


async def test_no_default_category_assumption_is_recorded() -> None:
    """The removed default must not come back as a disclosed assumption either."""
    ai = _StructuredAi([{"categories": ["museum"]}])
    geo = make_geo_client(lambda request: httpx.Response(200, json=_collection([])))
    service = RecommendationService(ai_service=ai, geoapify=geo)

    intent, _ = await service.extract_intent(
        prompt="museums", location=None, location_label=None
    )

    assert intent.categories == ["museum"]
    assert not any("categories=" in a for a in intent.assumptions)


@pytest.mark.asyncio
async def test_recommendations_come_from_provider_records_only() -> None:
    ai = _StructuredAi(
        [
            {"categories": ["cafe"]},
            {
                "ranked": [
                    {"place_id": "id-A", "reason": "quiet", "confidence": 0.9,
                     "matches": ["quiet"]},
                    # A hallucinated id must be dropped, never surfaced.
                    {"place_id": "does-not-exist", "reason": "made up", "confidence": 1.0},
                ]
            },
        ]
    )
    geo = make_geo_client(
        lambda request: httpx.Response(
            200, json=_collection([("id-A", "Cafe A", -7.25, 112.75)])
        )
    )
    service = RecommendationService(ai_service=ai, geoapify=geo)

    result = await service.recommend(
        IntentBasedRecommendationRequest(prompt="quiet cafe", location=GeoPoint(**SURABAYA))
    )

    assert result.status == "ok"
    assert [r.place_id for r in result.recommendations] == ["id-A"]
    assert all(r.place_id != "does-not-exist" for r in result.recommendations)


@pytest.mark.asyncio
async def test_verified_attributes_are_never_synthesised() -> None:
    ai = _StructuredAi(
        [
            {"categories": ["cafe"]},
            {"ranked": [{"place_id": "id-A", "reason": "fits", "confidence": 0.8}]},
        ]
    )
    geo = make_geo_client(
        lambda request: httpx.Response(
            200, json=_collection([("id-A", "Cafe A", -7.25, 112.75)])
        )
    )
    service = RecommendationService(ai_service=ai, geoapify=geo)

    result = await service.recommend(IntentBasedRecommendationRequest(prompt="cafe"))
    place = result.recommendations[0]

    # The provider returned no opening hours, so none may be invented.
    assert place.verified.opening_hours is None
    # Facts came from the provider.
    assert place.verified.city == "Surabaya"
    assert place.verified.formatted_address == "Cafe A Street"
    # The opinion is kept separate and labelled as such.
    assert place.inferred.reason == "fits"
    assert place.inferred.confidence == pytest.approx(0.8)


@pytest.mark.asyncio
async def test_inferred_is_distinct_from_verified_type() -> None:
    """A guard so a future refactor cannot merge the two into one flat model."""
    assert set(PlaceRecommendation.model_fields) >= {"verified", "inferred"}
    assert set(VerifiedAttributes.model_fields) & set(InferredAttributes.model_fields) == set()
    assert "reason" not in VerifiedAttributes.model_fields
    assert "opening_hours" not in InferredAttributes.model_fields


@pytest.mark.asyncio
async def test_empty_results_are_reported_not_faked() -> None:
    ai = _StructuredAi([{"categories": ["cafe"]}])
    geo = make_geo_client(lambda request: httpx.Response(200, json=_collection([])))
    service = RecommendationService(ai_service=ai, geoapify=geo)

    result = await service.recommend(IntentBasedRecommendationRequest(prompt="cafe"))

    assert result.status == "empty"
    assert result.recommendations == []
    assert result.grounding == "unverified"
    assert result.limitations


@pytest.mark.asyncio
async def test_provider_failure_yields_partial_not_invented_places() -> None:
    ai = _StructuredAi([{"categories": ["cafe"]}])
    geo = make_geo_client(lambda request: httpx.Response(503, json={"message": "down"}))
    service = RecommendationService(ai_service=ai, geoapify=geo)

    result = await service.recommend(IntentBasedRecommendationRequest(prompt="cafe"))

    assert result.status == "partial"
    assert result.recommendations == []
    assert result.warnings


@pytest.mark.asyncio
async def test_tool_call_limit_bounds_provider_usage() -> None:
    ai = _StructuredAi([{"categories": ["cafe", "restaurant", "bar", "museum"]}])
    calls = {"n": 0}

    def handler(request: httpx.Request) -> httpx.Response:
        calls["n"] += 1
        return httpx.Response(200, json=_collection([]))

    geo = make_geo_client(handler)
    service = RecommendationService(ai_service=ai, geoapify=geo, max_calls=2)

    await service.recommend(IntentBasedRecommendationRequest(prompt="anything"))

    assert calls["n"] <= 2


@pytest.mark.asyncio
async def test_distance_is_measured_from_the_search_centre() -> None:
    ai = _StructuredAi(
        [{"categories": ["cafe"]}, {"ranked": [{"place_id": "id-A", "confidence": 0.5}]}]
    )
    geo = make_geo_client(
        lambda request: httpx.Response(
            200, json=_collection([("id-A", "Cafe A", -7.2575, 112.7521)])
        )
    )
    service = RecommendationService(ai_service=ai, geoapify=geo)

    result = await service.recommend(
        IntentBasedRecommendationRequest(prompt="cafe", location=GeoPoint(**SURABAYA))
    )

    # Same coordinate as the centre, so the distance is zero rather than invented.
    assert result.recommendations[0].distance_meters == pytest.approx(0.0, abs=1.0)


@pytest.mark.asyncio
async def test_missing_geospatial_provider_raises_unavailable() -> None:
    ai = _StructuredAi([{"categories": ["cafe"]}])
    geo = make_geo_client(lambda request: httpx.Response(200, json={}), api_key=None)
    service = RecommendationService(ai_service=ai, geoapify=geo)

    with pytest.raises(ApiError) as exc:
        await service.recommend(IntentBasedRecommendationRequest(prompt="cafe"))

    assert exc.value.code is ErrorCode.AI_UNAVAILABLE


# ---------------------------------------------------------------- deadline
def test_deadline_returns_a_timeout_envelope() -> None:
    """A handler that never finishes must be cut off with a retryable 504."""
    from fastapi import FastAPI
    from fastapi.testclient import TestClient

    from app.core.deadline import AiRequestDeadlineMiddleware

    app = FastAPI()

    @app.post("/api/v1/ai/grounded")
    async def hang() -> dict:  # pragma: no cover - never returns
        import asyncio

        await asyncio.sleep(30)
        return {}

    app.add_middleware(AiRequestDeadlineMiddleware, seconds=0.2)

    with TestClient(app) as client:
        response = client.post("/api/v1/ai/grounded", json={})

    assert response.status_code == 504
    body = response.json()
    assert body["error"]["code"] == ErrorCode.AI_TIMEOUT
    assert body["error"]["retryable"] is True


def test_deadline_does_not_affect_other_paths() -> None:
    from fastapi import FastAPI
    from fastapi.testclient import TestClient

    from app.core.deadline import AiRequestDeadlineMiddleware

    app = FastAPI()

    @app.get("/api/v1/health")
    async def health() -> dict:
        import asyncio

        await asyncio.sleep(0.3)
        return {"status": "ok"}

    app.add_middleware(AiRequestDeadlineMiddleware, seconds=0.1)

    with TestClient(app) as client:
        assert client.get("/api/v1/health").status_code == 200


def test_deadline_is_configurable() -> None:
    from app.config import Settings

    assert Settings.model_fields["ai_request_deadline_seconds"].default == 60.0
