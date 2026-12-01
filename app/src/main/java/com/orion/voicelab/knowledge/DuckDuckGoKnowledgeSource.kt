package com.orion.voicelab.knowledge

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Explicit, read-only web discovery. It returns search snippets as UNKNOWN evidence;
 * It reads only bounded public HTTPS result pages; unreadable snippets remain UNKNOWN.
 */
class DuckDuckGoKnowledgeSource : KnowledgeSource {
    override val sourceId: String = "duckduckgo-web-discovery"

    override suspend fun search(query: BrainQuery, limit: Int): List<KnowledgeDocument> {
        val searchTerms = WebSearchIntentPolicy.searchTerms(query.rawText) ?: return emptyList()
        if (limit <= 0) return emptyList()
        val targetedQuery = buildSearchQuery(query, searchTerms)
        return withContext(Dispatchers.IO) {
            val html = fetchResults(targetedQuery) ?: throw java.io.IOException("Search provider returned no response")
            parseResults(html, query, limit.coerceAtMost(MAX_RESULTS))
        }
    }

    private fun fetchResults(searchText: String): String? {
        val encoded = URLEncoder.encode(searchText.take(240), StandardCharsets.UTF_8.name())
        val connection = (URL("$SEARCH_ENDPOINT?q=$encoded").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "text/html")
        }
        return try {
            if (connection.responseCode !in 200..299) throw java.io.IOException("Search provider HTTP failure")
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(4_096)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_RESPONSE_BYTES) return null
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            String(bytes, StandardCharsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun parseResults(
        html: String,
        query: BrainQuery,
        limit: Int
    ): List<KnowledgeDocument> {
        val anchors = RESULT_LINK.findAll(html).toList()
        val snippets = RESULT_SNIPPET.findAll(html).map { cleanHtml(it.groupValues[1]) }.toList()
        val now = System.currentTimeMillis()
        val documents = mutableListOf<KnowledgeDocument>()
        var fullPageReads = 0
        for ((index, match) in anchors.withIndex()) {
            if (documents.size >= limit) break
            val target = resolveResultUrl(match.groupValues[1]) ?: continue
            val host = runCatching { URL(target).host.lowercase(Locale.ROOT) }
                .getOrNull()?.removePrefix("www.") ?: continue
            val snippet = snippets.getOrNull(index).orEmpty().take(700)
            val page = if (fullPageReads < MAX_FULL_PAGE_READS) {
                fullPageReads++
                SafeWebPageReader.read(target)
            } else null
            val title = (page?.title ?: cleanHtml(match.groupValues[2])).take(180)
            if (title.isBlank()) continue
            val content = page?.text ?: listOf(title, snippet).filter(String::isNotBlank).joinToString("\n")
            if (content.isBlank()) continue
            val canonical = page?.canonicalUrl ?: target
            val id = "web-" + canonical.hashCode().toUInt().toString(16)
            val finalHost = runCatching { URL(canonical).host.lowercase(Locale.ROOT).removePrefix("www.") }
                .getOrDefault(host)
            val authority = if (page == null) EvidenceAuthority.UNKNOWN else WebAuthorityClassifier.classify(finalHost)
            val evidence = KnowledgeEvidence(
                id = id,
                title = title,
                canonicalUrl = canonical,
                publisherId = finalHost,
                domain = query.domain,
                authority = if (page == null) EvidenceAuthority.UNKNOWN else authority,
                retrievedAtMs = now,
                publishedAtMs = page?.publishedAtMs,
                content = content.take(MAX_PAGE_TEXT_CHARS)
            )
            documents += KnowledgeDocument(
                evidence = evidence,
                excerpt = (page?.text ?: snippet.ifBlank { title }).take(1_800),
                relevance = if (page == null) 0.25 else 0.55
            )
        }
        return documents.distinctBy { it.evidence.canonicalUrl }
    }

    private fun resolveResultUrl(rawHref: String): String? {
        val decoded = cleanHtml(rawHref)
        val candidate = when {
            decoded.startsWith("//duckduckgo.com/l/") -> {
                val queryPart = decoded.substringAfter('?', "")
                val encodedTarget = queryPart.split('&')
                    .firstOrNull { it.startsWith("uddg=") }
                    ?.substringAfter("uddg=") ?: return null
                runCatching {
                    URLDecoder.decode(encodedTarget, StandardCharsets.UTF_8.name())
                }.getOrNull() ?: return null
            }
            decoded.startsWith("https://") -> decoded
            else -> return null
        }
        val uri = runCatching { java.net.URI(candidate) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true) ||
            uri.host.isNullOrBlank() ||
            uri.userInfo != null ||
            (uri.port != -1 && uri.port != 443)
        ) return null
        val host = uri.host.lowercase(Locale.ROOT)
        if (host == "duckduckgo.com" || host.endsWith(".duckduckgo.com")) return null
        return SafeWebPageReader.normalizePublicHttpsUrl(uri.toASCIIString())
            ?.takeIf { it.length <= MAX_URL_CHARS }
    }

