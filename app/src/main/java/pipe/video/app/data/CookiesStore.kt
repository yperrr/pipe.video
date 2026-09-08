package pipe.video.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stores session cookies **encrypted at rest** (AES-256-GCM with a non-exportable
 * Android Keystore key, so the files are unreadable even if pulled off the device).
 *
 * One encrypted file per [CookieService], one shared key. yt-dlp only accepts a
 * single `--cookies` file, so [materializeTempCookieFile] merges every signed-in
 * service into one short-lived plaintext file that the caller must [shred].
 */
@Singleton
class CookiesStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private fun fileFor(service: CookieService) = File(context.filesDir, service.fileName)

    fun isConnected(service: CookieService): Boolean =
        fileFor(service).let { it.exists() && it.length() > 0 }

    /** Services with a stored session, in enum order. */
    fun connectedServices(): List<CookieService> =
        CookieService.entries.filter { isConnected(it) }

    /**
     * Converts a `name=value; …` string from the WebView into Netscape lines and
     * stores them encrypted. Returns false when the string carries no proof of an
     * actual session, so a half-finished login is never recorded as success.
     */
    fun saveFromCookieString(service: CookieService, cookies: String?): Boolean {
        if (cookies.isNullOrBlank()) return false
        val pairs = parse(cookies)
        if (service.sessionMarkers.none { marker -> pairs.any { it.first == marker } }) return false

        val expiry = System.currentTimeMillis() / 1000 + 60L * 60 * 24 * 365
        val body = buildString {
            append("# Netscape HTTP Cookie File\n")
            pairs.forEach { (name, value) ->
                append("${service.cookieDomain}\tTRUE\t/\tTRUE\t$expiry\t$name\t$value\n")
            }
        }
        return runCatching { encrypt(fileFor(service), body.toByteArray()) }
            .onFailure { Log.e(TAG, "cookie encryption failed for $service", it) }
            .isSuccess
    }

    fun clear(service: CookieService) {
        fileFor(service).delete()
    }

    /**
     * Decrypts every stored session into one short-lived temp file for a single
     * yt-dlp run, or null when nothing is stored. The caller **must** pass the
     * result to [shred] once the process is done.
     */
    fun materializeTempCookieFile(): File? {
        val bodies = connectedServices().mapNotNull { service ->
            runCatching { decrypt(fileFor(service)) }
                .onFailure { Log.e(TAG, "cookie decryption failed for $service", it) }
                .getOrNull()
                ?.toString(Charsets.UTF_8)
                // Only the first file keeps the header; the rest contribute lines.
                ?.lineSequence()
                ?.filterNot { it.startsWith("#") || it.isBlank() }
                ?.joinToString("\n")
        }.filter { it.isNotBlank() }

        if (bodies.isEmpty()) return null
        val merged = "# Netscape HTTP Cookie File\n" + bodies.joinToString("\n") + "\n"
        return runCatching {
            File.createTempFile("ck", ".txt", context.cacheDir).apply { writeText(merged) }
        }.getOrNull()
    }

    /** Overwrites then deletes a temp cookie file so bytes aren't recoverable. */
    fun shred(file: File?) {
        if (file == null) return
        runCatching {
            if (file.exists()) file.writeBytes(ByteArray(file.length().toInt()))
        }
        file.delete()
    }

    /** `name=value; name2=value2` -> pairs, ignoring malformed entries. */
    private fun parse(cookies: String): List<Pair<String, String>> =
        cookies.split(";").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) return@mapNotNull null
            pair.substring(0, idx).trim() to pair.substring(idx + 1).trim()
        }

    // --- Crypto -------------------------------------------------------------

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    /** Writes `[12-byte IV][ciphertext]`. */
    private fun encrypt(file: File, plain: ByteArray) {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, secretKey()) }
        file.outputStream().use { out ->
            out.write(cipher.iv)
            out.write(cipher.doFinal(plain))
        }
    }

    private fun decrypt(file: File): ByteArray {
        val bytes = file.readBytes()
        require(bytes.size > IV_SIZE) { "cookie file truncated" }
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, bytes, 0, IV_SIZE))
        }
        return cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE)
    }

    private companion object {
        const val TAG = "CookiesStore"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "pipe_video_cookies"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
    }
}
