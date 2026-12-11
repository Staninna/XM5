#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Writes app/src/main/kotlin/io/github/staninna/xm5/sony/SonyTables.kt from Sony's data in PairFree
# (data/sony/commands.json, functions.json, eq_presets.json). A Python port of PairFree's Gradle task
# `GenerateSonyTables` (android/protocol/tables.gradle.kts), without the model table XM5 does not use.
#
# The JSON files are kept in app/src/test/resources/sony/ so the unit tests check the Kotlin against them.
# To take in a newer PairFree: copy its data/sony/*.json there, run this script, and review the diff.
#
#   python3 -I tools/gen_sony_tables.py app/src/test/resources/sony app/src/main/kotlin/io/github/staninna/xm5/sony/SonyTables.kt

import json
import sys
from pathlib import Path


def hex2(v: int) -> str:
    return "0x" + format(v, "02X")


def main(data_dir: str, out_file: str) -> None:
    data = Path(data_dir)
    commands = json.loads((data / "commands.json").read_text())
    functions = json.loads((data / "functions.json").read_text())
    presets = json.loads((data / "eq_presets.json").read_text())

    out = []
    w = out.append
    w("// Generated from PairFree's data/sony by tools/gen_sony_tables.py (a port of PairFree's generateSonyTables). Do not edit.")
    w("// SPDX-License-Identifier: GPL-3.0-or-later")
    w("package io.github.staninna.xm5.sony")
    w("")
    services = commands["services"]
    types = commands["data_types"]
    w("/** Sony's services and data types (data/sony/commands.json). */")
    w("public object SonyWire {")
    w("    /** The RFCOMM service of table set 1. */")
    w(f'    public const val SET1_SERVICE: String = "{services["set1"]}"')
    w("    /** The RFCOMM service of table set 2. */")
    w(f'    public const val SET2_SERVICE: String = "{services["set2"]}"')
    w("    /** Sony's GATT service of table set 2 (TANDEM_V2_HPC_SERVICE), used while LE Audio is on: frames are written to [GATT_WRITE] in chunks of the length [GATT_LENGTH] gives and come back as notifications of [GATT_NOTIFY]. */")
    w(f'    public const val GATT_SERVICE: String = "{services["gatt_service"]}"')
    w(f'    public const val GATT_WRITE: String = "{services["gatt_write"]}"')
    w(f'    public const val GATT_NOTIFY: String = "{services["gatt_notify"]}"')
    w(f'    public const val GATT_LENGTH: String = "{services["gatt_length"]}"')
    w(f"    public const val ACK: Int = {hex2(types['ack'])}")
    w("    /** The data type of table 1's messages. */")
    w(f"    public const val TABLE1: Int = {hex2(types['table1'])}")
    w("    /** The data type of table 2's messages. */")
    w(f"    public const val TABLE2: Int = {hex2(types['table2'])}")
    w("}")
    w("")
    objects = {"set1_table1": "Set1", "set1_table2": "Set1Table2", "set2_table1": "Set2", "set2_table2": "Set2Table2"}
    w("/** Sony's command numbers (data/sony/commands.json), one object per table: Set1 and Set2 are table 1 of each set. */")
    w("public object SonyCommand {")
    for key, obj in objects.items():
        rows = commands["tables"][key]["commands"]
        w(f"    public object {obj} {{")
        for c in rows:
            w(f"        public const val {c['name']}: Int = {hex2(c['number'])}")
        never = ", ".join(hex2(c["number"]) for c in rows if c.get("never_send") is True)
        w("        /** Commands never sent: firmware update, test and logs. */")
        w(f"        public val NEVER_SEND: Set<Int> = setOf({never})")
        names = ", ".join(f'{hex2(c["number"])} to "{c["name"]}"' for c in rows)
        w(f"        public val NAMES: Map<Int, String> = mapOf({names})")
        w("    }")
    w("}")
    w("")
    w("/** The functions earbuds list in their reply to CONNECT_GET_SUPPORT_FUNCTION (data/sony/functions.json). */")
    w("public object SonyFunction {")
    for key, obj in (("set1", "Set1"), ("set2_table1", "Set2"), ("set2_table2", "Set2Table2")):
        rows = functions[key]
        w(f"    public object {obj} {{")
        for f in rows:
            w(f"        public const val {f['name']}: Int = {hex2(f['code'])}")
        names = ", ".join(f'{hex2(f["code"])} to "{f["name"]}"' for f in rows)
        w(f"        public val NAMES: Map<Int, String> = mapOf({names})")
        w("    }")
    w("}")
    w("")
    w("/** Sony's EQ presets by id (data/sony/eq_presets.json). */")
    w("internal val SONY_EQ_PRESETS: List<SonyEqPreset> = listOf(")
    for e in presets["presets"]:
        custom = "true" if e.get("custom") is True else "false"
        w(f'    SonyEqPreset({hex2(e["id"])}, "{e["name"]}", "{e["label"]}", custom = {custom}),')
    w(")")
    w("")
    w("/** The preset id that names no preset, which set 1 sends with its own bands. */")
    w(f"internal const val SONY_EQ_UNSPECIFIED: Int = {hex2(presets['unspecified'])}")
    Path(out_file).write_text("\n".join(out) + "\n")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
