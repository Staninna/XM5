// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.service

import io.github.staninna.xm5.data.Ended
import io.github.staninna.xm5.data.Link
import io.github.staninna.xm5.service.Connector.Outcome
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** When XM5 dials and when it stays quiet, on a clock the test controls. */
@OptIn(ExperimentalCoroutinesApi::class)
class ConnectorTest {
    private val refused = Outcome(Ended.NO_CHANNEL, answered = false)

    /** A phone and a headset: [withPhone] is what Android reports, [outcomes] how each dial goes. */
    private class World(val scope: TestScope, var withPhone: Boolean = true, val outcomes: MutableList<Outcome> = mutableListOf()) {
        var usable = true
        var talkMs = 100L
        val dials = mutableListOf<Long>()
        val shown = mutableListOf<Pair<Link, Ended?>>()
        val connector = Connector(
            usable = { usable },
            awaitWithPhone = { ms ->
                withTimeoutOrNull(ms) {
                    while (!withPhone) delay(1_000)
                    true
                } ?: false
            },
            talk = {
                dials += scope.currentTime
                delay(talkMs)
                outcomes.removeFirstOrNull() ?: Outcome(Ended.NO_CHANNEL, answered = false)
            },
            show = { link, ended -> shown += link to ended },
        )
    }

    @Test
    fun aHeadsetThatIsOffIsNotDialled() = runTest {
        val w = World(this, withPhone = false)
        w.connector.run()
        assertTrue(w.dials.isEmpty())
        assertEquals(listOf(Link.CONNECTING to null, Link.DISCONNECTED to Ended.NOT_WITH_PHONE), w.shown)
    }

    @Test
    fun theAudioLinkMayComeAMomentLater() = runTest {
        val w = World(this, withPhone = false)
        val run = launch { w.connector.run() }
        advanceTimeBy(3_500)
        w.withPhone = true
        advanceTimeBy(1_000)
        assertEquals(listOf(4_000L), w.dials)
        run.cancel()
    }

    @Test
    fun givesUpAfterFourTries() = runTest {
        val w = World(this)
        w.connector.run()
        assertEquals(listOf(0L, 3_100L, 9_200L, 18_300L), w.dials)
        assertEquals(Link.DISCONNECTED to Ended.NO_CHANNEL, w.shown.last())
    }

    @Test
    fun aRequestEndsTheWaitAndStartsTheCountAgain() = runTest {
        val w = World(this)
        val run = launch { w.connector.run() }
        advanceTimeBy(9_400)
        assertEquals("three tries, now waiting 9 s", 3, w.dials.size)
        w.connector.request()
        runCurrent()
        assertEquals("dials at once", 4, w.dials.size)
        advanceUntilIdle()
        assertEquals("and has all four tries again", 7, w.dials.size)
        run.cancel()
    }

    @Test
    fun aRequestDuringTheLastTryStillCounts() = runTest {
        val w = World(this)
        val run = launch { w.connector.run() }
        advanceTimeBy(18_350)
        assertEquals("the fourth try is under way", 4, w.dials.size)
        w.connector.request()
        advanceTimeBy(100)
        assertEquals(5, w.dials.size)
        run.cancel()
    }

    @Test
    fun aHeadsetSwitchedOffIsLeftAlone() = runTest {
        val w = World(this, outcomes = mutableListOf(Outcome(Ended.LOST, answered = true)))
        val run = launch { w.connector.run() }
        advanceTimeBy(50)
        w.withPhone = false
        advanceUntilIdle()
        assertTrue(run.isCompleted)
        assertEquals("only the first dial", 1, w.dials.size)
        assertEquals(Link.DISCONNECTED to Ended.LOST, w.shown.last())
        assertTrue("never says connecting after the drop", w.shown.dropWhile { it.second != Ended.LOST }.none { it.first == Link.CONNECTING })
    }

    @Test
    fun aHeadsetThatWentSilentIsDialledAgainAndShownAsSuch() = runTest {
        val w = World(this, outcomes = mutableListOf(Outcome(Ended.SILENT, answered = true)))
        val run = launch { w.connector.run() }
        advanceTimeBy(3_150)
        assertEquals(listOf(0L, 3_100L), w.dials)
        assertEquals(Link.CONNECTING to Ended.SILENT, w.shown.last())
        run.cancel()
    }

    @Test
    fun aChannelNobodyAnswersOnIsNotDialledForever() = runTest {
        val w = World(this, outcomes = MutableList(20) { Outcome(Ended.SILENT, answered = false) })
        w.connector.run()
        assertEquals(4, w.dials.size)
        assertEquals(Link.DISCONNECTED to Ended.SILENT, w.shown.last())
    }

    @Test
    fun aPhoneTheUserDisconnectedStaysDisconnected() = runTest {
        val w = World(this, outcomes = mutableListOf(Outcome(Ended.LOST, answered = true, sentAway = true)))
        w.connector.request()
        w.connector.run()
        assertEquals("Android may still report the audio link", 1, w.dials.size)
        assertEquals(Link.DISCONNECTED to Ended.SENT_AWAY, w.shown.last())
    }

    @Test
    fun withoutBluetoothNothingHappens() = runTest {
        val w = World(this, outcomes = mutableListOf(refused))
        w.usable = false
        w.connector.run()
        assertTrue(w.dials.isEmpty())
        assertEquals(listOf(Link.DISCONNECTED to null), w.shown)
    }
}
