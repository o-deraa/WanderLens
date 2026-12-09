"""Nearby restaurant discovery for the food mode (P6.5).

Deliberately a thin layer over the existing Smart Explore pipeline: same intent handling,
same provider search, same hallucination filtering. The only thing added here is honesty —
a provider record says *where a restaurant is and what category it has*, never that it
serves the dish in the photograph. That claim is not made anywhere in the response.
"""

from __future__ import annotations

import logging

from app.core.errors import ApiError, ErrorCode
from app.schemas.grounded import SourceAttribution
from app.schemas.recommendations import IntentBasedRecommendationRequest
from app.schemas.vision_features import (
    NearbyRestaurantItem,
    NearbyRestaurantRequest,
    NearbyRestaurantResponse,
)
from app.services.ai.recommend import RecommendationService
from app.services.geoapify.models import GeoPoint, VerifiedPlace

logger = logging.getLogger(__name__)

#: Disclosed on every response.
DISH_CLAIM_LIMITATION = (
    "A map listing does not say what a kitchen serves. These are restaurants that may be "
    "relevant to the dish, not places confirmed to serve it."
)

GEOAPIFY_ATTRIBUTION = "© OpenStreetMap contributors via Geoapify"

class RestaurantFinder:
    """Find provider-backed restaurants that may be relevant to a dish."""

    def __init__(self, *, recommender: RecommendationService) -> None:
        self._recommender = recommender

    async def find(self, request: NearbyRestaurantRequest) -> NearbyRestaurantResponse:
        if not self._recommender.available:
            raise ApiError(
                503,
                ErrorCode.AI_UNAVAILABLE,
                "The geospatial provider is not configured, so restaurants cannot be found.",
            )

        location = request.location
        try:
            result = await self._recommender.recommend(
                IntentBasedRecommendationRequest(
                    prompt=request.prompt,
                    location=location,
                    location_label=request.location_label,
                    transport=None,
                    max_results=request.max_results,
                )
            )
        except ApiError:
            raise
        except Exception as exc:  # pragma: no cover - provider specific
            raise ApiError(
                503,
                ErrorCode.AI_PROVIDER_ERROR,
                "Restaurant discovery failed. No restaurant data was fabricated.",
                retryable=True,
            ) from exc

        items = [_item(rec, location) for rec in result.recommendations]
        status = "ok" if items else "empty"
        if result.status == "partial":
            status = "partial"

        warnings = list(result.warnings)
        if not location:
            warnings.append(
                "No location was shared, so these restaurants were found around a default "
                "region rather than near you."
            )

        return NearbyRestaurantResponse(
            status=status,
            items=items,
            warnings=warnings,
            limitations=[DISH_CLAIM_LIMITATION, *result.limitations],
        )

def _item(rec: object, location: GeoPoint | None) -> NearbyRestaurantItem:
    """Map an explore recommendation to a restaurant item, keeping provider facts only."""
    place: VerifiedPlace = rec.place  # type: ignore[attr-defined]
    verified = rec.verified  # type: ignore[attr-defined]
    distance = None
    if location is not None:
        distance = _distance_meters(location, place.point)
    return NearbyRestaurantItem(
        place_id=place.place_id,
        name=place.name or place.formatted_address or "",
        formatted_address=verified.formatted_address,
        point=place.point,
        categories=list(verified.categories),
        distance_meters=distance,
        # Always false: the provider never states a menu.
        serves_dish_confirmed=False,
        attribution=SourceAttribution(
            provider="geoapify",
            detail="provider place record",
            attribution=GEOAPIFY_ATTRIBUTION,
        ),
    )

def _distance_meters(a: GeoPoint, b: GeoPoint) -> float:
    from math import asin, cos, radians, sin, sqrt

    lat1, lon1, lat2, lon2 = map(radians, (a.latitude, a.longitude, b.latitude, b.longitude))
    dlat, dlon = lat2 - lat1, lon2 - lon1
    h = sin(dlat / 2) ** 2 + cos(lat1) * cos(lat2) * sin(dlon / 2) ** 2
    return 2 * 6_371_000 * asin(sqrt(h))
