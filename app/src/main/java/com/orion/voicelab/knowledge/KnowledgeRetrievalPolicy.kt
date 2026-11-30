package com.orion.voicelab.knowledge

import java.text.Normalizer
import java.util.Locale

/**
 * Conservative fast-path for greetings and conversational acknowledgements.
 * Only exact normalized phrases bypass knowledge retrieval; questions and
 * substantive requests always retain the retrieval path.
 */
object KnowledgeRetrievalPolicy {
    private val fastPathPhrases = setOf(
        "hola", "buenas", "buenos dias", "buenas tardes", "buenas noches",
        "que tal", "como estas", "como va", "bien", "muy bien",
        "gracias", "muchas gracias", "vale", "ok", "okay", "perfecto",
        "de acuerdo", "entiendo", "claro", "genial", "correcto",
        "si", "no", "jaja", "jeje", "continuemos", "continua",
        "sigue", "adelante", "dime", "un momento", "espera",
        "aqui estoy", "me escuchas", "estas ahi", "estoy aqui"
    )

    fun shouldRetrieve(userText: String): Boolean {
        val normalized = normalize(userText)
        if (normalized.isBlank()) return false
        return normalized !in fastPathPhrases
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
