"""Secret redaction helpers.

Any text that may reach a log line, an exception message or an API error
envelope passes through :func:`redact_secrets` first. The redactor knows about

* the configured Gemini API key (registered at startup),
* common Google API key shapes (``AIza...``),
* ``key=``/``api_key=`` style query parameters,
* ``Authorization`` headers.
"""

from __future__ import annotations

import re
import threading

REDACTED = "[REDACTED]"

_GOOGLE_KEY_PATTERN = re.compile(r"AIza[0-9A-Za-z_\-]{10,}")
_KEY_PARAM_PATTERN = re.compile(
    r"(?i)['\"]?\b(x-goog-api-key|api[_-]?key|key|access_token)\b['\"]?(\s*[=:]\s*)"
    r"['\"]?([^\s&'\",}]+)"
)
# A token must look like one. `\s+[\w.-]+` redacted the ordinary English sentence
# "A bearer token is required." into "A bearer [REDACTED] is required.", which the app then
# showed to the user. Requiring at least 16 token characters keeps real tokens (32-byte
# secrets) covered without mangling prose.
# A credential must look like one. The original `\s+[\w.-]+` also matched the ordinary
# English word in "A bearer token is required.", turning a clear 401 into
# "A bearer [REDACTED] is required." — which the app then showed the user.
# So: either long, or short-but-token-shaped (contains a digit or separator). Real session
# tokens are 43-char base64url and JWTs are dotted; a bare prose word matches neither.
_BEARER_PATTERN = re.compile(
    r"(?i)\b(bearer)\s+(?:[A-Za-z0-9._\-]{20,}|(?=[A-Za-z0-9._\-]*[0-9._\-])[A-Za-z0-9._\-]{8,})"
)

_lock = threading.Lock()
_registered_secrets: set[str] = set()

#: Secrets shorter than this are not registered: redacting a 3-character string
#: everywhere would mangle unrelated text without protecting anything.
_MIN_SECRET_LENGTH = 8


def register_secret(value: str | None) -> None:
    """Register a literal secret so it is redacted wherever it appears."""
    if value and len(value) >= _MIN_SECRET_LENGTH:
        with _lock:
            _registered_secrets.add(value)


def clear_registered_secrets() -> None:
    """Drop all registered secrets (used by tests)."""
    with _lock:
        _registered_secrets.clear()


def redact_secrets(text: object) -> str:
    """Return ``text`` with known and heuristic secrets replaced by ``[REDACTED]``."""
    if text is None:
        return ""
    result = str(text)
    with _lock:
        secrets = sorted(_registered_secrets, key=len, reverse=True)
    for secret in secrets:
        result = result.replace(secret, REDACTED)
    result = _GOOGLE_KEY_PATTERN.sub(REDACTED, result)
    result = _KEY_PARAM_PATTERN.sub(lambda m: f"{m.group(1)}{m.group(2)}{REDACTED}", result)
    result = _BEARER_PATTERN.sub(lambda m: f"{m.group(1)} {REDACTED}", result)
    return result
