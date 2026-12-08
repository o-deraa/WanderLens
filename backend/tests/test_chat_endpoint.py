"""POST /api/v1/ai/chat tests, including failure mapping."""

from __future__ import annotations

import asyncio

import pytest
from google.genai import errors as genai_errors

from tests.conftest import client_with, make_gemini_service, make_unavailable_service
from tests.fakes import FakeGeminiClient, blocked_response, text_response


def _client_error(code: int, status: str, message: str = "provider said no") -> Exception:
    return genai_errors.ClientError(
        code=code,
        response_json={"error": {"code": code, "message": message, "status": status}},
    )


def test_chat_success_returns_text_model_and_usage() -> None:
    service = make_gemini_service(FakeGeminiClient([text_response("Visit at dawn.")]))
    with client_with(service) as client:
        response = client.post("/api/v1/ai/chat", json={"prompt": "When to visit?"})

    assert response.status_code == 200
    body = response.json()
    assert body["text"] == "Visit at dawn."
    assert body["model"] == "gemini-3.8-flash"
    assert body["usage"] == {
        "prompt_tokens": 10,
        "output_tokens": 20,
        "thought_tokens": 5,
        "total_tokens": 42,
    }
    assert body["finish_reason"] == "STOP"
    assert body["request_id"]


def test_chat_passes_history_and_limits_to_provider() -> None:
    fake = FakeGeminiClient([text_response()])
    service = make_gemini_service(fake, ai_max_output_tokens=128)
    with client_with(service) as client:
        client.post(
            "/api/v1/ai/chat",
            json={
                "prompt": "And at night?",
                "history": [
                    {"role": "user", "text": "Best time to visit?"},
                    {"role": "model", "text": "Dawn."},
                ],
                "temperature": 0.2,
            },
        )

    call = fake.calls[0]
    assert call["model"] == "gemini-3.8-flash"
    assert call["config"].max_output_tokens == 128
    assert call["config"].temperature == 0.2
    roles = [content.role for content in call["contents"]]
    assert roles == ["user", "model", "user"]


def test_chat_skips_thought_parts() -> None:
    service = make_gemini_service(
        FakeGeminiClient([text_response("Answer", thought_part="secret reasoning")])
    )
    with client_with(service) as client:
        body = client.post("/api/v1/ai/chat", json={"prompt": "hi"}).json()

    assert body["text"] == "Answer"


def test_chat_without_credentials_returns_503() -> None:
    with client_with(make_unavailable_service()) as client:
        response = client.post("/api/v1/ai/chat", json={"prompt": "hi"})

    assert response.status_code == 503
    body = response.json()
    assert body["error"]["code"] == "ai_unavailable"
    assert body["error"]["retryable"] is False
    assert body["request_id"]


@pytest.mark.parametrize(
    "payload",
    [
        {},
        {"prompt": ""},
        {"prompt": "x" * 4001},
        {"prompt": "ok", "temperature": 3.0},
        {"prompt": "ok", "history": [{"role": "system", "text": "no"}]},
        {"prompt": "ok", "unexpected": True},
    ],
)
def test_invalid_requests_return_422_envelope(payload: dict) -> None:
    service = make_gemini_service(FakeGeminiClient([text_response()]))
    with client_with(service) as client:
        response = client.post("/api/v1/ai/chat", json=payload)

    assert response.status_code == 422
    body = response.json()
    assert body["error"]["code"] == "invalid_request"
    assert body["error"]["details"]["fields"]


def test_quota_exhaustion_returns_429_without_fallback() -> None:
    fake = FakeGeminiClient([_client_error(429, "RESOURCE_EXHAUSTED")])
    service = make_gemini_service(fake)
    with client_with(service) as client:
        response = client.post("/api/v1/ai/chat", json={"prompt": "hi"})

    assert response.status_code == 429
    body = response.json()
    assert body["error"]["code"] == "ai_quota_exceeded"
    assert body["error"]["retryable"] is True
    assert "paid" in body["error"]["message"]
    # Exactly one provider attempt: no retry and no alternate provider.
    assert len(fake.calls) == 1


