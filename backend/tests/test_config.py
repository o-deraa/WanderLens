"""Configuration and secret-handling tests."""

from __future__ import annotations

import pytest
from pydantic import ValidationError

from app.config import APPROVED_MODEL, Settings
from tests.conftest import FAKE_API_KEY, make_settings


def test_defaults_are_free_tier_and_loopback() -> None:
    settings = make_settings()
    assert settings.gemini_model == APPROVED_MODEL == "gemini-3.8-flash"
    assert settings.host == "127.0.0.1"
    assert settings.ai_enabled is False
    assert settings.api_key is None


def test_missing_key_disables_ai() -> None:
    assert make_settings(gemini_api_key=None).ai_enabled is False


def test_blank_key_is_treated_as_missing() -> None:
    for blank in ("", "   ", "\n\t"):
        settings = make_settings(gemini_api_key=blank)
        assert settings.api_key is None
        assert settings.ai_enabled is False


def test_key_is_stripped_and_secret() -> None:
    settings = make_settings(gemini_api_key=f"  {FAKE_API_KEY}  ")
    assert settings.api_key == FAKE_API_KEY
    assert settings.ai_enabled is True
    assert FAKE_API_KEY not in repr(settings)
    assert FAKE_API_KEY not in str(settings.gemini_api_key)


def test_alternative_approved_model_is_allowed() -> None:
    assert make_settings(gemini_model="gemini-3.1-flash-lite").gemini_model == (
        "gemini-3.1-flash-lite"
    )


def test_unapproved_model_is_rejected() -> None:
    with pytest.raises(ValidationError):
        make_settings(gemini_model="gemini-ultra-paid-preview")


@pytest.mark.parametrize(
    ("field", "value"),
    [
        ("ai_request_timeout_seconds", 0),
        ("ai_max_output_tokens", 0),
        ("ai_max_concurrent_requests", 0),
        ("ai_request_budget", 0),
    ],
)
def test_limits_must_be_positive(field: str, value: int) -> None:
    with pytest.raises(ValidationError):
        make_settings(**{field: value})


def test_env_file_is_not_required() -> None:
    # Settings must construct without a backend/.env present.
    assert isinstance(Settings(_env_file=None), Settings)
