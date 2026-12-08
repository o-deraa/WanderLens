"""Async Geoapify client used by the AI tools.

Only the five allowlisted endpoints below can ever be called; no caller (and no
model output) can supply a URL, host or path. Request parameters are built from
validated Pydantic models, never from raw model arguments.
"""

from __future__ import annotations

import logging
from types import TracebackType
from typing import Any

import httpx

from app.services.geoapify.categories import resolve_categories
from app.services.geoapify.models import (
    GeoPoint,
    NearbyQuery,
    RouteInfo,
    RouteLegInfo,
    TravelMode,
    VerifiedPlace,
    haversine_meters,
)
from app.services.geoapify.quota import GeoapifyBudget, GeoapifyBudgetExhausted

logger = logging.getLogger(__name__)

#: Allowlisted endpoint paths (same conventions as the Android layer).
ENDPOINT_SEARCH = "v1/geocode/search"
ENDPOINT_REVERSE = "v1/geocode/reverse"
ENDPOINT_PLACES = "v2/places"
ENDPOINT_DETAILS = "v2/place-details"
ENDPOINT_ROUTING = "v1/routing"

ALLOWED_ENDPOINTS: frozenset[str] = frozenset(
    {
        ENDPOINT_SEARCH,
        ENDPOINT_REVERSE,
        ENDPOINT_PLACES,
        ENDPOINT_DETAILS,
        ENDPOINT_ROUTING,
    }
)

ATTRIBUTION = "© OpenStreetMap contributors"


class GeoapifyError(Exception):
    """Failure talking to Geoapify, classified for graceful degradation."""

    def __init__(
        self, kind: str, message: str, *, retryable: bool = False, status: int | None = None
    ) -> None:
        super().__init__(message)
        self.kind = kind
        self.retryable = retryable
        self.status = status


