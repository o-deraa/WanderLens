"""Time-constrained itinerary generation (P5.7).

The defects these tests pin:

* a duration the user typed ("5 hours") was silently replaced by the 240-minute value the
  UI happened to have selected,
* the waypoint ceiling was used as a target, so a 4-hour afternoon produced nine stops,
* totals and distance were reported for the whole routed chain even when only part of it
  was scheduled,
* a mixed-activity request came back as one category because the first provider lookup
  consumed the whole result quota.
"""

from __future__ import annotations

import httpx
import pytest

from app.schemas.intent import SearchArea, TravelIntent
from app.schemas.itinerary import (
    MAX_WAYPOINTS,
    DestinationInput,
    ItineraryGenerationRequest,
)
from app.services.ai.contract import StructuredGenerationResult, TokenUsage
from app.services.ai.itinerary import (
    DEFAULT_DISCOVERY_STOPS,
    ItineraryService,
    explicit_minutes,
)
from app.services.ai.recommend import RecommendationService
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

def _legs(*durations_seconds: float) -> dict:
    return {
        "type": "FeatureCollection",
        "features": [
            {
                "type": "Feature",
                "properties": {
                    "distance": sum(500.0 for _ in durations_seconds),
                    "time": sum(durations_seconds),
                    "legs": [
                        {"distance": 500.0, "time": t, "steps": []} for t in durations_seconds
                    ],
                },
                "geometry": {
                    "type": "MultiLineString",
                    "coordinates": [
                        [[112.75, -7.25], [112.751, -7.251]]
                        for _ in durations_seconds
                    ],
                },
            }
        ],
    }

def _route_geo(*durations_seconds: float):
    """A geo client that always answers routing with the given leg durations."""
    payload = _legs(*durations_seconds)
    return make_geo_client(lambda request: httpx.Response(200, json=payload))

def _destination(place_id: str, **kwargs) -> DestinationInput:
    return DestinationInput(
        place_id=place_id,
        name=place_id.upper(),
        point=GeoPoint(latitude=-7.25, longitude=112.75),
        origin="provider",
        **kwargs,
    )

def _request(**kwargs) -> ItineraryGenerationRequest:
    defaults: dict = dict(prompt="A day out", origin=SURABAYA)
    defaults.update(kwargs)
    return ItineraryGenerationRequest(**defaults)  # type: ignore[arg-type]

# ------------------------------------------------------------ duration parsing
@pytest.mark.parametrize(
    ("prompt", "expected"),
    [
        ("a relaxed 5 hour afternoon", 300),
        ("I have 5 hours", 300),
        ("plan for 5 hrs", 300),
        ("only 90 minutes please", 90),
        ("about 2.5 hours", 150),
        ("give me an hour", 60),
        ("half an hour of coffee", 30),
    ],
)
def test_explicit_duration_is_extracted(prompt: str, expected: int) -> None:
    assert explicit_minutes(prompt) == expected

@pytest.mark.parametrize(
    "prompt",
    ["coffee and a museum", "a relaxed afternoon", "quiet places to work", "a day out"],
)
def test_vague_time_words_are_not_invented(prompt: str) -> None:
    """An afternoon is not a duration; guessing one would invent a constraint."""
    assert explicit_minutes(prompt) is None

# ---------------------------------------------------------------- precedence
@pytest.mark.asyncio
async def test_prompt_duration_beats_the_selected_budget() -> None:
    """A typed 5 hours must not be replaced by the 240 min the UI had selected."""
    ai = _QueuedAi([{"stops": [{"place_id": "a", "visit_minutes": 60}]}])
    service = ItineraryService(ai_service=ai, geoapify=_route_geo(600.0))

    result = await service.generate(
        _request(
            prompt="a relaxed 5 hour afternoon",
            available_minutes=240,
            destinations=[_destination("a")],
        )
    )

    assert any("available_minutes=300" in a for a in result.assumptions)
    assert any("replacing the 240" in a for a in result.assumptions)
    # 60 min visit + 10 min travel fits easily in 300, so no conflict is claimed.
    assert not [c for c in result.conflicts if c.kind == "time"]

@pytest.mark.asyncio
async def test_selected_budget_is_used_when_the_prompt_is_silent() -> None:
    ai = _QueuedAi([{"stops": [{"place_id": "a", "visit_minutes": 60}]}])
    service = ItineraryService(ai_service=ai, geoapify=_route_geo(600.0))

    result = await service.generate(
        _request(available_minutes=240, destinations=[_destination("a")])
    )

    assert not any("available_minutes" in a for a in result.assumptions)
    assert not [c for c in result.conflicts if c.kind == "time"]

