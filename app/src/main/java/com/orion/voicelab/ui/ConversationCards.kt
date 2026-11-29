package com.orion.voicelab.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.orion.voicelab.data.ChatRole
import com.orion.voicelab.data.ConversationTurn
import com.orion.voicelab.brain.ResponseFeedbackStore
import com.orion.voicelab.brain.ResponseFeedbackReason
import java.util.Locale

@Composable
internal fun OrionConversationTurnCard(
    turn: ConversationTurn,
    assistantName: String = "ORION"
) {
    val isUser = turn.role == ChatRole.USER
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("call_turn_${turn.id}"),
        shape = MaterialTheme.shapes.medium,
        color = if (isUser) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (isUser) MaterialTheme.colorScheme.outline
            else MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
        )
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = if (isUser) "TÚ" else assistantName.uppercase(Locale.getDefault()),
                style = MaterialTheme.typography.labelSmall,
                color = if (isUser) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
            )
            Text(text = turn.text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            if (isUser && turn.audioMs > 0) {
                Text(
                    text = String.format(Locale.getDefault(), "audio %.1f s · ASR %d ms", turn.audioMs / 1000.0, turn.decodeMs),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if (!isUser && turn.latency != null) {
                val lat = turn.latency
                Text(
                    text = "voz→respuesta ${lat.endToSpeechStartMs} ms · LLM ${lat.llmTotalMs} ms · TTS ${lat.ttsSynthMs} ms",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
            if (!isUser) {
                val context = LocalContext.current
                var feedback by remember(turn.id) {
                    mutableStateOf(ResponseFeedbackStore.feedbackFor(context, turn.id.toString()))
                }
                var feedbackReason by remember(turn.id) {
                    mutableStateOf(ResponseFeedbackStore.reasonFor(context, turn.id.toString()))
                }
                var showFeedbackReasonDialog by remember(turn.id) { mutableStateOf(false) }
                if (showFeedbackReasonDialog) {
                    AlertDialog(
                        onDismissRequest = { showFeedbackReasonDialog = false },
                        title = { Text("¿Qué debería mejorar?") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                ResponseFeedbackReason.entries.forEach { reason ->
                                    TextButton(
                                        onClick = {
                                            ResponseFeedbackStore.record(
                                                context,
                                                turn.id.toString(),
                                                false,
                                                turn.latency?.responseDurationMs?.takeIf { it > 0L }
                                                    ?: turn.latency?.llmTotalMs ?: 0L,
                                                reason = reason
                                            )
                                            feedback = false
                                            feedbackReason = reason
                                            showFeedbackReasonDialog = false
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(reason.label, modifier = Modifier.fillMaxWidth())
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { showFeedbackReasonDialog = false }) {
                                Text("Cancelar")
                            }
                        }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    Text(
                        when (feedback) {
                            true -> "Valoración: útil"
                            false -> "No útil" + (feedbackReason?.let { " · ${it.label}" } ?: "")
                            null -> "¿Te ha resultado útil?"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = {
                        ResponseFeedbackStore.record(
                            context, turn.id.toString(), true,
                            turn.latency?.responseDurationMs?.takeIf { it > 0L }
                                ?: turn.latency?.llmTotalMs ?: 0L
                        )
                        feedback = true
                        feedbackReason = null
                    }) { Text(if (feedback == true) "Sí ✓" else "Sí") }
                    TextButton(onClick = {
                        showFeedbackReasonDialog = true
                    }) { Text(if (feedback == false) "Cambiar motivo" else "No") }
                }
            }
        }
    }
}

@Composable
internal fun OrionStreamingReplyCard(text: String, assistantName: String = "ORION") {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "${assistantName.uppercase(Locale.getDefault())} · RESPONDIENDO",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary
            )
            Text(text = text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}
