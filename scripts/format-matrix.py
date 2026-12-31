#!/usr/bin/env python3
"""Writes FORMAT_SUPPORT_MATRIX.md from the app's own format table and the results of the last emulator run.
Usage: scripts/format-matrix.py path/to/routes.csv path/to/compression.csv path/to/samples"""
import csv, os, re, sys
from collections import OrderedDict, defaultdict
routes, comp, samples = sys.argv[1:4]
src = open('engine/src/main/java/com/omnifile/engine/Format.kt', encoding='utf-8').read()
rows = [l.split('|') for l in re.search(r'TABLE = """\n(.*?)"""', src, re.S).group(1).strip().splitlines()]
names = dict(re.findall(r'(PDF|DOC|SHEET|SLIDE|IMAGE|VIDEO|AUDIO|ARCHIVE|CODE|OTHER)\("([^"]+)"\)', src))
to = defaultdict(set)
for r in csv.DictReader(open(routes, encoding='utf-8')):
    if r['result'] == 'ok': to[r['from']].add(r['to'].upper())
byext = {e: r[0] for r in rows for e in r[2].split(',')}
def fmt(name):
    n = name.lower()
    return next((byext[n[i + 1:]] for i, c in enumerate(n) if c == '.' and n[i + 1:] in byext), None)
seen = {fmt(f) for f in os.listdir(samples)}
small = {fmt(r['file']) for r in csv.DictReader(open(comp, encoding='utf-8')) if r['after']}
word = {'F': 'Yes', 'P': 'Partly', 'N': 'No'}
def status(r):
    if r[5] == 'N': return 'Unsupported'
    if r[0] not in seen: return 'Experimental'
    return 'Verified' if r[5] == 'F' and r[6] == 'F' else 'Partial'
groups = OrderedDict()
for r in rows: groups.setdefault(r[4], []).append(r)
count = defaultdict(int)
for r in rows: count[status(r)] += 1
out = ['# Format support', '', 'Version 0.11.0. Written by `scripts/format-matrix.py` from the app\'s own format table and the last emulator run, so it can\'t drift from the code.', '',
 '| Status | Meaning | Formats |', '|---|---|---|',
 f'| Verified | A real sample was opened on the Android 14 emulator, and the format is offered for viewing and editing without a known gap | {count["Verified"]} |',
 f'| Partial | A real sample was opened, but viewing or editing is limited. The last column says how | {count["Partial"]} |',
 f'| Experimental | The code handles it, but no real sample was tested | {count["Experimental"]} |',
 f'| Unsupported | Only file details are shown | {count["Unsupported"]} |', '',
 'No format has been tested on a physical phone. "Verified" describes the samples that were used, not every file of that type.', '',
 '"Converts to" lists only routes that were run and whose result was reopened and checked. "Compressed" marks types with a checked result from the compression run. "–" means not tested, or not offered.', '']
for g, rs in groups.items():
    out += [f'## {names[g]}', '', '| Format | Extensions | Status | Opens | Edits | Converts to | Compressed | What to know |', '|---|---|---|---|---|---|---|---|']
    for r in rs: out.append(f'| {r[1]} | {r[2].replace(",", ", ")} | {status(r)} | {word[r[5]]} | {word[r[6]]} | {", ".join(sorted(to[r[0]])) or "–"} | {"Yes" if r[0] in small else "–"} | {r[7] if len(r) > 7 else ""} |')
    out.append('')
open('FORMAT_SUPPORT_MATRIX.md', 'w', encoding='utf-8').write('\n'.join(out).rstrip() + '\n')
print(dict(count))