class GeoapifyClient:
    """Thin async wrapper. Owns its ``httpx.AsyncClient`` unless one is injected."""

    def __init__(
        self,
        *,
        api_key: str | None,
        base_url: str = "https://api.geoapify.com/",
        timeout_seconds: float = 15.0,
        budget: GeoapifyBudget,
        client: httpx.AsyncClient | None = None,
        max_results: int = 20,
        max_waypoints: int = 10,
    ) -> None:
        self._api_key = api_key
        self._budget = budget
        self._max_results = max_results
        self._max_waypoints = max_waypoints
        self._owns_client = client is None
        self._client = client or httpx.AsyncClient(
            base_url=base_url,
            timeout=httpx.Timeout(timeout_seconds),
            headers={"Accept": "application/json"},
        )

    # ------------------------------------------------------------- lifecycle
    async def aclose(self) -> None:
        if self._owns_client:
            await self._client.aclose()

    async def __aenter__(self) -> GeoapifyClient:
        return self

    async def __aexit__(
        self,
        exc_type: type[BaseException] | None,
        exc: BaseException | None,
        tb: TracebackType | None,
    ) -> None:
        await self.aclose()

    @property
    def available(self) -> bool:
        return bool(self._api_key)

    @property
    def budget(self) -> GeoapifyBudget:
        return self._budget

    # ------------------------------------------------------------- endpoints
    async def search_places(
        self,
        *,
        text: str,
        limit: int = 5,
        near: GeoPoint | None = None,
        categories: list[str] | None = None,
        lang: str = "en",
    ) -> list[VerifiedPlace]:
        """``GET v1/geocode/search`` — forward geocoding."""
        params: dict[str, Any] = {
            "text": text,
            "limit": min(limit, self._max_results),
            "lang": lang,
        }
        if near is not None:
            params["bias"] = f"proximity:{near.longitude},{near.latitude}"
        if categories:
            params["categories"] = ",".join(resolve_categories(categories))
        payload = await self._get(ENDPOINT_SEARCH, params)
        return _parse_features(payload)

    async def reverse_geocode(self, *, point: GeoPoint, lang: str = "en") -> VerifiedPlace:
        """``GET v1/geocode/reverse`` — address for a coordinate."""
        payload = await self._get(
            ENDPOINT_REVERSE,
            {"lat": point.latitude, "lon": point.longitude, "lang": lang, "limit": 1},
        )
        places = _parse_features(payload)
        if not places:
            raise GeoapifyError("not_found", "No address found for those coordinates.")
        return places[0]

    async def find_nearby_places(self, query: NearbyQuery) -> list[VerifiedPlace]:
        """``GET v2/places`` — POIs within a circle."""
        if not query.categories:
            raise GeoapifyError("invalid_arguments", "At least one category is required.")
        params: dict[str, Any] = {
            "categories": ",".join(resolve_categories(query.categories)),
            "filter": (
                f"circle:{query.center.longitude},{query.center.latitude},"
                f"{query.radius_meters}"
            ),
            "limit": min(query.limit, self._max_results),
            "lang": query.lang,
        }
        payload = await self._get(ENDPOINT_PLACES, params)
        return _parse_features(payload)

    async def get_place_details(self, *, place_id: str) -> VerifiedPlace:
        """``GET v2/place-details`` — details for a provider place id."""
        payload = await self._get(
            ENDPOINT_DETAILS, {"id": place_id, "features": "details", "lang": "en"}
        )
        places = _parse_features(payload)
        if not places:
            raise GeoapifyError("not_found", "Place details were not found for that id.")
        return places[0]

    async def calculate_route(
        self, *, waypoints: list[GeoPoint], mode: TravelMode = "walk"
    ) -> RouteInfo:
        """``GET v1/routing`` — routed distance/time between waypoints.

        Geoapify expects ``lat,lon`` pairs joined by ``|`` (as the Android layer
        already does).
        """
        if len(waypoints) < 2:
            raise GeoapifyError("invalid_arguments", "A route needs at least two waypoints.")
        if len(waypoints) > self._max_waypoints:
            raise GeoapifyError(
                "invalid_arguments",
                f"At most {self._max_waypoints} waypoints are allowed per route.",
            )
        params = {
            "waypoints": "|".join(f"{p.latitude},{p.longitude}" for p in waypoints),
            "mode": mode,
            "format": "geojson",
        }
        payload = await self._get(ENDPOINT_ROUTING, params)
        return _parse_route(payload, waypoints, mode)

    # --------------------------------------------------------------- internals
    async def _get(self, endpoint: str, params: dict[str, Any]) -> dict[str, Any]:
        if endpoint not in ALLOWED_ENDPOINTS:  # pragma: no cover - defensive
            raise GeoapifyError("invalid_arguments", "Endpoint is not allowlisted.")
        if not self._api_key:
            raise GeoapifyError(
                "missing_credentials",
                "GEOAPIFY_API_KEY is not configured on the backend.",
            )
        try:
            self._budget.charge(endpoint)
        except GeoapifyBudgetExhausted as exc:
            raise GeoapifyError("budget_exhausted", str(exc)) from exc

        try:
            response = await self._client.get(
                endpoint, params={**params, "apiKey": self._api_key}
            )
        except httpx.TimeoutException as exc:
            raise GeoapifyError("timeout", "Geoapify did not respond in time.", retryable=True) from exc
        except httpx.HTTPError as exc:
            raise GeoapifyError("network_error", f"Geoapify request failed: {exc}") from exc

        self._raise_for_status(response)
        try:
            return response.json()
        except ValueError as exc:
            raise GeoapifyError(
                "invalid_response", "Geoapify returned a non-JSON body."
            ) from exc

    @staticmethod
    def _raise_for_status(response: httpx.Response) -> None:
        status = response.status_code
        if 200 <= status < 300:
            return
        detail = _error_message(response)
        if status == 429:
            raise GeoapifyError(
                "quota_exhausted",
                "The Geoapify free-tier quota is exhausted. No paid overage is enabled.",
                retryable=True,
                status=status,
            )
        if status in (401, 403):
            raise GeoapifyError(
                "missing_credentials",
                "Geoapify rejected the configured credentials.",
                status=status,
            )
        if status == 400:
            raise GeoapifyError("invalid_arguments", detail or "Invalid Geoapify arguments.", status=status)
        if status == 404:
            raise GeoapifyError("not_found", detail or "Geoapify resource not found.", status=status)
        if status >= 500:
            raise GeoapifyError(
                "provider_error", detail or "Geoapify server error.", retryable=True, status=status
            )
        raise GeoapifyError("provider_error", detail or "Unexpected Geoapify response.", status=status)


