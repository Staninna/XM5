// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from PairFree's SonyTest.kt (SonyProtocolTest; https://github.com/Omega-Destroyer/PairFree, GPL-3.0-or-later,
// commit 401e377, android/protocol/src/test/kotlin/io/github/omegadestroyer/pairfree/protocol/sony/SonyTest.kt):
// JUnit 4 and org.json in place of JUnit 5 and kotlinx.serialization; the model table's test is left out.

package io.github.staninna.xm5.sony

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

internal fun load(name: String): JSONObject =
    JSONObject(requireNotNull(SonyProtocolTest::class.java.getResource("/sony/$name")) { name }.readText())

internal fun hex(s: String): ByteArray = s.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

internal fun message(vararg bytes: Int, table: Int = 1, seq: Int = 0) =
    SonyMessage(if (table == 2) SonyWire.TABLE2 else SonyWire.TABLE1, seq, ByteArray(bytes.size) { bytes[it].toByte() })

internal fun out(vararg bytes: Int, table: Int = 1) = SonyOut(table, ByteArray(bytes.size) { bytes[it].toByte() })

private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

/** The frame, the tables and the presets, against Sony's app's constants and Gadgetbridge's notes. */
class SonyProtocolTest {
    private val vectors = load("test_vectors.json")

    @Test
    fun acknowledgementsAreSonysOwn() {
        for (case in vectors.getJSONArray("acks").objects()) {
            assertArrayEquals(hex(case.getString("frame")), SonyFrame.ack(case.getInt("received_seq")))
        }
    }

    @Test
    fun framesEscapeAndRoundTrip() {
        val payload = byteArrayOf(0x3C, 0x3D, 0x3E, 0x01, 0x10)
        val frame = SonyFrame.build(SonyWire.TABLE1, 1, payload)
        assertEquals(0x3E, frame.first().toInt())
        assertEquals(0x3C, frame.last().toInt())
        // Inside, none of the three special bytes appears unescaped.
        val inside = frame.copyOfRange(1, frame.size - 1).toList()
        assertTrue(inside.none { it == 0x3C.toByte() || it == 0x3E.toByte() })
        assertTrue(inside.windowed(2).any { it == listOf(0x3D.toByte(), 0x2C.toByte()) })
        val parsed = SonyParser().feed(frame).single()
        assertEquals(SonyWire.TABLE1, parsed.dataType)
        assertEquals(1, parsed.seq)
        assertArrayEquals(payload, parsed.payload)
    }

    @Test
    fun theParserWaitsForWholeFramesAndDropsBadOnes() {
        val a = SonyFrame.build(SonyWire.TABLE1, 0, byteArrayOf(0x01, 0x00, 0x40, 0x10))
        val b = SonyFrame.build(SonyWire.TABLE2, 1, byteArrayOf(0x47, 0x01, 0x01, 0x01))
        val bad = a.copyOf().also { it[it.size - 2] = (it[it.size - 2] + 1).toByte() }
        val p = SonyParser()
        assertTrue(p.feed(a.copyOfRange(0, 5)).isEmpty())
        assertEquals("the bad checksum is dropped", 1, p.feed(a.copyOfRange(5, a.size) + bad + b.copyOfRange(0, 3)).size)
        assertEquals(listOf(SonyWire.TABLE2), p.feed(b.copyOfRange(3, b.size)).map { it.dataType })
        assertEquals(0, p.pending)
    }

    @Test
    fun theLinkAlternatesSequenceNumbers() {
        val link = SonyLink()
        assertEquals(0, SonyParser().feed(link.frame(out(0x00, 0x00))).single().seq)
        assertFalse("an ACK with the same number is stale", link.acked(SonyMessage(SonyWire.ACK, 0, ByteArray(0))))
        assertTrue(link.acked(SonyMessage(SonyWire.ACK, 1, ByteArray(0))))
        assertEquals(1, SonyParser().feed(link.frame(out(0x04, 0x01))).single().seq)
        val (ack, fresh) = link.received(message(0x01, 0x00, 0x40, 0x10, seq = 0))
        assertArrayEquals(SonyFrame.ack(0), ack)
        assertTrue(fresh)
        assertFalse("a resend is not handled twice", link.received(message(0x01, 0x00, 0x40, 0x10, seq = 0)).second)
    }

