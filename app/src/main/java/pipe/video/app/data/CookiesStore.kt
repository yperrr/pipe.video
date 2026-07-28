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
 * Stores Instagram session cookies **encrypted at rest** (AES-256-GCM with a
 * non-exportable Android Keystore key, so the file is unreadable even if pulled
 * off the device).
 *
 * yt-dlp needs a plaintext Netscape cookies.txt, so the decrypted copy only ever
 * exists as a short-lived file in the cache dir during a single yt-dlp call — see
 * [withCookieFile].
 */
@Singleton
class CookiesStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val encryptedFile: File
        get() = File(context.filesDir, "instagram_cookies.bin")

    val isConnected: Boolean
        get() = encryptedFile.exists() && encryptedFile.length() > 0

    /** Converts a `name=value; …` cookie string (from the WebView) to cookies.txt. */
    fun saveFromCookieString(cookies: String?): Boolean {
        if (cookies.isNullOrBlank() || "sessionid" !in cookies) return false
        val expiry = System.currentTimeMillis() / 1000 + 60L * 60 * 24 * 365
        val body = buildString {
            append("# Netscape HTTP Cookie File\n")
            cookies.split(";").forEach { pair ->
                val idx = pair.indexOf('=')
                if (idx > 0) {
                    val name = pair.substring(0, idx).trim()
                    val value = pair.substring(idx + 1).trim()
                    append(".instagram.com\tTRUE\t/\tTRUE\t$expiry\t$name\t$value\n")
                }
            }
        }
        return runCatching { encrypt(body.toByteArray()) }
            .onFailure { Log.e(TAG, "cookie encryption failed", it) }
            .isSuccess
    }

    fun clear() {
        encryptedFile.delete()
    }

    /**
     * Decrypts the cookies into a short-lived temp file for a single yt-dlp run.
     * The caller **must** pass the result to [shred] once the process is done.
     */
    fun materializeTempCookieFile(): File? {
        if (!isConnected) return null
        val plain = runCatching { decrypt() }.getOrElse {
            Log.e(TAG, "cookie decryption failed", it)
            return null
        }
        return runCatching {
            File.createTempFile("ck", ".txt", context.cacheDir).apply { writeBytes(plain) }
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

    /** Writes `[12-byte IV][ciphertext]` to the encrypted file. */
    private fun encrypt(plain: ByteArray) {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, secretKey()) }
        encryptedFile.outputStream().use { out ->
            out.write(cipher.iv)
            out.write(cipher.doFinal(plain))
        }
    }

    private fun decrypt(): ByteArray {
        val bytes = encryptedFile.readBytes()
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
