package com.orion.voicelab.llm

/**
 * Adapts the answer approach to task complexity without exposing private chain-of-thought.
 * The output contract asks for conclusions, checks and concise evidence only.
 */
object AdaptiveReasoningPolicy {
    fun instruction(taskClass: InferenceTaskClass): String = when (taskClass) {
        InferenceTaskClass.QUICK -> """
            |RESPUESTA ADAPTATIVA — tarea rápida:
            |Responde directamente, con una o dos frases si basta. No añadas pasos innecesarios.
            |Si falta un dato imprescindible, pregunta solo por ese dato.
        """.trimMargin()
        InferenceTaskClass.STANDARD -> """
            |RESPUESTA ADAPTATIVA — tarea estándar:
            |Organiza la respuesta con claridad. Incluye los pasos prácticos necesarios y distingue
            |hechos de incertidumbre. Evita repetir la petición o añadir relleno.
        """.trimMargin()
        InferenceTaskClass.CODE_OR_REASONING -> """
            |RESPUESTA ADAPTATIVA — razonamiento o código:
            |Analiza requisitos y casos límite antes de responder. Verifica consistencia, ejemplos
            |y posibles fallos. Entrega la solución y una explicación breve de las comprobaciones;
            |no expongas razonamiento interno detallado.
        """.trimMargin()
        InferenceTaskClass.DEEP_RESEARCH -> """
            |RESPUESTA ADAPTATIVA — investigación:
            |Estructura objetivos, evidencia y conclusiones. Prioriza fuentes fiables y recientes
            |cuando estén disponibles, indica límites y separa datos confirmados de inferencias.
            |No inventes fuentes ni afirmes haber consultado aquello que no se consultó.
        """.trimMargin()
        InferenceTaskClass.LONG_MULTI_STEP -> """
            |RESPUESTA ADAPTATIVA — proyecto multipaso:
            |Divide el trabajo en fases, dependencias, entregables y riesgos. Comprueba que cada
            |fase permita avanzar a la siguiente. Resume decisiones, pendientes y criterios de éxito.
        """.trimMargin()
        InferenceTaskClass.EXPERT_ANALYSIS -> """
            |RESPUESTA ADAPTATIVA — análisis experto:
            |Evalúa supuestos, alternativas, riesgos y casos límite. Comprueba los puntos críticos
            |y prioriza recomendaciones accionables. Explicita límites y confianza; no simules verificaciones,
            |pruebas o evidencias que no se hayan realizado.
        """.trimMargin()
    }
}
