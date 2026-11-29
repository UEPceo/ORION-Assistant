package com.orion.voicelab.knowledge

/** Curated one-hop associations improve discovery, not evidence or truth. */
object CrossDomainConceptGraph {
    private val aliases = mapOf(
        "authentication" to setOf("login","signin","credential","password","contrasena","autenticacion","identidad","clave","acceso","credencial","pin"),
        "security" to setOf("seguridad","proteccion","defensa","vulnerabilidad","amenaza","ataque","ciberseguridad"),
        "emergency" to setOf("emergencia","urgencia","auxilio","112","socorro","accidente"),
        "law" to setOf("ley","normativa","legislacion","reglamento","decreto","legal","juridico"),
        "fishing" to setOf("pesca","pescador","captura","anzuelo","cebo","surfcasting","licencia","mareas","marea","playa"),
        "programming" to setOf("programacion","codigo","desarrollo","software","algoritmo","kotlin","python"),
        "web" to setOf("internet","http","https","servidor","navegador","api","web"),
        "concurrency" to setOf("coroutine","coroutines","concurrencia","paralelo","asincrono","suspend"),
        "finance" to setOf("finanzas","dinero","inversion","presupuesto","coste","ingresos","gastos","ahorro","credito","hipoteca","tae","acciones","bonos","interes"),
        "mathematics" to setOf("matematicas","algebra","calculo","derivada","integral","ecuacion","geometria","estadistica","probabilidad","teorema"),
        "science" to setOf("ciencia","cientifico","fisica","quimica","biologia","astronomia","experimento","hipotesis","investigacion"),
        "engineering" to setOf("ingenieria","mecanica","electronica","termodinamica","metrologia","materiales","sistemas"),
        "business" to setOf("empresa","negocio","emprendimiento","pyme","ventas","marketing","cliente","mercado","productividad"),
        "marketing" to setOf("mercadotecnia","growth","seo","sem","publicidad","posicionamiento","conversion","conversiones","embudo","funnel","campana","audiencia","segmentacion","buyerpersona","adquisicion","cro","roas","cpc","cpm"),
        "artificial_intelligence" to setOf("ia","inteligencia","inteligenciaartificial","machinelearning","aprendizajeautomatico","redneuronal","redesneuronales","llm","modelo","modelos","inferencia","transformer","embedding","embeddings","agente","agentes"),
        "multimedia" to setOf("imagen","imagenes","fotografia","video","videos","multimedia","animacion","animaciones","render","renderizado","storyboard","fotograma","fotogramas"),
        "communication" to setOf("comunicacion","redaccion","escritura","oratoria","argumentacion","presentacion","narrativa","accesibilidad"),
        "creativity" to setOf("creatividad","diseno","tipografia","composicion","prototipo","licencia","autor"),
        "weather" to setOf("meteorologia","tiempo","clima","viento","wind","oleaje","lluvia","temperatura","presion"),
        "geography" to setOf("geografia","cartografia","mapa","ubicacion","coordenadas","territorio","localidad"),
        "data" to setOf("datos","dataset","base","estadistica","analitica","medicion","metricas"),
        "energy" to setOf("energia","electricidad","potencia","bateria","consumo","voltaje","corriente"),
        "health" to setOf("salud","medicina","medico","sintoma","diagnostico","biomedicina")
    )
    private val links = listOf(
        "fishing" to "weather", "fishing" to "geography", "fishing" to "engineering", "fishing" to "science",
        "weather" to "science", "weather" to "geography", "geography" to "data",
        "programming" to "security", "programming" to "mathematics", "programming" to "engineering", "programming" to "data",
        "web" to "security", "web" to "communication", "authentication" to "security", "security" to "law", "security" to "engineering",
        "mathematics" to "science", "mathematics" to "data", "science" to "engineering", "engineering" to "energy", "engineering" to "health",
        "data" to "finance", "finance" to "business", "business" to "communication", "business" to "creativity",
        "marketing" to "business", "marketing" to "communication", "marketing" to "data",
        "marketing" to "web", "marketing" to "creativity",
        "artificial_intelligence" to "programming", "artificial_intelligence" to "mathematics",
        "artificial_intelligence" to "data", "artificial_intelligence" to "engineering",
        "artificial_intelligence" to "multimedia",
        "multimedia" to "creativity", "multimedia" to "communication", "multimedia" to "programming",
        "communication" to "creativity", "creativity" to "engineering", "health" to "science",
        "law" to "business", "law" to "communication", "emergency" to "health", "emergency" to "communication", "emergency" to "geography"
    )
    fun directConcepts(token: String): Set<String> {
        val normalized = normalizeText(token)
        val compact = normalized.replace(Regex("[^\\p{L}\\p{N}]"), "")
        return aliases.filter { (concept, words) ->
            val normalizedAliases = words.map(::normalizeText)
            normalized == concept || normalized in normalizedAliases ||
                normalizedAliases.any { alias -> alias.length >= 8 && compact == alias }
        }.keys
    }
    fun associatedConcepts(seedConcepts:Set<String>):Map<String,Double> {
        val result=linkedMapOf<String,Double>()
        links.forEach { (a,b) ->
            if(a in seedConcepts && b !in seedConcepts) result[b]=maxOf(result[b]?:0.0,ASSOCIATION_WEIGHT)
            if(b in seedConcepts && a !in seedConcepts) result[a]=maxOf(result[a]?:0.0,ASSOCIATION_WEIGHT)
        }
        return result
    }
    fun conceptsForText(text: String): Set<String> {
        val normalized = normalizeText(text)
        val tokens = normalized.split(Regex("[^\\p{L}\\p{N}]+"))
            .filter(String::isNotBlank)
        val tokenConcepts = tokens.flatMap(::directConcepts).toSet()
        // Some aliases are meaningful phrases (e.g. "redes neuronales"). Match them
        // against the compact normalized text as well as individual tokens.
        val compact = normalized.replace(Regex("[^\\p{L}\\p{N}]"), "")
        val phraseConcepts = aliases.filter { (_, words) ->
            words.map(::normalizeText).any { alias -> alias.length >= 8 && compact.contains(alias) }
        }.keys
        return tokenConcepts + phraseConcepts
    }

    private fun normalizeText(value: String): String =
        java.text.Normalizer.normalize(value.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")

    /** One-hop hints for ranking only; they never change a query's safety/domain filter. */
    fun relatedConceptsForText(text: String): Map<String, Double> =
        associatedConcepts(conceptsForText(text))

    /** Ranking hint only: aggregate contribution is capped to avoid overpowering direct evidence. */
    fun relatedConceptBoost(
        relatedConcepts: Map<String, Double>,
        documentText: String
    ): Double {
        val documentConcepts = conceptsForText(documentText)
        return documentConcepts.intersect(relatedConcepts.keys).sumOf { concept ->
            (relatedConcepts[concept] ?: 0.0) * 0.08
        }.coerceAtMost(0.06)
    }

    const val ASSOCIATION_WEIGHT = 0.24
}
