package com.deradoesstuff.wanderlens.data.repository

import com.deradoesstuff.wanderlens.data.api.AiBackendClientFactory
import com.deradoesstuff.wanderlens.data.api.dto.AiStatusDto
import com.deradoesstuff.wanderlens.data.api.dto.GeoPointDto
import com.deradoesstuff.wanderlens.data.api.dto.GroundedChatResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.ModelInfoDto
import com.deradoesstuff.wanderlens.data.api.dto.ProviderStateDto
import com.deradoesstuff.wanderlens.data.api.dto.ProvidersDto
import com.deradoesstuff.wanderlens.data.api.dto.RouteInfoDto
import com.deradoesstuff.wanderlens.data.api.dto.SourceAttributionDto
import com.deradoesstuff.wanderlens.data.api.dto.VerifiedPlaceDto
import com.deradoesstuff.wanderlens.domain.model.AiGrounding
import com.deradoesstuff.wanderlens.domain.model.AiProvider
import com.deradoesstuff.wanderlens.domain.model.PlaceCategory
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wire-contract tests against the real backend payload shapes.
 *
 * These lock the DTO field names to the FastAPI OpenAPI schema (`snake_case`), so a rename on
 * either side breaks a test instead of silently producing empty UI.
 */
class AiDtoMappingTest {

    private val json = AiBackendClientFactory.json

    @Test
    fun `grounded response deserializes with all provenance fields`() {
        val payload = """
            {
              "answer": "Cafe One is nearby.",
              "grounding": "verified",
              "places": [
                {
                  "place_id": "51a8e6cd3c94305c4059915fe40a9409",
                  "name": "Cafe One",
                  "formatted_address": "Jl. Test 1, Surabaya",
                  "point": {"latitude": -7.2575, "longitude": 112.7521},
                  "categories": ["catering.cafe"],
                  "city": "Surabaya",
                  "district": "Simokerto",
                  "country": "Indonesia",
                  "postcode": "60134",
                  "opening_hours": "Mo-Su 08:00-22:00",
                  "provider": "geoapify",
                  "attribution": "© OpenStreetMap contributors"
                }
              ],
              "route": {
                "mode": "walk",
                "distance_meters": 1309.0,
                "duration_seconds": 1185.6,
                "straight_line_distance_meters": 1290.4,
                "legs": [{"distance_meters": 1309.0, "duration_seconds": 1185.6}],
                "waypoints": [
                  {"latitude": -7.2575, "longitude": 112.7521},
                  {"latitude": -7.26, "longitude": 112.76}
                ],
                "geometry_point_count": 2,
                "provider": "geoapify",
                "attribution": "© OpenStreetMap contributors"
              },
              "sources": [
                {"provider": "geoapify", "detail": "1 verified place record(s)",
                 "attribution": "© OpenStreetMap contributors via Geoapify"},
                {"provider": "gemini", "detail": "natural-language answer"}
              ],
              "warnings": ["Geospatial provider is not configured."],
              "limitations": ["No map data was retrieved."],
              "tool_calls": [
                {"name": "find_nearby_places", "status": "ok", "result_count": 1}
              ],
              "model": "gemini-3.8-flash",
              "usage": {"prompt_tokens": 40, "output_tokens": 16, "total_tokens": 56},
              "finish_reason": "STOP",
              "request_id": "req-1",
              "provider": "groq",
              "fallback_used": true
            }
        """.trimIndent()

        val dto = json.decodeFromString<GroundedChatResponseDto>(payload)
        val answer = mapGrounded(dto)

        assertEquals("Cafe One is nearby.", answer.answer)
        assertEquals(AiGrounding.VERIFIED, answer.grounding)
        assertEquals(AiProvider.GROQ, answer.provider)
        assertTrue(answer.fallbackUsed)
        assertEquals("gemini-3.8-flash", answer.model)
        assertEquals("req-1", answer.requestId)
        assertTrue(answer.hasVerifiedGeography)

        // Verified place mapping preserves the stable provider id and coordinates.
        val place = answer.places.single()
        assertEquals("51a8e6cd3c94305c4059915fe40a9409", place.placeId)
        assertEquals("Cafe One", place.name)
        assertEquals(-7.2575, place.point.latitude, 0.0)
        assertEquals(112.7521, place.point.longitude, 0.0)
        // NOTE: `PlaceCategory.fromGeoapifyString` matches the first enum entry whose
        // Geoapify prefix is contained, so "catering.cafe" resolves to CATERING rather than
        // CAFES. That is pre-existing P3 behaviour, asserted here so it cannot change silently.
        assertEquals(PlaceCategory.CATERING, place.category)
        assertEquals("Mo-Su 08:00-22:00", place.openingHours)
        assertEquals("© OpenStreetMap contributors", place.attribution)

        // Routed distance is distinct from the straight line.
        val route = requireNotNull(answer.route)
        assertEquals("walk", route.mode)
        assertEquals("Walking", route.modeLabel)
        assertEquals(1309.0, route.distanceMeters, 0.0)
        assertEquals(1290.4, route.straightLineDistanceMeters, 0.0)

        assertEquals(2, answer.sources.size)
        assertEquals(AiProvider.GEMINI, answer.sources.last().provider)
        assertEquals(1, answer.toolCalls.single().resultCount)
        assertEquals(56, answer.usage?.totalTokens)
    }

