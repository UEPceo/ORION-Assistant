package com.orion.voicelab.brain

import com.orion.voicelab.OrionCrashDiagnostics

enum class ImprovementPriority { CRITICAL, HIGH, MEDIUM, LOW }
enum class ImprovementEvidenceKind { USER_FEEDBACK, CAPABILITY_GAP, OBSERVED_DIAGNOSTIC, HEURISTIC_DIAGNOSTIC, DIAGNOSTIC_HYPOTHESIS }

data class DiagnosticFinding(
    val id: String,
    val module: String,
    val summary: String,
    val evidence: String,
    val severity: ImprovementPriority,
    val confirmedByLog: Boolean
)

data class SupervisedImprovementProposal(
    val id: String,
    val title: String,
    val area: CapabilityArea?,
    val priority: ImprovementPriority,
    val evidenceKind: ImprovementEvidenceKind,
    val evidence: String,
    val rationale: String,
    val recommendedTask: String,
    val acceptanceCriteria: List<String>,
    val requiresHumanApproval: Boolean = true
)

/**
 * Adds explicit, falsifiable work items for recurring logged errors without guessing their root cause.
 */
private fun diagnosticHypothesisProposals(findings: List<DiagnosticFinding>): List<SupervisedImprovementProposal> =
    DiagnosticHypothesisAnalyzer.analyze(findings).map { hypothesis ->
        SupervisedImprovementProposal(
            id = hypothesis.id,
            title = "Contrastar hipótesis de fallo recurrente en ${hypothesis.module} (${hypothesis.occurrenceCount} eventos)",
            area = null,
            priority = hypothesis.priority,
            evidenceKind = ImprovementEvidenceKind.DIAGNOSTIC_HYPOTHESIS,
            evidence = "Eventos: ${hypothesis.eventIds.joinToString()} · Patrón: ${hypothesis.normalizedPattern}",
            rationale = hypothesis.rationale,
            recommendedTask = hypothesis.recommendedExperiment,
            acceptanceCriteria = hypothesis.acceptanceCriteria
        )
    }

/** Converts capability gaps and diagnostic findings into reviewable work. Never edits code or executes tools. */
object SupervisedImprovementPlanner {
    private const val MIN_ACCEPTABLE_HELPFUL_RATE = 0.65
    private data class Recommendation(
        val title: String,
        val priority: ImprovementPriority,
        val rationale: String,
        val task: String,
        val checks: List<String>
    )

