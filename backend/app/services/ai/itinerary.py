"""Itinerary generation (P5.4–P5.5).

Shape of the work:

1. Decide the stops. User-pinned destinations are preserved unless the caller explicitly
   approves replacement; otherwise the AI proposes an order over **real** candidates.
2. Route them for real, once, through the existing Geoapify integration.
3. Schedule deterministically from validated visit lengths plus the routing result.
4. Report conflicts with numbers instead of pretending the trip fits.

The model contributes only a title, a summary, an activity per stop and a suggested visit
length. Every coordinate, leg duration, total and clock time is computed here.
"""

from __future__ import annotations

import logging
import re
from typing import Annotated, Literal

from pydantic import BaseModel, Field

from app.core.errors import ApiError, ErrorCode
from app.schemas.grounded import SourceAttribution
from app.schemas.itinerary import (
    DestinationInput,
    ItineraryGenerationRequest,
    ItineraryLeg,
    ItineraryResponse,
    ItineraryStop,
    ItineraryTotals,
    ScheduleConflict,
    TransportMode,
)
from app.schemas.recommendations import IntentBasedRecommendationRequest
from app.services.ai.contract import StructuredGenerationRequest
from app.services.ai.recommend import RecommendationService
from app.services.geoapify.client import GeoapifyClient
from app.services.geoapify.models import RouteInfo

logger = logging.getLogger(__name__)

GEOAPIFY_ATTRIBUTION = "© OpenStreetMap contributors"

#: Fallback visit length when neither the user nor the model supplied one.
DEFAULT_VISIT_MINUTES = 45
MIN_VISIT_MINUTES = 5
MAX_VISIT_MINUTES = 600

#: Hard ceiling, including the origin.
MAX_WAYPOINTS = 10

#: Same bounds the request contract accepts for a stated time budget.
MIN_AVAILABLE_MINUTES = 15
MAX_AVAILABLE_MINUTES = 1440

#: Stops a discovered trip aims for when the user stated no duration. Four is a day out;
#: nine was the whole ceiling and produced plans that could not fit.
DEFAULT_DISCOVERY_STOPS = 4

#: Coarse planning cost of one stop (a visit plus the travel between stops).
MINUTES_PER_STOP = 90

#: Placeholder id for the origin in the separately reported origin leg.
ORIGIN_PLACE_ID = "origin"


class _StopSuggestion(BaseModel):
    """What the model may contribute. No coordinates, times or prices."""

    place_id: str = ""
    activity: str = ""
    #: Suggested visit length in minutes; 0 means "use the default".
    visit_minutes: Annotated[int, Field(ge=0, le=MAX_VISIT_MINUTES)] = 0


class _ItineraryPlan(BaseModel):
    """Structured plan. Gemini rejects ``anyOf``, so no ``X | None`` fields here."""

    title: str = ""
    summary: str = ""
    stops: Annotated[list[_StopSuggestion], Field(max_length=10)] = []


_PLAN_INSTRUCTION = (
    "You plan a single-day trip. Return ONLY the JSON object. "
    "You may ONLY reference `place_id` values from the candidate list; never invent one. "
    "Order the stops sensibly for the requested day. "
    "`activity` is a short phrase (e.g. 'coffee and a snack'). "
    "`visit_minutes` is how long to stay, between 5 and 180; use 0 if unsure. "
    "Do NOT state opening hours, prices, ratings or facilities: you cannot verify them. "
    "Do not describe the route or distances; those are computed separately."
)

#: Used when the caller only asked for a route refresh and no model call is made.
RECALCULATE_PROMPT = "Recalculate the route for the current itinerary."


def _clock(minutes_after_midnight: int) -> str:
    """Render minutes-after-midnight as HH:MM, wrapping past midnight."""
    total = minutes_after_midnight % (24 * 60)
    return f"{total // 60:02d}:{total % 60:02d}"


def _parse_clock(value: str) -> int:
    hours, minutes = value.split(":")
    return int(hours) * 60 + int(minutes)

