package name.me.voxhub.provider.mimo.voiceclone

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ReferenceAudioTest {
    @Test fun readAtSupportsZeroCopyChunkedReadsAndDefensiveInputIsolation() {
        val original = byteArrayOf(1, 2, 3, 4, 5, 6, 7)
        val audio = ReferenceAudio(original, "audio/wav")
        original[0] = 99

        val chunk = ByteArray(4)
        assertEquals(4, audio.readAt(0, chunk, 0, 4))
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), chunk)

        val tail = ByteArray(4)
        assertEquals(3, audio.readAt(4, tail, 1, 3))
        assertArrayEquals(byteArrayOf(0, 5, 6, 7), tail)

        assertEquals(0, audio.readAt(0, chunk, 0, 0))
        assertEquals(-1, audio.readAt(7, chunk, 0, 2))
        assertEquals("data:audio/wav;base64,AQIDBAUGBw==", audio.dataUrl())
    }

    @Test fun oversizedAudioIsRejectedAtConstruction() {
        assertThrows(IllegalArgumentException::class.java) {
            ReferenceAudio(ByteArray(MAX_REFERENCE_AUDIO_BYTES + 1), "audio/mpeg")
        }
    }
}
