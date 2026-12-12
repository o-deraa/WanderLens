"""Smart Explore: intent extraction plus typed, provider-backed recommendations.

Design constraints that shape this module:

* **Two provider calls maximum.** One structured call extracts the intent and ranks the
  candidates; the geospatial lookup itself is one ``find_nearby_places`` call per category
  group. No extra LLM round-trip is spent on prose.
* **Recommendations come from tools, not from the model.** The model never supplies a
  place id, name or coordinate. It only ranks candidates the provider already returned, so
  a recommendation can never reference a place that does not exist.
* **Unstated stays unstated.** ``TravelIntent`` keeps unknown constraints as ``None`` and
  records every default in ``assumptions``.
"""

from __future__ import annotations

import logging
import re
from typing import Annotated, Any, Literal, cast

from pydantic import BaseModel, Field

from app.core.errors import ApiError, ErrorCode
from app.schemas.intent import IntentCategory, SearchArea, TransportPreference, TravelIntent
from app.schemas.recommendations import (
    InferredAttributes,
    IntentBasedRecommendationRequest,
    IntentBasedRecommendationResponse,
    PlaceRecommendation,
    RecommendationStatus,
    VerifiedAttributes,
)
from app.services.ai.contract import StructuredGenerationRequest
from app.services.ai.orchestrator import _sources
from app.services.geoapify.client import GeoapifyClient
from app.services.geoapify.models import NearbyQuery, VerifiedPlace, haversine_meters

logger = logging.getLogger(__name__)

#: Defaults applied only when the user said nothing, always disclosed in ``assumptions``.
DEFAULT_RADIUS_METERS = 1_500
DEFAULT_TRANSPORT: TransportPreference = "walk"
DEFAULT_CATEGORIES: tuple[IntentCategory, ...] = ("cafe", "restaurant")
DEFAULT_REGION_CENTER = (-7.2575, 112.7521)  # Surabaya, matching the app's FallbackRegion
DEFAULT_REGION_LABEL = "Surabaya (default region)"

_CATEGORY_TO_GEOAPIFY: dict[IntentCategory, list[str]] = {
    # Values must be keys of ``geoapify.categories.CATEGORY_MAP``: the client allowlists
    # them so the model cannot inject arbitrary provider category strings.
    "cafe": ["cafe"],
    "restaurant": ["restaurant"],
    "street_food": ["fast_food"],
    "bar": ["bar"],
    "bakery": ["cafe"],
    "market": ["marketplace"],
    "museum": ["museum"],
    "gallery": ["museum"],
    "monument": ["sights"],
    "park": ["park"],
    "beach": ["attraction"],
    "viewpoint": ["attraction"],
    "shopping": ["shopping"],
    "accommodation": ["accommodation"],
    "other": ["attraction"],
}

#: Literal category words. Used ONLY when the model extracted no category, to honour a word
#: the user actually typed ("hotel" -> accommodation). This is a lookup, not invention: a
#: prompt with none of these words still yields nothing, preserving the "nothing to search
#: for" behaviour instead of silently defaulting to cafes.
_CATEGORY_KEYWORDS: dict[IntentCategory, tuple[str, ...]] = {
    "cafe": ("cafe", "cafes", "coffee", "espresso", "coffee shop"),
    "restaurant": ("restaurant", "restaurants", "dine", "dining", "eat", "food"),
    "street_food": ("street food", "hawker", "food court", "warung"),
    "bar": ("bar", "bars", "pub", "drinks", "cocktail"),
    "bakery": ("bakery", "bread", "pastry", "pastries"),
    "market": ("market", "markets", "bazaar"),
    "museum": ("museum", "museums"),
    "gallery": ("gallery", "galleries", "art"),
    "monument": ("monument", "statue", "landmark", "temple", "temples", "shrine"),
    "park": ("park", "parks", "garden", "gardens"),
    "beach": ("beach", "beaches", "coast"),
    "viewpoint": ("viewpoint", "view point", "lookout", "vista"),
    "shopping": ("shopping", "shop", "shops", "mall", "store", "stores", "boutique"),
    "accommodation": (
        "hotel", "hotels", "hostel", "accommodation", "lodging", "guesthouse", "inn",
    ),
}

