"""Shared test fixtures. No test performs network I/O."""

from __future__ import annotations

import os
from collections.abc import Callable, Iterator

import httpx
import pytest
from fastapi.testclient import TestClient

from app.api.dependencies import get_ai_configured, get_ai_service
from app.config import Settings, get_settings
from app.core.redaction import clear_registered_secrets
from app.main import create_app
from app.services.ai.budget import RequestBudget
from app.services.ai.gemini import GeminiAiService, GeminiProvider, UnavailableAiService
from app.services.auth.security import (
    SESSION_LIFETIME_DAYS,
    hash_password_sync,
    mint_token,
    token_hash,
)
from app.services.auth.throttle import expiry_after
from app.services.geoapify.client import GeoapifyClient
from app.services.geoapify.quota import GeoapifyBudget

FAKE_API_KEY = "AIzaTestKey000000000000000000000000000"
FAKE_GEO_KEY = "geotestkey00000000000000000000aa"


@pytest.fixture(autouse=True)
def _clean_env(monkeypatch: pytest.MonkeyPatch) -> Iterator[None]:
    """Isolate each test from the developer's real .env file and secret registry."""
    for name in (
        "GEMINI_API_KEY",
        "GEMINI_MODEL",
        "AI_REQUEST_TIMEOUT_SECONDS",
        "AI_MAX_OUTPUT_TOKENS",
        "AI_MAX_CONCURRENT_REQUESTS",
        "AI_REQUEST_BUDGET",
        "AI_MAX_RETRIES",
        "AI_MAX_TOOL_CALLS",
        "AI_MAX_TOOL_ITERATIONS",
        "AI_MAX_HISTORY_MESSAGES",
        "AI_MAX_CONTEXT_CHARS",
        "GEOAPIFY_API_KEY",
        "GEOAPIFY_BASE_URL",
        "GEOAPIFY_TIMEOUT_SECONDS",
        "GEOAPIFY_MAX_RESULTS",
        "GEOAPIFY_MAX_WAYPOINTS",
        "GEOAPIFY_DAILY_CREDIT_BUDGET",
        "ENVIRONMENT",
        "LOG_LEVEL",
    ):
        monkeypatch.delenv(name, raising=False)
    os.environ["WANDERLENS_TEST"] = "1"
    get_settings.cache_clear()
    clear_registered_secrets()
    yield
    get_settings.cache_clear()
    clear_registered_secrets()


def make_settings(**overrides: object) -> Settings:
    base: dict[str, object] = {
        "gemini_api_key": None,
        "gemini_model": "gemini-3.8-flash",
        "ai_request_timeout_seconds": 5.0,
        "ai_max_output_tokens": 256,
        "ai_max_concurrent_requests": 2,
        "ai_request_budget": 50,
        "ai_max_retries": 2,
        "ai_max_tool_calls": 5,
        "ai_max_tool_iterations": 3,
        "ai_max_history_messages": 10,
        "ai_max_context_chars": 8000,
        "geoapify_api_key": None,
        "geoapify_timeout_seconds": 5.0,
        "geoapify_max_results": 20,
        "geoapify_max_waypoints": 10,
        "geoapify_daily_credit_budget": 500,
        # Accounts stay in memory: a test run must not leave files behind or touch the
        # developer's real account database.
        "auth_db_path": ":memory:",
        "environment": "test",
        "log_level": "WARNING",
    }
    base.update(overrides)
    return Settings(_env_file=None, **base)  # type: ignore[arg-type]


class StubApiClient:
    """Stand-in for ``genai.Client._api_client`` used by the schema transformer."""

    vertexai = False


def make_unavailable_service(model: str = "gemini-3.8-flash") -> UnavailableAiService:
    return UnavailableAiService(model)


def make_gemini_service(fake_client: object, **overrides: object) -> GeminiAiService:
    budget = RequestBudget(
        max_requests=int(overrides.get("ai_request_budget", 50)),  # type: ignore[call-overload]
        max_concurrency=int(overrides.get("ai_max_concurrent_requests", 2)),  # type: ignore[call-overload]
    )
    provider = GeminiProvider(
        api_key=FAKE_API_KEY,
        model_name=str(overrides.get("gemini_model", "gemini-3.8-flash")),
        timeout_seconds=float(overrides.get("ai_request_timeout_seconds", 5.0)),  # type: ignore[arg-type]
        max_output_tokens=int(overrides.get("ai_max_output_tokens", 256)),  # type: ignore[call-overload]
        budget=budget,
        client=fake_client,  # type: ignore[arg-type]
        max_retries=int(overrides.get("ai_max_retries", 2)),  # type: ignore[call-overload]
        retry_backoff_seconds=0.0,  # keep tests fast
    )
    return GeminiAiService(provider)


TEST_ACCOUNT_EMAIL = "tester@example.test"
TEST_ACCOUNT_PASSWORD = "a-long-test-passphrase"

def seed_session(app: object, api_client: TestClient) -> str:
    """Create one real account and session, then attach it to the client.

    The tests exercise the real authentication path rather than an overridden dependency:
    the bearer token here is a genuine one, stored as a hash in the auth database.
    """
    store = app.state.auth_store  # type: ignore[attr-defined]
    user = store.create_user(TEST_ACCOUNT_EMAIL, hash_password_sync(TEST_ACCOUNT_PASSWORD))
    token = mint_token()
    store.create_session(user.id, token_hash(token), expiry_after(SESSION_LIFETIME_DAYS))
    api_client.headers["Authorization"] = f"Bearer {token}"
    return token

def client_with(service: object, settings: Settings | None = None) -> TestClient:
    """Build a started TestClient whose app state holds the given AI service.

    Authenticated by default: the AI routes are gated behind a session, so every existing
    assertion keeps exercising the endpoint it was written for.
    """
    resolved = settings or make_settings()
    app = create_app(resolved)
    app.dependency_overrides[get_settings] = lambda: resolved
    app.dependency_overrides[get_ai_service] = lambda: service
    app.dependency_overrides[get_ai_configured] = lambda: isinstance(
        service, GeminiAiService
    )
    client = TestClient(app)
    seed_session(app, client)
    return client


def make_geo_client(
    handler: Callable[[httpx.Request], httpx.Response],
    *,
    api_key: str | None = FAKE_GEO_KEY,
    budget: GeoapifyBudget | None = None,
    max_results: int = 20,
    max_waypoints: int = 10,
) -> GeoapifyClient:
    """GeoapifyClient backed by an ``httpx.MockTransport`` (no network)."""
    transport = httpx.MockTransport(handler)
    http_client = httpx.AsyncClient(
        base_url="https://api.geoapify.com/", transport=transport
    )
    return GeoapifyClient(
        api_key=api_key,
        timeout_seconds=5.0,
        budget=budget or GeoapifyBudget(daily_credit_budget=500),
        client=http_client,
        max_results=max_results,
        max_waypoints=max_waypoints,
    )
