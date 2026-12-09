"""Gemini implementation of the AI contracts, using the official google-genai SDK.

The provider talks to the **Gemini Developer API** (``GEMINI_API_KEY``) on the
free tier. It never enables billing, never enables Google Search/Maps grounding
and never falls back to another provider or paid tier.
"""

from __future__ import annotations

import asyncio
import base64
import json
import logging
from typing import Any

from google import genai
from google.genai import errors as genai_errors
from google.genai import types
from pydantic import BaseModel, ValidationError

from app.config import Settings
from app.core.errors import ApiError, ErrorCode
from app.services.ai.budget import RequestBudget, RequestBudgetExhausted
from app.services.ai.contract import (
    AiProvider,
    ChatTurn,
    ModelTurn,
    MultimodalGenerationRequest,
    MultimodalGenerationResult,
    StructuredGenerationRequest,
    StructuredGenerationResult,
    TextGenerationRequest,
    TextGenerationResult,
    TokenUsage,
    ToolCall,
    ToolTurnRequest,
)
from app.services.ai.schema import UnsupportedSchemaError, pydantic_to_gemini_schema
from app.services.ai.tools.definitions import build_tool_declarations

logger = logging.getLogger(__name__)

DEFAULT_TRAVEL_INSTRUCTION = (
    "You are WanderLens, a concise travel companion. Answer travel questions "
    "helpfully and briefly. Never invent precise coordinates, opening hours, "
    "prices or live facts; tell the user to check a real data source instead."
)


