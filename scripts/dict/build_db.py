import io
import json
import os
import sqlite3
import sys

SRC = r"D:\ videog coding\ReadFlow AI\.tmp\dict"
OUT = r"D:\ videog coding\ReadFlow AI\spike\app\src\main\assets\cidian.db"

os.makedirs(os.path.dirname(OUT), exist_ok=True)
if os.path.exists(OUT):
    os.remove(OUT)

db = sqlite3.connect(OUT)
db.execute("PRAGMA journal_mode=OFF")
db.execute("PRAGMA synchronous=OFF")
db.execute(
    """CREATE TABLE chars(
        w TEXT PRIMARY KEY,
        pinyin TEXT,
        radical TEXT,
        strokes TEXT,
        explain TEXT
    )"""
)
db.execute("CREATE TABLE words(w TEXT PRIMARY KEY, pinyin TEXT, explain TEXT)")


def clip(s, n):
    if not s:
        return ""
    s = " ".join(str(s).replace("\r", "\n").split("\n")).strip()
    s = " ".join(s.split())
    return s[:n]


words = json.load(io.open(os.path.join(SRC, "word.json"), encoding="utf-8"))
rows = []
for it in words:
    w = it.get("word") or it.get("ci") or ""
    if not w:
        continue
    rows.append(
        (
            w,
            clip(it.get("pinyin") or it.get("oldword") or "", 60),
            clip(it.get("radicals") or "", 20),
            clip(it.get("strokes") or "", 10),
            clip(it.get("explanation") or it.get("more") or "", 420),
        )
    )
db.executemany("INSERT OR REPLACE INTO chars VALUES (?,?,?,?,?)", rows)
print("chars", len(rows), flush=True)

ci = json.load(io.open(os.path.join(SRC, "ci.json"), encoding="utf-8"))
rows2 = []
for it in ci:
    w = it.get("ci") or it.get("word") or ""
    if not w or len(w) < 2:
        continue
    rows2.append((w, clip(it.get("pinyin") or "", 60), clip(it.get("explanation") or "", 200)))
db.executemany("INSERT OR REPLACE INTO words VALUES (?,?,?)", rows2)
print("words", len(rows2), flush=True)

db.commit()
db.execute("VACUUM")
db.close()
print("size", round(os.path.getsize(OUT) / 1048576, 1), "MB")
