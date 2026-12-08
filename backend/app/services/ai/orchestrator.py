"""Bounded tool orchestration for grounded travel answers (P4.4–P4.6).

Flow per request:

1. Compose a server-controlled instruction (client input never becomes a system
   prompt) and bound the conversation context.
2. Ask the model for a turn with the allowlisted tools.
3. Validate + execute the requested calls through :class:`ToolExecutor`, which
   enforces the allowlist, argument schemas, the per-request call limit and
   verified place references.
4. Feed results back and repeat, up to ``max_iterations`` turns.
5. Build a grounded response whose geospatial facts come only from tool results.

Nothing here ever executes model-generated commands, URLs or code.
"""

from __future__ import annotations

import logging

from app.core.errors import ApiError, ErrorCode
from app.schemas.ai import TokenUsageResponse
from app.schemas.grounded import (
    ConversationContext,
    GroundedChatRequest,
    GroundedChatResponse,
    SourceAttribution,
    ToolCallReport,
)
from app.services.ai.contract import (
    AiService,
    TokenUsage,
    ToolExchange,
    ToolTurnRequest,
)
from app.services.ai.prompts import build_orchestrator_instruction
from app.services.ai.tools.executor import ToolExecutor, sanitize_text
from app.services.geoapify.client import GeoapifyClient
from app.services.geoapify.models import RouteInfo, VerifiedPlace

logger = logging.getLogger(__name__)

GEOAPIFY_ATTRIBUTION = "© OpenStreetMap contributors via Geoapify"


class GroundedOrchestrator:
    """Coordinates the model and the geospatial tools for one request."""

    def __init__(
        self,
        *,
        ai_service: AiService,
        geoapify: GeoapifyClient,
        max_tool_calls: int = 5,
        max_iterations: int = 3,
        max_context_chars: int = 8000,
        max_results: int = 20,
        max_waypoints: int = 10,
    ) -> None:
        self._ai = ai_service
        self._geo = geoapify
        self._max_tool_calls = max_tool_calls
        self._max_iterations = max_iterations
        self._max_context_chars = max_context_chars
        self._max_results = max_results
        self._max_waypoints = max_waypoints

    async def run(self, request: GroundedChatRequest, *, request_id: str) -> GroundedChatResponse:
        context = request.context
        if context.total_chars > self._max_context_chars:
            raise ApiError(
                422,
                ErrorCode.INVALID_REQUEST,
                "Conversation context is too long. Start a new conversation.",
                details={"max_context_chars": self._max_context_chars},
            )

        warnings: list[str] = []
        limitations: list[str] = []

        # Seed the executor with places the client already holds, so a follow-up
        # such as "how far is that place on foot?" can resolve the id to real
        # coordinates instead of rejecting it as unverified.
        #
        # TRUST: these coordinates are a client CLAIM about a place's identity —
        # weaker than an explicitly selected position. They are marked
        # provider="client" so they never carry provider attribution and never
        # count as grounding evidence on their own.
        client_known: dict[str, VerifiedPlace] = {}
        for reference in context.known_places:
            if reference.point is None:
                continue
            client_known[reference.place_id] = VerifiedPlace(
                place_id=reference.place_id,
                name=reference.name,
                point=reference.point,
                provider="client",
            )

        executor = ToolExecutor(
            self._geo,
            max_calls=self._max_tool_calls,
            max_results=self._max_results,
            max_waypoints=self._max_waypoints,
            known_places=client_known,
        )
        known_places: list[VerifiedPlace] = []
        # Places the client already has from earlier turns stay resolvable but are
        # not re-reported as new results.
        client_place_ids = {place.place_id for place in context.known_places}
        # Ids that come from the client, which therefore cannot vouch for grounding.
        client_only_ids = {
            ref.place_id for ref in context.known_places if ref.point is not None
        }

        preferred_language = (
            request.language
            or (context.preferences.language if context.preferences else None)
        )
        instruction = build_orchestrator_instruction(
            language=preferred_language,
            context_lines=_context_lines(context),
        )

        exchanges: list[ToolExchange] = []
        usage_total = TokenUsage()
        finish_reason: str | None = None
        answer: str | None = None
        route: RouteInfo | None = None
        reports: list[ToolCallReport] = []
        tools_used = False
        tool_failed = False

        for iteration in range(self._max_iterations):
            turn = await self._ai.tool_turn(
                ToolTurnRequest(
                    prompt=request.prompt,
                    system_instruction=instruction,
                    history=context.history,
                    exchanges=exchanges,
                    temperature=request.temperature,
                )
            )
            usage_total = _merge_usage(usage_total, turn.usage)
            finish_reason = turn.finish_reason or finish_reason

            if not turn.tool_calls:
                answer = turn.text
                break

            if executor.calls_remaining == 0:
                limitations.append(
                    f"The {self._max_tool_calls}-call tool limit for one request was reached."
                )
                answer = turn.text
                break

            outcomes = await executor.execute_many(turn.tool_calls)
            tools_used = True
            for outcome in outcomes:
                reports.append(
                    ToolCallReport(
                        name=outcome.name,
                        status=outcome.status,
                        error_kind=outcome.error_kind,
                        message=outcome.message,
                        result_count=len(outcome.places) + (1 if outcome.route else 0),
                    )
                )
                if outcome.places:
                    known_places.extend(outcome.places)
                if outcome.route is not None:
                    route = outcome.route
                if outcome.status != "ok":
                    tool_failed = True
                    if outcome.error_kind == "tool_call_limit":
                        limitations.append("The per-request tool call limit was reached.")
            exchanges.append(
                ToolExchange(
                    calls=turn.tool_calls,
                    results=[outcome.to_payload() for outcome in outcomes],
                )
            )
            if iteration == self._max_iterations - 1:
                limitations.append(
                    f"Stopped after {self._max_iterations} tool rounds; the answer may be "
                    "incomplete."
                )
                answer = turn.text

        if not answer:
            # Never fabricate an answer, but do not fail the request either.
            answer = (
                "I could not finish verifying this with the available map data. "
                "Please narrow the request or try again."
            )
            limitations.append("The model produced no final text within the tool budget.")

        grounding = _grounding_status(
            tools_used=tools_used,
            tool_failed=tool_failed,
            places=known_places,
            route=route,
        )
        # A route built on client-echoed coordinates is provider-computed, but its
        # endpoints were never verified on this request. That is weaker than a fully
        # provider-verified route, so the overall status drops to "partial" rather
        # than staying "verified" behind a warning nobody reads.
        if route is not None and client_only_ids:
            if grounding == "verified":
                grounding = "partial"
            warnings.append(
                "This route starts or ends at a place whose coordinates were "
                "supplied by the app rather than re-verified by the map provider."
            )
        if grounding == "unverified":
            limitations.append(
                "No map data was retrieved for this answer, so it contains no verified "
                "geographic facts."
            )
        if not self._geo.available:
            warnings.append(
                "The geospatial provider is not configured on the backend; place and route "
                "data are unavailable."
            )

        return GroundedChatResponse(
            answer=sanitize_text(answer, 4000),
            grounding=grounding,
            places=_dedupe_places(
                [place for place in known_places if place.place_id not in client_place_ids]
            ),
            route=route,
            sources=_sources(places=known_places, route=route, model=self._ai.model_name),
            warnings=warnings,
            limitations=limitations,
            tool_calls=reports,
            model=self._ai.model_name,
            usage=TokenUsageResponse(**usage_total.model_dump()) if usage_total else None,
            finish_reason=finish_reason,
            request_id=request_id,
        )


