const base = "https://jitpack.io/com/github/ArtifexSoftware/mupdf-android-fitz/1.27.1/";
for (const f of ["mupdf-android-fitz-1.27.1.pom", "mupdf-android-fitz-1.27.1.aar", "mupdf-android-fitz-1.27.1.module"]) {
  try {
    const r = await fetch(base + f, {method: "HEAD"});
    console.log(r.status, f, r.headers.get("content-length"));
  } catch(e) { console.log("ERR", f, e.message); }
}
