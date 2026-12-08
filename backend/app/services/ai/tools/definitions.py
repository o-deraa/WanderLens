"""Allowlisted tool definitions and their validated argument models.

The registry below is the single source of truth: a tool name that is not a key
of :data:`TOOL_SPECS` can never be executed, no matter what the model asks for.
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Any

from pydantic import BaseModel, Field, model_validator

from app.services.geoapify.models import GeoPoint, TravelMode

MAX_NEARBY_RESULTS = 20
MAX_ROUTE_WAYPOINTS = 10
MAX_TOOL_CALLS_PER_REQUEST = 5


class SearchPlacesArgs(BaseModel):
    """Arguments for ``search_places``."""

    text: str = Field(min_length=1, max_length=200, description="Free-text place query")
    limit: int = Field(default=5, ge=1, le=MAX_NEARBY_RESULTS)
    categories: list[str] = Field(default_factory=list, max_length=3)
    latitude: float | None = Field(default=None, ge=-90, le=90)
    longitude: float | None = Field(default=None, ge=-180, le=180)

    @model_validator(mode="after")
    def _both_or_neither(self) -> SearchPlacesArgs:
        if (self.latitude is None) != (self.longitude is None):
            raise ValueError("Provide both latitude and longitude, or neither.")
        return self

    @property
    def near(self) -> GeoPoint | None:
        if self.latitude is None or self.longitude is None:
            return None
        return GeoPoint(latitude=self.latitude, longitude=self.longitude)


class ReverseGeocodeArgs(BaseModel):
    """Arguments for ``reverse_geocode``."""

    latitude: float = Field(ge=-90, le=90)
    longitude: float = Field(ge=-180, le=180)


class FindNearbyArgs(BaseModel):
    """Arguments for ``find_nearby_places``."""

    latitude: float = Field(ge=-90, le=90)
    longitude: float = Field(ge=-180, le=180)
    radius_meters: int = Field(default=1000, ge=50, le=50_000)
    categories: list[str] = Field(
        default_factory=lambda: ["tourism"], min_length=1, max_length=3
    )
    limit: int = Field(default=10, ge=1, le=MAX_NEARBY_RESULTS)

    @property
    def center(self) -> GeoPoint:
        return GeoPoint(latitude=self.latitude, longitude=self.longitude)


class PlaceDetailsArgs(BaseModel):
    """Arguments for ``get_place_details``."""

    place_id: str = Field(min_length=1, max_length=200)


class RouteWaypointArg(BaseModel):
    """A waypoint: a known place id, or explicit coordinates (never both)."""

    place_id: str | None = Field(default=None, max_length=200)
    latitude: float | None = Field(default=None, ge=-90, le=90)
    longitude: float | None = Field(default=None, ge=-180, le=180)

    @model_validator(mode="after")
    def _exactly_one_form(self) -> RouteWaypointArg:
        has_id = bool(self.place_id)
        has_coords = self.latitude is not None and self.longitude is not None
        if has_id and has_coords:
            raise ValueError("Give either place_id or coordinates, not both.")
        if not has_id and not has_coords:
            raise ValueError("Give place_id, or both latitude and longitude.")
        if not has_id and (self.latitude is None) != (self.longitude is None):
            raise ValueError("Provide both latitude and longitude.")
        return self


class CalculateRouteArgs(BaseModel):
    """Arguments for ``calculate_route``."""

    waypoints: list[RouteWaypointArg] = Field(min_length=2, max_length=MAX_ROUTE_WAYPOINTS)
    mode: TravelMode = "walk"


@dataclass(frozen=True)
class ToolSpec:
    """A single allowlisted tool."""

    name: str
    description: str
    args_model: type[BaseModel]
    parameters: dict[str, Any]

    @property
    def declaration(self) -> dict[str, Any]:
        # ``parameters`` (coerced to a ``types.Schema``) is the form the Gemini
        # Developer API accepts. ``parameters_json_schema`` is serialised as a
        # separate field and is rejected with 400 INVALID_ARGUMENT, which was
        # confirmed against the live API.
        return {
            "name": self.name,
            "description": self.description,
            "parameters": self.parameters,
        }


_OBJECT = "object"
_NUM = "number"
_INT = "integer"
_STR = "string"
_ARRAY = "array"

TOOL_SPECS: dict[str, ToolSpec] = {
    "search_places": ToolSpec(
        name="search_places",
        description=(
            "Resolve a free-text place name or address to verified coordinates using "
            "the geocoding provider. Use this before making any statement about where "
            "a named place is."
        ),
        args_model=SearchPlacesArgs,
        parameters={
            "type": _OBJECT,
            "properties": {
                "text": {"type": _STR, "description": "Place name or address to search for."},
                "limit": {
                    "type": _INT,
                    "description": "Max results (1-20).",
                    "minimum": 1,
                    "maximum": 20,
                },
                "categories": {
                    "type": _ARRAY,
                    "items": {"type": _STR},
                    "description": "Optional category filters, e.g. ['cafe'].",
                },
                "latitude": {"type": _NUM, "description": "Optional bias latitude."},
                "longitude": {"type": _NUM, "description": "Optional bias longitude."},
            },
            "required": ["text"],
        },
    ),
    "reverse_geocode": ToolSpec(
        name="reverse_geocode",
        description=(
            "Convert a coordinate into a verified address. Use whenever the user "
            "refers to 'here' or gives coordinates."
        ),
        args_model=ReverseGeocodeArgs,
        parameters={
            "type": _OBJECT,
            "properties": {
                "latitude": {"type": _NUM, "minimum": -90, "maximum": 90},
                "longitude": {"type": _NUM, "minimum": -180, "maximum": 180},
            },
            "required": ["latitude", "longitude"],
        },
    ),
    "find_nearby_places": ToolSpec(
        name="find_nearby_places",
        description=(
            "Find verified points of interest within a radius of a coordinate. Use for "
            "requests like 'cafes nearby'. Returns provider place ids and coordinates."
        ),
        args_model=FindNearbyArgs,
        parameters={
            "type": _OBJECT,
            "properties": {
                "latitude": {"type": _NUM, "minimum": -90, "maximum": 90},
                "longitude": {"type": _NUM, "minimum": -180, "maximum": 180},
                "radius_meters": {
                    "type": _INT,
                    "description": "Search radius in metres (50-50000).",
                    "minimum": 50,
                    "maximum": 50000,
                },
                "categories": {
                    "type": _ARRAY,
                    "items": {"type": _STR},
                    "description": "Category keys such as cafe, restaurant, park, attraction.",
                },
                "limit": {"type": _INT, "minimum": 1, "maximum": 20},
            },
            "required": ["latitude", "longitude"],
        },
    ),
    "get_place_details": ToolSpec(
        name="get_place_details",
        description=(
            "Fetch verified details for a provider place id. Only provider-returned "
            "facts may be quoted; do not infer opening hours or prices."
        ),
        args_model=PlaceDetailsArgs,
        parameters={
            "type": _OBJECT,
            "properties": {
                "place_id": {
                    "type": _STR,
                    "description": "Stable provider place id from a previous tool result.",
                }
            },
            "required": ["place_id"],
        },
    ),
    "calculate_route": ToolSpec(
        name="calculate_route",
        description=(
            "Calculate a routed path between 2-10 waypoints. Waypoints must be place ids "
            "from previous results or explicit coordinates. Returns routed distance and "
            "duration, not straight-line distance."
        ),
        args_model=CalculateRouteArgs,
        parameters={
            "type": _OBJECT,
            "properties": {
                "waypoints": {
                    "type": _ARRAY,
                    "items": {
                        "type": _OBJECT,
                        "properties": {
                            "place_id": {"type": _STR},
                            "latitude": {"type": _NUM, "minimum": -90, "maximum": 90},
                            "longitude": {"type": _NUM, "minimum": -180, "maximum": 180},
                        },
                    },
                    "description": "2-10 waypoints, each a place_id or coordinates.",
                },
                "mode": {
                    "type": _STR,
                    "enum": ["walk", "drive", "bicycle", "transit"],
                },
            },
            "required": ["waypoints"],
        },
    ),
}

ALLOWED_TOOL_NAMES: frozenset[str] = frozenset(TOOL_SPECS)


def build_tool_declarations() -> list[dict[str, Any]]:
    """Declarations for the provider, in a stable order."""
    return [TOOL_SPECS[name].declaration for name in sorted(TOOL_SPECS)]


def build_groq_tool_declarations() -> list[dict[str, Any]]:
    """The same allowlisted tools in Groq/OpenAI function-calling form.

    Only the five registry entries are emitted, so the Groq path inherits exactly
    the same allowlist as Gemini.
    """
    return [
        {
            "type": "function",
            "function": {
                "name": spec.name,
                "description": spec.description,
                "parameters": spec.parameters,
            },
        }
        for spec in (TOOL_SPECS[name] for name in sorted(TOOL_SPECS))
    ]