    @Test
    fun `unknown provider and grounding degrade instead of throwing`() {
        val dto = GroundedChatResponseDto(
            answer = "x",
            grounding = "not-a-real-value",
            provider = "some-new-provider",
            places = listOf(
                VerifiedPlaceDto(
                    placeId = "p",
                    name = "P",
                    point = GeoPointDto(0.0, 0.0),
                    categories = listOf("totally.unknown.category"),
                ),
            ),
        )
        val answer = mapGrounded(dto)

        assertEquals(AiGrounding.UNKNOWN, answer.grounding)
        assertEquals(AiProvider.UNKNOWN, answer.provider)
        assertEquals(PlaceCategory.OTHER, answer.places.single().category)
        assertFalse(answer.hasVerifiedGeography)
    }

    @Test
    fun `missing optional fields default safely`() {
        val dto = json.decodeFromString<GroundedChatResponseDto>(
            """{"answer":"hi","grounding":"unverified","model":"m","request_id":"r"}""",
        )
        val answer = mapGrounded(dto)

        assertEquals("hi", answer.answer)
        assertEquals(AiGrounding.UNVERIFIED, answer.grounding)
        assertTrue(answer.places.isEmpty())
        assertNull(answer.route)
        assertTrue(answer.sources.isEmpty())
        // A missing provider field must not be reported as Gemini.
        assertEquals(AiProvider.UNKNOWN, answer.provider)
        assertFalse(answer.fallbackUsed)
    }

    @Test
    fun `out of range coordinates are clamped rather than trusted`() {
        val dto = GroundedChatResponseDto(
            answer = "x",
            grounding = "verified",
            places = listOf(
                VerifiedPlaceDto(
                    placeId = "p",
                    name = "P",
                    point = GeoPointDto(latitude = 999.0, longitude = -999.0),
                ),
            ),
        )
        val point = mapGrounded(dto).places.single().point
        assertEquals(90.0, point.latitude, 0.0)
        assertEquals(-180.0, point.longitude, 0.0)
    }

    @Test
    fun `route with an unknown mode keeps a readable label`() {
        val route = RouteInfoDto(mode = "hovercraft").toDomain()
        assertEquals("hovercraft", route.mode)
        assertEquals("Hovercraft", route.modeLabel)
    }

    @Test
    fun `status maps provider routing and quota state`() {
        val dto = AiStatusDto(
            status = "available",
            model = ModelInfoDto(identifier = "gemini-3.8-flash", provider = "gemini"),
            features = mapOf("chat" to true, "grounded_chat" to true),
            limits = mapOf(
                "requests_remaining" to JsonPrimitive(42),
                "max_history_messages" to JsonPrimitive(10),
            ),
            providers = ProvidersDto(
                primary = "gemini",
                fallback = "groq",
                fallbackEnabled = true,
                providers = mapOf(
                    "gemini" to ProviderStateDto(
                        available = false,
                        model = "gemini-3.8-flash",
                        circuit = null,
                    ),
                    "groq" to ProviderStateDto(
                        available = true,
                        model = "openai/gpt-oss-120b",
                        requestsRemaining = 499,
                        tokensRemaining = 99_000,
                    ),
                ),
            ),
            geospatial = mapOf("status" to JsonPrimitive("available")),
        )

        val status = mapStatus(dto)

        assertTrue(status.available)
        assertEquals(AiProvider.GEMINI, status.primary)
        assertEquals(AiProvider.GROQ, status.fallback)
        assertTrue(status.fallbackEnabled)
        assertTrue(status.geospatialAvailable)
        assertTrue(status.groundedChatEnabled)
        assertEquals(42L, status.requestsRemaining)
        assertEquals(10, status.maxHistoryMessages)
        assertEquals(2, status.providers.size)
        // Gemini is unavailable, so the active provider is the fallback.
        assertEquals(AiProvider.GROQ, status.activeProvider)
    }

