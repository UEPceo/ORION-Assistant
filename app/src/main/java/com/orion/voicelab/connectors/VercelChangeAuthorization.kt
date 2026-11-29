package com.orion.voicelab.connectors

/**
 * Owner-controlled authorization boundary for every Vercel mutation or resource-consuming action.
 * The phrase must be the entire user message; quoted text or planner-generated arguments do not count.
 */
object VercelChangeAuthorization {
    const val REQUIRED_PHRASE = "Cambio autorizado por Eduardo alamo García"

    fun isExplicitlyAuthorized(userMessage: String): Boolean =
        userMessage.trim() == REQUIRED_PHRASE
}
