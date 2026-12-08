"""Geoapify client tests: request construction, parsing, errors, quota.

All requests are served by ``httpx.MockTransport``; nothing touches the network.
"""

from __future__ import annotations

import httpx
import pytest

from app.services.geoapify.client import (
    ENDPOINT_DETAILS,
    ENDPOINT_PLACES,
    ENDPOINT_REVERSE,
    ENDPOINT_ROUTING,
    ENDPOINT_SEARCH,
    GeoapifyError,
)
from app.services.geoapify.models import GeoPoint, NearbyQuery
from app.services.geoapify.quota import GeoapifyBudget
from tests.conftest import FAKE_GEO_KEY, make_geo_client

SURABAYA = GeoPoint(latitude=-7.2575, longitude=112.7521)


def _feature(
    place_id: str = "abc123",
    name: str = "Warkop",
    *,
    lat: float | None = -7.2575,
    lon: float | None = 112.7521,
    geometry: dict | None = None,
    **props: object,
) -> dict:
    properties: dict[str, object] = {
        "place_id": place_id,
        "name": name,
        "formatted": "Jl. Test 1, Surabaya, Indonesia",
        "categories": ["catering.cafe"],
        "city": "Surabaya",
        "country": "Indonesia",
    }
    if lat is not None:
        properties["lat"] = lat
    if lon is not None:
        properties["lon"] = lon
    properties.update(props)
    return {
        "type": "Feature",
        "properties": properties,
        "geometry": geometry or {"type": "Point", "coordinates": [lon, lat]},
    }


def _collection(*features: dict) -> dict:
    return {"type": "FeatureCollection", "features": list(features)}


def _recorder(payload: dict, status: int = 200):
    seen: list[httpx.Request] = []

    def handler(request: httpx.Request) -> httpx.Response:
        seen.append(request)
        return httpx.Response(status, json=payload)

    handler.seen = seen  # type: ignore[attr-defined]
    return handler


# ------------------------------------------------------- request construction
async def test_search_places_builds_expected_request() -> None:
    handler = _recorder(_collection(_feature()))
    client = make_geo_client(handler)

    places = await client.search_places(
        text="warkop", limit=3, near=SURABAYA, categories=["cafe"], lang="id"
    )

    request = handler.seen[0]  # type: ignore[attr-defined]
    assert request.url.path == f"/{ENDPOINT_SEARCH}"
    params = request.url.params
    assert params["text"] == "warkop"
    assert params["limit"] == "3"
    assert params["lang"] == "id"
    assert params["categories"] == "catering.cafe"
    # Geoapify bias is lon,lat.
    assert params["bias"] == "proximity:112.7521,-7.2575"
    assert params["apiKey"] == FAKE_GEO_KEY
    assert places[0].place_id == "abc123"


async def test_reverse_geocode_sends_lat_lon() -> None:
    handler = _recorder(_collection(_feature(place_id="rev1")))
    client = make_geo_client(handler)

    place = await client.reverse_geocode(point=SURABAYA)

    params = handler.seen[0].url.params  # type: ignore[attr-defined]
    assert handler.seen[0].url.path == f"/{ENDPOINT_REVERSE}"  # type: ignore[attr-defined]
    assert params["lat"] == "-7.2575"
    assert params["lon"] == "112.7521"
    assert place.place_id == "rev1"


async def test_find_nearby_uses_circle_filter_and_caps_limit() -> None:
    handler = _recorder(_collection(_feature()))
    client = make_geo_client(handler, max_results=5)

    await client.find_nearby_places(
        NearbyQuery(center=SURABAYA, radius_meters=750, categories=["cafe"], limit=20)
    )

    params = handler.seen[0].url.params  # type: ignore[attr-defined]
    assert handler.seen[0].url.path == f"/{ENDPOINT_PLACES}"  # type: ignore[attr-defined]
    assert params["filter"] == "circle:112.7521,-7.2575,750"
    assert params["limit"] == "5"  # clamped to the configured maximum
    assert params["categories"] == "catering.cafe"


async def test_place_details_sends_id_and_features() -> None:
    handler = _recorder(_collection(_feature(place_id="detail1")))
    client = make_geo_client(handler)

    await client.get_place_details(place_id="detail1")

    params = handler.seen[0].url.params  # type: ignore[attr-defined]
    assert handler.seen[0].url.path == f"/{ENDPOINT_DETAILS}"  # type: ignore[attr-defined]
    assert params["id"] == "detail1"
    assert params["features"] == "details"


