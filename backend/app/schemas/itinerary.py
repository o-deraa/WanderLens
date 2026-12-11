"""Single-day itinerary contract (P5.4).

The honesty rules from Smart Explore carry over, and two more apply:

* **Scheduling is deterministic.** The model may suggest an order, an activity and a visit
  duration. Every clock time, leg duration and total is then computed here from validated
  durations plus real routing results — never taken from the model's prose.
* **Conflicts are reported, not smoothed over.** If the trip does not fit the requested
  time or budget, the response says so with numbers instead of claiming success.

Provider facts (coordinates, routes, distances, opening hours) only ever come from
Geoapify. A destination is a *verified* one when its id came from a provider result on this
or a previous turn; a user-typed plan entry is carried through as such.
"""

from __future__ import annotations

from typing import Annotated, Literal

from pydantic import BaseModel, Field, model_validator

from app.schemas.grounded import GroundingStatus, SourceAttribution
from app.services.geoapify.models import GeoPoint

ItineraryStatus = Literal["ok", "partial", "unroutable"]
RouteStatus = Literal["ok", "partial", "unavailable"]

TransportMode = Literal["walk", "drive", "bicycle", "transit"]

#: Routing ceiling, including the origin when one is supplied.
MAX_WAYPOINTS = 10


class DestinationInput(BaseModel):
    """A place the user pinned, or one carried over from a discovery result."""

    place_id: Annotated[str, Field(min_length=1, max_length=200)]
    name: Annotated[str, Field(max_length=200)] = ""
    point: GeoPoint
    #: How this place was obtained. ``provider`` means a tool returned it; ``claimed``
    #: means the client supplied the coordinates and they were not re-verified.
    origin: Literal["provider", "claimed"] = "claimed"
    #: User-specified visit length for this stop, in minutes. None means "let the AI suggest".
    visit_minutes: Annotated[int, Field(gt=0, le=600)] | None = None
    #: Activity suggested earlier and echoed back by the app. An AI opinion, kept only so a
    #: route recalculation does not silently drop it.
    activity: Annotated[str, Field(max_length=120)] = ""
    #: Provider facts carried through when known; never inferred.
    opening_hours: str | None = None
    formatted_address: str = ""


class ItineraryGenerationRequest(BaseModel):
    """Either a natural-language request, a pinned draft, or both."""

    prompt: Annotated[str, Field(min_length=1, max_length=2000)]
    origin: GeoPoint | None = None
    origin_label: Annotated[str, Field(max_length=200)] | None = None
    #: The ceiling is 10 waypoints *including* the origin, so 10 destinations are accepted
    #: here and the model validator below rejects an origin + 10 combination. Capping this
    #: at 9 instead made the app's "10 stops, no origin" state impossible to send.
    destinations: Annotated[list[DestinationInput], Field(max_length=MAX_WAYPOINTS)] = []
    #: ``HH:MM`` local time. None means the plan starts immediately (no clock times).
    departure_time: Annotated[str, Field(pattern=r"^([01]\d|2[0-3]):[0-5]\d$")] | None = None
    available_minutes: Annotated[int, Field(gt=0, le=1440)] | None = None
    transport: TransportMode | None = None
    budget_amount: Annotated[float, Field(ge=0, allow_inf_nan=False)] | None = None
    budget_currency: Annotated[str, Field(min_length=3, max_length=3)] | None = None
    activities: Annotated[list[str], Field(max_length=10)] = []
    preferences: Annotated[list[str], Field(max_length=10)] = []
    language: Annotated[str, Field(max_length=16)] | None = None
    #: Replace user-pinned destinations with AI picks. Refused unless explicitly true.
    allow_replacement: bool = False
    #: Routing-only refresh: keep the current order, activities and visit lengths and
    #: recompute the route and schedule without calling the model. Used by the app's
    #: "Recalculate route" action, which must not spend a provider request.
    recalculate_only: bool = False

    @model_validator(mode="after")
    def _waypoint_ceiling_includes_the_origin(self) -> ItineraryGenerationRequest:
        """The ceiling counts waypoints, not destinations.

        An origin is a waypoint too, so ``origin + 10 destinations`` would be 11 and must be
        rejected here rather than by the routing provider. This keeps the Android draft's
        counter and the backend limit describing the same thing.
        """
        total = len(self.destinations) + (1 if self.origin is not None else 0)
        if total > MAX_WAYPOINTS:
            raise ValueError(
                f"A trip has at most {MAX_WAYPOINTS} waypoints including the origin; "
                f"this request has {total}."
            )
        return self


class ItineraryStop(BaseModel):
    """One ordered stop with deterministic timing."""

    order: Annotated[int, Field(ge=1, le=10)]
    place_id: str
    name: str
    point: GeoPoint
    #: Proposed activity, from the model. An opinion, not a fact about the place.
    activity: str = ""
    #: Visit length actually used, in minutes.
    visit_minutes: int
    #: Whether the visit length came from the user or was suggested.
    visit_source: Literal["user", "ai", "default"] = "ai"
    #: Clock times, only when a departure time was supplied.
    arrival_time: str | None = None
    departure_time: str | None = None
    #: Provider facts, carried through unchanged.
    opening_hours: str | None = None
    formatted_address: str = ""
    attribution: str = "© OpenStreetMap contributors"


class ItineraryLeg(BaseModel):
    """Travel between two consecutive stops. ``ok=False`` means it could not be routed."""

    order: Annotated[int, Field(ge=1, le=10)]
    from_place_id: str
    to_place_id: str
    mode: TransportMode
    distance_meters: float | None = None
    duration_seconds: float | None = None
    status: RouteStatus = "ok"
    #: Present only for a successful leg; never interpolated.
    geometry_point_count: int = 0


class ItineraryTotals(BaseModel):
    travel_minutes: int = 0
    visit_minutes: int = 0
    total_minutes: int = 0
    distance_meters: float = 0.0
    stop_count: int = 0
    #: Legs *between* stops, matching ``legs``. The origin hop is reported separately.
    leg_count: int = 0
    #: Legs that could not be routed, so the totals are a lower bound. Includes the origin hop.
    unroutable_legs: int = 0


class ScheduleConflict(BaseModel):
    """A requested constraint the trip does not satisfy, stated with numbers."""

    kind: Literal["time", "budget", "unroutable"]
    message: str


class ItineraryResponse(BaseModel):
    title: str
    summary: str
    stops: Annotated[list[ItineraryStop], Field(max_length=10)] = []
    legs: Annotated[list[ItineraryLeg], Field(max_length=10)] = []
    #: Travel from the origin to the first stop. Reported separately because [legs] only ever
    #: holds legs *between* stops; without it the app cannot recompute a schedule locally.
    origin_leg: ItineraryLeg | None = None
    totals: ItineraryTotals
    status: ItineraryStatus
    #: MultiLineString geometry for the map, in provider order, never artificially joined.
    geometry: Annotated[list[list[GeoPoint]], Field(max_length=10)] = []
    grounding: GroundingStatus
    sources: Annotated[list[SourceAttribution], Field(max_length=6)] = []
    assumptions: Annotated[list[str], Field(max_length=10)] = []
    warnings: Annotated[list[str], Field(max_length=8)] = []
    conflicts: Annotated[list[ScheduleConflict], Field(max_length=6)] = []
    limitations: Annotated[list[str], Field(max_length=8)] = []
    model: str = ""
    request_id: str = ""
    provider: str = "gemini"
    fallback_used: bool = False
