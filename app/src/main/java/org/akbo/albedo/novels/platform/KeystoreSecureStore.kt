package org.akbo.albedo.novels.platform

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import org.akbo.albedo.novels.data.auth.PendingAuthorization
import org.akbo.albedo.novels.data.auth.PendingAuthorizationStore
import org.akbo.albedo.novels.data.auth.StoredTokens
import org.akbo.albedo.novels.data.auth.TokenStore
import org.akbo.albedo.novels.domain.writer.DraftStore
import org.akbo.albedo.novels.domain.writer.LocalDraft
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts small values with an AES-256-GCM key that never leaves the Android Keystore, and keeps
 * the ciphertext in a private file under `noBackupFilesDir` (also excluded from backups and device
 * transfer). Each file holds a fresh 12-byte IV followed by the ciphertext. A value that cannot be
 * decrypted (for example after the key was removed) reads as absent and is deleted.
 */
class KeystoreSecureFile(
    context: Context,
    name: String,
) {
    private val file = AtomicFile(File(context.noBackupFilesDir, name))

    fun read(): ByteArray? {
        val bytes =
            try {
                file.readFully()
            } catch (_: java.io.IOException) {
                return null
            }
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
            cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES)
        } catch (_: GeneralSecurityException) {
            delete()
            null
        } catch (_: IllegalArgumentException) {
            delete()
            null
        } catch (_: ProviderException) {
            // Some devices report Keystore failures as this RuntimeException.
            delete()
            null
        }
    }

    fun write(plain: ByteArray) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val sealed = cipher.iv + cipher.doFinal(plain)
        val stream = file.startWrite()
        try {
            stream.write(sealed)
            file.finishWrite(stream)
        } catch (error: java.io.IOException) {
            file.failWrite(stream)
            throw error
        }
    }

    fun delete() {
        file.delete()
    }

    /** Whether a value is stored, readable or not. */
    fun exists(): Boolean = file.baseFile.exists()

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec
                .Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_BITS)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "albedo.session"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_BITS = 256
        const val TAG_BITS = 128
        const val IV_BYTES = 12
    }
}

/**
 * A JSON value in a [KeystoreSecureFile]. Storage never crashes the app: a value that cannot be
 * read is absent, and a value that cannot be written lives only in memory for this process.
 */
private class EncryptedJson<T>(
    private val file: KeystoreSecureFile,
    private val serializer: KSerializer<T>,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun load(): T? =
        guarded(null) {
            file.read()?.let { bytes -> json.decodeFromString(serializer, bytes.toString(Charsets.UTF_8)) }
        }

    fun save(value: T) =
        guarded(Unit) {
            file.write(json.encodeToString(serializer, value).toByteArray(Charsets.UTF_8))
        }

    fun clear() = guarded(Unit) { file.delete() }

    private inline fun <R> guarded(
        fallback: R,
        block: () -> R,
    ): R =
        try {
            block()
        } catch (_: Exception) {
            // Keystore (GeneralSecurityException, ProviderException), file and decoding failures.
            fallback
        }
}

class KeystoreTokenStore(
    context: Context,
) : TokenStore {
    private val file = KeystoreSecureFile(context, "session.bin")
    private val stored = EncryptedJson(file, StoredTokens.serializer())

    /**
     * The stored session, or null when there is none. A session that is stored but cannot be read
     * (a removed Keystore key, a damaged file) throws, so [org.akbo.albedo.novels.data.auth.SessionManager]
     * treats it as an ended session and the next sign-in asks for the login form.
     */
    override fun load(): StoredTokens? {
        val present = runCatching { file.exists() }.getOrDefault(false)
        return stored.load() ?: if (present) error("The stored session cannot be read") else null
    }

    override fun save(tokens: StoredTokens) = stored.save(tokens)

    override fun clear() = stored.clear()
}

class KeystorePendingAuthorizationStore(
    context: Context,
) : PendingAuthorizationStore {
    private val stored =
        EncryptedJson(KeystoreSecureFile(context, "pending-sign-in.bin"), PendingAuthorization.serializer())

    override fun load(): PendingAuthorization? = stored.load()

    override fun save(pending: PendingAuthorization) = stored.save(pending)

    override fun clear() = stored.clear()
}

/**
 * Unsaved chapter text, one encrypted file per account, novel and chapter under
 * `noBackupFilesDir/drafts` (excluded from backups and device transfer). File names are hashes, so
 * they reveal nothing about the account or the novel.
 */
class KeystoreDraftStore(
    private val context: Context,
) : DraftStore {
    init {
        File(context.noBackupFilesDir, DIRECTORY).mkdirs()
    }

    private fun file(key: String) =
        EncryptedJson(KeystoreSecureFile(context, "$DIRECTORY/${fileName(key)}"), LocalDraft.serializer())

    override fun read(key: String): LocalDraft? = file(key).load()

    override fun write(
        key: String,
        draft: LocalDraft,
    ) = file(key).save(draft)

    override fun clear(key: String) = file(key).clear()

    private fun fileName(key: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) } + ".bin"
    }

    private companion object {
        const val DIRECTORY = "drafts"
    }
}