    private val recommendations = mapOf(
        "neural-embeddings" to Recommendation("Medir la recuperación neuronal en el dispositivo objetivo", ImprovementPriority.HIGH,
            "El encoder está integrado, pero su calidad y latencia reales todavía no están demostradas.",
            "Preparar un benchmark reproducible de recuperación léxica frente a híbrida/ONNX en el dispositivo objetivo. No cambiar el recuperador activo hasta comparar resultados.",
            listOf("Dataset de consultas etiquetado", "Recall@5 y MRR comparados", "Latencia y RAM medidas en dispositivo", "Fallback léxico probado")),
        "multi-provider-research" to Recommendation("Ampliar la investigación multi-proveedor", ImprovementPriority.MEDIUM,
            "La investigación multi-proveedor y la lectura PDF general siguen incompletas.",
            "Diseñar un adaptador adicional de investigación y extracción PDF con allowlist, límites de tamaño, procedencia y pruebas adversariales.",
            listOf("Fuentes independientes y trazables", "Límites de red y tamaño", "Pruebas de prompt injection", "Sin elevar autoridad por defecto")),
        "advanced-model-adapter" to Recommendation("Diseñar runtime multimodelo", ImprovementPriority.MEDIUM,
            "El adaptador actual no demuestra un runtime multimodelo completo.",
            "Evaluar una interfaz de runtime multimodelo con perfiles, gestión de RAM, descarga y fallback. Mantener el modelo actual como ruta estable.",
            listOf("Contrato de proveedor común", "Pruebas de carga/descarga", "Presupuesto de RAM", "Fallback sin pérdida de conversación")),
        "long-context" to Recommendation("Mejorar gestión de contexto largo", ImprovementPriority.HIGH,
            "El contexto local está limitado y necesita evaluación con conversaciones extensas.",
            "Diseñar compresión y recuperación de contexto por turnos con referencias a mensajes originales, pruebas de omisión y control de presupuesto.",
            listOf("Benchmarks de recuperación de hechos", "No perder negaciones ni fechas", "Presupuesto de tokens/RAM", "Pruebas de conversaciones largas")),
        "document-tools" to Recommendation("Añadir flujo documental controlado", ImprovementPriority.MEDIUM,
            "No existe todavía un flujo documental general completo.",
            "Implementar lectura y generación documental con selección explícita de archivos, límites, vista previa, redacción de secretos y confirmación antes de escribir.",
            listOf("Formatos y tamaños permitidos", "Vista previa antes de guardar", "Redacción de secretos", "Pruebas de archivos corruptos")),
        "code-sandbox" to Recommendation("Diseñar sandbox de compilación aislado", ImprovementPriority.HIGH,
            "ORION puede preparar cambios de repositorio, pero no ejecutar código de forma aislada en el dispositivo.",
            "Diseñar una ejecución de pruebas aislada fuera del proceso Android, con límites de recursos, red deshabilitada por defecto y resultados vinculados al commit.",
            listOf("Aislamiento verificable", "Límites de CPU/RAM/tiempo", "Red deshabilitada por defecto", "Resultados ligados al SHA exacto")),
        "verified-workflows" to Recommendation("Añadir postcondiciones verificables a los flujos", ImprovementPriority.HIGH,
            "La orquestación general aún no tiene una capa común de postcondiciones.",
            "Diseñar verificadores de resultado por tipo de operación. Distinguir aceptado, completado y verificado; nunca inferir éxito por texto del modelo.",
            listOf("Postcondición específica por operación", "Pruebas de resultado ambiguo", "Reintento seguro de efectos externos", "Mensajes de estado veraces")),
        "media-ui" to Recommendation("Completar el flujo operativo multimedia", ImprovementPriority.MEDIUM,
            "Los adaptadores multimedia existen, pero falta un flujo de usuario completo.",
            "Completar selección de archivo, consentimiento por envío, progreso, cancelación, resultado y limpieza de temporales sin transmitir nada sin aprobación.",
            listOf("Consentimiento por archivo", "Progreso y cancelación", "Manejo de fallos", "Limpieza de temporales")),
        "image-provider" to Recommendation("Validar proveedor de imagen", ImprovementPriority.MEDIUM,
            "El adaptador necesita endpoint y workflow configurados y comprobados.",
            "Configurar un endpoint de imagen autorizado y ejecutar un smoke test no destructivo antes de habilitar generación.",
            listOf("Endpoint autenticado", "Workflow validado", "Smoke test reciente", "Consentimiento antes de enviar archivos")),
        "video-provider" to Recommendation("Validar proveedor de vídeo", ImprovementPriority.MEDIUM,
            "El adaptador necesita endpoint y workflow configurados y comprobados.",
            "Configurar un endpoint de vídeo autorizado y ejecutar un smoke test no destructivo antes de habilitar generación.",
            listOf("Endpoint autenticado", "Workflow validado", "Límites de duración/tamaño", "Consentimiento antes de enviar archivos")),
        "database-encryption" to Recommendation("Validar migración y recuperación cifrada", ImprovementPriority.CRITICAL,
            "La integración de SQLCipher/Keystore necesita validar migración y recuperación en CI/dispositivo.",
            "Auditar conversión Room/SQLCipher y recuperación de clave con copias de prueba. No regenerar claves ni modificar datos reales.",
            listOf("Migración con datos de prueba", "Clave Keystore recuperable", "Fallo sin pérdida ni borrado", "Prueba de restauración")),
        "ci-build" to Recommendation("Cerrar validación CI del commit actual", ImprovementPriority.CRITICAL,
            "La revisión actual no debe declararse estable sin CI verde.",
            "Ejecutar todos los workflows sobre el SHA exacto, corregir fallos reproducibles y conservar artefactos y logs de la ejecución.",
            listOf("Unit tests y Robolectric verdes", "Release R8/JNI verde", "SHA probado registrado", "Artefacto de release generado")),
        "regression-suite" to Recommendation("Ampliar pruebas de regresión", ImprovementPriority.HIGH,
            "La suite actual necesita más casos adversariales y pruebas de integración.",
            "Añadir pruebas deterministas para los fallos observados y los límites de seguridad, sin cambiar el comportamiento funcional hasta tener una línea base.",
            listOf("Casos de fallo reproducibles", "Pruebas negativas y límites", "Sin falsos positivos nuevos", "CI enlazado al commit")),
        "device-validation" to Recommendation("Validar ORION en un Android físico", ImprovementPriority.CRITICAL,
            "Las pruebas automatizadas no sustituyen la validación real de audio, memoria, descargas y ciclo de vida.",
            "Ejecutar la lista de validación en el teléfono objetivo: primera descarga, llamadas de voz, interrupciones, memoria, persistencia y recuperación. Registrar modelo y versión.",
            listOf("Descarga inicial completa", "ASR/LLM/TTS probados", "Llamada y cancelación probadas", "Reinicio y recuperación probados"))
    )

