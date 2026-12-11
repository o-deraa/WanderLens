"""Environment-driven configuration for the WanderLens AI backend.

All settings come from environment variables or a local ``.env`` file.
The Gemini API key is read here and never logged or returned by an endpoint.
"""

from __future__ import annotations

from functools import lru_cache
from pathlib import Path
from typing import Literal

from pydantic import Field, SecretStr, field_validator
from pydantic_settings import BaseSettings, SettingsConfigDict

from app.services.ai.capabilities import ALL_PROVIDERS, normalize_provider_name

BACKEND_ROOT = Path(__file__).resolve().parent.parent

APPROVED_MODEL = "gemini-3.8-flash"
APPROVED_ALTERNATIVE_MODEL = "gemini-3.1-flash-lite"

#: Only these models are permitted so a typo cannot silently select a paid tier.
ALLOWED_MODELS: tuple[str, ...] = (APPROVED_MODEL, APPROVED_ALTERNATIVE_MODEL)


class Settings(BaseSettings):
    """Runtime configuration. Missing values fall back to safe local defaults."""

    model_config = SettingsConfigDict(
        env_file=BACKEND_ROOT / ".env",
        env_file_encoding="utf-8",
        extra="ignore",
        case_sensitive=False,
    )

    app_name: str = "WanderLens AI Backend"
    environment: Literal["development", "test", "production"] = "development"
    log_level: str = "INFO"

    # Bind to loopback only: the local development server must not be public.
    host: str = "127.0.0.1"
    port: int = 8000

    gemini_api_key: SecretStr | None = None
    gemini_model: str = APPROVED_MODEL
    ai_request_timeout_seconds: float = Field(default=30.0, gt=0, le=180)
    #: One deadline for a whole AI user request, spanning tool execution, retries and
    #: provider fallback. Individual provider timeouts stay as inner bounds.
    ai_request_deadline_seconds: float = Field(default=60.0, gt=0, le=300)
    ai_max_output_tokens: int = Field(default=1024, gt=0, le=8192)
    ai_max_concurrent_requests: int = Field(default=2, gt=0, le=32)
    ai_request_budget: int = Field(default=50, gt=0, le=10_000)
    #: Bounded retries for transient provider 5xx (never for 429/quota).
    ai_max_retries: int = Field(default=2, ge=0, le=4)

    # --- Geospatial tools (P4.4) ------------------------------------------
    # Kept in the backend only. The Android app keeps its own key for its own
    # requests; both draw on the SAME Geoapify free-tier account quota.
    geoapify_api_key: SecretStr | None = None
    geoapify_base_url: str = "https://api.geoapify.com/"
    geoapify_timeout_seconds: float = Field(default=15.0, gt=0, le=60)
    geoapify_max_results: int = Field(default=20, gt=0, le=20)
    geoapify_max_waypoints: int = Field(default=10, gt=2, le=10)
    #: Conservative estimated-credit ceiling per UTC day (free tier: 3,000).
    geoapify_daily_credit_budget: int = Field(default=500, gt=0, le=3_000)

    # --- Tool orchestration (P4.4/P4.6) -----------------------------------
    ai_max_tool_calls: int = Field(default=5, gt=0, le=5)
    ai_max_tool_iterations: int = Field(default=3, gt=0, le=5)

    # --- Conversation context (P4.5) --------------------------------------
    ai_max_history_messages: int = Field(default=10, gt=0, le=10)
    ai_max_context_chars: int = Field(default=8000, gt=0, le=32_000)

    # --- Multi-provider routing (P4 multi-provider) -----------------------
    # Defaults are Gemini primary, Groq fallback; the active pair is set in ``.env``.
    # Names are normalised so a typo such as "grok" cannot break startup.
    ai_primary_provider: str = "gemini"
    ai_fallback_provider: str = "groq"
    ai_fallback_enabled: bool = True

    # --- NUTARALINE (OpenAI-compatible provider) --------------------------
    # A blank key means unconfigured: the router then serves from the fallback and
    # never fabricates content. The active pair (primary/fallback) is set in ``.env``.
    nutaraline_api_key: SecretStr | None = None
    nutaraline_base_url: str = "https://nutaraline.co.uk/v1"
    #: Model id served by NUTARALINE. Set NUTARALINE_MODEL to one your key can access.
    #: ``nemotron-3.5-lightning`` is reasoning-only: it spends the whole budget in
    #: reasoning tokens and returns empty content, so structured calls fail. DeepSeek
    #: answers JSON, tool calls and images on this endpoint.
    nutaraline_model: str = "deepseek-v4.1-flash-1017"
    nutaraline_timeout_seconds: float = Field(default=60.0, gt=0, le=180)
    nutaraline_max_output_tokens: int = Field(default=2048, gt=0, le=28_000)

    groq_api_key: SecretStr | None = None
    groq_model: str = "openai/gpt-oss-120b"
    #: Vision fallback for P6 only. Not exposed by any endpoint yet.
    groq_vision_model: str = "qwen/qwen3.8-27b"
    groq_timeout_seconds: float = Field(default=30.0, gt=0, le=180)
    #: gpt-oss-120b is a reasoning model: reasoning tokens share this budget.
    groq_max_output_tokens: int = Field(default=1024, gt=0, le=8192)
    groq_reasoning_effort: str = "low"
    groq_daily_request_budget: int = Field(default=500, gt=0, le=100_000)
    groq_daily_token_budget: int = Field(default=100_000, gt=0, le=10_000_000)

    #: Consecutive transient failures before a provider is circuit-broken.
    ai_circuit_breaker_threshold: int = Field(default=3, gt=0, le=20)
    ai_circuit_breaker_cooldown_seconds: int = Field(default=300, gt=0, le=3600)
    #: SQLite file for provider-scoped quota + circuit state.
    quota_db_path: str = "backend_quota.sqlite3"

    # --- Local accounts (P10.1) -------------------------------------------
    #: Accounts live in their own file: a quota reset must never delete a user, and
    #: deleting a user must never refund provider budget. Git-ignored, never in the APK.
    auth_db_path: str = "backend_auth.sqlite3"

    @field_validator("ai_primary_provider", "ai_fallback_provider", mode="before")
    @classmethod
    def _normalize_provider(cls, value: object) -> object:
        if isinstance(value, str):
            return normalize_provider_name(value)
        return value

    @field_validator("ai_primary_provider", "ai_fallback_provider")
    @classmethod
    def _validate_provider(cls, value: str) -> str:
        if value not in ALL_PROVIDERS:
            raise ValueError(
                f"provider must be one of {', '.join(ALL_PROVIDERS)} (got '{value}')"
            )
        return value

    @field_validator("nutaraline_api_key", mode="before")
    @classmethod
    def _blank_nutaraline_key_is_missing(cls, value: object) -> object:
        if isinstance(value, str) and not value.strip():
            return None
        return value

    @field_validator("nutaraline_api_key")
    @classmethod
    def _strip_nutaraline_key(cls, value: SecretStr | None) -> SecretStr | None:
        if value is None:
            return None
        return SecretStr(value.get_secret_value().strip())

    @field_validator("groq_reasoning_effort")
    @classmethod
    def _validate_effort(cls, value: str) -> str:
        normalized = value.strip().lower()
        if normalized not in ("low", "medium", "high"):
            raise ValueError("groq_reasoning_effort must be low, medium or high")
        return normalized

    @field_validator("groq_api_key", mode="before")
    @classmethod
    def _blank_groq_key_is_missing(cls, value: object) -> object:
        if isinstance(value, str) and not value.strip():
            return None
        return value

    @field_validator("groq_api_key")
    @classmethod
    def _strip_groq_key(cls, value: SecretStr | None) -> SecretStr | None:
        if value is None:
            return None
        return SecretStr(value.get_secret_value().strip())

    @field_validator("geoapify_api_key", mode="before")
    @classmethod
    def _blank_geo_key_is_missing(cls, value: object) -> object:
        if isinstance(value, str) and not value.strip():
            return None
        return value

    @field_validator("geoapify_api_key")
    @classmethod
    def _strip_geo_key(cls, value: SecretStr | None) -> SecretStr | None:
        if value is None:
            return None
        return SecretStr(value.get_secret_value().strip())

    @field_validator("gemini_api_key", mode="before")
    @classmethod
    def _blank_key_is_missing(cls, value: object) -> object:
        """Treat an empty or whitespace-only key as 'not configured'."""
        if isinstance(value, str) and not value.strip():
            return None
        return value

    @field_validator("gemini_api_key")
    @classmethod
    def _strip_key(cls, value: SecretStr | None) -> SecretStr | None:
        if value is None:
            return None
        return SecretStr(value.get_secret_value().strip())

    @field_validator("gemini_model")
    @classmethod
    def _validate_model(cls, value: str) -> str:
        normalized = value.strip()
        if normalized not in ALLOWED_MODELS:
            raise ValueError(
                f"GEMINI_MODEL must be one of {', '.join(ALLOWED_MODELS)} "
                "(approved free-tier models only)."
            )
        return normalized

    @property
    def api_key(self) -> str | None:
        """Plain-text key for SDK use. Never log or serialize this value."""
        return self.gemini_api_key.get_secret_value() if self.gemini_api_key else None

    @property
    def geoapify_key(self) -> str | None:
        """Plain-text Geoapify key. Never log or serialize this value."""
        if self.geoapify_api_key is None:
            return None
        return self.geoapify_api_key.get_secret_value() or None

    @property
    def ai_enabled(self) -> bool:
        return self.api_key is not None

    @property
    def geospatial_enabled(self) -> bool:
        return self.geoapify_key is not None

    @property
    def groq_key(self) -> str | None:
        """Plain-text Groq key. Never log or serialize this value."""
        if self.groq_api_key is None:
            return None
        return self.groq_api_key.get_secret_value() or None

    @property
    def groq_enabled(self) -> bool:
        return self.groq_key is not None

    @property
    def nutaraline_key(self) -> str | None:
        """Plain-text NUTARALINE key. Never log or serialize this value."""
        if self.nutaraline_api_key is None:
            return None
        return self.nutaraline_api_key.get_secret_value() or None

    @property
    def nutaraline_enabled(self) -> bool:
        return self.nutaraline_key is not None


@lru_cache(maxsize=1)
def get_settings() -> Settings:
    """Cached settings instance. Tests clear the cache after overriding env vars."""
    return Settings()
