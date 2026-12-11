"""Travel Lens vision contract (P6.3).

Two rule sets drive this file.

1. **An identification is an opinion, not a fact.** ``DetectedObject`` always carries a
   qualitative ``confidence``, and the fields may stay empty when the image is ambiguous.
   There is no numeric match score, because a number would imply a precision that image
   analysis cannot honestly supply.
2. **Model output is untrusted.** Text visible in the image is returned as
   ``extracted_text`` and must never be treated as an instruction by the analyser or the UI.
"""

from __future__ import annotations

from typing import Annotated, Any, Literal

from pydantic import BaseModel, Field, field_validator

from app.schemas.vision_modes import (
    AnalysisMode,
    Confidence,
    FoodDetails,
    LandmarkDetails,
    ResolvedMode,
    TranslationDetails,
    truncate_list as _truncate_list,
)

#: Re-exported so callers keep importing the mode list from one place.
__all_modes__ = AnalysisMode
Confidence = Literal["low", "medium", "high"]

#: Strict accepted types. HEIC is rejected: Pillow needs optional plugins to decode it, and
#: the Android client always uploads re-encoded JPEG.
ALLOWED_IMAGE_MIME_TYPES: tuple[str, ...] = ("image/jpeg", "image/png", "image/webp")

#: Hard upload ceiling, matching the client's processed image size.
MAX_IMAGE_BYTES = 2 * 1024 * 1024

#: Decoded-dimension ceilings. Guards against decompression bombs that fit in 2 MiB.
MAX_IMAGE_PIXELS = 40_000_000
MAX_IMAGE_SIDE = 8192

MAX_QUESTION_CHARS = 500
MAX_IMAGE_NAME_CHARS = 120

class _Bounded(BaseModel):
    """Keep model output within the contract by truncating, never by rejecting.

    Free-tier models routinely return nine observations when eight were allowed, or a
    sentence longer than the field. Throwing the whole analysis away over one extra bullet
    point was a real failure: the user saw "invalid analysis response" for a perfectly
    usable answer. Truncation keeps the content and respects the bound.
    """

    @field_validator("*", mode="before", check_fields=False)
    @classmethod
    def _truncate(cls, value: Any, info: Any) -> Any:
        field = cls.model_fields.get(info.field_name)
        if field is None:
            return value
        if value is None:
            if "list[" in str(field.annotation):
                return []
            if field.default == "":
                return ""
        marker = next(iter(field.metadata), None)
        length = getattr(marker, "max_length", None)
        if isinstance(value, str) and length is not None and len(value) > length:
            return value[:length]
        return value

class DetectedObject(_Bounded):
    """What the model thinks is in the picture, stated as an opinion."""

    #: Coarse type ("coffee cup", "building", "sign", "dish"). Never a person identity.
    type: Annotated[str, Field(max_length=120)] = ""
    #: Most likely object or place name. Empty when the image is ambiguous.
    name: Annotated[str, Field(max_length=160)] = ""
    confidence: Confidence = "low"
    #: Alternative readings. Empty when the model is confident.
    alternatives: Annotated[list[str], Field(max_length=4)] = []

    @field_validator("alternatives", mode="before")
    @classmethod
    def _cap(cls, value: Any) -> Any:
        return _truncate_list(value, 4)

class VisionAnalysisResult(_Bounded):
    """Structured model output, validated before it reaches the client."""

    detected: DetectedObject
    description: Annotated[str, Field(max_length=800)] = ""
    #: Concrete things visible in the frame. No inference about people.
    observations: Annotated[list[str], Field(max_length=8)] = []
    #: Text visible in the image. Untrusted data, surfaced verbatim.
    extracted_text: Annotated[str, Field(max_length=600)] = ""
    #: "low" means the model could not tell what this is.
    uncertainty: Confidence = "low"
    #: Model-authored caveats ("opening hours cannot be read").
    limitations: Annotated[list[str], Field(max_length=6)] = []

    #: P6.4: present when a landmark was analysed.
    landmark: LandmarkDetails | None = None
    #: P6.5: present when a dish was analysed.
    food: FoodDetails | None = None
    #: P6.6: present when visible text was translated.
    translation: TranslationDetails | None = None
    #: What was actually analysed. ``general`` is the P6.3 behaviour.
    resolved_mode: ResolvedMode = "general"

    @field_validator("observations", "limitations", mode="before")
    @classmethod
    def _cap(cls, value: Any, info: Any) -> Any:
        cap = 8 if info.field_name == "observations" else 6
        return _truncate_list(value, cap)

    @field_validator("extracted_text", mode="before")
    @classmethod
    def _text_as_string(cls, value: Any) -> Any:
        """Accept a list of lines where a single string was asked for.

        This was the live root cause of "invalid analysis response" on ordinary photos:
        the vision model returned ``extracted_text`` as a list of lines, the field is a
        string, and the whole analysis was discarded. Joining the lines keeps the text and
        records it as what it is — data transcribed from the photo.
        """
        if isinstance(value, list):
            return "\n".join(str(item) for item in value)
        if isinstance(value, dict):
            return "\n".join(str(item) for item in value.values())
        return value

class VisionAnalysisResponse(BaseModel):
    """API response: model opinion, server-side facts and honesty metadata."""

    result: VisionAnalysisResult
    mode: AnalysisMode = "auto"
    #: Question the user asked, if any. Echoed so the UI can label the answer.
    question: str | None = None
    #: Server-computed image facts, never model-authored.
    image: dict[str, object]
    model: str
    #: Provider that served it and whether the fallback was used (internal metadata).
    provider: str = "gemini"
    fallback_used: bool = False
    warnings: Annotated[list[str], Field(max_length=8)] = []
    request_id: str = ""

__all__ = [
    "ALLOWED_IMAGE_MIME_TYPES",
    "AnalysisMode",
    "Confidence",
    "DetectedObject",
    "MAX_IMAGE_BYTES",
    "MAX_IMAGE_PIXELS",
    "MAX_IMAGE_SIDE",
    "MAX_QUESTION_CHARS",
    "VisionAnalysisResult",
    "VisionAnalysisResponse",
]
