"""Adventure Mode: quest generation and photo-evidence validation (P8.1, P8.3).

The rules pinned here keep Adventure Mode honest:

* model output is coerced, never trusted: malformed quests are dropped, not invented,
* an unparseable photo verdict is ``uncertain``, never an accidental MATCH,
* unsupported categories, difficulties and validation types fall back to safe defaults,
* the photo path reuses the Travel Lens sanitiser and the vision-capable route.
"""

from __future__ import annotations

import io
import json

import pytest
from PIL import Image

from app.core.errors import ApiError, ErrorCode
from app.schemas.quest import QuestGenerationRequest
from app.services.ai.contract import (
    MultimodalGenerationResult,
    StructuredGenerationResult,
)
from app.services.ai.quest import QuestService
from app.services.geoapify.models import GeoPoint, VerifiedPlace

BASE64_PNG = (
    # 1x1 transparent PNG, decodable by Pillow.
    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmM"
    "IQAAAABJRU5ErkJggg=="
)

def _png_bytes() -> bytes:
    return __import__("base64").b64decode(BASE64_PNG)

class _Ai:
    """Minimal AiService double recording the requests it receives."""

    def __init__(self, *, structured: object = None, text: str = "") -> None:
        self._structured = structured if structured is not None else {"quests": []}
        self._text = text
        self.structured_requests: list[object] = []
        self.multimodal_requests: list[object] = []

    @property
    def model_name(self) -> str:
        return "quest-model"

    async def generate_structured(self, request):  # type: ignore[no-untyped-def]
        self.structured_requests.append(request)
        model = request.response_model
        payload = self._structured
        return StructuredGenerationResult(
            data=model.model_validate(payload) if isinstance(payload, dict) else payload,
            model="quest-model",
        )

    async def generate_multimodal(self, request):  # type: ignore[no-untyped-def]
        self.multimodal_requests.append(request)
        return MultimodalGenerationResult(text=self._text, model="quest-vision-model")

class _Geo:
    """Geoapify double: records searches and returns a fixed record."""

    def __init__(self, *, found: list[object] | None = None) -> None:
        self.available = True
        self._found = found
        self.searches: list[str] = []

    async def search_places(self, *, text: str, limit: int = 5, near=None, **_: object):
        self.searches.append(text)
        if self._found is not None:
            return self._found
        return [
            VerifiedPlace(
                place_id="geoapify:borobudur",
                name=text,
                formatted_address="Magelang",
                point=GeoPoint(latitude=-7.6079, longitude=110.2038),
                categories=["tourism.sights"],
                attribution="Geoapify",
            )
        ]


GOOD_QUESTS = {
    "quests": [
        {
            "id": "q1",
            "title": "Sunrise at the Temple",
            "description": "Watch the sun rise over the plain.",
            "category": "photography",
            "difficulty": "hard",
            "estimated_minutes": 45,
            "objectives": [
                {
                    "id": "q1_o1",
                    "description": "Photograph the temple at sunrise",
                    "validation_type": "photo_evidence",
                }
            ],
        }
    ]
}

# --------------------------------------------------------------- generation
@pytest.mark.asyncio
async def test_generated_quests_are_returned_with_deterministic_fields() -> None:
    ai = _Ai(structured=GOOD_QUESTS)
    service = QuestService(ai_service=ai)

    response = await service.generate_quests(QuestGenerationRequest())

    assert len(response.quests) == 1
    quest = response.quests[0]
    assert quest.id == "q1"
    assert quest.category == "photography"
    assert quest.difficulty == "hard"
    assert quest.objectives[0].validation_type == "photo_evidence"
    # No coordinate is ever present unless a provider record supplied it.
    assert quest.objectives[0].target_point is None
    assert quest.provider_destination is None

@pytest.mark.asyncio
async def test_unsupported_category_and_difficulty_fall_back_to_safe_defaults() -> None:
    payload = {
        "quests": [
            {
                "id": "q_bad",
                "title": "Skydiving off a cliff",
                "description": "Jump.",
                "category": "extreme_sports",
                "difficulty": "insane",
                "objectives": [
                    {"id": "o", "description": "Jump", "validation_type": "telepathy"}
                ],
            }
        ]
    }
    ai = _Ai(structured=payload)
    service = QuestService(ai_service=ai)

    response = await service.generate_quests(QuestGenerationRequest())

    quest = response.quests[0]
    assert quest.category == "exploration"
    assert quest.difficulty == "normal"
    # "telepathy" is unsupported, and an unverified check-in degrades to a self-report.
    assert quest.objectives[0].validation_type == "self_reported"

@pytest.mark.asyncio
async def test_quest_without_objectives_gets_a_safe_default_objective() -> None:
    payload = {"quests": [{"id": "q1", "title": "T", "description": "D", "objectives": []}]}
    ai = _Ai(structured=payload)
    service = QuestService(ai_service=ai)

    response = await service.generate_quests(QuestGenerationRequest())

    objectives = response.quests[0].objectives
    assert len(objectives) == 1
    # Nothing confirmed the place, so the default is a labelled self-report.
    assert objectives[0].validation_type == "self_reported"

