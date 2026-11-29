package com.orion.voicelab.knowledge

import java.text.Normalizer

/** A model-provided exact quotation mapped back to the original draft. */
data class DraftClaimSpan(
    val claimId: String,
    val start: Int,
    val endExclusive: Int,
    val claimText: String = ""
)

data class DraftCoverageIssue(
    val segment: String,
    val reason: String
)

data class DraftCoverageReport(
    val complete: Boolean,
    val checkedSegmentCount: Int,
    val issues: List<DraftCoverageIssue>
)

/**
 * Deterministic completeness check for the semantic critic's claim extraction.
 *
 * It does not decide truth. It checks that every substantive sentence/clause in the
 * visible draft is represented by at least one factual claim span. The spans must be
 * exact substrings of the original draft; a missing/invalid span fails closed.
 */
object DraftCoverageGuard {
    private val separators = Regex(
        "(?<=[.!?])\\s+|[;,\\n]+|\\s+(?:pero|aunque|adem[aá]s|sin embargo|mientras que|but|however|and also)\\s+",
        RegexOption.IGNORE_CASE
    )
    private val stopWords = setOf(
        "a", "al", "de", "del", "el", "la", "las", "los", "un", "una", "unos", "unas",
        "y", "o", "u", "en", "por", "para", "con", "sin", "que", "se", "es", "son",
        "the", "a", "an", "and", "or", "of", "to", "in", "on", "for", "with", "is", "are",
        "this", "that", "it", "as", "by", "from"
    )
    private val criticalSemanticMarkers = setOf(
        "no", "not", "never", "without", "sin", "nunca", "jamas",
        "except", "excepto", "salvo", "only", "solo", "solamente",
        "minimum", "maximum", "minimo", "maximo", "least", "most",
        "before", "after", "antes", "despues", "greater", "less",
        "mayor", "menor", "mas", "menos", "exactly", "exactamente",
        // Logical, conditional, range and quantifier terms can reverse or narrow a claim
        // while leaving most of its content words unchanged.
        "or", "either", "neither", "unless", "until", "if", "when",
        "over", "under", "above", "below", "between", "up",
        "approximately", "around", "each", "both", "any", "all", "none", "some",
        "o", "si", "hasta", "sobre", "bajo", "entre", "aproximadamente", "alrededor",
        "cada", "ambos", "ambas", "cualquier", "todos", "todas", "ninguno", "ninguna", "algunos", "algunas"
    )
    private val nonFactualShortPhrases = setOf(
        "hola", "buenos dias", "buenas tardes", "buenas noches", "gracias",
        "de acuerdo", "entendido", "claro", "vale", "perfecto", "en que puedo ayudarte", "si", "no", "ok", "correcto",
        // Punctuation can isolate discourse markers (e.g. "however,") as their own segment.
        "pero", "aunque", "ademas", "sin embargo", "mientras que", "but", "however", "and also"
    )

