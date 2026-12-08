"""Itinerary generation (P5.4–P5.5).

Focus is on the guarantees that keep a plan honest:

* user-pinned destinations survive unless replacement is explicitly approved,
* only provider-backed ids become destinations,
* scheduling is deterministic and computed from real routing,
* time and budget conflicts are stated with numbers rather than smoothed over,
* missing legs stay missing instead of being interpolated.
"""

from __future__ import annotations

import httpx
import pytest

from app.core.errors import ApiError, ErrorCode
from app.schemas.itinerary import DestinationInput, ItineraryGenerationRequest
from app.services.ai.contract import StructuredGenerationResult, TokenUsage
from app.services.ai.itinerary import ItineraryService
from app.services.geoapify.models import GeoPoint
from tests.conftest import make_geo_client

SURABAYA = GeoPoint(latitude=-7.2575, longitude=112.7521)


class _StructuredAi:
    def __init__(self, payload: dict) -> None:
        self._payload = payload
        self.prompts: list[str] = []

    @property
    def model_name(self) -> str:
        return "test-model"

    async def generate_structured(self, request):  # type: ignore[no-untyped-def]
        self.prompts.append(request.prompt)
        return StructuredGenerationResult(
            data=request.response_model.model_validate(self._payload),
            model="test-model",
            usage=TokenUsage(total_tokens=1),
        )


def _route_payload(*legs: tuple[float, float]) -> dict:
    return {
        "type": "FeatureCollection",
        "features": [
            {
                "type": "Feature",
                "properties": {
                    "distance": sum(d for d, _ in legs),
                    "time": sum(t for _, t in legs),
                    "legs": [{"distance": d, "time": t, "steps": []} for d, t in legs],
                },
                "geometry": {
                    "type": "MultiLineString",
                    "coordinates": [[[112.75, -7.25], [112.76, -7.26]]],
                },
            }
        ],
    }


def _geo(handler=None, **kwargs):
    return make_geo_client(
        handler or (lambda request: httpx.Response(200, json=_route_payload((1000.0, 600.0)))),
        **kwargs,
    )


def _destination(
    place_id: str,
    name: str,
    lat: float = -7.25,
    lon: float = 112.75,
    origin: str = "provider",
    **kwargs,
) -> DestinationInput:
    return DestinationInput(
        place_id=place_id,
        name=name,
        point=GeoPoint(latitude=lat, longitude=lon),
        origin=origin,  # type: ignore[arg-type]
        **kwargs,
    )


def _request(**kwargs) -> ItineraryGenerationRequest:
    defaults = dict(prompt="A day out", origin=SURABAYA)
    defaults.update(kwargs)
    return ItineraryGenerationRequest(**defaults)  # type: ignore[arg-type]


# ------------------------------------------------------------ destinations
@pytest.mark.asyncio
async def test_user_selected_destinations_are_preserved_in_order() -> None:
    """The model must not reorder what the user pinned without approval."""
    ai = _StructuredAi(
        {"title": "T", "stops": [{"place_id": "c"}, {"place_id": "a"}, {"place_id": "b"}]}
    )
    service = ItineraryService(ai_service=ai, geoapify=_geo())

    result = await service.generate(
        _request(
            destinations=[
                _destination("a", "A"),
                _destination("b", "B"),
                _destination("c", "C"),
            ]
        )
    )

    assert [s.place_id for s in result.stops] == ["a", "b", "c"]


@pytest.mark.asyncio
async def test_replacement_requires_explicit_approval() -> None:
    ai = _StructuredAi({"stops": [{"place_id": "c"}, {"place_id": "a"}]})
    service = ItineraryService(ai_service=ai, geoapify=_geo())
    destinations = [_destination("a", "A"), _destination("c", "C")]

    without = await service.generate(_request(destinations=destinations))
    assert [s.place_id for s in without.stops] == ["a", "c"]

    with_approval = await service.generate(
        _request(destinations=destinations, allow_replacement=True)
    )
    assert [s.place_id for s in with_approval.stops] == ["c", "a"]


@pytest.mark.asyncio
async def test_hallucinated_destination_is_dropped() -> None:
    ai = _StructuredAi({"stops": [{"place_id": "real"}, {"place_id": "invented"}]})
    service = ItineraryService(ai_service=ai, geoapify=_geo())

    result = await service.generate(
        _request(destinations=[_destination("real", "Real")], allow_replacement=True)
    )

    assert [s.place_id for s in result.stops] == ["real"]


@pytest.mark.asyncio
async def test_waypoint_limit_is_enforced() -> None:
    ai = _StructuredAi({"stops": []})
    service = ItineraryService(ai_service=ai, geoapify=_geo())
    # The request schema already caps destinations at 9 (10 waypoints minus the origin).
    destinations = [_destination(f"p{i}", f"P{i}") for i in range(9)]

    result = await service.generate(_request(destinations=destinations))

    assert len(result.stops) == 9


