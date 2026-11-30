package com.orion.voicelab.conversation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnswerVerificationPolicyTest {
    @Test fun casualConversationSkipsEvidenceVerifier() {
        assertFalse(AnswerVerificationPolicy.shouldVerify("¿Qué tal?"))
        assertFalse(AnswerVerificationPolicy.shouldVerify("Explícame eso que acabas de decir"))
        assertFalse(AnswerVerificationPolicy.shouldVerify("¿Por qué ocurre?"))
    }

    @Test fun explicitVerificationAndCurrentInformationUseVerifier() {
        assertTrue(AnswerVerificationPolicy.shouldVerify("Comprueba esto con fuentes fiables"))
        assertTrue(AnswerVerificationPolicy.shouldVerify("¿Cuál es el precio actual?"))
        assertTrue(AnswerVerificationPolicy.shouldVerify("Investiga la normativa vigente"))
    }
}
