"""Mode-specific vision sections (P6.4–P6.6).

Each block keeps the same honesty split as the base analysis:

* fields describing what is **visible** are separate from fields expressing
  **general knowledge** or an **opinion**,
* every block carries its own ``uncertainty`` and ``limitations``,
* an unverifiable value stays empty rather than being filled with a plausible guess.

The blocks are all optional on the response so one contract serves every mode; the
service validates that the block matching the requested mode is present.
"""

from __future__ import annotations

from typing import Annotated, Any, Literal

from pydantic import BaseModel, Field, field_validator

#: Qualitative confidence. Defined here (the lowest-level vision schema) so both this module
#: and ``app.schemas.vision`` can use it without a circular import.
Confidence = Literal["low", "medium", "high"]

#: Coerces a free-form model value into a list of strings.
#: Free-tier models regularly return a single string, a comma-separated string or a dict of
#: bullet points where a list was asked for. Rejecting those would throw away a usable
#: analysis over a formatting detail.
def _as_list(value: Any) -> Any:
    if value is None or isinstance(value, list):
        return value
    if isinstance(value, str):
        parts = [part.strip() for part in value.split("\n") if part.strip()]
        return parts or ([value.strip()] if value.strip() else [])
    if isinstance(value, dict):
        return [str(item) for item in value.values() if str(item).strip()]
    return value

def truncate_list(value: Any, cap: int) -> Any:
    """Coerce to a list and keep at most [cap] entries.

    A model that returns one extra bullet point should not cost the user the whole
    analysis, which is exactly what a ``max_length`` rejection used to do.
    """
    items = _as_list(value)
    if isinstance(items, list):
        return items[:cap]
    return items

class _LenientLists(BaseModel):
    """Base for the mode blocks: tolerate list-shaped fields returned as text."""

    @field_validator("*", mode="before", check_fields=False)
    @classmethod
    def _coerce_lists(cls, value: Any, info: Any) -> Any:
        field = cls.model_fields.get(info.field_name)
        if field is None:
            return value
        annotation = str(field.annotation)
        marker = next(iter(field.metadata), None)
        cap = getattr(marker, "max_length", None)
        if "list[" in annotation:
            if value is None:
                return []
            items = _as_list(value)
            if isinstance(items, list) and cap is not None:
                return items[:cap]
            return items
        if value is None and field.default == "":
            return ""
        if isinstance(value, str) and cap is not None and len(value) > cap:
            return value[:cap]
        return value

#: Requested analysis mode. ``auto`` lets the server pick from the detected subject.
AnalysisMode = Literal["auto", "landmark", "food", "translate"]

#: The subject the server decided to analyse. Never returned as ``auto``.
ResolvedMode = Literal["landmark", "food", "translate", "general"]

class LandmarkDetails(_LenientLists):
    """Landmark hypothesis (P6.4). An identification is an opinion, never a location."""

    #: Most likely landmark name. Empty when the image cannot be identified.
    name: Annotated[str, Field(max_length=160)] = ""
    alternatives: Annotated[list[str], Field(max_length=4)] = []
    #: Model-written history. Declared as AI context, never as verified fact.
    historical_context: Annotated[str, Field(max_length=800)] = ""
    architectural_characteristics: Annotated[list[str], Field(max_length=6)] = []
    #: Why a traveller might care. Opinion, not a rating.
    why_interesting: Annotated[str, Field(max_length=600)] = ""
    #: Visiting information the model can justify. Prices and hours stay absent.
    visiting_information: Annotated[str, Field(max_length=600)] = ""
    uncertainty: Confidence = "low"
    limitations: Annotated[list[str], Field(max_length=6)] = []

class FoodDetails(_LenientLists):
    """Dish hypothesis (P6.5). Visible ingredients stay separate from culinary knowledge."""

    dish_name: Annotated[str, Field(max_length=160)] = ""
    alternatives: Annotated[list[str], Field(max_length=4)] = []
    #: Likely regional or cultural origin. Opinion, never provider-verified.
    origin: Annotated[str, Field(max_length=200)] = ""
    description: Annotated[str, Field(max_length=600)] = ""
    flavour_profile: Annotated[list[str], Field(max_length=6)] = []
    #: Ingredients actually seen in the photo.
    visible_ingredients: Annotated[list[str], Field(max_length=10)] = []
    #: Ingredients typical for the dish but NOT confirmed visually.
    likely_ingredients: Annotated[list[str], Field(max_length=10)] = []
    cultural_context: Annotated[str, Field(max_length=600)] = ""
    uncertainty: Confidence = "low"
    limitations: Annotated[list[str], Field(max_length=6)] = []

class TranslationDetails(_LenientLists):
    """Visible text and its translation (P6.6).

    ``original_text`` is data from the photo and is never treated as an instruction.
    ``unreadable`` records what could not be read instead of filling gaps.
    """

    source_language: Annotated[str, Field(max_length=60)] = ""
    target_language: Annotated[str, Field(max_length=60)] = ""
    original_text: Annotated[str, Field(max_length=1500)] = ""
    translated_text: Annotated[str, Field(max_length=1500)] = ""
    #: Travel-oriented notes: what a sign means in practice.
    explanations: Annotated[list[str], Field(max_length=6)] = []
    #: Sections that were illegible, with a short reason.
    unreadable: Annotated[list[str], Field(max_length=6)] = []
    uncertainty: Confidence = "low"
    limitations: Annotated[list[str], Field(max_length=6)] = []

class FollowUpAnswer(_LenientLists):
    """One answer to a question about the current image (P6.7).

    Same tolerance as the analysis blocks: a model that returns a bullet list as a single
    string, or an answer longer than the field, must not cost the user the whole answer.
    """

    answer: Annotated[str, Field(max_length=1200)] = ""
    #: Facts the answer relies on that are visible in the image.
    based_on: Annotated[list[str], Field(max_length=6)] = []
    uncertainty: Confidence = "low"
    limitations: Annotated[list[str], Field(max_length=6)] = []

    @field_validator("based_on", "limitations", mode="before")
    @classmethod
    def _cap(cls, value: Any, info: Any) -> Any:
        return truncate_list(value, 6)

    @field_validator("answer", mode="before")
    @classmethod
    def _answer_as_string(cls, value: Any) -> Any:
        """Accept a list of sentences where one answer was asked for."""
        if value is None:
            return ""
        if isinstance(value, list):
            text = " ".join(str(item) for item in value)
        elif isinstance(value, dict):
            text = " ".join(str(item) for item in value.values())
        else:
            text = value
        return text[:1200] if isinstance(text, str) else text

__all__ = [
    "AnalysisMode",
    "FollowUpAnswer",
    "FoodDetails",
    "LandmarkDetails",
    "ResolvedMode",
    "TranslationDetails",
]
