package com.orion.voicelab.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.orion.voicelab.tts.FishAudioCredentialStore

@Composable
internal fun FishAudioConfigurationSection(context: Context) {
    var apiKey by rememberSaveable { mutableStateOf("") }
    var configured by remember(context) { mutableStateOf(FishAudioCredentialStore.isConfigured(context)) }
    var status by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Fish Audio · voz Mariano Rajoy", style = MaterialTheme.typography.titleMedium)
        Text(
            "Síntesis online. Requiere conexión y una API key de Fish Audio.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            "La clave se cifra con Android Keystore y no se incluye en informes ni registros. El proveedor usa la voz comunitaria de Mariano Rajoy y el modelo S2.1 Pro Free, sujeto a las cuotas y límites gratuitos de Fish Audio.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            if (configured) "API key guardada en este dispositivo." else "API key no configurada.",
            style = MaterialTheme.typography.labelLarge,
            color = if (configured) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            label = { Text("API key de Fish Audio") },
            placeholder = { Text("Pega aquí tu clave") }
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                enabled = apiKey.isNotBlank(),
                onClick = {
                    val result = FishAudioCredentialStore.save(context, apiKey.trim())
                    result.onSuccess {
                        apiKey = ""
                        configured = true
                        status = "API key guardada de forma cifrada."
                    }.onFailure { error ->
                        status = error.message ?: "No se pudo guardar la API key."
                    }
                }
            ) { Text("Guardar clave") }
            OutlinedButton(
                enabled = configured,
                onClick = {
                    val result = FishAudioCredentialStore.save(context, "")
                    result.onSuccess {
                        configured = false
                        apiKey = ""
                        status = "API key eliminada."
                    }.onFailure { error ->
                        status = error.message ?: "No se pudo eliminar la API key."
                    }
                }
            ) { Text("Eliminar") }
        }
        status?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}
