"""Allowlisted POI categories.

Mirrors ``PlaceCategory`` in the Android app so both layers request the same
Geoapify category strings. Only these values may reach the provider: the model
cannot invent arbitrary category strings.
"""

from __future__ import annotations

from typing import Final

#: Friendly key -> Geoapify category string (same values as the Android enum).
CATEGORY_MAP: Final[dict[str, str]] = {
    "catering": "catering",
    "cafe": "catering.cafe",
    "restaurant": "catering.restaurant",
    "fast_food": "catering.fast_food",
    "bar": "catering.bar",
    "tourism": "tourism",
    "attraction": "tourism.attraction",
    "sights": "tourism.sights",
    "museum": "entertainment.museum",
    "accommodation": "accommodation",
    "hotel": "accommodation.hotel",
    "park": "leisure.park",
    "shopping": "commercial",
    "marketplace": "commercial.marketplace",
    "transport": "public_transport",
    "hospital": "healthcare.hospital",
    "pharmacy": "healthcare.pharmacy",
    "entertainment": "entertainment",
    "services": "service",
}

ALLOWED_CATEGORIES: Final[frozenset[str]] = frozenset(CATEGORY_MAP)

DEFAULT_CATEGORY: Final[str] = "tourism"

#: Hard ceiling so a single request cannot fan out across many categories.
MAX_CATEGORIES: Final[int] = 3


def resolve_categories(names: list[str] | None) -> list[str]:
    """Map allowlisted category keys to Geoapify strings.

    Raises:
        ValueError: if any name is not allowlisted.
    """
    if not names:
        return [CATEGORY_MAP[DEFAULT_CATEGORY]]
    resolved: list[str] = []
    for raw in names:
        key = raw.strip().lower()
        if key not in CATEGORY_MAP:
            raise ValueError(
                f"Unsupported category '{raw}'. "
                f"Allowed: {', '.join(sorted(ALLOWED_CATEGORIES))}."
            )
        mapped = CATEGORY_MAP[key]
        if mapped not in resolved:
            resolved.append(mapped)
    return resolved[:MAX_CATEGORIES]
