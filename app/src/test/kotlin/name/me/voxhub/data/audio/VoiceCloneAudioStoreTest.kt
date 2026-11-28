package name.me.voxhub.data.audio

import java.io.File
import java.io.RandomAccessFile
import java.util.UUID
import javax.crypto.KeyGenerator
import name.me.voxhub.provider.mimo.voiceclone.ReferenceAudio
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VoiceCloneAudioStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun truncatedFilesAreRejectedBeforeDecryption() {
        val store = VoiceCloneAudioStore(temporary.root)
        for (size in listOf(0L, 28L)) {
            val version = UUID.randomUUID().toString()
            val file = temporary.newFile(version)
            RandomAccessFile(file, "rw").use { it.setLength(size) }
            assertThrows(IllegalArgumentException::class.java) {
                store.read(version, "audio/wav")
            }
        }
    }

    @Test fun streamingEncryptionRoundTripPreservesMultiChunkAudio() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val store = VoiceCloneAudioStore(temporary.root) { key }
        val sourceBytes = ByteArray(150_000) { (it * 31 + 7).toByte() }
        val audio = ReferenceAudio(sourceBytes, "audio/wav")
        val version = UUID.randomUUID().toString()
        File(temporary.root, version).outputStream().use { output ->
            store.encryptTo(audio, version, output)
        }
        val restored = store.read(version, "audio/wav")
        assertEquals("audio/wav", restored.mimeType)
        assertArrayEquals(sourceBytes, restored.copyBytes())
    }

    @Test fun unsafeAudioVersionPathsAreRejected() {
        val store = VoiceCloneAudioStore(temporary.root)
        for (unsafe in listOf("", ".", "..", "../escape", "a/b", "a\\b")) {
            assertThrows(IllegalArgumentException::class.java) {
                store.read(unsafe, "audio/wav")
            }
        }
    }
}
