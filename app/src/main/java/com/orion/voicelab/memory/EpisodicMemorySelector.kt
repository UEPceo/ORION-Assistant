package com.orion.voicelab.memory

import com.orion.voicelab.data.EpisodeEvidence
import com.orion.voicelab.data.EpisodicType
import com.orion.voicelab.knowledge.CrossDomainConceptGraph
import java.text.Normalizer
import java.util.Locale

/**
 * Deterministic retrieval over verbatim historical messages.
 * Semantic aliases are discovery hints only; provenance and quoted source text remain authoritative.
 */
internal object EpisodicMemorySelector {
    private val stopWords = setOf(
        "a", "al", "algo", "como", "con", "cual", "cuando", "de", "del", "donde",
        "el", "ella", "en", "es", "esa", "ese", "esta", "este", "fue", "ha",
        "hay", "la", "las", "lo", "los", "me", "mi", "muy", "o", "para",
        "por", "que", "se", "su", "un", "una", "y", "yo"
    )
    private val negationMarkers = setOf("no", "sin", "nunca", "jamas", "never", "not", "without")
    private val bridgeWords = setOf(
        "acuerdo", "bien", "claro", "correcto", "exacto", "genial",
        "gracias", "entiendo", "perfecto", "seguimos", "vale", "ok", "si"
    )

    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun tokens(value: String): Set<String> =
        normalize(value).split(' ')
            .filter { (it.length >= 3 || it in negationMarkers) && it !in stopWords }
            .toSet()

    private fun concepts(value: String): Set<String> =
        tokens(value).flatMap(CrossDomainConceptGraph::directConcepts).toSet()

    private fun hasNegation(value: String): Boolean = tokens(value).any { it in negationMarkers }

    /**
     * Short acknowledgements can connect two topical messages without becoming
     * the lexical anchor for the next message. Keep this deliberately allow-listed.
     */
    private fun isLowInformationBridge(text: String): Boolean {
        val words = normalize(text).split(' ')
            .filter { it.isNotBlank() && (it !in stopWords || it in bridgeWords) }
        return words.isNotEmpty() && words.size <= 5 && words.all { it in bridgeWords }
    }

