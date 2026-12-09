"""Travel intent: a structured, partial description of what the user wants.

Two rules govern this contract.

1. **Unknown stays unknown.** Every constraint is ``None`` unless the user actually
   expressed it. A missing budget is ``None``, not ``0``; a missing duration is ``None``,
   not a default. Nothing is invented from silence.
2. **Assumptions are declared.** Values that *are* filled in for convenience (radius, mode)
   are recorded in ``assumptions`` so the caller can tell a user-derived value from a
   default the user never mentioned.
"""

from __future__ import annotations

from typing import Annotated, Literal

from pydantic import BaseModel, Field

from app.services.geoapify.models import GeoPoint

#: Categories a user can reasonably ask for, mapped onto Geoapify groups downstream.
IntentCategory = Literal[
    "cafe",
    "restaurant",
    "street_food",
    "bar",
    "bakery",
    "market",
    "museum",
    "gallery",
    "monument",
    "park",
    "beach",
    "viewpoint",
    "shopping",
    "accommodation",
    "other",
]

TransportPreference = Literal["walk", "drive", "bicycle", "transit"]


class SearchArea(BaseModel):
    """Where to look. ``center`` is the only field the tools actually need."""

    center: GeoPoint
    #: How the centre was obtained. ``user_selected`` is an explicit choice or fix and is
    #: trusted as a position; ``claimed`` came from a place reference and is not verified;
    #: ``default_region`` is a backend fallback.
    origin: Literal["user_selected", "claimed", "default_region"] = "user_selected"
    label: str | None = None


class TravelIntent(BaseModel):
    """Extracted travel intent. Absent constraints stay ``None``."""

    #: What the user wants to do. Empty when the request names no activity.
    activities: Annotated[list[str], Field(max_length=10)] = []
    categories: Annotated[list[IntentCategory], Field(max_length=6)] = []

    area: SearchArea | None = None
    search_radius_meters: Annotated[int, Field(gt=0, le=50_000)] | None = None

    #: Only present when the user stated a time budget.
    available_minutes: Annotated[int, Field(gt=0, le=1440)] | None = None
    #: Only present when the user stated a budget. Never guessed.
    budget_amount: Annotated[float, Field(ge=0, allow_inf_nan=False)] | None = None
    budget_currency: Annotated[str, Field(min_length=3, max_length=3)] | None = None

    transport: TransportPreference | None = None

    #: Free-text preferences that were actually expressed (e.g. "quiet", "outdoor").
    preferences: Annotated[list[str], Field(max_length=10)] = []
    #: Accessibility needs the user stated (e.g. "wheelchair_accessible").
    accessibility: Annotated[list[str], Field(max_length=6)] = []

    #: Values filled in by the backend rather than the user, e.g.
    #: "search_radius_meters=1500 (default: user gave no radius)".
    assumptions: Annotated[list[str], Field(max_length=10)] = []
    #: Constraints the user did not state; surfaced so the UI can offer to refine.
    unknown: Annotated[list[str], Field(max_length=10)] = []
