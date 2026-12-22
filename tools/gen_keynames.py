"""Regenerates app/src/main/java/io/zenithgnss/core/cfg/KeyNames.kt from pyubx2's key database.

    pip download --no-deps pyubx2 -d /tmp/p && unzip -o /tmp/p/pyubx2-*.whl -d /tmp/p/x
    python3 tools/gen_keynames.py /tmp/p/x/pyubx2/ubxtypes_configdb.py
"""
import re
import sys

src = open(sys.argv[1]).read()
rows = re.findall(r'"(CFG_[A-Z0-9_]+)":\s*\(\s*(0x[0-9a-fA-F]+)\s*,\s*([A-Z0-9]+)\s*\)', src)
seen = {}
for n, i, t in rows:
    seen.setdefault(int(i, 16), (n, t))
lines = [f"{i:08X} {t} {n.replace('_', '-', 2)}" for i, (n, t) in sorted(seen.items())]
half = len(lines) // 2
out = '''package io.zenithgnss.core.cfg

/**
 * Names and types of every CFG key known to u-blox interface descriptions (all generations, all products),
 * generated from pyubx2's ubxtypes_configdb.py (BSD-3-Clause, Steve Smith). Format per line: "ID TYPE NAME".
 * Regenerate with tools/gen_keynames.py.
 */
internal object KeyNames {
'''
for k, c in enumerate(["\n".join(lines[:half]), "\n".join(lines[half:])]):
    out += f'    private const val PART{k} = """\n{c}\n"""\n\n'
out += '''    /** id -> (name, type code) */
    val table: Map<Long, Pair<String, String>> by lazy {
        (PART0 + "\\n" + PART1).lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.associate { line ->
            val (id, type, name) = line.split(' ', limit = 3)
            id.toLong(16) to (name to type)
        }
    }
}
'''
open("app/src/main/java/io/zenithgnss/core/cfg/KeyNames.kt", "w").write(out)
print(len(lines), "keys")
