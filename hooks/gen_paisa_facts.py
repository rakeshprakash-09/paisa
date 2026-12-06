#!/usr/bin/env python3
"""Rewrite the AUTO block of paisa.md from the source tree. Prose outside the block is never touched."""
import re, pathlib
root = pathlib.Path(__file__).resolve().parent.parent
md = root / "paisa.md"
src = root / "app/src/com/paisa/app"
db = (src / "Db.kt").read_text()
man = (root / "app/AndroidManifest.xml").read_text()
build = (root / "build.sh").read_text()
files = sorted(src.glob("*.kt")) + sorted((root / "test").glob("*.kt")) + sorted((root / "test").glob("*.py"))
rows = "\n".join(f"- `{f.relative_to(root)}`: {len(f.read_text().splitlines())} lines" for f in files)
schema = re.search(r'"paisa_lite\.db", null, (\d+)\)', db).group(1)
tables = ", ".join(re.findall(r'CREATE TABLE (\w+)\(', db.split("override fun onUpgrade")[0]))
perms = ", ".join(re.findall(r'uses-permission android:name="android\.permission\.(\w+)"', man))
minsdk = re.search(r'--min-sdk-version (\d+)', build).group(1)
tgt = re.search(r'--target-sdk-version (\d+)', build).group(1)
block = f"""<!-- AUTO:BEGIN (written by hooks/gen_paisa_facts.py; do not edit) -->
- Database version: {schema}
- Tables: {tables}
- Permissions: {perms}
- Min SDK: {minsdk}. Target SDK: {tgt}.
{rows}
<!-- AUTO:END -->"""
t = md.read_text()
new = re.sub(r"<!-- AUTO:BEGIN.*?<!-- AUTO:END -->", lambda m: block, t, flags=re.S)
if new != t: md.write_text(new)
