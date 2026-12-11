"""Personal tour guide contract (P7.0–P7.4).

The honesty split is the same one P5 and P6 use, extended to a narrated guide:

* **Destination identity is provider data.** ``GuideDestination`` is filled from a Geoapify
  record — or marked ``claimed`` when the id could not be resolved, in which case its
  coordinates are the app's, not the provider's.
* **Everything the narrator reads is AI explanation.** History, culture and "what to look
  at" are model output. The response says so; nothing in it implies that Geoapify verified
  a historical claim.
* **Unstated stays unstated.** A fact the model could not justify (opening hours, price)
  is absent rather than plausible.
"""

from __future__ import annotations

from typing import Annotated, Any, Literal

from pydantic import BaseModel, Field, field_validator

from app.schemas.grounded import SourceAttribution
from app.schemas.vision_modes import Confidence, _as_list
from app.services.ai.contract import MAX_HISTORY_MESSAGES, ChatTurn
from app.services.geoapify.models import GeoPoint

#: How long the guide is. A client picks one of three; the server owns the wording.
GuideDepth = Literal["short", "standard", "detailed"]

#: Approved interest tags. The client may only send these.
GuideInterest = Literal["history", "culture", "architecture", "nature", "food"]

#: Where a destination's coordinates came from. The model never contributes any.
PlaceOrigin = Literal["provider", "claimed"]

class GuidePlaceInput(BaseModel):
    """The destination the user is visiting, as the app knows it."""

    place_id: Annotated[str, Field(max_length=200)] = ""
    name: Annotated[str, Field(min_length=1, max_length=200)]
    point: GeoPoint
    #: ``provider`` when the id came from a provider result on this device.
    origin: PlaceOrigin = "provider"
    formatted_address: Annotated[str, Field(max_length=400)] = ""
    #: Provider facts the app already holds; used verbatim, never re-invented.
    opening_hours: str | None = None
    categories: Annotated[list[str], Field(max_length=10)] = []

class ItineraryStopContext(BaseModel):
    """One stop of the active trip, so the guide can place the destination in context."""

    place_id: Annotated[str, Field(max_length=200)] = ""
    name: Annotated[str, Field(max_length=200)] = ""
    #: 1-based position in the user's itinerary.
    position: Annotated[int, Field(ge=1, le=10)] = 1
    visit_minutes: Annotated[int, Field(gt=0, le=600)] | None = None

class GuideItineraryContext(BaseModel):
    """The active itinerary, if the user has one. A hint, never a fact the guide asserts."""

    stops: Annotated[list[ItineraryStopContext], Field(max_length=10)] = []
    total_stops: Annotated[int, Field(ge=0, le=10)] = 0

class GuideGenerationRequest(BaseModel):
    """Generate a guide for one destination."""

    place: GuidePlaceInput
    #: Only ever the fix the user explicitly shared for this request.
    location: GeoPoint | None = None
    location_label: Annotated[str, Field(max_length=120)] | None = None
    language: Annotated[str, Field(max_length=20)] = "English"
    depth: GuideDepth = "standard"
    interests: Annotated[list[GuideInterest], Field(max_length=5)] = []
    itinerary: GuideItineraryContext | None = None

    model_config = {"extra": "forbid"}

class NarrationSection(BaseModel):
    """One spoken section. The text is AI explanation, read verbatim by the device."""

    title: Annotated[str, Field(max_length=120)] = ""
    text: Annotated[str, Field(max_length=1200)] = ""

    @field_validator("title", "text", mode="before")
    @classmethod
    def _coerce_and_cap(cls, value: Any, info: Any) -> Any:
        text = "" if value is None else str(value)
        cap = 120 if info.field_name == "title" else 1200
        return text[:cap]

