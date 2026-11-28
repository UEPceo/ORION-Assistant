package com.orion.voicelab

import android.app.Application
import android.util.Log
import androidx.work.Configuration

/**
 * Installs diagnostics before any Activity or native voice component is initialized.
 */
class OrionApplication : Application(), Configuration.Provider {
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setMinimumLoggingLevel(Log.INFO)
            .build()

    override fun onCreate() {
        super.onCreate()
        OrionCrashDiagnostics.install(this)
        OrionCrashDiagnostics.recordHistoricalProcessExits(this)
        com.orion.voicelab.knowledge.KnowledgePackUpdateScheduler.schedule(this)
        com.orion.voicelab.knowledge.NeuralEmbeddingAutoInstallScheduler.schedule(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        OrionCrashDiagnostics.recordMemoryPressure(this, level)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        OrionCrashDiagnostics.recordLowMemory(this)
    }
}
