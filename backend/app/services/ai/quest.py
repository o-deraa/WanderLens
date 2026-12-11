"""
AI Quest generation and photo-evidence validation (P8.1, P8.3).

Reuses the existing provider router: structured generation for quests, and the
vision-capable multimodal call for photos, so a text-only model can never receive
an image. Model output is treated as untrusted and coerced, never trusted.
"""

from __future__ import annotations

import base64
import logging
import uuid
from typing import Annotated

from pydantic import BaseModel, Field, field_validator

from app.core.errors import ApiError, ErrorCode
from app.schemas.quest import (
    PhotoValidationResponse,
    QuestGenerationRequest,
    QuestGenerationResponse,
    QuestObjectiveSchema,
    QuestSchema,
)
from app.services.ai.contract import (
    ImageInput,
    MultimodalGenerationRequest,
    StructuredGenerationRequest,
)
from app.services.ai.prompts import (
    build_quest_instruction,
    build_quest_photo_validation_instruction,
)
from app.services.ai.tools.executor import sanitize_text
from app.services.vision.image import validate_upload

logger = logging.getLogger(__name__)

QUEST_LIMITATION = (
    "Quests are AI-generated travel challenges. Exercise personal safety, respect "
    "local regulations, and do not trespass or enter restricted areas."
)

PHOTO_VALIDATION_LIMITATION = (
    "Photo validation relies on AI visual analysis. It verifies visual appearance "
    "only and is not cryptographic, tamper-proof or GPS proof of presence."
)

_QUEST_FAILURE = (
    "Quests could not be generated. No quest content was fabricated."
)

_PHOTO_FAILURE = (
    "The photo could not be validated. No result was fabricated; try again."
)

_CATEGORIES = {
    "exploration",
    "photography",
    "culinary",
    "history",
    "culture",
    "nature",
}

_DIFFICULTIES = {"easy", "normal", "hard"}

_VALIDATION_TYPES = {"gps_check_in", "photo_evidence", "self_reported"}

#: Provider searches per request. Keeps one generation to five Geoapify credits.
_MAX_DESTINATION_LOOKUPS = 5

#: Candidates per search, so a same-named shop does not beat the actual landmark.
_DESTINATION_CANDIDATES = 3


class _GeneratedObjective(BaseModel):
    """Gemini/Groq-safe objective schema (no ``| None`` unions)."""

    id: Annotated[str, Field(min_length=1, max_length=100)] = "obj_1"
    description: Annotated[str, Field(min_length=1, max_length=500)]
    validation_type: str = "gps_check_in"
    target_place_name: str = ""


class _GeneratedQuest(BaseModel):
    """Gemini/Groq-safe quest schema (no ``| None`` unions or nested provider models)."""

    id: Annotated[str, Field(min_length=1, max_length=100)] = "quest_1"
    title: Annotated[str, Field(min_length=1, max_length=200)]
    description: Annotated[str, Field(min_length=1, max_length=1000)]
    category: str = "exploration"
    difficulty: str = "normal"
    objectives: list[_GeneratedObjective] = Field(default_factory=list)
    estimated_minutes: Annotated[int, Field(ge=1, le=480)] = 30


class _QuestListBody(BaseModel):
    """Structured response wrapper. Coerces model drift instead of rejecting the batch."""

    quests: list[_GeneratedQuest] = Field(default_factory=list, max_length=5)

    @field_validator("quests", mode="before")
    @classmethod
    def _coerce(cls, value: object) -> object:
        if isinstance(value, dict):
            value = value.get("quests", [])
        if not isinstance(value, list):
            return []
        normalised: list[dict[str, object]] = []
        for item in value[:5]:
            if not isinstance(item, dict):
                continue
            category = str(item.get("category", "exploration")).strip().lower()
            difficulty = str(item.get("difficulty", "normal")).strip().lower()
            normalised.append(
                {
                    "id": str(item.get("id") or "").strip()
                    or f"quest_{uuid.uuid4().hex[:8]}",
                    "title": sanitize_text(str(item.get("title") or "Travel Quest"), 200),
                    "description": sanitize_text(
                        str(item.get("description") or "Explore your surroundings."), 1000
                    ),
                    "category": category if category in _CATEGORIES else "exploration",
                    "difficulty": difficulty if difficulty in _DIFFICULTIES else "normal",
                    "estimated_minutes": _positive_int(item.get("estimated_minutes"), 30),
                    "objectives": _coerce_objectives(item.get("objectives")),
                }
            )
        return normalised