@pytest.mark.asyncio
async def test_model_coordinates_are_discarded() -> None:
    """A coordinate the model wrote is never kept: only a provider record may supply one."""
    payload = {
        "quests": [
            {
                "id": "q1",
                "title": "T",
                "description": "D",
                "objectives": [
                    {
                        "id": "o1",
                        "description": "Check in",
                        "validation_type": "gps_check_in",
                        "target_place_name": "Some Monument",
                        "target_point": {"latitude": 1.0, "longitude": 2.0},
                    }
                ],
            }
        ]
    }
    service = QuestService(ai_service=_Ai(structured=payload))

    response = await service.generate_quests(QuestGenerationRequest())

    objective = response.quests[0].objectives[0]
    assert objective.target_point is None
    assert response.quests[0].provider_destination is None

@pytest.mark.asyncio
async def test_provider_place_resolves_the_objective_coordinate() -> None:
    """A resolved destination supplies the point, the name and provider attribution."""
    payload = {
        "quests": [
            {
                "id": "q1",
                "title": "T",
                "description": "D",
                "objectives": [
                    {
                        "id": "o1",
                        "description": "Check in",
                        "validation_type": "gps_check_in",
                        "target_place_name": "Borobudur",
                    }
                ],
            }
        ]
    }
    geo = _Geo()
    service = QuestService(ai_service=_Ai(structured=payload), geoapify=geo)

    response = await service.generate_quests(
        QuestGenerationRequest(
            location={"latitude": -7.6, "longitude": 110.2}  # type: ignore[arg-type]
        )
    )

    objective = response.quests[0].objectives[0]
    assert objective.validation_type == "gps_check_in"
    assert objective.target_point is not None
    assert objective.target_place_name == "Borobudur"
    assert response.quests[0].provider_destination is not None
    assert geo.searches == ["Borobudur"]

@pytest.mark.asyncio
async def test_unresolvable_destination_becomes_self_reported_with_a_warning() -> None:
    """A place the provider cannot find is disclosed, not silently GPS-verified."""
    payload = {
        "quests": [
            {
                "id": "q1",
                "title": "T",
                "description": "D",
                "objectives": [
                    {
                        "id": "o1",
                        "description": "Check in",
                        "validation_type": "gps_check_in",
                        "target_place_name": "Nowhere At All",
                    }
                ],
            }
        ]
    }
    service = QuestService(ai_service=_Ai(structured=payload), geoapify=_Geo(found=[]))

    response = await service.generate_quests(
        QuestGenerationRequest(
            location={"latitude": -7.6, "longitude": 110.2}  # type: ignore[arg-type]
        )
    )

    objective = response.quests[0].objectives[0]
    assert objective.validation_type == "self_reported"
    assert objective.target_point is None
    assert any("self-reported" in w for w in response.warnings)

@pytest.mark.asyncio
async def test_destination_lookups_are_bounded() -> None:
    """One generation never spends more than the configured number of provider calls."""
    payload = {
        "quests": [
            {
                "id": f"q{i}",
                "title": "T",
                "description": "D",
                "objectives": [
                    {
                        "id": "o1",
                        "description": "Check in",
                        "validation_type": "gps_check_in",
                        "target_place_name": f"Place {i}",
                    }
                ],
            }
            for i in range(5)
        ]
    }
    geo = _Geo()
    service = QuestService(ai_service=_Ai(structured=payload), geoapify=geo)

    await service.generate_quests(
        QuestGenerationRequest(
            location={"latitude": -7.6, "longitude": 110.2}  # type: ignore[arg-type]
        )
    )

    assert len(geo.searches) <= 5

@pytest.mark.asyncio
async def test_more_than_five_quests_are_truncated() -> None:
    payload = {
        "quests": [
            {"id": f"q{i}", "title": f"T{i}", "description": "D"} for i in range(9)
        ]
    }
    ai = _Ai(structured=payload)
    service = QuestService(ai_service=ai)

    response = await service.generate_quests(QuestGenerationRequest())

    assert len(response.quests) == 5

@pytest.mark.asyncio
async def test_empty_model_output_is_reported_honestly_not_filled_in() -> None:
    ai = _Ai(structured={"quests": []})
    service = QuestService(ai_service=ai)

    response = await service.generate_quests(QuestGenerationRequest())

    assert response.quests == []
    assert any("Nothing was invented" in w for w in response.warnings)

@pytest.mark.asyncio
async def test_shared_location_becomes_context_not_invented_coordinates() -> None:
    ai = _Ai(structured=GOOD_QUESTS)
    service = QuestService(ai_service=ai)

    await service.generate_quests(
        QuestGenerationRequest(
            location={"latitude": -7.6079, "longitude": 110.2038},  # type: ignore[arg-type]
            location_label="Borobudur",
        )
    )

    instruction = ai.structured_requests[0].system_instruction
    assert "110.20380" in instruction
    assert "Borobudur" in instruction

