package com.deradoesstuff.wanderlens.data.repository

import com.deradoesstuff.wanderlens.data.api.AiBackendClientFactory
import com.deradoesstuff.wanderlens.data.api.dto.PlaceRecommendationDto
import com.deradoesstuff.wanderlens.data.api.dto.RecommendationResponseDto
import com.deradoesstuff.wanderlens.domain.model.AiGrounding
import com.deradoesstuff.wanderlens.domain.model.AreaOrigin
import com.deradoesstuff.wanderlens.domain.model.MatchStrength
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Smart Explore wire-contract tests.
 *
 * The important assertions are about what must NOT be invented: a missing budget stays
 * null, missing opening hours stay null, and inferred suitability never leaks into the
 * verified fields.
 */
class RecommendationMappingTest {

    private val json = AiBackendClientFactory.json

    @Test
    fun `full recommendation payload maps every field`() {
        val payload = """
            {
              "status": "ok",
              "intent": {
                "activities": ["grab coffee"],
                "categories": ["cafe"],
                "area": {"center": {"latitude": -7.2575, "longitude": 112.7521},
                         "origin": "user_selected", "label": "Here"},
                "search_radius_meters": 1500,
                "available_minutes": 45,
                "budget_amount": 50000,
                "budget_currency": "IDR",
                "transport": "walk",
                "preferences": ["quiet"],
                "accessibility": ["wheelchair_accessible"],
                "assumptions": ["search_radius_meters=1500 (default)"],
                "unknown": []
              },
              "recommendations": [
                {
                  "place_id": "id-a",
                  "name": "Kopi A",
                  "point": {"latitude": -7.25, "longitude": 112.75},
                  "verified": {
                    "formatted_address": "Jl. Test 1",
                    "categories": ["catering.cafe"],
                    "city": "Surabaya",
                    "opening_hours": "Mo-Su 08:00-22:00"
                  },
                  "inferred": {
                    "reason": "Quiet and close by",
                    "confidence": 0.82,
                    "matches": ["quiet"]
                  },
                  "distance_meters": 120.5,
                  "attribution": "© OpenStreetMap contributors"
                }
              ],
              "grounding": "verified",
              "warnings": [],
              "model": "m",
              "request_id": "r",
              "provider": "groq",
              "fallback_used": true
            }
        """.trimIndent()

        val result = mapRecommendations(json.decodeFromString<RecommendationResponseDto>(payload))

        // Intent: stated values survive verbatim.
        assertEquals(listOf("grab coffee"), result.intent.activities)
        assertEquals(45, result.intent.availableMinutes)
        assertEquals(50_000.0, result.intent.budgetAmount ?: 0.0, 0.0)
        assertEquals("IDR", result.intent.budgetCurrency)
        assertEquals(TravelMode.WALK, result.intent.transport)
        assertEquals(listOf("wheelchair_accessible"), result.intent.accessibility)
        assertTrue(result.intent.area?.isUserSelected == true)
        assertEquals(AreaOrigin.USER_SELECTED, result.intent.area?.origin)

        // Recommendation facts vs opinions stay separate.
        val place = result.recommendations.single()
        assertEquals("id-a", place.placeId)
        assertEquals("Kopi A", place.displayTitle)
        assertEquals("Surabaya", place.verified.city)
        assertEquals("Mo-Su 08:00-22:00", place.verified.openingHours)
        assertEquals("Quiet and close by", place.inferred.reason)
        assertEquals(MatchStrength.STRONG, place.inferred.strength)
        assertEquals(120.5, place.distanceMeters ?: 0.0, 0.0)

        assertEquals(AiGrounding.VERIFIED, result.grounding)
        assertTrue(result.fallbackUsed)
    }

    @Test
    fun `unstated constraints stay null rather than defaulting`() {
        val payload = """
            {
              "status": "ok",
              "intent": {"categories": ["cafe"]},
              "recommendations": [],
              "grounding": "unverified",
              "model": "m",
              "request_id": "r"
            }
        """.trimIndent()

        val intent = mapRecommendations(
            json.decodeFromString<RecommendationResponseDto>(payload),
        ).intent

        // Nothing was stated, so nothing may be invented.
        assertNull(intent.availableMinutes)
        assertNull(intent.budgetAmount)
        assertNull(intent.budgetCurrency)
        assertNull(intent.transport)
        assertTrue(intent.accessibility.isEmpty())
        assertFalse(intent.area != null && intent.area.isUserSelected)
    }

    @Test
    fun `missing opening hours stay null instead of being synthesised`() {
        val dto = PlaceRecommendationDto(
            placeId = "id-a",
            name = "Kopi A",
            point = com.deradoesstuff.wanderlens.data.api.dto.GeoPointDto(-7.25, 112.75),
            verified = com.deradoesstuff.wanderlens.data.api.dto.VerifiedAttributesDto(
                city = "Surabaya",
            ),
        )

        val place = dto.toDomain()

        assertNull(place.verified.openingHours)
        assertEquals("Surabaya", place.verified.city)
        // No reason supplied means no reason invented.
        assertEquals("", place.inferred.reason)
    }

    @Test
    fun `default region is flagged so the ui can disclose it`() {
        val payload = """
            {
              "status": "empty",
              "intent": {"area": {"center": {"latitude": -7.25, "longitude": 112.75},
                                  "origin": "default_region", "label": "Surabaya (default)"}},
              "recommendations": [],
              "grounding": "unverified",
              "model": "m",
              "request_id": "r"
            }
        """.trimIndent()

        val intent = mapRecommendations(
            json.decodeFromString<RecommendationResponseDto>(payload),
        ).intent

        assertNotNull(intent.area)
        assertFalse(intent.area!!.isUserSelected)
        assertEquals(AreaOrigin.DEFAULT_REGION, intent.area?.origin)
    }

    @Test
    fun `inferred confidence is clamped to a sane range`() {
        val outOfRange = PlaceRecommendationDto(
            placeId = "x",
            name = "X",
            point = com.deradoesstuff.wanderlens.data.api.dto.GeoPointDto(0.0, 0.0),
            inferred = com.deradoesstuff.wanderlens.data.api.dto.InferredAttributesDto(
                reason = "r",
                confidence = 5.0,
            ),
        )
        assertEquals(1.0, outOfRange.toDomain().inferred.confidence, 0.0)
    }

    @Test
    fun `recommendation coordinates are clamped`() {
        val dto = PlaceRecommendationDto(
            placeId = "x",
            name = "X",
            point = com.deradoesstuff.wanderlens.data.api.dto.GeoPointDto(999.0, -999.0),
        )
        val point = dto.toDomain().point
        assertEquals(90.0, point.latitude, 0.0)
        assertEquals(-180.0, point.longitude, 0.0)
    }

    @Test
    fun `match strength bands are stable`() {
        assertEquals(MatchStrength.STRONG, com.deradoesstuff.wanderlens.domain.model
            .InferredAttributes(confidence = 0.9).strength)
        assertEquals(MatchStrength.PLAUSIBLE, com.deradoesstuff.wanderlens.domain.model
            .InferredAttributes(confidence = 0.5).strength)
        assertEquals(MatchStrength.WEAK, com.deradoesstuff.wanderlens.domain.model
            .InferredAttributes(confidence = 0.1).strength)
    }
}
