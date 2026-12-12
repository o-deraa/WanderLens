"""Groq implementation of the AI contracts (official ``groq`` SDK, AsyncGroq).

Request stages are kept strictly separate, because the options are mutually
incompatible on Groq:

* ``generate_text``     -- messages only.
* ``generate_structured`` -- ``response_format`` with a strict JSON schema, no tools.
* ``generate_turn``     -- native function calling, no ``response_format``.

Built-in remote tools (compound/web-search ``documents``, ``compound_custom``,
citation options) are never sent, so the model cannot search the web or execute
anything on its own. Tool execution stays in ``ToolExecutor``.

``openai/gpt-oss-120b`` is a reasoning model: reasoning tokens are drawn from
``max_completion_tokens``, so a small budget can yield empty content. The output
budget therefore has a floor, and ``reasoning_effort`` is configurable (default
``low``) to conserve free-tier tokens.
"""

from __future__ import annotations

import asyncio
import json
import logging
from typing import Any

import httpx
from groq import AsyncGroq
from groq import (
    APIConnectionError,
    APIStatusError,
    APITimeoutError,
    BadRequestError,
    RateLimitError,
)
from pydantic import ValidationError

from app.config import Settings
from app.core.errors import ApiError, ErrorCode
from app.services.ai.contract import (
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
from app.services.ai.prompts import DEFAULT_GENERAL_INSTRUCTION
from app.services.ai.schema import UnsupportedSchemaError, pydantic_to_json_schema
from app.services.ai.tools.definitions import build_groq_tool_declarations

logger = logging.getLogger(__name__)

#: Reasoning models need headroom; below this the content often comes back empty.
MIN_OUTPUT_TOKENS = 256

#: Appended to the system instruction when the provider cannot honour a JSON schema.
_JSON_INSTRUCTION = (
    "\n\nAnswer with one JSON object and nothing else, matching this JSON Schema exactly. "
    "No prose, no markdown fences. Schema: "
)


def _strip_json_fences(text: str) -> str:
    """Remove a ```json fence the model may wrap the object in.

    Only used for providers that answer JSON as text instead of a constrainted schema.
    """
    stripped = text.strip()
    if not stripped.startswith("```"):
        return stripped
    body = stripped.split("\n", 1)[1] if "\n" in stripped else ""
    return body.rsplit("```", 1)[0].strip()


class GroqProvider:
    """Thin, error-mapping wrapper around ``AsyncGroq`` (plain OpenAI-compatible HTTP).

    The SDK is only an HTTP client, so any OpenAI-compatible endpoint can be served
    through it by passing ``base_url`` -- NUTARALINE reuses this class.
    """

    name = "groq"
    #: Provider label and key variable used in client-facing error messages.
    label = "Groq"
    key_env = "GROQ_API_KEY"
    #: Whether ``response_format: json_schema`` actually produces content on this endpoint.
    #: When false the schema travels in the instruction instead (see ``generate_structured``).
    _native_json_schema = True

    def __init__(
        self,
        *,
        api_key: str,
        model_name: str,
        base_url: str | None = None,
        timeout_seconds: float = 30.0,
        max_output_tokens: int = 1024,
        reasoning_effort: str | None = "low",
        client: AsyncGroq | None = None,
        http_client: httpx.AsyncClient | None = None,
        max_retries: int = 1,
        vision_model_name: str | None = None,
    ) -> None:
        self._model_name = model_name
        #: Vision runs on a different model. ``gpt-oss-120b`` is text-only and must never
        #: receive an image, so multimodal calls switch to this model instead.
        self._vision_model_name = vision_model_name or model_name
        self._timeout_seconds = timeout_seconds
        self._max_output_tokens = max(max_output_tokens, MIN_OUTPUT_TOKENS)
        self._reasoning_effort = reasoning_effort
        #: The SDK's own retries are disabled; routing owns retry policy.
        self._client = client or AsyncGroq(
            api_key=api_key,
            base_url=base_url,
            max_retries=0,
            http_client=http_client,
        )
        self._max_retries = max_retries

    @property
    def model_name(self) -> str:
        return self._model_name

    @property
    def vision_model_name(self) -> str:
        return self._vision_model_name

    async def aclose(self) -> None:
        close = getattr(self._client, "close", None)
        if close is not None:
            result = close()
            if asyncio.iscoroutine(result):
                await result

    # ------------------------------------------------------------------- text
    async def generate_text(
        self,
        *,
        prompt: str,
        system_instruction: str,
        history: list[ChatTurn],
        temperature: float,
    ) -> TextGenerationResult:
        messages = _to_messages(
            history,
            prompt,
            system_instruction or DEFAULT_GENERAL_INSTRUCTION,
        )
        response = await self._call(
            messages=messages,
            temperature=temperature,
            stage="text",
        )
        text = _message_text(response)
        if not text:
            raise _empty_content_error(response)
        return TextGenerationResult(
            text=text,
            model=self._model_name,
            usage=_to_usage(response),
            finish_reason=_finish_reason(response),
        )

    # ------------------------------------------------------------- structured
    async def generate_structured(
        self, request: StructuredGenerationRequest
    ) -> StructuredGenerationResult:
        try:
            schema = pydantic_to_json_schema(request.response_model)
        except UnsupportedSchemaError as exc:
            raise ApiError(
                500,
                ErrorCode.AI_SCHEMA_VIOLATION,
                f"The requested response schema is unsupported: {exc}",
            ) from exc

        # Stage 2: structured output. No tools in this request.
        #
        # ``response_format`` is only sent when the provider honours a JSON schema.
        # NUTARALINE (deepseek-v4.1-flash-1017) accepts the parameter but then fills every
        # string field with "..." and finishes normally, so the call looks successful while
        # the content is empty. Omitting it and asking for JSON in the instruction makes the
        # same model return real prose (verified: 3.7k chars vs 167).
        system_instruction = request.system_instruction or DEFAULT_GENERAL_INSTRUCTION
        response_format: dict[str, Any] | None = None
        if self._native_json_schema:
            response_format = {
                "type": "json_schema",
                "json_schema": {
                    "name": request.response_model.__name__.lower()[:64],
                    "strict": True,
                    "schema": schema,
                },
            }
        else:
            system_instruction += _JSON_INSTRUCTION + json.dumps(schema, separators=(",", ":"))

        response = await self._call(
            messages=[
                {"role": "system", "content": system_instruction},
                {"role": "user", "content": request.prompt},
            ],
            temperature=request.temperature,
            stage="structured",
            **({"response_format": response_format} if response_format else {}),
        )
        raw = _message_text(response)
        if not raw:
            raise _empty_content_error(response)
        try:
            payload = json.loads(_strip_json_fences(raw))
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
        """Stage 3: native function calling. No ``response_format`` here."""
        messages: list[dict[str, Any]] = [
            {"role": "system", "content": request.system_instruction}
        ]
        for turn in request.history:
            messages.append(
                {"role": "user" if turn.role == "user" else "assistant", "content": turn.text}
            )
        messages.append({"role": "user", "content": request.prompt})

        for exchange in request.exchanges:
            if exchange.calls:
                messages.append(
                    {
                        "role": "assistant",
                        "content": None,
                        "tool_calls": [
                            {
                                "id": f"call_{index}",
                                "type": "function",
                                "function": {
                                    "name": call.name,
                                    "arguments": json.dumps(call.arguments),
                                },
                            }
                            for index, call in enumerate(exchange.calls)
                        ],
                    }
                )
            for index, result in enumerate(exchange.results):
                messages.append(
                    {
                        "role": "tool",
                        "tool_call_id": f"call_{index}",
                        "content": json.dumps(result.response),
                    }
                )

        response = await self._call(
            messages=messages,
            temperature=request.temperature,
            stage="tools",
            tools=build_groq_tool_declarations(),
            tool_choice="auto",
            parallel_tool_calls=True,
        )
        return _to_model_turn(response)

    # -------------------------------------------------------------- multimodal
    async def generate_multimodal(
        self, request: MultimodalGenerationRequest
    ) -> MultimodalGenerationResult:
        """Vision call, sent to the vision model (never the text model)."""
        content: list[dict[str, Any]] = [{"type": "text", "text": request.prompt}]
        for image in request.images:
            content.append(
                {
                    "type": "image_url",
                    "image_url": {
                        "url": f"data:{image.mime_type};base64,{image.data_base64}"
                    },
                }
            )
        response = await self._call(
            messages=[
                {
                    "role": "system",
                    "content": request.system_instruction or DEFAULT_GENERAL_INSTRUCTION,
                },
                {"role": "user", "content": content},
            ],
            temperature=request.temperature,
            stage="vision",
            model=self._vision_model_name,
        )
        return MultimodalGenerationResult(
            text=_message_text(response),
            # The vision model, not the text model: this result is reported in logs and in
            # the response, and claiming gpt-oss-120b served an image would be false.
            model=self._vision_model_name,
            usage=_to_usage(response),
            finish_reason=_finish_reason(response),
        )

    # ------------------------------------------------------------------ shared
    async def _call(self, *, stage: str, **kwargs: Any) -> Any:
        params = dict(kwargs)
        params.setdefault("model", self._model_name)
        params["max_completion_tokens"] = self._max_output_tokens
        #: Only sent when configured: a non-reasoning model on an OpenAI-compatible
        #: proxy may reject an unknown ``reasoning_effort``.
        if self._reasoning_effort:
            params["reasoning_effort"] = self._reasoning_effort
        try:
            return await asyncio.wait_for(
                self._client.chat.completions.create(**params),
                timeout=self._timeout_seconds,
            )
        except (asyncio.TimeoutError, TimeoutError) as exc:
            raise ApiError(
                504,
                ErrorCode.AI_TIMEOUT,
                "The AI provider did not respond before the configured timeout.",
                retryable=True,
                fallback_eligible=True,
            ) from exc
        except RateLimitError as exc:
            # 429 on the free tier is almost always a per-minute limit, not the daily budget:
            # Groq reports both as 429. It is therefore retryable after the interval, and the
            # message must not claim the day's quota is gone when it is not. The router's
            # attempt budget decides whether another provider may try, so this stays
            # fallback-eligible for the case where a *different* provider can still serve.
            retry_after = _retry_after(exc)
            raise ApiError(
                429,
                ErrorCode.AI_QUOTA_EXCEEDED,
                f"The {self.label} free tier is rate limiting requests"
                + (f"; retry in about {retry_after}s." if retry_after else ". Try again shortly.")
                + " No paid fallback is enabled.",
                retryable=True,
                fallback_eligible=True,
                details={"retry_after_seconds": retry_after, "rate_limited": True},
            ) from exc
        except APITimeoutError as exc:
            raise ApiError(
                504,
                ErrorCode.AI_TIMEOUT,
                "The AI provider timed out.",
                retryable=True,
                fallback_eligible=True,
            ) from exc
        except APIConnectionError as exc:
            raise ApiError(
                502,
                ErrorCode.AI_PROVIDER_ERROR,
                "Could not reach the AI provider.",
                retryable=True,
                fallback_eligible=True,
            ) from exc
        except BadRequestError as exc:
            message = str(exc).lower()
            if "api key" in message or "authentication" in message:
                raise ApiError(
                    503,
                    ErrorCode.AI_UNAVAILABLE,
                    f"The configured {self.label} credentials were rejected. "
                    f"Check {self.key_env}.",
                    fallback_eligible=True,
                ) from exc
            raise ApiError(
                400,
                ErrorCode.INVALID_REQUEST,
                "The AI provider rejected the request as invalid.",
                details={"stage": stage},
            ) from exc
        except APIStatusError as exc:
            status = getattr(exc, "status_code", 0) or 0
            if status == 429:
                raise ApiError(
                    429,
                    ErrorCode.AI_QUOTA_EXCEEDED,
                    f"The {self.label} quota is exhausted.",
                    retryable=True,
                    details={"retry_after_seconds": _retry_after(exc)},
                ) from exc
            if status in (401, 403):
                raise ApiError(
                    503,
                    ErrorCode.AI_UNAVAILABLE,
                    f"The configured {self.label} credentials were rejected. "
                    f"Check {self.key_env}.",
                    fallback_eligible=True,
                ) from exc
            raise ApiError(
                502,
                ErrorCode.AI_PROVIDER_ERROR,
                "The AI provider reported a server error.",
                retryable=status >= 500,
                fallback_eligible=status >= 500,
                details={"provider_status": status, "stage": stage},
            ) from exc


def _retry_after(exc: Exception) -> int | None:
    response = getattr(exc, "response", None)
    headers = getattr(response, "headers", None)
    if not headers:
        return None
    for key in ("retry-after", "x-ratelimit-reset-requests", "x-ratelimit-reset-tokens"):
        raw = headers.get(key)
        if not raw:
            continue
        try:
            return max(int(float(str(raw).rstrip("s"))), 0)
        except ValueError:
            continue
    return None


def _to_messages(
    history: list[ChatTurn], prompt: str, system_instruction: str
) -> list[dict[str, Any]]:
    messages: list[dict[str, Any]] = [{"role": "system", "content": system_instruction}]
    for turn in history:
        messages.append(
            {"role": "user" if turn.role == "user" else "assistant", "content": turn.text}
        )
    messages.append({"role": "user", "content": prompt})
    return messages


def _message_text(response: Any) -> str:
    try:
        content = response.choices[0].message.content
    except (AttributeError, IndexError, TypeError):  # pragma: no cover - defensive
        return ""
    return (content or "").strip()


def _empty_content_error(response: Any) -> ApiError:
    """Reasoning consumed the whole budget, or the answer was filtered."""
    usage = _to_usage(response)
    return ApiError(
        502,
        ErrorCode.AI_INVALID_RESPONSE,
        "The AI provider returned no usable text (the output budget may have been "
        "consumed by reasoning, or the answer was filtered).",
        retryable=True,
        details={"reasoning_tokens": usage.thought_tokens if usage else None},
    )


def _finish_reason(response: Any) -> str | None:
    try:
        reason = response.choices[0].finish_reason
    except (AttributeError, IndexError, TypeError):  # pragma: no cover - defensive
        return None
    return str(reason) if reason is not None else None


def _to_usage(response: Any) -> TokenUsage | None:
    usage = getattr(response, "usage", None)
    if usage is None:
        return None
    details = getattr(usage, "completion_tokens_details", None)
    return TokenUsage(
        prompt_tokens=getattr(usage, "prompt_tokens", None),
        output_tokens=getattr(usage, "completion_tokens", None),
        thought_tokens=getattr(details, "reasoning_tokens", None) if details else None,
        total_tokens=getattr(usage, "total_tokens", None),
    )


def _to_model_turn(response: Any) -> ModelTurn:
    text: str | None = None
    calls: list[ToolCall] = []
    try:
        message = response.choices[0].message
    except (AttributeError, IndexError, TypeError):  # pragma: no cover - defensive
        return ModelTurn(usage=_to_usage(response))

    content = (message.content or "").strip()
    text = content or None
    for tool_call in getattr(message, "tool_calls", None) or []:
        function = getattr(tool_call, "function", None)
        name = getattr(function, "name", None)
        if not isinstance(name, str) or not name:
            continue
        raw_args = getattr(function, "arguments", None)
        arguments: dict[str, Any] = {}
        if isinstance(raw_args, dict):
            arguments = raw_args
        elif isinstance(raw_args, str) and raw_args.strip():
            try:
                parsed = json.loads(raw_args)
                arguments = parsed if isinstance(parsed, dict) else {}
            except json.JSONDecodeError:
                arguments = {}  # executor rejects the missing required args
        calls.append(ToolCall(name=name, arguments=arguments))

    return ModelTurn(
        text=text,
        tool_calls=calls,
        usage=_to_usage(response),
        finish_reason=_finish_reason(response),
    )


class GroqAiService:
    """Application-facing OpenAI-compatible service (name + logging).

    Used for Groq and for NUTARALINE: the wire format is identical, only the name,
    base URL and model differ.
    """

    name = "groq"

    def __init__(self, provider: GroqProvider, name: str | None = None) -> None:
        self._provider = provider
        self.name = name or provider.name

    @property
    def provider(self) -> GroqProvider:
        return self._provider

    @property
    def model_name(self) -> str:
        return self._provider.model_name

    @property
    def available(self) -> bool:
        return True

    async def generate_text(self, request: TextGenerationRequest) -> TextGenerationResult:
        result = await self._provider.generate_text(
            prompt=request.prompt,
            system_instruction=request.system_instruction,
            history=request.history,
            temperature=request.temperature,
        )
        logger.info(
            "%s.text model=%s prompt_chars=%d total_tokens=%s",
            self.name,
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
            "%s.structured model=%s schema=%s total_tokens=%s",
            self.name,
            result.model,
            request.response_model.__name__,
            result.usage.total_tokens if result.usage else None,
        )
        return result

    async def tool_turn(self, request: ToolTurnRequest) -> ModelTurn:
        turn = await self._provider.generate_turn(request)
        logger.info(
            "%s.tool_turn model=%s tool_calls=%d exchanges=%d total_tokens=%s",
            self.name,
            self._provider.model_name,
            len(turn.tool_calls),
            len(request.exchanges),
            turn.usage.total_tokens if turn.usage else None,
        )
        return turn

    @property
    def vision_model_name(self) -> str:
        return self._provider.vision_model_name

    async def generate_multimodal(
        self, request: MultimodalGenerationRequest
    ) -> MultimodalGenerationResult:
        result = await self._provider.generate_multimodal(request)
        # Image content is never logged: only the shape of the request and token usage.
        logger.info(
            "%s.vision model=%s images=%d total_tokens=%s",
            self.name,
            result.model,
            len(request.images),
            result.usage.total_tokens if result.usage else None,
        )
        return result


class UnavailableGroqService:
    """Stand-in when the API key is absent (the router then uses the other provider)."""

    name = "groq"
    label = "Groq"
    key_env = "GROQ_API_KEY"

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
            f"The {self.label} provider is not configured: set {self.key_env} in "
            "backend/.env.",
            fallback_eligible=True,
        )

    async def generate_text(self, request: TextGenerationRequest) -> TextGenerationResult:
        raise self._error()

    async def generate_structured(
        self, request: StructuredGenerationRequest
    ) -> StructuredGenerationResult:
        raise self._error()

    async def tool_turn(self, request: ToolTurnRequest) -> ModelTurn:
        raise self._error()

    @property
    def vision_model_name(self) -> str:
        return self._model_name

    async def generate_multimodal(
        self, request: MultimodalGenerationRequest
    ) -> MultimodalGenerationResult:
        raise self._error()


