import sys
import os

PDF = r"C:\Users\Wang Xin\Documents\xwechat_files\oceandeeplancer_e35f\msg\file\2026-11\鲁滨孙漂流记.pdf"

try:
    import fitz  # PyMuPDF
except Exception as exc:  # pragma: no cover
    print("NO_PYMUPDF", exc)
    sys.exit(0)

doc = fitz.open(PDF)
print("pages:", doc.page_count)
page = doc[11]
print("page size:", page.rect)
print("-" * 60)

d = page.get_text("dict")
for bi, block in enumerate(d["blocks"]):
    if block.get("type") != 0:
        print(f"[block {bi}] IMAGE bbox={block['bbox']}")
        continue
    print(f"[block {bi}] bbox={tuple(round(v, 1) for v in block['bbox'])}")
    for line in block["lines"]:
        spans = line["spans"]
        text = "".join(s["text"] for s in spans)
        sizes = sorted({round(s["size"], 1) for s in spans})
        colors = sorted({s["color"] for s in spans})
        fonts = sorted({s["font"] for s in spans})
        lb = tuple(round(v, 1) for v in line["bbox"])
        print(f"   line bbox={lb} size={sizes} color={[hex(c) for c in colors]} font={fonts}")
        print(f"        text={text[:60]!r}")

out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".tmp", "page12.png")
out = os.path.abspath(out)
os.makedirs(os.path.dirname(out), exist_ok=True)
pix = page.get_pixmap(dpi=150)
pix.save(out)
print("rendered:", out, pix.width, "x", pix.height)
