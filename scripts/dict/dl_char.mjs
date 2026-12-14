import fs from 'fs';
import https from 'https';
const url = 'https://raw.githubusercontent.com/mapull/chinese-dictionary/main/character/char_detail.json';
const out = '.tmp/dict/char_detail.json';
https.get(url, r => {
  if (r.statusCode !== 200) { console.log('status', r.statusCode); process.exit(1); }
  const f = fs.createWriteStream(out);
  r.pipe(f);
  f.on('finish', () => console.log('done', (fs.statSync(out).size/1048576).toFixed(1) + 'MB'));
}).on('error', e => { console.log('err', e.message); process.exit(1); });