    fun propose(
        evaluation: OverallCapabilityEvaluation,
        diagnosticFindings: List<DiagnosticFinding> = emptyList(),
        limit: Int = 10,
        usageFeedback: UsageFeedbackSnapshot? = null
    ): List<SupervisedImprovementProposal> {
        require(limit in 1..50)
        val proposals = mutableListOf<SupervisedImprovementProposal>()
        evaluation.areas.forEach { area ->
            area.gapIds.forEachIndexed { index, gapId ->
                val recommendation = recommendations[gapId] ?: Recommendation(
                    "Revisar capacidad pendiente: $gapId", ImprovementPriority.LOW,
                    "El baseline registra una brecha sin una receta específica.",
                    "Auditar el criterio '$gapId' en ${area.area}, localizar su implementación y pruebas actuales y proponer el cambio mínimo solo si se confirma que falta.",
                    listOf("Comprobar el código existente", "Añadir una prueba que demuestre el comportamiento", "No duplicar módulos ya implementados")
                )
                proposals += SupervisedImprovementProposal(
                    id = "capability:$gapId", title = recommendation.title, area = area.area,
                    priority = recommendation.priority, evidenceKind = ImprovementEvidenceKind.CAPABILITY_GAP,
                    evidence = area.gaps.getOrNull(index) ?: gapId, rationale = recommendation.rationale,
                    recommendedTask = recommendation.task, acceptanceCriteria = recommendation.checks
                )
            }
        }
        usageFeedback?.takeIf { it.hasEnoughFeedback && it.helpfulRate < MIN_ACCEPTABLE_HELPFUL_RATE }?.let { feedback ->
            val leadingReasons = feedback.reasonCounts.entries
                .sortedByDescending { it.value }
                .take(2)
                .joinToString(" · ") { "${it.key.label}: ${it.value}" }
            proposals += SupervisedImprovementProposal(
                id = "usage-feedback:response-quality",
                title = "Investigar la calidad de las conversaciones según valoración de uso",
                area = CapabilityArea.REASONING_AND_MODEL,
                priority = if (feedback.helpfulRate < 0.45) ImprovementPriority.HIGH else ImprovementPriority.MEDIUM,
                evidenceKind = ImprovementEvidenceKind.USER_FEEDBACK,
                evidence = "${feedback.sampleCount} valoraciones explícitas de conversaciones en 30 días; ${feedback.unhelpfulCount} negativas; tasa útil ${(feedback.helpfulRate * 100).toInt()}%." +
                    if (leadingReasons.isBlank()) "" else " Motivos principales: $leadingReasons.",
                rationale = "Las valoraciones negativas de conversaciones superan el umbral configurado. Es una señal de experiencia, no una prueba automática de error factual.",
                recommendedTask = "Priorizar los motivos observados (${leadingReasons.ifBlank { "aún sin clasificación" }}). Revisar una muestra con el usuario y añadir casos de regresión anonimizados. No reutilizar texto de conversaciones ni entrenar pesos automáticamente.",
                acceptanceCriteria = listOf(
                    "Causa de insatisfacción confirmada por revisión humana",
                    "Conjunto de evaluación sin contenido personal identificable",
                    "Métrica antes/después para la categoría afectada",
                    "Sin regresión en precisión, privacidad ni latencia",
                    "Cambio revisado y CI verde sobre el SHA exacto"
                )
            )
        }
        proposals += diagnosticHypothesisProposals(diagnosticFindings)
        diagnosticFindings.filter { it.evidence.isNotBlank() && it.summary.isNotBlank() }.forEach { finding ->
            val confirmed = finding.confirmedByLog
            proposals += SupervisedImprovementProposal(
                id = "diagnostic:${finding.id}",
                title = if (confirmed) "Investigar ${finding.module}: ${finding.summary.take(90)}" else "Recopilar evidencia sobre ${finding.module}",
                area = null,
                priority = if (confirmed) finding.severity else ImprovementPriority.LOW,
                evidenceKind = if (confirmed) ImprovementEvidenceKind.OBSERVED_DIAGNOSTIC else ImprovementEvidenceKind.HEURISTIC_DIAGNOSTIC,
                evidence = finding.evidence.take(800),
                rationale = if (confirmed) "Existe un evento registrado; la causa raíz aún debe reproducirse." else "La señal es heurística y no confirma un fallo. Primero hay que recopilar evidencia.",
                recommendedTask = if (confirmed) {
                    "Reproducir el evento registrado en ${finding.module}, localizar la causa con logs y pruebas y proponer el cambio mínimo. No aplicar cambios hasta revisar el diff."
                } else {
                    "Recopilar logs y una reproducción controlada de la señal en ${finding.module}. No modificar código ni atribuir una causa raíz todavía."
                },
                acceptanceCriteria = listOf("Reproducción o evidencia adicional registrada", "Causa raíz diferenciada de hipótesis", "Prueba de regresión añadida", "Diff revisado y CI verde antes de integrar")
            )
        }
        // At equal severity, observed runtime diagnostics must not be hidden behind
        // capability-gap recommendations when the UI/result is bounded by 'limit'.
        // Heuristic findings remain last and LOW priority by construction.
        val evidenceRank = mapOf(
            ImprovementEvidenceKind.OBSERVED_DIAGNOSTIC to 0,
            ImprovementEvidenceKind.USER_FEEDBACK to 1,
            ImprovementEvidenceKind.CAPABILITY_GAP to 2,
            ImprovementEvidenceKind.HEURISTIC_DIAGNOSTIC to 3
        )
        val physicalAndCiCriteria = listOf(
            "CI: prueba unitaria/Robolectric para el caso nominal y al menos un fallo/límite; Unit/Robolectric, R8/JNI y APK debug verdes en el SHA exacto.",
            "Dispositivo: Galaxy A17 (SM-A176B) u otro objetivo identificado; registrar modelo, Android, versión de ORION, SHA, pasos y resultado. Si no aplica hardware, justificarlo expresamente y no etiquetar como verificado en dispositivo.",
            "Evidencia: separar implementación/código, resultado CI, verificación física y señales heurísticas; no convertir una hipótesis en un hecho."
        )
        return proposals.distinctBy { it.id }
            .map { proposal ->
                proposal.copy(
                    title = OrionCrashDiagnostics.sanitizeDiagnosticExportText(proposal.title),
                    evidence = OrionCrashDiagnostics.sanitizeDiagnosticExportText(proposal.evidence),
                    rationale = OrionCrashDiagnostics.sanitizeDiagnosticExportText(proposal.rationale),
                    recommendedTask = OrionCrashDiagnostics.sanitizeDiagnosticExportText(proposal.recommendedTask),
                    acceptanceCriteria = (proposal.acceptanceCriteria + physicalAndCiCriteria)
                        .map { OrionCrashDiagnostics.sanitizeDiagnosticExportText(it) }
                        .distinct()
                )
            }
            .sortedWith(
                compareBy<SupervisedImprovementProposal> { it.priority.ordinal }
                    .thenBy { evidenceRank[it.evidenceKind] ?: Int.MAX_VALUE }
                    .thenBy { it.id }
            )
            .take(limit)
    }
}
