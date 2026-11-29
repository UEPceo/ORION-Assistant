package com.orion.voicelab

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.orion.voicelab.connectors.AndroidKeystoreConnectorCredentialStore
import com.orion.voicelab.connectors.SocialBrokerApiClient
import com.orion.voicelab.connectors.SocialBrokerConnectionEvents
import com.orion.voicelab.tasks.AndroidTaskReminderScheduler
import com.orion.voicelab.ui.OrionVoiceLabScreen
import com.orion.voicelab.ui.VoiceLabViewModel
import com.orion.voicelab.ui.theme.OrionTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * ORION 0.7.1 — Personal Assistant & Task Management
 * Núcleo conversacional offline en español (Silero VAD + Moonshine Base ES + llama.cpp Qwen2.5 + Piper TTS)
 * con memoria persistente (Room), agenda de Co-workers, telefonía real y gestión local de tareas y recordatorios.
 */
class MainActivity : ComponentActivity() {

    private val viewModel: VoiceLabViewModel by viewModels()
    private var requestedInitialTab by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedInitialTab = intent?.getStringExtra(AndroidTaskReminderScheduler.EXTRA_OPEN_TAB)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            OrionTheme {
                OrionVoiceLabScreen(
                    viewModel = viewModel,
                    initialTabName = requestedInitialTab
                )
            }
        }
        handleSocialBrokerCallback(intent?.data)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        OrionCrashDiagnostics.recordMemoryPressure(applicationContext, level)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        OrionCrashDiagnostics.recordLowMemory(applicationContext)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleSocialBrokerCallback(intent.data)
        val tab = intent.getStringExtra(AndroidTaskReminderScheduler.EXTRA_OPEN_TAB)
        if (!tab.isNullOrBlank()) {
            requestedInitialTab = tab
        }
    }

    private fun handleSocialBrokerCallback(uri: Uri?) {
        if (uri?.path != "/social/connected") return
        lifecycleScope.launch {
            try {
                val store = AndroidKeystoreConnectorCredentialStore(applicationContext)
                val account = SocialBrokerApiClient(store).consumeAppLink(uri)
                SocialBrokerConnectionEvents.notifyChanged(account.provider)
                Toast.makeText(
                    this@MainActivity,
                    "${account.provider.name}: cuenta conectada correctamente.",
                    Toast.LENGTH_LONG
                ).show()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Toast.makeText(
                    this@MainActivity,
                    error.message ?: "No se pudo completar la conexión social.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            viewModel.onAppBackgrounded()
        }
    }
}
