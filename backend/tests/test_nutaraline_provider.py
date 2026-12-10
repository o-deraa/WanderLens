"""NUTARALINE runs through the OpenAI-compatible adapter (same wire format as Groq)."""

from __future__ import annotations

import asyncio

import httpx

from app.services.ai.capabilities import Capability, normalize_provider_name, supports
from app.services.ai.groq import (
    GroqAiService,
    UnavailableNutaralineService,
    _DropOpenAiPrefix,
    build_nutaraline_service,
)
from app.services.ai.providers import build_router
from tests.conftest import make_settings


def test_build_nutaraline_service_uses_configured_model_and_endpoint() -> None:
    service = build_nutaraline_service(
        make_settings(
            nutaraline_api_key="oa_test_key",
            nutaraline_model="deepseek-v4.1-flash-1017",
        )
    )
    assert isinstance(service, GroqAiService)
    assert service.name == "nutaraline"
    assert service.model_name == "deepseek-v4.1-flash-1017"
    base_url = str(service.provider._client.base_url)  # type: ignore[attr-defined]
    assert base_url.rstrip("/") == "https://nutaraline.co.uk/v1"


def test_no_reasoning_effort_is_sent_for_nutaraline() -> None:
    service = build_nutaraline_service(make_settings(nutaraline_api_key="oa_test_key"))
    assert isinstance(service, GroqAiService)
    assert service.provider._reasoning_effort is None  # type: ignore[attr-defined]


def test_blank_key_falls_back_to_the_other_provider() -> None:
    service = build_nutaraline_service(make_settings(nutaraline_api_key="   "))
    assert isinstance(service, UnavailableNutaralineService)
    assert service.available is False

    router = build_router(
        make_settings(
            ai_primary_provider="nutaraline",
            ai_fallback_provider="gemini",
            gemini_api_key="gm_test_key",
        )
    )
    assert router.available is True  # Gemini fallback carries the request


def test_provider_name_is_accepted_and_normalised() -> None:
    assert normalize_provider_name(" Nutaraline ") == "nutaraline"
    assert supports("nutaraline", Capability.STRUCTURED)


def test_openai_prefix_is_dropped_so_the_real_endpoint_is_called() -> None:
    """The groq SDK posts to /openai/v1/chat/completions; NUTARALINE serves /v1/..."""
    seen: list[str] = []

    def handler(request: httpx.Request) -> httpx.Response:
        seen.append(request.url.path)
        return httpx.Response(200, json={})

    client = _DropOpenAiPrefix(transport=httpx.MockTransport(handler))
    asyncio.run(
        client.post("https://nutaraline.co.uk/v1/openai/v1/chat/completions", json={})
    )
    assert seen == ["/v1/chat/completions"]
    asyncio.run(client.aclose())

    assert build_nutaraline_service(
        make_settings(nutaraline_api_key="k")
    ).provider._client._client.__class__ is _DropOpenAiPrefix
