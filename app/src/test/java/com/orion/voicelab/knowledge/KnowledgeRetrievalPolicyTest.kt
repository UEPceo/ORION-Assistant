package com.orion.voicelab.knowledge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KnowledgeRetrievalPolicyTest {
    @Test
    fun skipsExactNormalizedSmallTalkAndAcknowledgements() {
        listOf("Hola", "¡Buenas!", "Qué tal?", "Gracias", "Vale.", "Perfecto", "Continúa", "Me escuchas?")
            .forEach { assertFalse("Expected fast-path for: $it", KnowledgeRetrievalPolicy.shouldRetrieve(it)) }
    }

    @Test
    fun retainsRetrievalForQuestionsAndSubstantiveRequests() {
        listOf(
            "¿Qué tiempo hará mañana?",
            "¿Quién soy y cuál es tu propósito?",
            "Busca el Archivo Maestro",
            "Explícame cómo mejorar PescaIA",
            "Vale, ¿qué tienes pendiente?"
        ).forEach { assertTrue("Expected retrieval for: $it", KnowledgeRetrievalPolicy.shouldRetrieve(it)) }
    }

    @Test
    fun blankInputDoesNotTriggerRetrieval() {
        assertFalse(KnowledgeRetrievalPolicy.shouldRetrieve("   "))
    }
}
