package com.orion.voicelab.data

/**
 * Guards native model teardown across voice, playback and standalone text inference.
 *
 * ConversationEngine.isBusy covers active calls, voice turns and playback. The LLM
 * generation flag additionally covers standalone chat, which can run without an
 * active ConversationEngine call.
 */
object ModelReleaseSafetyPolicy {
    fun canReleaseModels(
        engineBusy: Boolean,
        inferenceActive: Boolean
    ): Boolean = !engineBusy && !inferenceActive
}