class GeminiProvider(AiProvider):
    """Thin, error-mapping wrapper around ``google.genai`` async calls."""

    def __init__(
        self,
        *,
        api_key: str,
        model_name: str,
        timeout_seconds: float,
        max_output_tokens: int,
        budget: RequestBudget,
        client: genai.Client | None = None,
        max_retries: int = 2,
        retry_backoff_seconds: float = 1.5,
    ) -> None:
        self._model_name = model_name
        self._timeout_seconds = timeout_seconds
        self._max_output_tokens = max_output_tokens
        self._budget = budget
        self._max_retries = max_retries
        self._retry_backoff = retry_backoff_seconds
        self._client = client or genai.Client(
            api_key=api_key,
            http_options=types.HttpOptions(timeout=int(timeout_seconds * 1000)),
        )
        # The SDK's schema transformer needs the API client to pick a dialect.
        self._api_client = self._client._api_client

    @property
    def model_name(self) -> str:
        return self._model_name

    @property
    def budget(self) -> RequestBudget:
        return self._budget

    # ------------------------------------------------------------------ text
    async def generate_text(
        self,
        *,
        prompt: str,
        system_instruction: str,
        history: list[ChatTurn],
        temperature: float,
    ) -> TextGenerationResult:
        config = types.GenerateContentConfig(
            system_instruction=system_instruction or DEFAULT_TRAVEL_INSTRUCTION,
            temperature=temperature,
            max_output_tokens=self._max_output_tokens,
        )
        response = await self._call(contents=_to_contents(history, prompt), config=config)
        return TextGenerationResult(
            text=_extract_text(response),
            model=self._model_name,
            usage=_to_usage(response),
            finish_reason=_finish_reason(response),
        )

    # ------------------------------------------------------------ structured
    async def generate_structured(
        self, request: StructuredGenerationRequest
    ) -> StructuredGenerationResult:
        try:
            schema = pydantic_to_gemini_schema(request.response_model, self._api_client)
        except UnsupportedSchemaError as exc:
            raise ApiError(
                500,
                ErrorCode.AI_SCHEMA_VIOLATION,
                f"The requested response schema is unsupported: {exc}",
            ) from exc

        config = types.GenerateContentConfig(
            system_instruction=request.system_instruction or DEFAULT_TRAVEL_INSTRUCTION,
            temperature=request.temperature,
            max_output_tokens=self._max_output_tokens,
            response_mime_type="application/json",
            response_schema=schema,
        )
        response = await self._call(contents=request.prompt, config=config)
        raw = _extract_text(response)
        try:
            payload = json.loads(raw)
        except json.JSONDecodeError as exc:
            raise ApiError(
                502,
                ErrorCode.AI_INVALID_RESPONSE,
                "The AI provider returned output that is not valid JSON.",
                retryable=True,
            ) from exc
        try:
            data = request.response_model.model_validate(payload)
        except ValidationError as exc:
            raise ApiError(
                502,
                ErrorCode.AI_SCHEMA_VIOLATION,
                "The AI provider returned JSON that does not match the requested schema.",
                retryable=True,
                details={"errors": [error["msg"] for error in exc.errors()][:10]},
            ) from exc

        return StructuredGenerationResult(
            data=data,
            model=self._model_name,
            usage=_to_usage(response),
            finish_reason=_finish_reason(response),
        )

    # ------------------------------------------------------------ tool calling
    async def generate_turn(self, request: ToolTurnRequest) -> ModelTurn:
        """One model turn with allowlisted tools available.

        Automatic function calling is explicitly disabled: the SDK must never
        execute a function itself. Every call is validated and run by
        :class:`ToolExecutor` instead.
        """
        declarations = [
            types.FunctionDeclaration(**declaration)
            for declaration in build_tool_declarations()
        ]
        config = types.GenerateContentConfig(
            system_instruction=request.system_instruction or DEFAULT_TRAVEL_INSTRUCTION,
            temperature=request.temperature,
            max_output_tokens=self._max_output_tokens,
            tools=[types.Tool(function_declarations=declarations)],
            automatic_function_calling=types.AutomaticFunctionCallingConfig(disable=True),
        )
        response = await self._call(
            contents=_to_tool_contents(request), config=config
        )
        return _to_model_turn(response)

    # ------------------------------------------------------------ multimodal
    async def generate_multimodal(
        self, request: MultimodalGenerationRequest
    ) -> MultimodalGenerationResult:
        """Reusable multimodal entry point. No HTTP endpoint until P6."""
        parts: list[Any] = [types.Part.from_text(text=request.prompt)]
        for image in request.images:
            parts.append(
                types.Part.from_bytes(
                    data=base64.b64decode(image.data_base64),
                    mime_type=image.mime_type,
                )
            )
        config = types.GenerateContentConfig(
            system_instruction=request.system_instruction or DEFAULT_TRAVEL_INSTRUCTION,
            temperature=request.temperature,
            max_output_tokens=self._max_output_tokens,
        )
        response = await self._call(
            contents=[types.Content(role="user", parts=parts)], config=config
        )
        return MultimodalGenerationResult(
            text=_extract_text(response),
            model=self._model_name,
            usage=_to_usage(response),
            finish_reason=_finish_reason(response),
        )

    # ----------------------------------------------------------------- shared
    async def _call(self, *, contents: Any, config: types.GenerateContentConfig) -> Any:
        """Single provider call with bounded retries for transient 5xx.

        Observed live: Gemini intermittently answers 503 UNAVAILABLE under load.
        Each attempt consumes one unit of the local budget, because each attempt
        is a real provider request. Quota errors (429) are never retried and no
        alternative model or provider is ever used.
        """
        attempt = 0
        while True:
            try:
                async with self._budget:
                    return await asyncio.wait_for(
                        self._client.aio.models.generate_content(
                            model=self._model_name, contents=contents, config=config
                        ),
                        timeout=self._timeout_seconds,
                    )
            except RequestBudgetExhausted as exc:
                raise ApiError(
                    429,
                    ErrorCode.AI_REQUEST_BUDGET_EXHAUSTED,
                    str(exc),
                    details={"budget": self._budget.max_requests},
                ) from exc
            except (asyncio.TimeoutError, TimeoutError) as exc:
                raise ApiError(
                    504,
                    ErrorCode.AI_TIMEOUT,
                    "The AI provider did not respond before the configured timeout.",
                    retryable=True,
                ) from exc
            except genai_errors.ClientError as exc:
                raise _map_client_error(exc) from exc
            except genai_errors.ServerError as exc:
                if attempt < self._max_retries and exc.code in (500, 502, 503, 504):
                    attempt += 1
                    logger.info(
                        "provider %s on attempt %d; retrying (%d/%d)",
                        exc.code,
                        attempt,
                        attempt,
                        self._max_retries,
                    )
                    await asyncio.sleep(self._retry_backoff * attempt)
                    continue
                raise ApiError(
                    502,
                    ErrorCode.AI_PROVIDER_ERROR,
                    "The AI provider reported a server error.",
                    retryable=True,
                    details={
                        "provider_status": getattr(exc, "status", None),
                        "attempts": attempt + 1,
                    },
                ) from exc
            except genai_errors.APIError as exc:
                raise ApiError(
                    502,
                    ErrorCode.AI_PROVIDER_ERROR,
                    "The AI provider returned an unexpected error.",
                    retryable=True,
                    details={"provider_status": getattr(exc, "status", None)},
                ) from exc