def _error_message(response: httpx.Response) -> str:
    try:
        body = response.json()
    except ValueError:
        return response.text[:200]
    if isinstance(body, dict):
        for key in ("message", "error"):
            value = body.get(key)
            if isinstance(value, str):
                return value[:300]
    return ""


def _parse_features(payload: dict[str, Any]) -> list[VerifiedPlace]:
    """Convert a GeoJSON FeatureCollection into verified places."""
    features = payload.get("features")
    if not isinstance(features, list):
        raise GeoapifyError("invalid_response", "Geoapify response has no features array.")
    places: list[VerifiedPlace] = []
    seen: set[str] = set()
    for feature in features:
        place = _parse_feature(feature)
        if place is None or place.place_id in seen:
            continue
        seen.add(place.place_id)
        places.append(place)
    return places


def _parse_feature(feature: Any) -> VerifiedPlace | None:
    if not isinstance(feature, dict):
        return None
    props = feature.get("properties") or {}
    if not isinstance(props, dict):
        return None

    latitude = _as_float(props.get("lat"))
    longitude = _as_float(props.get("lon"))
    if latitude is None or longitude is None:
        geometry = feature.get("geometry") or {}
        coords = geometry.get("coordinates") if isinstance(geometry, dict) else None
        if isinstance(coords, list) and len(coords) >= 2:
            longitude = _as_float(coords[0])
            latitude = _as_float(coords[1])
    if latitude is None or longitude is None:
        return None
    if not (-90 <= latitude <= 90 and -180 <= longitude <= 180):
        return None

    raw_id = props.get("place_id")
    # A provider id is always preferred; the coordinate fallback is deterministic
    # and only used when the provider omits one.
    place_id = (
        str(raw_id) if isinstance(raw_id, str) and raw_id.strip() else
        f"geoapify:{latitude:.5f},{longitude:.5f}"
    )

    name = _first_text(props.get("name"), props.get("address_line1"), props.get("street"))
    formatted = _first_text(props.get("formatted"), props.get("address_line2")) or ""
    if not name:
        name = formatted.split(",")[0].strip() if formatted else f"Place {place_id[-6:]}"

    categories = [str(c) for c in (props.get("categories") or []) if isinstance(c, str)][:10]

    return VerifiedPlace(
        place_id=place_id[:200],
        name=name[:200],
        formatted_address=formatted[:400],
        point=GeoPoint(latitude=latitude, longitude=longitude),
        categories=categories,
        city=_opt_text(props.get("city")),
        district=_opt_text(props.get("district")) or _opt_text(props.get("suburb")),
        country=_opt_text(props.get("country")),
        postcode=_opt_text(props.get("postcode")),
        opening_hours=_opt_text(props.get("opening_hours")),
    )


