"""Itinerary generation sources, route geometry and route refresh (P5.4–P5.5).

These tests cover the parts of the contract that the first itinerary suite does not:

* a natural-language request is answered by reusing the Smart Explore discovery
  pipeline rather than a second, divergent one,
* provider-discovered candidates are the only ones that become destinations,
* route geometry keeps its MultiLineString segments and per-leg point counts,
* a route refresh spends no provider request and keeps the user's order.
"""

from __future__ import annotations

import httpx
import pytest

from app.schemas.itinerary import DestinationInput, ItineraryGenerationRequest
from app.services.ai.contract import StructuredGenerationResult, TokenUsage
from app.services.ai.itinerary import ItineraryService
from app.services.geoapify.models import GeoPoint
from tests.conftest import make_geo_client

SURABAYA = GeoPoint(latitude=-7.2575, longitude=112.7521)

class _QueuedAi:
    """Returns queued structured payloads in order and records every prompt."""

    def __init__(self, payloads: list[dict]) -> None:
        self._payloads = list(payloads)
        self.prompts: list[str] = []

    @property
    def model_name(self) -> str:
        return "test-model"

    async def generate_structured(self, request):  # type: ignore[no-untyped-def]
        self.prompts.append(request.prompt)
        payload = self._payloads.pop(0) if self._payloads else {}
        return StructuredGenerationResult(
            data=request.response_model.model_validate(payload),
            model="test-model",
            usage=TokenUsage(total_tokens=1),
        )

class _NeverCalledAi:
    """Fails the test if the model is asked anything at all."""

    model_name = "test-model"

    def __init__(self) -> None:
        self.calls = 0

    async def generate_structured(self, request):  # type: ignore[no-untyped-def]
        self.calls += 1
        raise AssertionError("recalculate_only must not call the model")

def _places_collection() -> dict:
    return {
        "type": "FeatureCollection",
        "features": [
            {
                "type": "Feature",
                "properties": {
                    "place_id": "geoapify:cafe-a",
                    "name": "Cafe A",
                    "formatted": "Cafe A Street",
                    "categories": ["catering.cafe"],
                    "opening_hours": "Mo-Su 07:00-21:00",
                },
                "geometry": {"type": "Point", "coordinates": [112.75, -7.25]},
            },
            {
                "type": "Feature",
                "properties": {
                    "place_id": "geoapify:park-b",
                    "name": "Park B",
                    "formatted": "Park B Street",
                    "categories": ["leisure.park"],
                },
                "geometry": {"type": "Point", "coordinates": [112.76, -7.26]},
            },
        ],
    }

def _route_with_segments() -> dict:
    return {
        "type": "FeatureCollection",
        "features": [
            {
                "type": "Feature",
                "properties": {
                    "distance": 3000.0,
                    "time": 1500.0,
                    "legs": [
                        {"distance": 1000.0, "time": 600.0, "steps": []},
                        {"distance": 2000.0, "time": 900.0, "steps": []},
                    ],
                },
                "geometry": {
                    "type": "MultiLineString",
                    "coordinates": [
                        [[112.75, -7.25], [112.751, -7.251], [112.752, -7.252]],
                        [[112.76, -7.26], [112.761, -7.261]],
                    ],
                },
            }
        ],
    }

def _mixed_geo() -> object:
    """Serves both ``/v2/places`` and ``/v1/routing``."""

    def handler(request: httpx.Request) -> httpx.Response:
        if "routing" in str(request.url):
            return httpx.Response(200, json=_route_with_segments())
        return httpx.Response(200, json=_places_collection())

    return make_geo_client(handler)

def _destination(place_id: str, name: str, **kwargs) -> DestinationInput:
    return DestinationInput(
        place_id=place_id,
        name=name,
        point=GeoPoint(latitude=-7.25, longitude=112.75),
        origin="provider",
        **kwargs,
    )

def _request(**kwargs) -> ItineraryGenerationRequest:
    defaults: dict = dict(prompt="Coffee and a park", origin=SURABAYA)
    defaults.update(kwargs)
    return ItineraryGenerationRequest(**defaults)

# ------------------------------------------------------------ natural language
@pytest.mark.asyncio
async def test_natural_language_request_discovers_provider_places() -> None:
    """No pinned draft: candidates come from the Smart Explore pipeline."""
    ai = _QueuedAi(
        [
            {"categories": ["cafe", "park"]},  # intent extraction
            {"ranked": [{"place_id": "geoapify:cafe-a", "reason": "fits"}]},  # ranking
            {"title": "Coffee then park", "stops": [{"place_id": "geoapify:cafe-a"}]},
        ]
    )
    service = ItineraryService(ai_service=ai, geoapify=_mixed_geo())  # type: ignore[arg-type]

    result = await service.generate(_request())

    assert [s.place_id for s in result.stops] == ["geoapify:cafe-a"]
    # The coordinate and name came from the provider record, not the model.
    assert result.stops[0].name == "Cafe A"
    assert result.stops[0].opening_hours == "Mo-Su 07:00-21:00"
    assert result.grounding == "verified"