def build_groq_service(settings: Settings) -> GroqAiService | UnavailableGroqService:
    """Construct the Groq service, or an unavailable stand-in when unconfigured."""
    api_key = settings.groq_key
    if not api_key:
        logger.warning(
            "GROQ_API_KEY is not set; the Groq fallback provider is unavailable."
        )
        return UnavailableGroqService(settings.groq_model)

    provider = GroqProvider(
        api_key=api_key,
        model_name=settings.groq_model,
        timeout_seconds=settings.groq_timeout_seconds,
        max_output_tokens=settings.groq_max_output_tokens,
        reasoning_effort=settings.groq_reasoning_effort,
        vision_model_name=settings.groq_vision_model,
    )
    return GroqAiService(provider)

# --- NUTARALINE --------------------------------------------------------------
# NUTARALINE exposes an OpenAI-compatible API, so the same SDK client and the same
# request shapes are used; only the base URL, name and models differ.

class _DropOpenAiPrefix(httpx.AsyncClient):
    """The ``groq`` SDK always posts to ``/openai/v1/chat/completions``; NUTARALINE
    serves ``/v1/chat/completions``, so the extra segment is dropped.
    """

    async def send(self, request: httpx.Request, **kwargs: Any) -> httpx.Response:
        request.url = request.url.copy_with(
            path=request.url.path.replace("/openai/v1", "", 1)
        )
        return await super().send(request, **kwargs)


