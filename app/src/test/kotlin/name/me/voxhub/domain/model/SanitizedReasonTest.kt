package name.me.voxhub.domain.model

import name.me.voxhub.core.tts.TtsDiagnostic
import name.me.voxhub.core.tts.TtsStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SanitizedReasonTest {
    @Test fun validCodesAndStatusesAreNormalizedSafelyWithoutThrowing() {
        val sanitized = TtsDiagnostic(
            providerStatus = 429,
            providerCode = " rate-limit.v2 ",
            stage = TtsStage.HTTP_RESPONSE,
            reasonCode = "a".repeat(80),
        ).toSanitizedReason()
        assertEquals(429, sanitized.providerStatus)
        assertEquals("RATE_LIMIT_V2", sanitized.providerCode)
        assertEquals(TtsStage.HTTP_RESPONSE, sanitized.stage)
        assertEquals("A".repeat(64), sanitized.reasonCode)
    }

    @Test fun invalidStatusAndFreeFormMessagesDropToNull() {
        val sanitized = TtsDiagnostic(
            providerStatus = 999,
            providerCode = "err-42: secret!",
            stage = TtsStage.HTTP_RESPONSE,
            reasonCode = "https://example.com/secret",
        ).toSanitizedReason()
        assertNull(sanitized.providerStatus)
        assertNull(sanitized.providerCode)
        assertEquals(TtsStage.HTTP_RESPONSE, sanitized.stage)
        assertNull(sanitized.reasonCode)
    }

    @Test fun punctuationOnlyAndOutOfRangeStatusesSanitizeToNull() {
        val sanitized = TtsDiagnostic(
            providerStatus = 0,
            providerCode = " --- ",
            reasonCode = "...",
        ).toSanitizedReason()
        assertNull(sanitized.providerStatus)
        assertNull(sanitized.providerCode)
        assertNull(sanitized.reasonCode)
    }
}