    @Test
    fun `status without provider block falls back to model provider`() {
        val status = mapStatus(
            AiStatusDto(
                status = "unavailable",
                model = ModelInfoDto(provider = "gemini"),
                reason = "GEMINI_API_KEY is not configured",
            ),
        )

        assertFalse(status.available)
        assertEquals(AiProvider.GEMINI, status.primary)
        assertTrue(status.providers.isEmpty())
        assertEquals("GEMINI_API_KEY is not configured", status.reason)
    }

    @Test
    fun `actual backend status payload parses despite mixed value types`() {
        // Regression: `limits` and `geospatial` mix numbers, booleans and strings. Typing
        // them as Map<String, Long> made the whole status fail, so the UI showed
        // "AI status unavailable". This is a verbatim payload from the running backend.
        val payload = """
            {
              "status": "available",
              "model": {"identifier": "gemini-3.8-flash", "provider": "gemini", "tier": "free"},
              "features": {"chat": true, "structured_generation": true,
                           "grounded_chat": true, "multimodal": false,
                           "provider_fallback": true},
              "limits": {"timeout_seconds": 30, "max_output_tokens": 1024,
                         "max_concurrent_requests": 2, "request_budget": 50,
                         "requests_remaining": 0, "max_tool_calls": 5,
                         "max_tool_iterations": 3, "max_history_messages": 10,
                         "geoapify_daily_credit_budget": 500,
                         "geoapify_credits_remaining": 498, "max_provider_switches": 1,
                         "circuit_breaker_threshold": 3,
                         "circuit_breaker_cooldown_seconds": 300},
              "reason": null,
              "geospatial": {"status": "available", "reason": null,
                             "daily_credit_budget": 500, "credits_remaining": 498,
                             "shared_account_quota": true,
                             "note": "Backend and Android app share one Geoapify account quota."},
              "providers": {"primary": "gemini", "fallback": "groq",
                            "fallback_enabled": true, "providers": {}}
            }
        """.trimIndent()

        val status = mapStatus(json.decodeFromString<AiStatusDto>(payload))

        assertTrue(status.available)
        assertTrue(status.geospatialAvailable)
        assertTrue(status.groundedChatEnabled)
        assertEquals(0L, status.requestsRemaining)
        assertEquals(10, status.maxHistoryMessages)
        assertTrue(status.fallbackEnabled)
        assertEquals(AiProvider.GEMINI, status.primary)
        assertEquals(AiProvider.GROQ, status.fallback)
    }

    @Test
    fun `status with missing limits does not throw`() {
        val status = mapStatus(
            json.decodeFromString<AiStatusDto>("""{"status":"available"}"""),
        )
        assertTrue(status.available)
        assertNull(status.requestsRemaining)
        assertEquals(10, status.maxHistoryMessages)
    }

    @Test
    fun `error envelope deserializes to typed fields`() {
        val dto = json.decodeFromString<com.deradoesstuff.wanderlens.data.api.dto.ApiErrorBodyDto>(
            """{"error":{"code":"ai_quota_exceeded","message":"free tier spent","retryable":true},"request_id":"r"}""",
        )
        assertEquals("ai_quota_exceeded", dto.error.code)
        assertEquals("free tier spent", dto.error.message)
        assertTrue(dto.error.retryable)
    }

    @Test
    fun `source attribution maps the gemini provider`() {
        val source = SourceAttributionDto(provider = "gemini", detail = "1 place").toDomain()
        assertEquals(AiProvider.GEMINI, source.provider)
        assertEquals("1 place", source.detail)
        assertEquals(AiProvider.UNKNOWN, AiProvider.fromWire("geoapify"))
    }
}
