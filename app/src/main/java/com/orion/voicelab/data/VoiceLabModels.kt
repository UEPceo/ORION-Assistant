package com.orion.voicelab.data

import java.util.Locale

data class AsrStats(
    val count: Int = 0,
    val audioMs: Long = 0L,
    val decodeMs: Long = 0L,
    val maxDecodeMs: Long = 0L
) {
    /** Factor de tiempo real: < 1 significa que decodifica más rápido que el audio. */
    val rtf: Double get() = if (audioMs > 0) decodeMs.toDouble() / audioMs else 0.0
    val avgDecodeMs: Long get() = if (count > 0) decodeMs / count else 0L

    fun withSample(audio: Long, decode: Long): AsrStats = copy(
        count = count + 1,
        audioMs = audioMs + audio,
        decodeMs = decodeMs + decode,
        maxDecodeMs = maxOf(maxDecodeMs, decode)
    )

    fun summaryLine(): String = if (count == 0) {
        "Frases reconocidas: 0"
    } else {
        String.format(
            Locale.getDefault(),
            "Frases: %d · decodif. media %d ms · máx %d ms · RTF %.2f",
            count, avgDecodeMs, maxDecodeMs, rtf
        )
    }
}

data class TranscriptEntry(
    val id: Long,
    val text: String,
    val audioMs: Long,
    val decodeMs: Long
)

enum class ListeningState {
    IDLE,
    LOADING_MODELS,
    LISTENING,
    VOICE_DETECTED,
    STOPPING
}

sealed interface ModelInstallState {
    data object NotInstalled : ModelInstallState
    data class Downloading(val progressPercent: Int) : ModelInstallState
    data object Extracting : ModelInstallState
    data class Installed(val sizeMb: Long) : ModelInstallState
    data class Error(val message: String) : ModelInstallState
}

data class VoiceLabUiState(
    val modelState: ModelInstallState = ModelInstallState.NotInstalled,
    val listeningState: ListeningState = ListeningState.IDLE,
    val statusMessage: String = "",
    val metricsSnapshot: DeviceMetrics.Snapshot? = null,
    val modelSizeMb: Long = 0L,
    val modelLoadMs: Long = -1L,
    val asrStats: AsrStats = AsrStats(),
    val transcripts: List<TranscriptEntry> = emptyList(),
    val peakPssMb: Long = 0L,
    val minAvailMb: Long = Long.MAX_VALUE,
    val startSnapshot: DeviceMetrics.Snapshot? = null,
    val endSnapshot: DeviceMetrics.Snapshot? = null,
    val sessionStartMs: Long = 0L,
    val sessionEndMs: Long = 0L,
    val isBusy: Boolean = false,
    // Voice Lab 0.4 conversational state
    val llmModelState: ComponentModelState = ComponentModelState.NotInstalled,
    val ttsModelState: ComponentModelState = ComponentModelState.NotInstalled,
    val conversationState: ConversationState = ConversationState.IDLE,
    val callStatusMessage: String = "",
    val isCallActive: Boolean = false,
    val isMuted: Boolean = false,
    val isSpeakerEnabled: Boolean = false,
    val isSpeechDetected: Boolean = false,
    val callDurationSeconds: Long = 0L,
    val conversationTurns: List<ConversationTurn> = emptyList(),
    val streamingAssistantText: String = "",
    val isStandaloneChatGenerating: Boolean = false,
    val standaloneChatStatus: String = "",
    val availableVoices: List<VoiceProfile> = emptyList(),
    val selectedVoiceId: String = "sharvard_f",
    val voiceDownloadingId: String? = null,
    val voiceDownloadProgressPercent: Int = 0,
    val voiceDownloadStatus: String? = null,
    val voiceDownloadError: String? = null,
    val callTelemetry: CallTelemetry = CallTelemetry(),
    val areLoadedModelsInRam: Boolean = false,
    val asrLoaded: Boolean = false,
    val llmLoaded: Boolean = false,
    val ttsLoaded: Boolean = false,
    val audioHardwareStatus: AudioHardwareStatus = AudioHardwareStatus(),
    val recentErrors: List<String> = emptyList(),
    // Voice Lab 0.5 persistent conversations, memory and identity
    val conversations: List<ConversationSummary> = emptyList(),
    val activeConversationId: Long = 0L,
    val activeConversationTitle: String = "Nueva conversación",
    val memories: List<MemoryItem> = emptyList(),
    val pendingMemorySuggestions: List<MemorySuggestion> = emptyList(),
    val assistantIdentity: AssistantIdentity = AssistantIdentity(),
    // Agenda / Co-workers & auto-download
    val contacts: List<ContactProfile> = emptyList(),
    val selectedContactId: Long = ContactProfile.PRIMARY_CONTACT_ID,
    val isInCallScreen: Boolean = false,
    val isAutoDownloadingInitialModels: Boolean = false,
    val autoDownloadError: String? = null,
    // Voice Lab 0.6 Android Telephony integration
    val hasCallPhonePermission: Boolean = false,
    val hasPhoneStatePermission: Boolean = false,
    val isTelephonySupported: Boolean = true,
    val phoneSearchQuery: String = "",
    val phoneContactMatches: List<PhoneContactEntry> = emptyList(),
    val favoritePhoneContacts: List<PhoneContactEntry> = emptyList(),
    val phoneCallRecords: List<PhoneCallRecord> = emptyList(),
    val pendingCallRequest: PendingCallRequest? = null,
    val systemTelephonyState: SystemTelephonyState = SystemTelephonyState.IDLE,
    val phoneStatusMessage: String = "",
    // Voice Lab 0.7 Personal Assistant & Tasks
    val tasks: List<TaskItem> = emptyList(),
    val selectedTaskFilter: TaskFilter = TaskFilter.TODAY,
    val taskSearchQuery: String = "",
    val hasNotificationsPermission: Boolean = true,
    val pendingTaskPrompt: PendingTaskPrompt? = null,
    val taskStatusMessage: String = ""
) {
    val isModelReady: Boolean
        get() = modelState is ModelInstallState.Installed

    val isDownloading: Boolean
        get() = modelState is ModelInstallState.Downloading || modelState is ModelInstallState.Extracting

    val isRunning: Boolean
        get() = listeningState == ListeningState.LISTENING ||
            listeningState == ListeningState.VOICE_DETECTED

    val areAllConversationalModelsReady: Boolean
        get() = isModelReady &&
            llmModelState is ComponentModelState.Installed &&
            ttsModelState is ComponentModelState.Installed

    val primaryContact: ContactProfile
        get() = ContactProfile.primaryFromIdentity(assistantIdentity, selectedVoiceId)

    val activeContact: ContactProfile
        get() = if (selectedContactId == ContactProfile.PRIMARY_CONTACT_ID) {
            primaryContact
        } else {
            contacts.firstOrNull { it.id == selectedContactId } ?: primaryContact
        }
}