@pytest.mark.asyncio
async def test_without_location_the_assumption_is_disclosed() -> None:
    ai = _Ai(structured=GOOD_QUESTS)
    service = QuestService(ai_service=ai)

    response = await service.generate_quests(QuestGenerationRequest())

    assert any("No location was shared" in a for a in response.assumptions)

@pytest.mark.asyncio
async def test_itinerary_stops_are_sent_as_context() -> None:
    ai = _Ai(structured=GOOD_QUESTS)
    service = QuestService(ai_service=ai)

    await service.generate_quests(
        QuestGenerationRequest(active_itinerary_stops=["Borobudur", "Prambanan"])
    )

    instruction = ai.structured_requests[0].system_instruction
    assert "Borobudur" in instruction and "Prambanan" in instruction

@pytest.mark.asyncio
async def test_generation_failure_is_typed_and_never_fabricates() -> None:
    class _Broken(_Ai):
        async def generate_structured(self, request):  # type: ignore[no-untyped-def]
            raise RuntimeError("provider exploded")

    service = QuestService(ai_service=_Broken())

    with pytest.raises(ApiError) as exc:
        await service.generate_quests(QuestGenerationRequest())

    assert exc.value.code == ErrorCode.AI_PROVIDER_ERROR
    assert exc.value.retryable is True
    assert "fabricated" in str(exc.value).lower()

# ---------------------------------------------------------- photo validation
@pytest.mark.asyncio
@pytest.mark.parametrize("verdict", ["match", "no_match", "uncertain"])
async def test_photo_verdicts_pass_through(verdict: str) -> None:
    ai = _Ai(text=json.dumps({"result": verdict, "observations": ["a stupa"], "explanation": "ok"}))
    service = QuestService(ai_service=ai)

    response = await service.validate_photo(
        objective_description="Photograph a stupa",
        data=_png_bytes(),
        content_type="image/png",
    )

    assert response.result == verdict
    assert response.observations == ["a stupa"]

@pytest.mark.asyncio
async def test_unknown_verdict_becomes_uncertain_never_a_pass() -> None:
    ai = _Ai(text=json.dumps({"result": "probably_fine"}))
    service = QuestService(ai_service=ai)

    response = await service.validate_photo(
        objective_description="Photograph a stupa",
        data=_png_bytes(),
        content_type="image/png",
    )

    assert response.result == "uncertain"

@pytest.mark.asyncio
async def test_unparseable_validation_output_is_uncertain() -> None:
    ai = _Ai(text="I think it is a temple, probably.")
    service = QuestService(ai_service=ai)

    response = await service.validate_photo(
        objective_description="Photograph a stupa",
        data=_png_bytes(),
        content_type="image/png",
    )

    assert response.result == "uncertain"
    assert response.observations == []

@pytest.mark.asyncio
async def test_photo_uses_the_multimodal_vision_route() -> None:
    ai = _Ai(text=json.dumps({"result": "match"}))
    service = QuestService(ai_service=ai)

    await service.validate_photo(
        objective_description="Photograph a stupa",
        data=_png_bytes(),
        content_type="image/png",
    )

    assert len(ai.multimodal_requests) == 1
    # A text-only route would have no image; the sanitiser re-encoded it to JPEG/PNG.
    assert len(ai.multimodal_requests[0].images) == 1

@pytest.mark.asyncio
async def test_photo_is_rejected_before_any_upload_when_invalid() -> None:
    ai = _Ai(text=json.dumps({"result": "match"}))
    service = QuestService(ai_service=ai)

    with pytest.raises(ApiError) as exc:
        await service.validate_photo(
            objective_description="Photograph a stupa",
            data=b"",
            content_type="image/png",
        )

    assert exc.value.code == ErrorCode.INVALID_REQUEST
    assert ai.multimodal_requests == []

@pytest.mark.asyncio
async def test_photo_validation_discloses_its_limitation() -> None:
    ai = _Ai(text=json.dumps({"result": "match"}))
    service = QuestService(ai_service=ai)

    response = await service.validate_photo(
        objective_description="Photograph a stupa",
        data=_png_bytes(),
        content_type="image/png",
    )

    assert any("not cryptographic" in line for line in response.limitations)

@pytest.mark.asyncio
async def test_photo_validation_failure_is_typed() -> None:
    class _Broken(_Ai):
        async def generate_multimodal(self, request):  # type: ignore[no-untyped-def]
            raise RuntimeError("vision provider down")

    service = QuestService(ai_service=_Broken())

    with pytest.raises(ApiError) as exc:
        await service.validate_photo(
            objective_description="Photograph a stupa",
            data=_png_bytes(),
            content_type="image/png",
        )

    assert exc.value.code == ErrorCode.AI_PROVIDER_ERROR
    assert exc.value.retryable is True
