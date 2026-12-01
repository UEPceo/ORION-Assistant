package com.orion.voicelab.conversation

import android.content.res.AssetManager
import android.os.SystemClock
import com.orion.voicelab.asr.SpeechRecognitionEngine
import com.orion.voicelab.asr.AsrRecognitionResult
import com.orion.voicelab.audio.AudioCaptureCapabilities
import com.orion.voicelab.audio.AudioOutputSink
import com.orion.voicelab.audio.AudioPlaybackEngine
import com.orion.voicelab.audio.AudioRoutingController
import com.orion.voicelab.audio.SileroVoiceActivityDetector
import com.orion.voicelab.audio.VoiceActivityDetector
import com.orion.voicelab.audio.VoiceInputController
import com.orion.voicelab.audio.VoiceInputEngine
import com.orion.voicelab.data.AudioHardwareStatus
import com.orion.voicelab.data.CallTelemetry
import com.orion.voicelab.data.ChatMessage
import com.orion.voicelab.data.ChatRole
import com.orion.voicelab.data.ConversationState
import com.orion.voicelab.data.allowsVoiceBargeIn
import com.orion.voicelab.data.ConversationTurn
import com.orion.voicelab.data.TurnContext
import com.orion.voicelab.data.TurnLatencyMetrics
import com.orion.voicelab.data.VoiceBargeInGate
import com.orion.voicelab.llm.LocalLanguageModel
import com.orion.voicelab.tts.LocalSpeechSynthesizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class ConversationEngine internal constructor(
    private val speechRecognizer: SpeechRecognitionEngine,
    private val languageModel: LocalLanguageModel,
    private val speechSynthesizer: LocalSpeechSynthesizer,
    private val playbackEngine: AudioOutputSink = AudioPlaybackEngine(),
    private val audioRoutingController: AudioRoutingController? = null,
    private val vadFactory: () -> VoiceActivityDetector,
    private val sampleRate: Int = SileroVoiceActivityDetector.SAMPLE_RATE,
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val workerDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val turnContextResolver: (suspend (userText: String, recentHistory: List<ChatMessage>) -> TurnContext)? = null,
    private val directTurnResponder: (suspend (userText: String) -> String?)? = null,
    private val responseVerifier: (suspend (userText: String, draft: String) -> String)? = null,
    inputFactory: (() -> VoiceInputController)? = null
) {
    constructor(
        assets: AssetManager,
        speechRecognizer: SpeechRecognitionEngine,
        languageModel: LocalLanguageModel,
        speechSynthesizer: LocalSpeechSynthesizer,
        audioRoutingController: AudioRoutingController? = null,
        playbackEngine: AudioOutputSink = AudioPlaybackEngine(),
        vadFactory: () -> VoiceActivityDetector = { SileroVoiceActivityDetector(assets) },
        sampleRate: Int = SileroVoiceActivityDetector.SAMPLE_RATE,
        turnContextResolver: (suspend (userText: String, recentHistory: List<ChatMessage>) -> TurnContext)? = null,
        directTurnResponder: (suspend (userText: String) -> String?)? = null,
        responseVerifier: (suspend (userText: String, draft: String) -> String)? = null
    ) : this(
        speechRecognizer = speechRecognizer,
        languageModel = languageModel,
        speechSynthesizer = speechSynthesizer,
        playbackEngine = playbackEngine,
        audioRoutingController = audioRoutingController,
        vadFactory = vadFactory,
        sampleRate = sampleRate,
        clockMs = { SystemClock.elapsedRealtime() },
        turnContextResolver = turnContextResolver,
        directTurnResponder = directTurnResponder,
        responseVerifier = responseVerifier
    )

    companion object {
        private const val MIN_SEGMENT_SAMPLES = 4_000 // 250 ms at 16 kHz
        private const val ECHO_COOLDOWN_MS = 240L
        private const val LLM_GENERATION_TIMEOUT_MS = 60_000L
        private const val TTS_TURN_TIMEOUT_MS = 45_000L
        private const val VERIFICATION_TIMEOUT_MS = 6_000L
        private const val ASSISTANT_PERSISTENCE_TIMEOUT_MS = 5_000L
    }

    interface Callbacks {
        fun onStateChanged(state: ConversationState, statusText: String)
        fun onSpeechDetectedChanged(detected: Boolean)
        fun onAudioLevel(level: Float)
        fun onPlaybackAudioLevel(level: Float) {}
        fun onTurnsUpdated(turns: List<ConversationTurn>)
        suspend fun onUserTurnCommitted(turn: ConversationTurn) {}
        suspend fun onAssistantTurnCommitted(turn: ConversationTurn) {}
        fun onStreamingText(text: String)
        fun onTelemetryUpdated(telemetry: CallTelemetry)
        fun onModelsInRamChanged(loaded: Boolean)
        fun onModelLoadStatesChanged(asrLoaded: Boolean, llmLoaded: Boolean, ttsLoaded: Boolean) {}
        fun onAudioHardwareChanged(status: AudioHardwareStatus) {}
        fun onErrorRecorded(message: String) {}
        /** Low-volume, per-turn diagnostics; implementations should persist without blocking audio callbacks. */
        fun onTurnDiagnostic(turnId: Long, stage: String, detail: String = "") {}
        /** Structured exception callback; implementations must persist it off the inference/audio thread. */
        fun onTurnFailure(turnId: Long, component: String, error: Throwable) {}
        fun onCallEnded()
    }

    private val scope = CoroutineScope(SupervisorJob() + workerDispatcher)
    // Serialize model startup and rollback so a cancelled start cannot release resources
    // underneath a newer call that is loading the same native engines.
    private val startupMutex = Mutex()
    private val inputEngine: VoiceInputController = inputFactory?.invoke() ?: VoiceInputEngine(
        sampleRate = sampleRate,
        windowSamples = SileroVoiceActivityDetector.VAD_WINDOW,
        useVoiceCommunicationSource = true
    )

    private val session = ConversationSession()
    private val sessionTransitionLock = Any()
    private val callActive = AtomicBoolean(false)
    private val callRequested = AtomicBoolean(false)
    private val turnInFlight = AtomicBoolean(false)
    private val callSessionEpoch = AtomicLong(0L)
    private val turnGeneration = AtomicLong(0L)
    private val _state = MutableStateFlow(ConversationState.IDLE)
    val state: StateFlow<ConversationState> = _state.asStateFlow()
    private val playbackWasActive = AtomicBoolean(false)
    private val playbackTurnId = AtomicLong(0L)

    @Volatile
    private var vad: VoiceActivityDetector? = null
    @Volatile
    private var activeTurnJob: Job? = null
    @Volatile
    private var startJob: Job? = null
    @Volatile
    private var callbacks: Callbacks? = null
    @Volatile
    private var telemetry = CallTelemetry()
    @Volatile
    private var audioHardware = AudioHardwareStatus(sampleRateHz = sampleRate)
    @Volatile
    private var echoSuppressUntilMs = 0L
    private val bargeInGate = VoiceBargeInGate()

    init {
        playbackEngine.setPlaybackStateListener { playing ->
            updateAudioHardware { it.copy(isPlaying = playing) }
            if (playbackWasActive.getAndSet(playing) != playing) {
                val stage = if (playing) "audio_playback_started" else "audio_playback_stopped"
                val diagnosticTurnId = playbackTurnId.get().takeIf { it > 0L } ?: turnGeneration.get()
                reportTurnDiagnostic(diagnosticTurnId, stage)
                if (!playing) playbackTurnId.set(0L)
            }
        }
        playbackEngine.setPlaybackLevelListener { level ->
            callbacks?.onPlaybackAudioLevel(level)
        }
    }

    fun attachCallbacks(listener: Callbacks?) {
        callbacks = listener
        listener?.let {
            notifyModelLoadStates()
            it.onAudioHardwareChanged(audioHardware)
        }
    }

    fun isCallActive(): Boolean = callActive.get() || callRequested.get()

    /** True while a turn is being processed or synthesized audio is still playing. */
    fun isBusy(): Boolean = isCallActive() || turnInFlight.get() || playbackEngine.isPlaying

    fun isMuted(): Boolean = inputEngine.isMuted

    fun setMuted(muted: Boolean) {
        inputEngine.setMuted(muted)
        updateAudioHardware { it.copy(isMuted = muted) }
        if (muted) {
            callbacks?.onSpeechDetectedChanged(false)
            callbacks?.onAudioLevel(0f)
        }
    }

    fun selectVoice(voiceId: String) {
        speechSynthesizer.selectVoice(voiceId)
    }

    fun updateSystemPrompt(prompt: String) {
        if (prompt.isNotBlank()) {
            session.systemPrompt = prompt
        }
    }

    fun restoreConversation(turns: List<ConversationTurn>, systemPrompt: String = session.systemPrompt) {
        if (systemPrompt.isNotBlank()) {
            session.systemPrompt = systemPrompt
        }
        session.loadTurns(turns)
        callbacks?.onTurnsUpdated(session.turnsSnapshot())
        callbacks?.onStreamingText("")
    }

    fun resetSession() {
        session.reset()
        callbacks?.onTurnsUpdated(emptyList())
        callbacks?.onStreamingText("")
    }

    fun startCall() {
        val sessionEpoch = synchronized(sessionTransitionLock) {
            if (callActive.get() || !callRequested.compareAndSet(false, true)) return
            callSessionEpoch.incrementAndGet()
        }
        updateState(
            ConversationState.PROCESSING,
            "Cargando ASR, LLM y voz TTS en memoria…"
        )

        startJob = scope.launch {
            startupMutex.withLock {
                var routingStarted = false
                try {
                    // Admit the largest native allocation first, before ASR/TTS consume RAM.
                    // The LLM memory policy reserves headroom for the remaining engines.
                    val llmLoadMs = languageModel.load()
                    notifyModelLoadStates()
                    if (!isSessionValid(sessionEpoch)) {
                        releaseLoadedModelsInternal()
                        return@launch
                    }

                    val asrLoadMs = speechRecognizer.load()
                    notifyModelLoadStates()
                    if (!isSessionValid(sessionEpoch)) {
                        releaseLoadedModelsInternal()
                        return@launch
                    }

                    val ttsLoadMs = speechSynthesizer.load()
                    notifyModelLoadStates()
                    if (!isSessionValid(sessionEpoch)) {
                        releaseLoadedModelsInternal()
                        return@launch
                    }

                    val activeVad = vad ?: vadFactory().also { vad = it }
                    activeVad.reset()

                    if (!isSessionValid(sessionEpoch)) {
                        releaseLoadedModelsInternal()
                        return@launch
                    }

                    telemetry = telemetry.copy(
                        asrLoadMs = if (asrLoadMs > 0) asrLoadMs else telemetry.asrLoadMs,
                        ttsLoadMs = if (ttsLoadMs > 0) ttsLoadMs else telemetry.ttsLoadMs,
                        llmLoadMs = if (llmLoadMs > 0) llmLoadMs else telemetry.llmLoadMs
                    )
                    callbacks?.onTelemetryUpdated(telemetry)
                    callbacks?.onModelsInRamChanged(true)

                    val initialRoute = audioRoutingController?.startCallRouting { route ->
                        updateAudioHardware { it.copy(audioOutputRoute = route) }
                    } ?: audioHardware.audioOutputRoute
                    routingStarted = audioRoutingController != null
                    updateAudioHardware { it.copy(audioOutputRoute = initialRoute) }

                    val promoted = synchronized(sessionTransitionLock) {
                        if (!isSessionValid(sessionEpoch)) {
                            false
                        } else {
                            echoSuppressUntilMs = 0L
                            bargeInGate.reset()
                            callActive.set(true)
                            true
                        }
                    }
                    if (!promoted) {
                        if (routingStarted && callSessionEpoch.get() == sessionEpoch) {
                            audioRoutingController?.stopCallRouting()
                        }
                        releaseLoadedModelsInternal()
                        return@launch
                    }

                    val started = inputEngine.start(object : VoiceInputEngine.Listener {
                        private var lastSpeechFlag = false

                        override fun onCaptureStarted(capabilities: AudioCaptureCapabilities) {
                            if (!isSessionValid(sessionEpoch) || !callActive.get()) {
                                inputEngine.stop()
                                return
                            }
                            reportTurnDiagnostic(turnGeneration.get(), "audio_capture_started", "sample_rate=${capabilities.sampleRateHz}")
                            updateAudioHardware {
                                it.copy(
                                    isCapturing = true,
                                    isMuted = inputEngine.isMuted,
                                    audioSourceName = capabilities.audioSourceName,
                                    sampleRateHz = capabilities.sampleRateHz,
                                    aecAvailable = capabilities.aecAvailable,
                                    aecActive = capabilities.aecActive,
                                    nsAvailable = capabilities.nsAvailable,
                                    nsActive = capabilities.nsActive
                                )
                            }
                            updateState(
                                ConversationState.LISTENING,
                                "En llamada · Escuchando en español…"
                            )
                        }

                        override fun onAudioFrame(samples: FloatArray, rmsNormalized: Float) {
                            if (!callActive.get() || callSessionEpoch.get() != sessionEpoch) return
                            callbacks?.onAudioLevel(rmsNormalized)

                            val now = clockMs()
                            if (now < echoSuppressUntilMs) {
                                return
                            }

                            val currentVad = vad ?: return
                            currentVad.acceptWaveform(samples)
                            val speechNow = currentVad.isSpeechDetected()

                            if (speechNow != lastSpeechFlag) {
                                lastSpeechFlag = speechNow
                                callbacks?.onSpeechDetectedChanged(speechNow)
                            }

                            val currentState = _state.value
                            when (currentState) {
                                ConversationState.SPEAKING, ConversationState.PROCESSING -> {
                                    // Interrupt on a short run of user energy while ORION is audible.
                                    // Silero remains responsible for segmenting the words for ASR.
                                    val accepted = bargeInGate.observe(
                                        rmsNormalized = rmsNormalized,
                                        eligible = currentState.allowsVoiceBargeIn(playbackEngine.isPlaying),
                                        muted = inputEngine.isMuted
                                    )
                                    if (accepted) {
                                        reportTurnDiagnostic(
                                            turnGeneration.get(),
                                            "voice_barge_in",
                                            "state=speaking;playback_active=true;gate_frames=6"
                                        )
                                        interruptInternal(fromVoiceBargeIn = true)
                                    } else if (!currentState.allowsVoiceBargeIn(playbackEngine.isPlaying)) {
                                        currentVad.drainSegments(MIN_SEGMENT_SAMPLES)
                                    }
                                }

                                ConversationState.LISTENING, ConversationState.INTERRUPTED -> {
                                    bargeInGate.reset()
                                    val segments = currentVad.drainSegments(MIN_SEGMENT_SAMPLES)
                                    if (segments.isNotEmpty()) {
                                        reportTurnDiagnostic(turnGeneration.get() + 1L, "vad_segment_ready", "segments=${segments.size};samples=${segments.last().size};state=${_state.value}")
                                    }
                                    if (segments.isNotEmpty() &&
                                        _state.value != ConversationState.PROCESSING &&
                                        !turnInFlight.get()
                                    ) {
                                        val segment = segments.last()
                                        val speechEndedMs = clockMs()
                                        startTurnPipeline(segment, speechEndedMs, sessionEpoch)
                                    }
                                }

                                ConversationState.IDLE, ConversationState.ERROR -> {
                                    currentVad.drainSegments(MIN_SEGMENT_SAMPLES)
                                }
                            }
                        }

                        override fun onError(message: String) {
                            if (callSessionEpoch.get() != sessionEpoch) return
                            callActive.set(false)
                            callRequested.set(false)
                            turnInFlight.set(false)
                            audioRoutingController?.stopCallRouting()
                            updateAudioHardware { it.copy(isCapturing = false, isPlaying = false) }
                            reportTurnDiagnostic(turnGeneration.get(), "audio_capture_failed")
                            callbacks?.onErrorRecorded("Error de audio: $message")
                            updateState(ConversationState.ERROR, "Error de audio: $message")
                            callbacks?.onCallEnded()
                        }

                        override fun onCaptureStopped() {
                            reportTurnDiagnostic(turnGeneration.get(), "audio_capture_stopped")
                            updateAudioHardware { it.copy(isCapturing = false) }
                            callbacks?.onSpeechDetectedChanged(false)
                            callbacks?.onAudioLevel(0f)
                        }
                    })

                    if (!started) {
                        reportTurnDiagnostic(turnGeneration.get(), "audio_capture_start_rejected")
                        val stillCurrent = synchronized(sessionTransitionLock) {
                            if (callSessionEpoch.get() == sessionEpoch) {
                                callActive.set(false)
                                callRequested.set(false)
                                true
                            } else {
                                false
                            }
                        }
                        if (routingStarted) audioRoutingController?.stopCallRouting()
                        // Capture rejection is a startup failure even if endCall() changed
                        // the session epoch while the input backend was initializing.
                        releaseLoadedModelsInternal()
                        if (stillCurrent) {
                            val msg = "No se pudo iniciar la captura de micrófono."
                            callbacks?.onErrorRecorded(msg)
                            updateState(ConversationState.ERROR, msg)
                            callbacks?.onCallEnded()
                        }
                    }
                } catch (e: CancellationException) {
                    val stillCurrent = synchronized(sessionTransitionLock) {
                        if (callSessionEpoch.get() == sessionEpoch) {
                            callActive.set(false)
                            callRequested.set(false)
                            true
                        } else {
                            false
                        }
                    }
                    if (stillCurrent && routingStarted) {
                        audioRoutingController?.stopCallRouting()
                    }
                    // A cancelled startup may already have allocated one or more native
                    // engines. The mutex prevents a replacement startup from racing this rollback.
                    releaseLoadedModelsInternal()
                    notifyModelLoadStates()
                    throw e
                } catch (e: Exception) {
                    val stillCurrent = synchronized(sessionTransitionLock) {
                        if (callSessionEpoch.get() == sessionEpoch) {
                            callActive.set(false)
                            callRequested.set(false)
                            turnInFlight.set(false)
                            true
                        } else {
                            false
                        }
                    }
                    if (stillCurrent) {
                        if (routingStarted) audioRoutingController?.stopCallRouting()
                    }
                    releaseLoadedModelsInternal()
                    notifyModelLoadStates()
                    val msg = "No se pudo iniciar la llamada: ${e.message ?: "error desconocido"}"
                    if (stillCurrent) {
                        callbacks?.onErrorRecorded(msg)
                        updateState(ConversationState.ERROR, msg)
                        callbacks?.onCallEnded()
                    }
                }
            }
        }
    }

    /** Sends typed text through the existing memory, reasoning, persistence and speech pipeline. */
    /**
     * Runs a text-only conversation turn without starting microphone capture, ASR,
     * audio routing or TTS. The same session, context resolver and persistence
     * callbacks are used so chat and call history remain continuous.
     */
    fun submitStandaloneChatTurn(text: String): Boolean {
        val clean = text.trim()
        if (clean.isBlank() || callActive.get() || callRequested.get() ||
            !turnInFlight.compareAndSet(false, true)
        ) return false
        val myGeneration = turnGeneration.incrementAndGet()
        updateState(ConversationState.PROCESSING, "ORION está pensando…")
        activeTurnJob?.cancel()
        activeTurnJob = scope.launch {
            try {
                startupMutex.withLock {
                    if (!languageModel.isLoaded()) languageModel.load()
                    notifyModelLoadStates()
                }
                if (turnGeneration.get() != myGeneration || callActive.get() || callRequested.get()) return@launch

                val userTurn = session.addUserMessage(clean, audioMs = 0L, decodeMs = 0L)
                callbacks?.onTurnsUpdated(session.turnsSnapshot())
                withTimeoutOrNull(ASSISTANT_PERSISTENCE_TIMEOUT_MS) {
                    callbacks?.onUserTurnCommitted(userTurn)
                }

                val directReply = directTurnResponder?.invoke(clean)?.trim()?.takeIf { it.isNotEmpty() }
                val contextStartedAtMs = clockMs()
                val resolved = if (directReply == null) {
                    turnContextResolver?.invoke(clean, session.historySnapshot())
                } else null
                reportTurnDiagnostic(
                    myGeneration,
                    "standalone_context_ready",
                    "elapsed_ms=${(clockMs() - contextStartedAtMs).coerceAtLeast(0L)}"
                )
                val streamed = StringBuilder()
                val generationTimedOut = AtomicBoolean(false)
                val generated = if (directReply != null) {
                    com.orion.voicelab.llm.LlmGenerationResult(
                        text = directReply, firstTokenMs = 0L, totalMs = 0L,
                        tokensGenerated = 0, cancelled = false
                    )
                } else {
                    val generationStartedAtMs = clockMs()
                    val generationFinishedLock = Any()
                    var generationFinished = false
                    val firstTokenReported = AtomicBoolean(false)
                    val currentUserText = (resolved?.recentHistory ?: session.historySnapshot())
                        .lastOrNull { it.role == ChatRole.USER }?.content.orEmpty()
                    val generationTimeoutMs = languageModel.generationTimeoutMs(currentUserText)
                        .coerceIn(LLM_GENERATION_TIMEOUT_MS, 90_000L)
                    // llama.cpp may be inside a blocking JNI call; a coroutine timeout alone
                    // cannot stop it. Keep an independent watchdog, matching the call pipeline.
                    val generationWatchdog = scope.launch {
                        delay(generationTimeoutMs)
                        val shouldCancel = synchronized(generationFinishedLock) {
                            if (generationFinished) false else {
                                generationTimedOut.set(true)
                                true
                            }
                        }
                        if (shouldCancel) {
                            reportTurnDiagnostic(myGeneration, "standalone_generation_timeout")
                            languageModel.cancelGeneration()
                        }
                    }
                    try {
                        languageModel.generateReply(
                            systemPrompt = resolved?.systemPrompt ?: session.systemPrompt,
                            history = resolved?.recentHistory ?: session.historySnapshot()
                        ) { token ->
                            if (turnGeneration.get() == myGeneration &&
                                !callActive.get() && !callRequested.get()
                            ) {
                                if (firstTokenReported.compareAndSet(false, true)) {
                                    reportTurnDiagnostic(
                                        myGeneration,
                                        "standalone_first_token",
                                        "elapsed_ms=${(clockMs() - generationStartedAtMs).coerceAtLeast(0L)}"
                                    )
                                }
                                streamed.append(token)
                                callbacks?.onStreamingText(streamed.toString())
                            }
                        }
                    } finally {
                        synchronized(generationFinishedLock) { generationFinished = true }
                        generationWatchdog.cancel()
                    }
                }
                if (turnGeneration.get() != myGeneration ||
                    (generated.cancelled && !generationTimedOut.get())
                ) return@launch

                val draft = generated.text.ifBlank { streamed.toString() }.trim()
                val reply = if (draft.isBlank() || directReply != null || responseVerifier == null) {
                    draft
                } else {
                    withTimeoutOrNull(VERIFICATION_TIMEOUT_MS) {
                        responseVerifier.invoke(clean, draft).trim().takeIf { it.isNotBlank() }
                    } ?: draft
                }
                if (reply.isNotBlank()) {
                    if (generationTimedOut.get()) {
                        callbacks?.onErrorRecorded("Chat: límite de generación alcanzado; se conserva la respuesta parcial disponible.")
                    }
                    callbacks?.onStreamingText(reply)
                    val latency = TurnLatencyMetrics(
                        asrMs = 0L,
                        llmFirstTokenMs = generated.firstTokenMs,
                        llmTotalMs = generated.totalMs,
                        llmTokensGenerated = generated.tokensGenerated,
                        llmTokensPerSec = generated.tokensPerSecond,
                        llmDecodeTokensPerSec = generated.decodeTokensPerSecond,
                        ttsSynthMs = 0L,
                        synthesizedAudioMs = 0L,
                        endToSpeechStartMs = generated.firstTokenMs,
                        responseDurationMs = generated.totalMs
                    )
                    val assistantTurn = session.addAssistantMessage(reply, latency)
                    callbacks?.onTurnsUpdated(session.turnsSnapshot())
                    withTimeoutOrNull(ASSISTANT_PERSISTENCE_TIMEOUT_MS) {
                        callbacks?.onAssistantTurnCommitted(assistantTurn)
                    }
                    telemetry = telemetry.withTurn(latency)
                    callbacks?.onTelemetryUpdated(telemetry)
                } else {
                    callbacks?.onErrorRecorded("ORION no ha generado una respuesta. Puedes intentarlo de nuevo.")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (error is VirtualMachineError || error is ThreadDeath) throw error
                callbacks?.onErrorRecorded("Chat: ${error.message ?: error.javaClass.simpleName}")
            } finally {
                turnInFlight.set(false)
                if (!callActive.get() && !callRequested.get()) {
                    callbacks?.onStreamingText("")
                    updateState(ConversationState.IDLE, "Chat independiente · Modelos locales")
                }
            }
        }
        return true
    }

    fun submitTextTurn(text: String): Boolean {
        val clean = text.trim()
        if (clean.isBlank() || !callActive.get()) return false
        if (_state.value != ConversationState.LISTENING && _state.value != ConversationState.INTERRUPTED) return false
        startTurnPipeline(
            samples = FloatArray(0),
            speechEndedMs = clockMs(),
            sessionEpoch = callSessionEpoch.get(),
            presetText = clean
        )
        return turnInFlight.get()
    }

    fun interruptSpeaking() {
        if (!callActive.get()) return
        interruptInternal(fromVoiceBargeIn = false)
    }

    private fun interruptInternal(fromVoiceBargeIn: Boolean) {
        val currentState = _state.value
        if (currentState != ConversationState.SPEAKING && currentState != ConversationState.PROCESSING) {
            return
        }
        reportTurnDiagnostic(
            turnGeneration.get(),
            "interrupt_requested",
            "interrupt_source=" + if (fromVoiceBargeIn) "voice" else "manual"
        )
        turnGeneration.incrementAndGet()
        turnInFlight.set(false)
        activeTurnJob?.cancel()
        activeTurnJob = null

        playbackEngine.stopImmediately()
        speechSynthesizer.cancel()
        languageModel.cancelGeneration()

        updateState(ConversationState.INTERRUPTED, "Interrumpido · Escuchando tu voz…")
        callbacks?.onStreamingText("")
        bargeInGate.reset()
        if (!fromVoiceBargeIn) {
            vad?.reset()
        }
        if (callActive.get()) {
            updateState(ConversationState.LISTENING, "En llamada · Escuchando en español…")
        }
    }

    private fun cleanTextForSpeech(text: String): String =
        text.replace(Regex("(?is)\\n?Fuentes:.*$"), "")
            .replace(Regex("\\[\\d{1,2}]"), "")
            .replace(Regex("https?://\\S+"), "")
            .replace(Regex("[#*_~`]+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun startTurnPipeline(
        samples: FloatArray,
        speechEndedMs: Long,
        sessionEpoch: Long,
        presetText: String? = null
    ) {
        if (!turnInFlight.compareAndSet(false, true)) return
        val myGeneration = turnGeneration.incrementAndGet()
        reportTurnDiagnostic(myGeneration, "turn_started", "samples=${samples.size};sample_rate=$sampleRate")
        activeTurnJob?.cancel()
        updateState(ConversationState.PROCESSING, if (presetText == null) "Transcribiendo tu voz…" else "Procesando tu mensaje…")

        activeTurnJob = scope.launch {
            try {
                val asrResult = if (presetText != null) {
                    AsrRecognitionResult(text = presetText, audioMs = 0L, decodeMs = 0L)
                } else {
                    reportTurnDiagnostic(myGeneration, "asr_started", "samples=${samples.size}")
                    try {
                        speechRecognizer.transcribe(samples, sampleRate)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        reportTurnDiagnostic(myGeneration, "asr_failed", "error_type=${error.javaClass.simpleName.take(60)}")
                        throw error
                    }
                }
                reportTurnDiagnostic(
                    myGeneration,
                    if (presetText == null) "asr_completed" else "text_turn_ready",
                    "characters=${asrResult.text.length};audio_ms=${asrResult.audioMs};decode_ms=${asrResult.decodeMs}"
                )
                if (!callActive.get() ||
                    callSessionEpoch.get() != sessionEpoch ||
                    turnGeneration.get() != myGeneration
                ) {
                    return@launch
                }

                val userText = asrResult.text.trim()
                if (userText.isBlank() || userText.none { it.isLetterOrDigit() }) {
                    reportTurnDiagnostic(myGeneration, "asr_empty_ignored", "characters=0")
                    updateState(ConversationState.LISTENING, "En llamada · Escuchando en español…")
                    return@launch
                }

                reportTurnDiagnostic(myGeneration, "user_turn_commit_started", "characters=${userText.length}")
                val userTurn = session.addUserMessage(
                    text = userText,
                    audioMs = asrResult.audioMs,
                    decodeMs = asrResult.decodeMs
                )
                callbacks?.onTurnsUpdated(session.turnsSnapshot())
                // Conversation persistence and memory extraction are auxiliary: a slow
                // Room write must not prevent ORION from starting the LLM response.
                try {
                    val persisted = withTimeoutOrNull(ASSISTANT_PERSISTENCE_TIMEOUT_MS) {
                        callbacks?.onUserTurnCommitted(userTurn)
                        true
                    } ?: false
                    if (!persisted) {
                        reportTurnDiagnostic(
                            myGeneration,
                            "user_turn_persistence_timeout",
                            "timeout_ms=$ASSISTANT_PERSISTENCE_TIMEOUT_MS;turn_id=${userTurn.id}"
                        )
                        callbacks?.onErrorRecorded(
                            "Persistencia: guardar tu mensaje superó 5 s; ORION continúa con la respuesta."
                        )
                    } else {
                        reportTurnDiagnostic(myGeneration, "user_turn_commit_completed", "turn_id=${userTurn.id}")
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    reportTurnDiagnostic(
                        myGeneration,
                        "user_turn_persistence_failed",
                        "error_type=${error.javaClass.simpleName.take(60)}"
                    )
                    callbacks?.onErrorRecorded(
                        "Persistencia: no se pudo guardar tu mensaje; ORION continúa con la respuesta."
                    )
                }
                updateState(ConversationState.PROCESSING, "ORION está pensando…")
                reportTurnDiagnostic(myGeneration, "llm_started", "history_messages=${session.historySnapshot().size}")
                reportTurnDiagnostic(myGeneration, "llm_pipeline_started")

                val sentenceChannel = Channel<String>(Channel.UNLIMITED)
                val chunker = SpeechSentenceChunker()
                val streamedDisplay = StringBuilder()

                var firstAudioStartMs = -1L
                var firstAudioClockMs = -1L
                var totalTtsMs = 0L
                var totalSynthAudioMs = 0L

                val playbackFailureReported = AtomicBoolean(false)
                val ttsConsumer = async(ioDispatcher) {
                    var sessionBegun = false
                    var pcmChunksWritten = 0
                    for (sentence in sentenceChannel) {
                        reportTurnDiagnostic(myGeneration, "tts_sentence_started", "characters=${sentence.length}")
                        reportTurnDiagnostic(myGeneration, "tts_synthesis_started")
                        if (!callActive.get() ||
                            callSessionEpoch.get() != sessionEpoch ||
                            turnGeneration.get() != myGeneration ||
                            playbackFailureReported.get()
                        ) {
                            break
                        }
                        val synthResult = try {
                            speechSynthesizer.synthesize(sentence) { pcmChunk, sr ->
                                if (!callActive.get() ||
                                    callSessionEpoch.get() != sessionEpoch ||
                                    turnGeneration.get() != myGeneration ||
                                    playbackFailureReported.get()
                                ) {
                                    false
                                } else {
                                    try {
                                        if (!sessionBegun) {
                                            playbackTurnId.set(myGeneration)
                                            playbackEngine.beginSession(sr)
                                            sessionBegun = true
                                            reportTurnDiagnostic(myGeneration, "tts_audio_session_started", "sample_rate=$sr")
                                        }
                                        val wrote = playbackEngine.writeSamples(pcmChunk, sr)
                                        if (wrote) pcmChunksWritten++
                                        if (wrote && firstAudioStartMs < 0L) {
                                            reportTurnDiagnostic(myGeneration, "tts_first_pcm_written", "sample_rate=$sr;chunks=$pcmChunksWritten")
                                            val now = clockMs()
                                            firstAudioClockMs = now
                                            firstAudioStartMs = now - speechEndedMs
                                            updateState(ConversationState.SPEAKING, "ORION está hablando…")
                                        } else if (!wrote &&
                                            callActive.get() &&
                                            callSessionEpoch.get() == sessionEpoch &&
                                            turnGeneration.get() == myGeneration &&
                                            playbackFailureReported.compareAndSet(false, true)
                                        ) {
                                            reportTurnDiagnostic(myGeneration, "tts_pcm_write_rejected", "sample_rate=$sr")
                                            callbacks?.onErrorRecorded(
                                                "Voz TTS: AudioTrack rechazó la salida PCM. La respuesta escrita se conserva."
                                            )
                                        }
                                        wrote
                                    } catch (error: Exception) {
                                        if (callActive.get() &&
                                            callSessionEpoch.get() == sessionEpoch &&
                                            turnGeneration.get() == myGeneration &&
                                            playbackFailureReported.compareAndSet(false, true)
                                        ) {
                                            reportTurnDiagnostic(myGeneration, "tts_playback_write_failed", "error_type=${error.javaClass.simpleName.take(60)}")
                                            callbacks?.onTurnFailure(myGeneration, "tts_playback", error)
                                            callbacks?.onErrorRecorded(
                                                "Voz TTS: No se pudo iniciar/reproducir audio: ${error.message ?: error.javaClass.simpleName}. La respuesta escrita se conserva."
                                            )
                                        }
                                        false
                                    }
                                }
                            }
                        } catch (error: Exception) {
                            if (callActive.get() &&
                                callSessionEpoch.get() == sessionEpoch &&
                                turnGeneration.get() == myGeneration &&
                                playbackFailureReported.compareAndSet(false, true)
                            ) {
                                reportTurnDiagnostic(myGeneration, "tts_synthesis_failed", "error_type=${error.javaClass.simpleName.take(60)}")
                                callbacks?.onTurnFailure(myGeneration, "tts_synthesis", error)
                                callbacks?.onErrorRecorded(
                                    "Voz TTS: Falló la síntesis: ${error.message ?: error.javaClass.simpleName}. La respuesta escrita se conserva."
                                )
                            }
                            // Do not let a native TTS failure cancel the whole turn pipeline.
                            break
                        }
                        totalTtsMs += synthResult.synthMs
                        totalSynthAudioMs += synthResult.audioDurationMs
                        reportTurnDiagnostic(myGeneration, "tts_sentence_completed", "synth_ms=${synthResult.synthMs};audio_ms=${synthResult.audioDurationMs};pcm_chunks=$pcmChunksWritten")
                        if (pcmChunksWritten == 0 && !playbackFailureReported.get()) {
                            playbackFailureReported.set(true)
                            callbacks?.onErrorRecorded("Voz TTS: el sintetizador terminó sin entregar muestras PCM reproducibles.")
                            reportTurnDiagnostic(myGeneration, "tts_no_pcm_output", "synth_ms=${synthResult.synthMs};audio_ms=${synthResult.audioDurationMs}")
                            break
                        }
                    }
                    if (callActive.get() &&
                        callSessionEpoch.get() == sessionEpoch &&
                        turnGeneration.get() == myGeneration
                    ) {
                        if (playbackFailureReported.get()) {
                            playbackEngine.stopImmediately()
                        } else if (sessionBegun) {
                            playbackEngine.finishSessionGracefully()
                            reportTurnDiagnostic(myGeneration, "tts_playback_finish_requested", "pcm_chunks=$pcmChunksWritten")
                        } else {
                            reportTurnDiagnostic(myGeneration, "tts_no_playback_session")
                        }
                    }
                }

                var shouldVerifyDraft = false
                var liveTtsStreaming = false
                val generationTimedOut = AtomicBoolean(false)
                val llmResult = try {
                    val directReply = directTurnResponder?.invoke(userText)?.trim()?.takeIf { it.isNotEmpty() }
                    if (directReply != null) {
                        shouldVerifyDraft = false
                    } else {
                        shouldVerifyDraft = AnswerVerificationPolicy.shouldVerify(userText)
                        liveTtsStreaming = !shouldVerifyDraft
                    }
                    if (directReply != null) {
                        com.orion.voicelab.llm.LlmGenerationResult(
                            text = directReply,
                            firstTokenMs = 0L,
                            totalMs = 0L,
                            tokensGenerated = 0,
                            cancelled = false
                        )
                    } else {
                        reportTurnDiagnostic(myGeneration, "llm_context_started")
                        val contextStartedAtMs = clockMs()
                        val resolvedContext = try {
                            turnContextResolver?.invoke(userText, session.historySnapshot()).also {
                                reportTurnDiagnostic(myGeneration, "llm_context_completed", "elapsed_ms=${(clockMs() - contextStartedAtMs).coerceAtLeast(0L)}")
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            reportTurnDiagnostic(myGeneration, "llm_context_failed", "error_type=${error.javaClass.simpleName.take(60)}")
                            throw error
                        }
                        reportTurnDiagnostic(myGeneration, "llm_generation_started")
                        val generationStartedAtMs = clockMs()
                        val currentUserText = (resolvedContext?.recentHistory ?: session.historySnapshot())
                            .lastOrNull { it.role == ChatRole.USER }?.content.orEmpty()
                        val generationTimeoutMs = languageModel.generationTimeoutMs(currentUserText)
                            .coerceIn(LLM_GENERATION_TIMEOUT_MS, 90_000L)
                        val firstTokenDiagnosticReported = AtomicBoolean(false)
                        var lastUiStreamLength = 0
                        // llama.cpp enters a blocking JNI completion call. A coroutine timeout
                        // alone cannot interrupt that native call, so stop it from an independent
                        // watchdog and preserve the tokens already streamed to the transcript.
                        val generationFinishedLock = Any()
                        var generationFinished = false
                        val generationWatchdog = scope.launch {
                            delay(generationTimeoutMs)
                            val shouldStop = synchronized(generationFinishedLock) {
                                if (generationFinished) false else {
                                    generationTimedOut.set(true)
                                    true
                                }
                            }
                            if (shouldStop) {
                                reportTurnDiagnostic(
                                    myGeneration,
                                    "llm_generation_timeout",
                                    "timeout_ms=$generationTimeoutMs;characters=${streamedDisplay.length}"
                                )
                                callbacks?.onErrorRecorded(
                                    "LLM: La generación superó ${generationTimeoutMs / 1000} segundos. Se conservará y entregará el texto parcial disponible."
                                )
                                languageModel.cancelGeneration()
                            }
                        }
                        val generated = try {
                            languageModel.generateReply(
                                systemPrompt = resolvedContext?.systemPrompt ?: session.systemPrompt,
                                history = resolvedContext?.recentHistory ?: session.historySnapshot()
                            ) { token ->
                                if (!callActive.get() ||
                                    callSessionEpoch.get() != sessionEpoch ||
                                    turnGeneration.get() != myGeneration
                                ) {
                                    return@generateReply
                                }
                                if (firstTokenDiagnosticReported.compareAndSet(false, true)) {
                                    reportTurnDiagnostic(
                                        myGeneration,
                                        "llm_first_token",
                                        "elapsed_ms=" + (clockMs() - generationStartedAtMs).coerceAtLeast(0L)
                                    )
                                }
                                streamedDisplay.append(token)
                                // Refresh the visible transcript during decoding rather than
                                // waiting for a complete speech clause to be emitted.
                                if (streamedDisplay.length - lastUiStreamLength >= 8 ||
                                    token.contains('\n') ||
                                    lastUiStreamLength == 0
                                ) {
                                    callbacks?.onStreamingText(streamedDisplay.toString())
                                    lastUiStreamLength = streamedDisplay.length
                                }
                                if (liveTtsStreaming) {
                                    chunker.appendToken(token).forEach { chunk ->
                                        val spokenChunk = cleanTextForSpeech(chunk)
                                        if (spokenChunk.isNotBlank()) {
                                            sentenceChannel.trySend(spokenChunk)
                                        }
                                    }
                                }
                            }
                        } finally {
                            synchronized(generationFinishedLock) {
                                generationFinished = true
                            }
                            generationWatchdog.cancel()
                        }
                        if (liveTtsStreaming && (!generated.cancelled || generationTimedOut.get())) {
                            chunker.flush()?.let { tail ->
                                val spokenTail = cleanTextForSpeech(tail)
                                if (spokenTail.isNotBlank()) {
                                    sentenceChannel.trySend(spokenTail)
                                    callbacks?.onStreamingText(streamedDisplay.toString())
                                }
                            }
                        }
                        reportTurnDiagnostic(myGeneration, "llm_generation_completed", "elapsed_ms=${(clockMs() - generationStartedAtMs).coerceAtLeast(0L)};first_token_ms=${generated.firstTokenMs};tokens=${generated.tokensGenerated};characters=${generated.text.length}")
                        generated
                    }
                } catch (error: Exception) {
                    sentenceChannel.close()
                    if (!ttsConsumer.isCompleted) ttsConsumer.cancel()
                    throw error
                }

                if (!callActive.get() ||
                    callSessionEpoch.get() != sessionEpoch ||
                    turnGeneration.get() != myGeneration ||
                    (llmResult.cancelled && !generationTimedOut.get())
                ) {
                    reportTurnDiagnostic(
                        myGeneration,
                        "llm_generation_cancelled",
                        "cancelled=" + llmResult.cancelled +
                            ";call_active=" + callActive.get() +
                            ";session_valid=" + (callSessionEpoch.get() == sessionEpoch) +
                            ";generation_current=" + (turnGeneration.get() == myGeneration)
                    )
                    sentenceChannel.close()
                    ttsConsumer.cancel()
                    return@launch
                }

                reportTurnDiagnostic(myGeneration, "llm_completed", "characters=${llmResult.text.length};cancelled=${llmResult.cancelled};tokens=${llmResult.tokensGenerated}")
                val streamedFallback = llmResult.text.isBlank() && streamedDisplay.isNotBlank()
                val draftReply = llmResult.text.ifBlank { streamedDisplay.toString().trim() }
                if (streamedFallback) reportTurnDiagnostic(myGeneration, "llm_stream_fallback_used", "characters=${draftReply.length}")
                if (draftReply.isBlank()) reportTurnDiagnostic(myGeneration, "llm_output_empty", "tokens=${llmResult.tokensGenerated}")
                val verifiedReply = when {
                    draftReply.isBlank() -> ""
                    !shouldVerifyDraft -> draftReply
                    responseVerifier == null -> draftReply
                    else -> {
                        // La verificación es auxiliar: nunca debe dejar el turno sin respuesta.
                        reportTurnDiagnostic(myGeneration, "answer_verification_started")
                        val verificationStartedAtMs = clockMs()
                        val verification = try {
                            withTimeoutOrNull(VERIFICATION_TIMEOUT_MS) {
                                responseVerifier.invoke(userText, draftReply).trim().takeIf { it.isNotBlank() }
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            reportTurnDiagnostic(myGeneration, "answer_verification_failed", "error_type=${error.javaClass.simpleName.take(60)}")
                            null
                        }
                        if (verification == null) {
                            reportTurnDiagnostic(myGeneration, "answer_verification_fallback", "elapsed_ms=${(clockMs() - verificationStartedAtMs).coerceAtLeast(0L)}")
                            callbacks?.onErrorRecorded(
                                "Verificación: no completada o fallida; se entrega el borrador para evitar bloquear la conversación."
                            )
                            draftReply
                        } else {
                            reportTurnDiagnostic(myGeneration, "answer_verification_completed", "elapsed_ms=${(clockMs() - verificationStartedAtMs).coerceAtLeast(0L)}")
                            verification
                        }
                    }
                }
                if (verifiedReply.isNotBlank()) {
                    reportTurnDiagnostic(myGeneration, "assistant_text_ready", "characters=${verifiedReply.length}")
                    callbacks?.onStreamingText(verifiedReply)
                    // Keep source markers and the bibliography visible in the transcript,
                    // but do not make the speech synthesizer read citation numbers or URLs.
                    val spokenReply = cleanTextForSpeech(verifiedReply)
                    if (spokenReply.isNotBlank() && !liveTtsStreaming) {
                        val sent = sentenceChannel.trySend(spokenReply).isSuccess
                        reportTurnDiagnostic(myGeneration, if (sent) "tts_text_enqueued" else "tts_text_enqueue_failed", "characters=${spokenReply.length}")
                    } else if (spokenReply.isBlank()) {
                        reportTurnDiagnostic(myGeneration, "tts_text_empty_after_cleanup")
                    } else {
                        reportTurnDiagnostic(myGeneration, "tts_live_stream_used", "characters=${spokenReply.length}")
                    }
                }
                sentenceChannel.close()

                if (!callActive.get() ||
                    callSessionEpoch.get() != sessionEpoch ||
                    turnGeneration.get() != myGeneration ||
                    llmResult.cancelled
                ) {
                    ttsConsumer.cancel()
                    return@launch
                }

                // Commit the verified text before waiting for native TTS/audio playback.
                // A broken AudioTrack or synthesizer must never erase the model's answer.
                val replyText = verifiedReply
                if (replyText.isNotBlank()) {
                    reportTurnDiagnostic(myGeneration, "assistant_commit_started", "characters=${replyText.length}")
                    val initialLatency = TurnLatencyMetrics(
                        asrMs = asrResult.decodeMs,
                        llmFirstTokenMs = llmResult.firstTokenMs,
                        llmTotalMs = llmResult.totalMs,
                        llmTokensGenerated = llmResult.tokensGenerated,
                        llmTokensPerSec = llmResult.tokensPerSecond,
                        llmDecodeTokensPerSec = llmResult.decodeTokensPerSecond,
                        ttsSynthMs = 0L,
                        synthesizedAudioMs = 0L,
                        endToSpeechStartMs = (clockMs() - speechEndedMs).coerceAtLeast(0L),
                        responseDurationMs = 0L
                    )
                    val assistantTurn = session.addAssistantMessage(replyText, initialLatency)
                    callbacks?.onTurnsUpdated(session.turnsSnapshot())
                    // La persistencia es auxiliar; no debe impedir la respuesta hablada.
                    try {
                        val persisted = withTimeoutOrNull(ASSISTANT_PERSISTENCE_TIMEOUT_MS) {
                            callbacks?.onAssistantTurnCommitted(assistantTurn)
                            true
                        } ?: false
                        if (!persisted) {
                            reportTurnDiagnostic(myGeneration, "assistant_persistence_timeout", "timeout_ms=$ASSISTANT_PERSISTENCE_TIMEOUT_MS")
                            callbacks?.onErrorRecorded(
                                "Persistencia: guardar respuesta superó 5 s; se conserva visible en la sesión."
                            )
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        reportTurnDiagnostic(myGeneration, "assistant_persistence_failed", "error_type=${error.javaClass.simpleName.take(60)}")
                        callbacks?.onErrorRecorded(
                            "Persistencia: fallo al guardar; respuesta conservada en sesión."
                        )
                    }
                    reportTurnDiagnostic(myGeneration, "assistant_commit_completed", "turn_id=${assistantTurn.id}")
                } else {
                    reportTurnDiagnostic(myGeneration, "assistant_reply_empty", "llm_text_empty=true")
                }

                val ttsCompleted = withTimeoutOrNull(TTS_TURN_TIMEOUT_MS) {
                    ttsConsumer.await()
                    true
                } ?: false
                // If playback never entered the active state, do not let a failed or
                // empty audio session retain this turn's correlation ID for later callbacks.
                if (!playbackWasActive.get()) playbackTurnId.compareAndSet(myGeneration, 0L)
                val ttsPipelineStage = when {
                    !ttsCompleted -> "tts_pipeline_timeout"
                    playbackFailureReported.get() -> "tts_pipeline_degraded"
                    else -> "tts_pipeline_completed"
                }
                reportTurnDiagnostic(
                    myGeneration,
                    ttsPipelineStage,
                    "completed=$ttsCompleted;playback_failed=${playbackFailureReported.get()};tts_ms=$totalTtsMs;audio_ms=$totalSynthAudioMs"
                )
                if (!ttsCompleted) {
                    ttsConsumer.cancel()
                    playbackEngine.stopImmediately()
                    if (callActive.get() &&
                        callSessionEpoch.get() == sessionEpoch &&
                        turnGeneration.get() == myGeneration &&
                        playbackFailureReported.compareAndSet(false, true)
                    ) {
                        callbacks?.onErrorRecorded(
                            "Voz TTS: La síntesis o reproducción superó 45 segundos. La respuesta escrita se conserva; ORION volverá a escuchar."
                        )
                    }
                }

                if (!callActive.get() ||
                    callSessionEpoch.get() != sessionEpoch ||
                    turnGeneration.get() != myGeneration
                ) {
                    return@launch
                }

                if (replyText.isNotBlank()) {
                    val now = clockMs()
                    val endToSpeech = if (firstAudioStartMs >= 0L) firstAudioStartMs else now - speechEndedMs
                    val responseDurationMs = if (firstAudioClockMs >= 0L) {
                        (now - firstAudioClockMs).coerceAtLeast(0L)
                    } else {
                        totalSynthAudioMs
                    }
                    val turnMetrics = TurnLatencyMetrics(
                        asrMs = asrResult.decodeMs,
                        llmFirstTokenMs = llmResult.firstTokenMs,
                        llmTotalMs = llmResult.totalMs,
                        llmTokensGenerated = llmResult.tokensGenerated,
                        llmTokensPerSec = llmResult.tokensPerSecond,
                        llmDecodeTokensPerSec = llmResult.decodeTokensPerSecond,
                        ttsSynthMs = totalTtsMs,
                        synthesizedAudioMs = totalSynthAudioMs,
                        endToSpeechStartMs = endToSpeech,
                        responseDurationMs = responseDurationMs
                    )
                    telemetry = telemetry.withTurn(turnMetrics)
                    callbacks?.onTelemetryUpdated(telemetry)
                }

                callbacks?.onStreamingText("")
                echoSuppressUntilMs = clockMs() + ECHO_COOLDOWN_MS
                vad?.reset()
                delay(ECHO_COOLDOWN_MS)
                if (callActive.get() &&
                    callSessionEpoch.get() == sessionEpoch &&
                    turnGeneration.get() == myGeneration
                ) {
                    updateState(ConversationState.LISTENING, "En llamada · Escuchando en español…")
                    reportTurnDiagnostic(myGeneration, "listening_resumed", "call_active=true")
                }
            } catch (e: CancellationException) {
                reportTurnDiagnostic(myGeneration, "turn_cancelled", "call_active=${callActive.get()};session_valid=${callSessionEpoch.get() == sessionEpoch};generation_current=${turnGeneration.get() == myGeneration}")
                throw e
            } catch (e: Throwable) {
                // Preserve process-level handling for VM exhaustion/death; capture other
                // runtime Errors (including native linkage failures) at the turn boundary.
                if (e is VirtualMachineError || e is ThreadDeath) throw e
                if (callActive.get() &&
                    callSessionEpoch.get() == sessionEpoch &&
                    turnGeneration.get() == myGeneration
                ) {
                    callbacks?.onStreamingText("")
                    val errorType = e.javaClass.simpleName.take(60).ifBlank { "RuntimeFailure" }
                    val msg = "Error en turno de conversación ($errorType)"
                    reportTurnDiagnostic(myGeneration, "turn_failed", "error_type=$errorType")
                    callbacks?.onTurnFailure(myGeneration, "conversation", e)
                    callbacks?.onErrorRecorded(msg)
                    updateState(ConversationState.ERROR, msg)
                    delay(1200L)
                    if (callActive.get() && callSessionEpoch.get() == sessionEpoch) {
                        vad?.reset()
                        updateState(ConversationState.LISTENING, "En llamada · Escuchando en español…")
                    }
                }
            } finally {
                if (turnGeneration.get() == myGeneration) {
                    turnInFlight.set(false)
                }
            }
        }
    }

    fun endCall(unloadModels: Boolean = false) {
        synchronized(sessionTransitionLock) {
            callSessionEpoch.incrementAndGet()
            callRequested.set(false)
            callActive.set(false)
            turnGeneration.incrementAndGet()
            turnInFlight.set(false)
        }
        startJob?.cancel()
        startJob = null
        activeTurnJob?.cancel()
        activeTurnJob = null

        inputEngine.stop()
        playbackEngine.stopImmediately()
        speechSynthesizer.cancel()
        languageModel.cancelGeneration()
        audioRoutingController?.stopCallRouting()
        vad?.reset()

        if (unloadModels) {
            releaseLoadedModels()
        }

        updateAudioHardware {
            it.copy(
                isCapturing = false,
                isPlaying = false,
                audioOutputRoute = audioRoutingController?.currentRouteLabel() ?: "Altavoz"
            )
        }
        callbacks?.onStreamingText("")
        callbacks?.onSpeechDetectedChanged(false)
        callbacks?.onAudioLevel(0f)
        updateState(ConversationState.IDLE, "Llamada finalizada. Modelos listos offline.")
        callbacks?.onCallEnded()
    }

    fun releaseLoadedModels() {
        // This method is also called from background and memory-pressure callbacks.
        // Never tear down the shared native LLM while chat/voice generation or playback
        // is active. Call termination uses releaseLoadedModelsInternal after its own
        // cancellation and lifecycle checks.
        if (isBusy() || languageModel.isGenerating) return

        if (startupMutex.tryLock()) {
            try {
                if (!callRequested.get() && !isBusy() && !languageModel.isGenerating) {
                    releaseLoadedModelsInternal()
                }
            } finally {
                startupMutex.unlock()
            }
        } else {
            // Defer RAM release until startup rollback completes. A newer call or chat
            // generation may start while this job waits, so re-check before unloading.
            scope.launch {
                startupMutex.withLock {
                    if (!callRequested.get() && !isBusy() && !languageModel.isGenerating) {
                        releaseLoadedModelsInternal()
                    }
                }
            }
        }
    }

    private fun releaseLoadedModelsInternal() {
        vad?.release()
        vad = null
        speechRecognizer.release()
        speechSynthesizer.unload()
        languageModel.unload()
        playbackEngine.release()
        notifyModelLoadStates()
        callbacks?.onModelsInRamChanged(false)
    }

    fun shutdown() {
        endCall(unloadModels = true)
        scope.cancel()
    }

    private fun isSessionValid(sessionEpoch: Long): Boolean =
        callRequested.get() && callSessionEpoch.get() == sessionEpoch

    private fun notifyModelLoadStates() {
        val asr = speechRecognizer.isLoaded()
        val llm = languageModel.isLoaded()
        val tts = speechSynthesizer.isLoaded()
        callbacks?.onModelLoadStatesChanged(asrLoaded = asr, llmLoaded = llm, ttsLoaded = tts)
        callbacks?.onModelsInRamChanged(asr || llm || tts)
    }

    private fun reportTurnDiagnostic(turnId: Long, stage: String, detail: String = "") {
        // Only numeric/boolean allowlisted metadata is persisted; never include transcript text.
        val safeDetail = detail.replace(Regex("[^A-Za-z0-9_=;.-]"), "_").take(200)
        callbacks?.onTurnDiagnostic(turnId, stage, safeDetail)
    }

    private fun updateAudioHardware(transform: (AudioHardwareStatus) -> AudioHardwareStatus) {
        val updated = transform(audioHardware)
        audioHardware = updated
        callbacks?.onAudioHardwareChanged(updated)
    }

    private fun updateState(newState: ConversationState, message: String) {
        _state.value = newState
        callbacks?.onStateChanged(newState, message)
    }
}
