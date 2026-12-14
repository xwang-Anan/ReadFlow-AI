import sys
from docx import Document
from docx.table import Table
from docx.text.paragraph import Paragraph


def iter_block_items(parent):
    from docx.oxml.ns import qn

    body = parent.element.body
    for child in body.iterchildren():
        if child.tag == qn("w:p"):
            yield Paragraph(child, parent)
        elif child.tag == qn("w:tbl"):
            yield Table(child, parent)


path = sys.argv[1]
doc = Document(path)
out = []
for block in iter_block_items(doc):
    if isinstance(block, Paragraph):
        text = block.text.strip()
        style = block.style.name if block.style is not None else ""
        if text:
            out.append(f"[{style}] {text}")
    else:
        out.append("=== TABLE ===")
        for row in block.rows:
            cells = [c.text.strip().replace("\n", " / ") for c in row.cells]
            out.append(" | ".join(cells))
        out.append("=== END TABLE ===")

text = "\n".join(out)
if len(sys.argv) > 2:
    with open(sys.argv[2], "w", encoding="utf-8") as fh:
        fh.write(text)
else:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    print(text)
