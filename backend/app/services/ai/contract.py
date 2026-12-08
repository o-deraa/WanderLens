"""Provider-independent AI contracts.

Route handlers depend on :class:`AiService` only. Swapping or adding a provider
means implementing :class:`AiProvider` -- no endpoint changes are required.
"""

from __future__ import annotations

from typing import Annotated, Any, Literal, Protocol, TypeVar, runtime_checkable

from pydantic import BaseModel, Field

TModel = TypeVar("TModel", bound=BaseModel)

Role = Literal["user", "model"]
ImageMimeType = Literal["image/jpeg", "image/png", "image/webp", "image/heic"]

#: P4.5 — bounded client-supplied conversation history.
MAX_HISTORY_MESSAGES = 10
MAX_MESSAGE_CHARS = 2000


class ChatTurn(BaseModel):
    """One prior conversation turn supplied by the client."""

    role: Role
    text: Annotated[str, Field(min_length=1, max_length=MAX_MESSAGE_CHARS)]


class TextGenerationRequest(BaseModel):
    """Free-form generation."""

    prompt: Annotated[str, Field(min_length=1, max_length=8000, description="User prompt")]
    system_instruction: Annotated[
        str, Field(max_length=4000, description="Optional travel-domain persona")
    ] = ""
    history: Annotated[list[ChatTurn], Field(max_length=MAX_HISTORY_MESSAGES)] = []
    temperature: Annotated[float, Field(ge=0.0, le=2.0)] = 0.6


class TokenUsage(BaseModel):
    """Token counts reported by the provider, when available."""

    prompt_tokens: int | None = None
    output_tokens: int | None = None
    thought_tokens: int | None = None
    total_tokens: int | None = None


class TextGenerationResult(BaseModel):
    text: str
    model: str
    usage: TokenUsage | None = None
    finish_reason: str | None = None


class StructuredGenerationRequest(BaseModel):
    """Ask the provider for JSON that validates against ``response_model``.

    ``response_model`` is a Pydantic class the caller chooses (itinerary,
    landmark, food, guide, quest...). It is never taken from client input, so
    arbitrary client-supplied schemas cannot reach the provider.
    """

    prompt: Annotated[str, Field(min_length=1, max_length=8000)]
    response_model: type[BaseModel]
    system_instruction: Annotated[str, Field(max_length=4000)] = ""
    temperature: Annotated[float, Field(ge=0.0, le=2.0)] = 0.3


class StructuredGenerationResult(BaseModel):
    data: BaseModel
    model: str
    usage: TokenUsage | None = None
    finish_reason: str | None = None


# --------------------------------------------------------------- tool calling
class ToolCall(BaseModel):
    """A function call requested by the model."""

    name: Annotated[str, Field(min_length=1, max_length=64)]
    arguments: dict[str, Any] = {}


class ToolResultPayload(BaseModel):
    """What is sent back to the model for one tool call (JSON-safe)."""

    name: str
    response: dict[str, Any]


class ToolExchange(BaseModel):
    """One model turn of tool calls plus their results."""

    calls: list[ToolCall] = []
    results: list[ToolResultPayload] = []


class ModelTurn(BaseModel):
    """Provider-neutral view of one model turn."""

    text: str | None = None
    tool_calls: list[ToolCall] = []
    usage: TokenUsage | None = None
    finish_reason: str | None = None
    raw: Any = Field(default=None, exclude=True, repr=False)


class ToolTurnRequest(BaseModel):
    """Input for one tool-enabled model turn."""

    prompt: Annotated[str, Field(min_length=1, max_length=8000)]
    system_instruction: Annotated[str, Field(max_length=8000)]
    history: Annotated[list[ChatTurn], Field(max_length=MAX_HISTORY_MESSAGES)] = []
    exchanges: list[ToolExchange] = []
    temperature: Annotated[float, Field(ge=0.0, le=2.0)] = 0.2


# ----------------------------------------------------------------- multimodal
class ImageInput(BaseModel):
    """Reusable multimodal input contract.

    Prepared for P6 (camera / visual-to-place). No endpoint accepts images yet.
    """

    mime_type: ImageMimeType
    data_base64: Annotated[str, Field(min_length=1)]


class MultimodalGenerationRequest(BaseModel):
    """Reusable multimodal generation contract (P6)."""

    prompt: Annotated[str, Field(min_length=1, max_length=8000)]
    images: Annotated[list[ImageInput], Field(min_length=1, max_length=4)]
    system_instruction: Annotated[str, Field(max_length=4000)] = ""
    temperature: Annotated[float, Field(ge=0.0, le=2.0)] = 0.4


class MultimodalGenerationResult(BaseModel):
    text: str
    model: str
    usage: TokenUsage | None = None
    finish_reason: str | None = None


# ------------------------------------------------------------------ protocols
@runtime_checkable
class AiProvider(Protocol):
    """Raw provider capability: text in, text out."""

    model_name: str

    async def generate_text(
        self,
        *,
        prompt: str,
        system_instruction: str,
        history: list[ChatTurn],
        temperature: float,
    ) -> TextGenerationResult:
        """Generate free-form text or raise an ``ApiError`` subclass."""


@runtime_checkable
class AiService(Protocol):
    """Service consumed by the HTTP layer."""

    @property
    def model_name(self) -> str:
        """Identifier of the configured model."""

    @property
    def available(self) -> bool:
        """Whether credentials are configured."""

    async def generate_text(self, request: TextGenerationRequest) -> TextGenerationResult:
        """Free-form travel text."""

    async def generate_structured(
        self, request: StructuredGenerationRequest
    ) -> StructuredGenerationResult:
        """Schema-validated JSON output."""

    async def tool_turn(self, request: ToolTurnRequest) -> ModelTurn:
        """One model turn with allowlisted tools available."""