@pytest.mark.asyncio
async def test_prompt_duration_alone_sets_the_budget() -> None:
    ai = _QueuedAi([{"stops": [{"place_id": "a", "visit_minutes": 200}]}])
    service = ItineraryService(ai_service=ai, geoapify=_route_geo(600.0))

    result = await service.generate(
        _request(prompt="I only have an hour", destinations=[_destination("a")])
    )

    # 10 min travel + 200 min visit = 210 > 60, and the conflict quotes the stated hour.
    time_conflicts = [c for c in result.conflicts if c.kind == "time"]
    assert time_conflicts
    assert "60" in time_conflicts[0].message

# ------------------------------------------------------------ waypoint limits
def test_ten_destinations_without_an_origin_are_accepted() -> None:
    """The ceiling counts waypoints, so ten stops and no origin is a legal request."""
    request = _request(
        origin=None,
        destinations=[_destination(f"p{i}") for i in range(MAX_WAYPOINTS)],
    )
    assert len(request.destinations) == MAX_WAYPOINTS

def test_ten_destinations_with_an_origin_are_rejected() -> None:
    from pydantic import ValidationError

    with pytest.raises(ValidationError):
        _request(destinations=[_destination(f"p{i}") for i in range(MAX_WAYPOINTS)])

def test_nine_destinations_with_an_origin_are_accepted() -> None:
    request = _request(destinations=[_destination(f"p{i}") for i in range(9)])
    assert len(request.destinations) == 9

# ------------------------------------------------------------------ selection
@pytest.mark.asyncio
async def test_waypoint_ceiling_is_not_used_as_a_generation_target() -> None:
    """Discovery asks for a feasible number of stops, not for all ten."""

    def handler(request: httpx.Request) -> httpx.Response:
        if "routing" in str(request.url):
            return httpx.Response(200, json=_legs(300.0, 300.0, 300.0))
        features = [
            {
                "type": "Feature",
                "properties": {
                    "place_id": f"geoapify:{i}",
                    "name": f"Place {i}",
                    "categories": ["catering.cafe"],
                },
                "geometry": {"type": "Point", "coordinates": [112.75, -7.25]},
            }
            for i in range(10)
        ]
        return httpx.Response(
            200, json={"type": "FeatureCollection", "features": features}
        )

    ai = _QueuedAi(
        [
            {"categories": ["cafe"]},  # intent extraction
            {"ranked": [{"place_id": f"geoapify:{i}"} for i in range(10)]},  # ranking
            {"title": "Short day", "stops": []},
        ]
    )
    service = ItineraryService(ai_service=ai, geoapify=make_geo_client(handler))

    result = await service.generate(_request(prompt="coffee for 2 hours", origin=None))

    assert result.stops
    assert len(result.stops) < MAX_WAYPOINTS
    # 120 minutes at the planning heuristic is one stop, plus one over-fetch allowance.
    assert len(result.stops) <= 2

@pytest.mark.asyncio
async def test_no_stated_duration_uses_a_modest_default_not_the_ceiling() -> None:
    def handler(request: httpx.Request) -> httpx.Response:
        if "routing" in str(request.url):
            return httpx.Response(200, json=_legs(300.0, 300.0, 300.0, 300.0))
        features = [
            {
                "type": "Feature",
                "properties": {
                    "place_id": f"geoapify:{i}",
                    "name": f"Place {i}",
                    "categories": ["catering.cafe"],
                },
                "geometry": {"type": "Point", "coordinates": [112.75, -7.25]},
            }
            for i in range(9)
        ]
        return httpx.Response(
            200, json={"type": "FeatureCollection", "features": features}
        )

    ai = _QueuedAi(
        [
            {"categories": ["cafe"]},
            {"ranked": [{"place_id": f"geoapify:{i}"} for i in range(9)]},
            {"title": "Day", "stops": []},
        ]
    )
    service = ItineraryService(ai_service=ai, geoapify=make_geo_client(handler))

    result = await service.generate(_request(origin=None))

    assert len(result.stops) <= DEFAULT_DISCOVERY_STOPS

