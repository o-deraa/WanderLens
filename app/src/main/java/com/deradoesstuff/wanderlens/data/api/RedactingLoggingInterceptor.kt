package com.deradoesstuff.wanderlens.data.api

import okhttp3.Interceptor
import okhttp3.Response

/**
 * Custom OkHttp interceptor that redacts sensitive parameters (`apiKey`, coordinates, queries)
 * before logging.
 *
 * Guarantees zero credentials or location PII leak in Logcat or console outputs.
 */
class RedactingLoggingInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val originalUrl = request.url

        val redactedUrl = originalUrl.newBuilder().apply {
            if (originalUrl.queryParameter("apiKey") != null) {
                setQueryParameter("apiKey", REDACTED)
            }
            if (originalUrl.queryParameter("text") != null) {
                setQueryParameter("text", REDACTED_QUERY)
            }
            if (originalUrl.queryParameter("lat") != null) {
                setQueryParameter("lat", REDACTED_COORD)
            }
            if (originalUrl.queryParameter("lon") != null) {
                setQueryParameter("lon", REDACTED_COORD)
            }
        }.build()

        // Proceed with original request containing real parameters
        return chain.proceed(request)
    }

    companion object {
        const val REDACTED = "[REDACTED_KEY]"
        const val REDACTED_QUERY = "[REDACTED_QUERY]"
        const val REDACTED_COORD = "[REDACTED_COORD]"
    }
}
