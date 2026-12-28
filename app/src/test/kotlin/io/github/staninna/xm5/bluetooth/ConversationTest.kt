// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.bluetooth

import io.github.staninna.xm5.sony.SonyFrame
import io.github.staninna.xm5.sony.SonyParser
import io.github.staninna.xm5.sony.SonyWire
import io.github.staninna.xm5.sony.Xm5Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch

/** A headset on the other end of the link: acknowledges what it is told to and answers from a script. */
private class FakeHeadset(private val acknowledge: Boolean, private val answers: Map<String, List<String>> = emptyMap()) : ControlLink {
    val incoming = Channel<ByteArray>(Channel.UNLIMITED)
    val sent = mutableListOf<String>()
    var closed = false
    private val parser = SonyParser()
    private var seq = 0

    override suspend fun connect() = Unit

    override suspend fun send(frame: ByteArray) {
        for (m in parser.feed(frame)) {
            if (m.dataType == SonyWire.ACK) continue
            // Table 2 messages are marked; the script answers table 1 only.
            val hex = (if (m.dataType == SonyWire.TABLE1) "" else "T2 ") + m.payload.joinToString(" ") { "%02x".format(it) }
            sent += hex
            if (!acknowledge) continue
            incoming.trySend(SonyFrame.ack(m.seq))
            for (reply in answers[hex].orEmpty()) {
                val bytes = reply.split(" ").map { it.toInt(16).toByte() }.toByteArray()
                incoming.trySend(SonyFrame.build(SonyWire.TABLE1, seq, bytes))
                seq = 1 - seq
            }
        }
    }

    override fun reads(): Flow<ByteArray> = incoming.receiveAsFlow()

    override fun close() {
        closed = true
        incoming.close()
    }
}

/** A headset that never speaks, on a channel like Android's: a read (or a write) blocks its thread until the channel closes. */
private class DeadLink(private val writesBlock: Boolean = false) : ControlLink {
    private val closed = CountDownLatch(1)
    val isClosed get() = closed.count == 0L

    override suspend fun connect() = Unit

    override suspend fun send(frame: ByteArray) {
        if (writesBlock) withContext(Dispatchers.IO) { block() }
    }

    override fun reads(): Flow<ByteArray> = flow<ByteArray> { block() }.flowOn(Dispatchers.IO)

    private fun block() {
        closed.await()
        throw IOException("socket closed")
    }

    override fun close() = closed.countDown()
}

class ConversationTest {
    private fun talkTo(link: ControlLink) = Conversation(link, Xm5Session(2), onState = {}, onSpeakToChat = {}, replyMs = 10, resends = 2)

    @Test
    fun aSilentHeadsetEndsTheConversationThoughTheReadStillWaits() = runBlocking {
        val link = DeadLink()
        val end = withTimeout(5_000) { runCatching { talkTo(link).run() } }
        assertTrue("${end.exceptionOrNull()}", end.exceptionOrNull() is SilentHeadsetException)
        assertTrue(link.isClosed)
    }

    @Test
    fun aWriteThatNeverReturnsEndsItToo() = runBlocking {
        val link = DeadLink(writesBlock = true)
        val end = withTimeout(5_000) { runCatching { talkTo(link).run() } }
        assertTrue("${end.exceptionOrNull()}", end.exceptionOrNull() is SilentHeadsetException)
        assertTrue(link.isClosed)
    }

    @Test
    fun stoppingTheServiceClosesTheLinkThoughTheReadStillWaits() = runBlocking {
        val link = DeadLink()
        val c = Conversation(link, Xm5Session(2), onState = {}, onSpeakToChat = {})
        val run = launch { runCatching { c.run() } }
        delay(50)
        withTimeout(5_000) { run.cancelAndJoin() }
        assertTrue(link.isClosed)
    }

    @Test
    fun aMessageNeverAcknowledgedClosesTheChannelAfterElevenTries() = runTest {
        val link = FakeHeadset(acknowledge = false)
        val c = Conversation(link, Xm5Session(2), onState = {}, onSpeakToChat = {})
        val run = async { runCatching { c.run() } }
        advanceUntilIdle()
        assertTrue(run.await().exceptionOrNull() is IOException)
        assertEquals(List(11) { "00 00" }, link.sent)
        assertTrue(link.closed)
    }

    @Test
    fun theHandshakeReadsSpeakToChatAndReportsIt() = runTest {
        val link = FakeHeadset(
            acknowledge = true,
            answers = mapOf(
                "00 00" to listOf("01 00 03 00 00 00 00 00"),
                // Support functions: Speak-to-Chat (FC), version 0.
                "06 00" to listOf("07 00 01 fc 00"),
                "f6 0c" to listOf("f7 0c 00 01"),
            ),
        )
        val readings = mutableListOf<Boolean>()
        val c = Conversation(link, Xm5Session(2), onState = {}, onSpeakToChat = { readings += it }, pollMs = 1_000_000)
        val run = async { runCatching { c.run() } }
        // Let the handshake play out, then end the conversation by closing the channel.
        while (readings.isEmpty()) kotlinx.coroutines.yield()
        c.enqueue(c.session.setSpeakToChat(false))
        delay(10)
        link.incoming.close()
        advanceUntilIdle()
        assertTrue(run.await().isFailure)
        assertEquals(listOf("00 00", "04 01", "04 02", "06 00", "T2 06 00", "f6 0c", "f8 0c 01 01"), link.sent)
        assertEquals(listOf(true), readings)
    }
}
