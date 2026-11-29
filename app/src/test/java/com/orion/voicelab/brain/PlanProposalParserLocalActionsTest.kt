package com.orion.voicelab.brain

import org.junit.Assert.*
import org.junit.Test

class PlanProposalParserLocalActionsTest {
    @Test fun parsesOfflineTaskAndReminderWithContextualApproval() {
        val raw = """{"goal":"crear tarea y recordatorio","steps":[{"id":"task","kind":"LOCAL_CREATE_TASK","title":"Guardar tarea","risk":"MEDIUM","requiresApproval":true,"connectorArguments":{"title":"Preparar informe"}},{"id":"reminder","kind":"LOCAL_CREATE_REMINDER","title":"Avisar","risk":"MEDIUM","requiresApproval":true,"dependsOn":["task"],"connectorArguments":{"title":"Recordar informe","reminderAtMs":"4102444800000","notes":"Creada desde ${'$'}{task.output}"}}]}"""
        val result = PlanProposalParser.parse(raw, "parser-test")
        assertTrue(result.toString(), result is PlanProposalParseResult.Valid)
        val plan = (result as PlanProposalParseResult.Valid).plan
        assertEquals(2, plan.steps.size)
        assertTrue(PlanValidator.validate(plan).approvalRequiredStepIds.containsAll(setOf("task", "reminder")))
    }

    @Test fun rejectsLocalReminderWithoutFutureTimestampAndUnsafeFields() {
        val invalidTime = """{"goal":"recordar","steps":[{"id":"r","kind":"LOCAL_CREATE_REMINDER","title":"Reminder","risk":"MEDIUM","connectorArguments":{"title":"Avisar","reminderAtMs":"1"}}]}"""
        assertTrue(PlanProposalParser.parse(invalidTime, "invalid-time") is PlanProposalParseResult.Invalid)
        val unsafe = """{"goal":"nota","steps":[{"id":"n","kind":"LOCAL_CREATE_NOTE","title":"Nota","risk":"MEDIUM","connectorArguments":{"content":"texto","access_token":"secret"}}]}"""
        assertTrue(PlanProposalParser.parse(unsafe, "unsafe") is PlanProposalParseResult.Invalid)
    }
    @Test fun parsesGuardedPescaIADomReadAndWriteSteps() {
        val raw = """{"goal":"rellenar búsqueda en PescaIA","steps":[{"id":"inspect","kind":"CONNECTOR_READ","title":"Inspeccionar PescaIA","risk":"LOW","connectorId":"PESCAIA","connectorOperation":"inspect","connectorArguments":{}},{"id":"fill","kind":"CONNECTOR_WRITE","title":"Buscar Cádiz","risk":"HIGH","requiresApproval":true,"connectorId":"PESCAIA","connectorOperation":"fill","connectorArguments":{"target":"Buscar playa","value":"Cádiz"}}]}"""
        val result = PlanProposalParser.parse(raw, "pescaia-dom")
        assertTrue(result.toString(), result is PlanProposalParseResult.Valid)
        val plan = (result as PlanProposalParseResult.Valid).plan
        assertTrue(PlanValidator.validate(plan).valid)
        assertTrue(PlanValidator.validate(plan).approvalRequiredStepIds.contains("fill"))
    }

    @Test fun rejectsUnapprovedOrUnknownPescaIADomWrites() {
        val unapproved = """{"goal":"editar PescaIA","steps":[{"id":"fill","kind":"CONNECTOR_WRITE","title":"Rellenar","risk":"MEDIUM","requiresApproval":true,"connectorId":"PESCAIA","connectorOperation":"fill","connectorArguments":{"target":"Buscar playa","value":"Cádiz"}}]}"""
        val unknown = """{"goal":"editar PescaIA","steps":[{"id":"delete","kind":"CONNECTOR_WRITE","title":"Borrar cuenta","risk":"HIGH","requiresApproval":true,"connectorId":"PESCAIA","connectorOperation":"delete_account","connectorArguments":{"target":"Cuenta"}}]}"""
        assertTrue(PlanProposalParser.parse(unapproved, "pescaia-low-risk") is PlanProposalParseResult.Invalid)
        assertTrue(PlanProposalParser.parse(unknown, "pescaia-unknown") is PlanProposalParseResult.Invalid)
    }

    @Test fun rejectsOversizedFieldsInsteadOfSilentlyTruncatingThem() {
        val longTitle = "x".repeat(181)
        val raw = """{"goal":"crear tarea","steps":[{"id":"task","kind":"LOCAL_CREATE_TASK","title":"$longTitle","risk":"MEDIUM","connectorArguments":{"title":"Tarea"}}]}"""
        assertTrue(PlanProposalParser.parse(raw, "long-field") is PlanProposalParseResult.Invalid)
    }

    @Test fun rejectsWrongJsonTypesAndDuplicateDependencies() {
        val wrongType = """{"goal":"crear tarea","steps":[{"id":"task","kind":"LOCAL_CREATE_TASK","title":"Tarea","risk":"MEDIUM","requiresApproval":"true","connectorArguments":{"title":"Tarea"}}]}"""
        assertTrue(PlanProposalParser.parse(wrongType, "wrong-type") is PlanProposalParseResult.Invalid)

        val duplicateDependency = """{"goal":"crear tareas","steps":[{"id":"first","kind":"LOCAL_CREATE_TASK","title":"Primera","risk":"MEDIUM","connectorArguments":{"title":"Primera"}},{"id":"second","kind":"LOCAL_CREATE_TASK","title":"Segunda","risk":"MEDIUM","dependsOn":["first","first"],"connectorArguments":{"title":"Segunda"}}]}"""
        assertTrue(PlanProposalParser.parse(duplicateDependency, "duplicate-dependency") is PlanProposalParseResult.Invalid)
    }
}

