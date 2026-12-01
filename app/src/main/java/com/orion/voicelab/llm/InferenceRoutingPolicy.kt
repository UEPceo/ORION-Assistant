package com.orion.voicelab.llm

enum class InferenceRoute { LOCAL, REMOTE }
enum class InferenceTaskClass { QUICK, STANDARD, CODE_OR_REASONING, DEEP_RESEARCH, LONG_MULTI_STEP, EXPERT_ANALYSIS }

data class InferenceRouteDecision(
    val route: InferenceRoute,
    val taskClass: InferenceTaskClass,
    val reason: String
)

/**
 * Deterministic routing: ordinary turns stay on-device. Complex business work, deep research,
 * long plans and expert analysis may use a remote model only after explicit context-sharing consent.
 */
object InferenceRoutingPolicy {
    fun decide(
        localProfileId: String,
        userText: String,
        remoteConfiguredAndConsented: Boolean
    ): InferenceRouteDecision {
        val text = userText.trim().lowercase()
        val words = text.split(Regex("\\s+")).size
        val deepResearch = containsAny(
            text, "investigación profunda", "investiga a fondo", "estado del arte",
            "revisión bibliográfica", "fuentes primarias", "deep research", "research report"
        )
        val longPlan = containsAny(
            text, "plan de varias semanas", "plan de varios meses", "plan de 30 días",
            "plan de 90 días", "planifica todas las fases", "plan multipaso largo",
            "plan de múltiples fases", "orquesta un proyecto", "desglosa el proyecto completo",
            "organiza mi día", "organiza mi dia", "organiza mi jornada", "organiza mi semana",
            "planifica mi semana", "planifica mi jornada", "optimiza mi trabajo",
            "optimiza el trabajo", "optimiza la jornada", "mejora mi productividad",
            "gestiona este proyecto", "gestiona el proyecto", "coordina el equipo",
            "reparte el trabajo", "plan comercial", "plan de negocio", "pipeline comercial",
            "seguimiento comercial", "seguimiento de clientes", "prepara la reunión",
            "prepara la reunion", "prepara una reunión", "prepara una reunion",
            "informe ejecutivo", "informe para dirección", "informe para direccion"
        )
        val expert = containsAny(
            text, "análisis experto", "auditoría exhaustiva", "informe pericial",
            "análisis de nivel experto", "evaluación técnica integral", "due diligence",
            "analiza las ventas", "analiza el negocio", "estrategia empresarial",
            "modelo financiero", "análisis financiero", "analisis financiero",
            "plan de crecimiento", "estrategia comercial"
        )
        val heavyCode = containsAny(
            text, "refactorización completa", "auditoría completa del código",
            "diseña la arquitectura completa", "migración integral",
            "revisión de seguridad del código"
        )
        val codeOrReasoning = containsAny(
            text, "programa", "programar", "código", "codigo", "depura",
            "debug", "arquitectura", "razonamiento", "demuestra", "resuelve paso a paso"
        )
        val taskClass = when {
            deepResearch -> InferenceTaskClass.DEEP_RESEARCH
            longPlan || words > 450 -> InferenceTaskClass.LONG_MULTI_STEP
            expert || heavyCode -> InferenceTaskClass.EXPERT_ANALYSIS
            codeOrReasoning -> InferenceTaskClass.CODE_OR_REASONING
            words <= 45 -> InferenceTaskClass.QUICK
            else -> InferenceTaskClass.STANDARD
        }
        val localCanHandle = when (localProfileId) {
            "flagship", "powerful", "balanced" -> taskClass in setOf(
                InferenceTaskClass.QUICK,
                InferenceTaskClass.STANDARD,
                InferenceTaskClass.CODE_OR_REASONING
            )
            else -> taskClass in setOf(InferenceTaskClass.QUICK, InferenceTaskClass.STANDARD)
        }
        if (taskClass in setOf(
                InferenceTaskClass.DEEP_RESEARCH,
                InferenceTaskClass.LONG_MULTI_STEP,
                InferenceTaskClass.EXPERT_ANALYSIS
            )
        ) {
            return if (remoteConfiguredAndConsented) {
                InferenceRouteDecision(
                    InferenceRoute.REMOTE,
                    taskClass,
                    "La tarea requiere investigación, planificación extensa o análisis empresarial/experto."
                )
            } else {
                InferenceRouteDecision(
                    InferenceRoute.LOCAL,
                    taskClass,
                    "No hay motor remoto autorizado; se mantiene ejecución local con sus límites."
                )
            }
        }
        if (!localCanHandle && remoteConfiguredAndConsented) {
            return InferenceRouteDecision(
                InferenceRoute.REMOTE,
                taskClass,
                "El perfil local disponible no cubre bien esta clase de tarea."
            )
        }
        return InferenceRouteDecision(
            InferenceRoute.LOCAL,
            taskClass,
            "La tarea se puede resolver con el perfil local; no se transmite contexto."
        )
    }

    private fun containsAny(text: String, vararg phrases: String): Boolean =
        phrases.any(text::contains)
}