class _PhotoValidationBody(BaseModel):
    """Structured photo-validation response. Anything unrecognised becomes uncertain."""

    result: str = "uncertain"
    observations: list[str] = Field(default_factory=list, max_length=10)
    explanation: str | None = None

    @field_validator("result", mode="before")
    @classmethod
    def _coerce_result(cls, value: object) -> str:
        text = str(value or "").strip().lower()
        return text if text in {"match", "no_match", "uncertain"} else "uncertain"

    @field_validator("observations", mode="before")
    @classmethod
    def _coerce_observations(cls, value: object) -> object:
        if isinstance(value, str):
            return [sanitize_text(value, 200)]
        if isinstance(value, list):
            return [sanitize_text(str(v), 200) for v in value[:10]]
        return []


def _coerce_objectives(value: object) -> list[dict[str, object]]:
    """Coerce model-authored objectives; a bad field never costs the whole batch."""
    if not isinstance(value, list):
        return []
    objectives: list[dict[str, object]] = []
    for index, item in enumerate(value[:3], start=1):
        if not isinstance(item, dict):
            continue
        validation = str(item.get("validation_type", "gps_check_in")).strip().lower()
        objectives.append(
            {
                "id": str(item.get("id") or "").strip() or f"obj_{index}",
                "description": sanitize_text(
                    str(item.get("description") or "Complete this challenge"), 500
                ),
                "validation_type": (
                    validation if validation in _VALIDATION_TYPES else "gps_check_in"
                ),
                "target_place_name": str(item.get("target_place_name") or "").strip(),
            }
        )
    return objectives


def _positive_int(value: object, default: int) -> int:
    try:
        number = int(value)  # type: ignore[arg-type]
    except (TypeError, ValueError):
        return default
    return number if 0 < number <= 480 else default


