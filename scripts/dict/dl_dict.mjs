import fs from "node:fs";
import path from "node:path";

const base = "https://raw.githubusercontent.com/pwxcoo/chinese-xinhua/master/data/";
const dir = "D:\\ videog coding\\ReadFlow AI\\.tmp\\dict";

for (const name of ["word.json", "ci.json"]) {
  const dst = path.join(dir, name);
  if (fs.existsSync(dst) && fs.statSync(dst).size > 1_000_000) {
    console.log("skip", name, fs.statSync(dst).size);
    continue;
  }
  const t0 = Date.now();
  process.stdout.write(`downloading ${name} ... `);
  const res = await fetch(base + name);
  if (!res.ok) throw new Error(`${name}: HTTP ${res.status}`);
  const buf = Buffer.from(await res.arrayBuffer());
  fs.writeFileSync(dst, buf);
  console.log(
    `${(buf.length / 1048576).toFixed(1)} MB in ${((Date.now() - t0) / 1000).toFixed(1)}s`,
  );
}
