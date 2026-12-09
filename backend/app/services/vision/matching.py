"""Geographic matching for a landmark hypothesis (P6.4).

The rule this file exists to enforce: **a name from an image is not evidence of a place**.
The model proposed a name; this service asks the map provider whether such a place exists,
and returns the provider's own record — including coordinates, address and categories — or
nothing at all.

Two independent signals stay separate in the response:

* ``candidates`` are provider records. They are facts about the map.
* the confidence that the *photo* shows one of them is never computed here. Ordering by
  distance to the user's shared location is a hint, and it is labelled as such.

When the provider has no match, the response is empty. It is never padded with a plausible
landmark, because a wrong pin is worse than no pin.
"""

from __future__ import annotations

import logging

from app.core.errors import ApiError, ErrorCode
from app.schemas.grounded import SourceAttribution
from app.schemas.vision_features import (
    CoordinateSource,
    LandmarkCandidate,
    LandmarkMatchResponse,
)
from app.services.geoapify.client import GeoapifyClient
from app.services.geoapify.models import GeoPoint, VerifiedPlace

logger = logging.getLogger(__name__)

#: Bounded search: at most a handful of candidates, so the UI can present a choice.
MAX_CANDIDATES = 5

#: Reused wording so a provider record is credited the same way everywhere.
GEOAPIFY_ATTRIBUTION = "© OpenStreetMap contributors via Geoapify"

class LandmarkMatcher:
    """Resolve an AI landmark hypothesis against provider records."""

    def __init__(self, *, geoapify: GeoapifyClient) -> None:
        self._geo = geoapify

    async def match(
        self,
        *,
        name: str,
        alternatives: list[str],
        location: GeoPoint | None,
        location_label: str | None,
    ) -> LandmarkMatchResponse:
        """Search the provider for the hypothesised name.

        ``location`` is only ever what the user explicitly shared. When it is absent the
        search is unbiased text search, and the response says so.
        """
        wanted = (name or "").strip()
        if not wanted:
            # Nothing to look for: still a successful response, just empty.
            return LandmarkMatchResponse(
                status="empty",
                query="",
                candidates=[],
                coordinate_source="none",
                warnings=[
                    "No landmark name was proposed, so there is nothing to match. "
                    "Image analysis alone does not identify a place."
                ],
            )

        if not self._geo.available:
            raise ApiError(
                503,
                ErrorCode.AI_UNAVAILABLE,
                "The map provider is not configured, so a landmark cannot be matched.",
            )

        warnings: list[str] = [
            "Image recognition suggested this name; the map provider was then asked whether "
            "such a place exists. Only the provider records below are geographic facts."
        ]
        # Bounded: the primary name plus at most two alternatives, one provider call each.
        queries = [wanted] + [alt.strip() for alt in alternatives[:2] if alt.strip()]

        places: dict[str, VerifiedPlace] = {}
        failures = 0
        for query in queries:
            try:
                found = await self._geo.search_places(
                    text=query, limit=MAX_CANDIDATES, near=location
                )
            except Exception as exc:  # quota, provider error, timeout
                logger.info("landmark match failed for %r: %s", query, exc)
                failures += 1
                continue
            for place in found:
                places.setdefault(place.place_id, place)

        if failures:
            warnings.append(
                "Some candidate searches could not be completed, so the list may be "
                "incomplete."
            )

        if not places:
            return LandmarkMatchResponse(
                status="empty",
                query=wanted,
                candidates=[],
                coordinate_source=_coordinate_source(location, None),
                warnings=[
                    *warnings,
                    "The map provider returned no place with that name, so no location is "
                    "asserted. The image may show something else, or the name may be wrong.",
                ],
            )

        candidates = [
            _candidate(place, location) for place in list(places.values())[:MAX_CANDIDATES]
        ]
        # Nearest first when a location was shared; otherwise keep provider order.
        candidates.sort(key=lambda c: (c.distance_meters or float("inf")))

        return LandmarkMatchResponse(
            status="ok",
            query=wanted,
            candidates=candidates,
            coordinate_source=_coordinate_source(location, candidates[0]),
            warnings=warnings,
        )

def _candidate(place: VerifiedPlace, location: GeoPoint | None) -> LandmarkCandidate:
    distance = None
    if location is not None:
        distance = _distance_meters(location, place.point)
    return LandmarkCandidate(
        place_id=place.place_id,
        name=place.name or place.formatted_address or "",
        formatted_address=place.formatted_address,
        point=place.point,
        categories=list(place.categories),
        city=place.city,
        country=place.country,
        opening_hours=place.opening_hours,
        distance_meters=distance,
        attribution=SourceAttribution(
            provider="geoapify",
            detail="provider place record",
            attribution=GEOAPIFY_ATTRIBUTION,
        ),
    )

def _coordinate_source(
    location: GeoPoint | None, best: LandmarkCandidate | None
) -> CoordinateSource:
    """Where the returned coordinates came from. Never the model."""
    if best is not None:
        return "provider"
    if location is not None:
        return "user_shared"
    return "none"

def _distance_meters(a: GeoPoint, b: GeoPoint) -> float:
    """Great-circle distance, used only to order candidates."""
    from math import asin, cos, radians, sin, sqrt

    lat1, lon1, lat2, lon2 = map(radians, (a.latitude, a.longitude, b.latitude, b.longitude))
    dlat, dlon = lat2 - lat1, lon2 - lon1
    h = sin(dlat / 2) ** 2 + cos(lat1) * cos(lat2) * sin(dlon / 2) ** 2
    return 2 * 6_371_000 * asin(sqrt(h))
