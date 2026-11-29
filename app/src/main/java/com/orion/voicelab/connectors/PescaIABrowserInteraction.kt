package com.orion.voicelab.connectors

import org.json.JSONObject

/**
 * Typed DOM boundary for an embedded PescaIA browser.
 * A DOM node id is valid only for the snapshot version that produced it.
 * Form values and credential fields are never included in snapshots.
 */
internal object PescaIABrowserInteraction {
    enum class ActionKind { INSPECT, CLICK, FILL, SELECT, SUBMIT, SCROLL }
    enum class Decision { ALLOW, REQUIRE_CONFIRMATION, MANUAL_ONLY, DENY }

    data class PageSnapshot(
        val url: String,
        val version: Long,
        val title: String,
        val visibleText: String,
        val elements: List<Element>
    )

    data class Option(val value: String, val label: String, val enabled: Boolean)

    data class Element(
        val nodeId: String,
        val tag: String,
        val role: String,
        val label: String,
        val text: String,
        val href: String?,
        val inputType: String?,
        val enabled: Boolean,
        val editable: Boolean,
        val formId: String?,
        val options: List<Option> = emptyList()
    )

    data class Request(
        val kind: ActionKind,
        val pageVersion: Long,
        val nodeId: String? = null,
        val value: String? = null,
        val userRequestedExactAction: Boolean = false,
        val confirmationGranted: Boolean = false,
        val expectedLabel: String? = null
    )

    fun decide(snapshot: PageSnapshot, request: Request): Decision {
        if (!isAllowedPageUrl(snapshot.url)) return Decision.DENY
        if (request.pageVersion != snapshot.version) return Decision.DENY
        if (request.kind == ActionKind.INSPECT || request.kind == ActionKind.SCROLL) {
            return Decision.ALLOW
        }
        val nodeId = request.nodeId?.takeIf { it.isNotBlank() } ?: return Decision.DENY
        val element = snapshot.elements.firstOrNull { it.nodeId == nodeId } ?: return Decision.DENY
        if (!element.enabled) return Decision.DENY

        val type = element.inputType?.lowercase().orEmpty()
        if (type in setOf("password", "file", "hidden")) return Decision.MANUAL_ONLY
        return when (request.kind) {
            ActionKind.INSPECT, ActionKind.SCROLL -> Decision.ALLOW
            ActionKind.CLICK -> {
                val href = element.href
                if (href != null && !isAllowedPageUrl(resolveUrl(snapshot.url, href))) Decision.DENY
                else if ((element.role == "submit" || type == "submit" || type == "image") && !request.confirmationGranted) Decision.REQUIRE_CONFIRMATION
                else if (request.userRequestedExactAction) Decision.ALLOW else Decision.REQUIRE_CONFIRMATION
            }
            ActionKind.FILL -> {
                if (!element.editable || type in setOf("checkbox", "radio", "submit", "button", "reset")) Decision.DENY
                else if (request.value == null) Decision.DENY
                else if (request.userRequestedExactAction) Decision.ALLOW else Decision.REQUIRE_CONFIRMATION
            }
            ActionKind.SELECT -> {
                if (element.tag.lowercase() != "select" || request.value == null) Decision.DENY
                else if (request.userRequestedExactAction) Decision.ALLOW else Decision.REQUIRE_CONFIRMATION
            }
            ActionKind.SUBMIT -> if (request.confirmationGranted) Decision.ALLOW else Decision.REQUIRE_CONFIRMATION
        }
    }

