package name.me.voxhub.data.audio

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.OutputStream
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import name.me.voxhub.provider.mimo.voiceclone.ReferenceAudio

/** Immutable encrypted versions. Repository mutex owns publication and deletion. */
open class VoiceCloneAudioStore(
    private val directory: File,
    private val keyProvider: () -> SecretKey = ::androidKeyStoreKey,
) {
    constructor(context: Context) : this(File(context.filesDir, "voiceclone-audio"))

    private fun file(version: String): File {
        require(isSafeAudioVersion(version))
        return File(directory, version)
    }

    open fun write(audio: ReferenceAudio): String {
        check(directory.isDirectory || directory.mkdirs())
        val version = UUID.randomUUID().toString()
        val target = AtomicFile(file(version))
        val stream = target.startWrite()
        try {
            encryptTo(audio, version, stream)
            target.finishWrite(stream)
        } catch (error: Exception) {
            target.failWrite(stream)
            throw error
        }
        return version
    }

    internal fun encryptTo(audio: ReferenceAudio, version: String, output: OutputStream) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider())
        cipher.updateAAD(version.toByteArray(Charsets.US_ASCII))
        output.write(cipher.iv)
        val buffer = ByteArray(STREAM_CHUNK_BYTES)
        var position = 0
        while (position < audio.size) {
            val count = audio.readAt(position, buffer, 0, buffer.size)
            if (count <= 0) break
            cipher.update(buffer, 0, count)?.let(output::write)
            position += count
        }
        cipher.doFinal()?.let(output::write)
    }

    open fun read(version: String, mime: String): ReferenceAudio {
        val target = file(version)
        require(target.length() >= 29L)
        val payload = target.readBytes()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, keyProvider(), GCMParameterSpec(128, payload.copyOfRange(0, 12)))
        cipher.updateAAD(version.toByteArray(Charsets.US_ASCII))
        return ReferenceAudio(cipher.doFinal(payload, 12, payload.size - 12), mime)
    }

    open fun delete(version: String) { AtomicFile(file(version)).delete() }

    open fun cleanExcept(versions: Set<String>) {
        directory.listFiles()?.filter { it.isFile && it.name !in versions }?.forEach { it.delete() }
    }

    companion object {
        private const val KEY_ALIAS = "voxhub_voiceclone_audio_v1"
        private const val STREAM_CHUNK_BYTES = 64 * 1024

        internal fun isSafeAudioVersion(version: String): Boolean =
            version.isNotEmpty() && '/' !in version && '\\' !in version && version != "." && version != ".."

        private fun androidKeyStoreKey(): SecretKey {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
            return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
                generateKey()
            }
        }
    }
}
