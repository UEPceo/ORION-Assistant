package com.orion.voicelab.persistence

import android.content.Context
import android.net.Uri
import net.zetetic.database.sqlcipher.SQLiteDatabase as CipherDatabase
import java.io.*
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.zip.Deflater
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.crypto.spec.PBEKeySpec

/** Portable, authenticated, password-encrypted SQLCipher backup. */
object OrionPortableBackup {
    private val MAGIC = "ORIONBK1".toByteArray(Charsets.US_ASCII)
    private const val DB_ENTRY = "orion_offline_memory.db"
    private const val KEY_ENTRY = "database-key.bin"
    private const val MANIFEST_ENTRY = "manifest.txt"
    private const val ITERATIONS = 310_000
    private const val MAX_DATABASE_BYTES = 512L * 1024L * 1024L

    fun export(context: Context, destination: Uri, password: CharArray) {
        validatePassword(password)
        val app = context.applicationContext
        val source = app.getDatabasePath(DB_ENTRY)
        check(source.isFile && source.length() > 0L) { "Todavía no existe una base de datos que respaldar." }
        val dir = File(app.cacheDir, "orion-backup-${System.nanoTime()}").apply { check(mkdirs()) }
        val snapshot = File(dir, DB_ENTRY)
        val passphrase = OrionDatabaseEncryption.getOrCreatePassphrase(app)
        try {
            createSnapshot(source, snapshot, passphrase)
            val output = app.contentResolver.openOutputStream(destination, "wt")
                ?: error("No se pudo abrir el destino elegido.")
            output.use { encryptArchive(it, snapshot, passphrase, password) }
        } finally {
            passphrase.fill(0)
            dir.deleteRecursively()
        }
    }

    /** Restore is transactional with a rollback copy; restart the app after success. */
    fun restore(context: Context, source: Uri, password: CharArray) {
        validatePassword(password)
        val app = context.applicationContext
        val dir = File(app.cacheDir, "orion-restore-${System.nanoTime()}").apply { check(mkdirs()) }
        val importedDb = File(dir, DB_ENTRY)
        val importedKey = File(dir, KEY_ENTRY)
        val dbFile = app.getDatabasePath(DB_ENTRY)
        val rollback = File(dbFile.parentFile, dbFile.name + ".restore-rollback")
        val replacement = File(dbFile.parentFile, dbFile.name + ".restore-new")
        val oldKey = OrionDatabaseEncryption.getOrCreatePassphrase(app)
        var newKey: ByteArray? = null
        var replaced = false
        var databaseTouched = false
        var roomClosed = false
        try {
            val input = app.contentResolver.openInputStream(source) ?: error("No se pudo abrir el respaldo.")
            input.use { decryptArchive(it, importedDb, importedKey, password) }
            check(importedDb.isFile && importedDb.length() in 1L..MAX_DATABASE_BYTES) {
                "El archivo de base de datos no es válido."
            }
            newKey = importedKey.readBytes()
            check(newKey!!.size == 64 && String(newKey!!, Charsets.US_ASCII).matches(Regex("[0-9a-f]{64}"))) {
                "La clave del respaldo no es válida."
            }
            check(isValidDatabase(importedDb, newKey!!)) {
                "La base de datos no supera la comprobación de integridad."
            }

            OrionDatabase.closeForBackup()
            roomClosed = true
            File(dbFile.absolutePath + "-wal").delete()
            File(dbFile.absolutePath + "-shm").delete()
            rollback.delete()
            if (dbFile.exists()) dbFile.copyTo(rollback, overwrite = true)
            replacement.delete()
            importedDb.copyTo(replacement, overwrite = true)
            if (dbFile.exists()) {
                check(dbFile.delete()) { "No se pudo sustituir la base de datos actual." }
                databaseTouched = true
            }
            check(replacement.renameTo(dbFile)) { "No se pudo activar la base restaurada." }
            replaced = true
            OrionDatabaseEncryption.storePassphraseForCurrentInstall(app, newKey!!)
            check(isValidDatabase(dbFile, newKey!!)) { "Falló la verificación posterior a la restauración." }
            rollback.delete()
        } catch (failure: Throwable) {
            if (replaced || databaseTouched) {
                dbFile.delete()
                if (rollback.exists()) check(rollback.renameTo(dbFile)) {
                    "FALLO CRÍTICO: conserva el archivo .restore-rollback para recuperar los datos."
                }
            }
            runCatching { OrionDatabaseEncryption.storePassphraseForCurrentInstall(app, oldKey) }
            if (roomClosed) throw OrionRestoreRequiresRestartException(
                "La restauración no se completó; se ha conservado o recuperado la base anterior. Reinicia ORION para reabrirla.",
                failure
            )
            throw failure
        } finally {
            oldKey.fill(0)
            newKey?.fill(0)
            replacement.delete()
            dir.deleteRecursively()
        }
    }