async def test_route_uses_lat_lon_pairs_and_reports_routed_distance() -> None:
    route_payload = _collection(
        {
            "type": "Feature",
            "properties": {"distance": 1309.0, "time": 1185.6, "legs": [{"distance": 1309.0, "time": 1185.6}]},
            "geometry": {
                "type": "MultiLineString",
                "coordinates": [[[112.7521, -7.2575], [112.76, -7.26]]],
            },
        }
    )
    handler = _recorder(route_payload)
    client = make_geo_client(handler)
    destination = GeoPoint(latitude=-7.2600, longitude=112.7600)

    route = await client.calculate_route(waypoints=[SURABAYA, destination], mode="walk")

    params = handler.seen[0].url.params  # type: ignore[attr-defined]
    assert handler.seen[0].url.path == f"/{ENDPOINT_ROUTING}"  # type: ignore[attr-defined]
    # Android convention: lat,lon joined by '|'.
    assert params["waypoints"] == "-7.2575,112.7521|-7.26,112.76"
    assert params["mode"] == "walk"
    assert params["format"] == "geojson"

    assert route.distance_meters == 1309.0
    assert route.duration_seconds == 1185.6
    assert route.geometry_point_count == 2
    # Routed distance must be distinguishable from the straight line.
    assert route.straight_line_distance_meters > 0
    assert route.straight_line_distance_meters != route.distance_meters


async def test_route_rejects_too_many_waypoints() -> None:
    handler = _recorder(_collection())
    client = make_geo_client(handler, max_waypoints=3)
    points = [GeoPoint(latitude=-7.25 + i * 0.001, longitude=112.75) for i in range(4)]

    with pytest.raises(GeoapifyError) as excinfo:
        await client.calculate_route(waypoints=points)
    assert excinfo.value.kind == "invalid_arguments"
    assert handler.seen == []  # type: ignore[attr-defined]


async def test_unknown_category_is_rejected_before_request() -> None:
    handler = _recorder(_collection())
    client = make_geo_client(handler)

    with pytest.raises(ValueError):
        await client.find_nearby_places(
            NearbyQuery(center=SURABAYA, categories=["nuclear_reactor"], limit=5)
        )
    assert handler.seen == []  # type: ignore[attr-defined]


# ------------------------------------------------------------------- parsing
async def test_geometry_coordinates_are_used_when_properties_lack_latlon() -> None:
    handler = _recorder(
        _collection(
            _feature(
                place_id="geo1",
                lat=None,
                lon=None,
                geometry={"type": "Point", "coordinates": [112.7, -7.2]},
            )
        )
    )
    places = await make_geo_client(handler).find_nearby_places(
        NearbyQuery(center=SURABAYA, categories=["cafe"], limit=5)
    )

    assert places[0].point.latitude == pytest.approx(-7.2)
    assert places[0].point.longitude == pytest.approx(112.7)


async def test_missing_place_id_falls_back_to_deterministic_coordinates() -> None:
    feature = _feature()
    del feature["properties"]["place_id"]
    handler = _recorder(_collection(feature))

    places = await make_geo_client(handler).search_places(text="x")

    assert places[0].place_id == "geoapify:-7.25750,112.75210"


async def test_duplicate_places_are_collapsed() -> None:
    handler = _recorder(_collection(_feature("dup"), _feature("dup")))
    places = await make_geo_client(handler).search_places(text="x")
    assert len(places) == 1


async def test_opening_hours_only_copied_when_present() -> None:
    with_hours = _recorder(_collection(_feature("h1", opening_hours="Mo-Su 08:00-22:00")))
    without = _recorder(_collection(_feature("h2")))

    assert (await make_geo_client(with_hours).search_places(text="x"))[0].opening_hours == (
        "Mo-Su 08:00-22:00"
    )
    assert (await make_geo_client(without).search_places(text="x"))[0].opening_hours is None