    @Test
    fun theFirstReplySaysTheTableSet() {
        for (case in vectors.getJSONArray("first_replies").objects()) {
            // Start from the other set: the reply's length decides.
            val expected = case.getInt("table_set")
            val s = Xm5Session(3 - expected)
            s.receive(SonyMessage(SonyWire.TABLE1, 0, hex(case.getString("payload"))))
            assertEquals(case.getString("model"), expected, s.tableSet)
            // Set 2 also asks table 2 for its functions.
            val table2 = if (expected == 2) listOf(out(0x06, 0x00, table = 2)) else emptyList()
            assertEquals(listOf(out(0x04, 0x01), out(0x04, 0x02), out(0x06, 0x00)) + table2, s.takeOutbox())
        }
    }

    @Test
    fun theGeneratedTablesMatchTheData() {
        val tables = load("commands.json").getJSONObject("tables")
        val objects = mapOf(
            "set1_table1" to SonyCommand.Set1.NAMES,
            "set1_table2" to SonyCommand.Set1Table2.NAMES,
            "set2_table1" to SonyCommand.Set2.NAMES,
            "set2_table2" to SonyCommand.Set2Table2.NAMES,
        )
        for ((key, names) in objects) {
            val rows = tables.getJSONObject(key).getJSONArray("commands").objects()
            assertEquals(key, rows.associate { it.getInt("number") to it.getString("name") }, names)
        }
        val functions = load("functions.json")
        for ((key, names) in mapOf("set1" to SonyFunction.Set1.NAMES, "set2_table1" to SonyFunction.Set2.NAMES, "set2_table2" to SonyFunction.Set2Table2.NAMES)) {
            assertEquals(key, functions.getJSONArray(key).objects().associate { it.getInt("code") to it.getString("name") }, names)
        }
        // The commands read through set 1's constants; set 2 numbers them alike.
        for (name in listOf(
            "CONNECT_GET_PROTOCOL_INFO", "CONNECT_RET_DEVICE_INFO", "CONNECT_RET_SUPPORT_FUNCTION", "NCASM_GET_PARAM",
            "NCASM_RET_PARAM", "NCASM_SET_PARAM", "NCASM_NTFY_PARAM", "EQEBB_GET_CAPABILITY", "EQEBB_RET_CAPABILITY", "EQEBB_GET_PARAM",
            "EQEBB_RET_PARAM", "EQEBB_SET_PARAM", "EQEBB_NTFY_PARAM", "EQEBB_GET_EXTENDED_INFO", "EQEBB_RET_EXTENDED_INFO",
            "SYSTEM_GET_PARAM", "SYSTEM_RET_PARAM", "SYSTEM_SET_PARAM", "SYSTEM_NTFY_PARAM",
        )) {
            val one = SonyCommand.Set1.NAMES.entries.single { it.value == name }.key
            assertEquals(name, name, SonyCommand.Set2.NAMES[one])
        }
        // Firmware update is never sent.
        assertTrue(SonyCommand.Set2.UPDT_SET_PARAM in SonyCommand.Set2.NEVER_SEND)
        assertFalse(Xm5Session(2).allowed(out(SonyCommand.Set2.UPDT_SET_PARAM, 0)))
        assertTrue(Xm5Session(2).allowed(out(0x66, 0x17)))
    }

    @Test
    fun presetsComeFromTheData() {
        val presets = load("eq_presets.json").getJSONArray("presets").objects()
        assertEquals(presets.map { it.getInt("id") }, SonyEqs.ALL.map { it.id })
        assertEquals(presets.map { it.optBoolean("custom", false) }, SonyEqs.ALL.map { it.custom })
        assertEquals("Bright", SonyEqs.of(0x10)?.label)
        assertTrue(SonyEqs.of(0xA0)!!.custom)
        assertTrue("FF names no preset", presets.none { it.getInt("id") == SONY_EQ_UNSPECIFIED })
    }
}
