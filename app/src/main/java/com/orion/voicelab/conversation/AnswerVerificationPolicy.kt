package com.orion.voicelab.conversation

import java.util.Locale

/**
 * Verification is an expensive evidence-grounding step, not a mandatory second pass
 * for every spoken response. Ordinary conversation should remain immediate.
 */
object AnswerVerificationPolicy {
    private val explicitVerificationCues = listOf(
        "verifica", "comprueba", "confirma", "contrasta", "fact-check",
        "fuentes fiables", "cita fuentes", "con fuentes", "con referencias",
        "investiga", "investigación", "investigacion", "busca información",
        "busca informacion", "datos actuales", "información actualizada",
        "informacion actualizada", "a día de hoy", "hoy en día", "ahora mismo",
        "última hora", "ultima hora", "precio actual", "normativa vigente",
        "ley vigente", "legalmente", "médico", "medico", "medicación",
        "medicamento", "diagnóstico", "diagnostico", "riesgo financiero"
    )

    fun shouldVerify(userText: String): Boolean {
        val normalized = userText.trim().lowercase(Locale.ROOT)
        return explicitVerificationCues.any(normalized::contains)
    }
}
