package com.orion.voicelab.identity

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionMasterFileTest {
    @Test
    fun recognizesNaturalSpanishConsultationPhrases() {
        assertTrue(OrionMasterFile.isConsultationRequest("Consulta el Archivo Maestro"))
        assertTrue(OrionMasterFile.isConsultationRequest("Orion, consulta el archivo maestro, por favor."))
        assertTrue(OrionMasterFile.isConsultationRequest("Lee el archivo maestro"))
        assertTrue(OrionMasterFile.isConsultationRequest("¿Puedes consultar el archivo maestro?"))
        assertTrue(OrionMasterFile.isConsultationRequest("Busca el Archivo Maestro"))
        assertTrue(OrionMasterFile.isConsultationRequest("Quiero que busque el archivo maestro"))
        assertTrue(OrionMasterFile.isConsultationRequest("Abre mi archivo maestro"))
        assertTrue(OrionMasterFile.isConsultationRequest("Quiero que busques tu propio Archivo Maestro"))
        assertTrue(OrionMasterFile.isConsultationRequest("Localiza el documento maestro interno"))
        assertTrue(OrionMasterFile.isConsultationRequest("¿Quién soy y cuál es tu propósito?"))
    }

    @Test
    fun doesNotTriggerOnUnrelatedMentions() {
        assertFalse(OrionMasterFile.isConsultationRequest("Quiero crear un archivo maestro"))
        assertFalse(OrionMasterFile.isConsultationRequest("¿Qué es un archivo maestro?"))
    }

    @Test
    fun permanentIdentityContextNamesCreatorAndPurpose() {
        assertTrue(OrionMasterFile.PERMANENT_IDENTITY_CONTEXT.contains("Eduardo A."))
        assertTrue(OrionMasterFile.PERMANENT_IDENTITY_CONTEXT.contains("llamadas"))
        assertTrue(OrionMasterFile.PERMANENT_IDENTITY_CONTEXT.contains("recursos internos"))
    }
}
