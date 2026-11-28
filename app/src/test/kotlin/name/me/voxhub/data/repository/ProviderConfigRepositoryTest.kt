package name.me.voxhub.data.repository

import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import name.me.voxhub.data.audio.VoiceCloneAudioStore
import name.me.voxhub.data.datastore.ProviderConfigSerializer
import name.me.voxhub.data.datastore.ProviderSettings
import name.me.voxhub.data.datastore.StoredProviderConfig
import name.me.voxhub.data.datastore.StoredProviderConfigs
import name.me.voxhub.domain.model.ProviderConfigId
import name.me.voxhub.domain.model.ProviderConfigRecord
import name.me.voxhub.domain.model.ProviderStateDefinition
import name.me.voxhub.domain.model.ProviderTestState
import name.me.voxhub.platform.security.ProviderCredentialCipher
import name.me.voxhub.provider.mimo.protocol.MIMO_API_ENDPOINT
import name.me.voxhub.provider.mimo.tts.MIMO_DEFAULT_VOICE_ID
import name.me.voxhub.provider.mimo.tts.MIMO_DESCRIPTOR
import name.me.voxhub.provider.mimo.tts.MIMO_VOICES
import name.me.voxhub.provider.mimo.tts.MimoProviderConfig
import name.me.voxhub.provider.mimo.voiceclone.MimoVoiceCloneProviderConfig
import name.me.voxhub.provider.mimo.voiceclone.ReferenceAudio
import name.me.voxhub.provider.mimo.voiceclone.VOICECLONE_DEFAULT_VOICE_ID
import name.me.voxhub.provider.mimo.voiceclone.VOICECLONE_DESCRIPTOR
import name.me.voxhub.provider.mimo.voiceclone.VOICECLONE_VOICES
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProviderConfigRepositoryTest {
    @get:Rule val temporary = TemporaryFolder()

    private class FakeCipher(private val failPrefix: String? = null) : ProviderCredentialCipher {
        override fun encrypt(apiKey: String): String = "enc:$apiKey"
        override fun decryptOrNull(encoded: String): String? {
            if (failPrefix != null && encoded.startsWith(failPrefix)) return null
            return encoded.removePrefix("enc:").takeIf { encoded.startsWith("enc:") }
        }
    }

    private class FakeAudioStore(private val dir: File) : VoiceCloneAudioStore(dir) {
        var readCount = 0
        var lastCleanedRetained: Set<String>? = null

        override fun write(audio: ReferenceAudio): String {
            dir.mkdirs()
            val version = UUID.randomUUID().toString()
            File(dir, version).writeBytes(audio.copyBytes())
            return version
        }

        override fun read(version: String, mime: String): ReferenceAudio {
            readCount++
            return ReferenceAudio(File(dir, version).readBytes(), mime)
        }

        override fun delete(version: String) {
            File(dir, version).delete()
        }

        override fun cleanExcept(versions: Set<String>) {
            lastCleanedRetained = versions
            super.cleanExcept(versions)
        }
    }

    private val definitions = listOf(
        ProviderStateDefinition(MIMO_DESCRIPTOR.id, MIMO_VOICES.map { it.id }.toSet(), MIMO_DEFAULT_VOICE_ID),
        ProviderStateDefinition(VOICECLONE_DESCRIPTOR.id, VOICECLONE_VOICES.map { it.id }.toSet(), VOICECLONE_DEFAULT_VOICE_ID),
    )

    @Test fun initializeToleratesCorruptEntriesFallsBackVoiceAndPreservesUndecryptableClone() = runBlocking {
        val storage = File(temporary.root, "provider-configs.json")
        val audioDir = temporary.newFolder("audio")
        val audioStore = FakeAudioStore(audioDir)

        val validId = ProviderConfigId("valid-1")
        val fallbackVoiceId = ProviderConfigId("fallback-voice")
        val unreadableCloneId = ProviderConfigId("clone-locked")
        val lockedVersion = UUID.randomUUID().toString()
        val orphanVersion = UUID.randomUUID().toString()
        File(audioDir, lockedVersion).writeBytes(byteArrayOf(1, 2, 3, 4))
        File(audioDir, orphanVersion).writeBytes(byteArrayOf(9, 9))

        val initialStored = StoredProviderConfigs(
            configs = listOf(
                StoredProviderConfig(
                    ProviderConfigRecord(validId, MIMO_DESCRIPTOR.id, "Valid", MIMO_DEFAULT_VOICE_ID, ProviderTestState.NotTested),
                    MIMO_API_ENDPOINT, "enc:key-1", ProviderSettings.Preset,
                ),
                // Duplicate ID should be skipped
                StoredProviderConfig(
                    ProviderConfigRecord(validId, MIMO_DESCRIPTOR.id, "Duplicate", MIMO_DEFAULT_VOICE_ID, ProviderTestState.NotTested),
                    MIMO_API_ENDPOINT, "enc:key-dup", ProviderSettings.Preset,
                ),
                // Unknown provider should be skipped
                StoredProviderConfig(
                    ProviderConfigRecord(ProviderConfigId("unknown-1"), "unknown-provider", "Ghost", "unknown/v1", ProviderTestState.NotTested),
                    MIMO_API_ENDPOINT, "enc:key-ghost", ProviderSettings.Preset,
                ),
                // Removed/invalid voice ID should fall back to provider default voice
                StoredProviderConfig(
                    ProviderConfigRecord(fallbackVoiceId, MIMO_DESCRIPTOR.id, "OldVoice", "mimo/removed-voice", ProviderTestState.NotTested),
                    MIMO_API_ENDPOINT, "enc:key-2", ProviderSettings.Preset,
                ),
                // Undecryptable clone entry should be preserved on disk and keep its audio file
                StoredProviderConfig(
                    ProviderConfigRecord(unreadableCloneId, VOICECLONE_DESCRIPTOR.id, "LockedClone", VOICECLONE_DEFAULT_VOICE_ID, ProviderTestState.NotTested),
                    MIMO_API_ENDPOINT, "locked:enc:key-3",
                    ProviderSettings.Clone(lockedVersion, "audio/wav", "sample.wav", 4, ""),
                ),
            ),
            activeId = unreadableCloneId,
        )
        storage.outputStream().use { ProviderConfigSerializer.writeTo(initialStored, it) }

        val scope1 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val repo = ProviderConfigRepository(storage, scope1, FakeCipher(failPrefix = "locked:"), audioStore)
            repo.initialize(definitions)

            assertEquals(listOf(validId, fallbackVoiceId), repo.currentState.configs.map { it.id })
            assertEquals(MIMO_DEFAULT_VOICE_ID, repo.currentState.configs.first { it.id == fallbackVoiceId }.defaultVoiceId)
            assertNull(repo.currentState.activeProviderConfigId)
            assertTrue(File(audioDir, lockedVersion).exists())
            assertFalse(File(audioDir, orphanVersion).exists())
            assertEquals(setOf(lockedVersion), audioStore.lastCleanedRetained)

            // Subsequent write must not erase the preserved undecryptable entry
            repo.create("Added", MIMO_DEFAULT_VOICE_ID, ProviderTestState.NotTested, MimoProviderConfig("key-new", MIMO_API_ENDPOINT))
        } finally {
            scope1.cancel()
            scope1.coroutineContext[Job]?.join()
        }

        // Simulate KeyStore recovering on next cold start: the preserved clone entry is still intact
        val recoveringCipher = object : ProviderCredentialCipher {
            override fun encrypt(apiKey: String) = "enc:$apiKey"
            override fun decryptOrNull(encoded: String) = encoded.removePrefix("locked:").removePrefix("enc:")
        }
        val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val repo2 = ProviderConfigRepository(storage, scope2, recoveringCipher, audioStore)
            repo2.initialize(definitions)
            val recovered = repo2.getCloneAggregate(unreadableCloneId)
            assertNotNull(recovered)
            assertArrayEquals(byteArrayOf(1, 2, 3, 4), recovered!!.config.referenceAudio.copyBytes())
        } finally {
            scope2.cancel()
            scope2.coroutineContext[Job]?.join()
        }
    }

    @Test fun cloneAudioCacheAvoidsRepeatedDiskReadsAndInvalidatesOnDelete() = runBlocking {
        val storage = File(temporary.root, "cache-configs.json")
        val audioDir = temporary.newFolder("cache-audio")
        val audioStore = FakeAudioStore(audioDir)
        val scope1 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val record = try {
            val repo = ProviderConfigRepository(storage, scope1, FakeCipher(), audioStore)
            repo.initialize(definitions)
            val audio = ReferenceAudio(byteArrayOf(10, 20, 30), "audio/wav")
            val saved = repo.saveClone(
                existing = null,
                displayName = "Clone",
                audioName = "clip.wav",
                config = MimoVoiceCloneProviderConfig("key-1", audio, "", MIMO_API_ENDPOINT),
                testState = ProviderTestState.NotTested,
            )
            // saveClone warms cache, so getCloneAggregate hits cache without reading disk
            assertNotNull(repo.getCloneAggregate(saved.id))
            assertEquals(0, audioStore.readCount)
            saved
        } finally {
            scope1.cancel()
            scope1.coroutineContext[Job]?.join()
        }

        // Reload from disk in a fresh repository instance: first read loads once, second hits cache
        val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val repo2 = ProviderConfigRepository(storage, scope2, FakeCipher(), audioStore)
            repo2.initialize(definitions)
            assertNotNull(repo2.getCloneAggregate(record.id))
            assertNotNull(repo2.getCloneAggregate(record.id))
            assertEquals(1, audioStore.readCount)
            repo2.delete(record.id)
            assertNull(repo2.getCloneAggregate(record.id))
        } finally {
            scope2.cancel()
            scope2.coroutineContext[Job]?.join()
        }
    }
}