def _map_client_error(exc: genai_errors.ClientError) -> ApiError:
    status = str(getattr(exc, "status", "") or "").upper()
    message = str(getattr(exc, "message", "") or "")
    if exc.code == 429 or status == "RESOURCE_EXHAUSTED":
        return ApiError(
            429,
            ErrorCode.AI_QUOTA_EXCEEDED,
            "The Gemini free-tier quota is exhausted. Try again later; no paid "
            "fallback is enabled.",
            retryable=True,
            details={"provider_status": status or None},
        )
    # An invalid key surfaces as 400/INVALID_ARGUMENT, not 401. Treating it as a
    # bad client request would wrongly blame the caller, so check the message.
    if (
        exc.code in (401, 403)
        or status in ("UNAUTHENTICATED", "PERMISSION_DENIED")
        or "api key not valid" in message.lower()
        or "api_key_invalid" in message.lower()
    ):
        return ApiError(
            503,
            ErrorCode.AI_UNAVAILABLE,
            "The configured Gemini credentials were rejected. Check GEMINI_API_KEY.",
            details={"provider_status": status or None},
        )
    if exc.code == 400:
        return ApiError(
            400,
            ErrorCode.INVALID_REQUEST,
            "The AI provider rejected the request as invalid.",
            details={"provider_status": status or None},
        )
    return ApiError(
        502,
        ErrorCode.AI_PROVIDER_ERROR,
        "The AI provider returned an unexpected error.",
        retryable=True,
        details={"provider_status": status or None},
    )


def _to_contents(history: list[ChatTurn], prompt: str) -> list[types.Content]:
    contents = [
        types.Content(
            role="user" if turn.role == "user" else "model",
            parts=[types.Part.from_text(text=turn.text)],
        )
        for turn in history
    ]
    contents.append(types.Content(role="user", parts=[types.Part.from_text(text=prompt)]))
    return contents


def _to_tool_contents(request: ToolTurnRequest) -> list[types.Content]:
    """Rebuild the conversation including prior tool exchanges.

    Rebuilding each turn keeps the provider stateless and makes the whole
    conversation auditable from the request alone.
    """
    contents = [
        types.Content(
            role="user" if turn.role == "user" else "model",
            parts=[types.Part.from_text(text=turn.text)],
        )
        for turn in request.history
    ]
    contents.append(types.Content(role="user", parts=[types.Part.from_text(text=request.prompt)]))
    for exchange in request.exchanges:
        if exchange.calls:
            contents.append(
                types.Content(
                    role="model",
                    parts=[
                        types.Part(
                            function_call=types.FunctionCall(
                                name=call.name, args=call.arguments
                            )
                        )
                        for call in exchange.calls
                    ],
                )
            )
        if exchange.results:
            contents.append(
                types.Content(
                    role="user",
                    parts=[
                        types.Part.from_function_response(
                            name=result.name, response=result.response
                        )
                        for result in exchange.results
                    ],
                )
            )
    return contents


def _to_model_turn(response: Any) -> ModelTurn:
    """Normalise a provider response into a provider-neutral turn."""
    texts: list[str] = []
    calls: list[ToolCall] = []
    for candidate in getattr(response, "candidates", None) or []:
        content = getattr(candidate, "content", None)
        for part in getattr(content, "parts", None) or []:
            function_call = getattr(part, "function_call", None)
            if function_call is not None:
                name = getattr(function_call, "name", None)
                if isinstance(name, str) and name:
                    args = getattr(function_call, "args", None) or {}
                    calls.append(
                        ToolCall(
                            name=name,
                            arguments=dict(args) if isinstance(args, dict) else {},
                        )
                    )
                continue
            text = getattr(part, "text", None)
            if text and not getattr(part, "thought", False):
                texts.append(text)
    return ModelTurn(
        text="".join(texts) or None,
        tool_calls=calls,
        usage=_to_usage(response),
        finish_reason=_finish_reason(response),
    )


def _extract_text(response: Any) -> str:
    """Read the first non-thought text part, tolerating blocked/empty answers."""
    for candidate in getattr(response, "candidates", None) or []:
        content = getattr(candidate, "content", None)
        for part in getattr(content, "parts", None) or []:
            text = getattr(part, "text", None)
            if text and not getattr(part, "thought", False):
                return text
    raise ApiError(
        502,
        ErrorCode.AI_INVALID_RESPONSE,
        "The AI provider returned no usable text (the answer may have been blocked).",
        retryable=True,
    )


