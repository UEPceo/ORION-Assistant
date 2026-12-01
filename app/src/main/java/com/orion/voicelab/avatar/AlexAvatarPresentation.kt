package com.orion.voicelab.avatar

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/**
 * User-selectable Alex presentation. Assets are kept in app-private storage and are not
 * bundled with the APK; the 3D asset is downloaded once, then reused offline.
 */
enum class AlexAvatarMode { TWO_D, THREE_D }

enum class AlexVisualPreference { PERFORMANCE, BALANCED, QUALITY }

data class AlexRenderProfile(
    val preference: AlexVisualPreference,
    val targetFps: Int,
    val renderScale: Float,
    val textureScale: Float,
    val shadowsEnabled: Boolean,
    val antiAliasing: Boolean
)

object AlexVisualSettings {
    private const val PREFS = "orion_alex_avatar"
    private const val QUALITY_KEY = "visual_quality"

    fun getPreference(context: Context): AlexVisualPreference =
        runCatching {
            AlexVisualPreference.valueOf(
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(QUALITY_KEY, AlexVisualPreference.BALANCED.name)
                    ?: AlexVisualPreference.BALANCED.name
            )
        }.getOrDefault(AlexVisualPreference.BALANCED)

    fun setPreference(context: Context, preference: AlexVisualPreference) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(QUALITY_KEY, preference.name).apply()
    }

    fun renderProfile(preference: AlexVisualPreference): AlexRenderProfile = when (preference) {
        AlexVisualPreference.PERFORMANCE -> AlexRenderProfile(preference, 24, 0.60f, 0.50f, false, false)
        AlexVisualPreference.BALANCED -> AlexRenderProfile(preference, 30, 0.80f, 0.75f, false, true)
        AlexVisualPreference.QUALITY -> AlexRenderProfile(preference, 60, 1.00f, 1.00f, true, true)
    }
}

data class AlexAvatarAssetStatus(
    val installed: Boolean,
    val sizeBytes: Long = 0L,
    val message: String = "Modelo 3D aún no disponible"
)

object AlexAvatarAssets {
    private const val PREFS = "orion_alex_avatar"
    private const val MODE_KEY = "presentation_mode"
    private const val MODEL_NAME = "alex_avatar.glb"
    private const val MAX_MODEL_BYTES = 80L * 1024L * 1024L
    private const val MAX_ESTIMATED_RUNTIME_MB = 220L

    fun selectedMode(context: Context): AlexAvatarMode =
        runCatching {
            AlexAvatarMode.valueOf(
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(MODE_KEY, AlexAvatarMode.TWO_D.name) ?: AlexAvatarMode.TWO_D.name
            )
        }.getOrDefault(AlexAvatarMode.TWO_D)

    fun setMode(context: Context, mode: AlexAvatarMode) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(MODE_KEY, mode.name).apply()
    }

    fun modelFile(context: Context): File =
        File(File(context.filesDir, "alex_avatar"), MODEL_NAME)

    fun status(context: Context): AlexAvatarAssetStatus {
        val file = modelFile(context)
        val valid = file.isFile && file.length() in 4..MAX_MODEL_BYTES &&
            runCatching { file.inputStream().use { input -> readGlbHeader(input) } }.getOrDefault(false)
        return if (valid) AlexAvatarAssetStatus(true, file.length(), "Modelo GLB instalado · reutilizable sin conexión")
        else AlexAvatarAssetStatus(false, message = "Falta el modelo 3D optimizado de Alex")
    }

    /**
     * Downloads only from an explicitly configured HTTPS URL. Uses a .part file and
     * validates the GLB header/size before atomically installing it.
     */
    suspend fun download(
        context: Context,
        sourceUrl: String,
        expectedSha256: String? = null,
        cancelled: AtomicBoolean = AtomicBoolean(false),
        onProgress: (Int) -> Unit = {}
    ): File {
        require(sourceUrl.startsWith("https://")) { "La URL del modelo debe usar HTTPS." }
        val destination = modelFile(context)
        if (status(context).installed) return destination
        destination.parentFile?.mkdirs()
        val temporary = File(destination.parentFile, "$MODEL_NAME.part")
        val connection = (URL(sourceUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "ORION-AvatarAsset")
        }
        try {
            connection.connect()
            check(connection.responseCode in 200..299) { "Descarga HTTP ${connection.responseCode}" }
            val total = connection.contentLengthLong
            check(total <= MAX_MODEL_BYTES || total == -1L) { "El modelo supera 80 MB; no se instalará." }
            connection.inputStream.use { input ->
                temporary.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var copied = 0L
                    while (true) {
                        if (cancelled.get()) throw InterruptedException("Descarga cancelada")
                        val read = input.read(buffer)
                        if (read < 0) break
                        copied += read
                        check(copied <= MAX_MODEL_BYTES) { "El modelo supera 80 MB." }
                        output.write(buffer, 0, read)
                        if (total > 0) onProgress(((copied * 100) / total).toInt().coerceIn(0, 100))
                    }
                }
            }
            check(temporary.length() >= 4 && temporary.inputStream().use { readGlbHeader(it) }) {
                "El archivo no es un GLB válido."
            }
            if (!expectedSha256.isNullOrBlank()) {
                val digest = MessageDigest.getInstance("SHA-256").digest(temporary.readBytes())
                    .joinToString("") { "%02x".format(it) }
                check(digest.equals(expectedSha256, ignoreCase = true)) { "No coincide el SHA-256 del modelo." }
            }
            check(temporary.renameTo(destination)) { "No se pudo instalar el archivo descargado." }
            onProgress(100)
            return destination
        } finally {
            connection.disconnect()
            if (temporary.exists()) temporary.delete()
        }
    }

    private fun readGlbHeader(input: java.io.InputStream): Boolean {\n        val expected = byteArrayOf(0x67, 0x6c, 0x54, 0x46)\n        val actual = ByteArray(4)\n        var offset = 0\n        while (offset < actual.size) {\n            val count = input.read(actual, offset, actual.size - offset)\n            if (count <= 0) return false\n            offset += count\n        }\n        return actual.contentEquals(expected)\n    }\n\n    private fun readGlbHeader(input: java.io.InputStream): Boolean {
        val expected = byteArrayOf(0x67, 0x6c, 0x54, 0x46)
        val actual = ByteArray(4)
        var offset = 0
        while (offset < actual.size) {
            val count = input.read(actual, offset, actual.size - offset)
            if (count <= 0) return false
            offset += count
        }
        return actual.contentEquals(expected)
    }

    /** Conservative RAM gate; rendering must still observe Android memory-pressure callbacks. */
    fun canActivate3d(availableRamMb: Long, modelSizeBytes: Long): Boolean {
        val estimatedNativeAndGpuMb = (modelSizeBytes / (1024L * 1024L) * 3L).coerceAtLeast(96L)
        return availableRamMb >= 900L && estimatedNativeAndGpuMb <= MAX_ESTIMATED_RUNTIME_MB
    }

    fun estimatedRuntimeMb(modelSizeBytes: Long): Long =
        (modelSizeBytes / (1024L * 1024L) * 3L).coerceAtLeast(96L)
}

/** The TTS playback envelope is the source of truth for mouth movement, never a timer. */
object AlexLipSyncEnvelope {
    fun mouthOpen(playbackLevel: Float, speaking: Boolean): Float =
        if (speaking) playbackLevel.coerceIn(0f, 1f) else 0f
}
