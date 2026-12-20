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
import org.akbo.albedo.novels.domain.writer.DraftKeys
import org.akbo.albedo.novels.domain.writer.DraftRead
import org.akbo.albedo.novels.domain.writer.DraftStore
import org.akbo.albedo.novels.domain.writer.LocalDraft
import org.akbo.albedo.novels.domain.writer.SetAsideCopy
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
    /** Session files are deleted when they cannot be decrypted; unsaved chapter text never is. */
    private val deleteUnreadable: Boolean = true,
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
            unreadable()
        } catch (_: IllegalArgumentException) {
            unreadable()
        } catch (_: ProviderException) {
            // Some devices report Keystore failures as this RuntimeException.
            unreadable()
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

    private fun unreadable(): ByteArray? {
        if (deleteUnreadable) delete()
        return null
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
 * they reveal nothing about the account or the novel; they start with a hash of the account and
 * novel so a deleted novel's copies can be removed. A copy that cannot be decrypted (a busy or
 * locked Keystore) is never deleted: it is renamed aside and tried again on the next open.
 */
class KeystoreDraftStore(
    private val context: Context,
) : DraftStore {
    private val directory = File(context.noBackupFilesDir, DIRECTORY)

    init {
        directory.mkdirs()
    }

    private fun name(key: String): String = novelPrefix(DraftKeys.novelOf(key)) + "-" + sha(key)

    private fun novelPrefix(novel: String): String = sha(novel).take(PREFIX_LENGTH)

    private fun json(fileName: String) =
        EncryptedJson(
            KeystoreSecureFile(context, "$DIRECTORY/$fileName", deleteUnreadable = false),
            LocalDraft.serializer(),
        )

    private fun readFile(fileName: String): DraftRead {
        if (!File(directory, fileName).exists()) return DraftRead.Missing
        return json(fileName).load()?.let { DraftRead.Found(it) } ?: DraftRead.Unreadable
    }

    override fun read(key: String): DraftRead {
        val fileName = name(key) + EXTENSION
        val result = readFile(fileName)
        if (result == DraftRead.Unreadable) {
            // Keep it out of the way of new copies, and try it again later.
            File(directory, fileName).renameTo(
                File(
                    directory,
                    name(key) + ASIDE + System.currentTimeMillis() + EXTENSION,
                ),
            )
        }
        return result
    }

    override fun write(
        key: String,
        draft: LocalDraft,
    ) = json(name(key) + EXTENSION).save(draft)

    override fun clear(key: String) {
        File(directory, name(key) + EXTENSION).delete()
    }

    override fun setAside(key: String): List<SetAsideCopy> {
        val prefix = name(key) + ASIDE
        return directory
            .listFiles { file -> file.name.startsWith(prefix) }
            .orEmpty()
            .map { file -> SetAsideCopy(file.name.removePrefix(prefix).removeSuffix(EXTENSION), readFile(file.name)) }
    }

    override fun dropSetAside(
        key: String,
        id: String,
    ) {
        File(directory, name(key) + ASIDE + id + EXTENSION).delete()
    }

    override fun clearNovel(
        username: String,
        novelId: String,
    ) {
        val prefix = novelPrefix(DraftKeys.novel(username, novelId)) + "-"
        directory.listFiles { file -> file.name.startsWith(prefix) }.orEmpty().forEach { it.delete() }
    }

    private fun sha(text: String): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private companion object {
        const val DIRECTORY = "drafts"
        const val EXTENSION = ".bin"
        const val ASIDE = ".aside-"
        const val PREFIX_LENGTH = 16
    }
}
