"""Contracts for the Travel Lens actions around vision (P6.4-P6.7).

Three shapes live here:

* **Landmark matching** — provider records that may correspond to the AI hypothesis.
* **Nearby restaurants** — Smart Explore output, relabelled so a restaurant is never claimed
  to serve the dish in the photo.
* **Follow-up** — one question about the current image, with bounded history.

Every "fact" field is copied from a Geoapify record. Anything the model contributed is a
string with no coordinates attached.
"""

from __future__ import annotations

from typing import Annotated, Literal

from pydantic import BaseModel, Field

from app.schemas.grounded import SourceAttribution
from app.schemas.vision_modes import FollowUpAnswer
from app.services.ai.contract import MAX_HISTORY_MESSAGES, ChatTurn
from app.services.geoapify.models import GeoPoint

#: ``ok`` = candidates returned, ``empty`` = provider had nothing.
MatchStatus = Literal["ok", "empty"]

#: Where the coordinates in a match response came from.
#: ``provider`` = a Geoapify record, ``user_shared`` = the fix the user opted to share,
#: ``none`` = no coordinates at all. The model never contributes coordinates.
CoordinateSource = Literal["provider", "user_shared", "none"]

class LandmarkMatchRequest(BaseModel):
    """Resolve an AI landmark hypothesis against provider records.

    ``location`` is optional and only present when the user explicitly chose to share it for
    this action; it narrows the candidate search and never proves identity.
    """

    name: Annotated[str, Field(max_length=160)] = ""
    alternatives: Annotated[list[str], Field(max_length=4)] = []
    location: GeoPoint | None = None
    location_label: Annotated[str, Field(max_length=120)] | None = None

    model_config = {"extra": "forbid"}

class LandmarkCandidate(BaseModel):
    """One provider record that may be the place in the photo."""

    place_id: str
    name: Annotated[str, Field(max_length=200)] = ""
    formatted_address: Annotated[str, Field(max_length=300)] = ""
    point: GeoPoint
    categories: Annotated[list[str], Field(max_length=10)] = []
    city: str | None = None
    country: str | None = None
    #: Only when the provider returned hours. Never synthesised.
    opening_hours: str | None = None
    #: Straight-line distance from the shared location, when one was shared.
    distance_meters: float | None = None
    attribution: SourceAttribution | None = None

class LandmarkMatchResponse(BaseModel):
    """Result of resolving a landmark name against provider records."""

    status: MatchStatus
    #: The name that was searched for.
    query: Annotated[str, Field(max_length=160)] = ""
    candidates: Annotated[list[LandmarkCandidate], Field(max_length=5)] = []
    coordinate_source: CoordinateSource = "none"
    #: True only when the user explicitly shared a position for this match.
    location_shared: bool = False
    warnings: Annotated[list[str], Field(max_length=8)] = []

class NearbyRestaurantRequest(BaseModel):
    """Find restaurants near the analysed dish (P6.5)."""

    #: Free text describing what to look for. Bounded; the backend owns the query.
    prompt: Annotated[str, Field(min_length=1, max_length=300)]
    #: Only ever coordinates the user explicitly shared. None keeps them on the device.
    location: GeoPoint | None = None
    location_label: Annotated[str, Field(max_length=120)] | None = None
    max_results: Annotated[int, Field(ge=1, le=10)] = 5

    model_config = {"extra": "forbid"}

class NearbyRestaurantItem(BaseModel):
    """A provider-backed restaurant. Relationship to the dish is explicitly a guess."""

    place_id: str
    name: Annotated[str, Field(max_length=200)] = ""
    formatted_address: Annotated[str, Field(max_length=300)] = ""
    point: GeoPoint
    categories: Annotated[list[str], Field(max_length=10)] = []
    distance_meters: float | None = None
    #: Stated on every item: the provider did not say it serves the photographed dish.
    serves_dish_confirmed: bool = False
    attribution: SourceAttribution | None = None

class NearbyRestaurantResponse(BaseModel):
    """Restaurants that may be relevant. Never "the place that serves this dish"."""

    status: Literal["ok", "empty", "partial"]
    items: Annotated[list[NearbyRestaurantItem], Field(max_length=10)] = []
    warnings: Annotated[list[str], Field(max_length=8)] = []
    limitations: Annotated[list[str], Field(max_length=8)] = []

class VisionFollowUpRequest(BaseModel):
    """One question about the current image (P6.7).

    The image travels again in the multipart body; ``history`` is the caller's own bounded
    transcript for this image only.
    """

    question: Annotated[str, Field(min_length=1, max_length=500)]
    mode: Literal["auto", "landmark", "food", "translate"] = "auto"
    history: Annotated[list[ChatTurn], Field(max_length=MAX_HISTORY_MESSAGES)] = []

class VisionFollowUpResponse(BaseModel):
    """The answer, plus the honesty metadata the UI needs."""

    answer: FollowUpAnswer
    provider: str = "gemini"
    fallback_used: bool = False
    request_id: str = ""

__all__ = [
    "CoordinateSource",
    "LandmarkCandidate",
    "LandmarkMatchRequest",
    "LandmarkMatchResponse",
    "MatchStatus",
    "NearbyRestaurantItem",
    "NearbyRestaurantRequest",
    "NearbyRestaurantResponse",
    "VisionFollowUpRequest",
    "VisionFollowUpResponse",
]
