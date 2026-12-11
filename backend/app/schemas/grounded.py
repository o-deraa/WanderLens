"""Contracts for grounded (tool-verified) AI responses and conversation context.

``GroundingStatus`` is the honesty mechanism: the API never presents model text
as verified geography. Every geospatial fact in a response points at a
``VerifiedPlace`` or ``RouteInfo`` produced by a provider tool.
"""

from __future__ import annotations

from typing import Annotated, Literal

from pydantic import BaseModel, Field, model_validator

from app.schemas.ai import TokenUsageResponse
from app.services.ai.contract import MAX_HISTORY_MESSAGES, ChatTurn
from app.services.geoapify.models import GeoPoint, RouteInfo, VerifiedPlace

GroundingStatus = Literal["verified", "partial", "unverified"]
Grounding = Literal["tool_verified", "model_suggestion"]


class LocationInput(BaseModel):
    """Explicitly shared user location. Never inferred from history."""

    latitude: Annotated[float, Field(ge=-90, le=90)]
    longitude: Annotated[float, Field(ge=-180, le=180)]
    accuracy_meters: Annotated[float, Field(gt=0, le=100_000)] | None = None
    label: Annotated[str, Field(max_length=120)] | None = None


class TravelPreferences(BaseModel):
    """Optional, bounded preferences supplied by the client."""

    language: Annotated[str, Field(min_length=2, max_length=20)] | None = None
    units: Literal["metric", "imperial"] = "metric"
    travel_mode: Literal["walk", "drive", "bicycle", "transit"] = "walk"
    interests: Annotated[list[str], Field(max_length=5)] = []
    notes: Annotated[str, Field(max_length=300)] | None = None


class PlaceReference(BaseModel):
    """A previously returned place, so follow-ups can resolve 'the second place'.

    ``point`` is the coordinate the client already received from a verified tool
    result. It is required for any follow-up that needs geometry (for example
    "how far is that place on foot?"), because the backend is stateless and
    cannot re-derive a place id without another provider call.
    """

    place_id: Annotated[str, Field(min_length=1, max_length=200)]
    name: Annotated[str, Field(max_length=200)]
    point: GeoPoint | None = None


class ConversationContext(BaseModel):
    """Bounded client-supplied conversation state (P4.5).

    * At most ``MAX_HISTORY_MESSAGES`` turns; longer histories are rejected.
    * ``known_places`` lets the client refer back to verified places by index.
    * Location is only used when the client sends it explicitly.
    """

    history: Annotated[list[ChatTurn], Field(max_length=MAX_HISTORY_MESSAGES)] = []
    known_places: Annotated[list[PlaceReference], Field(max_length=20)] = []
    location: LocationInput | None = None
    preferences: TravelPreferences | None = None

    @model_validator(mode="after")
    def _no_duplicate_place_ids(self) -> ConversationContext:
        seen: set[str] = set()
        for place in self.known_places:
            if place.place_id in seen:
                raise ValueError("Duplicate place_id in known_places.")
            seen.add(place.place_id)
        return self

    @property
    def total_chars(self) -> int:
        return sum(len(turn.text) for turn in self.history)


class ToolCallReport(BaseModel):
    """One executed tool call, as reported to the client."""

    name: str
    status: Literal["ok", "unavailable", "rejected"]
    error_kind: str | None = None
    message: str | None = None
    result_count: int = 0


class SourceAttribution(BaseModel):
    provider: Literal["geoapify", "openstreetmap", "gemini", "groq"]
    detail: str
    attribution: str | None = None


class GroundedChatRequest(BaseModel):
    """Request for tool-orchestrated, grounded travel answers."""

    prompt: Annotated[str, Field(min_length=1, max_length=2000)]
    context: ConversationContext = Field(default_factory=ConversationContext)
    temperature: Annotated[float, Field(default=0.2, ge=0.0, le=1.0)] = 0.2
    language: Annotated[str, Field(min_length=2, max_length=20)] | None = None

    model_config = {"extra": "forbid"}


class GroundedChatResponse(BaseModel):
    answer: str
    grounding: GroundingStatus
    places: list[VerifiedPlace] = []
    route: RouteInfo | None = None
    sources: list[SourceAttribution] = []
    warnings: list[str] = []
    limitations: list[str] = []
    tool_calls: list[ToolCallReport] = []
    model: str
    usage: TokenUsageResponse | None = None
    finish_reason: str | None = None
    request_id: str
    #: Which provider actually served this request, and whether it was the fallback.
    provider: str = "gemini"
    fallback_used: bool = False
