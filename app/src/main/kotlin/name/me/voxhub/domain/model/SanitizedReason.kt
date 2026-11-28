package name.me.voxhub.domain.model

import kotlinx.serialization.Serializable
import name.me.voxhub.core.tts.TtsDiagnostic
import name.me.voxhub.core.tts.TtsStage

@Serializable
data class SanitizedReason(
    val providerStatus: Int? = null,
    val providerCode: String? = null,
    val stage: TtsStage? = null,
    val reasonCode: String? = null,
)

fun TtsDiagnostic.toSanitizedReason() = SanitizedReason(
    providerStatus = providerStatus?.takeIf { it in 100..599 },
    providerCode = providerCode?.sanitizeCode(),
    stage = stage,
    reasonCode = reasonCode?.sanitizeCode(),
)

private fun String.sanitizeCode(): String? {
    val trimmed = trim()
    if (trimmed.isEmpty()) return null
    val normalized = buildString(minOf(trimmed.length, 64)) {
        for (ch in trimmed) {
            val mapped = when {
                ch in 'A'..'Z' || ch in '0'..'9' || ch == '_' -> ch
                ch in 'a'..'z' -> ch.uppercaseChar()
                ch == '-' || ch == '.' -> '_'
                else -> return null
            }
            if (length < 64) append(mapped)
        }
    }
    return normalized.takeIf { it.any { c -> c != '_' } }
}
