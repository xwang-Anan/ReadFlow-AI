import io, json, os, re, sqlite3, sys
sys.stdout.reconfigure(encoding="utf-8")

DET = ".tmp/dict/char_detail.json"
OLD = "spike/app/src/main/assets/cidian.db"
OUT = "spike/app/src/main/assets/cidian_new.db"

OPEN, CLOSE = "(（[〔", ")）]〕"
def drop_brackets(t):
    out, depth = [], 0
    for ch in t:
        if ch in OPEN:
            depth += 1
        elif ch in CLOSE:
            depth = max(0, depth - 1)
        elif depth == 0:
            out.append(ch)
    return "".join(out)

def concise(d, max_len=44):
    prons = d.get("pronunciations") or []
    if not prons:
        return ""
    benyi = None
    for e in prons[0].get("explanations") or []:
        m = re.search(r"本义[:：]([^。；)）]+)", e.get("content") or "")
        if m:
            benyi = m.group(1).strip()
            break
    senses = []
    for e in prons[0].get("explanations") or []:
        c = (e.get("content") or "").strip()
        if not c:
            continue
        if benyi:
            c = c.replace("同本义", benyi)
        c = drop_brackets(c)
        c = re.sub(r"〈[^〉]{1,3}〉", "", c)
        for s in re.split(r"[。；;]", c):
            s = re.sub(r"\s+", "", s).strip("，,、 ")
            if len(s) < 2 or s in senses:
                continue
            senses.append(s)
            if len("；".join(senses)) >= max_len or len(senses) >= 2:
                break
        if len("；".join(senses)) >= max_len or len(senses) >= 2:
            break
    return "；".join(senses)[:max_len]

raw = io.open(DET, encoding="utf-8").read().strip()
arr = json.loads("[" + raw.rstrip(",") + "]")

if os.path.exists(OUT):
    os.remove(OUT)
db = sqlite3.connect(OUT)
db.execute("PRAGMA journal_mode=OFF")
db.execute("CREATE TABLE chars(w TEXT PRIMARY KEY, pinyin TEXT, radical TEXT, strokes TEXT, explain TEXT)")
db.execute("CREATE TABLE words(w TEXT PRIMARY KEY, pinyin TEXT, explain TEXT)")

rows, seen = [], set()
for d in arr:
    ch = (d.get("char") or "").strip()
    if len(ch) != 1 or ch in seen:
        continue
    seen.add(ch)
    prons = d.get("pronunciations") or []
    py = (prons[0].get("pinyin") if prons else "") or ""
    rows.append((ch, py, "", str(d.get("strokes") or ""), concise(d)))
db.executemany("INSERT OR REPLACE INTO chars VALUES(?,?,?,?,?)", rows)
print("单字条目:", len(rows))

old = sqlite3.connect(OLD)
wcount = old.execute("SELECT COUNT(*) FROM words").fetchone()[0]
print("复制词语:", wcount)
for r in old.execute("SELECT w,pinyin,explain FROM words"):
    db.execute("INSERT OR REPLACE INTO words VALUES(?,?,?)", r)

db.commit()
db.execute("VACUUM")
db.close()

n = sqlite3.connect(OUT)
avg = n.execute("SELECT AVG(LENGTH(explain)) FROM chars").fetchone()[0]
mx = n.execute("SELECT MAX(LENGTH(explain)) FROM chars").fetchone()[0]
print("释义平均 %.0f 字 / 最长 %d 字" % (avg, mx))
print("文件大小: %.1f MB" % (os.path.getsize(OUT)/1048576))
