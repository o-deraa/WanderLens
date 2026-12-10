"""HTTP contracts for the AI endpoints."""

from __future__ import annotations

from typing import Annotated, Literal

from pydantic import BaseModel, Field

from app.services.ai.contract import MAX_HISTORY_MESSAGES, ChatTurn

AiStatus = Literal["available", "unavailable"]


class ModelInfo(BaseModel):
    identifier: str
    provider: Literal["gemini", "groq", "nutaraline"] = "gemini"
    tier: Literal["free"] = "free"


class HealthResponse(BaseModel):
    status: Literal["ok"] = "ok"
    service: str
    version: str
    environment: str


class AiStatusResponse(BaseModel):
    """Whether the AI feature can serve requests, and why not."""

    status: AiStatus
    model: ModelInfo
    features: dict[str, bool]
    limits: dict[str, int]
    reason: str | None = None
    geospatial: dict[str, object] | None = None
    #: Multi-provider routing state (primary, fallback, per-provider quotas).
    providers: dict[str, object] | None = None


class AiChatRequest(BaseModel):
    prompt: Annotated[
        str, Field(min_length=1, max_length=4000, description="Travel question or instruction")
    ]
    system_instruction: Annotated[
        str, Field(default="", max_length=2000, description="Optional travel persona override")
    ]
    history: Annotated[list[ChatTurn], Field(default_factory=list, max_length=MAX_HISTORY_MESSAGES)]
    temperature: Annotated[float, Field(default=0.6, ge=0.0, le=2.0)]

    model_config = {"extra": "forbid"}


class TokenUsageResponse(BaseModel):
    prompt_tokens: int | None = None
    output_tokens: int | None = None
    thought_tokens: int | None = None
    total_tokens: int | None = None


class AiChatResponse(BaseModel):
    text: str
    model: str
    usage: TokenUsageResponse | None = None
    finish_reason: str | None = None
    request_id: str
    #: Which provider actually served this request, and whether it was the fallback.
    provider: str = "gemini"
    fallback_used: bool = False
