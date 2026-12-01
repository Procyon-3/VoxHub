package name.me.voxhub.data.audio

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.OutputStream
import java.security.KeyStore
import java.util.UUID
import name.me.voxhub.provider.mimo.voiceclone.MAX_REFERENCE_AUDIO_BYTES
import name.me.voxhub.provider.mimo.voiceclone.ReferenceAudio
import timber.log.Timber

/** Immutable plaintext versions. Repository mutex owns publication and deletion. */
open class VoiceCloneAudioStore(
    private val directory: File,
    private val legacyDirectory: File? = null,
    private val legacyKeyCleaner: (() -> Unit)? = null,
) {
    constructor(context: Context) : this(
        directory = File(context.filesDir, DIRECTORY_NAME),
        legacyDirectory = File(context.filesDir, LEGACY_DIRECTORY_NAME),
        legacyKeyCleaner = ::deleteLegacyKeyStoreEntry,
    )

    private fun file(version: String): File {
        require(isSafeAudioVersion(version))
        return File(directory, version)
    }

    open fun exists(version: String): Boolean = file(version).isFile

    open fun write(audio: ReferenceAudio): String {
        check(directory.isDirectory || directory.mkdirs())
        val version = UUID.randomUUID().toString()
        val target = AtomicFile(file(version))
        val stream = target.startWrite()
        try {
            writeTo(audio, stream)
            target.finishWrite(stream)
        } catch (error: Exception) {
            target.failWrite(stream)
            throw error
        }
        return version
    }

    internal fun writeTo(audio: ReferenceAudio, output: OutputStream) {
        val buffer = ByteArray(STREAM_CHUNK_BYTES)
        var position = 0
        while (position < audio.size) {
            val count = audio.readAt(position, buffer, 0, buffer.size)
            if (count <= 0) break
            output.write(buffer, 0, count)
            position += count
        }
    }

    open fun read(version: String, mime: String): ReferenceAudio {
        val target = file(version)
        require(target.isFile)
        val length = target.length()
        require(length in 1L..MAX_REFERENCE_AUDIO_BYTES.toLong())
        return target.inputStream().use { ReferenceAudio.readFrom(it, length.toInt(), mime) }
    }

    open fun delete(version: String) { AtomicFile(file(version)).delete() }

    open fun cleanExcept(versions: Set<String>) {
        directory.listFiles()?.filter { it.isFile && it.name !in versions }?.forEach { it.delete() }
    }

    open fun clearLegacyStorage() {
        legacyDirectory?.let { legacy ->
            if (legacy.exists() && !legacy.deleteRecursively()) {
                Timber.w("Failed to delete legacy voice clone audio directory")
            }
        }
        legacyKeyCleaner?.let { clean ->
            try {
                clean()
            } catch (error: Exception) {
                Timber.w(error, "Failed to delete legacy voice clone audio key")
            }
        }
    }

    companion object {
        private const val DIRECTORY_NAME = "vc-audio"
        private const val LEGACY_DIRECTORY_NAME = "voiceclone-audio"
        private const val LEGACY_KEY_ALIAS = "voxhub_voiceclone_audio_v1"
        private const val STREAM_CHUNK_BYTES = 64 * 1024

        internal fun isSafeAudioVersion(version: String): Boolean =
            version.isNotEmpty() && '/' !in version && '\\' !in version && version != "." && version != ".."

        private fun deleteLegacyKeyStoreEntry() {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (store.containsAlias(LEGACY_KEY_ALIAS)) {
                store.deleteEntry(LEGACY_KEY_ALIAS)
            }
        }
    }
}
