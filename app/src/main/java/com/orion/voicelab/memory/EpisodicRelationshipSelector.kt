package com.orion.voicelab.memory

import com.orion.voicelab.data.EpisodeEvidence
import com.orion.voicelab.data.EpisodicType
import com.orion.voicelab.knowledge.CrossDomainConceptGraph
import java.text.Normalizer
import java.util.Locale

/**
 * Finds evidence-backed links between separate episodes without merging their source records.
 * Relationships are retrieval hints; they never establish that a preference or decision changed.
 */
internal object EpisodicRelationshipSelector {
    enum class RelationshipType {
        SAME_TOPIC,
        POSSIBLE_PREFERENCE_CHANGE,
        POSSIBLE_DECISION_CHANGE
    }

    data class Relationship(
        val earlierEpisodeId: String,
        val laterEpisodeId: String,
        val type: RelationshipType,
        val sharedConcepts: Set<String>,
        val sharedTerms: Set<String>,
        val earlierEvidence: List<EpisodeEvidence>,
        val laterEvidence: List<EpisodeEvidence>,
        val timestampOrderVerified: Boolean
    )

    private val changeMarkers = setOf(
        "ahora", "antes", "cambio", "cambiamos", "cambie", "ya no",
        "en vez de", "en lugar de", "sustituimos", "revisamos", "descartamos",
        "actualmente", "prefiero", "decidimos"
    )
    private val stopWords = setOf(
        "para", "como", "desde", "hasta", "sobre", "entre", "cuando", "donde",
        "esto", "esta", "este", "eso", "esa", "que", "con", "por", "una", "uno",
        "las", "los", "del", "de", "la", "el", "y", "o", "en", "a"
    )

    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun terms(value: String): Set<String> =
        normalize(value).split(' ').filter { it.length >= 3 && it !in stopWords }.toSet()

    private fun concepts(value: String): Set<String> =
        terms(value).flatMap(CrossDomainConceptGraph::directConcepts).toSet()

    fun findRelationships(
        source: List<EpisodeEvidence>,
        maxRelationships: Int = 12
    ): List<Relationship> {
        if (source.isEmpty()) return emptyList()
        val episodes = source.groupBy {
            it.episodeId.ifBlank { "${it.conversationId}:${it.timestampMs}:${it.text.hashCode()}" }
        }.values.map { group ->
            group.sortedBy { it.timestampMs }
        }.sortedBy { it.first().timestampMs }

        val relationships = mutableListOf<Relationship>()
        for (i in episodes.indices) {
            for (j in i + 1 until episodes.size) {
                val earlier = episodes[i]
                val later = episodes[j]
                val earlierTime = earlier.maxOf { it.timestampMs }
                val laterTime = later.minOf { it.timestampMs }
                if (laterTime < earlierTime) continue

                val earlierText = earlier.joinToString(" ") { it.text }
                val laterText = later.joinToString(" ") { it.text }
                val sharedTerms = terms(earlierText).intersect(terms(laterText))
                val sharedConcepts = concepts(earlierText).intersect(concepts(laterText))
                // Require a concrete lexical anchor as well as a shared concept.
                // This prevents broad domain labels such as "fishing" from linking everything.
                if (sharedTerms.size < 2 && sharedConcepts.isEmpty()) continue
                if (sharedTerms.isEmpty()) continue

                val earlierTypes = earlier.map { it.episodeType }.toSet()
                val laterTypes = later.map { it.episodeType }.toSet()
                val laterNormalized = normalize(laterText)
                val hasChangeMarker = changeMarkers.any(laterNormalized::contains)
                val type = when {
                    EpisodicType.PREFERENCE in earlierTypes && EpisodicType.PREFERENCE in laterTypes &&
                        hasChangeMarker -> RelationshipType.POSSIBLE_PREFERENCE_CHANGE
                    EpisodicType.DECISION in earlierTypes && EpisodicType.DECISION in laterTypes &&
                        hasChangeMarker -> RelationshipType.POSSIBLE_DECISION_CHANGE
                    else -> RelationshipType.SAME_TOPIC
                }
                relationships += Relationship(
                    earlierEpisodeId = earlier.first().episodeId.ifBlank { "${earlier.first().conversationId}:${earlier.first().timestampMs}" },
                    laterEpisodeId = later.first().episodeId.ifBlank { "${later.first().conversationId}:${later.first().timestampMs}" },
                    type = type,
                    sharedConcepts = sharedConcepts,
                    sharedTerms = sharedTerms,
                    earlierEvidence = earlier,
                    laterEvidence = later,
                    timestampOrderVerified = true
                )
            }
        }
        return relationships.sortedWith(
            compareBy<Relationship> { it.laterEvidence.minOf { message -> message.timestampMs } }
                .thenByDescending { it.sharedTerms.size + it.sharedConcepts.size }
        ).take(maxRelationships.coerceIn(1, 50))
    }
}
