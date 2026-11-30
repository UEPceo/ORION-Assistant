package com.orion.voicelab.connectors

/** Product catalog; implemented flags reflect registered provider capabilities. */
object ConnectorCatalog {
    val planned: List<ConnectorDescriptor> = listOf(
        ConnectorDescriptor(
            id = ConnectorId.GMAIL,
            displayName = "Gmail",
            description = "Buscar correos y leer mensajes autorizados en modo solo lectura.",
            capabilities = setOf(
                ConnectorCapability.SEARCH,
                ConnectorCapability.READ
            ),
            isImplemented = true
        ),
        ConnectorDescriptor(
            id = ConnectorId.GITHUB,
            displayName = "GitHub",
            description = "Inspeccionar repositorios, crear ramas, aplicar cambios de código y abrir pull requests con confirmación.",
            capabilities = setOf(
                ConnectorCapability.SEARCH,
                ConnectorCapability.READ,
                ConnectorCapability.CREATE,
                ConnectorCapability.UPDATE
            ),
            isImplemented = true
        ),
        ConnectorDescriptor(
            id = ConnectorId.ANDROID_NOTES,
            displayName = "Notas del móvil",
            description = "Enviar notas a Google Keep mediante Android Sharesheet; importar notas compartidas a ORION sigue pendiente.",
            capabilities = setOf(ConnectorCapability.CREATE),
            isImplemented = true
        ),
        ConnectorDescriptor(
            id = ConnectorId.ANDROID_CALENDAR,
            displayName = "Calendario",
            description = "Consultar próximos eventos con permiso explícito y preparar eventos para revisión y guardado en la app de calendario.",
            capabilities = setOf(ConnectorCapability.READ, ConnectorCapability.CREATE),
            isImplemented = true
        ),
        ConnectorDescriptor(
            id = ConnectorId.GOOGLE_MAPS,
            displayName = "Google Maps",
            description = "Buscar lugares y abrir navegación mediante intents de Android.",
            capabilities = setOf(ConnectorCapability.SEARCH, ConnectorCapability.READ),
            isImplemented = true
        ),
        ConnectorDescriptor(
            id = ConnectorId.PESCAIA,
            displayName = "PescaIA Surfcasting",
            description = "Consultar contenido público de PescaIA sobre playas y metodología; las páginas dinámicas y la cuenta privada requieren API específica.",
            capabilities = setOf(ConnectorCapability.SEARCH, ConnectorCapability.READ),
            isImplemented = true
        ),
        ConnectorDescriptor(
            id = ConnectorId.INSTAGRAM,
            displayName = "Instagram",
            description = "Conexión OAuth oficial y publicación en cuentas profesionales; requiere permisos de Meta y backend seguro.",
            capabilities = emptySet(),
            isImplemented = false
        ),
        ConnectorDescriptor(
            id = ConnectorId.TIKTOK,
            displayName = "TikTok",
            description = "Conexión OAuth oficial y publicación mediante Content Posting API; requiere aprobación de TikTok.",
            capabilities = emptySet(),
            isImplemented = false
        ),
        ConnectorDescriptor(
            id = ConnectorId.YOUTUBE,
            displayName = "YouTube",
            description = "Conexión OAuth de Google y subida de vídeos al canal autorizado mediante YouTube Data API.",
            capabilities = emptySet(),
            isImplemented = false
        ),
        ConnectorDescriptor(
            id = ConnectorId.FACEBOOK,
            displayName = "Facebook",
            description = "Conexión OAuth de Meta y publicación en páginas administradas; no se presupone publicación en perfiles personales.",
            capabilities = emptySet(),
            isImplemented = false
        )
    )

    /**
     * Reconciles provider-backed catalog entries with the live registry so a planned
     * descriptor cannot claim capabilities that the registered adapter does not expose.
     * Android Notes and Android Calendar are app-native flows, not registry adapters.
     */
    fun synchronizedWith(registry: ConnectorRegistry): List<ConnectorDescriptor> {
        val plannedIds = planned.map { it.id }.toSet()
        val synchronizedPlanned = planned.map { catalogEntry ->
            val registered = registry.get(catalogEntry.id)?.descriptor
            when {
                registered != null -> catalogEntry.copy(
                    displayName = registered.displayName,
                    description = registered.description,
                    capabilities = if (registered.isImplemented) registered.capabilities else emptySet(),
                    isImplemented = registered.isImplemented,
                    operations = if (registered.isImplemented) registered.operations else emptySet()
                )
                catalogEntry.id == ConnectorId.ANDROID_NOTES ||
                    catalogEntry.id == ConnectorId.ANDROID_CALENDAR -> catalogEntry
                else -> catalogEntry.copy(isImplemented = false, capabilities = emptySet(), operations = emptySet())
            }
        }
        val registeredNotCatalogued = registry.all()
            .map { it.descriptor }
            .filter { it.id !in plannedIds }
        return synchronizedPlanned + registeredNotCatalogued
    }
}
