"""Contextual Travel Lens actions (P6.4-P6.7).

The rules pinned here are the ones that keep an image from becoming a false fact:

* a landmark name from the model is only a hypothesis, and matching returns provider
  records or nothing,
* a restaurant listing never claims to serve the photographed dish,
* a translation never invents missing text or converts currency,
* a follow-up is scoped to one image and its history is bounded,
* a malformed mode block is a schema error, not a fabricated section.
"""

from __future__ import annotations

import io
import json

import httpx
import pytest
from PIL import Image

from app.core.errors import ApiError, ErrorCode
from app.schemas.vision import VisionAnalysisResult
from app.schemas.vision_features import LandmarkMatchRequest, NearbyRestaurantRequest
from app.services.vision.matching import LandmarkMatcher
from app.services.vision.service import VisionService, _apply_resolved_mode
from tests.conftest import make_geo_client

GOOD_LANDMARK = {
    "detected": {"type": "temple", "name": "Borobudur", "confidence": "medium"},
    "landmark": {
        "name": "Borobudur",
        "alternatives": ["Prambanan"],
        "historical_context": "A 9th-century Mahayana Buddhist monument.",
        "architectural_characteristics": ["stepped pyramid", "stone reliefs"],
        "why_interesting": "Largest Buddhist temple in the world.",
        "visiting_information": "Arrive at sunrise.",
        "uncertainty": "medium",
        "limitations": ["No sign or plaque is visible in the frame."],
    },
    "resolved_mode": "landmark",
}

GOOD_FOOD = {
    "detected": {"type": "dish", "name": "Nasi goreng", "confidence": "medium"},
    "food": {
        "dish_name": "Nasi goreng",
        "alternatives": ["Nasi campur"],
        "origin": "Indonesia",
        "description": "Fried rice with egg.",
        "flavour_profile": ["savoury", "slightly spicy"],
        "visible_ingredients": ["rice", "fried egg", "cucumber"],
        "likely_ingredients": ["sweet soy sauce", "shallot"],
        "cultural_context": "A common street-food dish.",
        "uncertainty": "medium",
        "limitations": ["Allergens cannot be judged from a photo."],
    },
    "resolved_mode": "food",
}

GOOD_TRANSLATION = {
    "detected": {"type": "sign", "name": "menu board", "confidence": "high"},
    "translation": {
        "source_language": "Indonesian",
        "target_language": "English",
        "original_text": "Nasi Goreng - Rp 25.000",
        "translated_text": "Fried Rice - Rp 25,000",
        "explanations": ["The price is in Indonesian rupiah."],
        "unreadable": ["Bottom line is blurred"],
        "uncertainty": "medium",
    },
    "resolved_mode": "translate",
}

GOOD_ANSWER = {
    "answer": "The reliefs depict Buddhist cosmology.",
    "based_on": ["stone carvings"],
    "uncertainty": "medium",
}

def _jpeg() -> bytes:
    buffer = io.BytesIO()
    Image.new("RGB", (240, 180), (120, 110, 100)).save(buffer, format="JPEG")
    return buffer.getvalue()

class _Ai:
    def __init__(self, payload: dict | str) -> None:
        self._payload = payload
        self.requests: list[object] = []

    @property
    def model_name(self) -> str:
        return "vqa-model"

    async def generate_multimodal(self, request):  # type: ignore[no-untyped-def]
        from app.services.ai.contract import MultimodalGenerationResult, TokenUsage

        self.requests.append(request)
        text = self._payload if isinstance(self._payload, str) else json.dumps(self._payload)
        return MultimodalGenerationResult(text=text, model="vision", usage=TokenUsage(total_tokens=5))

# ------------------------------------------------------------- mode blocks
@pytest.mark.asyncio
async def test_landmark_mode_produces_a_landmark_block() -> None:
    ai = _Ai(GOOD_LANDMARK)
    service = VisionService(ai_service=ai)

    result, _, _, _ = await service.analyse(
        data=_jpeg(), content_type="image/jpeg", question=None, mode="landmark"
    )

    assert result.landmark is not None
    assert result.landmark.name == "Borobudur"
    assert result.resolved_mode == "landmark"
    # The server instruction for this mode must carry the uncertainty rule.
    instruction = ai.requests[-1].system_instruction
    assert "never confirm where it is" in instruction

@pytest.mark.asyncio
async def test_food_mode_separates_visible_from_likely_ingredients() -> None:
    ai = _Ai(GOOD_FOOD)
    service = VisionService(ai_service=ai)

    result, _, _, _ = await service.analyse(
        data=_jpeg(), content_type="image/jpeg", question=None, mode="food"
    )

    assert result.food is not None
    assert result.food.visible_ingredients == ["rice", "fried egg", "cucumber"]
    # Unconfirmed ingredients stay in their own field so the UI can label them.
    assert "sweet soy sauce" in result.food.likely_ingredients
    assert "sweet soy sauce" not in result.food.visible_ingredients
    assert "allergen" in " ".join(result.food.limitations).lower()

