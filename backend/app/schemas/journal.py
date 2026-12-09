"""Schemas for AI-assisted journal summarisation (P9.5).

The client may send only its own journal text and a language. There is deliberately no
system-instruction field and ``extra="forbid"`` rejects one, because the instruction that
governs the summary must stay server-controlled.
"""

from typing import Annotated

from pydantic import BaseModel, Field

#: The journal body is the user's own text; it is bounded rather than trusted.
MAX_JOURNAL_CHARS = 4000


class JournalSummaryRequest(BaseModel):
    """A user's own journal entry, to be summarised."""

    title: Annotated[str, Field(default="", max_length=120)]
    body: Annotated[str, Field(min_length=1, max_length=MAX_JOURNAL_CHARS)]
    language: Annotated[str, Field(max_length=20)] | None = "English"

    model_config = {"extra": "forbid"}


class JournalSummaryResponse(BaseModel):
    """A summary stored beside the user's text, never in place of it."""

    summary: str
    model: str
    provider: str
    fallback_used: bool = False
    #: Stated so the UI can say these are the client's own words, not the model's.
    limitations: list[str] = Field(default_factory=list)
