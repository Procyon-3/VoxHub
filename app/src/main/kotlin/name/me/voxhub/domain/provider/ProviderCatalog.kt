package name.me.voxhub.domain.provider

import name.me.voxhub.core.tts.TtsProvider
import name.me.voxhub.core.tts.TtsProviderDescriptor
import name.me.voxhub.core.tts.TtsVoice
import name.me.voxhub.domain.model.ProviderStateDefinition
import name.me.voxhub.provider.mimo.tts.MIMO_DEFAULT_VOICE_ID
import name.me.voxhub.provider.mimo.tts.MIMO_DESCRIPTOR
import name.me.voxhub.provider.mimo.tts.MIMO_VOICES
import name.me.voxhub.provider.mimo.tts.MimoProviderConfig
import name.me.voxhub.provider.mimo.tts.MimoProviderFactory
import name.me.voxhub.provider.mimo.voiceclone.MimoVoiceCloneProviderFactory
import name.me.voxhub.provider.mimo.voicedesign.MimoVoiceDesignProviderFactory

interface ProviderRegistration {
    val descriptor: TtsProviderDescriptor
    val voices: List<TtsVoice>
    val defaultVoiceId: String
}

class MimoProviderRegistration(
    private val factory: MimoProviderFactory,
) : ProviderRegistration {
    override val descriptor = MIMO_DESCRIPTOR
    override val voices = MIMO_VOICES
    override val defaultVoiceId = MIMO_DEFAULT_VOICE_ID

    internal fun createProvider(config: MimoProviderConfig): TtsProvider = factory.create(config)
}

internal fun defaultProviderRegistrations(
    mimoProviderFactory: MimoProviderFactory,
    voiceDesignProviderFactory: MimoVoiceDesignProviderFactory,
    voiceCloneProviderFactory: MimoVoiceCloneProviderFactory,
): List<ProviderRegistration> = listOf(
    MimoProviderRegistration(mimoProviderFactory),
    VoiceDesignProviderRegistration(voiceDesignProviderFactory),
    VoiceCloneProviderRegistration(voiceCloneProviderFactory),
)

class ProviderCatalog(registrations: List<ProviderRegistration>) {
    val registrations: List<ProviderRegistration> = registrations.toList()
    private val byId = registrations.associateBy { it.descriptor.id }

    val stateDefinitions: List<ProviderStateDefinition> = registrations.map {
        ProviderStateDefinition(
            providerId = it.descriptor.id,
            voiceIds = it.voices.mapTo(mutableSetOf()) { voice -> voice.id },
            defaultVoiceId = it.defaultVoiceId,
        )
    }

    val locales = registrations.flatMap { it.voices }.mapTo(mutableSetOf()) { it.locale }

    init {
        require(byId.size == registrations.size) { "Provider ids must be unique" }
    }

    operator fun get(providerId: String): ProviderRegistration? = byId[providerId]
}
