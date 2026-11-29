package com.orion.voicelab.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InferenceBackendProbeTest {
    @Test fun hardwareSupportIsNotReportedAsAnEnabledBackend() {
        val report = InferenceBackendProbe.report(
            InferenceBackendSnapshot(
                socManufacturer = "Samsung Exynos",
                socModel = "Test device",
                vulkanFeatureVersion = 1,
                nativeLibraries = setOf("libllama.so", "libggml-cpu.so"),
                systemOpenClLibraryFound = false,
                liteRtLmClassPresent = false
            )
        )
        assertEquals("llama.cpp CPU (n_gpu_layers=0)", report.activeBackend)
        assertEquals(InferenceBackendState.ACTIVE, report.capabilities.first().state)
        val vulkan = report.capabilities.first { it.name == "llama.cpp Vulkan" }
        assertEquals(InferenceBackendState.BACKEND_MISSING, vulkan.state)
        assertTrue(vulkan.hardwareDetected == true)
        assertFalse(vulkan.runtimePackaged)
        assertEquals(InferenceBackendState.RUNTIME_MISSING, report.capabilities.first { it.name == "LiteRT-LM" }.state)
    }

    @Test fun bundledBackendAndMatchingHardwareAreOnlyMarkedUnverifiedUntilBenchmarked() {
        val report = InferenceBackendProbe.report(
            InferenceBackendSnapshot(
                socManufacturer = "Qualcomm qcom",
                socModel = "Snapdragon",
                vulkanFeatureVersion = 1,
                nativeLibraries = setOf(
                    "libllama.so",
                    "libggml-vulkan.so",
                    "libggml-opencl.so",
                    "libQnnHtp.so"
                ),
                systemOpenClLibraryFound = true,
                liteRtLmClassPresent = true
            )
        )
        assertEquals(InferenceBackendState.UNVERIFIED, report.capabilities.first { it.name == "llama.cpp Vulkan" }.state)
        assertEquals(InferenceBackendState.UNVERIFIED, report.capabilities.first { it.name == "llama.cpp OpenCL" }.state)
        assertEquals(InferenceBackendState.UNVERIFIED, report.capabilities.first { it.name == "LiteRT-LM" }.state)
        assertEquals(InferenceBackendState.UNVERIFIED, report.capabilities.first { it.name == "Hexagon / Qualcomm HTP" }.state)
        assertTrue(report.asText().contains("n_gpu_layers=0"))
        assertTrue(report.asText().contains("libggml-vulkan.so"))
    }

    @Test fun absentBackendLibrariesAreNotAssumedPresentFromSocBrand() {
        val report = InferenceBackendProbe.report(
            InferenceBackendSnapshot(
                socManufacturer = "Qualcomm",
                socModel = "Snapdragon 8",
                vulkanFeatureVersion = null,
                nativeLibraries = emptySet(),
                systemOpenClLibraryFound = false,
                liteRtLmClassPresent = false
            )
        )
        val htp = report.capabilities.first { it.name == "Hexagon / Qualcomm HTP" }
        assertEquals(InferenceBackendState.BACKEND_MISSING, htp.state)
        assertTrue(htp.hardwareDetected == true)
        assertFalse(htp.runtimePackaged)
    }
}
