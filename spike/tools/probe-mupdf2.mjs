const urls = [
 "https://repo1.maven.org/maven2/com/artifex/mupdf/maven-metadata.xml",
 "https://repo1.maven.org/maven2/com/artifex/mupdf/fitz/maven-metadata.xml",
 "https://jitpack.io/api/builds/com.github.ArtifexSoftware/mupdf-android-fitz",
];
for (const u of urls) {
  try {
    const r = await fetch(u);
    const t = await r.text();
    console.log(r.status, u);
    console.log("  " + t.slice(0, 300).replace(/\s+/g, " "));
  } catch(e) {
    console.log("ERR", u, "|", e.name, "|", e.message, "|", e.cause && e.cause.code);
  }
}