#: A stated duration in the user's own words. Deliberately narrow: a number plus a time
#: unit, or one of the idioms below. Guessing "afternoon" as a number of minutes would be
#: inventing a constraint the user never gave.
_DURATION_RE = re.compile(
    r"(?P<value>\d+(?:\.\d+)?)\s*(?P<unit>hours?|hrs?|h|minutes?|mins?|min)\b",
    re.IGNORECASE,
)
_UNIT_MINUTES: dict[str, int] = {
    "h": 60, "hr": 60, "hrs": 60, "hour": 60, "hours": 60,
    "min": 1, "mins": 1, "minute": 1, "minutes": 1,
}
_IDIOM_MINUTES: tuple[tuple[str, int], ...] = (
    ("an hour and a half", 90),
    ("one and a half hours", 90),
    ("half an hour", 30),
    ("half hour", 30),
    ("an hour", 60),
)

def explicit_minutes(prompt: str) -> int | None:
    """Minutes the user actually stated in [prompt], or None.

    Public because the precedence rule it feeds is part of the contract: a duration the
    user typed beats a value the UI happened to have selected, and that override is
    disclosed rather than applied silently.
    """
    lowered = prompt.lower()
    for phrase, minutes in _IDIOM_MINUTES:
        if phrase in lowered:
            return minutes
    match = _DURATION_RE.search(lowered)
    if match is None:
        return None
    try:
        value = float(match.group("value"))
    except ValueError:  # pragma: no cover - the regex guarantees a number
        return None
    minutes = int(round(value * _UNIT_MINUTES.get(match.group("unit").lower(), 0)))
    if minutes <= 0:
        return None
    # Clamp to the range the request contract accepts, so an odd phrase like "90 hours"
    # cannot produce an invalid schedule.
    return min(max(minutes, MIN_AVAILABLE_MINUTES), MAX_AVAILABLE_MINUTES)

def _target_stop_count(available_minutes: int | None, limit: int) -> int:
    """How many stops a trip of this length should aim for.

    The waypoint ceiling is a *ceiling*, not a target: filling it produced nine-stop plans
    that could never fit in an afternoon. The divisor is a coarse planning heuristic (one
    visit plus the travel between stops), not a claim about the route. The result never
    exceeds [limit], which may itself be below [DEFAULT_DISCOVERY_STOPS].
    """
    wanted = (
        DEFAULT_DISCOVERY_STOPS
        if available_minutes is None
        else int(round(available_minutes / MINUTES_PER_STOP))
    )
    return max(1, min(limit, wanted))