def _keyword_categories(prompt: str) -> list[IntentCategory]:
    """Map category words the user typed onto categories, used only as a fallback."""
    text = prompt.lower()
    found: list[IntentCategory] = []
    for category, words in _CATEGORY_KEYWORDS.items():
        if any(re.search(rf"\b{re.escape(word)}\b", text) for word in words):
            found.append(category)
    return found[:6]


class _RankedCandidate(BaseModel):
    """What the model is allowed to return: an opinion about an existing candidate."""

    place_id: str = ""
    reason: str = ""
    confidence: Annotated[float, Field(ge=0.0, le=1.0)] = 0.5
    matches: Annotated[list[str], Field(max_length=6)] = []


#: Explicit "not stated" member so the schema needs no union (Gemini rejects ``anyOf``).
_TransportChoice = Literal["unspecified", "walk", "drive", "bicycle", "transit"]


class _IntentExtraction(BaseModel):
    """Structured extraction.

    Gemini's response-schema dialect rejects ``anyOf``, so every optional value is
    expressed with a neutral sentinel instead of ``X | None``:

    * numbers and durations use ``0`` meaning "not stated",
    * strings use ``""`` meaning "not stated",
    * ``transport`` uses the explicit ``"unspecified"`` member.

    :meth:`RecommendationService._build_intent` converts the sentinels back to ``None``,
    so an unstated constraint still ends up unknown rather than defaulted.
    """

    activities: Annotated[list[str], Field(max_length=10)] = []
    categories: Annotated[list[IntentCategory], Field(max_length=6)] = []
    #: 0 means the user stated no time budget.
    available_minutes: Annotated[int, Field(ge=0, le=1440)] = 0
    #: 0 means the user stated no budget.
    budget_amount: Annotated[float, Field(ge=0, allow_inf_nan=False)] = 0.0
    #: Empty means the user stated no currency.
    budget_currency: Annotated[str, Field(max_length=3)] = ""
    transport: _TransportChoice = "unspecified"
    #: 0 means the user stated no radius.
    search_radius_meters: Annotated[int, Field(ge=0, le=50_000)] = 0
    preferences: Annotated[list[str], Field(max_length=10)] = []
    accessibility: Annotated[list[str], Field(max_length=6)] = []


class _Ranking(BaseModel):
    """Second call only: rank the candidates that were offered.

    Deliberately a separate model. Reusing ``_IntentExtraction`` made ``ranked`` look like
    just another optional field, and the model returned it empty.
    """

    ranked: Annotated[list[_RankedCandidate], Field(max_length=10)] = []


_EXTRACTION_INSTRUCTION = (
    "You extract travel intent from a user's request. "
    "Return ONLY the JSON object. "
    "Leave a field out when the user did not state it: never invent a budget, "
    "a duration, a time, or a preference. Use 0 for an unstated duration, budget or "
    "radius, an empty string for an unstated currency, and 'unspecified' for an "
    "unstated transport mode. Do not ask the user questions. "
    "`activities` are short verbs/phrases (e.g. 'grab coffee'). "
    "`preferences` are adjectives the user actually used (e.g. 'quiet', 'outdoor'). "
    "Only put a need in `accessibility` when the user stated it."
)

_RANKING_INSTRUCTION = (
    "You rank candidate places for a user's request. "
    "Return ONLY the JSON object. "
    "You may ONLY reference `place_id` values from the candidate list; never invent one. "
    "Skip candidates that do not fit. "
    "`reason` must describe suitability for the request, and must not state facts about the "
    "place (no opening hours, prices, ratings or facilities) because you cannot verify them. "
    "`matches` lists which parts of the request it satisfies."
)


