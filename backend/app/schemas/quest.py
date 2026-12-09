"""
Schemas for Quest generation and Photo Evidence validation (P8.1, P8.3).
"""

from typing import Annotated, Literal
from pydantic import BaseModel, Field

from app.schemas.grounded import GeoPoint
from app.services.geoapify.models import VerifiedPlace

QuestCategoryType = Literal[
    "exploration",
    "photography",
    "culinary",
    "history",
    "culture",
    "nature",
]

QuestDifficultyType = Literal["easy", "normal", "hard"]

ValidationType = Literal["gps_check_in", "photo_evidence", "self_reported"]

PhotoValidationResultType = Literal["match", "no_match", "uncertain"]


class QuestObjectiveSchema(BaseModel):
    id: Annotated[str, Field(min_length=1, max_length=100)]
    description: Annotated[str, Field(min_length=1, max_length=500)]
    validation_type: ValidationType = "gps_check_in"
    target_place_name: str | None = None
    target_point: GeoPoint | None = None


class QuestSchema(BaseModel):
    id: Annotated[str, Field(min_length=1, max_length=100)]
    title: Annotated[str, Field(min_length=1, max_length=200)]
    description: Annotated[str, Field(min_length=1, max_length=1000)]
    category: QuestCategoryType = "exploration"
    difficulty: QuestDifficultyType = "normal"
    objectives: list[QuestObjectiveSchema] = Field(default_factory=list)
    # `ge=1`, not `gt=0`: Gemini rejects the `exclusiveMinimum` that `gt` emits in a
    # response schema, which failed every generation. The range is identical.
    estimated_minutes: Annotated[int, Field(ge=1, le=480)] = 30
    provider_destination: VerifiedPlace | None = None


class QuestGenerationRequest(BaseModel):
    location: GeoPoint | None = None
    location_label: Annotated[str, Field(max_length=200)] | None = None
    interests: list[str] = Field(default_factory=list, max_length=10)
    difficulty: QuestDifficultyType | None = None
    available_duration_minutes: Annotated[int, Field(gt=0, le=480)] | None = None
    active_itinerary_stops: list[str] = Field(default_factory=list, max_length=10)
    language: Annotated[str, Field(max_length=20)] | None = "English"


class QuestGenerationResponse(BaseModel):
    quests: list[QuestSchema] = Field(default_factory=list, max_length=5)
    assumptions: list[str] = Field(default_factory=list)
    warnings: list[str] = Field(default_factory=list)
    limitations: list[str] = Field(default_factory=list)
    model: str
    provider: str
    fallback_used: bool = False


class PhotoValidationResponse(BaseModel):
    result: PhotoValidationResultType = "uncertain"
    observations: list[str] = Field(default_factory=list)
    explanation: str | None = None
    limitations: list[str] = Field(default_factory=list)
    model: str
    provider: str
    fallback_used: bool = False