@pytest.mark.asyncio
async def test_over_long_destination_list_is_rejected_by_schema() -> None:
    """The waypoint ceiling is enforced at the contract, before any provider call."""
    from pydantic import ValidationError

    with pytest.raises(ValidationError):
        _request(
            destinations=[_destination(f"p{i}", f"P{i}") for i in range(10)]
        )


# ---------------------------------------------------------------- scheduling
@pytest.mark.asyncio
async def test_schedule_is_deterministic_from_real_routing() -> None:
    ai = _StructuredAi(
        {
            "title": "Coffee and museums",
            "stops": [
                {"place_id": "a", "activity": "coffee", "visit_minutes": 30},
                {"place_id": "b", "activity": "museum", "visit_minutes": 60},
            ],
        }
    )
    geo = _geo(
        lambda request: httpx.Response(
            200, json=_route_payload((1000.0, 600.0), (2000.0, 900.0))
        )
    )
    service = ItineraryService(ai_service=ai, geoapify=geo)

    result = await service.generate(
        _request(
            departure_time="09:00",
            destinations=[_destination("a", "A"), _destination("b", "B")],
        )
    )

    # 09:00 + 10 min travel = 09:10 arrival, + 30 visit = 09:40 departure.
    assert result.stops[0].arrival_time == "09:10"
    assert result.stops[0].departure_time == "09:40"
    # + 15 min travel = 09:55, + 60 visit = 10:55.
    assert result.stops[1].arrival_time == "09:55"
    assert result.stops[1].departure_time == "10:55"

    # Totals are the sum of the real legs and visits, not guesses.
    assert result.totals.travel_minutes == 25
    assert result.totals.visit_minutes == 90
    assert result.totals.total_minutes == 115
    assert result.totals.distance_meters == pytest.approx(3000.0)
    assert result.totals.unroutable_legs == 0


@pytest.mark.asyncio
async def test_no_departure_time_means_no_clock_times() -> None:
    ai = _StructuredAi({"stops": [{"place_id": "a", "visit_minutes": 30}]})
    service = ItineraryService(ai_service=ai, geoapify=_geo())

    result = await service.generate(_request(destinations=[_destination("a", "A")]))

    assert result.stops[0].arrival_time is None
    assert result.stops[0].departure_time is None
    # Durations are still reported.
    assert result.stops[0].visit_minutes == 30


@pytest.mark.asyncio
async def test_user_visit_duration_overrides_the_model() -> None:
    ai = _StructuredAi({"stops": [{"place_id": "a", "visit_minutes": 120}]})
    service = ItineraryService(ai_service=ai, geoapify=_geo())

    result = await service.generate(
        _request(destinations=[_destination("a", "A", visit_minutes=20)])
    )

    assert result.stops[0].visit_minutes == 20
    assert result.stops[0].visit_source == "user"


@pytest.mark.asyncio
async def test_time_conflict_is_reported_with_numbers() -> None:
    ai = _StructuredAi(
        {
            "stops": [
                {"place_id": "a", "visit_minutes": 90},
                {"place_id": "b", "visit_minutes": 90},
            ]
        }
    )
    geo = _geo(
        lambda request: httpx.Response(
            200, json=_route_payload((1000.0, 1200.0), (1000.0, 1200.0))
        )
    )
    service = ItineraryService(ai_service=ai, geoapify=geo)

    result = await service.generate(
        _request(
            available_minutes=60,
            destinations=[_destination("a", "A"), _destination("b", "B")],
        )
    )

    kinds = [c.kind for c in result.conflicts]
    assert "time" in kinds
    message = next(c.message for c in result.conflicts if c.kind == "time")
    # 40 min travel + 180 visiting = 220 > 60, and the numbers are shown.
    assert "220" in message and "60" in message


@pytest.mark.asyncio
async def test_trip_within_budget_has_no_time_conflict() -> None:
    ai = _StructuredAi({"stops": [{"place_id": "a", "visit_minutes": 30}]})
    service = ItineraryService(ai_service=ai, geoapify=_geo())

    result = await service.generate(
        _request(available_minutes=600, destinations=[_destination("a", "A")])
    )

    assert not [c for c in result.conflicts if c.kind == "time"]


@pytest.mark.asyncio
async def test_budget_is_never_claimed_as_satisfied() -> None:
    ai = _StructuredAi({"stops": [{"place_id": "a"}]})
    service = ItineraryService(ai_service=ai, geoapify=_geo())

    result = await service.generate(
        _request(
            budget_amount=100.0,
            budget_currency="USD",
            destinations=[_destination("a", "A")],
        )
    )

    budget = next(c for c in result.conflicts if c.kind == "budget")
    assert "cannot be confirmed" in budget.message
    assert "No costs are estimated" in budget.message


