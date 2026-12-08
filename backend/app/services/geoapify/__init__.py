"""Geoapify geospatial client used by the AI tools.

Mirrors the endpoint conventions already used by the Android layer
(``v1/geocode/*``, ``v2/places``, ``v2/place-details``, ``v1/routing``) without
modifying or replacing it.
"""

from app.services.geoapify.client import GeoapifyClient, GeoapifyError
from app.services.geoapify.models import (
    GeoPoint,
    RouteInfo,
    RouteLegInfo,
    TravelMode,
    VerifiedPlace,
)
from app.services.geoapify.quota import GeoapifyBudget

__all__ = [
    "GeoapifyBudget",
    "GeoapifyClient",
    "GeoapifyError",
    "GeoPoint",
    "RouteInfo",
    "RouteLegInfo",
    "TravelMode",
    "VerifiedPlace",
]
