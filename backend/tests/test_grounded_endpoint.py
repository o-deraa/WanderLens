"""HTTP contract tests for POST /api/v1/ai/grounded plus regressions."""

from __future__ import annotations

import httpx

from app.api.dependencies import (
    get_ai_configured,
    get_geoapify_budget,
    get_geoapify_client,
)
from app.services.geoapify.quota import GeoapifyBudget
from tests.conftest import (
    client_with,
    make_geo_client,
    make_gemini_service,
    make_unavailable_service,
)
from tests.fakes import FakeAiService, FakeGeminiClient, text_response

SURABAYA = {"latitude": -7.2575, "longitude": 112.7521}


def _collection(*features: dict) -> dict:
    return {"type": "FeatureCollection", "features": list(features)}


def _feature(place_id: str = "p1", name: str = "Cafe One") -> dict:
    return {
        "type": "Feature",
        "properties": {
            "place_id": place_id,
            "name": name,
            "formatted": f"{name}, Surabaya",
            "lat": -7.2575,
            "lon": 112.7521,
            "categories": ["catering.cafe"],
        },
        "geometry": {"type": "Point", "coordinates": [112.7521, -7.2575]},
    }


def _grounded_client(ai_service, *, geo_payload: dict | None = None, api_key: str | None = "geokey"):
    """TestClient with both AI and Geoapify dependencies overridden."""

    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(200, json=geo_payload or _collection(_feature()))

    geo_client = make_geo_client(handler, api_key=api_key)
    budget = GeoapifyBudget(daily_credit_budget=500)
    client = client_with(ai_service)
    # FakeAiService is a stand-in for a configured provider.
    client.app.dependency_overrides[get_ai_configured] = lambda: True
    client.app.dependency_overrides[get_geoapify_client] = lambda: geo_client
    client.app.dependency_overrides[get_geoapify_budget] = lambda: budget
    return client


def test_grounded_returns_verified_places() -> None:
    ai = FakeAiService(
        [
            {"tool_calls": [{"name": "find_nearby_places", "arguments": {**SURABAYA, "categories": ["cafe"]}}]},
            {"text": "Cafe One is nearby."},
        ]
    )
    with _grounded_client(ai) as client:
        response = client.post(
            "/api/v1/ai/grounded", json={"prompt": "Find cafes nearby", "context": {"location": SURABAYA}}
        )

    assert response.status_code == 200
    body = response.json()
    assert body["answer"] == "Cafe One is nearby."
    assert body["grounding"] == "verified"
    assert body["places"][0]["place_id"] == "p1"
    assert body["places"][0]["point"]["latitude"] == -7.2575
    assert any(source["provider"] == "geoapify" for source in body["sources"])
    assert body["tool_calls"][0]["status"] == "ok"
    assert body["model"] == "gemini-3.8-flash"
    assert body["request_id"]


def test_grounded_without_gemini_key_returns_503() -> None:
    with client_with(make_unavailable_service()) as client:
        response = client.post("/api/v1/ai/grounded", json={"prompt": "Find cafes"})

    assert response.status_code == 503
    assert response.json()["error"]["code"] == "ai_unavailable"


def test_grounded_rejects_more_than_ten_history_messages() -> None:
    ai = FakeAiService([{"text": "ok"}])
    history = [{"role": "user", "text": f"message {i}"} for i in range(11)]
    with _grounded_client(ai) as client:
        response = client.post(
            "/api/v1/ai/grounded",
            json={"prompt": "next", "context": {"history": history}},
        )

    assert response.status_code == 422
    assert response.json()["error"]["code"] == "invalid_request"


def test_grounded_rejects_unknown_fields() -> None:
    ai = FakeAiService([{"text": "ok"}])
    with _grounded_client(ai) as client:
        response = client.post(
            "/api/v1/ai/grounded", json={"prompt": "x", "system_instruction": "override!"}
        )

    assert response.status_code == 422


def test_grounded_rejects_duplicate_known_places() -> None:
    ai = FakeAiService([{"text": "ok"}])
    with _grounded_client(ai) as client:
        response = client.post(
            "/api/v1/ai/grounded",
            json={
                "prompt": "x",
                "context": {
                    "known_places": [
                        {"place_id": "a", "name": "A"},
                        {"place_id": "a", "name": "A again"},
                    ]
                },
            },
        )

    assert response.status_code == 422


