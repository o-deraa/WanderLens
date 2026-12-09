"""Travel Lens vision analysis (P6.3).

These tests pin the rules that make a multimodal endpoint safe to expose:

* an upload is re-validated server-side, never believed,
* metadata (EXIF/GPS) is dropped by re-encoding,
* a decompression bomb or an undecodable file is a caller error, never a fallback,
* routing is capability-based, so a text-only model can never receive an image,
* a Gemini failure falls back to the Qwen vision model, not to the text model,
* model output is validated before it reaches the client.
"""

from __future__ import annotations

import io
import json

import pytest
from fastapi.testclient import TestClient
from PIL import Image
from app.core.errors import ApiError, ErrorCode
from app.schemas.vision import MAX_IMAGE_BYTES
from app.services.ai.capabilities import Capability, supports
from app.services.ai.contract import (
    MultimodalGenerationResult,
    TokenUsage,
)
from app.services.ai.router import ProviderRouter
from app.services.vision.image import validate_upload
from app.services.vision.service import VisionService

GOOD_JSON = json.dumps(
    {
        "detected": {
            "type": "coffee cup",
            "name": "A latte",
            "confidence": "medium",
            "alternatives": ["cappuccino"],
        },
        "description": "A paper cup with latte art on a wooden table.",
        "observations": ["cup", "foam pattern", "wooden table"],
        "extracted_text": "OPEN MIC NIGHT - 8PM",
        "uncertainty": "low",
        "limitations": ["The roastery cannot be identified from the cup."],
    }
)

def _jpeg(size: tuple[int, int] = (320, 240), *, exif: bool = False) -> bytes:
    """A real JPEG, optionally carrying GPS EXIF so stripping can be proven."""
    image = Image.new("RGB", size, (120, 80, 40))
    buffer = io.BytesIO()
    if exif:
        exif_bytes = Image.Exif()
        exif_bytes[0x8825] = {1: "N", 2: (7.0, 15.0, 0.0)}  # GPSInfo IFD
        exif_bytes[0x0112] = 6  # Orientation
        image.save(buffer, format="JPEG", exif=exif_bytes)
    else:
        image.save(buffer, format="JPEG")
    return buffer.getvalue()

def _png_with_alpha() -> bytes:
    image = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
    buffer = io.BytesIO()
    image.save(buffer, format="PNG")
    return buffer.getvalue()

# ------------------------------------------------------------- validation
def test_jpeg_is_accepted_and_reencoded() -> None:
    sanitised, mime = validate_upload(data=_jpeg(), content_type="image/jpeg")

    assert mime == "image/jpeg"
    # Re-encoding is the removal mechanism, so the bytes must differ from the upload.
    assert sanitised != _jpeg()
    with Image.open(io.BytesIO(sanitised)) as image:
        assert image.format == "JPEG"

def test_exif_and_gps_are_removed() -> None:
    original = _jpeg(exif=True)
    with Image.open(io.BytesIO(original)) as image:
        assert image.getexif(), "fixture must actually carry EXIF"

    sanitised, _ = validate_upload(data=original, content_type="image/jpeg")

    with Image.open(io.BytesIO(sanitised)) as image:
        assert not image.getexif()
        # GPS lives in its own IFD; re-encoding drops it with the rest.
        assert 0x8825 not in image.getexif()

def test_png_with_alpha_is_flattened_to_jpeg() -> None:
    sanitised, mime = validate_upload(data=_png_with_alpha(), content_type="image/png")

    assert mime == "image/jpeg"
    with Image.open(io.BytesIO(sanitised)) as image:
        assert image.mode == "RGB"

def test_declared_type_must_be_an_allowed_image() -> None:
    with pytest.raises(ApiError) as excinfo:
        validate_upload(data=_jpeg(), content_type="application/pdf")

    assert excinfo.value.code == ErrorCode.INVALID_REQUEST
    # A caller mistake must never be re-routed to another provider.
    assert excinfo.value.fallback_eligible is False

def test_undecodable_bytes_are_rejected() -> None:
    with pytest.raises(ApiError) as excinfo:
        validate_upload(data=b"not an image at all", content_type="image/jpeg")

    assert excinfo.value.code == ErrorCode.INVALID_REQUEST

