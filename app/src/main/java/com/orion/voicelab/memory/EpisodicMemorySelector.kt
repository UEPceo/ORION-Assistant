package com.orion.voicelab.memory

import com.orion.voicelab.data.EpisodeEvidence
import com.orion.voicelab.data.EpisodicType
import java.text.Normalizer
import java.util.Locale

/**
 * Deterministic lexical retrieval over verbatim historical messages.
 * Results retain source conversation, speaker and timestamp; this layer never
 * upgrades an assistant statement into a verified fact.
 */
internal object EpisodicMemorySelector {
    private val stopWords = setOf(
        "a", "al", "algo", "como", "con", "cual", "cuando", "de", "del", "donde",
        "el", "ella", "en", "es", "esa", "ese", "esta", "este", "fue", "ha",
        "hay", "la", "las", "lo", "los", "me", "mi", "muy", "o", "para",
        "por", "que", "se", "su", "un", "una", "y", "yo"
    )

    private fun tokens(value: String): Set<String> {
        val normalized = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return normalized.split(' ').filter { (it.length >= 3 || it == "no") && it !in stopWords }.toSet()
    }


    private fun classify(text: String): EpisodicType {
        val value = text.lowercase(Locale.ROOT)
        return when {
            listOf("prefiero", "me gusta", "no me gusta", "quiero", "me interesa").any(value::contains) -> EpisodicType.PREFERENCE
            listOf("hemos decidido", "queda decidido", "acordamos", "elegimos", "decido", "decidimos").any(value::contains) -> EpisodicType.DECISION
            listOf("propongo", "podriamos", "sugiero", "propuesta", "seria buena idea").any(value::contains) -> EpisodicType.PROPOSAL
            listOf("tengo que", "debo", "pendiente", "recordar", "tarea", "hacer", "preparar", "revisar").any(value::contains) -> EpisodicType.TASK
            listOf("he completado", "ya esta hecho", "lo he enviado", "finalizado", "terminado", "fusionado").any(value::contains) -> EpisodicType.COMPLETED_ACTION
            listOf("ocurrio", "paso", "sucedio", "tengo", "tiene", "soy", "vivo", "trabajo").any(value::contains) -> EpisodicType.FACT
            else -> EpisodicType.GENERAL
        }
    }

    /** Group nearby messages from one conversation; 30-minute gaps or 8 messages split episodes. */
    fun groupIntoEpisodes(messages: List<EpisodeEvidence>): List<EpisodeEvidence> {
        val grouped = messages.groupBy { it.conversationId }.values.flatMap { conversationMessages ->
            val groups = mutableListOf<MutableList<EpisodeEvidence>>()
            conversationMessages.sortedBy { it.timestampMs }.forEach { message ->
                val current = groups.lastOrNull()
                if (current == null || message.timestampMs - current.last().timestampMs > 30 * 60 * 1000L || current.size >= 8 || tokens(current.last().text).intersect(tokens(message.text)).isEmpty()) {
                    groups.add(mutableListOf(message))
                } else current.add(message)
            }
            groups.flatMap { group ->
                val type = classify(group.joinToString(" ") { it.text })
                val id = group.first().conversationId.toString() + ":" + group.first().timestampMs
                group.map { it.copy(episodeId = id, episodeType = type, episodeMessageCount = group.size) }
            }
        }
        return grouped.sortedByDescending { it.timestampMs }
    }

    fun select(query: String, episodes: List<EpisodeEvidence>, maxResults: Int = 4): List<EpisodeEvidence> {
        val queryTokens = tokens(query)
        if (queryTokens.isEmpty()) return emptyList()
        val minimumOverlap = if (queryTokens.size <= 2) 1 else 2
        val episodeGroups = episodes.groupBy { it.episodeId.ifBlank { it.conversationId.toString() + ":" + it.timestampMs } }
        return episodeGroups.values.mapNotNull { messages ->
            val episode = messages.maxByOrNull { tokens(it.text).intersect(queryTokens).size } ?: return@mapNotNull null
            val evidence = episode.copy(text = messages.joinToString(" ") { it.text })
            val evidenceTokens = tokens(evidence.text)
            val matched = queryTokens.intersect(evidenceTokens)
            val coverage = matched.size.toDouble() / queryTokens.size
            if (matched.size < minimumOverlap || coverage < 0.34) return@mapNotNull null
            val precision = matched.size.toDouble() / evidenceTokens.size.coerceAtLeast(1)
            val score = coverage * 0.78 + precision * 0.12 +
                if (messages.any { it.role.name == "USER" }) 0.06 else 0.0
            Triple(messages.map { it.copy(matchedTerms = matched, queryCoverage = coverage) }, score, episode.timestampMs)
        }.sortedWith(
            compareByDescending<Triple<List<EpisodeEvidence>, Double, Long>> { it.second }
                .thenByDescending { it.third }
                .thenByDescending { it.first.firstOrNull()?.conversationId ?: 0L }
        ).take(maxResults.coerceIn(1, 8))
            .flatMap { it.first }
    }

}
