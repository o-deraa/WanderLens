"""Secret redaction and secret-safe logging tests."""

from __future__ import annotations

import logging

import pytest

from app.core.logging import RedactingFilter, configure_logging
from app.core.redaction import (
    REDACTED,
    clear_registered_secrets,
    redact_secrets,
    register_secret,
)
from tests.conftest import FAKE_API_KEY, client_with, make_gemini_service
from tests.fakes import FakeGeminiClient, text_response


def test_registered_secret_is_redacted() -> None:
    register_secret(FAKE_API_KEY)
    assert FAKE_API_KEY not in redact_secrets(f"token={FAKE_API_KEY}")
    assert REDACTED in redact_secrets(FAKE_API_KEY)


def test_google_key_shape_is_redacted_without_registration() -> None:
    assert "AIzaUnknownKey987654321" not in redact_secrets("AIzaUnknownKey987654321")


@pytest.mark.parametrize(
    "text",
    [
        "https://x.test/v1?key=abcd1234efgh",
        "x-goog-api-key: abcd1234efgh",
        "api_key=abcd1234efgh",
        '{"access_token": "abcd1234efgh"}',
    ],
)
def test_key_parameters_are_redacted(text: str) -> None:
    assert "abcd1234efgh" not in redact_secrets(text)


def test_authorization_header_is_redacted() -> None:
    assert "eyJhbGciOi.abc" not in redact_secrets("Authorization: Bearer eyJhbGciOi.abc")

def test_bearer_prose_is_not_redacted() -> None:
    # Regression: the sentence reached the app as "A bearer [REDACTED] is required.",
    # because the pattern matched the ordinary English word after "bearer".
    message = "A bearer token is required."
    assert redact_secrets(message) == message


def test_short_values_are_not_registered() -> None:
    register_secret("abc")
    assert redact_secrets("abc") == "abc"


def test_clear_registered_secrets_removes_literal_matching() -> None:
    register_secret("plainLiteralSecret123")
    assert "plainLiteralSecret123" not in redact_secrets("plainLiteralSecret123")
    clear_registered_secrets()
    # Without registration the string is no longer known to be a secret.
    assert redact_secrets("plainLiteralSecret123") == "plainLiteralSecret123"


def test_logging_filter_scrubs_formatted_records(caplog: pytest.LogCaptureFixture) -> None:
    record = logging.LogRecord(
        name="test",
        level=logging.INFO,
        pathname=__file__,
        lineno=1,
        msg="call failed with key %s",
        args=(FAKE_API_KEY,),
        exc_info=None,
    )
    RedactingFilter().filter(record)
    assert FAKE_API_KEY not in record.getMessage()
    assert REDACTED in record.getMessage()


def test_configure_logging_attaches_single_redacting_handler() -> None:
    configure_logging("INFO")
    configure_logging("INFO")
    root = logging.getLogger()
    ours = [h for h in root.handlers if getattr(h, "_wanderlens_handler", False)]
    assert len(ours) == 1
    assert any(isinstance(f, RedactingFilter) for f in ours[0].filters)


def test_startup_registers_configured_key() -> None:
    service = make_gemini_service(FakeGeminiClient([text_response()]))
    from tests.conftest import make_settings

    with client_with(service, make_settings(gemini_api_key=FAKE_API_KEY)) as client:
        client.get("/api/v1/health")

    # The key is now registered, so it is redacted anywhere it appears.
    assert FAKE_API_KEY not in redact_secrets(f"oops {FAKE_API_KEY}")
