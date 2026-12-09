package com.deradoesstuff.wanderlens.domain.model

import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/**
 * Timestamp comparison for session expiry.
 *
 * The backend stores and returns UTC ISO-8601 with microseconds. Parsing is done on
 * [Instant] and never by string comparison, and an unparsable value is treated as
 * expired — a session whose lifetime cannot be determined must not be trusted.
 */
object AuthTime {

    fun isPast(isoTimestamp: String, nowMillis: Long = System.currentTimeMillis()): Boolean {
        val expiry = parse(isoTimestamp) ?: return true
        return expiry <= nowMillis
    }

    /** Epoch millis, or null when the value is not an ISO-8601 instant. */
    fun parse(isoTimestamp: String): Long? = try {
        OffsetDateTime.parse(isoTimestamp).toInstant().toEpochMilli()
    } catch (e: DateTimeParseException) {
        try {
            Instant.parse(isoTimestamp).toEpochMilli()
        } catch (e: DateTimeParseException) {
            null
        }
    }
}