# --------------------------------------------------------------------- route
@pytest.mark.asyncio
async def test_missing_route_leaves_legs_unavailable_not_invented() -> None:
    ai = _StructuredAi({"stops": [{"place_id": "a"}, {"place_id": "b"}]})
    geo = _geo(lambda request: httpx.Response(503, json={"message": "down"}))
    service = ItineraryService(ai_service=ai, geoapify=geo)

    result = await service.generate(
        _request(destinations=[_destination("a", "A"), _destination("b", "B")])
    )

    assert result.status == "unroutable"
    assert all(leg.status == "unavailable" for leg in result.legs)
    assert all(leg.duration_seconds is None for leg in result.legs)
    assert all(leg.distance_meters is None for leg in result.legs)
    assert result.totals.travel_minutes == 0
    assert result.totals.unroutable_legs == 2  # origin→A and A→B, both unknown
    assert result.limitations


@pytest.mark.asyncio
async def test_unroutable_trip_cannot_claim_a_time_fit() -> None:
    ai = _StructuredAi({"stops": [{"place_id": "a"}, {"place_id": "b"}]})
    geo = _geo(lambda request: httpx.Response(503, json={"message": "down"}))
    service = ItineraryService(ai_service=ai, geoapify=geo)

    result = await service.generate(
        _request(
            available_minutes=600,
            destinations=[_destination("a", "A"), _destination("b", "B")],
        )
    )

    assert any(c.kind == "unroutable" for c in result.conflicts)


@pytest.mark.asyncio
async def test_transit_is_not_silently_substituted() -> None:
    ai = _StructuredAi({"stops": [{"place_id": "a"}]})
    calls = {"n": 0}

    def handler(request: httpx.Request) -> httpx.Response:
        calls["n"] += 1
        return httpx.Response(200, json=_route_payload((100.0, 100.0)))

    service = ItineraryService(ai_service=ai, geoapify=_geo(handler))

    result = await service.generate(
        _request(
            transport="transit",
            destinations=[_destination("a", "A"), _destination("b", "B")],
        )
    )

    # No routing call, and the response says so rather than pretending it walked.
    assert calls["n"] == 0
    assert result.status == "unroutable"
    assert all(leg.status == "unavailable" for leg in result.legs)


@pytest.mark.asyncio
async def test_claimed_destinations_downgrade_grounding() -> None:
    ai = _StructuredAi({"stops": [{"place_id": "a"}]})
    service = ItineraryService(ai_service=ai, geoapify=_geo())

    result = await service.generate(
        _request(destinations=[_destination("a", "A", origin="claimed")])
    )

    assert result.grounding == "partial"
    assert any("not re-verified" in w for w in result.warnings)
    assert any("supplied by the app" in s.detail for s in result.sources)


@pytest.mark.asyncio
async def test_provider_destinations_keep_verified_grounding() -> None:
    ai = _StructuredAi({"stops": [{"place_id": "a"}]})
    service = ItineraryService(ai_service=ai, geoapify=_geo())

    result = await service.generate(_request(destinations=[_destination("a", "A")]))

    assert result.grounding == "verified"
    assert any("verified place record" in s.detail for s in result.sources)


@pytest.mark.asyncio
async def test_no_destinations_produces_no_invented_stops() -> None:
    ai = _StructuredAi({"title": "Empty", "stops": [{"place_id": "ghost"}]})
    service = ItineraryService(ai_service=ai, geoapify=_geo())

    result = await service.generate(_request())

    assert result.stops == []
    assert result.status == "partial"
    assert any("rather than inventing places" in x for x in result.limitations)


@pytest.mark.asyncio
async def test_unknown_transport_is_disclosed_as_an_assumption() -> None:
    ai = _StructuredAi({"stops": [{"place_id": "a"}]})
    service = ItineraryService(ai_service=ai, geoapify=_geo())

    result = await service.generate(_request(destinations=[_destination("a", "A")]))

    assert any("transport=walk" in a and "default" in a for a in result.assumptions)


@pytest.mark.asyncio
async def test_planning_failure_surfaces_as_provider_error() -> None:
    class _Boom:
        model_name = "x"

        async def generate_structured(self, request):  # type: ignore[no-untyped-def]
            raise RuntimeError("provider exploded")

    service = ItineraryService(ai_service=_Boom(), geoapify=_geo())

    with pytest.raises(ApiError) as exc:
        await service.generate(_request(destinations=[_destination("a", "A")]))

    assert exc.value.code is ErrorCode.AI_PROVIDER_ERROR
