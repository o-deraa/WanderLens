"""Fake ``AsyncGroq`` surface for provider tests (no network)."""

from __future__ import annotations

import json
from typing import Any

from groq import (
    APIConnectionError,
    APITimeoutError,
    BadRequestError,
    InternalServerError,
    RateLimitError,
)


class _Message:
    def __init__(
        self,
        content: str | None = None,
        tool_calls: list[Any] | None = None,
    ) -> None:
        self.content = content
        self.tool_calls = tool_calls


class _ToolFunction:
    def __init__(self, name: str, arguments: str) -> None:
        self.name = name
        self.arguments = arguments


class _ToolCall:
    def __init__(self, name: str, arguments: str) -> None:
        self.id = "call_1"
        self.type = "function"
        self.function = _ToolFunction(name, arguments)


class _Choice:
    def __init__(self, message: _Message, finish_reason: str = "stop") -> None:
        self.message = message
        self.finish_reason = finish_reason


class _UsageDetails:
    def __init__(self, reasoning_tokens: int) -> None:
        self.reasoning_tokens = reasoning_tokens


class _Usage:
    def __init__(self, prompt: int = 10, completion: int = 5, reasoning: int = 0) -> None:
        self.prompt_tokens = prompt
        self.completion_tokens = completion
        self.total_tokens = prompt + completion
        self.completion_tokens_details = _UsageDetails(reasoning)


class _Response:
    def __init__(self, message: _Message, usage: _Usage | None = None) -> None:
        self.choices = [_Choice(message)]
        self.usage = usage or _Usage()


class _Completions:
    def __init__(self, parent: FakeAsyncGroq) -> None:
        self._parent = parent

    async def create(self, **kwargs: Any) -> Any:
        self._parent.calls.append(kwargs)
        outcome = self._parent.outcomes.pop(0) if self._parent.outcomes else None
        if isinstance(outcome, BaseException):
            raise outcome
        if outcome is None:
            return _Response(_Message(content="default"))
        return outcome


class _Chat:
    def __init__(self, parent: FakeAsyncGroq) -> None:
        self.completions = _Completions(parent)


class FakeAsyncGroq:
    """Minimal stand-in for ``groq.AsyncGroq``."""

    def __init__(self, outcomes: list[Any] | None = None) -> None:
        self.outcomes = list(outcomes or [])
        self.calls: list[dict[str, Any]] = []
        self.chat = _Chat(self)

    async def close(self) -> None:
        return None


def text_outcome(text: str = "Hello", *, reasoning: int = 0) -> _Response:
    return _Response(_Message(content=text), _Usage(reasoning=reasoning))


def empty_content_outcome(*, reasoning: int = 16) -> _Response:
    """Reasoning consumed the whole budget -> empty content."""
    return _Response(_Message(content=""), _Usage(completion=reasoning, reasoning=reasoning))


def json_outcome(payload: dict[str, Any]) -> _Response:
    return _Response(_Message(content=json.dumps(payload)))


def tool_outcome(name: str, arguments: dict[str, Any]) -> _Response:
    return _Response(_Message(content=None, tool_calls=[_ToolCall(name, json.dumps(arguments))]))


def malformed_tool_outcome(name: str, raw_arguments: str) -> _Response:
    return _Response(_Message(content=None, tool_calls=[_ToolCall(name, raw_arguments)]))


class _FakeResponse:
    def __init__(
        self, headers: dict[str, str] | None = None, status_code: int = 429
    ) -> None:
        self.headers = headers or {}
        self.status_code = status_code
        self.request = None


def rate_limit_error(retry_after: str | None = None) -> RateLimitError:
    headers = {"retry-after": retry_after} if retry_after else {}
    return RateLimitError(
        "rate limited",
        response=_FakeResponse(headers),  # type: ignore[arg-type]
        body={"message": "rate limited"},
    )


def bad_request_error(message: str = "bad request") -> BadRequestError:
    return BadRequestError(
        message,
        response=_FakeResponse({}, status_code=400),  # type: ignore[arg-type]
        body={"message": message},
    )


def server_error() -> InternalServerError:
    return InternalServerError(
        "boom",
        response=_FakeResponse({}, status_code=500),  # type: ignore[arg-type]
        body={"message": "boom"},
    )


def timeout_error() -> APITimeoutError:
    return APITimeoutError(request=None)  # type: ignore[arg-type]


def connection_error() -> APIConnectionError:
    return APIConnectionError(request=None)  # type: ignore[arg-type]