class GuideBody(BaseModel):
    """Everything the model contributes. All of it is explanation, not provider fact.

    Coercion, not rejection: free-tier models return a list where a string was asked for and
    a dict of bullets where a list was asked for. A formatting slip must not cost the whole
    guide (that was a real P6 defect).
    """

    introduction: Annotated[str, Field(max_length=800)] = ""
    history_and_culture: Annotated[str, Field(max_length=1500)] = ""
    characteristics: Annotated[list[str], Field(max_length=8)] = []
    things_to_observe: Annotated[list[str], Field(max_length=8)] = []
    practical_tips: Annotated[list[str], Field(max_length=8)] = []
    narration: Annotated[list[NarrationSection], Field(max_length=8)] = []
    uncertainty: Confidence = "medium"

    @field_validator("introduction", "history_and_culture", mode="before")
    @classmethod
    def _text_as_string(cls, value: Any, info: Any) -> Any:
        """Accept a list of sentences where one paragraph was asked for."""
        if value is None:
            text: Any = ""
        elif isinstance(value, list):
            text = " ".join(str(item) for item in value)
        elif isinstance(value, dict):
            text = " ".join(str(item) for item in value.values())
        else:
            text = value
        cap = 800 if info.field_name == "introduction" else 1500
        return text[:cap] if isinstance(text, str) else text

    @field_validator("characteristics", "things_to_observe", "practical_tips", mode="before")
    @classmethod
    def _lists(cls, value: Any) -> Any:
        items = _as_list(value)
        return items[:8] if isinstance(items, list) else items

    @field_validator("narration", mode="before")
    @classmethod
    def _narration(cls, value: Any) -> Any:
        """Accept a heading→paragraph map, or bare strings, as narration sections."""
        if value is None:
            return []
        if isinstance(value, dict):
            return [
                {"title": str(title), "text": str(text)}
                for title, text in value.items()
            ][:8]
        if isinstance(value, str):
            return [{"title": "", "text": value}]
        if isinstance(value, list):
            return [
                {"title": "", "text": item} if isinstance(item, str) else item
                for item in value
            ][:8]
        return value

class GuideDestination(BaseModel):
    """The provider record behind the guide, with its provenance stated."""

    place_id: str = ""
    name: Annotated[str, Field(max_length=200)] = ""
    formatted_address: Annotated[str, Field(max_length=400)] = ""
    point: GeoPoint
    categories: Annotated[list[str], Field(max_length=10)] = []
    #: Only when the provider returned hours for this place.
    opening_hours: str | None = None
    origin: PlaceOrigin = "provider"
    attribution: str = ""

class GuideResponse(BaseModel):
    destination: GuideDestination
    guide: GuideBody
    sources: Annotated[list[SourceAttribution], Field(max_length=6)] = []
    assumptions: Annotated[list[str], Field(max_length=8)] = []
    warnings: Annotated[list[str], Field(max_length=8)] = []
    limitations: Annotated[list[str], Field(max_length=8)] = []
    model: str = ""
    request_id: str = ""
    provider: str = "gemini"
    fallback_used: bool = False

class GuideFollowUpRequest(BaseModel):
    """One question about the destination the guide is describing."""

    place: GuidePlaceInput
    question: Annotated[str, Field(min_length=1, max_length=500)]
    language: Annotated[str, Field(max_length=20)] = "English"
    depth: GuideDepth = "standard"
    interests: Annotated[list[GuideInterest], Field(max_length=5)] = []
    #: This destination's own bounded transcript. Never shared across destinations.
    history: Annotated[list[ChatTurn], Field(max_length=MAX_HISTORY_MESSAGES)] = []

    model_config = {"extra": "forbid"}

class GuideAnswer(BaseModel):
    """A validated answer. The model fills the fields; the service re-checks them."""

    answer: Annotated[str, Field(max_length=1200)] = ""
    #: Facts the answer is based on, so the user can see what it relied on.
    based_on: Annotated[list[str], Field(max_length=6)] = []
    uncertainty: Confidence = "medium"
    limitations: Annotated[list[str], Field(max_length=6)] = []

    @field_validator("answer", mode="before")
    @classmethod
    def _answer_as_string(cls, value: Any) -> Any:
        if value is None:
            return ""
        if isinstance(value, list):
            text: Any = " ".join(str(item) for item in value)
        elif isinstance(value, dict):
            text = " ".join(str(item) for item in value.values())
        else:
            text = value
        return text[:1200] if isinstance(text, str) else text

    @field_validator("based_on", "limitations", mode="before")
    @classmethod
    def _lists(cls, value: Any) -> Any:
        items = _as_list(value)
        return items[:6] if isinstance(items, list) else items

class GuideFollowUpResponse(BaseModel):
    answer: GuideAnswer
    model: str = ""
    request_id: str = ""
    provider: str = "gemini"
    fallback_used: bool = False

__all__ = [
    "GuideAnswer",
    "GuideBody",
    "GuideDepth",
    "GuideDestination",
    "GuideFollowUpRequest",
    "GuideFollowUpResponse",
    "GuideGenerationRequest",
    "GuideInterest",
    "GuideItineraryContext",
    "GuidePlaceInput",
    "GuideResponse",
    "ItineraryStopContext",
    "NarrationSection",
    "PlaceOrigin",
]
