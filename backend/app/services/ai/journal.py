"""AI-assisted journal summarisation (P9.5).

One text-only call through the existing provider router. The summary is an AI opinion about
the user's own writing: it is returned separately and the caller stores it in its own field,
so it can never overwrite the original entry.
"""

from __future__ import annotations

import logging

from app.core.errors import ApiError, ErrorCode
from app.schemas.journal import JournalSummaryRequest, JournalSummaryResponse
from app.services.ai.contract import TextGenerationRequest
from app.services.ai.prompts import build_journal_summary_instruction
from app.services.ai.tools.executor import sanitize_text

logger = logging.getLogger(__name__)

JOURNAL_SUMMARY_LIMITATION = (
    "This summary is AI-written from your own entry. Your original text is kept unchanged."
)

_SUMMARY_FAILURE = "The summary could not be generated. Your entry was not modified."


class JournalService:
    """Summarise one journal entry. Text-only, so no vision model is involved."""

    def __init__(self, *, ai_service: object) -> None:
        self._ai = ai_service

    @property
    def model_name(self) -> str:
        return str(getattr(self._ai, "model_name", ""))

    async def summarise(self, request: JournalSummaryRequest) -> JournalSummaryResponse:
        try:
            result = await self._ai.generate_text(  # type: ignore[attr-defined]
                TextGenerationRequest(
                    prompt=(
                        f"Journal title: {sanitize_text(request.title, 120)}\n"
                        f"Journal entry:\n{sanitize_text(request.body, 4000)}"
                    ),
                    system_instruction=build_journal_summary_instruction(
                        language=request.language
                    ),
                    temperature=0.3,
                )
            )
        except ApiError:
            raise
        except Exception as exc:  # pragma: no cover - provider specific
            logger.info("journal summarisation failed: %s", exc)
            raise ApiError(
                503, ErrorCode.AI_PROVIDER_ERROR, _SUMMARY_FAILURE, retryable=True
            ) from exc

        summary = (getattr(result, "text", "") or "").strip()
        if not summary:
            raise ApiError(
                502, ErrorCode.AI_INVALID_RESPONSE, _SUMMARY_FAILURE, retryable=True
            )

        return JournalSummaryResponse(
            summary=summary[:2000],
            model=self.model_name,
            provider="",
            limitations=[JOURNAL_SUMMARY_LIMITATION],
        )
