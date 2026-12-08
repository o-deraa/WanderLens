"""Health and AI-status endpoint tests."""

from __future__ import annotations

from fastapi.testclient import TestClient

from app.main import create_app
from tests.conftest import (
    client_with,
    make_gemini_service,
    make_settings,
    make_unavailable_service,
)
from tests.fakes import FakeGeminiClient, text_response


def test_health_reports_ok_without_ai() -> None:
    with client_with(make_unavailable_service()) as client:
        response = client.get("/api/v1/health")

    assert response.status_code == 200
    body = response.json()
    assert body["status"] == "ok"
    assert body["environment"] == "test"
    assert response.headers["x-request-id"]


def test_health_echoes_client_request_id() -> None:
    with client_with(make_unavailable_service()) as client:
        response = client.get("/api/v1/health", headers={"x-request-id": "abc123"})
    assert response.headers["x-request-id"] == "abc123"


def test_ai_status_unavailable_without_key() -> None:
    with client_with(make_unavailable_service()) as client:
        response = client.get("/api/v1/ai/status")

    assert response.status_code == 200
    body = response.json()
    assert body["status"] == "unavailable"
    assert body["model"]["identifier"] == "gemini-3.8-flash"
    assert body["model"]["tier"] == "free"
    assert body["features"]["chat"] is False
    assert body["features"]["multimodal"] is False
    assert "GEMINI_API_KEY" in body["reason"]


def test_ai_status_available_with_key() -> None:
    service = make_gemini_service(FakeGeminiClient([text_response()]))
    with client_with(service) as client:
        response = client.get("/api/v1/ai/status")

    body = response.json()
    assert body["status"] == "available"
    assert body["features"]["chat"] is True
    assert body["limits"]["requests_remaining"] == 50
    assert body["reason"] is None
    # Geospatial tools are unavailable in tests (no Geoapify key configured).
    assert body["features"]["grounded_chat"] is False
    assert body["geospatial"]["status"] == "unavailable"
    assert body["geospatial"]["shared_account_quota"] is True


def test_ai_status_reports_exhausted_budget() -> None:
    service = make_gemini_service(FakeGeminiClient([text_response()]), ai_request_budget=1)
    with client_with(service) as client:
        client.post("/api/v1/ai/chat", json={"prompt": "hi"})
        response = client.get("/api/v1/ai/status")

    body = response.json()
    assert body["status"] == "unavailable"
    assert body["limits"]["requests_remaining"] == 0
    assert "budget is exhausted" in body["reason"]


def test_status_never_leaks_the_api_key() -> None:
    service = make_gemini_service(FakeGeminiClient([text_response()]))
    with client_with(service) as client:
        response = client.get("/api/v1/ai/status")

    assert "AIza" not in response.text


def test_unknown_path_uses_error_envelope() -> None:
    with client_with(make_unavailable_service()) as client:
        response = client.get("/api/v1/nope")

    assert response.status_code == 404
    assert response.json()["error"]["code"] == "not_found"


def test_wrong_method_uses_error_envelope() -> None:
    with client_with(make_unavailable_service()) as client:
        response = client.get("/api/v1/ai/chat")

    assert response.status_code == 405
    assert response.json()["error"]["code"] == "method_not_allowed"


def test_app_starts_without_credentials() -> None:
    """Missing credentials must not fail startup."""
    app = create_app(make_settings())
    with TestClient(app) as client:
        assert client.get("/api/v1/health").status_code == 200
        assert app.state.ai_service.available is False
