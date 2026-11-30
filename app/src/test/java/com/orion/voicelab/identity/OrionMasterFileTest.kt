package com.orion.voicelab.identity

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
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
        assertTrue(OrionMasterFile.PERMANENT_IDENTITY_CONTEXT.contains("Eduardo Álamo García"))
        assertTrue(OrionMasterFile.PERMANENT_IDENTITY_CONTEXT.contains("PescaIA Surfcasting"))
        assertTrue(OrionMasterFile.PERMANENT_IDENTITY_CONTEXT.contains("llamadas"))
        assertTrue(OrionMasterFile.PERMANENT_IDENTITY_CONTEXT.contains("recursos internos"))
    }

    @Test
    fun explicitRequestReadsTheBundledMasterAssetWithoutPhoneStorageAccess() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prompt = OrionMasterFile.promptContext(context, "Busca el Archivo Maestro")

        assertTrue(prompt.contains("ORION_MASTER_DOCUMENT"))
        assertTrue(prompt.contains("Eduardo Álamo García"))
        assertTrue(prompt.contains("PescaIA Surfcasting"))
        assertTrue(prompt.contains("asistente personal"))
        assertTrue(prompt.contains("incluido en los recursos de esta aplicación"))
        assertTrue(prompt.contains("La validación física permanece pendiente"))
        assertFalse(prompt.contains("no se pudo abrir el documento local"))
    }
}
