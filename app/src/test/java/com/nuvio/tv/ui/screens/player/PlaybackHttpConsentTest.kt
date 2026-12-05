package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.network.MediaRedirectStop
import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.data.local.PlaybackHttpModeFixture
import com.nuvio.tv.data.local.PlaybackHttpModePreference
import com.nuvio.tv.data.local.PlaybackHttpModeStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackHttpConsentTest {
    @Test fun `ASK preserves a confirmed grant on rebuild and revokes it on every source boundary`() = runBlocking {
        PlaybackHttpModeFixture().use { fixture ->
            val preferences = fixture.preferences
            val consent = PlaybackHttpConsent()
            val first = consent.beginAttempt()
            val policy = preferences.awaitPolicy()
            assertNull(consent.openAttempt(first, preferences) { true }?.permit)
            for (reason in MediaRedirectStop.entries - setOf(MediaRedirectStop.DOWNGRADE, MediaRedirectStop.INSECURE_RESOURCE)) {
                consent.recordHttpBlock(first, reason)
                assertNull(consent.currentOffer())
            }
            consent.recordHttpBlock(first, MediaRedirectStop.DOWNGRADE)
            val offer = requireNotNull(consent.currentOffer())
            assertTrue(consent.confirm(offer, policy))
            assertFalse(consent.confirm(offer, policy))
            val granted = requireNotNull(consent.openAttempt(consent.beginAttempt(), preferences) { true }?.permit)
            val rebuilt = requireNotNull(consent.openAttempt(consent.beginAttempt(), preferences) { true }?.permit)
            assertFalse(granted.active)
            assertTrue(rebuilt.active)
            consent.endSource()
            assertFalse(rebuilt.active)
            assertNull(consent.openAttempt(consent.beginAttempt(), preferences) { true }?.permit)
            consent.recordHttpBlock(first, MediaRedirectStop.DOWNGRADE)
            assertNull(consent.currentOffer())
        }
    }

    @Test fun `mode changes invalidate pending clicks even when the same attempt returns to ASK`() = runBlocking {
        PlaybackHttpModeFixture().use { fixture ->
            val preferences = fixture.preferences
            val consent = PlaybackHttpConsent()
            val attempt = consent.beginAttempt()
            consent.openAttempt(attempt, preferences) { true }
            consent.recordHttpBlock(attempt, MediaRedirectStop.INSECURE_RESOURCE)
            val staleOffer = requireNotNull(consent.currentOffer())
            fixture.save(PlaybackHttpMode.BLOCK)
            val blockedPolicy = preferences.awaitPolicy()
            assertFalse(consent.confirm(staleOffer, blockedPolicy))
            consent.updatePolicy(blockedPolicy)
            assertNull(consent.currentOffer())
            fixture.save(PlaybackHttpMode.ASK)
            val askAgain = preferences.awaitPolicy()
            consent.updatePolicy(askAgain)
            val freshOffer = requireNotNull(consent.currentOffer())
            assertNotEquals(staleOffer, freshOffer)
            assertFalse(consent.confirm(staleOffer, askAgain))
            assertTrue(consent.confirm(freshOffer, askAgain))
        }
    }

    @Test fun `changing source while waiting for storage rejects the older initialization`() = runTest {
        val read = CompletableDeferred<Unit>()
        val store = PlaybackHttpModeStore(readGate = read, stored = "ALLOW")
        val preferences = PlaybackHttpModePreference(store, backgroundScope)
        val consent = PlaybackHttpConsent()
        val old = consent.beginAttempt()
        val pending = async { consent.openAttempt(old, preferences) { true } }
        runCurrent()
        assertFalse(pending.isCompleted)
        consent.endSource()
        val current = consent.beginAttempt()
        read.complete(Unit)
        assertNull(pending.await())
        val effective = preferences.state.first { !it.reading }
        assertTrue(effective.policy?.mode == PlaybackHttpMode.ALLOW)
        assertTrue(requireNotNull(consent.openAttempt(current, preferences) { true }?.permit).active)
    }
}
