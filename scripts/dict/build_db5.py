import io, json, os, re, sqlite3, sys
sys.stdout.reconfigure(encoding="utf-8")
DET = ".tmp/dict/char_detail.json"
OLD = "spike/app/src/main/assets/cidian.db"
NEW = "spike/app/src/main/assets/cidian_new.db"
OPEN, CLOSE = "(（[〔", ")）]〕"
def drop_brackets(t):
    out, depth = [], 0
    for ch in t:
        if ch in OPEN: depth += 1
        elif ch in CLOSE: depth = max(0, depth - 1)
        elif depth == 0: out.append(ch)
    return "".join(out)
def senses_of(exps, max_len=48, max_n=3):
    benyi = None
    for e in exps:
        m = re.search(r"本义[:：]([^。；)）]+)", e.get("content") or "")
        if m: benyi = m.group(1).strip(); break
    out = []
    for e in exps:
        c = (e.get("content") or "").strip()
        if not c: continue
        if benyi: c = c.replace("同本义", benyi)
        c = drop_brackets(c); c = re.sub(r"〈[^〉]{1,3}〉", "", c)
        c = re.split(r"注[:：]", c)[0]
        for s in re.split(r"[。；;]", c):
            s = re.sub(r"\s+", "", s).strip("，,、 ")
            if len(s) < 2 or s in out: continue
            out.append(s)
            if len("；".join(out)) >= max_len or len(out) >= max_n: break
        if len("；".join(out)) >= max_len or len(out) >= max_n: break
    return "；".join(out)[:max_len]
def concise(d):
    for p in d.get("pronunciations") or []:
        t = senses_of(p.get("explanations") or [])
        if t: return t
    return ""
def from_old(txt):
    if not txt: return ""
    cut = re.split(r"⒈", txt)
    s = cut[1] if len(cut) > 1 else txt
    s = drop_brackets(s)
    s = re.sub(r"[﹣-]", "", s)
    s = re.split(r"[。]", s)[0]
    s = re.sub(r"\s+", "", s).strip("，,、 ")
    return s[:40]
raw = io.open(DET, encoding="utf-8").read().strip()
arr = json.loads("[" + raw.rstrip(",") + "]")
old = sqlite3.connect(OLD)
oldx = {w: (e or "") for w, e in old.execute("SELECT w, explain FROM chars")}
if os.path.exists(NEW): os.remove(NEW)
db = sqlite3.connect(NEW)
db.execute("PRAGMA journal_mode=OFF")
db.execute("CREATE TABLE chars(w TEXT PRIMARY KEY, pinyin TEXT, radical TEXT, strokes TEXT, explain TEXT)")
db.execute("CREATE TABLE words(w TEXT PRIMARY KEY, pinyin TEXT, explain TEXT)")
rows, seen, fb = [], set(), 0
for d in arr:
    ch = (d.get("char") or "").strip()
    if len(ch) != 1 or ch in seen: continue
    seen.add(ch)
    prons = d.get("pronunciations") or []
    py = (prons[0].get("pinyin") if prons else "") or ""
    tx = concise(d)
    if not tx:
        tx = from_old(oldx.get(ch, "")); fb += 1
    rows.append((ch, py, "", str(d.get("strokes") or ""), tx))
db.executemany("INSERT OR REPLACE INTO chars VALUES(?,?,?,?,?)", rows)
for r in old.execute("SELECT w,pinyin,explain FROM words"):
    db.execute("INSERT OR REPLACE INTO words VALUES(?,?,?)", r)
db.commit(); db.execute("VACUUM"); db.close(); old.close()
n = sqlite3.connect(NEW)
print("单字 %d，回退 %d，空 %d，文件 %.1fMB，平均 %d 字" % (
    len(rows), fb,
    n.execute("SELECT COUNT(*) FROM chars WHERE explain=''").fetchone()[0],
    os.path.getsize(NEW)/1048576,
    n.execute("SELECT AVG(LENGTH(explain)) FROM chars").fetchone()[0]))
for ch in ["罐","狼","航","慧","海","盔","雾","滩"]:
    print(ch, ":", n.execute("SELECT explain FROM chars WHERE w=?", (ch,)).fetchone()[0])