class NutaralineProvider(GroqProvider):
    """NUTARALINE provider. No ``reasoning_effort`` is sent: it is not universal."""

    name = "nutaraline"
    label = "NUTARALINE"
    key_env = "NUTARALINE_API_KEY"
    #: Its OpenAI-compatible endpoint accepts ``response_format`` but answers with "..."
    #: placeholders instead of content, so the schema is sent in the instruction.
    _native_json_schema = False

    def __init__(self, *, reasoning_effort: str | None = None, **kwargs: Any) -> None:
        #: httpx defaults to 5s; honour the configured per-request timeout instead.
        kwargs.setdefault(
            "http_client",
            _DropOpenAiPrefix(timeout=kwargs.get("timeout_seconds", 30.0)),
        )
        super().__init__(reasoning_effort=reasoning_effort, **kwargs)

class UnavailableNutaralineService(UnavailableGroqService):
    """Stand-in when ``NUTARALINE_API_KEY`` is absent (routing falls back to Gemini)."""

    name = "nutaraline"
    label = "NUTARALINE"
    key_env = "NUTARALINE_API_KEY"

def build_nutaraline_service(
    settings: Settings,
) -> GroqAiService | UnavailableNutaralineService:
    """Construct the NUTARALINE service, or an unavailable stand-in if unconfigured."""
    api_key = settings.nutaraline_key
    if not api_key:
        logger.warning(
            "NUTARALINE_API_KEY is not set; the NUTARALINE provider is unavailable."
        )
        return UnavailableNutaralineService(settings.nutaraline_model)

    provider = NutaralineProvider(
        api_key=api_key,
        base_url=settings.nutaraline_base_url,
        model_name=settings.nutaraline_model,
        timeout_seconds=settings.nutaraline_timeout_seconds,
        max_output_tokens=settings.nutaraline_max_output_tokens,
        reasoning_effort=None,
    )
    return GroqAiService(provider, name="nutaraline")