# --------------------------------------------------------------- feasibility
@pytest.mark.asyncio
async def test_discovered_trip_is_trimmed_to_fit_the_budget() -> None:
    """Discovery over-fetches by one; when that extra stop does not fit it is dropped."""

    def handler(request: httpx.Request) -> httpx.Response:
        if "routing" in str(request.url):
            # Two legs of 50 minutes: one stop fits in two hours, two do not.
            return httpx.Response(200, json=_legs(3000.0, 3000.0))
        features = [
            {
                "type": "Feature",
                "properties": {
                    "place_id": f"geoapify:{i}",
                    "name": f"Place {i}",
                    "categories": ["catering.cafe"],
                },
                "geometry": {"type": "Point", "coordinates": [112.75, -7.25]},
            }
            for i in range(2)
        ]
        return httpx.Response(
            200, json={"type": "FeatureCollection", "features": features}
        )

    ai = _QueuedAi(
        [
            {"categories": ["cafe"]},
            {"ranked": [{"place_id": f"geoapify:{i}"} for i in range(2)]},
            {"title": "Trimmed", "stops": [{"place_id": "geoapify:0"}]},
        ]
    )
    service = ItineraryService(ai_service=ai, geoapify=make_geo_client(handler))

    result = await service.generate(
        _request(prompt="coffee for 2 hours", origin=None, available_minutes=120)
    )

    assert len(result.stops) == 1
    assert any("left out so the trip could fit" in w for w in result.warnings)
    assert any("limited to 1 stop(s)" in a for a in result.assumptions)
    # A one-stop trip has no leg *between* stops, so there is nothing to claim a distance for.
    assert result.legs == []
    assert result.totals.distance_meters == 0.0

@pytest.mark.asyncio
async def test_user_pinned_stops_are_never_trimmed() -> None:
    """A plan that cannot fit must say so; it must not silently drop the user's stops."""
    ai = _QueuedAi([{"title": "Mine", "stops": []}])
    # Four stops plus an origin is four provider legs of 20 minutes each.
    service = ItineraryService(ai_service=ai, geoapify=_route_geo(*([1200.0] * 4)))

    result = await service.generate(
        _request(
            available_minutes=60,
            destinations=[_destination(f"p{i}") for i in range(4)],
        )
    )

    assert [s.place_id for s in result.stops] == ["p0", "p1", "p2", "p3"]
    assert any(c.kind == "time" for c in result.conflicts)
    assert not any("left out so the trip could fit" in w for w in result.warnings)

# ------------------------------------------------------------------- totals
@pytest.mark.asyncio
async def test_origin_leg_is_included_in_travel_and_distance_totals() -> None:
    ai = _QueuedAi([{"stops": [{"place_id": "a", "visit_minutes": 30}]}])
    service = ItineraryService(ai_service=ai, geoapify=_route_geo(600.0))

    result = await service.generate(_request(destinations=[_destination("a")]))

    assert result.origin_leg is not None
    # 10 minutes from the origin to the first stop, and it counts in the day's travel.
    assert result.totals.travel_minutes == 10
    assert result.totals.total_minutes == 40
    assert result.totals.distance_meters == pytest.approx(500.0)

# -------------------------------------------------------------- diversity
@pytest.mark.asyncio
async def test_mixed_activity_request_covers_every_category() -> None:
    """Round-robin selection: one cafe must not consume the whole result quota."""

    def handler(request: httpx.Request) -> httpx.Response:
        url = str(request.url)
        group = "unknown"
        for candidate in ("catering.cafe", "entertainment.museum", "leisure.park"):
            if candidate in url:
                group = candidate
                break
        features = [
            {
                "type": "Feature",
                "properties": {
                    "place_id": f"{group}:{i}",
                    "name": f"{group} {i}",
                    "categories": [group],
                },
                "geometry": {"type": "Point", "coordinates": [112.75, -7.25]},
            }
            for i in range(5)
        ]
        return httpx.Response(
            200, json={"type": "FeatureCollection", "features": features}
        )

    service = RecommendationService(
        ai_service=_QueuedAi([]), geoapify=make_geo_client(handler), max_calls=5
    )
    intent = TravelIntent(
        categories=["cafe", "museum", "park"],
        area=SearchArea(center=SURABAYA),
        search_radius_meters=1500,
    )

    places, failed, _ = await service._search(intent, limit=6)  # noqa: SLF001

    assert failed is False
    # Every requested category is represented before any category repeats.
    prefixes = {place.place_id.split(":")[0] for place in places}
    assert prefixes == {"catering.cafe", "entertainment.museum", "leisure.park"}
    assert len(places) == 6
