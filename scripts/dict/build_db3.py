import io, json, os, re, sqlite3, sys
sys.stdout.reconfigure(encoding="utf-8")

DET = ".tmp/dict/char_detail.json"
OLD = "spike/app/src/main/assets/cidian.db"
OUT = "spike/app/src/main/assets/cidian_new.db"

OPEN, CLOSE = "(（[〔", ")）]〕"
def drop_brackets(t):
    out, depth = [], 0
    for ch in t:
        if ch in OPEN: depth += 1
        elif ch in CLOSE: depth = max(0, depth - 1)
        elif depth == 0: out.append(ch)
    return "".join(out)

def concise(d, max_len=48):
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
        if not c: continue
        if benyi: c = c.replace("同本义", benyi)
        c = drop_brackets(c)
        c = re.sub(r"〈[^〉]{1,3}〉", "", c)
        c = re.split(r"注[:：]", c)[0]
        for s in re.split(r"[。；;]", c):
            s = re.sub(r"\s+", "", s).strip("，,、 ")
            if len(s) < 2 or s in senses: continue
            senses.append(s)
            if len("；".join(senses)) >= max_len or len(senses) >= 3: break
        if len("；".join(senses)) >= max_len or len(senses) >= 3: break
    out = "；".join(senses)[:max_len]
    if not out or len(out) < 4:
        fb = drop_brackets((prons[0].get("explanations") or [{}])[0].get("content") or "")
        fb = re.sub(r"\s+", "", fb).strip("。；，, ")
        fb = re.split(r"注[:：]", fb)[0]
        out = out or fb[:max_len]
    return out

raw = io.open(DET, encoding="utf-8").read().strip()
arr = json.loads("[" + raw.rstrip(",") + "]")

if os.path.exists(OUT): os.remove(OUT)
db = sqlite3.connect(OUT)
db.execute("PRAGMA journal_mode=OFF")
db.execute("CREATE TABLE chars(w TEXT PRIMARY KEY, pinyin TEXT, radical TEXT, strokes TEXT, explain TEXT)")
db.execute("CREATE TABLE words(w TEXT PRIMARY KEY, pinyin TEXT, explain TEXT)")

rows, seen, empty = [], set(), 0
for d in arr:
    ch = (d.get("char") or "").strip()
    if len(ch) != 1 or ch in seen: continue
    seen.add(ch)
    prons = d.get("pronunciations") or []
    py = (prons[0].get("pinyin") if prons else "") or ""
    tx = concise(d)
    if not tx: empty += 1
    rows.append((ch, py, "", str(d.get("strokes") or ""), tx))
db.executemany("INSERT OR REPLACE INTO chars VALUES(?,?,?,?,?)", rows)

old = sqlite3.connect(OLD)
for r in old.execute("SELECT w,pinyin,explain FROM words"):
    db.execute("INSERT OR REPLACE INTO words VALUES(?,?,?)", r)
db.commit(); db.execute("VACUUM"); db.close()
print("单字 %d（空释义 %d）/ 文件 %.1fMB" % (len(rows), empty, os.path.getsize(OUT)/1048576))

n = sqlite3.connect(OUT)
print("平均 %.0f 字 / 最长 %d" % (n.execute("SELECT AVG(LENGTH(explain)), MAX(LENGTH(explain)) FROM chars").fetchone()[0],
                                   n.execute("SELECT MAX(LENGTH(explain)) FROM chars").fetchone()[0]))
for ch in ["罐","狼","航","慧","海","盔"]:
    r = n.execute("SELECT explain FROM chars WHERE w=?", (ch,)).fetchone()
    print(ch, ":", r[0] if r else "缺")
