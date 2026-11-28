package name.me.voxhub.domain.provider

import name.me.voxhub.core.tts.PcmEncoding
import name.me.voxhub.provider.mimo.tts.MimoProviderFactory
import name.me.voxhub.provider.mimo.voiceclone.MimoVoiceCloneProviderFactory
import name.me.voxhub.provider.mimo.voicedesign.MimoVoiceDesignProviderFactory
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderCatalogTest {
    private fun productionRegistrations(): List<ProviderRegistration> {
        val client = OkHttpClient()
        return defaultProviderRegistrations(
            mimoProviderFactory = MimoProviderFactory(client),
            voiceDesignProviderFactory = MimoVoiceDesignProviderFactory(client),
            voiceCloneProviderFactory = MimoVoiceCloneProviderFactory(client),
        )
    }

    @Test fun productionRegistrationsSatisfyAllStaticCatalogContracts() {
        val registrations = productionRegistrations()
        val catalog = ProviderCatalog(registrations)

        assertEquals(registrations.size, registrations.map { it.descriptor.id }.toSet().size)
        val allVoiceIds = registrations.flatMap { it.voices }.map { it.id }
        assertEquals(allVoiceIds.size, allVoiceIds.toSet().size)

        registrations.forEach { registration ->
            val descriptor = registration.descriptor
            assertEquals(descriptor.displayName.trim(), descriptor.displayName)
            assertEquals(PcmEncoding.S16_LE, descriptor.outputFormat.encoding)
            assertEquals(1, descriptor.outputFormat.channelCount)
            assertTrue(registration.voices.isNotEmpty())
            assertTrue(registration.voices.all { it.displayName == it.displayName.trim() })
            assertTrue(registration.defaultVoiceId in registration.voices.map { it.id })
            assertTrue(registration.voices.all { voice ->
                val parts = voice.id.split('/')
                parts.size == 2 && parts[0] == descriptor.id && parts[1].isNotEmpty()
            })
        }

        assertEquals(registrations.size, catalog.stateDefinitions.size)
        catalog.stateDefinitions.forEach { definition ->
            assertTrue(definition.defaultVoiceId in definition.voiceIds)
        }
    }

    @Test fun duplicateProviderIdsAreRejected() {
        val registrations = productionRegistrations()
        assertThrows(IllegalArgumentException::class.java) {
            ProviderCatalog(listOf(registrations.first(), registrations.first()))
        }
    }
}
