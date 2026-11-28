package com.orion.voicelab.memory

import com.orion.voicelab.data.EpisodeEvidence
import com.orion.voicelab.persistence.ConversationEpisodeRow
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
        "hay", "la", "las", "lo", "los", "me", "mi", "muy", "no", "o", "para",
        "por", "que", "se", "su", "un", "una", "y", "yo"
    )

    private fun tokens(value: String): Set<String> {
        val normalized = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return normalized.split(' ').filter { it.length >= 3 && it !in stopWords }.toSet()
    }

    fun select(query: String, episodes: List<EpisodeEvidence>, maxResults: Int = 4): List<EpisodeEvidence> {
        val queryTokens = tokens(query)
        if (queryTokens.isEmpty()) return emptyList()
        val minimumOverlap = if (queryTokens.size <= 2) 1 else 2
        return episodes.mapNotNull { episode ->
            val evidenceTokens = tokens(episode.text)
            val matched = queryTokens.intersect(evidenceTokens)
            val coverage = matched.size.toDouble() / queryTokens.size
            if (matched.size < minimumOverlap || coverage < 0.34) return@mapNotNull null
            val precision = matched.size.toDouble() / evidenceTokens.size.coerceAtLeast(1)
            val score = coverage * 0.78 + precision * 0.12 +
                if (episode.role.name == "USER") 0.06 else 0.0
            Triple(episode.copy(matchedTerms = matched, queryCoverage = coverage), score, episode.timestampMs)
        }.sortedWith(
            compareByDescending<Triple<EpisodeEvidence, Double, Long>> { it.second }
                .thenByDescending { it.third }
                .thenByDescending { it.first.conversationId }
        ).map { it.first }
            .distinctBy { it.conversationId to it.text.trim().lowercase(Locale.ROOT) }
            .take(maxResults.coerceIn(1, 8))
    }

    fun select(query: String, rows: List<ConversationEpisodeRow>): List<EpisodeEvidence> =
        select(query, rows.map { row ->
            EpisodeEvidence(
                conversationId = row.conversationId,
                conversationTitle = row.conversationTitle,
                role = if (row.role == "USER") com.orion.voicelab.data.ChatRole.USER
                    else com.orion.voicelab.data.ChatRole.ASSISTANT,
                text = row.text,
                timestampMs = row.createdAtMs
            )
        })
}
