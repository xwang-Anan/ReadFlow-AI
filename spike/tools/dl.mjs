import { createWriteStream } from "node:fs";
import { Readable, Transform } from "node:stream";
import { pipeline } from "node:stream/promises";

const [url, out] = process.argv.slice(2);
if (!url || !out) {
  console.error("usage: node dl.mjs <url> <out>");
  process.exit(2);
}

const res = await fetch(url, { redirect: "follow" });
if (!res.ok) {
  console.error(`HTTP ${res.status} ${res.statusText} for ${url}`);
  process.exit(1);
}

const total = Number(res.headers.get("content-length") ?? 0);
let received = 0;
let lastReport = 0;

const meter = new Transform({
  transform(chunk, _enc, cb) {
    received += chunk.length;
    const mb = received / (1024 * 1024);
    if (mb - lastReport >= 40) {
      lastReport = mb;
      console.log(`  ${out.split(/[\\/]/).pop()} ${mb.toFixed(0)}MB / ${(total / 1048576).toFixed(0)}MB`);
    }
    cb(null, chunk);
  },
});

await pipeline(Readable.fromWeb(res.body), meter, createWriteStream(out));
console.log(`OK ${out} ${(received / 1048576).toFixed(1)}MB expected=${total ? (total / 1048576).toFixed(1) + "MB" : "?"}`);
