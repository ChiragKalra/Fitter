package com.bruhascended.fitapp.util

object GeminiErrorSanitizer {
    fun sanitize(errorMessage: String?): String {
        if (errorMessage.isNullOrBlank()) {
            return "AI service is temporarily unavailable."
        }
        val msg = errorMessage.lowercase()
        return when {
            msg.contains("429") || msg.contains("resource_exhausted") || msg.contains("quota") -> {
                "AI estimation is temporarily unavailable due to rate limits. Please try again later."
            }
            msg.contains("no gemini api key") || msg.contains("api key") || msg.contains("apikey") -> {
                "AI features are not configured. Please check your API key."
            }
            msg.contains("unknownhostexception") || msg.contains("resolve host") || msg.contains("connect") || msg.contains("timeout") || msg.contains("ioexception") || msg.contains("socket") -> {
                "Could not connect to service. Please check your internet connection."
            }
            msg.contains("blocked") || msg.contains("stopped") || msg.contains("safety") -> {
                "AI service blocked or stopped the request due to content policies."
            }
            else -> {
                "AI service is temporarily unavailable."
            }
        }
    }
}
