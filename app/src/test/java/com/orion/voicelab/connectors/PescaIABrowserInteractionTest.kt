package com.orion.voicelab.connectors

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PescaIABrowserInteractionTest {
    private val page = PescaIABrowserInteraction.PageSnapshot(
        url = "https://pescaisurfcasting.company/",
        version = 7L,
        title = "PescaIA",
        visibleText = "Playas y previsión",
        elements = listOf(
            PescaIABrowserInteraction.Element("1", "a", "link", "Playas", "Playas", "/playas.html", null, true, false, null),
            PescaIABrowserInteraction.Element("2", "input", "textbox", "Buscar playa", "", null, "text", true, true, "search"),
            PescaIABrowserInteraction.Element("3", "input", "textbox", "Contraseña", "", null, "password", true, true, "login"),
            PescaIABrowserInteraction.Element("4", "button", "submit", "Guardar", "Guardar", null, "submit", true, false, "profile"),
            PescaIABrowserInteraction.Element("5", "button", "button", "Deshabilitado", "", null, null, false, false, null)
        )
    )

    @Test fun allowsInspectAndScrollOnApprovedOrigin() {
        assertEquals(PescaIABrowserInteraction.Decision.ALLOW, PescaIABrowserInteraction.decide(
            page, PescaIABrowserInteraction.Request(PescaIABrowserInteraction.ActionKind.INSPECT, 7L)
        ))
        assertEquals(PescaIABrowserInteraction.Decision.ALLOW, PescaIABrowserInteraction.decide(
            page, PescaIABrowserInteraction.Request(PescaIABrowserInteraction.ActionKind.SCROLL, 7L)
        ))
    }

    @Test fun rejectsStaleSnapshotsAndUnknownNodes() {
        assertEquals(PescaIABrowserInteraction.Decision.DENY, PescaIABrowserInteraction.decide(
            page, PescaIABrowserInteraction.Request(PescaIABrowserInteraction.ActionKind.CLICK, 6L, "1", userRequestedExactAction = true)
        ))
        assertEquals(PescaIABrowserInteraction.Decision.DENY, PescaIABrowserInteraction.decide(
            page, PescaIABrowserInteraction.Request(PescaIABrowserInteraction.ActionKind.CLICK, 7L, "99", userRequestedExactAction = true)
        ))
    }

    @Test fun permitsExplicitSameSiteNavigationAndBlocksExternalLinks() {
        val safe = PescaIABrowserInteraction.decide(page, PescaIABrowserInteraction.Request(
            PescaIABrowserInteraction.ActionKind.CLICK, 7L, "1", userRequestedExactAction = true
        ))
        assertEquals(PescaIABrowserInteraction.Decision.ALLOW, safe)
        val externalPage = page.copy(elements = listOf(page.elements.first().copy(href = "https://example.com/")))
        assertEquals(PescaIABrowserInteraction.Decision.DENY, PescaIABrowserInteraction.decide(
            externalPage, PescaIABrowserInteraction.Request(PescaIABrowserInteraction.ActionKind.CLICK, 7L, "1", userRequestedExactAction = true)
        ))
    }

    @Test fun allowsTextEntryButNeverReadsOrFillsCredentials() {
        assertEquals(PescaIABrowserInteraction.Decision.ALLOW, PescaIABrowserInteraction.decide(
            page, PescaIABrowserInteraction.Request(PescaIABrowserInteraction.ActionKind.FILL, 7L, "2", "Cádiz", true)
        ))
        assertEquals(PescaIABrowserInteraction.Decision.MANUAL_ONLY, PescaIABrowserInteraction.decide(
            page, PescaIABrowserInteraction.Request(PescaIABrowserInteraction.ActionKind.FILL, 7L, "3", "secret", true)
        ))
    }

    @Test fun requiresConfirmationForFormSubmissionAndRejectsDisabledControls() {
        assertEquals(PescaIABrowserInteraction.Decision.REQUIRE_CONFIRMATION, PescaIABrowserInteraction.decide(
            page, PescaIABrowserInteraction.Request(PescaIABrowserInteraction.ActionKind.SUBMIT, 7L, "4", userRequestedExactAction = true)
        ))
        assertEquals(PescaIABrowserInteraction.Decision.DENY, PescaIABrowserInteraction.decide(
            page, PescaIABrowserInteraction.Request(PescaIABrowserInteraction.ActionKind.CLICK, 7L, "5", userRequestedExactAction = true)
        ))
    }

    @Test fun rejectsUntrustedOriginsAndJavascriptUrls() {
        assertFalse(PescaIABrowserInteraction.isAllowedPageUrl("http://pescaisurfcasting.company/"))
        assertFalse(PescaIABrowserInteraction.isAllowedPageUrl("https://pescaisurfcasting.company.evil.test/"))
        assertFalse(PescaIABrowserInteraction.isAllowedPageUrl("javascript:alert(1)"))
        assertTrue(PescaIABrowserInteraction.isAllowedPageUrl("https://www.pescaisurfcasting.company/playas.html"))
    }

    @Test fun generatedScriptsDoNotAcceptArbitrarySelectors() {
        assertNull(PescaIABrowserInteraction.actionScript(
            PescaIABrowserInteraction.Request(PescaIABrowserInteraction.ActionKind.CLICK, 7L, "body")
        ))
        assertNotNull(PescaIABrowserInteraction.actionScript(
            PescaIABrowserInteraction.Request(PescaIABrowserInteraction.ActionKind.FILL, 7L, "2", "Cádiz")
        ))
    }
}
