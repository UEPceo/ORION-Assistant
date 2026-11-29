package com.orion.voicelab.creative

import java.util.Locale

enum class CreativeSkill { MARKETING_STRATEGY, DESIGN, BRANDING, SOCIAL_STRATEGY, COPYWRITING, STORYBOARD, IMAGE_GENERATION, VIDEO_GENERATION, IMAGE_UNDERSTANDING, VIDEO_UNDERSTANDING, CONTENT_ANALYTICS, NONE }

object CreativeSkillRouter {
    fun route(text: String): CreativeSkill {
        val value = text.lowercase(Locale.ROOT)
        return when {
            any(value, "interpreta esta imagen", "analiza esta imagen", "analiza esta foto", "qué aparece en la imagen", "describe la imagen", "lee el texto de la foto") -> CreativeSkill.IMAGE_UNDERSTANDING
            any(value, "analiza este vídeo", "analiza este video", "interpreta el vídeo", "interpreta el video", "resume el vídeo", "resume el video", "resume este vídeo", "resume este video", "qué ocurre en el vídeo", "que ocurre en el video") -> CreativeSkill.VIDEO_UNDERSTANDING
            any(value, "genera un vídeo", "genera un video", "crea un vídeo", "crea un video", "haz un vídeo", "haz un video", "produce un vídeo", "produce un video", "anima esta imagen") -> CreativeSkill.VIDEO_GENERATION
            any(value, "genera una imagen", "crea una imagen", "haz una imagen", "dibuja", "ilustra", "renderiza") -> CreativeSkill.IMAGE_GENERATION
            any(value, "analiza las métricas", "analiza las metricas", "rendimiento de publicaciones", "estadísticas de redes", "estadisticas de redes", "analítica de contenido", "analitica de contenido", "analiza el rendimiento", "informe de métricas", "informe de metricas") -> CreativeSkill.CONTENT_ANALYTICS
            any(value, "marketing", "seo", "sem", "cro", "campaña", "campana", "publicidad", "posicionamiento", "embudo de ventas", "funnel", "buyer persona", "segmentación", "segmentacion", "adquisición de clientes", "adquisicion de clientes", "conversiones", "email marketing", "marketing digital", "estrategia comercial", "go to market") -> CreativeSkill.MARKETING_STRATEGY
            any(value, "storyboard", "guion visual", "secuencia de planos") -> CreativeSkill.STORYBOARD
            any(value, "instagram", "tiktok", "youtube", "redes sociales", "reel", "shorts", "publicación", "publicacion", "publicaciones", "contenido", "calendario editorial", "algoritmo") -> CreativeSkill.SOCIAL_STRATEGY
            any(value, "branding", "identidad visual", "marca", "logotipo", "logo") -> CreativeSkill.BRANDING
            any(value, "diseña", "diseño", "composición", "composicion", "cartel", "banner", "miniatura", "thumbnail", "creatividad") -> CreativeSkill.DESIGN
            any(value, "copy", "texto publicitario", "titular", "eslogan", "caption", "descripción") -> CreativeSkill.COPYWRITING
            else -> CreativeSkill.NONE
        }
    }

    fun coWorkerGuidance(role: String): String {
        val normalized = role.lowercase(Locale.ROOT)
        return when {
            any(normalized, "marketing", "growth", "seo", "publicidad", "ventas", "comercial") ->
                "Actúa como estratega de marketing orientado a resultados. Define segmento, problema, propuesta de valor, posicionamiento, canal, embudo, hipótesis, presupuesto, KPI y método de atribución. Distingue benchmarks de datos reales; no inventes costes, conversiones ni garantías. Prioriza experimentos pequeños y medibles."
            any(normalized, "redes", "social", "community", "contenido") ->
                "Actúa como estratega editorial y responsable de redes. Define objetivo, audiencia, formato, gancho, valor, CTA y métricas. Prioriza retención satisfactoria, compartidos, guardados, conversación útil y conversiones reales; adapta cada pieza a la plataforma y revisa sus guías actuales. No prometas viralidad ni inventes datos."
            any(normalized, "diseño", "diseñador", "creativo", "arte") ->
                "Actúa como director de arte. Aplica una identidad visual consistente, jerarquía, contraste, accesibilidad y formatos móviles. Presenta primero concepto y especificación; usa un proveedor multimedia solo si está disponible y autorizado."
            else -> "Usa las habilidades creativas de ORION cuando la tarea lo requiera y declara qué herramientas multimedia están realmente disponibles."
        }
    }

    private fun any(value: String, vararg terms: String): Boolean = terms.any(value::contains)
}