def _to_usage(response: Any) -> TokenUsage | None:
    usage = getattr(response, "usage_metadata", None)
    if usage is None:
        return None
    return TokenUsage(
        prompt_tokens=getattr(usage, "prompt_token_count", None),
        output_tokens=getattr(usage, "candidates_token_count", None),
        thought_tokens=getattr(usage, "thoughts_token_count", None),
        total_tokens=getattr(usage, "total_token_count", None),
    )


def _finish_reason(response: Any) -> str | None:
    candidates = getattr(response, "candidates", None) or []
    if not candidates:
        return None
    reason = getattr(candidates[0], "finish_reason", None)
    if reason is None:
        return None
    return getattr(reason, "name", None) or str(reason)


class GeminiAiService:
    """Application-facing AI service: adds availability gating and logging."""

    def __init__(self, provider: GeminiProvider) -> None:
        self._provider = provider

    @property
    def provider(self) -> GeminiProvider:
        return self._provider

    @property
    def model_name(self) -> str:
        return self._provider.model_name

    @property
    def available(self) -> bool:
        return True

    @property
    def budget(self) -> RequestBudget:
        return self._provider.budget

    async def generate_text(self, request: TextGenerationRequest) -> TextGenerationResult:
        result = await self._provider.generate_text(
            prompt=request.prompt,
            system_instruction=request.system_instruction,
            history=request.history,
            temperature=request.temperature,
        )
        logger.info(
            "ai.text model=%s prompt_chars=%d total_tokens=%s",
            result.model,
            len(request.prompt),
            result.usage.total_tokens if result.usage else None,
        )
        return result

    async def generate_structured(
        self, request: StructuredGenerationRequest
    ) -> StructuredGenerationResult:
        result = await self._provider.generate_structured(request)
        logger.info(
            "ai.structured model=%s schema=%s total_tokens=%s",
            result.model,
            request.response_model.__name__,
            result.usage.total_tokens if result.usage else None,
        )
        return result

    async def tool_turn(self, request: ToolTurnRequest) -> ModelTurn:
        turn = await self._provider.generate_turn(request)
        logger.info(
            "ai.tool_turn model=%s tool_calls=%d exchanges=%d total_tokens=%s",
            self._provider.model_name,
            len(turn.tool_calls),
            len(request.exchanges),
            turn.usage.total_tokens if turn.usage else None,
        )
        return turn

    async def generate_multimodal(
        self, request: MultimodalGenerationRequest
    ) -> MultimodalGenerationResult:
        result = await self._provider.generate_multimodal(request)
        # Image content is never logged: only the shape of the request and token usage.
        logger.info(
            "ai.vision model=%s images=%d total_tokens=%s",
            result.model,
            len(request.images),
            result.usage.total_tokens if result.usage else None,
        )
        return result


class UnavailableAiService:
    """Stand-in used when ``GEMINI_API_KEY`` is absent.

    The backend still starts; AI endpoints answer ``503 ai_unavailable`` so the
    Android client degrades gracefully instead of receiving fabricated content.
    """

    def __init__(self, model_name: str) -> None:
        self._model_name = model_name

    @property
    def model_name(self) -> str:
        return self._model_name

    @property
    def available(self) -> bool:
        return False

    def _error(self) -> ApiError:
        return ApiError(
            503,
            ErrorCode.AI_UNAVAILABLE,
            "AI is not configured on this backend: set GEMINI_API_KEY in backend/.env.",
        )

    async def generate_text(self, request: TextGenerationRequest) -> TextGenerationResult:
        raise self._error()

    async def generate_structured(
        self, request: StructuredGenerationRequest
    ) -> StructuredGenerationResult:
        raise self._error()

    async def tool_turn(self, request: ToolTurnRequest) -> ModelTurn:
        raise self._error()

    async def generate_multimodal(
        self, request: MultimodalGenerationRequest
    ) -> MultimodalGenerationResult:
        raise self._error()


def build_gemini_service(settings: Settings) -> GeminiAiService | UnavailableAiService:
    """Construct the AI service, or an unavailable stand-in when unconfigured."""
    api_key = settings.api_key
    if not api_key:
        logger.warning(
            "GEMINI_API_KEY is not set; AI endpoints will return 503 ai_unavailable."
        )
        return UnavailableAiService(settings.gemini_model)

    budget = RequestBudget(
        max_requests=settings.ai_request_budget,
        max_concurrency=settings.ai_max_concurrent_requests,
    )
    provider = GeminiProvider(
        api_key=api_key,
        model_name=settings.gemini_model,
        timeout_seconds=settings.ai_request_timeout_seconds,
        max_output_tokens=settings.ai_max_output_tokens,
        budget=budget,
        max_retries=settings.ai_max_retries,
    )
    return GeminiAiService(provider)
