package com.orion.voicelab.brain

import java.util.Locale

/**
 * Detects requests that benefit from an explicit plan rather than a short conversational answer.
 * Keep this deterministic and conservative: ordinary questions must not be forced into plan mode.
 */
object PlanningPromptComposer {
    private val explicitTerms = listOf(
        "planifica", "haz un plan", "crea un plan", "prepara un plan", "plan de trabajo",
        "desglosa", "organiza los pasos", "paso a paso", "de principio a fin",
        "hasta terminar", "resuelve de principio a fin", "automatiza", "encárgate de",
        "encargate de", "prepara y", "investiga y", "compara y", "implementa y prueba",
        "plan de acción", "plan de accion", "hoja de ruta", "roadmap"
    )

    private val workOptimizationTerms = listOf(
        "organiza mi día", "organiza mi dia", "organiza mi jornada", "organiza mi semana",
        "planifica mi semana", "planifica mi jornada", "prioriza mis tareas",
        "prioriza el trabajo", "optimiza mi trabajo", "optimiza la jornada",
        "optimiza el trabajo", "mejora mi productividad", "gestiona este proyecto",
        "gestiona el proyecto", "prepara la reunión", "prepara la reunion",
        "prepara una reunión", "prepara una reunion", "seguimiento de clientes",
        "seguimiento comercial", "plan comercial", "plan de negocio", "analiza el negocio",
        "analiza las ventas", "pipeline comercial", "oportunidades comerciales",
        "informe ejecutivo", "informe para dirección", "informe para direccion",
        "prepara un presupuesto", "control de gastos", "flujo de trabajo",
        "workflow", "coordina el equipo", "reparte el trabajo", "asigna prioridades"
    )

    fun isMultiStepRequest(text: String): Boolean {
        val value = text.lowercase(Locale.ROOT).trim()
        if (value.isBlank()) return false
        return explicitTerms.any(value::contains) ||
            workOptimizationTerms.any(value::contains) ||
            Regex("\\b(primer[oa]|después|luego|finalmente)\\b").containsMatchIn(value)
    }

    fun compose(
        userText: String,
        registry: com.orion.voicelab.connectors.ConnectorRegistry? = null
    ): String {
        if (!isMultiStepRequest(userText)) return ""
        val currentTools = registry?.let { ToolCapabilityCatalog.synchronizedWith(it) }
            ?: ToolCapabilityCatalog.tools
        val available = currentTools
            .filter {
                (it.availability == ToolAvailability.OPERATIONAL ||
                    it.availability == ToolAvailability.PARTIAL) && it.operations.isNotEmpty()
            }
            .joinToString("; ") {
                "${it.name}: ${it.availability}; operaciones=${it.operations.sorted().joinToString(", ")}; límites=${it.limitation}"
            }
            .take(1_600)

        val pescaiaOperations = currentTools.firstOrNull { it.id == "pescaia" }?.operations.orEmpty()
        val pescaiaGuidance = if (pescaiaOperations.containsAll(
                setOf("search_public", "inspect", "scroll", "click", "fill", "select", "submit")
            )
        ) {
            "- PescaIA Surfcasting: usa solo connectorId=PESCAIA y operaciones registradas. CONNECTOR_READ admite search_public, inspect y scroll. inspect admite offset (0-500), limit (1-100), text_offset (0-12000) y text_limit (1-4000). CONNECTOR_WRITE admite click, fill, select y submit; requiere risk HIGH y aprobación contextual que muestre el control y valor exactos. Si una inspección devuelve node_id y page_version, inclúyelos para validar que el control no ha cambiado. Contraseñas, archivos y campos ocultos solo pueden completarse manualmente. Navegación limitada a HTTPS en pescaisurfcasting.company."
        } else {
            "- PescaIA Surfcasting: no hay un provider con operaciones completas registrado en esta sesión; no propongas pasos CONNECTOR_READ/CONNECTOR_WRITE para PescaIA."
        }

        return """
            MODO DE PLANIFICACIÓN Y OPTIMIZACIÓN DEL TRABAJO:
            - Primero identifica el resultado que realmente necesita el usuario; no conviertas una petición simple en un proyecto innecesario.
            - Para trabajo diario: agrupa tareas relacionadas, identifica dependencias, estima esfuerzo de forma prudente, detecta bloqueos y prioriza por urgencia, impacto y coste de demora.
            - Para trabajo empresarial: distingue objetivos, clientes/partes interesadas, entregables, plazos, riesgos, métricas y decisiones pendientes. No inventes cifras, clientes, ventas, fechas ni datos financieros.
            - Para reuniones: prepara objetivo, contexto disponible, agenda, decisiones que deben tomarse, preguntas y acciones posteriores.
            - Para ventas/operaciones: separa oportunidades, siguiente acción, responsable, fecha de seguimiento y riesgo; no afirmes que se ha contactado con nadie.
            - Para informes y análisis: separa hechos, supuestos, estimaciones y recomendaciones. Explica qué datos faltan y cómo afectan a la conclusión.
            - Descompón objetivos complejos en pasos pequeños, ordenados y verificables. Incluye resultado esperado, dependencias, prioridad y criterio de finalización.
            - No presentes una lista genérica como optimización: usa el contexto del usuario, sus tareas activas y las herramientas disponibles. Si faltan datos esenciales, pregunta solo por el dato que desbloquea el trabajo.
            - Solo propone operaciones incluidas en el catálogo sincronizado con el registro activo; no inventes alias ni operaciones futuras.
            - Las salidas pueden encadenarse como ${'$'}{stepId.output} o ${'$'}{stepId.summary}; declara siempre ese paso en dependsOn. Solo se resuelven salidas de pasos SUCCEEDED.
            - Para crear tareas o notas locales, usa LOCAL_CREATE_TASK o LOCAL_CREATE_NOTE. Estas operaciones modifican datos locales y SIEMPRE requieren risk MEDIUM o superior y requiresApproval=true.
            - LOCAL_CREATE_TASK: connectorArguments {title, description?, notes?, category?, priority?}. LOCAL_CREATE_NOTE: {title?, content, category?}.
            - No inventes timestamps epoch. No crees recordatorios con hora calculada por conjetura; si el usuario no ha indicado fecha/hora inequívoca, pregunta primero.
            - Para conectores externos, usa solo operaciones READ listadas en el catálogo salvo que el contrato específico de PescaIA autorice otra operación. No envíes correos, publiques, llames, compres, borres ni modifiques servicios externos sin aprobación específica.
            - Pide confirmación específica antes de cualquier acción con efectos externos, identificando acción, destino y datos exactos que se enviarán o modificarán.
            - Ejecuta primero los pasos de lectura necesarios; el plan se pausará antes de cualquier escritura no autorizada para mostrar entradas resueltas y pedir confirmación contextual.
            - Si falla un paso, bloquea sus dependientes y explica cómo reanudar. Nunca declares ejecutado un paso sin éxito verificable.
            - No incluyas secretos ni credenciales.
            $pescaiaGuidance
            Herramientas registradas y límites reales: $available
            Solicitud: ${userText.take(1_600)}
        """.trimIndent()
    }
}
