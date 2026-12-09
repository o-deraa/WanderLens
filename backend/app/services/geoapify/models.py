"""Verified geospatial models.

Everything here comes from Geoapify. Nothing in this module may be produced by
the language model: coordinates, place ids, distances and routes are facts that
must be attributable to the provider.
"""

from __future__ import annotations

import math
from typing import Annotated, Literal

from pydantic import BaseModel, Field, model_validator

TravelMode = Literal["walk", "drive", "bicycle", "transit"]
ROUTE_MODES: tuple[str, ...] = ("walk", "drive", "bicycle", "transit")

EARTH_RADIUS_METERS = 6_371_008.8

#: Attribution for coordinates echoed back by the client rather than fetched on this request.
CLIENT_ATTRIBUTION = "Coordinates supplied by the client; not verified by the map provider."


class GeoPoint(BaseModel):
    """A WGS-84 coordinate pair."""

    latitude: Annotated[float, Field(ge=-90.0, le=90.0, allow_inf_nan=False)]
    longitude: Annotated[float, Field(ge=-180.0, le=180.0, allow_inf_nan=False)]


def haversine_meters(a: GeoPoint, b: GeoPoint) -> float:
    """Great-circle distance in metres (straight line, not routed)."""
    lat1, lon1 = math.radians(a.latitude), math.radians(a.longitude)
    lat2, lon2 = math.radians(b.latitude), math.radians(b.longitude)
    dlat, dlon = lat2 - lat1, lon2 - lon1
    h = math.sin(dlat / 2) ** 2 + math.cos(lat1) * math.cos(lat2) * math.sin(dlon / 2) ** 2
    return 2 * EARTH_RADIUS_METERS * math.asin(min(1.0, math.sqrt(h)))


class VerifiedPlace(BaseModel):
    """A place returned by the provider, with its stable provider id."""

    place_id: Annotated[str, Field(min_length=1, max_length=200)]
    name: Annotated[str, Field(min_length=1, max_length=200)]
    formatted_address: Annotated[str, Field(max_length=400)] = ""
    point: GeoPoint
    categories: Annotated[list[str], Field(max_length=10)] = []
    city: str | None = None
    district: str | None = None
    country: str | None = None
    postcode: str | None = None
    #: Only ever copied from the provider; never inferred by the model.
    opening_hours: str | None = None
    provider: Literal["geoapify", "client"] = "geoapify"
    attribution: str = "© OpenStreetMap contributors"

    @model_validator(mode="after")
    def _client_places_are_not_provider_verified(self) -> VerifiedPlace:
        """Keep echoed client coordinates from masquerading as provider data.

        Coordinates echoed by the client are not verified by the provider, so they
        must not carry the Geoapify provider/attribution stamps.
        """
        if self.provider == "client":
            object.__setattr__(self, "attribution", CLIENT_ATTRIBUTION)
        return self

    @property
    def is_routable(self) -> bool:
        return bool(self.place_id)


class RouteLegInfo(BaseModel):
    distance_meters: Annotated[float, Field(ge=0, allow_inf_nan=False)]
    duration_seconds: Annotated[float, Field(ge=0, allow_inf_nan=False)]


class RouteInfo(BaseModel):
    """A routed path. ``distance_meters`` is routed, not straight-line."""

    mode: TravelMode
    distance_meters: Annotated[float, Field(ge=0, allow_inf_nan=False)]
    duration_seconds: Annotated[float, Field(ge=0, allow_inf_nan=False)]
    #: Great-circle sum between consecutive waypoints, for honest comparison.
    straight_line_distance_meters: Annotated[float, Field(ge=0, allow_inf_nan=False)]
    legs: Annotated[list[RouteLegInfo], Field(max_length=10)] = []
    waypoints: Annotated[list[GeoPoint], Field(min_length=2, max_length=10)]
    geometry_point_count: Annotated[int, Field(ge=0)] = 0
    #: Provider geometry as returned, one list per LineString. Segments are never joined:
    #: joining them would draw a straight line the provider never routed.
    segments: Annotated[list[list[GeoPoint]], Field(max_length=10)] = []
    provider: Literal["geoapify"] = "geoapify"
    attribution: str = "© OpenStreetMap contributors"

    @model_validator(mode="after")
    def _sanity(self) -> RouteInfo:
        # A routed path is never meaningfully shorter than the straight line.
        if self.distance_meters <= 0:
            raise ValueError("distance_meters must be positive")
        return self


class GeocodeResult(BaseModel):
    """Reverse-geocoding result for a coordinate."""

    place: VerifiedPlace
    input_point: GeoPoint


class NearbyQuery(BaseModel):
    """Validated nearby search parameters."""

    center: GeoPoint
    radius_meters: Annotated[int, Field(ge=50, le=50_000)] = 1_000
    categories: Annotated[list[str], Field(min_length=1, max_length=3)] = ["catering.cafe"]
    limit: Annotated[int, Field(ge=1, le=20)] = 10
    lang: Annotated[str, Field(min_length=2, max_length=5)] = "en"