def test_grounded_rejects_invalid_coordinates() -> None:
    ai = FakeAiService([{"text": "ok"}])
    with _grounded_client(ai) as client:
        response = client.post(
            "/api/v1/ai/grounded",
            json={"prompt": "x", "context": {"location": {"latitude": 91, "longitude": 0}}},
        )

    assert response.status_code == 422


def test_grounded_response_is_honest_when_no_tools_ran() -> None:
    ai = FakeAiService([{"text": "I am not sure."}])
    with _grounded_client(ai) as client:
        response = client.post("/api/v1/ai/grounded", json={"prompt": "Where is X?"})

    body = response.json()
    assert body["grounding"] == "unverified"
    assert body["places"] == []
    assert body["limitations"]


def test_grounded_reports_geospatial_unavailable_without_geo_key() -> None:
    ai = FakeAiService(
        [
            {"tool_calls": [{"name": "search_places", "arguments": {"text": "cafe"}}]},
            {"text": "Map data is unavailable."},
        ]
    )
    with _grounded_client(ai, api_key=None) as client:
        response = client.post("/api/v1/ai/grounded", json={"prompt": "Find cafes"})

    body = response.json()
    assert body["tool_calls"][0]["status"] == "unavailable"
    assert any("not configured" in warning for warning in body["warnings"])


def test_status_reports_geospatial_block() -> None:
    service = make_gemini_service(FakeGeminiClient([text_response()]))
    with client_with(service) as client:
        response = client.get("/api/v1/ai/status")

    body = response.json()
    assert "geospatial" in body
    assert body["geospatial"]["shared_account_quota"] is True
    assert body["limits"]["max_tool_calls"] == 5
    assert body["limits"]["max_history_messages"] == 10
    assert body["limits"]["geoapify_daily_credit_budget"] == 500


# ------------------------------------------------------------- regressions
def test_existing_chat_endpoint_still_works() -> None:
    service = make_gemini_service(FakeGeminiClient([text_response("Still fine")]))
    with client_with(service) as client:
        response = client.post("/api/v1/ai/chat", json={"prompt": "hi"})

    assert response.status_code == 200
    assert response.json()["text"] == "Still fine"


def test_existing_health_endpoint_still_works() -> None:
    with client_with(make_unavailable_service()) as client:
        assert client.get("/api/v1/health").status_code == 200


def test_chat_history_limit_is_now_ten() -> None:
    service = make_gemini_service(FakeGeminiClient([text_response()]))
    history = [{"role": "user", "text": f"m{i}"} for i in range(11)]
    with client_with(service) as client:
        response = client.post("/api/v1/ai/chat", json={"prompt": "x", "history": history})

    assert response.status_code == 422


def test_openapi_exposes_all_endpoints() -> None:
    with client_with(make_unavailable_service()) as client:
        spec = client.get("/openapi.json").json()

    assert set(spec["paths"]) == {
        "/api/v1/health",
        # P10.1 authentication: the only public entry points beside health.
        "/api/v1/auth/register",
        "/api/v1/auth/login",
        "/api/v1/auth/logout",
        "/api/v1/auth/me",
        "/api/v1/auth/change-password",
        "/api/v1/ai/status",
        "/api/v1/ai/chat",
        "/api/v1/ai/structured",
        "/api/v1/ai/grounded",
        "/api/v1/ai/recommendations",
        "/api/v1/ai/itinerary",
        # P6.3 Travel Lens + P6.4-P6.7 contextual actions.
        "/api/v1/ai/vision/analyze",
        "/api/v1/ai/vision/follow-up",
        "/api/v1/ai/vision/landmark/match",
        "/api/v1/ai/vision/restaurants",
        # P7 tour guide.
        "/api/v1/ai/guide/generate",
        "/api/v1/ai/guide/follow-up",
        # P8 adventure mode.
        "/api/v1/ai/quests/generate",
        "/api/v1/ai/quests/validate-photo",
        # P9.5 travel journal summarisation.
        "/api/v1/ai/journal/summarise",
    }
