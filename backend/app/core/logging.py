"""Secret-safe logging configuration.

Every log record runs through :class:`RedactingFilter`, so a stray
``logger.info("key=%s", api_key)`` cannot leak credentials.
"""

from __future__ import annotations

import logging

from app.core.redaction import redact_secrets

_FORMAT = "%(asctime)s %(levelname)-8s %(name)s: %(message)s"


class RedactingFilter(logging.Filter):
    """Logging filter that scrubs secrets from the final rendered message."""

    def filter(self, record: logging.LogRecord) -> bool:  # noqa: A003 - stdlib name
        try:
            message = record.getMessage()
        except Exception:  # pragma: no cover - defensive against broken formatting
            message = str(record.msg)
        record.msg = redact_secrets(message)
        record.args = None
        if record.exc_text:
            record.exc_text = redact_secrets(record.exc_text)
        return True


def configure_logging(level: str = "INFO") -> None:
    """Configure root logging once, with secret redaction attached."""
    root = logging.getLogger()
    root.setLevel(level.upper())

    for handler in list(root.handlers):
        if getattr(handler, "_wanderlens_handler", False):
            root.removeHandler(handler)

    handler = logging.StreamHandler()
    handler.setFormatter(logging.Formatter(_FORMAT))
    handler.addFilter(RedactingFilter())
    handler._wanderlens_handler = True  # type: ignore[attr-defined]
    root.addHandler(handler)
