"""Reusable structured-output models and their HTTP contracts.

These models are the server-side schemas Gemini must answer with. Later phases
(P5 itinerary, P7 guide, P8 quests) add models here and reuse
``AiService.generate_structured`` -- no new provider code is required.
"""

from __future__ import annotations

from typing import Annotated

from pydantic import BaseModel, Field

from app.schemas.ai import TokenUsageResponse

#: Registry of models a client may request by name. Clients never send raw JSON
#: Schema, so arbitrary schemas cannot reach the provider.
STRUCTURED_SCHEMAS: dict[str, type[BaseModel]] = {}


class LandmarkSummary(BaseModel):
    """Reference structured output: a single place summary."""

    name: Annotated[str, Field(min_length=1, max_length=120)]
    city: Annotated[str, Field(max_length=120)] = ""
    summary: Annotated[str, Field(min_length=1, max_length=600)]
    best_time_to_visit: Annotated[str, Field(max_length=200)] = ""
    practical_tips: Annotated[list[str], Field(max_length=5)] = []


class TravelTipList(BaseModel):
    """Reference structured output: a short list of travel tips."""

    topic: Annotated[str, Field(min_length=1, max_length=120)]
    tips: Annotated[list[str], Field(min_length=1, max_length=8)]
    caution: Annotated[str, Field(max_length=400)] = ""


STRUCTURED_SCHEMAS["landmark_summary"] = LandmarkSummary
STRUCTURED_SCHEMAS["travel_tips"] = TravelTipList


class StructuredGenerationApiRequest(BaseModel):
    prompt: Annotated[str, Field(min_length=1, max_length=4000)]
    schema_name: Annotated[
        str, Field(description="Registered schema, e.g. landmark_summary")
    ]
    system_instruction: Annotated[str, Field(default="", max_length=2000)]
    temperature: Annotated[float, Field(default=0.3, ge=0.0, le=2.0)]

    model_config = {"extra": "forbid"}


class StructuredGenerationApiResponse(BaseModel):
    data: dict[str, object]
    schema_name: str
    model: str
    usage: TokenUsageResponse | None = None
    finish_reason: str | None = None
    request_id: str
    #: Which provider actually served this request, and whether it was the fallback.
    provider: str = "gemini"
    fallback_used: bool = False


__all__ = [
    "STRUCTURED_SCHEMAS",
    "LandmarkSummary",
    "StructuredGenerationApiRequest",
    "StructuredGenerationApiResponse",
    "TokenUsageResponse",
    "TravelTipList",
]