def _parse_route(payload: dict[str, Any], waypoints: list[GeoPoint], mode: TravelMode) -> RouteInfo:
    features = payload.get("features")
    if not isinstance(features, list) or not features:
        raise GeoapifyError("not_found", "No route was found between those waypoints.")
    feature = features[0]
    if not isinstance(feature, dict):
        raise GeoapifyError("invalid_response", "Malformed Geoapify route feature.")
    props = feature.get("properties") or {}
    if not isinstance(props, dict):
        raise GeoapifyError("invalid_response", "Malformed Geoapify route properties.")

    distance = _as_float(props.get("distance"))
    duration = _as_float(props.get("time"))
    if distance is None or duration is None:
        raise GeoapifyError("invalid_response", "Geoapify route has no distance or time.")

    legs_payload = props.get("legs") or []
    legs: list[RouteLegInfo] = []
    if isinstance(legs_payload, list):
        for leg in legs_payload[:10]:
            if not isinstance(leg, dict):
                continue
            leg_distance = _as_float(leg.get("distance"))
            leg_time = _as_float(leg.get("time"))
            if leg_distance is None or leg_time is None:
                continue
            legs.append(RouteLegInfo(distance_meters=leg_distance, duration_seconds=leg_time))

    geometry = feature.get("geometry") or {}
    coords = geometry.get("coordinates") if isinstance(geometry, dict) else None
    segments = _parse_route_segments(coords)
    point_count = (
        sum(len(segment) for segment in segments)
        if segments
        else _count_geometry_points(coords)
    )

    straight_line = sum(
        haversine_meters(waypoints[i], waypoints[i + 1]) for i in range(len(waypoints) - 1)
    )

    try:
        return RouteInfo(
            mode=mode,
            distance_meters=distance,
            duration_seconds=duration,
            straight_line_distance_meters=round(straight_line, 1),
            legs=legs,
            waypoints=waypoints,
            geometry_point_count=point_count,
            segments=segments,
        )
    except ValueError as exc:
        raise GeoapifyError("invalid_response", f"Unusable route data: {exc}") from exc

def _parse_route_segments(coords: Any) -> list[list[GeoPoint]]:
    """Provider geometry as separate line segments.

    A MultiLineString is kept as one list per LineString, in provider order. The segments
    are never concatenated: a gap between two legs must stay a gap on the map rather than
    becoming a straight line the provider never routed.
    """
    if not isinstance(coords, list) or not coords:
        return []

    def is_position(value: Any) -> bool:
        return (
            isinstance(value, list)
            and len(value) >= 2
            and all(isinstance(item, (int, float)) and not isinstance(item, bool) for item in value[:2])
        )

    if is_position(coords):
        # A single position is not a line.
        return []
    if all(is_position(item) for item in coords):
        lines: list[list[Any]] = [coords]
    else:
        lines = [item for item in coords if isinstance(item, list)]

    segments: list[list[GeoPoint]] = []
    for line in lines[:10]:
        segment: list[GeoPoint] = []
        for position in line:
            if not is_position(position):
                continue
            longitude = _as_float(position[0])
            latitude = _as_float(position[1])
            if latitude is None or longitude is None:
                continue
            if not (-90 <= latitude <= 90 and -180 <= longitude <= 180):
                continue
            segment.append(GeoPoint(latitude=latitude, longitude=longitude))
        # A line needs at least two points to draw anything.
        if len(segment) >= 2:
            segments.append(segment)
    return segments


def _count_geometry_points(coords: Any) -> int:
    """Count coordinate pairs in a LineString or MultiLineString geometry."""
    if not isinstance(coords, list):
        return 0
    if coords and all(isinstance(item, (int, float)) for item in coords):
        return 1
    total = 0
    for item in coords:
        if not isinstance(item, list):
            continue
        if item and all(isinstance(value, (int, float)) for value in item):
            total += 1
        else:
            total += _count_geometry_points(item)
    return total


def _as_float(value: Any) -> float | None:
    if isinstance(value, bool):
        return None
    if isinstance(value, (int, float)):
        return float(value)
    if isinstance(value, str):
        try:
            return float(value)
        except ValueError:
            return None
    return None


def _opt_text(value: Any) -> str | None:
    if isinstance(value, str) and value.strip():
        return value.strip()[:200]
    if isinstance(value, dict):
        # e.g. opening_hours objects: keep only simple printable scalars.
        parts = [f"{k}={v}" for k, v in value.items() if isinstance(v, (str, int, float))]
        if parts:
            return "; ".join(parts)[:200]
    return None


def _first_text(*values: Any) -> str:
    for value in values:
        if isinstance(value, str) and value.strip():
            return value.strip()
    return ""