    private fun cleanHtml(value: String): String = value
        .replace(Regex("(?is)<[^>]+>"), " ")
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&nbsp;", " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private companion object {
        const val SEARCH_ENDPOINT = "https://html.duckduckgo.com/html/"
        const val CONNECT_TIMEOUT_MS = 6_000
        const val READ_TIMEOUT_MS = 8_000
        const val MAX_RESPONSE_BYTES = 1_000_000
        const val MAX_RESULTS = 5
        const val MAX_FULL_PAGE_READS = 3
        const val MAX_URL_CHARS = 1_500
        const val MAX_PAGE_TEXT_CHARS = 12_000
        const val USER_AGENT = "ORION-Android/1.0 (web discovery)"
        val RESULT_LINK = Regex(
            """<a[^>]*class=["'][^"']*result__a[^"']*["'][^>]*href=["']([^"']+)["'][^>]*>(.*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        val RESULT_SNIPPET = Regex(
            """class=["'][^"']*result__snippet[^"']*["'][^>]*>(.*?)</(?:a|td|div)>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
    }
}

object WebSearchIntentPolicy {
    private val explicitPrefixes = listOf(
        "busca en internet", "busca en la web", "búscalo en internet",
        "búscalo en la web", "investiga en internet", "investiga en la web",
        "consulta internet", "consulta la web", "busca online", "búscame", "buscame",
        "investiga", "consulta", "search the web", "search online",
        "look this up", "look it up online"
    )

    private val informationStarters = listOf(
        "que ", "qué ", "quien ", "quién ", "quienes ", "quiénes ",
        "cual ", "cuál ", "cuales ", "cuáles ", "como ", "cómo ",
        "cuando ", "cuándo ", "donde ", "dónde ", "por que ", "por qué ",
        "cuanto ", "cuánto ", "cuanta ", "cuánta ", "cuantos ", "cuántos ",
        "cuantas ", "cuántas ", "explica ", "explícame ", "explicame ",
        "dime ", "cuéntame ", "cuentame ", "háblame de ", "hablame de ",
        "información sobre ", "informacion sobre ", "datos sobre ",
        "investigación sobre ", "investigacion sobre ", "research about ",
        "me gustaría saber ", "me gustaria saber ", "quisiera saber ",
        "querría saber ", "querria saber ", "quiero conocer ",
        "me gustaría conocer ", "me gustaria conocer ", "dame detalles ",
        "cuéntame sobre ", "cuentame sobre ", "háblame sobre ", "hablame sobre ",
        "necesito saber ", "quiero saber ", "me puedes decir ",
        "puedes decirme ", "podrías decirme ", "podrias decirme ",
        "cuál es ", "cuál fue ", "quién es ", "quién fue ",
        "necesito que me digas ", "necesito que me diga ",
        "need you to tell me ", "can you tell me ", "could you tell me ",
        "what ", "who ", "where ", "when ", "why ", "how ", "which ",
        "tell me about ", "explain ", "define ", "describe ", "how much ",
        "how many ", "what is ", "what are ", "who is ", "who are "
    )

    private val freshnessTerms = listOf(
        "hoy", "ahora", "actual", "actualidad", "último", "ultima", "última",
        "últimos", "ultimos", "vigente", "mañana", "esta semana", "este mes",
        "precio", "cotización", "cotizacion", "noticias", "pronóstico",
        "pronostico", "tiempo en ", "temperatura en ", "horario de ",
        "abierto ahora", "resultados de ", "clasificación de ", "version actual",
        "weather in ", "temperature in ", "forecast", "latest ", "current ",
        "price of ", "news about ", "who won ", "score of "
    )

    private val localOrPersonalTerms = listOf(
        "qué recuerdas de mí", "que recuerdas de mi", "qué sabes de mí",
        "que sabes de mi", "mi archivo maestro", "nuestro archivo maestro",
        "esta conversación", "esta conversacion", "conversaciones anteriores",
        "mis recuerdos", "mi memoria", "mis contactos", "mi agenda",
        "mis tareas", "mi historial", "lo que te enseñé", "lo que te enseñe"
    )

    fun requiresWebSearch(text: String): Boolean = searchTerms(text) != null

    /**
     * Searches factual/informational requests automatically, while keeping personal-memory
     * and local-device requests inside ORION. Explicit web-search commands always take priority.
     */
    fun searchTerms(text: String): String? {
        var value = text.trim()
        if (value.length < 3) return null
        val normalized = value.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        val explicitPrefix = explicitPrefixes.firstOrNull {
            normalized == it || normalized.startsWith("$it ") ||
                normalized.startsWith("$it:") || normalized.startsWith("$it,")
        }
        if (explicitPrefix == null) {
            if (localOrPersonalTerms.any(normalized::contains)) return null
            val startsWithQuestion = normalized.startsWith("¿") ||
                informationStarters.any(normalized::startsWith)
            val asksForFreshData = freshnessTerms.any(normalized::contains)
            val asksForExplanation = normalized.startsWith("enséñame ") ||
                normalized.startsWith("enseñame ") ||
                normalized.startsWith("describe ") ||
                normalized.startsWith("define ") ||
                normalized.startsWith("resume ") ||
                normalized.startsWith("resúmeme ") ||
                normalized.startsWith("compara ") ||
                normalized.startsWith("dame información") ||
                normalized.startsWith("dame informacion")
            val hasQuestionMark = normalized.contains("?") || normalized.contains("¿")
            if (!startsWithQuestion && !asksForFreshData && !asksForExplanation && !hasQuestionMark) {
                return null
            }
        } else {
            value = value.drop(explicitPrefix.length).trimStart(' ', ':', ',', ';')
        }

        // Do not transmit direct contact identifiers as part of a search query.
        value = value.replace(
            Regex("[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}", RegexOption.IGNORE_CASE),
            " "
        ).replace(
            Regex("(?<!\\w)(?:\\+?\\d[\\d\\s().-]{7,}\\d)(?!\\w)"),
            " "
        ).replace(Regex("\\s+"), " ").trim()

        return value.takeIf { it.length >= 3 }?.take(240)
    }
}


internal fun buildSearchQuery(query: BrainQuery, terms: String): String {
    if (!query.requiresPrimaryEvidence) return terms.take(240)
    val hosts = KnowledgeSourceCatalog.forDomain(query.domain)
        .filter { it.authority == EvidenceAuthority.OFFICIAL_PRIMARY }
        .filter { seed ->
            query.jurisdiction.isNullOrBlank() || seed.jurisdiction.isNullOrBlank() ||
                seed.jurisdiction.equals(query.jurisdiction, ignoreCase = true) ||
                (query.jurisdiction == "ES-AN" && seed.id == "junta-andalucia")
        }
        .take(3)
        .mapNotNull { runCatching { URL(it.url).host.removePrefix("www.") }.getOrNull() }
    if (hosts.isEmpty()) return terms.take(240)
    val restriction = hosts.joinToString(" OR ") { "site:$it" }
    val termsBudget = (220 - restriction.length).coerceAtLeast(40)
    return "(${terms.take(termsBudget)}) ($restriction)".take(240)
}

/** Conservative publisher registry. Unknown domains are never upgraded by suffix guessing. */
internal object WebAuthorityClassifier {
    private val officialHosts = setOf(
        "boe.es", "aemet.es", "miteco.gob.es", "mapa.gob.es", "sanidad.gob.es",
        "incibe.es", "aepd.es", "dgt.es", "eur-lex.europa.eu",
        "administracion.gob.es", "juntadeandalucia.es", "gva.es", "xunta.gal",
        "euskadi.eus", "gencat.cat", "navarra.es", "aragon.es", "cantabria.es",
        "asturias.es", "juntadeextremadura.es", "comunidad.madrid", "regiondemurcia.es",
        "canarias.es", "larioja.org", "europa.eu", "who.int", "un.org"
    )
    private val reputableSecondaryHosts = setOf(
        "britannica.com", "reuters.com", "apnews.com", "bbc.com", "bbc.co.uk",
        "theguardian.com", "nature.com", "science.org", "scientificamerican.com",
        "nationalgeographic.com", "history.com", "smithsonianmag.com",
        "ourworldindata.org", "statista.com", "investopedia.com"
    )
    private val peerReviewedHosts = setOf(
        "pubmed.ncbi.nlm.nih.gov", "nejm.org", "thelancet.com",
        "jamanetwork.com", "bmj.com", "cell.com", "pnas.org"
    )
    private val technicalHosts = setOf(
        "developer.android.com", "kotlinlang.org", "docs.python.org",
        "developer.mozilla.org", "docs.github.com",
        "developer.apple.com", "learn.microsoft.com"
    )

    fun classify(host: String): EvidenceAuthority {
        val normalized = host.lowercase(Locale.ROOT).removePrefix("www.")
        return when {
            normalized in officialHosts || officialHosts.any { normalized.endsWith(".$it") } ->
                EvidenceAuthority.OFFICIAL_PRIMARY
            normalized in technicalHosts || technicalHosts.any { normalized.endsWith(".$it") } ->
                EvidenceAuthority.PRIMARY_TECHNICAL
            normalized in peerReviewedHosts || peerReviewedHosts.any { normalized.endsWith(".$it") } ->
                EvidenceAuthority.PEER_REVIEWED
            normalized in reputableSecondaryHosts || reputableSecondaryHosts.any { normalized.endsWith(".$it") } ->
                EvidenceAuthority.REPUTABLE_SECONDARY
            else -> EvidenceAuthority.UNKNOWN
        }
    }
}