    /** Build a DOM snapshot script without exposing current form values or password contents. */
    fun snapshotScript(): String = """
        (() => {
          const visible = (e) => !!(e && (e.offsetWidth || e.offsetHeight || e.getClientRects().length));
          const labelOf = (e) => {
            const aria = e.getAttribute('aria-label');
            const labelled = e.labels ? Array.from(e.labels).map(x => x.innerText).join(' ') : '';
            return (aria || labelled || e.getAttribute('title') || e.getAttribute('placeholder') || '').trim().slice(0,180);
          };
          const nodes = Array.from(document.querySelectorAll(
            'a,button,input,select,textarea,form,summary,label,[role],[tabindex],[contenteditable="true"],[onclick],[aria-haspopup],[aria-controls]'
          )).filter(visible).slice(0,500);
          nodes.forEach((e,i) => e.setAttribute('data-orion-node', String(i)));
          return JSON.stringify({
            url: location.href,
            title: document.title.slice(0,180),
            text: (document.body?.innerText || '').slice(0,12000),
            elements: nodes.map((e,i) => ({
              nodeId: String(i), tag: e.tagName.toLowerCase(),
              role: e.getAttribute('role') || '',
              label: labelOf(e), text: (e.innerText || '').trim().slice(0,180),
              href: e.href || null, inputType: e.type || null,
              enabled: !e.disabled && e.getAttribute('aria-disabled') !== 'true',
              editable: e.isContentEditable || (['INPUT','TEXTAREA'].includes(e.tagName) && !e.readOnly),
              formId: e.form?.id || null,
              options: e.tagName === 'SELECT' ? Array.from(e.options).slice(0,50).map(o => ({
                value: o.value, label: (o.label || o.textContent || '').trim().slice(0,120),
                enabled: !o.disabled
              })) : []
            }))
          });
        })()
    """.trimIndent()

    /** Node ids are snapshot-local; never accept raw CSS selectors from model output. */
    fun actionScript(request: Request): String? {
        val nodeId = request.nodeId?.toIntOrNull()?.takeIf { it in 0..499 }
        if (request.kind !in setOf(ActionKind.SCROLL, ActionKind.INSPECT) && nodeId == null) return null
        val quotedValue = JSONObject.quote(request.value.orEmpty())
        val target = nodeId?.let { "document.querySelector('[data-orion-node=\"$it\"]')" } ?: "null"
        val expected = JSONObject.quote(request.expectedLabel.orEmpty())
        val matches = "(!($expected) || ((e.getAttribute('aria-label') || (e.labels ? Array.from(e.labels).map(x=>x.innerText).join(' ') : '') || e.getAttribute('title') || e.getAttribute('placeholder') || '').trim() === $expected) || ((e.innerText || '').trim() === $expected))"
        return when (request.kind) {
            ActionKind.CLICK -> "(() => { const e=$target; if(!e || e.disabled || !$matches) return false; e.click(); return true; })()"
            ActionKind.FILL -> "(() => { const e=$target; if(!e || !$matches || e.readOnly || ['password','file','hidden'].includes(e.type)) return false; e.focus(); if(e.isContentEditable){ e.textContent=$quotedValue; e.dispatchEvent(new InputEvent('input',{bubbles:true,inputType:'insertText',data:$quotedValue})); return true; } if(!('value' in e)) return false; const setter=Object.getOwnPropertyDescriptor(Object.getPrototypeOf(e),'value')?.set; if(setter) setter.call(e,$quotedValue); else e.value=$quotedValue; e.dispatchEvent(new Event('input',{bubbles:true})); e.dispatchEvent(new Event('change',{bubbles:true})); return true; })()"
            ActionKind.SELECT -> "(() => { const e=$target; if(!e || !$matches || e.tagName!=='SELECT' || !Array.from(e.options).some(o=>o.value===$quotedValue && !o.disabled)) return false; e.value=$quotedValue; e.dispatchEvent(new Event('change',{bubbles:true})); return true; })()"
            ActionKind.SUBMIT -> "(() => { const e=$target; if(!e || !$matches) return false; const f=e?.form || (e?.tagName==='FORM'?e:null); if(!f) return false; f.requestSubmit(); return true; })()"
            ActionKind.SCROLL -> "window.scrollBy({top:Math.max(-1200,Math.min(1200,Number($quotedValue)||600)),behavior:'smooth'}); true"
            ActionKind.INSPECT -> "true"
        }
    }

    private fun resolveUrl(base: String, candidate: String): String =
        runCatching { java.net.URI(base).resolve(candidate).toString() }
            .getOrDefault(candidate)

    fun isAllowedPageUrl(address: String): Boolean = runCatching {
        val uri = java.net.URI(address)
        uri.scheme.equals("https", true) &&
            (uri.port == -1 || uri.port == 443) &&
            uri.host?.lowercase() in setOf("pescaisurfcasting.company", "www.pescaisurfcasting.company") &&
            uri.userInfo == null
    }.getOrDefault(false)
}