    fun inspect(draft: String, spans: List<DraftClaimSpan>): DraftCoverageReport {
        val segments = splitSegments(draft)
        val issues = mutableListOf<DraftCoverageIssue>()
        for (segment in segments) {
            val normalized = normalize(segment.text)
            val tokens = meaningfulTokens(segment.text)
            if (tokens.isEmpty() || normalized in nonFactualShortPhrases) continue
            // Claims may cover one coordinated sentence in several atomic spans. Evaluate
            // their union, but never let one broad quote paired with a partial claim pass.
            val segmentSpans = spans.filter { span ->
                span.start >= segment.start &&
                    span.endExclusive <= segment.endExclusive &&
                    span.start >= 0 &&
                    span.endExclusive > span.start &&
                    span.endExclusive <= draft.length
            }
            val quotedTexts = segmentSpans.map { draft.substring(it.start, it.endExclusive) }
            val quotedTokens = quotedTexts.flatMap(::meaningfulTokens).toSet()
            val requiredTokens = tokens.toSet()
            val claimTexts = segmentSpans.map { it.claimText }
            val claimTokens = claimTexts.flatMap(::meaningfulTokens).toSet()
            val criticalInQuote = quotedTexts.flatMap { criticalTokens(it) }.toSet()
            val criticalInClaim = claimTexts.flatMap { criticalTokens(it) }.toSet()
            val claimTextProvided = claimTexts.any(String::isNotBlank)
            val claimTokenCoverage = if (!claimTextProvided || requiredTokens.isEmpty()) 1.0
                else requiredTokens.count { it in claimTokens }.toDouble() / requiredTokens.size
            // Validate each quote against its own atomic claim. A model must not repeat
            // the whole sentence as several spans and distribute partial claim texts over it.
            val everySpanMatchesItsClaim = segmentSpans.all { span ->
                if (span.claimText.isBlank()) {
                    // Preserve the guard's public span-only mode for deterministic callers.
                    // The semantic evaluator always supplies claimText and gets the stricter check.
                    true
                } else {
                    val quote = draft.substring(span.start, span.endExclusive)
                    val quoteTokens = meaningfulTokens(quote).toSet()
                    val claimTokensForSpan = meaningfulTokens(span.claimText).toSet()
                    val quoteCoverage = if (quoteTokens.isEmpty() || claimTokensForSpan.isEmpty()) 0.0
                        else quoteTokens.count { it in claimTokensForSpan }.toDouble() / quoteTokens.size
                    quoteCoverage >= MINIMUM_CLAIM_TOKEN_COVERAGE &&
                        criticalTokens(quote).all { it in criticalTokens(span.claimText) }
                }
            }
            val covered = requiredTokens.isNotEmpty() &&
                requiredTokens.all { it in quotedTokens } &&
                claimTokenCoverage >= MINIMUM_CLAIM_TOKEN_COVERAGE &&
                everySpanMatchesItsClaim &&
                (!claimTextProvided || criticalInQuote.all { it in criticalInClaim })
            if (!covered) {
                issues += DraftCoverageIssue(
                    segment.text.trim().take(240),
                    "La frase o cláusula no está cubierta por ninguna afirmación factual extraída."
                )
            }
        }
        return DraftCoverageReport(issues.isEmpty(), segments.size, issues)
    }

    private data class Segment(val start: Int, val endExclusive: Int, val text: String)

    private fun splitSegments(text: String): List<Segment> {
        val result = mutableListOf<Segment>()
        var cursor = 0
        for (match in separators.findAll(text)) {
            addSegment(text, cursor, match.range.first, result)
            cursor = match.range.last + 1
        }
        addSegment(text, cursor, text.length, result)
        return result
    }

    private fun addSegment(text: String, rawStart: Int, rawEnd: Int, target: MutableList<Segment>) {
        var start = rawStart.coerceIn(0, text.length)
        var end = rawEnd.coerceIn(start, text.length)
        while (start < end && text[start].isWhitespace()) start++
        while (end > start && text[end - 1].isWhitespace()) end--
        while (start < end && text[start] in "•*-–—") start++
        while (start < end && text[start].isWhitespace()) start++
        if (start < end) target += Segment(start, end, text.substring(start, end))
    }

    private fun criticalTokens(value: String): Set<String> {
        val citationFreeValue = value.replace(Regex("\\[\\d{1,2}]"), " ")
        val normalized = normalize(citationFreeValue)
        val numbers = Regex("\\d+(?:[.,]\\d+)?").findAll(citationFreeValue).map { it.value.replace(',', '.') }.toSet()
        // Preserve signs and percentage units: "-5" is not interchangeable with "5",
        // and "50%" is not interchangeable with the bare number "50".
        val negativeNumbers = Regex("(?<![\\p{L}\\p{N}])-(\\d+(?:[.,]\\d+)?)")
            .findAll(citationFreeValue)
            .map { "negative:" + it.groupValues[1].replace(',', '.') }
            .toSet()
        val percentages = Regex("(\\d+(?:[.,]\\d+)?)\\s*%")
            .findAll(citationFreeValue)
            .map { "percent:" + it.groupValues[1].replace(',', '.') }
            .toSet()
        val markers = Regex("[\\p{L}\\p{N}]+").findAll(normalized)
            .map { it.value }
            .filter { it in criticalSemanticMarkers }
            .toSet()
        return numbers + markers + negativeNumbers + percentages
    }

    private fun meaningfulTokens(value: String): List<String> =
        Regex("[\\p{L}\\p{N}]+").findAll(normalize(value))
            .map { it.value }
            .filter { it !in stopWords && it.length > 1 }
            .toList()

    private const val MINIMUM_CLAIM_TOKEN_COVERAGE = 0.65

    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("\\[(?:\\d{1,2})]"), " ")
            .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
