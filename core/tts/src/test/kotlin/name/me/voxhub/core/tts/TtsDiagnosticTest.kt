package name.me.voxhub.core.tts

import org.junit.Assert.assertEquals
import org.junit.Test

class TtsDiagnosticTest {
    @Test fun nonStandardStatusAndCodesDoNotThrow() {
        val diagnostic = TtsDiagnostic(
            providerStatus = 999,
            providerCode = "invalid-code: detail",
            stage = TtsStage.HTTP_RESPONSE,
            reasonCode = "custom reason " + "x".repeat(100),
        )
        assertEquals(999, diagnostic.providerStatus)
        assertEquals("invalid-code: detail", diagnostic.providerCode)
        assertEquals(TtsStage.HTTP_RESPONSE, diagnostic.stage)
    }
}
