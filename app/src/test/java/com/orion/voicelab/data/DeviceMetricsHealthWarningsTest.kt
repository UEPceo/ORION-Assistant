package com.orion.voicelab.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceMetricsHealthWarningsTest {
    private fun snapshot(
        availRamMb: Long = 2_000,
        lowMemory: Boolean = false,
        batteryPercent: Int = 80,
        batteryTempC: Float = 30f,
        thermalStatus: String = "normal",
        freeStorageMb: Long = 2_000
    ) = DeviceMetrics.Snapshot(
        totalRamMb = 6_000,
        availRamMb = availRamMb,
        lowMemory = lowMemory,
        appPssMb = 500,
        batteryPercent = batteryPercent,
        batteryTempC = batteryTempC,
        thermalStatus = thermalStatus,
        freeStorageMb = freeStorageMb
    )

    @Test
    fun healthyDeviceHasNoWarnings() {
        assertTrue(DeviceMetrics.healthWarnings(snapshot()).isEmpty())
    }

    @Test
    fun memoryPressureAddsWarningEvenIfSystemFlagIsNotSet() {
        val warnings = DeviceMetrics.healthWarnings(snapshot(availRamMb = 650))
        assertEquals(1, warnings.size)
        assertTrue(warnings.single().contains("RAM baja"))
    }

    @Test
    fun lowMemoryFlagAndSevereThermalStatusProduceWarnings() {
        val warnings = DeviceMetrics.healthWarnings(snapshot(lowMemory = true, thermalStatus = "severo"))
        assertEquals(2, warnings.size)
        assertTrue(warnings.any { it.contains("RAM baja") })
        assertTrue(warnings.any { it.contains("Estado térmico") })
    }

    @Test
    fun batteryAndStorageWarningsUseThresholds() {
        val warnings = DeviceMetrics.healthWarnings(
            snapshot(batteryPercent = 10, batteryTempC = 46f, freeStorageMb = 400)
        )
        assertEquals(3, warnings.size)
        assertTrue(warnings.any { it.contains("Batería baja") })
        assertTrue(warnings.any { it.contains("Batería caliente") })
        assertTrue(warnings.any { it.contains("Almacenamiento bajo") })
    }

    @Test
    fun veryHotBatteryUsesMoreUrgentWarning() {
        val warnings = DeviceMetrics.healthWarnings(snapshot(batteryTempC = 51f))
        assertEquals(1, warnings.size)
        assertTrue(warnings.single().contains("muy elevada"))
    }

    @Test
    fun unknownBatteryTemperatureIsIgnored() {
        assertTrue(DeviceMetrics.healthWarnings(snapshot(batteryTempC = Float.NaN)).isEmpty())
    }
}