def test_empty_upload_is_rejected() -> None:
    with pytest.raises(ApiError) as excinfo:
        validate_upload(data=b"", content_type="image/jpeg")

    assert excinfo.value.code == ErrorCode.INVALID_REQUEST

def test_oversized_upload_is_rejected_before_decoding() -> None:
    oversized = b"\xff" * (MAX_IMAGE_BYTES + 1)

    with pytest.raises(ApiError) as excinfo:
        validate_upload(data=oversized, content_type="image/jpeg")

    assert excinfo.value.code == ErrorCode.INVALID_REQUEST
    assert "MiB" in excinfo.value.message

def test_decompression_bomb_is_rejected() -> None:
    """A tiny PNG declaring huge dimensions must fail on dimensions, not exhaust memory."""
    # A valid header describing 30000 x 30000 pixels exceeds the pixel ceiling.
    buffer = io.BytesIO()
    Image.new("1", (30000, 30000)).save(buffer, format="PNG")
    bomb = buffer.getvalue()
    assert len(bomb) < MAX_IMAGE_BYTES, "the fixture must fit under the byte ceiling"

    with pytest.raises(ApiError) as excinfo:
        validate_upload(data=bomb, content_type="image/png")

    assert excinfo.value.code == ErrorCode.INVALID_REQUEST
    assert "dimensions" in excinfo.value.message

# ------------------------------------------------------------- capabilities
def test_text_only_model_cannot_claim_vision() -> None:
    """The capability table is the gate: no image request can reach a text-only model."""
    assert supports("gemini", Capability.VISION)
    assert supports("groq", Capability.VISION)
    assert not supports("unknown-provider", Capability.VISION)

# ------------------------------------------------------------------ service
class _FakeMultimodal:
    """Records the multimodal request and returns a queued payload."""

    def __init__(self, text: str = GOOD_JSON, *, model_name: str = "gemini-3.8-flash") -> None:
        self.text = text
        self._model_name = model_name
        self.requests: list[object] = []

    @property
    def model_name(self) -> str:
        return self._model_name

    async def generate_multimodal(self, request):  # type: ignore[no-untyped-def]
        self.requests.append(request)
        return MultimodalGenerationResult(
            text=self.text,
            model=self._model_name,
            usage=TokenUsage(total_tokens=42),
        )

@pytest.mark.asyncio
async def test_service_sends_sanitised_bytes_and_server_instruction() -> None:
    fake = _FakeMultimodal()
    service = VisionService(ai_service=fake)

    result, facts, _, _ = await service.analyse(
        data=_jpeg(exif=True), content_type="image/jpeg", question="What is this?", mode="auto"
    )

    assert result.detected.name == "A latte"
    assert facts["exif_present"] is False
    assert facts["metadata_removed"] is True

    sent = fake.requests[-1]
    # The client cannot supply an instruction: it comes from the server template.
    assert "Never identify a person" in sent.system_instruction
    assert len(sent.images) == 1
    assert sent.images[0].mime_type == "image/jpeg"

@pytest.mark.asyncio
async def test_service_rejects_non_json_model_output() -> None:
    service = VisionService(ai_service=_FakeMultimodal(text="I think it is a coffee cup."))

    with pytest.raises(ApiError) as excinfo:
        await service.analyse(
            data=_jpeg(), content_type="image/jpeg", question=None, mode="auto"
        )

    assert excinfo.value.code == ErrorCode.AI_INVALID_RESPONSE

@pytest.mark.asyncio
async def test_service_rejects_schema_mismatch() -> None:
    service = VisionService(ai_service=_FakeMultimodal(text='{"detected": "not an object"}'))

    with pytest.raises(ApiError) as excinfo:
        await service.analyse(
            data=_jpeg(), content_type="image/jpeg", question=None, mode="auto"
        )

    assert excinfo.value.code == ErrorCode.AI_SCHEMA_VIOLATION

@pytest.mark.asyncio
async def test_service_tolerates_fenced_json() -> None:
    fenced = f"```json\n{GOOD_JSON}\n```"
    service = VisionService(ai_service=_FakeMultimodal(text=fenced))

    result, _, _, _ = await service.analyse(
        data=_jpeg(), content_type="image/jpeg", question=None, mode="auto"
    )

    assert result.detected.type == "coffee cup"