class RecommendationService:
    """Intent extraction + typed recommendations over verified places."""

    def __init__(
        self,
        *,
        ai_service: object,
        geoapify: GeoapifyClient,
        max_results: int = 10,
        max_calls: int = 5,
    ) -> None:
        self._ai = ai_service
        self._geo = geoapify
        self._max_results = max_results
        self._max_calls = max_calls

    # ------------------------------------------------------------------ intent
    @property
    def available(self) -> bool:
        """Whether real place data can be searched (a provider key is configured)."""
        return bool(getattr(self._geo, "available", False))

    async def extract_intent(
        self,
        *,
        prompt: str,
        location: tuple[float, float] | None,
        location_label: str | None,
    ) -> tuple[TravelIntent, _IntentExtraction]:
        extraction = await self._extract(prompt, candidates=None)
        return self._build_intent(extraction, location, location_label), extraction

    async def _rank(
        self, prompt: str, candidates: list[VerifiedPlace]
    ) -> list[_RankedCandidate]:
        """Ask the model to rank candidates it is not allowed to invent."""
        listing = "\n".join(
            f"- {place.place_id}: {place.name}"
            + (f" ({place.formatted_address})" if place.formatted_address else "")
            for place in candidates[:20]
        )
        result = await self._call_structured(
            model=_Ranking,
            prompt=(
                f"User request: {prompt}\n\n"
                f"Rank ALL of these candidates for that request.\n{listing}"
            ),
            instruction=_RANKING_INSTRUCTION,
        )
        return result.ranked  # type: ignore[attr-defined]

    def _build_intent(
        self,
        extraction: _IntentExtraction,
        location: tuple[float, float] | None,
        location_label: str | None,
        transport_override: TransportPreference | None = None,
    ) -> TravelIntent:
        from app.services.geoapify.models import GeoPoint

        assumptions: list[str] = []
        unknown: list[str] = []

        # NO default category. A request that names no category arrives here with an empty
        # list, and the caller reports "nothing to search for" instead of silently searching
        # for cafes. Filling this in made a nonsense query return cafe results.
        categories = list(extraction.categories)

        radius = extraction.search_radius_meters
        if radius <= 0:
            radius = DEFAULT_RADIUS_METERS
            assumptions.append(
                f"search_radius_meters={radius} (default: user gave no radius)"
            )

        # An explicit client filter is the user's choice, not a default: claiming "default:
        # user gave no preference" while routing with the client's mode was a false
        # disclosure.
        transport = transport_override or extraction.transport
        if transport == "unspecified":
            transport_resolved: TransportPreference = DEFAULT_TRANSPORT
            assumptions.append(
                f"transport={transport_resolved} (default: user gave no preference)"
            )
        else:
            transport_resolved = cast(TransportPreference, transport)

        # Area: an explicitly shared position is trusted as a position. Anything else is a
        # default region and must say so.
        if location is not None:
            area = SearchArea(
                center=GeoPoint(latitude=location[0], longitude=location[1]),
                origin="user_selected",
                label=location_label,
            )
        else:
            area = SearchArea(
                center=GeoPoint(
                    latitude=DEFAULT_REGION_CENTER[0], longitude=DEFAULT_REGION_CENTER[1]
                ),
                origin="default_region",
                label=DEFAULT_REGION_LABEL,
            )
            assumptions.append(
                f"area={DEFAULT_REGION_LABEL} (default: no location was shared)"
            )

        # Sentinels become None again: an unstated constraint stays unknown.
        minutes = extraction.available_minutes or None
        budget = extraction.budget_amount or None
        currency = _normalise_currency(extraction.budget_currency)
        for name, value in (
            ("available_minutes", minutes),
            ("budget_amount", budget),
            ("budget_currency", currency),
            ("accessibility", extraction.accessibility),
        ):
            if not value:
                unknown.append(name)

        return TravelIntent(
            activities=extraction.activities,
            categories=categories,
            area=area,
            search_radius_meters=radius,
            available_minutes=minutes,
            budget_amount=budget,
            budget_currency=currency,
            transport=transport_resolved,
            preferences=extraction.preferences,
            accessibility=extraction.accessibility,
            assumptions=assumptions,
            unknown=unknown,
        )

    async def _extract(
        self, prompt: str, *, candidates: list[VerifiedPlace] | None
    ) -> _IntentExtraction:
        # One silent retry: a flaky provider intermittently returns nothing usable for this
        # small structured call, and failing the whole nearby search over it is a bad trade.
        for attempt in range(2):
            try:
                return await self._call_structured(  # type: ignore[return-value]
                    model=_IntentExtraction,
                    prompt=prompt,
                    instruction=_EXTRACTION_INSTRUCTION,
                )
            except ApiError as exc:
                if attempt == 0 and exc.code in (
                    ErrorCode.AI_PROVIDER_ERROR,
                    ErrorCode.AI_UNAVAILABLE,
                ):
                    logger.info("recommend.extract retry code=%s", exc.code)
                    continue
                raise

    async def _call_structured(
        self, *, model: type[BaseModel], prompt: str, instruction: str
    ) -> Any:
        try:
            result = await self._ai.generate_structured(  # type: ignore[attr-defined]
                StructuredGenerationRequest(
                    prompt=prompt,
                    response_model=model,
                    system_instruction=instruction,
                    temperature=0.1,
                )
            )
        except ApiError:
            raise
        except Exception as exc:  # pragma: no cover - provider-specific
            raise ApiError(
                503, ErrorCode.AI_PROVIDER_ERROR, "Recommendation request failed."
            ) from exc
        return result.data if hasattr(result, "data") else result

    # --------------------------------------------------------- recommendations
    async def recommend(
        self, request: IntentBasedRecommendationRequest
    ) -> IntentBasedRecommendationResponse:
        if not self._geo.available:
            raise ApiError(
                503,
                ErrorCode.AI_UNAVAILABLE,
                "The geospatial provider is not configured; recommendations need real place "
                "data.",
            )

        location = (
            (request.location.latitude, request.location.longitude)
            if request.location
            else None
        )

        # Call 1: extract intent only (no candidates yet, so this is cheap).
        extraction = await self._extract(request.prompt, candidates=None)
        # An explicit filter from the client overrides extraction, and must not then be
        # reported as a default the user never expressed.
        intent = self._build_intent(
            extraction, location, request.location_label, request.transport
        )

        assert intent.area is not None  # always set by _build_intent

        # Fallback when the model extracted no category but the user clearly typed one.
        if not intent.categories:
            keyword_categories = _keyword_categories(request.prompt)
            if keyword_categories:
                logger.info(
                    "recommend.keyword_fallback categories=%s",
                    ",".join(keyword_categories),
                )
                intent = intent.model_copy(update={"categories": keyword_categories})

        # No category means there is nothing concrete to search for. Reporting that is
        # honest; inventing a default category made a nonsense query return cafe results.
        if not intent.categories:
            return IntentBasedRecommendationResponse(
                status="empty",
                intent=intent,
                recommendations=[],
                grounding="unverified",
                sources=[],
                warnings=[],
                limitations=[
                    "I could not tell what kind of place you are looking for, so nothing "
                    "is recommended rather than guessing. Try naming a category, for "
                    "example coffee, food, museums or parks."
                ],
                model=self._model_name(),
                request_id="",
                provider="",
                fallback_used=False,
            )

        places, tool_failed, failures = await self._search(intent, request.max_results)

        if not places:
            return IntentBasedRecommendationResponse(
                status="partial" if tool_failed else "empty",
                intent=intent,
                recommendations=[],
                grounding="unverified",
                sources=[],
                warnings=list(failures),
                limitations=[
                    "No provider-backed place matched this request, so nothing is "
                    "recommended rather than guessing."
                ],
                model=self._model_name(),
                request_id="",
                provider="",
                fallback_used=False,
            )

        # Call 2: rank the real candidates. This is the only other provider round-trip.
        rank_failed = False
        try:
            ranked = await self._rank(request.prompt, places)
        except ApiError as exc:
            logger.info("ranking failed, keeping verified places unranked: %s", exc)
            ranked = []
            rank_failed = True
            failures.append("Places could not be ranked for your request.")
        recommendations = self._assemble(places, ranked, intent, request.max_results)

        grounding: str = "verified"
        if tool_failed or rank_failed:
            grounding = "partial" if recommendations else "unverified"
        if intent.area.origin != "user_selected":
            # A default region is a weaker basis than an explicit position.
            grounding = "partial" if grounding == "verified" else grounding

        return IntentBasedRecommendationResponse(
            status="partial" if (tool_failed or rank_failed) else "ok",
            intent=intent,
            recommendations=recommendations,
            grounding=grounding,  # type: ignore[arg-type]
            sources=_sources(places=places, route=None, model=self._model_name()),
            warnings=list(failures),
            limitations=[],
            model=self._model_name(),
            request_id="",
        )

    async def _search(
        self, intent: TravelIntent, limit: int
    ) -> tuple[list[VerifiedPlace], bool, list[str]]:
        """One provider search per distinct Geoapify category group, bounded by ``max_calls``.

        Results are collected **round-robin**, one place per category per pass. Filling the
        list category-by-category let the first category (usually a cafe) consume the whole
        quota, so a request for "coffee, a museum and a park" came back as cafes only.
        """
        assert intent.area is not None
        groups: list[str] = []
        for category in intent.categories:
            for group in _CATEGORY_TO_GEOAPIFY.get(category, ["tourism.attraction"]):
                if group not in groups:
                    groups.append(group)
        if not groups:
            return [], False, []

        failures: list[str] = []
        per_group: list[list[VerifiedPlace]] = []
        calls = 0

        for group in groups:
            if calls >= self._max_calls:
                failures.append(
                    f"Stopped after the {self._max_calls}-lookup limit for one request."
                )
                break
            calls += 1
            try:
                found = await self._geo.find_nearby_places(
                    NearbyQuery(
                        center=intent.area.center,
                        radius_meters=intent.search_radius_meters or DEFAULT_RADIUS_METERS,
                        categories=[group],
                        limit=min(limit, self._max_results),
                    )
                )
            except Exception as exc:  # quota, provider error, timeout
                logger.info("recommendation search failed for %s: %s", group, exc)
                failures.append(
                    "Some place categories could not be retrieved from the map provider."
                )
                per_group.append([])
                continue
            per_group.append(list(found))

        # Round-robin: every category that returned anything contributes before any
        # category contributes twice.
        results: list[VerifiedPlace] = []
        seen: set[str] = set()
        depth = 0
        while len(results) < limit:
            added = False
            for found in per_group:
                if depth >= len(found):
                    continue
                place = found[depth]
                if place.place_id in seen:
                    continue
                seen.add(place.place_id)
                results.append(place)
                added = True
                if len(results) >= limit:
                    break
            if not added:
                break
            depth += 1

        return results, bool(failures), failures

    def _assemble(
        self,
        places: list[VerifiedPlace],
        ranked: list[_RankedCandidate],
        intent: TravelIntent,
        limit: int,
    ) -> list[PlaceRecommendation]:
        by_id = {place.place_id: place for place in places}
        out: list[PlaceRecommendation] = []

        for candidate in ranked:
            place = by_id.get(candidate.place_id)
            if place is None:
                # The model referenced something that was never offered: drop it.
                logger.warning("dropped hallucinated place id in ranking")
                continue
            if any(item.place_id == place.place_id for item in out):
                continue
            out.append(
                self._to_recommendation(place, candidate, intent)
            )
            if len(out) >= limit:
                break

        # Only what the model actually ranked is recommended. Padding the list with
        # unranked candidates produced cards with no explanation, which implied a match
        # that was never claimed.
        return out

    def _to_recommendation(
        self,
        place: VerifiedPlace,
        candidate: _RankedCandidate | None,
        intent: TravelIntent,
    ) -> PlaceRecommendation:
        distance = None
        if intent.area is not None:
            distance = haversine_meters(intent.area.center, place.point)
        return PlaceRecommendation(
            place_id=place.place_id,
            name=place.name,
            point=place.point,
            # Facts: straight from the provider record, nothing synthesised.
            verified=VerifiedAttributes.of(place),
            # Opinion: clearly separated so the UI never presents it as a fact.
            inferred=InferredAttributes(
                reason=(candidate.reason if candidate else "")[:280],
                confidence=(candidate.confidence if candidate else 0.5),
                matches=(candidate.matches if candidate else []),
            ),
            distance_meters=round(distance, 1) if distance is not None else None,
        )

    def _model_name(self) -> str:
        return getattr(self._ai, "model_name", "") or ""


_CURRENCY_SYMBOLS: dict[str, str] = {
    "RP": "IDR",
    "IDR": "IDR",
    "$": "USD",
    "US$": "USD",
    "€": "EUR",
    "£": "GBP",
    "¥": "JPY",
}


def _normalise_currency(raw: str | None) -> str | None:
    cleaned = (raw or "").strip()
    if not cleaned:
        return None
    mapped = _CURRENCY_SYMBOLS.get(cleaned.upper(), cleaned.upper())
    return mapped if len(mapped) == 3 and mapped.isalpha() else None