class ItineraryService:
    """Deterministic itinerary assembly over provider-verified destinations."""

    def __init__(
        self,
        *,
        ai_service: object,
        geoapify: GeoapifyClient,
        max_waypoints: int = MAX_WAYPOINTS,
        max_tool_calls: int = 5,
    ) -> None:
        self._ai = ai_service
        self._geo = geoapify
        self._max_waypoints = min(max_waypoints, MAX_WAYPOINTS)
        self._max_tool_calls = max_tool_calls

    # ------------------------------------------------------------------ entry
    async def generate(self, request: ItineraryGenerationRequest) -> ItineraryResponse:
        warnings: list[str] = []
        limitations: list[str] = []
        assumptions: list[str] = []

        mode: TransportMode = request.transport or "walk"
        if request.transport is None:
            assumptions.append(f"transport={mode} (default: none was specified)")

        # The time budget has one resolved value for the whole request. A duration the user
        # typed wins over a value the UI had selected, and the override is disclosed; a
        # silent 240-minute default replacing "5 hours" was a reported defect.
        stated = explicit_minutes(request.prompt)
        if stated is not None:
            available_minutes: int | None = stated
            if request.available_minutes is not None and request.available_minutes != stated:
                assumptions.append(
                    f"available_minutes={stated} (taken from your request, replacing the "
                    f"{request.available_minutes} min that was selected)"
                )
            else:
                assumptions.append(f"available_minutes={stated} (stated in your request)")
        else:
            available_minutes = request.available_minutes

        pinned = list(request.destinations)
        claimed = [d for d in pinned if d.origin == "claimed"]
        if claimed:
            # Never treat a client-claimed identity as provider-verified.
            warnings.append(
                f"{len(claimed)} destination(s) were supplied by the app and are not "
                "re-verified by the map provider."
            )

        # 1. Candidates. A route refresh never rediscovers anything.
        area_verified = True
        if not pinned and not request.recalculate_only:
            pinned, area_verified = await self._discover(
                request, mode, available_minutes, assumptions, warnings, limitations
            )

        # 2. The plan: title, activity, visit length, and an order over the candidates.
        plan = await self._plan(request, pinned, available_minutes=available_minutes)

        # User-picked destinations keep the user's order unless replacement was approved.
        preserve_order = bool(request.destinations) and not request.allow_replacement
        if request.recalculate_only:
            preserve_order = True

        stops_input = self._merge_destinations(request, plan, pinned, warnings, preserve_order)
        if not stops_input:
            return self._empty(request, plan, assumptions, warnings, limitations)

        # 3. Real routing, once, for the whole ordered chain.
        needs_route = (len(stops_input) >= 1 and request.origin is not None) or len(
            stops_input
        ) >= 2
        route = await self._route(request, stops_input, mode)
        if route is None and needs_route:
            limitations.append(
                "The route could not be calculated, so travel times are unknown and the "
                "schedule is a lower bound."
            )

        # 4. One bounded feasibility adjustment: drop stops the user did not pin until the
        #    day fits. Trimmed stops are a prefix of the already routed chain, so their legs
        #    are real provider data and no second routing call is needed.
        stops_input, route, dropped = self._fit_to_budget(
            stops_input, route, plan, available_minutes, request, assumptions
        )
        needs_route = (len(stops_input) >= 1 and request.origin is not None) or len(
            stops_input
        ) >= 2

        # 5. Deterministic schedule.
        stops, totals, conflicts = self._schedule(
            request, stops_input, plan, route, mode, available_minutes
        )

        # 6. Honest status and grounding.
        status: Literal["ok", "partial", "unroutable"] = "ok"
        if totals.unroutable_legs or (route is None and needs_route):
            status = "partial"
        if route is None and needs_route:
            status = "unroutable"

        grounding: str = "verified"
        if any(s.origin == "claimed" for s in stops_input):
            grounding = "partial"
        if not area_verified:
            # Places discovered around a default region are real, but the basis for
            # choosing them is not the user's position.
            grounding = "partial"
        if route is None and needs_route:
            grounding = "unverified"

        if dropped:
            warnings.append(
                f"{dropped} stop(s) were left out so the trip could fit in "
                f"{available_minutes} minutes. Nothing you added yourself was removed."
            )

        return ItineraryResponse(
            title=plan.title or "Your day out",
            summary=plan.summary or "",
            stops=stops,
            legs=self._legs(request, stops_input, route, mode),
            origin_leg=self._origin_leg(request, stops_input, route, mode),
            totals=totals,
            status=status,
            geometry=self._geometry(route, self._provider_legs_used(request, stops_input)),
            grounding=grounding,  # type: ignore[arg-type]
            sources=self._sources(stops_input, route),
            assumptions=assumptions,
            warnings=warnings,
            conflicts=conflicts,
            limitations=limitations,
            model=self._model_name(),
        )

    # ------------------------------------------------------------- discovery
    async def _discover(
        self,
        request: ItineraryGenerationRequest,
        mode: TransportMode,
        available_minutes: int | None,
        assumptions: list[str],
        warnings: list[str],
        limitations: list[str],
    ) -> tuple[list[DestinationInput], bool]:
        """Find real candidates through the Smart Explore pipeline.

        Deliberately the same service the Discover tab uses: a second discovery path
        would be a second set of honesty rules to keep in sync. Returns the candidates
        and whether the search was centred on an explicit position (False means a
        default region was used, which downgrades grounding).
        """
        limit = self._max_waypoints - (1 if request.origin else 0)
        # Ask for a feasible number, not for the ceiling. With a stated budget, over-fetch
        # by one so the feasibility step has something to drop without losing the trip.
        target = _target_stop_count(available_minutes, limit)
        wanted = target + 1 if available_minutes is not None else target
        wanted = min(limit, wanted)
        recommender = RecommendationService(
            ai_service=self._ai,
            geoapify=self._geo,
            max_results=limit,
            max_calls=self._max_tool_calls,
        )
        try:
            result = await recommender.recommend(
                IntentBasedRecommendationRequest(
                    prompt=request.prompt,
                    location=request.origin,
                    location_label=request.origin_label,
                    transport=mode,
                    max_results=min(wanted, 10),
                    language=request.language,
                )
            )
        except ApiError as exc:
            logger.info("itinerary discovery failed: %s", exc)
            limitations.append(
                "Places could not be discovered, so no itinerary is proposed rather than "
                "inventing destinations."
            )
            return [], True

        assumptions.extend(result.intent.assumptions)
        warnings.extend(result.warnings)
        limitations.extend(result.limitations)
        area_verified = result.intent.area is not None and result.intent.area.origin == "user_selected"
        if not area_verified:
            warnings.append(
                "Destinations were discovered around a default region, not your position."
            )

        return (
            [
                DestinationInput(
                    place_id=place.place_id,
                    name=place.name,
                    point=place.point,
                    origin="provider",
                    opening_hours=place.verified.opening_hours,
                    formatted_address=place.verified.formatted_address,
                )
                for place in result.recommendations[:limit]
            ],
            area_verified,
        )

    # ------------------------------------------------------------------- plan
    async def _plan(
        self,
        request: ItineraryGenerationRequest,
        destinations: list[DestinationInput],
        *,
        available_minutes: int | None = None,
    ) -> _ItineraryPlan:
        if request.recalculate_only:
            # A route refresh costs no provider request: the order, activities and visit
            # lengths the client already has are kept verbatim.
            return _ItineraryPlan(
                stops=[
                    _StopSuggestion(
                        place_id=d.place_id,
                        activity=d.activity,
                        visit_minutes=d.visit_minutes or 0,
                    )
                    for d in destinations
                ]
            )

        listing = "\n".join(
            f"- {d.place_id}: {d.name or d.formatted_address or 'Unnamed place'}"
            for d in destinations
        )
        constraints = [f"User request: {request.prompt}"]
        if listing:
            constraints.append(f"Candidate destinations:\n{listing}")
        if request.activities:
            constraints.append(f"Wanted activities: {', '.join(request.activities)}")
        if request.preferences:
            constraints.append(f"Preferences: {', '.join(request.preferences)}")
        effective_minutes = (
            available_minutes if available_minutes is not None else request.available_minutes
        )
        if effective_minutes is not None:
            constraints.append(f"Available time: {effective_minutes} minutes")
        if request.departure_time is not None:
            constraints.append(f"Departure time: {request.departure_time}")
        if request.budget_amount is not None:
            currency = request.budget_currency or ""
            constraints.append(f"Budget: {request.budget_amount:g} {currency}".strip())
        constraints.append("Single day only.")
        prompt = "\n\n".join(constraints)
        try:
            result = await self._ai.generate_structured(  # type: ignore[attr-defined]
                StructuredGenerationRequest(
                    prompt=prompt,
                    response_model=_ItineraryPlan,
                    system_instruction=_PLAN_INSTRUCTION,
                    temperature=0.2,
                )
            )
        except ApiError:
            raise
        except Exception as exc:  # pragma: no cover - provider specific
            raise ApiError(
                503, ErrorCode.AI_PROVIDER_ERROR, "Itinerary planning failed."
            ) from exc
        return result.data if hasattr(result, "data") else result  # type: ignore[return-value]

    def _merge_destinations(
        self,
        request: ItineraryGenerationRequest,
        plan: _ItineraryPlan,
        candidates: list[DestinationInput],
        warnings: list[str],
        preserve_order: bool,
    ) -> list[DestinationInput]:
        """Preserve user-pinned places unless replacement was explicitly approved."""
        limit = self._max_waypoints - (1 if request.origin else 0)

        if preserve_order:
            # Keep exactly what the user chose, in the user's order.
            if len(candidates) > limit:
                warnings.append(
                    f"Only the first {limit} destinations were kept to stay within the "
                    f"{self._max_waypoints}-waypoint routing limit."
                )
            return candidates[:limit]

        by_id = {d.place_id: d for d in candidates}
        ordered: list[DestinationInput] = []
        for suggestion in plan.stops:
            destination = by_id.get(suggestion.place_id)
            if destination is not None and destination not in ordered:
                ordered.append(destination)
            elif destination is None:
                # The model named something that was never offered; ignore it.
                logger.warning("dropped hallucinated destination %s", suggestion.place_id)

        for destination in candidates:
            if destination not in ordered:
                ordered.append(destination)

        if len(ordered) > limit:
            warnings.append(
                f"Only the first {limit} destinations were kept to stay within the "
                f"{self._max_waypoints}-waypoint routing limit."
            )
        return ordered[:limit]

    # ------------------------------------------------------------------ route
    async def _route(
        self,
        request: ItineraryGenerationRequest,
        stops: list[DestinationInput],
        mode: TransportMode,
    ) -> RouteInfo | None:
        """One routing call for the whole ordered chain. Never invents legs."""
        if not self._geo.available:
            return None
        waypoints = ([request.origin] if request.origin else []) + [s.point for s in stops]
        if len(waypoints) < 2:
            return None
        if mode not in ("walk", "drive", "bicycle"):
            # 'transit' is not a Geoapify routing mode; do not silently substitute.
            logger.info("routing mode %s is unsupported; skipping route", mode)
            return None
        try:
            return await self._geo.calculate_route(waypoints=waypoints, mode=mode)
        except Exception as exc:
            logger.info("itinerary routing failed: %s", exc)
            return None

    # ---------------------------------------------------------- feasibility
    def _provider_legs_used(
        self, request: ItineraryGenerationRequest, stops: list[DestinationInput]
    ) -> int:
        """Provider legs covered by [stops], counting the origin hop when there is one."""
        return (1 if request.origin is not None else 0) + max(len(stops) - 1, 0)

    def _fit_to_budget(
        self,
        stops: list[DestinationInput],
        route: RouteInfo | None,
        plan: _ItineraryPlan,
        available_minutes: int | None,
        request: ItineraryGenerationRequest,
        assumptions: list[str],
    ) -> tuple[list[DestinationInput], RouteInfo | None, int]:
        """Drop trailing stops until the day fits, at most once.

        Only stops the user did **not** pin may be dropped, and only from the end of the
        order the model proposed, so what survives is a prefix of the routed chain. A
        prefix keeps the provider's own leg data, which is why this costs no second routing
        call: the totals are recomputed from the legs actually used.

        Returns the (possibly shortened) stops, the unchanged route, and how many stops
        were dropped. When the budget cannot be met even with one stop, the plan is left
        alone and the conflict is reported instead.
        """
        if available_minutes is None or route is None or len(stops) <= 1:
            return stops, route, 0
        # Anything the caller sent is the user's own choice and is never trimmed.
        if request.destinations:
            return stops, route, 0

        suggestions = {s.place_id: s for s in plan.stops}
        has_origin = request.origin is not None
        real_legs = list(route.legs)
        original = len(stops)

        def total_for(count: int) -> int | None:
            """Total minutes for the first [count] stops, or None if a leg is missing."""
            total = 0
            for index in range(count):
                suggestion = suggestions.get(stops[index].place_id)
                if suggestion is not None and suggestion.visit_minutes > 0:
                    total += min(
                        max(suggestion.visit_minutes, MIN_VISIT_MINUTES), MAX_VISIT_MINUTES
                    )
                else:
                    total += DEFAULT_VISIT_MINUTES
                leg_index = index if has_origin else index - 1
                if leg_index >= 0:
                    if leg_index >= len(real_legs):
                        return None
                    total += round(real_legs[leg_index].duration_seconds / 60)
            return total

        for count in range(len(stops), 0, -1):
            total = total_for(count)
            if total is None or total <= available_minutes:
                if count == original:
                    return stops, route, 0
                assumptions.append(
                    f"The trip was limited to {count} stop(s) so it fits in "
                    f"{available_minutes} minutes."
                )
                return stops[:count], route, original - count
        return stops, route, 0

    # --------------------------------------------------------------- schedule
    def _schedule(
        self,
        request: ItineraryGenerationRequest,
        stops_input: list[DestinationInput],
        plan: _ItineraryPlan,
        route: RouteInfo | None,
        mode: TransportMode,
        available_minutes: int | None,
    ) -> tuple[list[ItineraryStop], ItineraryTotals, list[ScheduleConflict]]:
        suggestions = {s.place_id: s for s in plan.stops}
        conflicts: list[ScheduleConflict] = []
        has_origin = request.origin is not None

        # Real leg durations only, in order. Missing legs stay missing.
        real_legs = list(route.legs) if route is not None else []

        cursor = _parse_clock(request.departure_time) if request.departure_time else None
        stops: list[ItineraryStop] = []
        travel_minutes = 0
        visit_total = 0
        unknown_legs = 0

        for index, destination in enumerate(stops_input):
            suggestion = suggestions.get(destination.place_id)

            # Visit length: user wins, then the model, then the default.
            if destination.visit_minutes is not None:
                visit = destination.visit_minutes
                visit_source: Literal["user", "ai", "default"] = "user"
            elif suggestion is not None and suggestion.visit_minutes > 0:
                visit = min(max(suggestion.visit_minutes, MIN_VISIT_MINUTES), MAX_VISIT_MINUTES)
                visit_source = "ai"
            else:
                visit = DEFAULT_VISIT_MINUTES
                visit_source = "default"

            # Travel into this stop. The first stop has a leg only when an origin is set.
            leg_index = index if has_origin else index - 1
            if leg_index >= 0:
                if leg_index < len(real_legs):
                    leg = real_legs[leg_index]
                    travel_minutes += round(leg.duration_seconds / 60)
                    if cursor is not None:
                        cursor += round(leg.duration_seconds / 60)
                else:
                    unknown_legs += 1

            arrival = _clock(cursor) if cursor is not None else None
            if cursor is not None:
                cursor += visit
            departure = _clock(cursor) if cursor is not None else None

            visit_total += visit
            stops.append(
                ItineraryStop(
                    order=index + 1,
                    place_id=destination.place_id,
                    name=destination.name or destination.formatted_address or "Stop",
                    point=destination.point,
                    activity=(suggestion.activity if suggestion else destination.activity)[:120],
                    visit_minutes=visit,
                    visit_source=visit_source,
                    arrival_time=arrival,
                    departure_time=departure,
                    opening_hours=destination.opening_hours,
                    formatted_address=destination.formatted_address,
                    attribution=(
                        "© OpenStreetMap contributors"
                        if destination.origin == "provider"
                        else ""
                    ),
                )
            )

        # Distance is the sum of the legs actually used, not the whole routed chain: after a
        # feasibility trim the remainder must not inherit the dropped stops' distance.
        used_legs = self._provider_legs_used(request, stops_input)
        if route is None:
            distance = 0.0
        elif used_legs <= 0:
            # No waypoint was drawn, so no provider leg applies either.
            distance = 0.0
        elif used_legs >= len(route.legs):
            distance = route.distance_meters
        else:
            distance = float(sum(leg.distance_meters for leg in route.legs[:used_legs]))

        totals = ItineraryTotals(
            travel_minutes=travel_minutes,
            visit_minutes=visit_total,
            total_minutes=travel_minutes + visit_total,
            distance_meters=distance,
            stop_count=len(stops),
            # Legs *between* stops, matching `legs`. The origin hop is reported separately
            # in `origin_leg`, so it is not counted here.
            leg_count=max(len(stops) - 1, 0),
            unroutable_legs=unknown_legs,
        )

        # Requested time budget: only claim it fits when the maths supports it.
        if available_minutes is not None:
            if totals.unroutable_legs:
                conflicts.append(
                    ScheduleConflict(
                        kind="unroutable",
                        message=(
                            f"{totals.unroutable_legs} leg(s) could not be routed, so the "
                            "trip cannot be confirmed to fit in "
                            f"{available_minutes} minutes."
                        ),
                    )
                )
            elif totals.total_minutes > available_minutes:
                conflicts.append(
                    ScheduleConflict(
                        kind="time",
                        message=(
                            f"This plan needs about {totals.total_minutes} minutes "
                            f"({totals.travel_minutes} travel + {totals.visit_minutes} "
                            f"visiting) but you allowed {available_minutes}."
                        ),
                    )
                )

        # Budget: prices are never available, so never claimed as satisfied.
        if request.budget_amount is not None:
            currency = request.budget_currency or ""
            conflicts.append(
                ScheduleConflict(
                    kind="budget",
                    message=(
                        "Prices are not available from the map provider, so this plan "
                        f"cannot be confirmed to fit your {request.budget_amount:g} "
                        f"{currency} budget. No costs are estimated."
                    ).strip(),
                )
            )

        return stops, totals, conflicts

    # ------------------------------------------------------------------ legs
    def _origin_leg(
        self,
        request: ItineraryGenerationRequest,
        stops: list[DestinationInput],
        route: RouteInfo | None,
        mode: TransportMode,
    ) -> ItineraryLeg | None:
        """Travel from the origin to the first stop, when one was routed.

        Kept out of [ItineraryLeg] list semantics ("between two consecutive stops") but
        reported anyway, because without it the app cannot recompute the schedule locally
        after a visit-length edit without calling the provider again.
        """
        if request.origin is None or route is None or not route.legs or not stops:
            return None
        real = route.legs[0]
        segments = list(route.segments)
        segment = segments[0] if segments and len(segments) == len(route.legs) else []
        return ItineraryLeg(
            order=1,
            from_place_id=ORIGIN_PLACE_ID,
            to_place_id=stops[0].place_id,
            mode=mode,
            distance_meters=real.distance_meters,
            duration_seconds=real.duration_seconds,
            status="ok",
            geometry_point_count=len(segment),
        )

    def _legs(
        self,
        request: ItineraryGenerationRequest,
        stops: list[DestinationInput],
        route: RouteInfo | None,
        mode: TransportMode,
    ) -> list[ItineraryLeg]:
        legs: list[ItineraryLeg] = []
        real_legs = list(route.legs) if route is not None else []
        segments = list(route.segments) if route is not None else []
        # A provider MultiLineString holds one LineString per provider leg. When an origin
        # is set, provider leg 0 is origin→first stop, which is not a leg *between* stops.
        offset = 1 if request.origin is not None else 0
        per_leg_segments = bool(segments) and len(segments) == len(real_legs)
        for index in range(1, len(stops)):
            previous, current = stops[index - 1], stops[index]
            provider_index = index + offset - 1
            real = real_legs[provider_index] if provider_index < len(real_legs) else None
            segment = (
                segments[provider_index]
                if per_leg_segments and provider_index < len(segments)
                else []
            )
            legs.append(
                ItineraryLeg(
                    order=index,
                    from_place_id=previous.place_id,
                    to_place_id=current.place_id,
                    mode=mode,
                    distance_meters=real.distance_meters if real else None,
                    duration_seconds=real.duration_seconds if real else None,
                    status="ok" if real else "unavailable",
                    geometry_point_count=len(segment),
                )
            )
        return legs

    def _geometry(self, route: RouteInfo | None, legs_used: int) -> list[list]:
        """Provider geometry segments, unmodified. Empty when there is no route.

        MultiLineString segments are preserved one-for-one: joining them would draw a
        straight line between two legs that the provider never routed. [legs_used] limits
        the result to the legs the schedule actually used, so a trimmed plan does not draw
        the dropped stops' path.
        """
        if route is None:
            return []
        segments = list(route.segments)
        if len(segments) == len(route.legs):
            return [list(segment) for segment in segments[:legs_used]]
        return [list(segment) for segment in segments]

    # ---------------------------------------------------------------- sources
    def _sources(
        self, stops: list[DestinationInput], route: RouteInfo | None
    ) -> list[SourceAttribution]:
        sources: list[SourceAttribution] = []
        provider_stops = [s for s in stops if s.origin == "provider"]
        if provider_stops:
            sources.append(
                SourceAttribution(
                    provider="geoapify",
                    detail=f"{len(provider_stops)} verified place record(s)",
                    attribution=GEOAPIFY_ATTRIBUTION,
                )
            )
        claimed = len(stops) - len(provider_stops)
        if claimed:
            sources.append(
                SourceAttribution(
                    provider="gemini",
                    detail=f"{claimed} destination(s) supplied by the app; not re-verified",
                )
            )
        if route is not None:
            sources.append(
                SourceAttribution(
                    provider="geoapify",
                    detail=f"routed {route.mode} itinerary",
                    attribution=GEOAPIFY_ATTRIBUTION,
                )
            )
        return sources

    def _empty(
        self,
        request: ItineraryGenerationRequest,
        plan: _ItineraryPlan,
        assumptions: list[str],
        warnings: list[str],
        limitations: list[str],
    ) -> ItineraryResponse:
        limitations.append(
            "No destinations were available, so no itinerary is proposed rather than "
            "inventing places."
        )
        return ItineraryResponse(
            title=plan.title or "No itinerary",
            summary=plan.summary or "",
            totals=ItineraryTotals(),
            status="partial",
            grounding="unverified",
            assumptions=assumptions,
            warnings=warnings,
            limitations=limitations,
            model=self._model_name(),
        )

    def _model_name(self) -> str:
        return getattr(self._ai, "model_name", "") or ""