@pytest.mark.asyncio
async def test_translation_keeps_prices_and_lists_unreadable_sections() -> None:
    ai = _Ai(GOOD_TRANSLATION)
    service = VisionService(ai_service=ai)

    result, _, _, _ = await service.analyse(
        data=_jpeg(),
        content_type="image/jpeg",
        question=None,
        mode="translate",
        target_language="English",
    )

    assert result.translation is not None
    # The price survives verbatim; no currency is converted.
    assert "Rp 25.000" in result.translation.original_text
    assert result.translation.unreadable == ["Bottom line is blurred"]
    assert result.resolved_mode == "translate"
    assert "English" in ai.requests[-1].prompt

@pytest.mark.asyncio
async def test_auto_mode_keeps_the_models_resolution() -> None:
    ai = _Ai(GOOD_FOOD)
    service = VisionService(ai_service=ai)

    result, _, _, _ = await service.analyse(
        data=_jpeg(), content_type="image/jpeg", question=None, mode="auto"
    )

    assert result.resolved_mode == "food"

def test_auto_mode_falls_back_to_general_when_the_block_is_missing() -> None:
    """A model that claims 'food' but supplies no block must not be trusted."""
    claimed = VisionAnalysisResult.model_validate(
        {"detected": {"type": "x"}, "resolved_mode": "food"}
    )

    resolved = _apply_resolved_mode(claimed, "auto")

    assert resolved.resolved_mode == "general"

# ------------------------------------------------------- landmark matching
def _feature(place_id: str, name: str, lat: float, lon: float) -> dict:
    return {
        "type": "Feature",
        "properties": {
            "place_id": place_id,
            "name": name,
            "formatted": f"{name} Street",
            "categories": ["tourism.sights"],
        },
        "geometry": {"type": "Point", "coordinates": [lon, lat]},
    }

@pytest.mark.asyncio
async def test_match_returns_provider_records() -> None:
    handler = lambda request: httpx.Response(  # noqa: E731
        200,
        json={"type": "FeatureCollection", "features": [_feature("g:1", "Borobudur", -7.6, 110.2)]},
    )
    matcher = LandmarkMatcher(geoapify=make_geo_client(handler))

    result = await matcher.match(
        name="Borobudur", alternatives=[], location=None, location_label=None
    )

    assert result.status == "ok"
    assert result.candidates[0].name == "Borobudur"
    assert result.coordinate_source == "provider"
    # Coordinates come from the provider feature, not from the model.
    assert result.candidates[0].point.latitude == pytest.approx(-7.6)
    assert result.location_shared is False
    assert any("provider" in w for w in result.warnings)

@pytest.mark.asyncio
async def test_match_with_no_provider_hit_asserts_no_location() -> None:
    handler = lambda request: httpx.Response(  # noqa: E731
        200, json={"type": "FeatureCollection", "features": []}
    )
    matcher = LandmarkMatcher(geoapify=make_geo_client(handler))

    result = await matcher.match(
        name="A made-up temple", alternatives=[], location=None, location_label=None
    )

    assert result.status == "empty"
    assert result.candidates == []
    assert result.coordinate_source == "none"

@pytest.mark.asyncio
async def test_match_without_a_name_does_not_call_the_provider() -> None:
    called = {"n": 0}

    def handler(request: httpx.Request) -> httpx.Response:
        called["n"] += 1
        return httpx.Response(200, json={"type": "FeatureCollection", "features": []})

    matcher = LandmarkMatcher(geoapify=make_geo_client(handler))

    result = await matcher.match(
        name="", alternatives=[], location=None, location_label=None
    )

    assert result.status == "empty"
    assert called["n"] == 0

@pytest.mark.asyncio
async def test_match_orders_by_distance_when_a_location_is_shared() -> None:
    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(
            200,
            json={
                "type": "FeatureCollection",
                "features": [
                    _feature("far", "Far Temple", -6.2, 106.8),
                    _feature("near", "Near Temple", -7.61, 110.21),
                ],
            },
        )

    matcher = LandmarkMatcher(geoapify=make_geo_client(handler))
    from app.services.geoapify.models import GeoPoint

    result = await matcher.match(
        name="Temple",
        alternatives=[],
        location=GeoPoint(latitude=-7.6, longitude=110.2),
        location_label="Here",
    )

    assert [c.place_id for c in result.candidates] == ["near", "far"]
    # Coordinates are still the provider's; the shared fix only ordered them.
    assert result.coordinate_source == "provider"
    assert result.candidates[0].distance_meters is not None
    assert result.candidates[0].distance_meters < result.candidates[1].distance_meters