    private fun classify(text: String): EpisodicType {
        val value = normalize(text)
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
            conversationMessages.sortedWith(compareBy<EpisodeEvidence> { it.timestampMs }.thenBy { it.text })
                .forEach { message ->
                    val current = groups.lastOrNull()
                    val previousTopical = current?.lastOrNull { !isLowInformationBridge(it.text) }
                    val withinEpisodeGap = current != null &&
                        message.timestampMs - current.last().timestampMs <= 30 * 60 * 1000L
                    val isBridge = isLowInformationBridge(message.text)
                    val relatedToPreviousTopic = previousTopical?.let { previous ->
                        tokens(previous.text).intersect(tokens(message.text)).isNotEmpty() ||
                            concepts(previous.text).intersect(concepts(message.text)).isNotEmpty()
                    } ?: false
                    // A brief acknowledgement may sit between two messages about the same
                    // topic. Attach it, but compare the next topical message with the last
                    // topical message rather than with the acknowledgement itself.
                    val related = (isBridge && previousTopical != null) || relatedToPreviousTopic
                    if (current == null ||
                        !withinEpisodeGap ||
                        current.size >= 8 ||
                        !related
                    ) {
                        groups.add(mutableListOf(message))
                    } else current.add(message)
                }
            groups.flatMapIndexed { index, group ->
                val type = classify(group.joinToString(" ") { it.text })
                // Include group ordinal so equal timestamps and lexical split groups cannot collide.
                val id = "${group.first().conversationId}:${group.first().timestampMs}:$index"
                group.map { it.copy(episodeId = id, episodeType = type, episodeMessageCount = group.size) }
            }
        }
        return grouped.sortedByDescending { it.timestampMs }
    }

    private const val MINIMUM_SEMANTIC_COVERAGE = 0.5

    fun select(query: String, episodes: List<EpisodeEvidence>, maxResults: Int = 4): List<EpisodeEvidence> {
        val queryTokens = tokens(query)
        val queryConcepts = concepts(query)
        if (queryTokens.isEmpty() && queryConcepts.isEmpty()) return emptyList()
        val minimumOverlap = if (queryTokens.size <= 2) 1 else 2
        val queryNegated = hasNegation(query)
        // IDF-style weighting favors discriminative query terms over generic words
        // that appear in many episodes, while keeping retrieval deterministic.
        val episodeDocuments = episodes.groupBy {
            it.episodeId.ifBlank { "${it.conversationId}:${it.timestampMs}:${it.text.hashCode()}" }
        }.values
        val documentFrequency = queryTokens.associateWith { token ->
            episodeDocuments.count { document -> document.any { token in tokens(it.text) } }
        }
        val tokenWeights = queryTokens.associateWith { token ->
            kotlin.math.ln(1.0 + episodes.map { it.episodeId.ifBlank { "${it.conversationId}:${it.timestampMs}:${it.text.hashCode()}" } }.distinct().size.toDouble() /
                (1.0 + (documentFrequency[token] ?: 0)))
        }
        val totalQueryWeight = tokenWeights.values.sum().coerceAtLeast(0.0001)
        val normalizedQuery = normalize(query)
        val typeIntent = when {
            listOf("que decidimos", "decision", "acordamos", "que acordamos").any(normalizedQuery::contains) -> EpisodicType.DECISION
            listOf("que prefiero", "mi preferencia", "me gusta", "prefiero").any(normalizedQuery::contains) -> EpisodicType.PREFERENCE
            listOf("pendiente", "tarea", "que debo", "que tengo que hacer").any(normalizedQuery::contains) -> EpisodicType.TASK
            listOf("que complete", "que termine", "que se hizo", "completado").any(normalizedQuery::contains) -> EpisodicType.COMPLETED_ACTION
            listOf("que paso", "que ocurrio", "hecho", "cuando sucedio").any(normalizedQuery::contains) -> EpisodicType.FACT
            else -> null
        }
        val isAnaphoricRecall = listOf(
            "sobre eso", "sobre aquello", "lo anterior", "aquello que",
            "eso que", "lo que hablamos", "lo que acordamos", "te acuerdas",
            "lo que decidimos", "de que hablamos"
        ).any(normalizedQuery::contains)
        val episodeGroups = episodes.groupBy {
            it.episodeId.ifBlank { "${it.conversationId}:${it.timestampMs}:${it.text.hashCode()}" }
        }

        if (isAnaphoricRecall && typeIntent != null) {
            // Resolve an explicit conversational reference through the requested
            // episode type, without inventing a topic or accepting unrelated evidence.
            return episodeGroups.values.mapNotNull { messages ->
                val matching = messages.filter { it.episodeType == typeIntent }
                if (matching.isEmpty()) return@mapNotNull null
                val selected = matching.sortedByDescending { it.timestampMs }.take(3)
                    .sortedBy { it.timestampMs }
                    .map { message ->
                        message.copy(
                            matchedTerms = message.matchedTerms + "intent:${typeIntent.name.lowercase(Locale.ROOT)}",
                            queryCoverage = 0.0,
                            semanticCoverage = 0.0
                        )
                    }
                Triple(selected, 0.06, matching.maxOf { it.timestampMs })
            }.sortedWith(
                compareByDescending<Triple<List<EpisodeEvidence>, Double, Long>> { it.second }
                    .thenByDescending { it.third }
            ).take(maxResults.coerceIn(1, 8)).flatMap { it.first }
        }
        val wantsRecent = listOf("ultimo", "ultimos", "reciente", "recientemente", "actual", "ahora").any(normalizedQuery::contains)
        val wantsOldest = listOf("primero", "inicial", "al principio", "antiguo", "antes").any(normalizedQuery::contains)
        val minimumTimestamp = episodes.minOfOrNull { it.timestampMs } ?: 0L
        val timeRange = (episodes.maxOfOrNull { it.timestampMs } ?: 0L) - minimumTimestamp
        return episodeGroups.values.mapNotNull { messages ->
            // For an explicitly negative recall, score and return only messages that
            // contain negative evidence. A nearby affirmative statement in the same
            // episode must not leak into the answer as if it answered the negative query.
            val candidateMessages = if (queryNegated) {
                messages.filter { hasNegation(it.text) }
            } else {
                messages
            }
            if (candidateMessages.isEmpty()) return@mapNotNull null
            val evidenceText = candidateMessages.joinToString(" ") { it.text }
            val evidenceTokens = tokens(evidenceText)
            val lexicalMatches = queryTokens.intersect(evidenceTokens)
            val lexicalCoverage = lexicalMatches.size.toDouble() / queryTokens.size.coerceAtLeast(1)
            val weightedLexicalCoverage = lexicalMatches.sumOf { tokenWeights[it] ?: 0.0 } / totalQueryWeight
            val evidenceConcepts = concepts(evidenceText)
            val conceptMatches = queryConcepts.intersect(evidenceConcepts)
            val semanticCoverage = conceptMatches.size.toDouble() / queryConcepts.size.coerceAtLeast(1)
            val lexicalPass = lexicalMatches.size >= minimumOverlap && lexicalCoverage >= 0.34
            // A partial lexical hit must not suppress a stronger curated semantic match.
            // Semantic aliases remain discovery hints; the returned evidence is still verbatim.
            val semanticPass = !lexicalPass &&
                queryConcepts.isNotEmpty() &&
                conceptMatches.isNotEmpty() &&
                semanticCoverage >= MINIMUM_SEMANTIC_COVERAGE
            if (!lexicalPass && !semanticPass) return@mapNotNull null

            val precision = lexicalMatches.size.toDouble() / evidenceTokens.size.coerceAtLeast(1)
            val typeBonus = if (typeIntent != null && candidateMessages.any { it.episodeType == typeIntent }) 0.06 else 0.0
            val timestamp = candidateMessages.maxOf { it.timestampMs }
            val temporalPosition = if (timeRange > 0L) {
                ((timestamp - minimumTimestamp).toDouble() / timeRange).coerceIn(0.0, 1.0)
            } else 0.5
            val temporalBonus = when {
                wantsRecent -> temporalPosition * 0.05
                wantsOldest -> (1.0 - temporalPosition) * 0.05
                else -> 0.0
            }
            val score = weightedLexicalCoverage * 0.70 + lexicalCoverage * 0.08 + precision * 0.10 +
                (if (candidateMessages.any { it.role.name == "USER" }) 0.04 else 0.0) +
                semanticCoverage * 0.15 + typeBonus + temporalBonus
            val perMessage = candidateMessages.map { message ->
                val messageTokens = tokens(message.text)
                val matched = queryTokens.intersect(messageTokens)
                val messageConcepts = queryConcepts.intersect(concepts(message.text))
                message.copy(
                    matchedTerms = matched + messageConcepts.map { "concept:$it" },
                    queryCoverage = matched.size.toDouble() / queryTokens.size.coerceAtLeast(1),
                    semanticCoverage = messageConcepts.size.toDouble() / queryConcepts.size.coerceAtLeast(1)
                )
            }
            // Keep each selected episode concise while retaining message-level provenance.
            val selectedMessages = perMessage.sortedWith(
                compareByDescending<EpisodeEvidence> { it.matchedTerms.count { term -> !term.startsWith("concept:") } }
                    .thenByDescending { it.semanticCoverage }
                    .thenByDescending { it.timestampMs }
            ).take(3).sortedBy { it.timestampMs }
            Triple(selectedMessages, score, candidateMessages.maxOf { it.timestampMs })
        }.sortedWith(
            compareByDescending<Triple<List<EpisodeEvidence>, Double, Long>> { it.second }
                .thenByDescending { it.third }
                .thenByDescending { it.first.firstOrNull()?.conversationId ?: 0L }
        ).take(maxResults.coerceIn(1, 8))
            .flatMap { it.first }
    }
}