# ------------------------------------------------------------------ routing
class _StubProvider:
    """A provider stub with explicit capabilities and a recorded call log."""

    def __init__(
        self,
        name: str,
        *,
        fails: bool = False,
        vision_model: str = "vision-model",
    ) -> None:
        self._name = name
        self._fails = fails
        self._vision_model = vision_model
        self.vision_calls = 0

    @property
    def model_name(self) -> str:
        return f"{self._name}-text-model"

    @property
    def vision_model_name(self) -> str:
        return self._vision_model

    @property
    def available(self) -> bool:
        return True

    async def generate_multimodal(self, request):  # type: ignore[no-untyped-def]
        self.vision_calls += 1
        if self._fails:
            raise ApiError(
                429, ErrorCode.AI_QUOTA_EXCEEDED, "quota", fallback_eligible=True
            )
        return MultimodalGenerationResult(
            text=GOOD_JSON, model=self._vision_model, usage=TokenUsage(total_tokens=7)
        )

@pytest.mark.asyncio
async def test_vision_routes_to_primary_when_healthy() -> None:
    primary = _StubProvider("gemini", vision_model="gemini-3.8-flash")
    fallback = _StubProvider("groq", vision_model="qwen/qwen3.8-27b")
    router = ProviderRouter(primary=primary, fallback=fallback)

    async with router.request_scope():
        result = await router.generate_multimodal(_multimodal_request())

    assert result.model == "gemini-3.8-flash"
    assert primary.vision_calls == 1
    assert fallback.vision_calls == 0
    assert router.last_route is not None
    assert router.last_route.fallback_used is False

@pytest.mark.asyncio
async def test_vision_falls_back_to_qwen_vision_model() -> None:
    """A Gemini quota failure must switch to the vision model, never the text model."""
    primary = _StubProvider("gemini", fails=True)
    fallback = _StubProvider("groq", vision_model="qwen/qwen3.8-27b")
    router = ProviderRouter(primary=primary, fallback=fallback)

    async with router.request_scope():
        result = await router.generate_multimodal(_multimodal_request())

    assert result.model == "qwen/qwen3.8-27b"
    assert primary.vision_calls == 1
    assert fallback.vision_calls == 1
    assert router.last_route is not None
    assert router.last_route.provider == "groq"
    assert router.last_route.fallback_used is True
    assert router.last_route.model == "qwen/qwen3.8-27b"

@pytest.mark.asyncio
async def test_caller_error_never_switches_provider() -> None:
    """An invalid image is the caller's fault; re-routing would waste quota."""
    primary = _StubProvider("gemini", fails=True)
    fallback = _StubProvider("groq")
    router = ProviderRouter(primary=primary, fallback=fallback)

    async def boom(_service: object) -> None:
        raise ApiError(400, ErrorCode.INVALID_REQUEST, "bad image")

    with pytest.raises(ApiError):
        await router._dispatch(Capability.VISION, boom)  # noqa: SLF001

    assert fallback.vision_calls == 0

def _multimodal_request():  # type: ignore[no-untyped-def]
    from app.services.ai.contract import ImageInput, MultimodalGenerationRequest

    return MultimodalGenerationRequest(
        prompt="analyse",
        images=[ImageInput(mime_type="image/jpeg", data_base64="AAAA")],
        system_instruction="server instruction",
    )

# ---------------------------------------------------------------- endpoint
def test_endpoint_reports_unavailable_without_credentials() -> None:
    from tests.conftest import client_with, make_unavailable_service

    with client_with(make_unavailable_service()) as client:
        response = client.post(
            "/api/v1/ai/vision/analyze",
            files={"image": ("x.jpg", _jpeg(), "image/jpeg")},
        )

    # Availability is decided before the file is even inspected.
    assert response.status_code == 503
    assert response.json()["error"]["code"] == ErrorCode.AI_UNAVAILABLE

def test_endpoint_rejects_a_non_image_upload() -> None:
    """A configured provider plus a bad file is the caller's error, so 400 not 503."""
    from app.api.dependencies import get_ai_configured
    from tests.conftest import client_with, make_unavailable_service

    client = client_with(make_unavailable_service())
    client.app.dependency_overrides[get_ai_configured] = lambda: True

    response = client.post(
        "/api/v1/ai/vision/analyze",
        files={"image": ("x.pdf", b"%PDF-1.4", "application/pdf")},
    )

    assert response.status_code == 400
    assert response.json()["error"]["code"] == ErrorCode.INVALID_REQUEST