def _context_lines(context: ConversationContext) -> list[str]:
    """Render validated context as data lines for the instruction."""
    lines: list[str] = []
    if context.location is not None:
        location = context.location
        label = f" ({sanitize_text(location.label, 80)})" if location.label else ""
        lines.append(
            f"User shared location{label}: {location.latitude}, {location.longitude}. "
            "This is user-provided; it is not a verified place."
        )
    if context.preferences is not None:
        prefs = context.preferences
        parts = [f"travel_mode={prefs.travel_mode}", f"units={prefs.units}"]
        if prefs.interests:
            parts.append("interests=" + ", ".join(sanitize_text(i, 40) for i in prefs.interests))
        lines.append("Preferences: " + "; ".join(parts))
    for index, place in enumerate(context.known_places, start=1):
        lines.append(
            f"Place #{index} from earlier results: {sanitize_text(place.name, 100)} "
            f"[place_id={sanitize_text(place.place_id, 120)}]. Resolve ordinal references "
            "against this list."
        )
    return lines


def _merge_usage(total: TokenUsage, extra: TokenUsage | None) -> TokenUsage:
    if extra is None:
        return total
    return TokenUsage(
        prompt_tokens=(total.prompt_tokens or 0) + (extra.prompt_tokens or 0),
        output_tokens=(total.output_tokens or 0) + (extra.output_tokens or 0),
        thought_tokens=(total.thought_tokens or 0) + (extra.thought_tokens or 0),
        total_tokens=(total.total_tokens or 0) + (extra.total_tokens or 0),
    )


def _dedupe_places(places: list[VerifiedPlace]) -> list[VerifiedPlace]:
    seen: set[str] = set()
    unique: list[VerifiedPlace] = []
    for place in places:
        if place.place_id in seen:
            continue
        seen.add(place.place_id)
        unique.append(place)
    return unique[:20]


def _grounding_status(
    *, tools_used: bool, tool_failed: bool, places: list[VerifiedPlace], route: RouteInfo | None
) -> str:
    has_facts = bool(places) or route is not None
    if has_facts and not tool_failed:
        return "verified"
    if has_facts and tool_failed:
        return "partial"
    return "unverified"


def _sources(
    *, places: list[VerifiedPlace], route: RouteInfo | None, model: str
) -> list[SourceAttribution]:
    sources: list[SourceAttribution] = []
    if places:
        # Client-echoed coordinates are not provider data: never claim Geoapify.
        provider_places = [place for place in places if place.provider == "geoapify"]
        if provider_places:
            sources.append(
                SourceAttribution(
                    provider="geoapify",
                    detail=f"{len(provider_places)} verified place record(s)",
                    attribution=GEOAPIFY_ATTRIBUTION,
                )
            )
        client_places = len(places) - len(provider_places)
        if client_places:
            sources.append(
                SourceAttribution(
                    provider="gemini",
                    detail=f"{client_places} place reference(s) reused from the app",
                )
            )
    if route is not None:
        sources.append(
            SourceAttribution(
                provider="geoapify",
                detail=f"routed {route.mode} path",
                attribution=GEOAPIFY_ATTRIBUTION,
            )
        )
    sources.append(
        SourceAttribution(
            provider="gemini",
            detail="natural-language answer; not a data source",
        )
    )
    return sources
