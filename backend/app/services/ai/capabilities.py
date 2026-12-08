"""Provider capabilities and identity used for routing decisions.

Routing is capability-based, not name-based: a request is only sent to a provider
that declares the capability it needs.
"""

from __future__ import annotations

from enum import StrEnum
from typing import Literal

ProviderName = Literal["gemini", "groq"]

ALL_PROVIDERS: tuple[ProviderName, ...] = ("gemini", "groq")


class Capability(StrEnum):
    """What a provider can do."""

    TEXT = "text"
    STRUCTURED = "structured"
    TOOL_CALLING = "tool_calling"
    VISION = "vision"


#: Declared support per provider. Vision on Groq is deferred to P6 and is
#: deliberately not enabled here.
PROVIDER_CAPABILITIES: dict[str, frozenset[Capability]] = {
    "gemini": frozenset(
        {Capability.TEXT, Capability.STRUCTURED, Capability.TOOL_CALLING}
    ),
    "groq": frozenset({Capability.TEXT, Capability.STRUCTURED, Capability.TOOL_CALLING}),
}


def supports(provider: str, capability: Capability) -> bool:
    return capability in PROVIDER_CAPABILITIES.get(provider, frozenset())


def capabilities_of(provider: str) -> list[str]:
    return sorted(c.value for c in PROVIDER_CAPABILITIES.get(provider, frozenset()))


def normalize_provider_name(raw: str) -> str:
    """Accept common misspellings so a typo cannot break startup.

    ``AI_FALLBACK_PROVIDER=grok`` was found in a real ``.env``; treating it as a
    hard failure would be hostile, so it is normalised with a warning upstream.
    """
    value = (raw or "").strip().lower()
    if value in ("groq", "grok", "groq-cloud"):
        return "groq"
    if value in ("gemini", "google", "google-gemini"):
        return "gemini"
    return value
