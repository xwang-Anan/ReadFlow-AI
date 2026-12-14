const urls = [
 "https://repo1.maven.org/maven2/com/artifex/mupdf/maven-metadata.xml",
 "https://repo1.maven.org/maven2/com/artifex/mupdf/fitz/maven-metadata.xml",
 "https://repo1.maven.org/maven2/com/artifex/mupdf-android-fitz/maven-metadata.xml",
 "https://repo1.maven.org/maven2/com/artifex/mupdf-android-viewer/maven-metadata.xml",
 "https://jitpack.io/api/builds/com.github.ArtifexSoftware/mupdf-android-fitz",
 "https://repo1.maven.org/maven2/io/legere/pdfiumandroid/maven-metadata.xml",
];
for (const u of urls) {
  try {
    const r = await fetch(u, {signal: AbortSignal.timeout(12000)});
    let extra = "";
    if (r.ok) {
      const t = await r.text();
      const vs = [...t.matchAll(/<version>([^<]+)<\/version>/g)].map(m=>m[1]).slice(-4);
      if (vs.length) extra = " versions=" + vs.join(",");
    }
    console.log(r.status, u.replace("https://",""), extra);
  } catch(e) { console.log("ERR", u.replace("https://",""), e.name); }
}
