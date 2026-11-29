package com.orion.voicelab.llm

import android.content.Context
import android.os.Build
import java.io.File

enum class InferenceBackendState { ACTIVE, BACKEND_MISSING, HARDWARE_MISSING, RUNTIME_MISSING, UNVERIFIED }

data class InferenceBackendCapability(
    val name: String,
    val state: InferenceBackendState,
    val hardwareDetected: Boolean?,
    val runtimePackaged: Boolean,
    val detail: String
)

data class InferenceBackendSnapshot(
    val socManufacturer: String,
    val socModel: String,
    val vulkanFeatureVersion: Int?,
    val nativeLibraries: Set<String>,
    val systemOpenClLibraryFound: Boolean,
    val liteRtLmClassPresent: Boolean
)

data class InferenceBackendReport(
    val activeBackend: String,
    val capabilities: List<InferenceBackendCapability>,
    val nativeLibraries: List<String>
) {
    fun asText(): String = buildString {
        appendLine("Motor de inferencia activo: $activeBackend")
        capabilities.forEach { capability ->
            appendLine(
                "${capability.name}: ${capability.state} · hardware=${capability.hardwareDetected ?: "no verificado"} · " +
                    "runtime=${capability.runtimePackaged} · ${capability.detail}"
            )
        }
        appendLine("Bibliotecas nativas de la app: ${nativeLibraries.ifEmpty { listOf("ninguna identificada") }.joinToString()}")
    }
}

/**
 * Reports actual packaged/runtime support separately from device hardware.
 * This intentionally does not load native backends or perform inference as a side effect.
 */
object InferenceBackendProbe {
    fun inspect(context: Context): InferenceBackendReport {
        val appNativeDir = File(context.applicationInfo.nativeLibraryDir)
        val nativeLibraries = appNativeDir.listFiles()
            .orEmpty()
            .filter { it.isFile && it.name.endsWith(".so") }
            .map { it.name }
            .toSet()
        val vulkanVersion = context.packageManager.systemAvailableFeatures
            .firstOrNull { it.name == "android.hardware.vulkan.version" }
            ?.version
        val openClSystemLibrary = listOf(
            "/vendor/lib64/libOpenCL.so",
            "/system/lib64/libOpenCL.so",
            "/vendor/lib/libOpenCL.so",
            "/system/lib/libOpenCL.so"
        ).any { File(it).isFile }
        val liteRtLmPresent = runCatching {
            Class.forName("com.google.ai.edge.litertlm.Engine", false, context.classLoader)
        }.isSuccess
        return report(
            InferenceBackendSnapshot(
                socManufacturer = (Build.MANUFACTURER + " " + Build.HARDWARE).trim(),
                socModel = Build.MODEL.orEmpty(),
                vulkanFeatureVersion = vulkanVersion,
                nativeLibraries = nativeLibraries,
                systemOpenClLibraryFound = openClSystemLibrary,
                liteRtLmClassPresent = liteRtLmPresent
            )
        )
    }

    internal fun report(snapshot: InferenceBackendSnapshot): InferenceBackendReport {
        val libs = snapshot.nativeLibraries.map { it.lowercase() }.toSet()
        val hasVulkanBackend = libs.any { "ggml-vulkan" in it || "llama-vulkan" in it }
        val hasOpenClBackend = libs.any { "ggml-opencl" in it || "llama-opencl" in it }
        val hasQnnRuntime = libs.any { it.startsWith("libqnnhtp") || it.startsWith("libqnnsystem") }
        val hasLiteRtLm = snapshot.liteRtLmClassPresent
        val hasVulkanHardware = snapshot.vulkanFeatureVersion != null && snapshot.vulkanFeatureVersion > 0
        val hasOpenClHardware = snapshot.systemOpenClLibraryFound
        val hasQualcommSoc = snapshot.socManufacturer.contains("qualcomm", ignoreCase = true) ||
            snapshot.socManufacturer.contains("qcom", ignoreCase = true) ||
            snapshot.socModel.contains("snapdragon", ignoreCase = true)
        val capabilities = listOf(
            InferenceBackendCapability(
                name = "llama.cpp CPU",
                state = InferenceBackendState.ACTIVE,
                hardwareDetected = true,
                runtimePackaged = libs.any { "llama" in it || "ggml" in it },
                detail = "ORION está configurado con n_gpu_layers=0; se usa CPU."
            ),
            InferenceBackendCapability(
                name = "llama.cpp Vulkan",
                state = when {
                    hasVulkanBackend && hasVulkanHardware -> InferenceBackendState.UNVERIFIED
                    hasVulkanBackend -> InferenceBackendState.HARDWARE_MISSING
                    hasVulkanHardware -> InferenceBackendState.BACKEND_MISSING
                    else -> InferenceBackendState.HARDWARE_MISSING
                },
                hardwareDetected = hasVulkanHardware,
                runtimePackaged = hasVulkanBackend,
                detail = if (hasVulkanHardware && !hasVulkanBackend) {
                    "Vulkan disponible en el dispositivo, pero ORION no empaqueta un backend llama.cpp Vulkan."
                } else "La detección no ejecuta una prueba de inferencia."
            ),
            InferenceBackendCapability(
                name = "llama.cpp OpenCL",
                state = when {
                    hasOpenClBackend && hasOpenClHardware -> InferenceBackendState.UNVERIFIED
                    hasOpenClBackend -> InferenceBackendState.HARDWARE_MISSING
                    hasOpenClHardware -> InferenceBackendState.BACKEND_MISSING
                    else -> InferenceBackendState.HARDWARE_MISSING
                },
                hardwareDetected = hasOpenClHardware,
                runtimePackaged = hasOpenClBackend,
                detail = "La presencia de libOpenCL no garantiza compatibilidad del driver ni aceleración efectiva."
            ),
            InferenceBackendCapability(
                name = "LiteRT-LM",
                state = if (hasLiteRtLm) InferenceBackendState.UNVERIFIED else InferenceBackendState.RUNTIME_MISSING,
                hardwareDetected = null,
                runtimePackaged = hasLiteRtLm,
                detail = "Necesita runtime y modelos .litertlm; no se prueba carga ni generación."
            ),
            InferenceBackendCapability(
                name = "Hexagon / Qualcomm HTP",
                state = when {
                    hasQnnRuntime && hasQualcommSoc -> InferenceBackendState.UNVERIFIED
                    hasQnnRuntime -> InferenceBackendState.HARDWARE_MISSING
                    hasQualcommSoc -> InferenceBackendState.BACKEND_MISSING
                    else -> InferenceBackendState.HARDWARE_MISSING
                },
                hardwareDetected = hasQualcommSoc,
                runtimePackaged = hasQnnRuntime,
                detail = if (hasQualcommSoc && !hasQnnRuntime) {
                    "SoC Qualcomm detectado, pero no se empaqueta runtime QNN/HTP."
                } else "Requiere modelo, runtime y arquitectura Hexagon compatibles."
            )
        )
        return InferenceBackendReport(
            activeBackend = "llama.cpp CPU (n_gpu_layers=0)",
            capabilities = capabilities,
            nativeLibraries = snapshot.nativeLibraries.sorted()
        )
    }
}
