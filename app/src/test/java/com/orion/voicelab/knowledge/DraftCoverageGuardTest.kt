package com.orion.voicelab.knowledge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftCoverageGuardTest {
    @Test
    fun everySubstantiveSentenceMustHaveAnExactClaimSpan() {
        val draft = "The documented limit is 25. The maximum batch size is 8."
        val firstEnd = draft.indexOf('.') + 1
        val report = DraftCoverageGuard.inspect(
            draft,
            listOf(DraftClaimSpan("claim-1", 0, firstEnd))
        )
        assertFalse(report.complete)
        assertEquals(1, report.issues.size)
        assertTrue(report.issues.single().segment.contains("maximum batch size"))
    }

    @Test
    fun semicolonAndContrastiveClausesAreCheckedSeparately() {
        val draft = "The documented limit is 25; however, the maximum batch size is 8."
        val firstEnd = draft.indexOf(';')
        val report = DraftCoverageGuard.inspect(
            draft,
            listOf(DraftClaimSpan("claim-1", 0, firstEnd))
        )
        assertFalse(report.complete)
        assertEquals(1, report.issues.size)
    }

    @Test
    fun exactSpansCoverSentenceAndCitationNumbersDoNotDistortCoverage() {
        val draft = "The documented limit is 25. [1]"
        val report = DraftCoverageGuard.inspect(
            draft,
            listOf(DraftClaimSpan("claim-1", 0, draft.indexOf('.') + 1))
        )
        assertTrue(report.complete)
        assertTrue(report.issues.isEmpty())
    }

    @Test
    fun partialQuoteCannotHideAnUncoveredQualifier() {
        val draft = "Kotlin supports safe null handling."
        val partial = draft.indexOf("Kotlin supports") + "Kotlin supports".length
        val report = DraftCoverageGuard.inspect(
            draft,
            listOf(DraftClaimSpan("claim-1", 0, partial))
        )
        assertFalse(report.complete)
        assertEquals(1, report.issues.size)
    }


    @Test
    fun oneBroadQuoteCannotCoverSeveralClauses() {
        val draft = "The documented limit is 25; the maximum batch size is 8."
        val report = DraftCoverageGuard.inspect(
            draft,
            listOf(DraftClaimSpan("claim-1", 0, draft.length))
        )
        assertFalse(report.complete)
        assertEquals(2, report.issues.size)
    }


    @Test
    fun shortFactualAnswerCannotBypassCoverage() {
        val report = DraftCoverageGuard.inspect("Mars is red.", emptyList())
        assertFalse(report.complete)
        assertEquals(1, report.issues.size)
    }

    @Test
    fun numericAnswerCannotBypassCoverage() {
        val report = DraftCoverageGuard.inspect("42", emptyList())
        assertFalse(report.complete)
        assertEquals(1, report.issues.size)
    }


    @Test
    fun extractedClaimMustPreserveNumbersFromItsQuotedClause() {
        val draft = "The maximum batch size is 8."
        val report = DraftCoverageGuard.inspect(
            draft,
            listOf(DraftClaimSpan("claim-1", 0, draft.length, "The maximum batch size is 10."))
        )
        assertFalse(report.complete)
        assertEquals(1, report.issues.size)
    }

    @Test
    fun extractedClaimMustPreserveNegationFromItsQuotedClause() {
        val draft = "The feature is not available."
        val report = DraftCoverageGuard.inspect(
            draft,
            listOf(DraftClaimSpan("claim-1", 0, draft.length, "The feature is available."))
        )
        assertFalse(report.complete)
        assertEquals(1, report.issues.size)
    }

    @Test
    fun extractedClaimCannotDropNegativeSignFromNumber() {
        val draft = "La temperatura es de -5 grados."
        val report = DraftCoverageGuard.inspect(
            draft,
            listOf(DraftClaimSpan("claim-1", 0, draft.length, "La temperatura es de 5 grados."))
        )
        assertFalse(report.complete)
        assertEquals(1, report.issues.size)
    }

    @Test
    fun extractedClaimCannotDropPercentageUnit() {
        val draft = "La batería conserva el 50% de capacidad."
        val report = DraftCoverageGuard.inspect(
            draft,
            listOf(DraftClaimSpan("claim-1", 0, draft.length, "La batería conserva el 50 de capacidad."))
        )
        assertFalse(report.complete)
        assertEquals(1, report.issues.size)
    }

    @Test
    fun extractedClaimPreservingNumberAndNegationPassesQualifierCheck() {
        val draft = "The feature is not available for 8 devices."
        val report = DraftCoverageGuard.inspect(
            draft,
            listOf(DraftClaimSpan("claim-1", 0, draft.length, "The feature is not available for 8 devices."))
        )
        assertTrue(report.complete)
    }

    @Test
    fun wholeSentenceQuoteCannotHideAnUnextractedSecondFact() {
        val draft = "The service supports Android and the client supports iOS."
        val report = DraftCoverageGuard.inspect(
            draft,
            listOf(
                DraftClaimSpan(
                    "claim-1",
                    0,
                    draft.length,
                    "The service supports Android."
                )
            )
        )
        assertFalse(report.complete)
        assertEquals(1, report.issues.size)
    }

    @Test
    fun separateAtomicClaimsCanJointlyCoverOneCoordinatedSentence() {
        val draft = "The service supports Android and the client supports iOS."
        val conjunctionStart = draft.indexOf(" and ")
        val secondStart = conjunctionStart + " and ".length
        val report = DraftCoverageGuard.inspect(
            draft,
            listOf(
                DraftClaimSpan(
                    "claim-1",
                    0,
                    conjunctionStart,
                    "The service supports Android."
                ),
                DraftClaimSpan(
                    "claim-2",
                    secondStart,
                    draft.length,
                    "The client supports iOS."
                )
            )
        )
        assertTrue(report.complete)
    }

    @Test
    fun citationNumbersAreNotMistakenForClaimNumbers() {
        val draft = "The documented limit is 25. [1]"
        val quoteEnd = draft.indexOf('.') + 1
        val report = DraftCoverageGuard.inspect(
            draft,
            listOf(
                DraftClaimSpan(
                    "claim-1",
                    0,
                    quoteEnd,
                    "The documented limit is 25."
                )
            )
        )
        assertTrue(report.complete)
    }


    @Test
    fun omittedDisjunctionFailsCoverageEvenWhenMostWordsMatch() {
        val draft = "The feature is available in Spain or Portugal."
        val report = DraftCoverageGuard.inspect(
            draft,
            listOf(DraftClaimSpan("claim-1", 0, draft.length, "The feature is available in Spain."))
        )
        assertFalse(report.complete)
        assertEquals(1, report.issues.size)
    }

    @Test
    fun omittedUpperBoundQualifierFailsCoverage() {
        val draft = "The system supports up to 10 users."
        val report = DraftCoverageGuard.inspect(
            draft,
            listOf(DraftClaimSpan("claim-1", 0, draft.length, "The system supports 10 users."))
        )
        assertFalse(report.complete)
        assertEquals(1, report.issues.size)
    }

    @Test
    fun omittedConditionalQualifierFailsCoverage() {
        val draft = "The feature works if the device is online."
        val report = DraftCoverageGuard.inspect(
            draft,
            listOf(DraftClaimSpan("claim-1", 0, draft.length, "The feature works and the device is online."))
        )
        assertFalse(report.complete)
        assertEquals(1, report.issues.size)
    }


    @Test
    fun repeatedWholeSentenceQuotesCannotDistributePartialClaimsAcrossOneSentence() {
        val draft = "The service supports Android and the client supports iOS."
        val report = DraftCoverageGuard.inspect(
            draft,
            listOf(
                DraftClaimSpan("claim-1", 0, draft.length, "The service supports Android."),
                DraftClaimSpan("claim-2", 0, draft.length, "The client supports iOS.")
            )
        )
        assertFalse(report.complete)
        assertEquals(1, report.issues.size)
    }


    @Test
    fun omittedSpanishDisjunctionFailsCoverage() {
        val draft = "La función está disponible en España o Portugal."
        val report = DraftCoverageGuard.inspect(
            draft,
            listOf(DraftClaimSpan("claim-1", 0, draft.length, "La función está disponible en España."))
        )
        assertFalse(report.complete)
        assertEquals(1, report.issues.size)
    }

    @Test
    fun omittedSpanishUpperBoundFailsCoverage() {
        val draft = "El sistema admite hasta 10 usuarios."
        val report = DraftCoverageGuard.inspect(
            draft,
            listOf(DraftClaimSpan("claim-1", 0, draft.length, "El sistema admite 10 usuarios."))
        )
        assertFalse(report.complete)
        assertEquals(1, report.issues.size)
    }

    @Test
    fun malformedClaimOffsetsFailClosedWithoutCrashing() {
        val draft = "The service is available."
        val report = DraftCoverageGuard.inspect(
            draft,
            listOf(DraftClaimSpan("claim-1", 2, -1, "The service is available."))
        )
        assertFalse(report.complete)
        assertEquals(1, report.issues.size)
    }

    @Test
    fun aGreetingDoesNotRequireAFactualClaim() {
        val report = DraftCoverageGuard.inspect("Hola, ¿en qué puedo ayudarte?", emptyList())
        assertTrue(report.complete)
    }
    @Test
    fun s1CoverageGuardRejectsNegationAndDisjunctionLossTogether() {
        val draft = "El servicio no admite Android o iOS."
        val report = DraftCoverageGuard.inspect(
            draft,
            listOf(DraftClaimSpan("s1", 0, draft.length, "El servicio admite Android."))
        )
        assertFalse(report.complete)
        assertEquals(1, report.issues.size)
    }

    @Test
    fun s2CoverageGuardRejectsOmittedConditionalAndNumericBoundary() {
        val draft = "La función opera si hay conexión y admite hasta 5 usuarios."
        val report = DraftCoverageGuard.inspect(
            draft,
            listOf(DraftClaimSpan("s2", 0, draft.length, "La función opera y admite 5 usuarios."))
        )
        assertFalse(report.complete)
        assertEquals(1, report.issues.size)
    }

}
