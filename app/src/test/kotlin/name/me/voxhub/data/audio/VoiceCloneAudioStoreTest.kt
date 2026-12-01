package name.me.voxhub.data.audio

import java.io.File
import java.io.RandomAccessFile
import java.util.UUID
import name.me.voxhub.provider.mimo.voiceclone.MAX_REFERENCE_AUDIO_BYTES
import name.me.voxhub.provider.mimo.voiceclone.ReferenceAudio
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VoiceCloneAudioStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun emptyMissingAndOversizedFilesAreRejected() {
        val store = VoiceCloneAudioStore(temporary.root)
        assertThrows(IllegalArgumentException::class.java) {
            store.read(UUID.randomUUID().toString(), "audio/wav")
        }
        for (size in listOf(0L, MAX_REFERENCE_AUDIO_BYTES.toLong() + 1L)) {
            val version = UUID.randomUUID().toString()
            val file = temporary.newFile(version)
            RandomAccessFile(file, "rw").use { it.setLength(size) }
            assertThrows(IllegalArgumentException::class.java) {
                store.read(version, "audio/wav")
            }
        }
    }

    @Test fun streamingWriteRoundTripPreservesMultiChunkAudio() {
        val store = VoiceCloneAudioStore(temporary.root)
        val sourceBytes = ByteArray(150_000) { (it * 31 + 7).toByte() }
        val audio = ReferenceAudio(sourceBytes, "audio/wav")
        val version = UUID.randomUUID().toString()
        assertFalse(store.exists(version))
        File(temporary.root, version).outputStream().use { output ->
            store.writeTo(audio, output)
        }
        assertTrue(store.exists(version))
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

    @Test fun clearLegacyStorageDeletesLegacyDirectoryAndToleratesKeyCleanerFailure() {
        val activeDir = temporary.newFolder("vc-audio")
        val legacyDir = temporary.newFolder("voiceclone-audio")
        File(legacyDir, "old-encrypted").writeBytes(byteArrayOf(1, 2, 3))
        var cleanerCalls = 0
        val store = VoiceCloneAudioStore(
            directory = activeDir,
            legacyDirectory = legacyDir,
            legacyKeyCleaner = {
                cleanerCalls++
                throw IllegalStateException("KeyStore unavailable")
            },
        )
        store.clearLegacyStorage()
        assertFalse(legacyDir.exists())
        assertEquals(1, cleanerCalls)
    }
}
