// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.sony

/** Readable lines for the log: each message's command by Sony's name (data/sony/commands.json), then its bytes. */
public object SonyNames {
    /** One message of table [table] (1 or 2) in table set [tableSet], as a log line's text. */
    public fun describe(tableSet: Int, table: Int, payload: ByteArray): String {
        if (payload.isEmpty()) return "(empty)"
        val names = when {
            tableSet == 1 && table == 1 -> SonyCommand.Set1.NAMES
            tableSet == 1 -> SonyCommand.Set1Table2.NAMES
            table == 1 -> SonyCommand.Set2.NAMES
            else -> SonyCommand.Set2Table2.NAMES
        }
        val command = payload[0].toInt() and 0xFF
        val name = names[command] ?: "0x%02X".format(command)
        val prefix = if (table == 2) "T2 " else ""
        return prefix + name + " " + payload.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
    }
}
