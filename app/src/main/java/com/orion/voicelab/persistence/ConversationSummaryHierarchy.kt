package com.orion.voicelab.persistence

/**
 * Deterministic, extractive summary layers. The raw conversation remains the source of truth;
 * no model-generated summary is persisted, so this cannot invent facts.
 */
object ConversationSummaryHierarchy {
    private const val DETAIL_WINDOW_MESSAGES = 8
    private const val RECENT_LAYER_MESSAGES = 8
    private const val SESSION_LAYER_MESSAGES = 24
    private const val LONG_TERM_MAX_CHARS = 1_000
    private const val SESSION_MAX_CHARS = 700
    private const val RECENT_MAX_CHARS = 700
    private const val TOTAL_MAX_CHARS = 2_400
    private const val SNIPPET_MAX_CHARS = 150

    private val durableSignal = Regex(
        "\\b(decidimos|acordamos|prefer[ií]|prefiero|prefer|preference|decided|agreed|me gusta|quiero|objetivo|goal|proyecto|project|plan|importante|important|no quiero|no usar|no incluir|evitar|avoid|nunca|never|siempre|always|uso habitualmente|utilizo|estamos construyendo|estamos desarrollando)\\b",
        RegexOption.IGNORE_CASE
    )
    private val sensitiveSignal = Regex(
        "\\b(dni|n[uú]mero de cuenta|cuenta bancaria|tarjeta|diagn[oó]stico|medicaci[oó]n|salud|pol[ií]tica|religi[oó]n|sexual)\\b",
        RegexOption.IGNORE_CASE
    )
    private val emailPattern = Regex("[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}", RegexOption.IGNORE_CASE)
    private val phonePattern = Regex("(?<!\\d)(?:\\+?\\d{1,3}[\\s.-]?)?(?:\\d[\\s.-]?){9,12}(?!\\d)")
    private val secretPattern = Regex(
        "\\b(password|contrase[nñ]a|token|api.?key)\\s*[:=]\\s*[^\\s,;]+",
        RegexOption.IGNORE_CASE
    )

    fun build(messages: List<ConversationMessageEntity>): String {
        if (messages.size <= DETAIL_WINDOW_MESSAGES) return ""
        val older = messages.dropLast(DETAIL_WINDOW_MESSAGES)
        // Keep the latest occurrence of repeated statements. Long-term facts take
        // precedence over older session context, which takes precedence over recent context.
        val longTermLayer = older.asReversed().asSequence()
            .filter { it.role == "USER" }
            .filter { durableSignal.containsMatchIn(it.text) }
            .filterNot { isSensitive(it.text) }
            .distinctBy { deduplicationKey(it.role, it.text) }
            .take(16)
            .toList()
            .asReversed()
        val longTermKeys = longTermLayer.map { deduplicationKey(it.role, it.text) }.toSet()

        val sessionLayer = older.dropLast(RECENT_LAYER_MESSAGES).takeLast(SESSION_LAYER_MESSAGES)
            .filterNot { isSensitive(it.text) || deduplicationKey(it.role, it.text) in longTermKeys }
            .asReversed()
            .distinctBy { deduplicationKey(it.role, it.text) }
            .toList()
            .asReversed()
        val sessionKeys = sessionLayer.map { deduplicationKey(it.role, it.text) }.toSet()

        val recentLayer = older.takeLast(RECENT_LAYER_MESSAGES)
            .filterNot {
                isSensitive(it.text) ||
                    deduplicationKey(it.role, it.text) in longTermKeys ||
                    deduplicationKey(it.role, it.text) in sessionKeys
            }
            .asReversed()
            .distinctBy { deduplicationKey(it.role, it.text) }
            .toList()
            .asReversed()

        val longTerm = render(longTermLayer, LONG_TERM_MAX_CHARS)
        val session = render(sessionLayer, SESSION_MAX_CHARS)
        val recent = render(recentLayer, RECENT_MAX_CHARS)
        val parts = buildList {
            if (longTerm.isNotBlank()) add("Long-term (explicit user decisions/preferences): $longTerm")
            if (session.isNotBlank()) add("Session (older context): $session")
            if (recent.isNotBlank()) add("Recent context (before detailed history): $recent")
        }
        return parts.joinToString("\n").take(TOTAL_MAX_CHARS)
    }

    /**
     * Keeps every available summary layer represented when the prompt has a much
     * smaller budget than the persisted summary. The tail of each layer is retained
     * so the most recent evidence in that layer survives compaction.
     */
    fun compactForPrompt(summary: String, maxChars: Int = 480): String {
        if (summary.isBlank() || maxChars <= 0) return ""
        if (summary.length <= maxChars) return summary

        data class Layer(val label: String, val weight: Int, val content: String)
        val prefixes = listOf(
            Triple("Long-term (explicit user decisions/preferences): ", "Long-term:", 4),
            Triple("Session (older context): ", "Session:", 3),
            Triple("Recent context (before detailed history): ", "Recent:", 3)
        )
        val layers = summary.lineSequence().mapNotNull { line ->
            val prefix = prefixes.firstOrNull { line.startsWith(it.first) } ?: return@mapNotNull null
            val content = line.removePrefix(prefix.first).trim()
            if (content.isBlank()) null else Layer(prefix.second, prefix.third, content)
        }.toList()

        if (layers.isEmpty()) return summary.take(maxChars)
        val fixedChars = layers.sumOf { it.label.length + 1 } + (layers.size - 1)
        val contentBudget = (maxChars - fixedChars).coerceAtLeast(0)
        if (contentBudget == 0) return summary.take(maxChars)

        val totalWeight = layers.sumOf { it.weight }
        val allocations = layers.map { contentBudget * it.weight / totalWeight }.toMutableList()
        var remainder = contentBudget - allocations.sum()
        var index = 0
        while (remainder > 0) {
            allocations[index % allocations.size]++
            remainder--
            index++
        }

        return layers.mapIndexedNotNull { layerIndex, layer ->
            val content = tailAtWordBoundary(layer.content, allocations[layerIndex])
            if (content.isBlank()) null else "${layer.label} $content"
        }.joinToString("\n").take(maxChars)
    }

    private fun tailAtWordBoundary(value: String, maxChars: Int): String {
        if (maxChars <= 0) return ""
        if (value.length <= maxChars) return value
        val tail = value.takeLast(maxChars)
        val firstSpace = tail.indexOf(' ')
        return if (firstSpace >= 0) tail.substring(firstSpace + 1).trimStart() else tail
    }

    private fun render(messages: List<ConversationMessageEntity>, maxChars: Int): String {
        if (messages.isEmpty() || maxChars <= 0) return ""
        val lines = mutableListOf<String>()
        var used = 0
        for (message in messages.asReversed()) {
            val prefix = if (message.role == "USER") "U" else "A"
            val clipped = sanitize(message.text)
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(SNIPPET_MAX_CHARS)
            if (clipped.isBlank()) continue
            val line = "$prefix: $clipped"
            if (used + line.length + 3 > maxChars) break
            lines += line
            used += line.length + 3
        }
        return lines.asReversed().joinToString(" | ")
    }

    private fun deduplicationKey(role: String, text: String): String =
        role + ":" + text.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun isSensitive(text: String): Boolean = sensitiveSignal.containsMatchIn(text)

    private fun sanitize(text: String): String = text
        .replace(emailPattern, "[email omitted]")
        .replace(phonePattern, "[phone omitted]")
        .replace(secretPattern, "$1=[secret omitted]")
}