class QuestService:
    """Generate quests and validate photo evidence for one objective."""

    def __init__(self, *, ai_service: object, geoapify: object | None = None) -> None:
        self._ai = ai_service
        self._geo = geoapify

    @property
    def model_name(self) -> str:
        return str(getattr(self._ai, "model_name", ""))

    async def generate_quests(
        self, request: QuestGenerationRequest
    ) -> QuestGenerationResponse:
        context_lines, assumptions = _context(request)

        body = await self._structured(
            instruction=build_quest_instruction(
                language=request.language,
                interests=request.interests,
                difficulty=request.difficulty,
                duration_minutes=request.available_duration_minutes,
                context_lines=context_lines,
            ),
            prompt=_generation_prompt(request),
        )

        quests, warnings = await self._attach_destinations(body.quests, request)
        if not quests:
            warnings.append(
                "The model returned no usable quests for this request. "
                "Nothing was invented to fill the gap."
            )

        return QuestGenerationResponse(
            quests=quests,
            assumptions=assumptions,
            warnings=warnings,
            limitations=[QUEST_LIMITATION],
            model=self.model_name,
            provider="",
            fallback_used=False,
        )

    async def validate_photo(
        self,
        *,
        objective_description: str,
        data: bytes,
        content_type: str | None,
    ) -> PhotoValidationResponse:
        # Same sanitiser as Travel Lens: re-encoding strips EXIF/GPS before any upload.
        sanitised, mime = validate_upload(data=data, content_type=content_type)

        body = await self._multimodal(
            instruction=build_quest_photo_validation_instruction(
                objective_description=objective_description
            ),
            prompt=(
                "Does this photograph satisfy the quest objective? "
                "Answer with one JSON object and nothing else, using keys: "
                "result, observations, explanation."
            ),
            data=sanitised,
            mime=mime,
        )

        return PhotoValidationResponse(
            result=body.result,  # type: ignore[arg-type]
            observations=body.observations,
            explanation=body.explanation,
            limitations=[PHOTO_VALIDATION_LIMITATION],
            model=self.model_name,
            provider="",
            fallback_used=False,
        )

    async def _attach_destinations(
        self, quests: list[_GeneratedQuest], request: QuestGenerationRequest
    ) -> tuple[list[QuestSchema], list[str]]:
        """Give every objective a real provider record, or downgrade it honestly.

        The model names a place; only Geoapify may say where it is. An objective whose
        place cannot be resolved keeps no coordinate and stops pretending to be a GPS
        check-in: it becomes self-reported, which is what it actually is.
        """
        warnings: list[str] = []
        geo = self._geo
        can_resolve = (
            geo is not None
            and getattr(geo, "available", False)
            and request.location is not None
        )
        resolved: dict[str, object | None] = {}
        lookups = 0
        unresolved = 0

        normalised: list[QuestSchema] = []
        for quest in quests:
            objectives: list[QuestObjectiveSchema] = []
            destination = None
            source = quest.objectives[:3] or [
                _GeneratedObjective(
                    id=f"{quest.id}_obj_1",
                    description="Visit the destination and complete the activity",
                    validation_type=(
                        "photo_evidence"
                        if quest.category == "photography"
                        else "gps_check_in"
                    ),
                )
            ]

            for objective in source:
                name = (objective.target_place_name or "").strip()
                point = None
                record = None
                if name and can_resolve:
                    if name not in resolved and lookups < _MAX_DESTINATION_LOOKUPS:
                        lookups += 1
                        resolved[name] = await self._lookup(name, request)
                    record = resolved.get(name)
                    if record is not None:
                        point = record.point  # type: ignore[attr-defined]
                        destination = destination or record

                validation = objective.validation_type
                if validation == "gps_check_in" and point is None:
                    # A check-in with nothing to check in at is not a check-in.
                    unresolved += 1
                    validation = "self_reported"

                objectives.append(
                    QuestObjectiveSchema(
                        id=objective.id,
                        description=objective.description,
                        validation_type=validation,  # type: ignore[arg-type]
                        target_point=point,
                        # Only a provider record may name the target.
                        target_place_name=(
                            getattr(record, "name", None) or None
                            if point is not None
                            else None
                        ),
                    )
                )

            normalised.append(
                QuestSchema(
                    id=quest.id,
                    title=quest.title,
                    description=quest.description,
                    category=quest.category,  # type: ignore[arg-type]
                    difficulty=quest.difficulty,  # type: ignore[arg-type]
                    estimated_minutes=quest.estimated_minutes,
                    objectives=objectives,
                    provider_destination=destination,  # type: ignore[arg-type]
                )
            )

        if unresolved:
            warnings.append(
                f"{unresolved} objective(s) could not be tied to a confirmed place, so "
                "they are marked self-reported instead of GPS check-ins."
            )
        if not can_resolve:
            warnings.append(
                "No place provider search area was available, so quests carry no map "
                "destination and cannot be GPS-checked."
            )
        return normalised, warnings

    async def _lookup(self, name: str, request: QuestGenerationRequest) -> object | None:
        """One provider search for a model-named place. Failures are not fatal.

        A few candidates are fetched because the top hit is often a different kind of
        place with a similar name; the best word overlap wins, ties keep the first.
        """
        try:
            found = await self._geo.search_places(  # type: ignore[attr-defined]
                text=name, limit=_DESTINATION_CANDIDATES, near=request.location
            )
        except Exception as exc:  # quota, provider error, timeout
            logger.info("quest destination %r not resolved: %s", name, exc)
            return None
        if not found:
            return None
        wanted = set(name.lower().split())
        return max(
            found,
            key=lambda place: len(wanted & set(str(place.name).lower().split())),
        )

    # --------------------------------------------------------------- internals
    async def _structured(self, *, instruction: str, prompt: str) -> _QuestListBody:
        """One structured call. Failures are typed; nothing is fabricated."""
        try:
            result = await self._ai.generate_structured(  # type: ignore[attr-defined]
                StructuredGenerationRequest(
                    prompt=prompt,
                    response_model=_QuestListBody,
                    system_instruction=instruction,
                    temperature=0.5,
                )
            )
        except ApiError:
            raise
        except Exception as exc:  # pragma: no cover - provider specific
            logger.info("quest generation failed: %s", exc)
            raise ApiError(
                503, ErrorCode.AI_PROVIDER_ERROR, _QUEST_FAILURE, retryable=True
            ) from exc

        data = getattr(result, "data", result)
        return data if isinstance(data, _QuestListBody) else _QuestListBody()

    async def _multimodal(
        self, *, instruction: str, prompt: str, data: bytes, mime: str
    ) -> _PhotoValidationBody:
        """One vision call. Routed by capability, so a text model never sees the image."""
        try:
            result = await self._ai.generate_multimodal(  # type: ignore[attr-defined]
                MultimodalGenerationRequest(
                    prompt=prompt,
                    images=[
                        ImageInput(
                            mime_type=mime,  # type: ignore[arg-type]
                            data_base64=base64.b64encode(data).decode("ascii"),
                        )
                    ],
                    system_instruction=instruction,
                    temperature=0.2,
                )
            )
        except ApiError:
            raise
        except Exception as exc:  # pragma: no cover - provider specific
            logger.info("quest photo validation failed: %s", exc)
            raise ApiError(
                503, ErrorCode.AI_PROVIDER_ERROR, _PHOTO_FAILURE, retryable=True
            ) from exc

        return _parse_validation(result.text)