@pytest.mark.asyncio
async def test_discovery_around_a_default_region_downgrades_grounding() -> None:
    ai = _QueuedAi(
        [
            {"categories": ["cafe"]},
            {"ranked": [{"place_id": "geoapify:cafe-a", "reason": "fits"}]},
            {"title": "Coffee", "stops": [{"place_id": "geoapify:cafe-a"}]},
        ]
    )
    service = ItineraryService(ai_service=ai, geoapify=_mixed_geo())  # type: ignore[arg-type]

    result = await service.generate(_request(origin=None))

    assert result.grounding == "partial"
    assert any("default region" in w for w in result.warnings)

@pytest.mark.asyncio
async def test_model_cannot_introduce_a_destination_during_discovery() -> None:
    ai = _QueuedAi(
        [
            {"categories": ["cafe"]},
            {"ranked": [{"place_id": "geoapify:cafe-a", "reason": "fits"}]},
            {
                "title": "Invented",
                "stops": [{"place_id": "made-up-place"}, {"place_id": "geoapify:cafe-a"}],
            },
        ]
    )
    service = ItineraryService(ai_service=ai, geoapify=_mixed_geo())  # type: ignore[arg-type]

    result = await service.generate(_request())

    assert [s.place_id for s in result.stops] == ["geoapify:cafe-a"]

# ------------------------------------------------------------------- geometry
@pytest.mark.asyncio
async def test_route_geometry_segments_are_preserved() -> None:
    ai = _QueuedAi([{"title": "Two stops", "stops": []}])
    service = ItineraryService(ai_service=ai, geoapify=_mixed_geo())  # type: ignore[arg-type]

    result = await service.generate(
        _request(destinations=[_destination("a", "A"), _destination("b", "B")])
    )

    # Two LineStrings in, two segments out: never joined into one artificial line.
    assert len(result.geometry) == 2
    assert len(result.geometry[0]) == 3
    assert len(result.geometry[1]) == 2
    # Provider leg 0 is origin→A, so the only leg *between stops* is A→B and it owns
    # segment 1. A leg is never given another leg's geometry.
    assert [leg.geometry_point_count for leg in result.legs] == [2]

@pytest.mark.asyncio
async def test_single_segment_route_claims_no_per_leg_geometry() -> None:
    def handler(request: httpx.Request) -> httpx.Response:
        payload = _route_with_segments()
        payload["features"][0]["geometry"]["coordinates"] = [
            [[112.75, -7.25], [112.751, -7.251], [112.76, -7.26]]
        ]
        return httpx.Response(200, json=payload)

    ai = _QueuedAi([{"title": "Two stops", "stops": []}])
    service = ItineraryService(ai_service=ai, geoapify=make_geo_client(handler))

    result = await service.generate(
        _request(destinations=[_destination("a", "A"), _destination("b", "B")])
    )

    assert len(result.geometry) == 1
    assert all(leg.geometry_point_count == 0 for leg in result.legs)

@pytest.mark.asyncio
async def test_origin_leg_is_reported_separately_from_stop_legs() -> None:
    """The app needs the origin hop to recompute a schedule locally."""
    ai = _QueuedAi([{"title": "Two stops", "stops": []}])
    service = ItineraryService(ai_service=ai, geoapify=_mixed_geo())  # type: ignore[arg-type]

    result = await service.generate(
        _request(destinations=[_destination("a", "A"), _destination("b", "B")])
    )

    assert result.origin_leg is not None
    assert result.origin_leg.from_place_id == "origin"
    assert result.origin_leg.to_place_id == "a"
    assert result.origin_leg.duration_seconds == 600.0
    # Stop-to-stop legs stay exactly that: no origin pseudo-stop leaks into them.
    assert [leg.from_place_id for leg in result.legs] == ["a"]

@pytest.mark.asyncio
async def test_no_origin_means_no_origin_leg() -> None:
    ai = _QueuedAi([{"title": "Two stops", "stops": []}])
    service = ItineraryService(ai_service=ai, geoapify=_mixed_geo())  # type: ignore[arg-type]

    result = await service.generate(
        _request(
            origin=None,
            destinations=[_destination("a", "A"), _destination("b", "B")],
        )
    )

    assert result.origin_leg is None

# -------------------------------------------------------------- route refresh
@pytest.mark.asyncio
async def test_recalculate_only_spends_no_provider_request() -> None:
    ai = _NeverCalledAi()
    service = ItineraryService(ai_service=ai, geoapify=_mixed_geo())  # type: ignore[arg-type]

    result = await service.generate(
        _request(
            recalculate_only=True,
            departure_time="09:00",
            destinations=[
                _destination("b", "B", activity="walk", visit_minutes=30),
                _destination("a", "A", activity="coffee", visit_minutes=20),
            ],
        )
    )

    assert ai.calls == 0
    # The user's order is kept and the echoed activities survive the refresh.
    assert [s.place_id for s in result.stops] == ["b", "a"]
    assert [s.activity for s in result.stops] == ["walk", "coffee"]
    assert result.stops[0].visit_source == "user"
    assert result.stops[0].arrival_time == "09:10"
    assert result.totals.travel_minutes == 25
