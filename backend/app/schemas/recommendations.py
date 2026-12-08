"""Smart Explore: typed recommendations over provider-verified places.

The contract exists to stop the two failure modes that a free-text answer invites:

* **Fabricated attributes.** Only fields that Geoapify actually returned are populated.
  Opening hours, price, rating, accessibility and quietness are *never* invented; a field
  the provider did not supply stays ``None`` rather than being inferred from the name.
* **Blurred provenance.** Each recommendation separates what is *verified fact* from what
  is *inferred suitability*, so the UI can label a place as "matches what you asked for"
  without implying the provider confirmed the match.
"""

from __future__ import annotations

from typing import Annotated, Literal

from pydantic import BaseModel, Field

from app.schemas.grounded import GroundingStatus, SourceAttribution
from app.schemas.intent import TravelIntent
from app.services.geoapify.models import GeoPoint, VerifiedPlace

RecommendationStatus = Literal["ok", "empty", "partial"]


class VerifiedAttributes(BaseModel):
    """Facts copied from the provider response. Anything absent was not returned."""

    formatted_address: str = ""
    categories: Annotated[list[str], Field(max_length=10)] = []
    city: str | None = None
    district: str | None = None
    country: str | None = None
    postcode: str | None = None
    #: Only populated when the provider returned it. Never synthesised.
    opening_hours: str | None = None

    @classmethod
    def of(cls, place: VerifiedPlace) -> VerifiedAttributes:
        return cls(
            formatted_address=place.formatted_address,
            categories=list(place.categories),
            city=place.city,
            district=place.district,
            country=place.country,
            postcode=place.postcode,
            opening_hours=place.opening_hours,
        )


class InferredAttributes(BaseModel):
    """The model's opinion. Explicitly not provider facts."""

    #: Why this place was surfaced for this request.
    reason: str = ""
    #: How well it matches the stated intent, 0..1. An opinion, not a measurement.
    confidence: Annotated[float, Field(ge=0.0, le=1.0)] = 0.5
    #: Which parts of the intent it appears to satisfy.
    matches: Annotated[list[str], Field(max_length=6)] = []


class PlaceRecommendation(BaseModel):
    """One selectable place. Always backed by a real provider record."""

    place_id: Annotated[str, Field(min_length=1, max_length=200)]
    name: Annotated[str, Field(min_length=1, max_length=200)]
    point: GeoPoint
    verified: VerifiedAttributes
    inferred: InferredAttributes

    #: Straight-line distance from the search centre, when both points are known.
    distance_meters: float | None = None

    provider: Literal["geoapify"] = "geoapify"
    attribution: str = "© OpenStreetMap contributors"


class IntentBasedRecommendationRequest(BaseModel):
    prompt: Annotated[str, Field(min_length=1, max_length=2000)]
    location: GeoPoint | None = None
    location_label: Annotated[str, Field(max_length=200)] | None = None
    #: Optional explicit filters; they override anything extracted from the prompt.
    transport: Literal["walk", "drive", "bicycle", "transit"] | None = None
    max_results: Annotated[int, Field(gt=0, le=10)] = 5
    language: Annotated[str, Field(max_length=16)] | None = None


class IntentBasedRecommendationResponse(BaseModel):
    status: RecommendationStatus
    intent: TravelIntent
    recommendations: Annotated[list[PlaceRecommendation], Field(max_length=10)] = []
    grounding: GroundingStatus
    sources: Annotated[list[SourceAttribution], Field(max_length=6)] = []
    warnings: Annotated[list[str], Field(max_length=8)] = []
    limitations: Annotated[list[str], Field(max_length=8)] = []
    model: str
    request_id: str
    #: Provider identity is kept for logs and debugging; the UI does not render it.
    provider: str = "gemini"
    fallback_used: bool = False