def test_authentication_failure_returns_503_unavailable() -> None:
    service = make_gemini_service(FakeGeminiClient([_client_error(403, "PERMISSION_DENIED")]))
    with client_with(service) as client:
        response = client.post("/api/v1/ai/chat", json={"prompt": "hi"})

    assert response.status_code == 503
    assert response.json()["error"]["code"] == "ai_unavailable"


def test_invalid_api_key_reported_as_unavailable_not_bad_request() -> None:
    """Gemini returns 400/API_KEY_INVALID for a bad key; the caller is not at fault."""
    error = _client_error(400, "INVALID_ARGUMENT", "API key not valid. Please pass a valid API key.")
    service = make_gemini_service(FakeGeminiClient([error]))
    with client_with(service) as client:
        response = client.post("/api/v1/ai/chat", json={"prompt": "hi"})

    assert response.status_code == 503
    assert response.json()["error"]["code"] == "ai_unavailable"


def test_provider_server_error_returns_502() -> None:
    error = genai_errors.ServerError(
        code=500,
        response_json={"error": {"code": 500, "message": "boom", "status": "INTERNAL"}},
    )
    # One initial attempt plus the two configured retries.
    fake = FakeGeminiClient([error, error, error])
    service = make_gemini_service(fake)
    with client_with(service) as client:
        response = client.post("/api/v1/ai/chat", json={"prompt": "hi"})

    assert response.status_code == 502
    body = response.json()
    assert body["error"]["code"] == "ai_provider_error"
    assert body["error"]["details"]["provider_status"] == "INTERNAL"
    assert body["error"]["details"]["attempts"] == 3
    assert len(fake.calls) == 3


def test_transient_503_is_retried_then_succeeds() -> None:
    """Live Gemini intermittently returns 503 UNAVAILABLE under load."""
    unavailable = genai_errors.ServerError(
        code=503,
        response_json={
            "error": {"code": 503, "message": "high demand", "status": "UNAVAILABLE"}
        },
    )
    fake = FakeGeminiClient([unavailable, text_response("Recovered")])
    service = make_gemini_service(fake)
    with client_with(service) as client:
        response = client.post("/api/v1/ai/chat", json={"prompt": "hi"})

    assert response.status_code == 200
    assert response.json()["text"] == "Recovered"
    assert len(fake.calls) == 2


def test_quota_is_never_retried() -> None:
    error = _client_error(429, "RESOURCE_EXHAUSTED")
    fake = FakeGeminiClient([error, text_response("should not be reached")])
    service = make_gemini_service(fake)
    with client_with(service) as client:
        response = client.post("/api/v1/ai/chat", json={"prompt": "hi"})

    assert response.status_code == 429
    assert len(fake.calls) == 1


def test_timeout_returns_504() -> None:
    service = make_gemini_service(
        FakeGeminiClient([asyncio.TimeoutError()]),
        ai_request_timeout_seconds=0.05,
    )
    with client_with(service) as client:
        response = client.post("/api/v1/ai/chat", json={"prompt": "hi"})

    assert response.status_code == 504
    assert response.json()["error"]["code"] == "ai_timeout"


def test_blocked_response_is_not_fabricated() -> None:
    service = make_gemini_service(FakeGeminiClient([blocked_response()]))
    with client_with(service) as client:
        response = client.post("/api/v1/ai/chat", json={"prompt": "hi"})

    assert response.status_code == 502
    assert response.json()["error"]["code"] == "ai_invalid_response"


def test_local_budget_exhaustion_returns_429() -> None:
    service = make_gemini_service(FakeGeminiClient([text_response(), text_response()]),
                                  ai_request_budget=1)
    with client_with(service) as client:
        first = client.post("/api/v1/ai/chat", json={"prompt": "one"})
        second = client.post("/api/v1/ai/chat", json={"prompt": "two"})

    assert first.status_code == 200
    assert second.status_code == 429
    assert second.json()["error"]["code"] == "ai_request_budget_exhausted"


def test_error_envelope_redacts_secrets_in_provider_messages() -> None:
    leaked = _client_error(429, "RESOURCE_EXHAUSTED", "quota for key AIzaLeakedKey12345678")
    service = make_gemini_service(FakeGeminiClient([leaked]))
    with client_with(service) as client:
        response = client.post("/api/v1/ai/chat", json={"prompt": "hi"})

    assert "AIzaLeakedKey12345678" not in response.text