    private fun createSnapshot(sourceFile: File, target: File, passphrase: ByteArray) {
        target.delete()
        val db = CipherDatabase.openDatabase(
            sourceFile.absolutePath, passphrase, null, CipherDatabase.OPEN_READWRITE, null
        )
        try {
            db.rawQuery("PRAGMA wal_checkpoint(FULL)", null).use { it.moveToFirst() }
            val key = String(passphrase, Charsets.UTF_8)
            val path = target.absolutePath.replace("'", "''")
            db.rawExecSQL("ATTACH DATABASE '$path' AS portable_backup KEY '$key'")
            try {
                db.rawQuery("SELECT sqlcipher_export('portable_backup')", null).use { it.moveToFirst() }
                val version = db.rawQuery("PRAGMA user_version", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }
                db.rawExecSQL("PRAGMA portable_backup.user_version = $version")
            } finally {
                db.rawExecSQL("DETACH DATABASE portable_backup")
            }
        } finally { db.close() }
        check(target.isFile && target.length() in 1L..MAX_DATABASE_BYTES && isValidDatabase(target, passphrase)) {
            "No se pudo generar una copia SQLCipher íntegra."
        }
    }

    private fun encryptArchive(output: OutputStream, database: File, dbKey: ByteArray, password: CharArray) {
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        val iv = ByteArray(12).also(SecureRandom()::nextBytes)
        val raw = BufferedOutputStream(output)
        raw.write(MAGIC); raw.write(salt); raw.write(iv); raw.flush()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, deriveKey(password, salt), GCMParameterSpec(128, iv))
        }
        ZipOutputStream(CipherOutputStream(raw, cipher)).use { zip ->
            // SQLCipher pages are already encrypted and do not compress meaningfully.
            zip.setLevel(Deflater.NO_COMPRESSION)
            zip.putNextEntry(ZipEntry(MANIFEST_ENTRY))
            zip.write("format=1\ndatabase=SQLCipher\n".toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry(KEY_ENTRY)); zip.write(dbKey); zip.closeEntry()
            zip.putNextEntry(ZipEntry(DB_ENTRY)); FileInputStream(database).use { it.copyTo(zip) }; zip.closeEntry()
        }
    }

    private fun decryptArchive(input: InputStream, database: File, keyFile: File, password: CharArray) {
        val raw = BufferedInputStream(input)
        val header = ByteArray(MAGIC.size + 28)
        readFully(raw, header)
        check(header.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) { "No es un respaldo ORION reconocido." }
        val salt = header.copyOfRange(MAGIC.size, MAGIC.size + 16)
        val iv = header.copyOfRange(MAGIC.size + 16, header.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, deriveKey(password, salt), GCMParameterSpec(128, iv))
        }
        var manifest = false; var dbFound = false; var keyFound = false
        val decrypted = CipherInputStream(raw, cipher)
        val zip = ZipInputStream(decrypted)
        try {
            while (true) {
                val entry = zip.nextEntry ?: break
                when (entry.name) {
                    MANIFEST_ENTRY -> {
                        val value = String(zip.readBounded(1024), Charsets.UTF_8)
                        check("format=1" in value && "database=SQLCipher" in value) { "Formato de respaldo no compatible." }
                        manifest = true
                    }
                    KEY_ENTRY -> {
                        val bytes = zip.readBounded(128)
                        check(bytes.size == 64) { "Clave de respaldo incompleta." }
                        keyFile.writeBytes(bytes); bytes.fill(0); keyFound = true
                    }
                    DB_ENTRY -> {
                        var total = 0L
                        FileOutputStream(database).use { out ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val n = zip.read(buffer); if (n < 0) break
                                total += n
                                check(total <= MAX_DATABASE_BYTES) { "Respaldo demasiado grande." }
                                out.write(buffer, 0, n)
                            }
                            out.fd.sync()
                        }
                        dbFound = true
                    }
                    else -> error("El respaldo contiene un archivo inesperado.")
                }
                zip.closeEntry()
            }
            // Force AES-GCM to consume and authenticate the trailing tag, even if the
            // ZIP end-of-central-directory record was reached before ciphertext EOF.
            val authBuffer = ByteArray(8192)
            while (decrypted.read(authBuffer) != -1) { }
        } finally {
            zip.close()
        }
        check(manifest && dbFound && keyFound) { "El respaldo está incompleto o dañado." }
    }

    private fun isValidDatabase(file: File, passphrase: ByteArray): Boolean = runCatching {
        if (!file.isFile || file.length() <= 0L) return@runCatching false
        val db = CipherDatabase.openDatabase(file.absolutePath, passphrase, null, CipherDatabase.OPEN_READONLY, null)
        try {
            db.rawQuery("PRAGMA integrity_check", null).use { cursor ->
                cursor.moveToFirst() && cursor.getString(0).equals("ok", true)
            }
        } finally { db.close() }
    }.getOrDefault(false)

    private fun deriveKey(password: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, ITERATIONS, 256)
        return try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            SecretKeySpec(bytes, "AES").also { bytes.fill(0) }
        } finally { spec.clearPassword() }
    }

    private fun validatePassword(password: CharArray) {
        require(password.size >= 10) { "La contraseña debe tener al menos 10 caracteres." }
    }

    private fun readFully(input: InputStream, target: ByteArray) {
        var offset = 0
        while (offset < target.size) {
            val count = input.read(target, offset, target.size - offset)
            check(count >= 0) { "El archivo de respaldo está truncado." }
            offset += count
        }
    }

    private fun InputStream.readBounded(max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(256)
        while (true) {
            val n = read(buffer); if (n < 0) break
            check(out.size() + n <= max) { "Metadatos de respaldo demasiado grandes." }
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }
}


class OrionRestoreRequiresRestartException(message: String, cause: Throwable) : Exception(message, cause)