def _context(
    request: QuestGenerationRequest,
) -> tuple[list[str], list[str]]:
    """Provider context lines plus the assumptions actually made."""
    lines: list[str] = []
    assumptions: list[str] = []

    if request.location is not None:
        label = sanitize_text(request.location_label or "shared location", 200)
        lines.append(
            f"Search area centre: {request.location.latitude:.5f}, "
            f"{request.location.longitude:.5f} ({label})"
        )
    else:
        assumptions.append(
            "No location was shared, so the quests are general rather than place-specific."
        )

    if request.active_itinerary_stops:
        stops = ", ".join(sanitize_text(s, 100) for s in request.active_itinerary_stops[:10])
        lines.append(f"Active trip stops: {stops}")

    return lines, assumptions


def _generation_prompt(request: QuestGenerationRequest) -> str:
    parts = ["Design 3 to 5 travel quests that are safe, public and non-disruptive."]
    if request.available_duration_minutes:
        parts.append(f"Keep each quest within about {request.available_duration_minutes} minutes.")
    if request.interests:
        parts.append(
            "Focus on: "
            + ", ".join(sanitize_text(i, 30) for i in request.interests[:5])
            + "."
        )
    if request.active_itinerary_stops:
        parts.append("The user already has a trip; quests may reference those stops.")
    return " ".join(parts)



def _parse_validation(text: str) -> _PhotoValidationBody:
    """Parse the vision model's JSON. Unparseable output is `uncertain`, never a pass."""
    try:
        import json

        cleaned = text.strip()
        if cleaned.startswith("```"):
            cleaned = cleaned.strip("`")
            cleaned = cleaned.split("\n", 1)[-1] if "\n" in cleaned else cleaned
        return _PhotoValidationBody.model_validate(json.loads(cleaned))
    except Exception as err:  # noqa: BLE001 - malformed model output is expected
        logger.info("unparseable photo validation output: %s", err)
        return _PhotoValidationBody(
            result="uncertain",
            observations=[],
            explanation="The validator responded in an unexpected format.",
        )