# -------------------------------------------------------------------- errors
@pytest.mark.parametrize(
    ("status", "kind", "retryable"),
    [
        (429, "quota_exhausted", True),
        (401, "missing_credentials", False),
        (403, "missing_credentials", False),
        (400, "invalid_arguments", False),
        (404, "not_found", False),
        (500, "provider_error", True),
        (503, "provider_error", True),
    ],
)
async def test_http_errors_are_classified(status: int, kind: str, retryable: bool) -> None:
    handler = _recorder({"message": "nope"}, status=status)
    client = make_geo_client(handler)

    with pytest.raises(GeoapifyError) as excinfo:
        await client.search_places(text="x")
    assert excinfo.value.kind == kind
    assert excinfo.value.retryable is retryable


async def test_timeout_is_classified() -> None:
    def handler(request: httpx.Request) -> httpx.Response:
        raise httpx.ReadTimeout("slow", request=request)

    with pytest.raises(GeoapifyError) as excinfo:
        await make_geo_client(handler).search_places(text="x")
    assert excinfo.value.kind == "timeout"


async def test_network_error_is_classified() -> None:
    def handler(request: httpx.Request) -> httpx.Response:
        raise httpx.ConnectError("down", request=request)

    with pytest.raises(GeoapifyError) as excinfo:
        await make_geo_client(handler).search_places(text="x")
    assert excinfo.value.kind == "network_error"


async def test_non_json_body_is_invalid_response() -> None:
    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(200, text="<html>nope</html>")

    with pytest.raises(GeoapifyError) as excinfo:
        await make_geo_client(handler).search_places(text="x")
    assert excinfo.value.kind == "invalid_response"


async def test_missing_features_array_is_invalid_response() -> None:
    handler = _recorder({"type": "FeatureCollection"})
    with pytest.raises(GeoapifyError) as excinfo:
        await make_geo_client(handler).search_places(text="x")
    assert excinfo.value.kind == "invalid_response"


async def test_empty_reverse_result_is_not_found() -> None:
    handler = _recorder(_collection())
    with pytest.raises(GeoapifyError) as excinfo:
        await make_geo_client(handler).reverse_geocode(point=SURABAYA)
    assert excinfo.value.kind == "not_found"


async def test_missing_credentials_never_calls_provider() -> None:
    handler = _recorder(_collection(_feature()))
    client = make_geo_client(handler, api_key=None)

    with pytest.raises(GeoapifyError) as excinfo:
        await client.search_places(text="x")
    assert excinfo.value.kind == "missing_credentials"
    assert client.available is False
    assert handler.seen == []  # type: ignore[attr-defined]


async def test_route_without_features_is_not_found() -> None:
    handler = _recorder(_collection())
    with pytest.raises(GeoapifyError) as excinfo:
        await make_geo_client(handler).calculate_route(
            waypoints=[SURABAYA, GeoPoint(latitude=-7.26, longitude=112.76)]
        )
    assert excinfo.value.kind == "not_found"


# -------------------------------------------------------------------- quota
async def test_credits_are_counted_per_endpoint() -> None:
    handler = _recorder(_collection(_feature()))
    budget = GeoapifyBudget(daily_credit_budget=10)
    client = make_geo_client(handler, budget=budget)

    await client.search_places(text="a")
    await client.search_places(text="b")
    await client.reverse_geocode(point=SURABAYA)

    usage = budget.usage_by_endpoint()
    assert usage[ENDPOINT_SEARCH] == 2
    assert usage[ENDPOINT_REVERSE] == 1
    assert budget.used == 3
    assert budget.remaining == 7


async def test_budget_exhaustion_blocks_requests() -> None:
    handler = _recorder(_collection(_feature()))
    budget = GeoapifyBudget(daily_credit_budget=1)
    client = make_geo_client(handler, budget=budget)

    await client.search_places(text="first")
    with pytest.raises(GeoapifyError) as excinfo:
        await client.search_places(text="second")

    assert excinfo.value.kind == "budget_exhausted"
    assert len(handler.seen) == 1  # type: ignore[attr-defined]


async def test_failed_request_still_consumes_a_credit() -> None:
    handler = _recorder({"message": "boom"}, status=500)
    budget = GeoapifyBudget(daily_credit_budget=10)
    client = make_geo_client(handler, budget=budget)

    with pytest.raises(GeoapifyError):
        await client.search_places(text="x")
    assert budget.used == 1
