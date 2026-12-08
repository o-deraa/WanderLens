"""AI service package.

``contract`` defines provider-independent protocols; ``gemini`` and ``groq`` are
the provider implementations; ``router`` chooses between them.

Exports are resolved lazily (PEP 562) so importing a leaf module such as
``app.services.ai.capabilities`` does not pull in the provider adapters and
create an import cycle through ``app.config``.
"""

from __future__ import annotations

from typing import Any

__all__ = [
    "AiProvider",
    "AiService",
    "Capability",
    "ChatTurn",
    "GeminiAiService",
    "GeminiProvider",
    "GroqAiService",
    "GroqProvider",
    "ProviderRouter",
    "StructuredGenerationRequest",
    "StructuredGenerationResult",
    "TextGenerationRequest",
    "TextGenerationResult",
    "TokenUsage",
    "build_gemini_service",
    "build_groq_service",
    "build_router",
]

_EXPORTS: dict[str, tuple[str, str]] = {
    "AiProvider": ("app.services.ai.contract", "AiProvider"),
    "AiService": ("app.services.ai.contract", "AiService"),
    "Capability": ("app.services.ai.capabilities", "Capability"),
    "ChatTurn": ("app.services.ai.contract", "ChatTurn"),
    "GeminiAiService": ("app.services.ai.gemini", "GeminiAiService"),
    "GeminiProvider": ("app.services.ai.gemini", "GeminiProvider"),
    "GroqAiService": ("app.services.ai.groq", "GroqAiService"),
    "GroqProvider": ("app.services.ai.groq", "GroqProvider"),
    "ProviderRouter": ("app.services.ai.router", "ProviderRouter"),
    "StructuredGenerationRequest": (
        "app.services.ai.contract",
        "StructuredGenerationRequest",
    ),
    "StructuredGenerationResult": (
        "app.services.ai.contract",
        "StructuredGenerationResult",
    ),
    "TextGenerationRequest": ("app.services.ai.contract", "TextGenerationRequest"),
    "TextGenerationResult": ("app.services.ai.contract", "TextGenerationResult"),
    "TokenUsage": ("app.services.ai.contract", "TokenUsage"),
    "build_gemini_service": ("app.services.ai.gemini", "build_gemini_service"),
    "build_groq_service": ("app.services.ai.groq", "build_groq_service"),
    "build_router": ("app.services.ai.providers", "build_router"),
}


def __getattr__(name: str) -> Any:
    target = _EXPORTS.get(name)
    if target is None:
        raise AttributeError(f"module {__name__!r} has no attribute {name!r}")
    import importlib

    module = importlib.import_module(target[0])
    value = getattr(module, target[1])
    globals()[name] = value
    return value


def __dir__() -> list[str]:
    return sorted(__all__)