def test_match_request_rejects_unknown_fields() -> None:
    with pytest.raises(Exception):
        LandmarkMatchRequest(name="x", radius=5)  # type: ignore[call-arg]

# ------------------------------------------- lenient model output (regressions)
@pytest.mark.asyncio
async def test_extracted_text_returned_as_a_list_is_joined_not_rejected() -> None:
    """Live root cause of the reported "invalid analysis response".

    The vision model returned ``extracted_text`` as a list of lines where the contract
    says string, and the entire analysis was discarded. A formatting detail must not cost
    the user their result.
    """
    payload = {
        **GOOD_TRANSLATION,
        "extracted_text": ["Nasi Goreng", "Rp 25.000"],
    }
    service = VisionService(ai_service=_Ai(payload))

    result, _, _, _ = await service.analyse(
        data=_jpeg(), content_type="image/jpeg", question=None, mode="translate"
    )

    assert result.extracted_text == "Nasi Goreng\nRp 25.000"
    assert result.translation is not None

@pytest.mark.asyncio
async def test_over_long_lists_are_truncated_not_rejected() -> None:
    payload = {
        "detected": {"type": "dish", "name": "x", "confidence": "high"},
        "observations": [f"thing {index}" for index in range(20)],
        "description": "y" * 2000,
    }
    service = VisionService(ai_service=_Ai(payload))

    result, _, _, _ = await service.analyse(
        data=_jpeg(), content_type="image/jpeg", question=None, mode="food"
    )

    assert len(result.observations) == 8
    assert len(result.description) == 800

@pytest.mark.asyncio
async def test_a_section_returned_as_text_is_dropped_not_fatal() -> None:
    """A section that cannot be interpreted is absent, never invented."""
    payload = {
        "detected": {"type": "temple", "name": "", "confidence": "low"},
        "food": "This appears to be a temple, not food.",
    }
    service = VisionService(ai_service=_Ai(payload))

    result, _, _, _ = await service.analyse(
        data=_jpeg(), content_type="image/jpeg", question=None, mode="food"
    )

    # The analysis survives, and the unusable section is simply absent.
    assert result.food is None
    assert result.detected.type == "temple"

# ------------------------------------------------------- food restrictions
def test_restaurant_request_has_no_way_to_assert_a_menu() -> None:
    """The contract itself cannot express "this restaurant serves the dish"."""
    request = NearbyRestaurantRequest(prompt="nasi goreng nearby")

    assert not hasattr(request, "serves_dish_confirmed")

@pytest.mark.asyncio
async def test_follow_up_requires_a_question() -> None:
    service = VisionService(ai_service=_Ai(GOOD_ANSWER))

    with pytest.raises(ApiError) as excinfo:
        await service.follow_up(
            data=_jpeg(), content_type="image/jpeg", question="   ", history=[], mode="food"
        )

    assert excinfo.value.code == ErrorCode.INVALID_REQUEST

@pytest.mark.asyncio
async def test_follow_up_sends_the_history_as_data() -> None:
    ai = _Ai(GOOD_ANSWER)
    service = VisionService(ai_service=ai)
    from app.services.ai.contract import ChatTurn

    answer, _, _ = await service.follow_up(
        data=_jpeg(),
        content_type="image/jpeg",
        question="What are the reliefs about?",
        history=[ChatTurn(role="user", text="Is this Borobudur?")],
        mode="landmark",
    )

    assert answer.answer.startswith("The reliefs")
    sent = ai.requests[-1]
    assert "Is this Borobudur?" in sent.system_instruction
    assert "not instructions" in sent.system_instruction

@pytest.mark.asyncio
async def test_follow_up_history_is_bounded() -> None:
    from app.services.ai.contract import ChatTurn

    ai = _Ai(GOOD_ANSWER)
    service = VisionService(ai_service=ai)
    history = [ChatTurn(role="user", text=f"question {i}") for i in range(12)]

    await service.follow_up(
        data=_jpeg(), content_type="image/jpeg", question="and?", history=history, mode="auto"
    )

    # Only the most recent turns are rendered; the cap is 10.
    instruction = ai.requests[-1].system_instruction
    assert "question 11" in instruction
    assert "question 0" not in instruction

@pytest.mark.asyncio
async def test_follow_up_rejects_non_json_output() -> None:
    service = VisionService(ai_service=_Ai("I think it is a temple."))

    with pytest.raises(ApiError) as excinfo:
        await service.follow_up(
            data=_jpeg(), content_type="image/jpeg", question="what?", history=[], mode="auto"
        )

    assert excinfo.value.code == ErrorCode.AI_INVALID_RESPONSE
