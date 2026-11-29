package com.orion.voicelab.knowledge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossDomainConceptGraphTest {
    @Test
    fun recognizesMultilingualAliases() {
        assertTrue(CrossDomainConceptGraph.directConcepts("mareas").contains("fishing"))
        assertTrue(CrossDomainConceptGraph.directConcepts("wind").contains("weather"))
        assertTrue(CrossDomainConceptGraph.directConcepts("kotlin").contains("programming"))
        assertTrue(CrossDomainConceptGraph.directConcepts("diseño").contains("creativity"))
        assertTrue(CrossDomainConceptGraph.directConcepts("redes neuronales").contains("artificial_intelligence"))
    }

    @Test
    fun associationsAreWeakAndOneHop() {
        val associations = CrossDomainConceptGraph.associatedConcepts(setOf("fishing"))
        assertEquals(0.24, associations["weather"]!!, 0.0001)
        assertTrue(associations.containsKey("geography"))
        assertFalse(associations.containsKey("finance"))
    }

    @Test
    fun textConceptExtractionWorks() {
        assertTrue(CrossDomainConceptGraph.conceptsForText("viento y oleaje").contains("weather"))
        assertTrue(CrossDomainConceptGraph.conceptsForText("diseño y composición").contains("creativity"))
    }

    @Test
    fun recognizesMultiwordConceptAliases() {
        assertTrue(CrossDomainConceptGraph.conceptsForText("redes neuronales").contains("artificial_intelligence"))
        assertTrue(CrossDomainConceptGraph.conceptsForText("inteligencia artificial").contains("artificial_intelligence"))
        assertTrue(CrossDomainConceptGraph.conceptsForText("aprendizaje automático").contains("artificial_intelligence"))
    }

    @Test
    fun marketingConnectsToBusinessCommunicationDataWebAndCreativity() {
        assertTrue(CrossDomainConceptGraph.directConcepts("seo").contains("marketing"))
        val links = CrossDomainConceptGraph.associatedConcepts(setOf("marketing")).keys
        assertTrue(links.containsAll(setOf("business", "communication", "data", "web", "creativity")))
    }

    @Test
    fun artificialIntelligenceConnectsToTechnicalAndCreativeDomains() {
        assertTrue(CrossDomainConceptGraph.directConcepts("llm").contains("artificial_intelligence"))
        val links = CrossDomainConceptGraph.associatedConcepts(setOf("artificial_intelligence")).keys
        assertTrue(links.containsAll(setOf("programming", "mathematics", "data", "engineering", "multimedia")))
    }

    @Test
    fun relatedConceptBoostIsBoundedAndOnlyUsesOneHopHints() {
        val related = CrossDomainConceptGraph.relatedConceptsForText("marketing")
        val useful = CrossDomainConceptGraph.relatedConceptBoost(
            related,
            "Métricas, creatividad y comunicación para mejorar una campaña."
        )
        val unrelated = CrossDomainConceptGraph.relatedConceptBoost(
            related,
            "Lubina, mareas y aparejos para pesca desde la playa."
        )
        assertTrue(useful > 0.0)
        assertTrue(useful <= 0.06)
        assertEquals(0.0, unrelated, 0.0001)
    }

    @Test
    fun associationsRemainLowConfidenceDiscoveryHints() {
        assertTrue(CrossDomainConceptGraph.ASSOCIATION_WEIGHT < 0.5)
        assertTrue(CrossDomainConceptGraph.ASSOCIATION_WEIGHT > 0.0)
    }
}
