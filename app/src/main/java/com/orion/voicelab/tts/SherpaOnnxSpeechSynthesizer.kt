package com.orion.voicelab.tts

import android.os.SystemClock
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.orion.voicelab.data.VoiceProfile
import com.orion.voicelab.model.ModelManager
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

class SherpaOnnxSpeechSynthesizer(
    private val filesDir: File
) : LocalSpeechSynthesizer {

    companion object {
        private const val PCM_CALLBACK_CHUNK_SAMPLES = 4_096

        val SPANISH_VOICES = listOf(
            VoiceProfile(
                id = "sharvard_f",
                displayName = "Sharvard · Femenina",
                speakerId = 0,
                description = "Español de España · Voz incluida",
                modelDirectoryName = ModelManager.TTS_DIR_NAME,
                modelFileName = ModelManager.TTS_MODEL_FILE,
                isInstalled = true
            ),
            VoiceProfile(
                id = "sharvard_m",
                displayName = "Sharvard · Masculina",
                speakerId = 1,
                description = "Español de España · Voz incluida",
                modelDirectoryName = ModelManager.TTS_DIR_NAME,
                modelFileName = ModelManager.TTS_MODEL_FILE,
                isInstalled = true
            ),
            VoiceProfile(
                id = "rajoy_style",
                displayName = "Estilo Rajoy · voz genérica",
                speakerId = 1,
                description = "Voz masculina genérica con ritmo pausado; no reproduce ni clona la voz real de Mariano Rajoy.",
                modelDirectoryName = ModelManager.TTS_DIR_NAME,
                modelFileName = ModelManager.TTS_MODEL_FILE,
                isInstalled = true,
                speed = 0.88f
            ),
            VoiceProfile(
                id = "davefx_es",
                displayName = "DaveFX",
                speakerId = 0,
                description = "Español de España · Piper Medium",
                modelDirectoryName = "vits-piper-es_ES-davefx-medium",
                modelFileName = "es_ES-davefx-medium.onnx",
                downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-es_ES-davefx-medium.tar.bz2",
                isInstalled = false
            ),
            VoiceProfile(
                id = "miro_es",
                displayName = "Miro",
                speakerId = 0,
                description = "Español de España · Piper High",
                modelDirectoryName = "vits-piper-es_ES-miro-high",
                modelFileName = "es_ES-miro-high.onnx",
                downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-es_ES-miro-high.tar.bz2",
                isInstalled = false
            ),
            VoiceProfile(
                id = "carlfm_es",
                displayName = "CarlFM",
                speakerId = 0,
                description = "Español de España · Piper x_low",
                modelDirectoryName = "vits-piper-es_ES-carlfm-x_low",
                modelFileName = "es_ES-carlfm-x_low.onnx",
                downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-es_ES-carlfm-x_low.tar.bz2",
                isInstalled = false
            )
        )
    }

    override val engineDisplayName: String = "Piper VITS es_ES Sharvard (sherpa-onnx)"
    override val engineLicense: String = "MIT (sherpa-onnx / Piper) · Dataset CC-BY 3.0"

    private val ttsExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "OrionSherpaTts").apply { isDaemon = true }
    }
    private val ttsDispatcher = ttsExecutor.asCoroutineDispatcher()
    private val cancellationEpoch = AtomicLong(0L)
    private val destroyed = AtomicBoolean(false)

    @Volatile
    private var tts: OfflineTts? = null

    @Volatile
    private var currentVoice: VoiceProfile = SPANISH_VOICES.first()

    override fun availableVoices(): List<VoiceProfile> = SPANISH_VOICES.map { voice ->
        val installed = if (voice.downloadUrl == null) {
            ModelManager.isTtsInstalled(filesDir)
        } else {
            ModelManager.isTtsVoiceInstalled(filesDir, voice.modelDirectoryName, voice.modelFileName)
        }
        voice.copy(isInstalled = installed)
    }

    override fun selectedVoice(): VoiceProfile = currentVoice

    override fun selectVoice(voiceId: String) {
        val match = availableVoices().firstOrNull { it.id == voiceId && it.isInstalled }
        if (match != null && match.id != currentVoice.id) {
            val modelChanged = match.modelDirectoryName != currentVoice.modelDirectoryName
            currentVoice = match
            if (modelChanged) unload()
        }
    }

    override fun isModelInstalled(): Boolean = ModelManager.isTtsInstalled(filesDir)

    override fun isLoaded(): Boolean = tts != null

    override fun modelSizeMb(): Long = ModelManager.ttsSizeMb(filesDir)

    override suspend fun load(): Long {
        if (destroyed.get()) error("El motor TTS ya fue cerrado")
        return try {
            withContext(ttsDispatcher) {
                if (destroyed.get()) error("El motor TTS ya fue cerrado")
                if (tts != null) return@withContext 0L
                check(isModelInstalled()) {
                    "El modelo de voz TTS en español no está instalado."
                }
                val t0 = SystemClock.elapsedRealtime()
                val vitsConfig = OfflineTtsVitsModelConfig(
                    model = ModelManager.ttsVoiceModelFile(filesDir, currentVoice.modelDirectoryName, currentVoice.modelFileName).absolutePath,
                    tokens = File(ModelManager.ttsVoiceDirectory(filesDir, currentVoice.modelDirectoryName), "tokens.txt").absolutePath,
                    dataDir = File(ModelManager.ttsVoiceDirectory(filesDir, currentVoice.modelDirectoryName), "espeak-ng-data").absolutePath,
                    noiseScale = 0.667f,
                    noiseScaleW = 0.8f,
                    lengthScale = 1.0f
                )
                val modelConfig = OfflineTtsModelConfig(
                    vits = vitsConfig,
                    numThreads = 2,
                    debug = false,
                    provider = "cpu"
                )
                val config = OfflineTtsConfig(
                    model = modelConfig,
                    maxNumSentences = 1
                )
                val created = OfflineTts(config = config)
                if (destroyed.get()) {
                    try {
                        created.release()
                    } catch (_: Exception) {
                    }
                    error("Carga TTS cancelada al cerrar la sesión")
                }
                tts = created
                SystemClock.elapsedRealtime() - t0
            }
        } catch (_: RejectedExecutionException) {
            error("El motor TTS ya fue cerrado")
        }
    }

    override suspend fun synthesize(
        text: String,
        onChunk: (samples: FloatArray, sampleRate: Int) -> Boolean
    ): SynthesisResult {
        coroutineContext.ensureActive()
        if (destroyed.get()) error("El motor TTS ya fue cerrado")
        if (tts == null) load()
        val synthesisEpoch = cancellationEpoch.get()
        return try {
            withContext(ttsDispatcher) {
                coroutineContext.ensureActive()
                if (destroyed.get()) error("El motor TTS ya fue cerrado")
                if (cancellationEpoch.get() != synthesisEpoch) {
                    return@withContext SynthesisResult(0L, 0L)
                }
                val activeTts = tts ?: error("El motor TTS no está cargado")
                val cleanText = text.trim()
                if (cleanText.isEmpty()) return@withContext SynthesisResult(0L, 0L)

                val t0 = SystemClock.elapsedRealtime()
                val sr = activeTts.sampleRate()
                val speakerId = currentVoice.speakerId.coerceIn(0, maxOf(0, activeTts.numSpeakers() - 1))
                // Generate through sherpa's non-callback JNI entry point. The callback
                // variant re-enters Kotlin from native inference while the caller may
                // block in AudioTrack.write(); keeping playback outside JNI avoids that
                // cross-boundary audio path, which is unsafe on some Android vendor stacks.
                val generated = activeTts.generate(
                    text = cleanText,
                    sid = speakerId,
                    speed = currentVoice.speed.coerceIn(0.75f, 1.25f)
                )
                val generatedRate = generated.sampleRate.takeIf { it in 8_000..96_000 } ?: sr
                require(generatedRate in 8_000..96_000) { "El motor TTS devolvió una frecuencia de muestreo no válida." }
                require(generated.samples.isNotEmpty()) { "El motor TTS no generó muestras de audio." }

                var deliveredSamples = 0L
                var offset = 0
                while (offset < generated.samples.size) {
                    coroutineContext.ensureActive()
                    if (cancellationEpoch.get() != synthesisEpoch || destroyed.get()) break
                    val end = minOf(offset + PCM_CALLBACK_CHUNK_SAMPLES, generated.samples.size)
                    val chunk = generated.samples.copyOfRange(offset, end)
                    if (!onChunk(chunk, generatedRate)) break
                    deliveredSamples += end - offset
                    offset = end
                }
                val synthMs = SystemClock.elapsedRealtime() - t0
                val audioMs = if (generatedRate > 0) (deliveredSamples * 1000L) / generatedRate else 0L
                SynthesisResult(synthMs = synthMs, audioDurationMs = audioMs)
            }
        } catch (_: RejectedExecutionException) {
            error("El motor TTS ya fue cerrado")
        }
    }

    override fun cancel() {
        cancellationEpoch.incrementAndGet()
    }

    override fun unload() {
        cancellationEpoch.incrementAndGet()
        val toRelease = tts
        tts = null
        if (toRelease != null && !ttsExecutor.isShutdown) {
            try {
                ttsExecutor.execute {
                    try {
                        toRelease.release()
                    } catch (_: Exception) {
                    }
                }
            } catch (_: RejectedExecutionException) {
            }
        }
    }

    fun shutdown() {
        if (!destroyed.compareAndSet(false, true)) return
        unload()
        if (!ttsExecutor.isShutdown) {
            try {
                ttsExecutor.execute {
                    ttsExecutor.shutdown()
                }
            } catch (_: RejectedExecutionException) {
            }
        }
    }
}
