"""Build the ReadFlow AI review & execution plan document."""
import datetime

from docx import Document
from docx.enum.section import WD_SECTION
from docx.enum.table import WD_TABLE_ALIGNMENT
from docx.enum.text import WD_ALIGN_PARAGRAPH, WD_BREAK
from docx.opc.constants import RELATIONSHIP_TYPE as RT
from docx.oxml import OxmlElement
from docx.oxml.ns import qn
from docx.shared import Cm, Pt, RGBColor, Emu

OUT = r"D:\ videog coding\ReadFlow AI\ReadFlow AI 计划评审与执行方案 v1.4.docx"

HEAD_FONT = "微软雅黑"
BODY_FONT = "等线"
MONO_FONT = "Consolas"

INK = RGBColor(0x1A, 0x1A, 0x1A)
ACCENT = RGBColor(0x0B, 0x4F, 0x8A)
MUTED = RGBColor(0x5A, 0x5A, 0x5A)
DANGER = RGBColor(0xA8, 0x2A, 0x1E)
OK = RGBColor(0x1E, 0x6B, 0x3A)

HEADER_FILL = "0B4F8A"
CALLOUT_FILL = "EDF3F9"
WARN_FILL = "FBEEEB"
OK_FILL = "EDF6EF"
CODE_FILL = "F4F4F4"
ALT_FILL = "F7F9FB"

doc = Document()


# ---------------------------------------------------------------- helpers ---
def _set_run_font(run, name, size=None, bold=None, color=None, italic=None, east_asia=None):
    run.font.name = name
    rpr = run._element.get_or_add_rPr()
    rfonts = rpr.find(qn("w:rFonts"))
    if rfonts is None:
        rfonts = OxmlElement("w:rFonts")
        rpr.insert(0, rfonts)
    for attr in ("w:ascii", "w:hAnsi", "w:eastAsia", "w:cs"):
        rfonts.set(qn(attr), name)
    if east_asia:
        rfonts.set(qn("w:eastAsia"), east_asia)
    if size is not None:
        run.font.size = Pt(size)
    if bold is not None:
        run.font.bold = bold
    if italic is not None:
        run.font.italic = italic
    if color is not None:
        run.font.color.rgb = color


_PPR_ORDER = [
    "w:pStyle", "w:keepNext", "w:keepLines", "w:pageBreakBefore", "w:framePr",
    "w:widowControl", "w:numPr", "w:suppressLineNumbers", "w:pBdr", "w:shd", "w:tabs",
    "w:suppressAutoHyphens", "w:kinsoku", "w:wordWrap", "w:overflowPunct",
    "w:topLinePunct", "w:autoSpaceDE", "w:autoSpaceDN", "w:bidi", "w:adjustRightInd",
    "w:snapToGrid", "w:spacing", "w:ind", "w:contextualSpacing", "w:mirrorIndents",
    "w:suppressOverlap", "w:jc", "w:textDirection", "w:textAlignment",
    "w:textboxTightWrap", "w:outlineLvl", "w:divId", "w:cnfStyle", "w:rPr",
    "w:sectPr", "w:pPrChange",
]

_TCPR_ORDER = [
    "w:cnfStyle", "w:tcW", "w:gridSpan", "w:hMerge", "w:vMerge", "w:tcBorders",
    "w:shd", "w:noWrap", "w:tcMar", "w:textDirection", "w:tcFitText", "w:vAlign",
    "w:hideMark", "w:headers", "w:cellIns", "w:cellDel", "w:cellMerge", "w:tcPrChange",
]

_TBLPR_ORDER = [
    "w:tblStyle", "w:tblpPr", "w:tblOverlap", "w:bidiVisual", "w:tblStyleRowBandSize",
    "w:tblStyleColBandSize", "w:tblW", "w:jc", "w:tblCellSpacing", "w:tblInd",
    "w:tblBorders", "w:shd", "w:tblLayout", "w:tblCellMar", "w:tblLook",
    "w:tblCaption", "w:tblDescription",
]

_TRPR_ORDER = [
    "w:cnfStyle", "w:divId", "w:gridBefore", "w:gridAfter", "w:wBefore", "w:wAfter",
    "w:cantSplit", "w:trHeight", "w:tblHeader", "w:tblCellSpacing", "w:jc", "w:hidden",
]


def _insert_ordered(parent, element, order):
    tag = element.tag
    name = None
    for candidate in order:
        if qn(candidate) == tag:
            name = candidate
            break
    if name is None:
        parent.append(element)
        return
    idx = order.index(name)
    later = {qn(t) for t in order[idx + 1:]}
    for child in list(parent):
        if child.tag in later:
            child.addprevious(element)
            return
    parent.append(element)


def _shade(element_pr, fill, order):
    shd = OxmlElement("w:shd")
    shd.set(qn("w:val"), "clear")
    shd.set(qn("w:color"), "auto")
    shd.set(qn("w:fill"), fill)
    _insert_ordered(element_pr, shd, order)


def shade_paragraph(paragraph, fill):
    _shade(paragraph._p.get_or_add_pPr(), fill, _PPR_ORDER)


def shade_cell(cell, fill):
    _shade(cell._tc.get_or_add_tcPr(), fill, _TCPR_ORDER)


def cell_margins(table, top=60, bottom=60, left=100, right=100):
    tbl_pr = table._tbl.tblPr
    mar = OxmlElement("w:tblCellMar")
    for tag, val in (("top", top), ("left", left), ("bottom", bottom), ("right", right)):
        node = OxmlElement(f"w:{tag}")
        node.set(qn("w:w"), str(val))
        node.set(qn("w:type"), "dxa")
        mar.append(node)
    _insert_ordered(tbl_pr, mar, _TBLPR_ORDER)


def add_hyperlink(paragraph, url, text, color="0B4F8A", size=9):
    part = paragraph.part
    r_id = part.relate_to(url, RT.HYPERLINK, is_external=True)
    link = OxmlElement("w:hyperlink")
    link.set(qn("r:id"), r_id)
    run = OxmlElement("w:r")
    rpr = OxmlElement("w:rPr")
    rfonts = OxmlElement("w:rFonts")
    for attr in ("w:ascii", "w:hAnsi", "w:eastAsia"):
        rfonts.set(qn(attr), BODY_FONT)
    rpr.append(rfonts)
    c = OxmlElement("w:color")
    c.set(qn("w:val"), color)
    rpr.append(c)
    sz = OxmlElement("w:sz")
    sz.set(qn("w:val"), str(int(size * 2)))
    rpr.append(sz)
    u = OxmlElement("w:u")
    u.set(qn("w:val"), "single")
    rpr.append(u)
    run.append(rpr)
    t = OxmlElement("w:t")
    t.text = text
    run.append(t)
    link.append(run)
    paragraph._p.append(link)


def h1(text, num=None):
    p = doc.add_paragraph()
    p.paragraph_format.space_before = Pt(22)
    p.paragraph_format.space_after = Pt(8)
    p.paragraph_format.keep_with_next = True
    if num is not None:
        r = p.add_run(f"{num}  ")
        _set_run_font(r, HEAD_FONT, 15, True, ACCENT)
    r = p.add_run(text)
    _set_run_font(r, HEAD_FONT, 15, True, INK)
    # bottom rule
    ppr = p._p.get_or_add_pPr()
    bdr = OxmlElement("w:pBdr")
    bottom = OxmlElement("w:bottom")
    bottom.set(qn("w:val"), "single")
    bottom.set(qn("w:sz"), "8")
    bottom.set(qn("w:space"), "4")
    bottom.set(qn("w:color"), "0B4F8A")
    bdr.append(bottom)
    _insert_ordered(ppr, bdr, _PPR_ORDER)
    return p


def h2(text, num=None):
    p = doc.add_paragraph()
    p.paragraph_format.space_before = Pt(14)
    p.paragraph_format.space_after = Pt(4)
    p.paragraph_format.keep_with_next = True
    label = f"{num}  {text}" if num else text
    r = p.add_run(label)
    _set_run_font(r, HEAD_FONT, 12.5, True, ACCENT)
    return p


def h3(text):
    p = doc.add_paragraph()
    p.paragraph_format.space_before = Pt(10)
    p.paragraph_format.space_after = Pt(2)
    p.paragraph_format.keep_with_next = True
    r = p.add_run(text)
    _set_run_font(r, HEAD_FONT, 11, True, INK)
    return p


def para(text, size=10.5, color=INK, space_after=6, bold=False, align=None, indent=None):
    p = doc.add_paragraph()
    p.paragraph_format.space_after = Pt(space_after)
    p.paragraph_format.line_spacing = 1.45
    if align is not None:
        p.alignment = align
    if indent is not None:
        p.paragraph_format.left_indent = Cm(indent)
    r = p.add_run(text)
    _set_run_font(r, BODY_FONT, size, bold, color)
    return p


def rich(parts, size=10.5, space_after=6, indent=None, first_line=None):
    """parts: list of (text, bold, color)"""
    p = doc.add_paragraph()
    p.paragraph_format.space_after = Pt(space_after)
    p.paragraph_format.line_spacing = 1.45
    if indent is not None:
        p.paragraph_format.left_indent = Cm(indent)
    if first_line is not None:
        p.paragraph_format.first_line_indent = Cm(first_line)
    for text, bold, color in parts:
        r = p.add_run(text)
        _set_run_font(r, BODY_FONT, size, bold, color)
    return p


def bullet(text, size=10.5, level=0, bold_prefix=None):
    p = doc.add_paragraph()
    p.paragraph_format.space_after = Pt(3)
    p.paragraph_format.line_spacing = 1.4
    p.paragraph_format.left_indent = Cm(0.75 + 0.6 * level)
    p.paragraph_format.first_line_indent = Cm(-0.4)
    mark = "▪ " if level == 0 else "– "
    r = p.add_run(mark)
    _set_run_font(r, BODY_FONT, size, False, ACCENT)
    if bold_prefix:
        r = p.add_run(bold_prefix)
        _set_run_font(r, BODY_FONT, size, True, INK)
    r = p.add_run(text)
    _set_run_font(r, BODY_FONT, size, False, INK)
    return p


def numbered(items, size=10.5):
    for i, item in enumerate(items, 1):
        p = doc.add_paragraph()
        p.paragraph_format.space_after = Pt(3)
        p.paragraph_format.line_spacing = 1.4
        p.paragraph_format.left_indent = Cm(0.85)
        p.paragraph_format.first_line_indent = Cm(-0.55)
        r = p.add_run(f"{i}. ")
        _set_run_font(r, BODY_FONT, size, True, ACCENT)
        if isinstance(item, tuple):
            r = p.add_run(item[0])
            _set_run_font(r, BODY_FONT, size, True, INK)
            r = p.add_run(item[1])
            _set_run_font(r, BODY_FONT, size, False, INK)
        else:
            r = p.add_run(item)
            _set_run_font(r, BODY_FONT, size, False, INK)


def table(headers, rows, widths=None, size=9.5, header_size=9.5, first_col_bold=False):
    t = doc.add_table(rows=1, cols=len(headers))
    t.style = "Table Grid"
    t.alignment = WD_TABLE_ALIGNMENT.CENTER
    t.autofit = False
    cell_margins(t)
    hdr = t.rows[0]
    for i, text in enumerate(headers):
        cell = hdr.cells[i]
        shade_cell(cell, HEADER_FILL)
        cell.paragraphs[0].paragraph_format.space_after = Pt(2)
        cell.paragraphs[0].paragraph_format.space_before = Pt(2)
        r = cell.paragraphs[0].add_run(text)
        _set_run_font(r, HEAD_FONT, header_size, True, RGBColor(0xFF, 0xFF, 0xFF))
    tr_pr = hdr._tr.get_or_add_trPr()
    repeat = OxmlElement("w:tblHeader")
    repeat.set(qn("w:val"), "true")
    _insert_ordered(tr_pr, repeat, _TRPR_ORDER)
    cant_hdr = OxmlElement("w:cantSplit")
    cant_hdr.set(qn("w:val"), "true")
    _insert_ordered(tr_pr, cant_hdr, _TRPR_ORDER)
    for ri, row in enumerate(rows):
        tr = t.add_row()
        tr_pr = tr._tr.get_or_add_trPr()
        cant = OxmlElement("w:cantSplit")
        cant.set(qn("w:val"), "true")
        _insert_ordered(tr_pr, cant, _TRPR_ORDER)
        cells = tr.cells
        for ci, text in enumerate(row):
            cell = cells[ci]
            if ri % 2 == 1:
                shade_cell(cell, ALT_FILL)
            p = cell.paragraphs[0]
            p.paragraph_format.space_after = Pt(2)
            p.paragraph_format.space_before = Pt(2)
            p.paragraph_format.line_spacing = 1.25
            r = p.add_run(str(text))
            _set_run_font(
                r,
                BODY_FONT,
                size,
                bold=(first_col_bold and ci == 0),
                color=INK,
            )
    if widths:
        total = sum(widths)
        usable = 16.6
        for row in t.rows:
            for ci, w in enumerate(widths):
                row.cells[ci].width = Cm(usable * w / total)
    doc.add_paragraph().paragraph_format.space_after = Pt(2)
    return t


def callout(title, lines, fill=CALLOUT_FILL, bar=ACCENT, size=10):
    t = doc.add_table(rows=1, cols=1)
    t.autofit = False
    cell_margins(t, top=120, bottom=120, left=180, right=180)
    tr_pr = t.rows[0]._tr.get_or_add_trPr()
    cant = OxmlElement("w:cantSplit")
    cant.set(qn("w:val"), "true")
    _insert_ordered(tr_pr, cant, _TRPR_ORDER)
    cell = t.rows[0].cells[0]
    shade_cell(cell, fill)
    cell.width = Cm(16.6)
    p = cell.paragraphs[0]
    p.paragraph_format.space_after = Pt(3)
    r = p.add_run(title)
    _set_run_font(r, HEAD_FONT, size + 0.5, True, bar)
    for line in lines:
        p = cell.add_paragraph()
        p.paragraph_format.space_after = Pt(2)
        p.paragraph_format.line_spacing = 1.35
        if isinstance(line, tuple):
            r = p.add_run(line[0])
            _set_run_font(r, BODY_FONT, size, True, INK)
            r = p.add_run(line[1])
            _set_run_font(r, BODY_FONT, size, False, INK)
        else:
            r = p.add_run(line)
            _set_run_font(r, BODY_FONT, size, False, INK)
    # left accent border only
    tbl_pr = t._tbl.tblPr
    borders = OxmlElement("w:tblBorders")
    left = OxmlElement("w:left")
    left.set(qn("w:val"), "single")
    left.set(qn("w:sz"), "24")
    left.set(qn("w:space"), "0")
    left.set(qn("w:color"), "0B4F8A")
    borders.append(left)
    for tag in ("top", "bottom", "right", "insideH", "insideV"):
        node = OxmlElement(f"w:{tag}")
        node.set(qn("w:val"), "none")
        node.set(qn("w:sz"), "0")
        node.set(qn("w:space"), "0")
        node.set(qn("w:color"), "auto")
        if tag == "top":
            borders.insert(0, node)
        else:
            borders.append(node)
    _insert_ordered(tbl_pr, borders, _TBLPR_ORDER)
    doc.add_paragraph().paragraph_format.space_after = Pt(2)
    return t


def code_block(text, size=8.5):
    for line in text.strip("\n").split("\n"):
        p = doc.add_paragraph()
        p.paragraph_format.space_after = Pt(0)
        p.paragraph_format.space_before = Pt(0)
        p.paragraph_format.line_spacing = 1.18
        p.paragraph_format.left_indent = Cm(0.3)
        shade_paragraph(p, CODE_FILL)
        if not line.strip():
            r = p.add_run(" ")
            _set_run_font(r, MONO_FONT, 4, False, RGBColor(0x24, 0x29, 0x2E))
            continue
        r = p.add_run(line)
        _set_run_font(
            r, MONO_FONT, size, False, RGBColor(0x24, 0x29, 0x2E), east_asia=BODY_FONT
        )
    doc.add_paragraph().paragraph_format.space_after = Pt(2)


# ------------------------------------------------------------ page setup ---
section = doc.sections[0]
section.page_width = Cm(21.0)
section.page_height = Cm(29.7)
section.top_margin = Cm(2.2)
section.bottom_margin = Cm(2.0)
section.left_margin = Cm(2.2)
section.right_margin = Cm(2.2)

normal = doc.styles["Normal"]
normal.font.name = BODY_FONT
normal.font.size = Pt(10.5)
normal.element.rPr.rFonts.set(qn("w:eastAsia"), BODY_FONT)
normal.paragraph_format.line_spacing = 1.45
normal.paragraph_format.space_after = Pt(6)


# footer with page number
def build_footer():
    footer = section.footer
    p = footer.paragraphs[0]
    p.alignment = WD_ALIGN_PARAGRAPH.CENTER
    r = p.add_run("ReadFlow AI · 计划评审与执行方案 v1.4  ·  第 ")
    _set_run_font(r, BODY_FONT, 8, False, MUTED)
    fld_begin = OxmlElement("w:fldChar")
    fld_begin.set(qn("w:fldCharType"), "begin")
    instr = OxmlElement("w:instrText")
    instr.set(qn("xml:space"), "preserve")
    instr.text = "PAGE"
    fld_end = OxmlElement("w:fldChar")
    fld_end.set(qn("w:fldCharType"), "end")
    r2 = p.add_run()
    _set_run_font(r2, BODY_FONT, 8, False, MUTED)
    r2._r.append(fld_begin)
    r2._r.append(instr)
    r2._r.append(fld_end)
    r3 = p.add_run(" 页")
    _set_run_font(r3, BODY_FONT, 8, False, MUTED)


build_footer()

# ================================================================== title ===
p = doc.add_paragraph()
p.paragraph_format.space_before = Pt(20)
p.paragraph_format.space_after = Pt(2)
r = p.add_run("ReadFlow AI")
_set_run_font(r, HEAD_FONT, 30, True, ACCENT)

p = doc.add_paragraph()
p.paragraph_format.space_after = Pt(10)
r = p.add_run("儿童智能阅读训练平台 · 计划评审与执行方案")
_set_run_font(r, HEAD_FONT, 17, True, INK)

p = doc.add_paragraph()
p.paragraph_format.space_after = Pt(24)
r = p.add_run("针对安卓彩色墨水屏平板的《ReadFlow AI 计划书》逐条评审、设计修正与可执行路线图")
_set_run_font(r, BODY_FONT, 11, False, MUTED)

table(
    ["项目", "内容"],
    [
        ["文档版本", "v1.4（回填版面分析实测）"],
        ["编制日期", datetime.date(2026, 11, 30).strftime("%Y-%m-%d")],
        ["评审对象", "《ReadFlow AI 计划书》（480 段，含 6 大模块、技术选型、六阶段路线）"],
        ["目标机型", "文石 BOOX Tab10C Pro（10.3 英寸 Kaleido 3 / Android 12 / 6GB+128GB / BSR 快刷）"],
        ["适用范围", "立项决策、技术架构定稿、开发排期、外包/协作任务拆分"],
        ["结论摘要", "方向正确，但需在开工前修正 11 处设计问题、锁定 8 项决策、并把墨水屏验证从第 6 阶段提前到第 0 阶段"],
    ],
    widths=[3, 13],
    first_col_bold=True,
)

callout(
    "怎么读这份文档",
    [
        ("时间只有 5 分钟：", "看第一节「一页结论」，直接拿走三个判断和本周要做的三件事。"),
        ("准备开工：", "看第三、四、十节（十一处修正、八项决策、里程碑排期）。"),
        ("要交给 AI 编程代理：", "直接复制第十二节的任务块。"),
    ],
)

doc.add_page_break()

# ============================================================ 一、结论 ===
h1("一页结论", "一")

para(
    "计划书本身的质量高于大多数同类立项文档：定位清晰、模块闭环、技术栈选型没有硬伤、也意识到了「AI 不能只凭一次速度判断水平」这类关键问题。"
    "它现在缺的不是想法，而是三样东西：把不确定的地方变成可验证的实验、把范围砍到能在一个季度内跑通、把几个会导致返工的设计缺陷提前修掉。"
)

h2("三个判断", "1.1")

rich(
    [
        ("判断一：这个产品真正的护城河是「数据闭环」，不是「AI 出题」。", True, INK),
        (" 任何团队接一个大模型 API 都能生成阅读题，几小时就能做出来。但「孩子读了多少、错在哪一类、下一步练什么」这条链路需要长期、结构化、可重算的原始数据。"
         "因此数据模型和指标口径必须在第一行代码之前定死，这比 AI 功能优先级高得多。", False, INK),
    ]
)

rich(
    [
        ("判断二：最大的进度风险不在 AI，在彩色墨水屏。", True, INK),
        (" 计划书把「墨水屏优化与测试」放在第 6 阶段（最后一阶段）。如果到那时才发现目标机型上 Compose 翻页残影严重、或者 PDF 页面渲染触发全屏闪烁，"
         "前 5 个阶段做的阅读界面要大面积返工。这个验证必须提前到第 0 阶段，用 1～2 周做完。", False, INK),
    ]
)

rich(
    [
        ("判断三：V1.0 的范围可以再砍掉三分之一。", True, INK),
        (" 计划书 V1.0 列了 9 项「必须完成」，包含 PDF 导入、AI 配置、AI 生成文章与题目。这实际上是 4 个大模块同时交付。"
         "建议第一版只做「计时阅读 + 词组训练 + 理解测试 + 进步记录」四个闭环，用内置文章跑通，"
         "先给自己孩子真实用两周，再决定 PDF 和 AI 怎么做——因为你会在这两周里推翻一半的交互假设。", False, INK),
    ]
)

h2("本周就能做的三件事", "1.2")

numbered(
    [
        ("实测一台目标机型。", "借或买一台 Kaleido 3 的彩色墨水屏平板（7 寸如文石 Leaf5c、汉王 Clear7C，10.3 寸如大我 B10 一类），"
         "装一个 200 行的 Compose Demo，测三件事：翻页残影、文字清晰度、彩色可辨识度。这一天的结论会改写后面的架构决策。"),
        ("确定「不做清单」。", "把 MOBI、OCR、家长远程查看、多孩子档案、本地小模型明确写进 V1.0 不做范围（见附录 C）。"
         "每一条不做，都能省下 1～3 周。"),
        ("定死文本字数统计口径。", "汉字/字母/数字计入、标点空白不计入，全 App 只有一个实现（附录 A 给了可用的伪代码）。"
         "这个口径一旦上线后再改，历史数据全部失去可比性。"),
    ]
)

callout(
    "一句话总结",
    ["方向对，结构好，但要在开工前把「先验证硬件、再砍范围、最后接 AI」的顺序倒过来。"
     "先做一个没有 PDF、没有 AI、但孩子真的愿意每天打开的版本。"],
    fill=OK_FILL,
    bar=OK,
)

# ======================================================= 二、值得保留 ===
h1("评审：值得原样保留的五个判断", "二")

para("先说计划书里做对了、并且建议一字不改执行的部分。这些判断能帮项目避开大多数同类产品踩过的坑。")

table(
    ["原计划书判断", "为什么这是对的", "保留方式"],
    [
        ["Kotlin 原生 + Jetpack Compose，不做跨平台",
         "墨水屏刷新控制、文件系统、PDF 渲染、厂商 SDK 都深度依赖 Android 原生能力；Flutter/RN 在这些点上只能绕路，且包体更大。",
         "原样保留。Compose 用于训练与表单页，阅读页是否用 Compose 由 M0 实测决定（见 P9）。"],
        ["模型供应商无关的 API 架构，不绑定单一模型",
         "国内模型服务迭代极快，模型名和定价一年一变；硬编码等于半年后改代码。同时这决定了能否支持本地 Ollama。",
         "保留，并进一步约束为「仅依赖 OpenAI 兼容协议 + 适配层」，见 8.1。"],
        ["不以快速闪现作为核心指标，速度由正确率决定",
         "这是儿童阅读训练产品最容易做错的地方。追求闪现速度会训练出「猜词」而不是「识别」，对阅读理解有负作用。",
         "保留并强化：难度升级必须由正确率门槛驱动，见 P3。"],
        ["AI 出题必须附带答案、解析和原文证据位置",
         "原文证据是唯一能低成本约束大模型幻觉的手段，也是这个产品相对普通 AI 阅读 App 的差异点。",
         "保留并工程化：把证据位置变成可校验的字段，校验不过直接丢题，见 P5。"],
        ["API Key 用 Android Keystore 保护，不写日志不写源码；未来多用户走自建后端代理",
         "方向完全正确，且很多团队是上线后才发现日志里躺着明文 Key。",
         "保留，但注意 androidx security-crypto 已不再积极维护，建议自实现 Keystore + AES-GCM，见 8.5。"],
    ],
    widths=[4.2, 7.2, 5.2],
)

# ===================================================== 三、十一处修正 ===
h1("评审：开工前必须修正的十一个问题", "三")

para(
    "下面每一条都按「问题 → 为什么 → 怎么改」写。P1～P5 是产品与度量问题（改了才敢给孩子用），"
    "P6～P9 是技术与排期问题（不改会返工），P10～P11 是工程与合规问题（后期补代价极高）。"
)

# --- P1
h2("阅读速度公式没错，但「时间」的口径决定它是否可信", "P1")
rich([("问题：", True, DANGER), ("V = N / T 只定义了公式，没有定义 T 从哪一刻开始、到哪一刻结束，也没有定义被打断怎么办。", False, INK)])
rich([("为什么重要：", True, DANGER), (
    "短文本下这个误差是致命的。一篇 250 字的文章，正常阅读约 60 秒；孩子中途抬头看一眼窗外 5 秒，速度就从 250 字/分掉到 231 字/分；"
    "如果去接杯水再回来点「我读完了」，这次记录直接变成无效噪声。而计划书的统计方式是「平均阅读速度」，均值会把这类噪声放大到整条成长曲线上。", False, INK)])
rich([("怎么改：", True, OK), ("", False, INK)])
bullet("计时段只统计前台活跃时间：监听 onPause / onStop / 屏幕熄灭，自动暂停并累计 pausedMs，恢复后继续。", bold_prefix="时间口径：")
bullet("单次活跃时长 < 20 秒或 > 20 分钟，记录照存但标记为「不计入统计」，不要直接丢弃原始数据。", bold_prefix="可信门槛：")
bullet("周/月统计用中位数，并配合 MAD（中位数绝对偏差）剔除离群值；同时把原始散点画在成长图上，家长能看到波动。", bold_prefix="统计方式：")
bullet("每次阅读结果给出「高/中/低」三档置信度，低置信度在 UI 上显示为灰色小点而不是数字。", bold_prefix="呈现方式：")
bullet("汉字 + 字母 + 数字计入，标点、空白、emoji 不计入。全工程唯一实现 TextMetrics.countReadableChars()，带单元测试（附录 A）。", bold_prefix="字数口径：")

# --- P2
h2("「有效阅读效率」这条指标的数值会奖励瞎读", "P2")
rich([("问题：", True, DANGER), (
    "计划书给出的 有效阅读效率 = 阅读速度 × 理解正确率，示例表里 100×90%=90、120×70%=84。数学上没错，但它其实是「每分钟有效理解字数」，"
    "文档没写单位，家长会读成「90 分」，和自己的直觉对不上。", False, INK)])
rich([("更严重的问题：", True, DANGER), (
    "这个指标没有设正确率下限。孩子用 300 字/分速读、理解 50%，得 150；认真读 120 字/分、理解 95%，得 114。"
    "指标会明确地告诉孩子「速读+瞎猜」更划算，正好和产品目标相反。", False, INK)])
rich([("怎么改：", True, OK), (
    "① 改名为「有效理解速度」，单位写死为「字/分钟」；② 正确率 < 70% 的单次不计入效率对比，UI 上提示「这次读得太快，建议重读一遍」；"
    "③ 成长页永远同时展示速度和正确率两个原始值，不要只给一个合成指标。", False, INK)])
table(
    ["场景", "速度（字/分）", "正确率", "有效理解速度", "系统反馈"],
    [
        ["认真读", "120", "95%", "114 字/分", "达标，可尝试更长文章"],
        ["速读猜测", "300", "50%", "不计入", "提示：正确率偏低，建议重读"],
        ["初学", "90", "85%", "76.5 字/分", "正常，保持节奏"],
    ],
    widths=[3, 3, 2.5, 3, 5],
)

# --- P3
h2("词组闪现训练需要重新定位，否则会训练出「猜词」", "P3")
rich([("问题：", True, DANGER), (
    "计划书把「词组闪现」列为针对逐字阅读最重要的专项模块，指标是识别正确率 + 闪现时间。这个设计有两个隐患。", False, INK)])
bullet("中文阅读的知觉广度大约在注视点右侧 1～2 个汉字（不同研究在 0.5～2.5 字之间），"
       "也就是说「一眼看到更长单位」的提升空间在生理上是有限的。把它包装成「视幅训练」会给出无法兑现的承诺。", level=0)
bullet("闪现后的即时点选测的是「视觉暂留 + 短时记忆」，不是「识别自动化」。孩子完全可以在没认出这个词的情况下，"
       "凭字形轮廓的残留印象选中正确选项。", level=0)
rich([("怎么改：", True, OK), (
    "① 定位改为「识字自动化与分词意识训练」，不谈速读、不谈视幅扩张；"
    "② 闪现后加 1.5～2 秒延迟再给选项（延迟回忆），测的才是真识别；"
    "③ 干扰项用形近字、近义词（如「美丽—秀丽—壮丽」），而不是无关词；"
    "④ 难度升级门槛：正确率 ≥ 90% 且平均反应时 ≤ 1.2s，才升一级；正确率 < 70% 自动降级；"
    "⑤ 核心指标改为「正确率 ≥90% 条件下的平均反应时」，这个数才会随训练真实下降。", False, INK)])
callout(
    "一个不建议做的功能",
    ["不要在 V1 用麦克风做「朗读判读」。教室/家庭噪声、儿童口音、以及采集未成年人语音的合规成本，"
     "会让这个功能投入产出比极低。用「点选 + 家长抽检」替代，效果差不了多少。"],
    fill=WARN_FILL,
    bar=DANGER,
)

# --- P4
h2("理解测试只统计正确率，等于丢掉了最有价值的数据", "P4")
rich([("问题：", True, DANGER), (
    "计划书的能力分析建立在这三个量上：阅读速度、理解正确率、词组正确率。但「正确率 70%」这个数字无法回答任何决策问题——"
    "是该练词汇，还是练定位，还是练推理？", False, INK)])
rich([("怎么改：", True, OK), (
    "给每道题绑定错因标签，用「干扰项设计」来做低成本归因：每个错误选项对应一种典型误解。孩子选错即自动带上错因，不需要额外答题步骤。", False, INK)])
table(
    ["错因标签", "典型表现", "干扰项怎么设计", "系统推荐下一步"],
    [
        ["定位失败", "答案就在原文里，但没找到", "错误选项来自原文其它段落的事实", "回到原文定位练习（高亮找答案）"],
        ["词义不明", "不认识关键词导致误解", "错误选项使用该词的另一个义项", "词组训练：该词 + 近义词辨析"],
        ["推理断裂", "需要两步以上推理的题做错", "错误选项只完成第一步推理", "推理题专项，从两步推理起步"],
        ["细节混淆", "把两个人物/数字/时间搞混", "错误选项是原文中另一处的细节", "对比阅读训练"],
        ["粗心", "选项没读完或看反", "干扰项含「全部」「一定」等绝对表述", "答题前提示「读完四个选项」"],
    ],
    widths=[2.4, 4.4, 4.6, 5.2],
)
para(
    "这一步的额外成本很小（每道题多存一个 errorTag 字段），但它让「进步记录」从「一张分数表」变成「一份训练建议」，"
    "也是家长模式里唯一真正有说服力的页面。",
    size=9.5,
    color=MUTED,
)

# --- P5
h2("AI 出题的幻觉风险，目前只靠一句 Prompt 约束", "P5")
rich([("问题：", True, DANGER), (
    "计划书要求「AI 生成题目时必须附带答案、解析和原文证据位置」，但这是对模型的期望，不是对系统的保证。"
    "大模型会稳定地编造证据位置、给出原文不支持的答案、生成两个都对的选项。这些题一旦直接推给孩子，伤害是不可逆的——孩子会记住错误答案。", False, INK)])
rich([("怎么改：", True, OK), ("把「相信模型」换成三道可自动执行的校验，任何一道不过就丢题，而不是展示给用户。", False, INK)])
table(
    ["防线", "做什么", "不通过时"],
    [
        ["① 结构校验", "严格 JSON Schema 解析，字段缺失/类型错误/选项数不对即失败；失败重试 1 次（附上错误信息）", "重试，仍失败则本次不出题，走本地题库"],
        ["② 证据校验", "evidenceStart/evidenceEnd 必须在原文中精确命中，且命中片段与 evidenceQuote 一致（允许空白差异）；选择题必须只有一个选项被原文支持", "丢弃该题，记录到坏题日志"],
        ["③ 置信度门槛", "模型自评 confidence（0～1）+ 规则评分（证据长度、题型、解析是否引用原文）；低于阈值标记为「待复核」", "不给孩子做，进入家长复核队列"],
    ],
    widths=[2.6, 9.4, 5.2],
)
bullet("同一篇文章 + 同一 promptVersion 只生成一次，结果落库复用，避免重复花钱、也避免同一篇文章每次出题不一样。", bold_prefix="缓存：")
bullet("家长可以「标记为坏题」，坏题进黑名单；坏题率按模型/提示词版本统计，作为换模型和改 Prompt 的依据。", bold_prefix="反馈闭环：")
bullet("每个年级预置 ≥ 30 篇带题文章（约 150 题），断网、没配 Key、API 挂掉都能完整训练。", bold_prefix="降级：")

# --- P6
h2("电子书格式范围过大：MOBI 建议直接删掉", "P6")
rich([("问题：", True, DANGER), (
    "计划书把 PDF、EPUB、MOBI 并列作为导入格式。这三种格式的工程量差了一个数量级，而用户实际持有量正好相反。", False, INK)])
table(
    ["格式", "解析难度", "中文排版坑", "儿童场景实际需求", "V1 建议"],
    [
        ["PDF", "中（需双引擎，见 P7）", "扫描版无文本层；CID 字体乱码", "高：学校发的资料、买的电子版几乎都是 PDF", "做"],
        ["EPUB", "中高（需 Readium 或自研排版引擎）", "中文断行、竖排、注音、图文混排", "中：家长常从各平台导出", "V1.1 做"],
        ["MOBI", "高（Amazon 专有容器，可维护的解析库少）", "编码、DRM", "低：Kindle 用户占比小，且可先转 EPUB", "不做，转为提示用户转格式"],
    ],
    widths=[1.8, 4.4, 4.6, 4.4, 3.2],
)
para(
    "把 MOBI 写进 V1 会引入一个没人维护的解析器、一个几乎没人用的功能，以及持续的兼容性测试成本。明确写进「不做清单」比偷偷不做更好。",
    size=9.5,
    color=MUTED,
)

# --- P7
h2("PDF 技术选型有硬伤：PdfRenderer 不能提取文本", "P7")
rich([("问题：", True, DANGER), (
    "计划书的选型是「PDF 显示：Android PdfRenderer；PDF 解析：PDFBox-Android」。这两者单独看都对，但组合起来会漏掉一个关键事实："
    "PdfRenderer 只能把页面渲染成 Bitmap，完全不提供文本内容。而这个产品的核心恰恰是「从 PDF 里提取文本，转成阅读训练材料」。", False, INK)])
rich([("实际会遇到的三类问题：", True, DANGER), ("", False, INK)])
bullet("扫描版 PDF 没有文本层，提取出来是空字符串。必须按页检测（可提取字符数 / 预估字符数 < 30% 判为无文本层），而不是整本判死。", level=0)
bullet("中文 PDF 常用 CID 字体且缺少 ToUnicode 映射，提取结果是乱码。要加「乱码检测」：非常用字占比 > 30% 判为提取失败，转 OCR 流程。", level=0)
bullet("复杂版式（多栏、表格、图文混排）的阅读顺序会错乱，PDFBox 在这类文件上内存占用也会明显上升。", level=0)
rich([("怎么改：", True, OK), ("渲染与提取分成两条独立管线，各自可替换：", False, INK)])
table(
    ["职责", "首选", "备选/兜底", "关键约束"],
    [
        ["页面渲染", "PdfiumAndroid（pdfium 内核，渲染一致性好）", "Android PdfRenderer（零依赖，简单文档够用）", "渲染结果缓存为 Bitmap，按页 LRU，避免重复解码"],
        ["文本提取", "PDFBox-Android（Apache-2.0）", "pdfium 文本层 API", "逐页提取，流式处理，不整本载入内存"],
        ["无文本层兜底", "V1 标记为「不支持」并明确提示", "V1.1 接 ML Kit 或 PaddleOCR-Android", "OCR 只对选中页按需执行，不整本预处理"],
        ["阅读模式", "原版模式（页面图）+ 文本流模式（提取结果）", "—", "训练材料只从文本流取；原版模式只用于阅读"],
    ],
    widths=[2.8, 5.2, 4.6, 5.0],
)

# --- P8
h2("墨水屏适配排在第 6 阶段，是全案最大的排期风险", "P8")
rich([("问题：", True, DANGER), (
    "计划书的六阶段把「墨水屏优化与测试」放在最后。这假设了「业务写完，最后调一调刷新就行」。实际上墨水屏不是皮肤层，它会反向约束 UI 架构："
    "能不能滚动、能不能用 Compose 做阅读页、翻页怎么做、一页放多少字、图表用什么形式，全部由它决定。", False, INK)])
rich([("后果推演：", True, DANGER), (
    "假设 M5 结束时才发现：目标机型上 Compose 的 LazyColumn 滚动残影严重、每次重组触发多次 invalidate 造成闪屏、PDF 缩放时整屏全刷。"
    "那么计时阅读页、PDF 阅读页、成长图表页（计划书里这三个页面都是滚动 + 图表）全部要重写。这是 4～6 周的返工。", False, INK)])
rich([("怎么改：", True, OK), (
    "新增 M0「技术验证 Spike」，1～2 周，只回答四个问题：①Compose 在目标机型上做分页阅读是否可接受；"
    "②翻页的刷新策略（局刷/全刷/清理残影）怎么组合；③PDF 单页渲染 + 显示的耗时；④彩色在 150ppi 下哪些视觉方案可用。"
    "产出一份带结论和 Demo 的验证报告，然后才定架构。", False, INK)])

# --- P9
h2("Compose 在墨水屏上的隐性成本，要有明确取舍", "P9")
rich([("问题：", True, DANGER), (
    "Compose 默认行为几乎都是为 LCD 设计的：点击涟漪、页面转场、隐式动画、阴影与海拔、双层渲染（Compose 内容渲染到图层再合成）。"
    "这些在墨水屏上分别对应：闪一下、闪一大片、持续重绘、糊、以及整屏刷新。", False, INK)])
rich([("怎么改：", True, OK), (
    "不建议因此放弃 Compose（它对这个项目的 UI 迭代速度太重要），而是建立一个「E-Ink 主题闸门」，在 M0 之后决定阅读页的实现方式：", False, INK)])
table(
    ["页面类型", "推荐实现", "理由"],
    [
        ["训练页 / 表单 / 设置 / 报告", "Jetpack Compose", "交互轻、页面小、重绘区域可控；迭代速度是主要收益"],
        ["计时阅读页", "Compose + 强制关闭动画与涟漪（分页渲染，不用 LazyColumn 滚动）", "内容为纯文本，一页一次重绘即可"],
        ["PDF 阅读页", "传统 View + 自定义分页（AndroidView 包一层）", "需要精确控制 invalidate 区域、Bitmap 复用与缩放，View 层更可控"],
        ["成长图表", "Vico（Compose）静态渲染，禁用入场动画", "只读展示，无需交互"],
    ],
    widths=[4.4, 7.0, 5.2],
)
bullet("全局主题开关：isEink=true 时，禁用 ripple、禁用所有 transition、禁用阴影、把动画时长置 0。", bold_prefix="统一做法：")
bullet("用一份「禁用清单」而不是逐页手改（Compose 的 LocalIndication、Modifier.animate*、AnimatedVisibility 等都有统一拦截点）。", level=1)

# --- P10
h2("多孩子档案与时间口径，必须第一天就进数据模型", "P10")
rich([("问题：", True, DANGER), (
    "计划书把「多孩子档案」放在后续版本，数据表 UserProfile 也没有在其它表里体现外键。这看起来是个小功能，实际上是数据库改造："
    "等有了几千条阅读记录再给每张表加 profileId，要写迁移、补默认值、重算所有聚合。", False, INK)])
rich([("怎么改：", True, OK), (
    "所有记录表从第一版就带 profileId（哪怕 V1 只有一个档案、值固定为 1）；所有表带 startedAtUtc（毫秒）与 localDateKey（本地日期字符串）；"
    "另加 metricSchemaVersion，让「口径变更后可以重算历史数据」成为可能。详见第七节。", False, INK)])

# --- P11
h2("儿童合规与内容安全，不能留到上线前", "P11")
rich([("问题：", True, DANGER), (
    "计划书全篇没有提儿童个人信息保护、内容审核和家长验证。这个产品面向 1～6 年级（约 6～12 岁），全部落入《个人信息保护法》第三十一条与"
    "《儿童个人信息网络保护规定》的加强保护范围。", False, INK)])
rich([("必须提前做的五件事：", True, DANGER), ("", False, INK)])
numbered(
    [
        ("监护人同意。", "首次启动由家长完成同意流程，未成年人档案的建立必须发生在家长模式下。"),
        ("最小必要采集。", "不采集人脸、声纹、精确位置、通讯录；不接入任何广告 SDK；不做第三方行为统计（或明确关闭个性化）。"),
        ("家长验证门。", "家长模式入口用「算术题门」而不是 PIN（儿童产品惯例，避免孩子偷看到 PIN），并可设置退出冷却时间。"),
        ("AI 内容过滤。", "模型输出侧做本地敏感词与不当内容过滤，过滤失败的内容一律不展示；同时提供「关闭 AI」总开关。"),
        ("数据可携带与可删除。", "一键导出全部数据为 JSON，一键删除全部数据（含已生成的题目缓存）。"),
    ]
)
callout(
    "一个容易被忽略的定位风险",
    ["应用商店审核时，「阅读训练」如果被表述为「语文/阅读理解学科培训」，可能触发教育类 App 的额外备案要求。"
     "建议对外定位统一为「阅读能力训练工具」，不承诺提分、不使用「课程」「培优」「提分」等表述，并在隐私政策里明确「不提供学科培训服务」。"],
    fill=WARN_FILL,
    bar=DANGER,
)

# ============================================================ 四、决策 ===
h1("开工前必须锁定的八项决策", "四")

para(
    "这些决策的共同特点是：一旦写进代码再改，成本是 1～4 周。建议在 M0 结束的评审会上逐条过，记录结论和日期。"
)

table(
    ["#", "决策", "选项", "建议", "不决策的代价"],
    [
        ["D1", "目标机型", "7 寸（文石 Leaf5c / 汉王 Clear7C 类）／10.3 寸（大我 B10 类）／多机型兼容",
         "已锁定：文石 BOOX Tab10C Pro。其余机型只做「能跑」的兼容性抽测，不做逐机型适配承诺",
         "排版、每页字数、字号全部无法定稿"],
        ["D2", "厂商刷新 SDK 是否接入", "只用标准 Android／接入 Onyx SDK（需向厂商申请）／接入目标机型对应 SDK",
         "抽象出接口，M0 先做「不接 SDK」的兜底实现；拿到 SDK 再插拔",
         "业务层被厂商 API 污染，换机型即返工"],
        ["D3", "阅读页 UI 技术", "全 Compose／阅读页用 View／混合",
         "训练与设置用 Compose；阅读页按 M0 实测结果定，默认预留 View 方案",
         "如果实测不过，界面要重写"],
        ["D4", "V1.0 格式范围", "PDF+EPUB+MOBI／PDF／PDF+TXT",
         "只做 PDF + 内置文章 + 粘贴文本",
         "范围膨胀 40%，交付时间推迟 2 个月"],
        ["D5", "AI 协议", "每家一个 SDK／OpenAI 兼容 + 适配层／自建代理",
         "OpenAI 兼容 + 适配层；密钥本地存；不做代理（单机应用不需要）",
         "每接一家写一遍，模型名变更即改代码"],
        ["D6", "课文难度分级依据", "年级／字数+句长+字频／AI 评估",
         "本地可计算的「字数 + 平均句长 + 生字率（对照字表）」为主，AI 只做校准",
         "难度不可复现，同一篇文章今天 3 级明天 4 级"],
        ["D7", "数据是否上云", "纯本地／本地+可选云同步",
         "V1 纯本地（导出 JSON 备份即可）",
         "一旦涉及云端就要做账号体系与合规，推迟 6 周"],
        ["D8", "图表方案", "Vico／自绘／MPAndroidChart",
         "Vico（Compose 原生、Apache-2.0）；若 M0 显示效果差则退化为自绘静态图",
         "图表在墨水屏上糊或闪，返工"],
    ],
    widths=[1.0, 3.2, 4.6, 5.2, 4.0],
    size=9,
)

# ======================================================= 五、产品设计 ===
doc.add_page_break()
h1("修正后的产品设计", "五")

h2("角色与访问控制", "5.1")
table(
    ["角色", "进入方式", "可见范围", "设计约束"],
    [
        ["儿童模式", "默认进入", "今日任务、开始阅读、训练、我的成长、书架", "首页只放 3 个主入口；无设置项；无退出按钮；所有按钮 ≥ 48dp"],
        ["家长模式", "算术题门（如「37 + 26 = ?」）+ 长按 3 秒", "数据总览、书库管理、训练计划、AI 配置、数据导出/删除",
         "可设置每次进入都需要验证；退出后 5 分钟内免验证"],
        ["家长复核队列", "家长模式内", "AI 生成的待复核题目、孩子标记的坏题", "支持「通过 / 修改 / 丢弃」三态"],
    ],
    widths=[2.6, 4.4, 5.2, 4.4],
)

h2("页面清单（V1.0 收敛后共 14 页）", "5.2")
table(
    ["模块", "页面", "核心内容", "墨水屏要点"],
    [
        ["儿童", "今日任务", "1 个主任务卡 + 2 个次任务 + 连续天数", "单屏无滚动"],
        ["儿童", "计时阅读", "分页正文、进度条、暂停、我读完了", "整页重绘，禁用滚动"],
        ["儿童", "阅读结果", "用时、速度、字数、置信度", "一次刷新出完整页"],
        ["儿童", "理解测试", "单题一页、四选项、无倒计时", "选项大块，禁用动画"],
        ["儿童", "测试结果", "得分、错因、原文定位（可点回原文）", "用形状+颜色双重编码"],
        ["儿童", "词组训练", "闪现 → 延迟 → 四选一 → 反馈", "每步整屏切换"],
        ["儿童", "我的成长", "速度曲线、正确率、徽章", "静态图表，无入场动画"],
        ["儿童", "书架", "封面网格、进度、最近阅读", "封面用占位色块"],
        ["儿童", "PDF 阅读", "分页、缩放、目录、跳页", "View 实现，按页缓存"],
        ["家长", "概览", "本周四个指标 + 环比 + 建议", "一屏看完"],
        ["家长", "书库管理", "导入、删除、章节、文本层检测结果", "列表 + 状态标签"],
        ["家长", "训练计划", "每周目标、每日时长、难度上限", "表单"],
        ["家长", "AI 配置", "Provider 列表、连通性测试、任务分配", "表单 + 状态点"],
        ["家长", "复核队列 / 数据", "待复核题、导出、删除", "列表"],
    ],
    widths=[1.8, 3.4, 6.8, 4.6],
    size=9,
)

h2("阅读页交互规范（墨水屏专项）", "5.3")
para(
    "这一节来自 M0 真机验证暴露的问题：验证工程里控件占掉了 48% 的屏幕高度，书的本体只剩 52%。"
    "正式版的阅读页默认不应有任何常驻控件；同时，翻页这件事不能没有反馈——在墨水屏上这是一对必须同时解决的矛盾。"
)

h3("默认只有正文")
bullet("进入阅读页即全屏：隐藏标题栏、页码、按钮；退出只能通过工具条或系统返回。", bold_prefix="原则一：")
bullet("所有控件一次点击唤出，5 秒无操作自动收起。", bold_prefix="原则二：")
bullet("阅读区高度利用率目标 ≥ 90%（验证工程当前为 52%，因为它是调试台，控件必须常驻）。", bold_prefix="验收线：")

h3("翻页靠屏幕分区，不占任何空间")
table(
    ["区域", "动作", "说明"],
    [
        ["左 1/3", "上一页", "点击判定为「按下到抬起位移 < 8dp」，滑动与长按不触发"],
        ["中 1/3", "唤出 / 收起工具条", "唯一的功能入口，避免顶部再放按钮"],
        ["右 1/3", "下一页", "与左 1/3 对称，符合左右翻书的直觉"],
        ["顶部 12% 下拉", "目录（可选）", "与正文点击区重叠，需产品取舍，默认关闭"],
        ["底部 12% 上滑", "工具条（可选）", "与中键唤出重复，二选一，默认关闭"],
    ],
    widths=[3.0, 4.0, 9.6],
    size=9,
)
bullet("首页再往前翻、末页再往后翻：底部居中显示「第一页 / 最后一页」1.2 秒（黑色小字、无底色），不做抖动动画（抖动要连续刷新）。", bold_prefix="边界：")
bullet("两次翻页最小间隔 200ms：墨水屏刷新会排队，连点会导致「点了很多下，画面一次跳好几页」。", bold_prefix="节流：")

h3("不要翻页动画，但必须有翻页反馈")
para(
    "这一条需要说清楚，因为它容易被误解成「为了省事不做动画」。"
)
callout(
    "为什么真正的翻页动画在墨水屏上做不了",
    [
        "翻页动画依赖 30fps 以上的连续重绘。墨水屏单次刷新就要 100～600ms，连续帧会在屏幕上留下轨迹，翻到第三帧时前一帧还没消失。",
        "A2 / 极速模式确实快，但会丢灰阶——正文文字发虚、细笔画断裂，正好毁掉阅读本身。",
        "结论：动画不是「流畅度」问题，是「残影」问题。在这个约束下，动画的代价大于收益。",
    ],
    fill=WARN_FILL,
    bar=DANGER,
)
para(
    "但「没有动画」不等于「没有反馈」。从点击到新页可读有 200～600ms 的延迟，这段时间里屏幕毫无变化，"
    "孩子会以为是没点到而反复点击——这才是真正要解决的问题。"
)
table(
    ["方案", "做法", "刷新成本", "建议"],
    [
        ["无反馈", "点击后直接替换整页", "0", "原版式采用（M0 真机验证后确定）"],
        ["静态反馈", "点击区域反色 60～70ms，随后整页替换", "1 次局刷 + 1 次页面刷新", "已否决：真机验证在阅读中反而干扰"],
        ["页码角标", "翻页后浮现页码若干秒后消失", "与页面同一次刷新", "已否决：重排模式改为常驻页码"],
        ["常驻页码", "重排模式底部居中，11sp 黑色小字，无底色", "与正文同一次刷新", "重排模式采用"],
        ["过渡动效", "1～2 帧的位移动画（不是翻卷）", "每帧一次全刷，残影明显", "仅 BSR 快刷机型作为可选项，默认关闭"],
    ],
    widths=[3.0, 7.4, 3.4, 3.8],
    size=9,
)
callout(
    "M0 真机结论：瞬时反馈反而干扰阅读",
    [
        "在 Tab10C Pro 上实测 70ms 侧边高亮 + 1.4 秒页码角标：原版式阅读时，高亮块每次翻页都会「闪一下」，"
        "而墨水屏的刷新本就带有一次可见变化，两者叠加后视觉噪声明显大于收益。",
        "结论已写入设计：除非「点击到新页可读」超过 800ms，否则不做任何瞬时视觉反馈。"
        "判断反馈是否必要，看的是重复点击率这一条数据，而不是主观上的「感觉没反应」。",
        "重排模式例外：页码改为常驻的黑色 11sp 小字（底部居中、无底色），与正文同一次刷新，成本为零。",
    ],
    fill=WARN_FILL,
    bar=DANGER,
)

h3("页码与进度")
bullet("重排模式常驻：底部居中 11sp 黑色小字「12 / 258」，无底色；原版式不显示任何页码。", bold_prefix="页码：")
bullet("只在工具条里显示完整进度条，且以「字符位置」而非「页码」为准——字号可变，页码会变，字符位置不会。", bold_prefix="进度：")
bullet("恢复阅读位置时，按字符位置还原并落到该位置所在的页首，而不是按页码还原。", bold_prefix="续读：")

h3("排版参数")
table(
    ["模式", "版心", "字号", "留白"],
    [
        ["PDF 原版式", "满屏按高度适配，配合裁白边", "—", "四周 8dp，不额外留白"],
        ["重排文本", "每行 26～30 字", "22～26sp 可调", "上下各 ≥ 8%，不要撑满"],
    ],
    widths=[3.4, 7.0, 3.2, 4.0],
    size=9,
)
para(
    "重排模式不能撑满：992dp 高、22sp、30 字/行，一页能塞 600 字。小学生一页读 600 字再回来答 5 道题，前面的内容已经忘了。"
    "阅读页的目标是「一页刚好一屏且不空」，不是「塞满屏幕」。",
    size=9.5,
    color=MUTED,
)

h3("验收标准（写进测试用例）")
table(
    ["项目", "门槛", "说明"],
    [
        ["点击到新页可读", "≤ 500ms", "BALANCED 刷新模式下"],
        ["连续翻 20 页残影", "正文区无可读性下降", "配合每 10 页一次全刷"],
        ["儿童误翻率", "< 2%", "5 人可用性测试，误触导致的非预期翻页"],
        ["阅读区高度利用率", "≥ 90%", "不含系统状态栏"],
        ["重复点击率", "< 5%", "同一页 1 秒内被点击两次的比例"],
    ],
    widths=[4.0, 5.0, 6.6],
    size=9,
)

h2("三个核心闭环", "5.4")
callout(
    "闭环 A：计时阅读 → 理解测试 → 错因 → 推荐",
    [
        "选择材料（系统/自建/PDF 段落）→ 分页阅读（计时，失焦暂停）→ 点「我读完了」→ 结算页显示用时/速度/置信度 → "
        "自动进入 3～5 题理解测试 → 判分 → 错因归类 → 推荐下一个训练（定位/词义/推理）→ 写入成长曲线。",
        ("关键设计：", "结算页不显示分数压力，只显示「用时」和「读完了一份 250 字的文章」；速度和正确率放在结果页，且只跟自己的历史比。"),
    ],
    fill=OK_FILL,
    bar=OK,
)
callout(
    "闭环 B：词组训练 → 正确率门槛 → 难度调整",
    [
        "从当日阅读材料中抽取 10 个语义单元 → 逐个闪现（可调 200～600ms）→ 延迟 1.5s → 四选一（含形近/近义干扰项）→ "
        "记录正确与反应时 → 结算：正确率、平均反应时、需巩固的词 → 若正确率 ≥90% 且反应时 ≤1.2s 则升一级。",
    ],
)
callout(
    "闭环 C：PDF 导入 → 文本层检测 → 段落选材 → AI 出题",
    [
        "导入 PDF → 逐页提取文本并计算文本覆盖率 → 标记「可直接用 / 需 OCR / 不可用」→ 阅读时按章节浏览 → "
        "长按选中段落「转为训练材料」→ 本地难度评估 → 生成 3～5 题 → 三道校验 → 通过则可用，未通过进复核队列。",
    ],
)

h2("指标体系：六个指标，全部可重算", "5.5")
table(
    ["指标", "定义", "口径与算法", "采集时机", "展示与门槛"],
    [
        ["阅读速度", "每分钟阅读字数", "countedChars / activeMs × 60000；中位数聚合；剔除 <20s 与 >20min 的记录",
         "每次计时阅读", "周/月中位数；无历史时显示「数据不足」"],
        ["理解正确率", "答对题数 / 总题数", "客观题自动判分；开放题 AI 评分 + 置信度，低置信度不计入",
         "每次理解测试", "近 10 次滚动窗口；< 3 次不显示趋势线"],
        ["有效理解速度", "速度 × 正确率", "仅当正确率 ≥ 70% 才计算；单位字/分钟", "自动派生",
         "与速度分开显示，避免误导"],
        ["识别自动化率", "正确且反应 ≤1.2s 的词组占比", "phrase_attempts 聚合", "每次词组训练",
         "用于难度升降级判定"],
        ["周阅读量", "一周计入统计的总字数", "按 localDateKey 聚合 countedChars", "自动",
         "目标可由家长设置，默认年级值"],
        ["坚持度", "本周完成训练的天数 / 计划天数", "按 localDateKey 去重计数", "自动",
         "用连续天数呈现，不用百分比施压"],
    ],
    widths=[2.6, 3.4, 6.4, 2.6, 3.6],
    size=9,
)
para(
    "重申一条儿童产品原则：所有曲线只和孩子自己的历史比，不做同龄人排名。计划书提到的「阶段测评」建议做成「能力画像快照」（四个维度各一个分位），"
    "而不是「你在同龄人中排前 20%」——后者会让训练动机从「我想变强」变成「我怕变差」。",
    size=9.5,
    color=MUTED,
)


# ------------------------------------------------------------ 5.6 版面分析
h2("版面分析：页边批注识别怎么才算通用", "5.6")

para(
    "计划书没有回答一个问题：PDF 导入后做重排时，印在页边的批注怎么办？"
    "中文儿童读物普遍把「名师导读」「阅读理解」印在正文栏外的圆角框里，"
    "重排时必须去掉，否则批注会挤进正文句子中间，孩子读起来是断裂的。"
    "这件事的难点不在「找出页边」，而在于不能按位置一刀切——双栏书的右栏、"
    "教材的图表说明都在页边，删错就是删正文。",
    size=9.5,
)

para("先后试过三条思路，全部失败，失败原因值得写进设计文档：", size=10, bold=True)

table(
    ["思路", "实际现象", "为什么不行"],
    [
        ["字号 + 正文框",
         "批注 10pt、正文 11pt，判据「小于 0.9 倍」不触发，整页 32 行全判正文",
         "字号只差 9%。阈值再松，正文里的小字（图注、生词）也会被吞掉"],
        ["像素墨迹带投影（k2pdfopt 路线）",
         "真机面板显示「墨迹带：没取到」；能取到时，装饰框与栏线又把带子连成一片",
         "位图分析是为扫描件设计的。原生 PDF 有文本层，走位图是舍近求远"],
        ["行级 bbox 分析",
         "批注与正文被合成同一行，行框横跨 x 51–397，位置判据全部失效",
         "MuPDF 按基线合并同一行的字符，行级信息已经把两栏混在一起了"],
    ],
    widths=[4.2, 6.4, 6.6],
    size=9,
)

para("最终方案是五条规则叠加，缺一条都会在真实页面上翻车：", size=10, bold=True)

numbered([
    "按字符间隙切段：间隙超过 0.6 倍字高就断开，先把「一行」拆成「视觉段」。"
    "这是最关键的一步，不做这一步，后面全部无从谈起。",
    "横向覆盖直方图定正文区：每段在自己覆盖的每一列投一票，票数过半的连续区间就是正文区。"
    "不用列聚类——聚类一次错误合并会改变列的横向范围，后面的行全跟着错。",
    "正文区为空时整页当正文：插图页、章节扉页本来就该全部保留。",
    "正文按行距切成多个纵向块：一页里「正文 + 词海拾贝 + 阅读鉴赏」是常态，"
    "只认一个块会把上半页正文当页眉删掉。",
    "安全阀：判成非正文的字数一旦超过正文字数，整页标签退回正文。"
    "宁可留下批注，也不能删掉正文。",
], size=9.5)

para(
    "四条中文儿童读物（共 1014 页）上的实测结果，判定口径与最终实现完全一致：",
    size=10,
    bold=True,
)

table(
    ["书", "页数", "版面类型", "判出批注的页", "批注字占比", "误删正文"],
    [
        ["鲁滨孙漂流记", "258", "页边批注框", "226（88%）", "7.4%", "0 页"],
        ["昆虫记", "260", "页边批注框（同系列）", "218（84%）", "8.6%", "0 页"],
        ["海底两万里", "326", "纯正文 + 目录", "22（7%）", "0.3%", "0 页"],
        ["野犬王朝", "170", "图文纪实", "1（0.6%）", "0.1%", "0 页"],
        ["合计", "1014", "—", "467（46%）", "4.6%", "0 页"],
    ],
    widths=[3.4, 1.8, 5.0, 3.4, 2.6, 2.4],
    size=9,
    first_col_bold=True,
)

para(
    "这张表要读出的信息有两条。第一，规则在「有页边批注」的同类版面上跨出版社成立（88% / 84%），"
    "不是对一本书调参调出来的。第二，在「没有页边批注」的版面上不会误删正文——"
    "海底两万里多出来的 22 页是目录页码和插图页的零散字符，删掉它们无害。"
    "换句话说，「会不会删错正文」这个问题，四本书上都是 0。",
    size=9.5,
    color=MUTED,
)

callout(
    "已知局限（写进验收用例，不藏着）",
    [
        ("混合版面页：", "「阅读鉴赏」这类横跨整页的框会把正文区撑宽，左栏批注漏判。"
                       "结论是「批注没剔干净」，不是「正文被删」。四本书里约 10 页。"),
        ("目录页：", "右侧页码列会被判成批注。删掉目录页码无副作用。"),
        ("扫描件：", "没有文本层，这套方法整体失效，必须走 OCR 或位图方案。"),
    ],
    fill=WARN_FILL,
    bar=RGBColor(0x9A, 0x3A, 0x2A),
    size=9.5,
)

para(
    "最后是三条不写进算法、但上线前必须钉死的工程约束："
    "①页脚纯数字的页码要在算正文块之前摘出来，否则会被并进正文块，重排后每页末尾多一个数字；"
    "②正文区外的 1～2 字碎片（装饰边框、换行处的孤立字）单独标「丢弃」，"
    "但正文区内的两字行不能碰——段落末尾的「的。」就是两个字，删了就是丢字；"
    "③所有判定必须能一键回退到「纯文本提取」，AI 出题、词组训练都不该被版面分析卡住。",
    size=9.5,
)

# ============================================================ 六、技术 ===
doc.add_page_break()
h1("技术架构", "六")

h2("分层与模块边界", "6.1")
para("总体沿用计划书的 Clean Architecture，但把「墨水屏」从 UI 细节提升为一级抽象，并把「文本度量」独立成 core 模块。")
table(
    ["层", "模块", "职责", "禁止事项"],
    [
        ["表现层", ":feature:*（home/reading/phrase/comprehension/progress/library/reader/settings）",
         "Compose 或 View 页面、状态管理、导航", "不得直接依赖 Room DAO、OkHttp、厂商 SDK"],
        ["领域层", ":domain", "实体、用例、仓库接口、指标计算规则", "不得依赖 Android framework（除纯 Kotlin 类型）"],
        ["数据层", ":data", "Room 实现、DataStore、Provider 实现、文件与缓存", "不得出现 UI 类型"],
        ["基础设施", ":core:common / :core:database / :core:network / :core:ai / :core:eink / :core:text",
         "跨模块共享能力", "core 之间不得循环依赖"],
        ["装配", ":app", "Application、DI 装配、导航图", "不得写业务逻辑"],
    ],
    widths=[1.8, 5.6, 5.4, 4.4],
)
para(
    "用 Gradle 多模块 + convention plugin 统一 compileSdk、Kotlin 版本、Compose 编译器版本和 Lint 规则。"
    "模块化的直接价值不是「架构好看」，而是编译速度和「禁止 feature 之间互相引用」这条约束能被编译器强制执行。",
    size=9.5,
    color=MUTED,
)

h2("依赖选型（含不选它的理由）", "6.2")
table(
    ["用途", "选择", "许可证", "说明与风险"],
    [
        ["UI", "Jetpack Compose (BOM) + Material 3", "Apache-2.0", "训练/表单页主力；阅读页见 D3"],
        ["导航", "Navigation Compose（或类型安全导航）", "Apache-2.0", "—"],
        ["依赖注入", "Hilt", "Apache-2.0", "编译期校验，优于 Koin 的运行时才发现缺失"],
        ["数据库", "Room + KSP", "Apache-2.0", "支持 schema 导出与迁移测试"],
        ["键值配置", "DataStore (Proto 或 Preferences)", "Apache-2.0", "替代 SharedPreferences"],
        ["网络", "OkHttp + kotlinx.serialization", "Apache-2.0", "手写 DTO 比 Retrofit 更适合多 Provider 场景"],
        ["PDF 渲染", "PdfiumAndroid", "Apache-2.0（含 PDFium BSD-3）", "需做 ABIs 裁剪控制包体"],
        ["PDF 文本", "PDFBox-Android", "Apache-2.0", "大文件内存需流式处理"],
        ["图表", "Vico", "Apache-2.0", "Compose 原生；墨水屏需关动画"],
        ["图片", "Coil", "Apache-2.0", "封面加载"],
        ["EPUB（后续）", "Readium Kotlin Toolkit", "BSD-3-Clause", "模块化，支持 EPUB/PDF；V1 不引入"],
        ["OCR（后续）", "ML Kit Text Recognition v2 / PaddleOCR-Android", "需核对 Google SDK 条款", "中文手写与竖排效果需实测"],
        ["加密", "Android Keystore + 自实现 AES-GCM", "平台 API", "规避 androidx.security-crypto 的维护停滞"],
    ],
    widths=[2.6, 5.4, 3.4, 5.8],
    size=9,
)

h2("三个关键实现要点", "6.3")
h3("① 文本度量必须唯一")
para(
    "TextMetrics 放在 :core:text，只暴露 countReadableChars(text) 与 splitSentences(text)、splitPhrases(text)。"
    "所有速度、字数、进度都从这里取数。附单元测试：中英混排、全角标点、emoji、换行、零宽字符、繁体。"
)
h3("② 分页引擎要可预测")
para(
    "不要在运行时用 TextMeasurer 反复试排（墨水屏上重排会闪）。做法：用 Paint/TextPainter 按固定版心测量，"
    "把「每页行数 × 每行字数」作为版式参数（如 14 行 × 22 字），按段落边界断页并缓存页 → 字符区间映射。"
    "这样页码稳定、进度可恢复，且翻页只需要一次整页绘制。"
)
h3("③ 题目与原文的锚定")
para(
    "每道题存 evidenceStart / evidenceEnd（相对于 material.body 的字符偏移）。前端「查看原文」直接跳到该区间并高亮。"
    "偏移量在数据入库时一次性算好，不要存页码（页码会随字号设置变化）。"
)

# ============================================================ 七、数据 ===
h1("数据模型", "七")

h2("五条设计原则", "7.1")
numbered(
    [
        ("原始记录永不覆盖。", "只追加，不更新。聚合值全部用查询算出来，不落冗余列——这不是性能洁癖，而是为了口径变更后能重算全部历史。"),
        ("每张记录表带 profileId。", "V1 只有一个档案也带，值为 1。这是最便宜的未来保险。"),
        ("双时间字段。", "startedAtUtc（毫秒）+ localDateKey（yyyy-MM-dd，按设备时区）。聚合按 localDateKey，跨时区/夏令时才不会错。"),
        ("带口径版本。", "reading_sessions 与 comprehension_tests 带 metricSchemaVersion，指标算法升级后可标记「旧口径」并批量重算。"),
        ("AI 产物全部落库并带来源。", "题目、文章、分析结果都要记 providerId + model + promptVersion + 生成时间，便于回收与追责。"),
    ]
)

h2("表清单", "7.2")
table(
    ["表", "关键字段", "说明"],
    [
        ["profiles", "id, name, grade, birthYearMonth, readingLevel, createdAt", "多档案预留"],
        ["materials", "id, title, body, sourceType, sourceRef, charCount, difficulty, grade, createdAt",
         "sourceType: builtin / pdf / custom / ai"],
        ["books", "id, uri, title, pageCount, format, textLayerStatus, coverPath, importedAt", "textLayerStatus: ok / partial / none"],
        ["book_chapters", "id, bookId, idx, title, startPage, endPage", "章节切分结果"],
        ["reading_sessions", "id, profileId, materialId, mode, startedAtUtc, endedAtUtc, activeMs, pausedMs, countedChars, speedCpm, confidence, abandoned, metricSchemaVersion",
         "核心事实表"],
        ["comprehension_tests", "id, sessionId, materialId, source, providerId, promptVersion, createdAt", "一次测试一组题"],
        ["questions", "id, testId, type, stem, optionsJson, answerKey, explanation, evidenceStart, evidenceEnd, evidenceQuote, bloom, difficulty, confidence, status",
         "status: ok / flagged / rejected"],
        ["answers", "id, questionId, selectedJson, textAnswer, isCorrect, score, errorTag, latencyMs, answeredAt", "errorTag 见 5.5"],
        ["phrase_sets / phrase_items", "setId, text, charCount, level, splitRule", "语义单元切分结果"],
        ["phrase_attempts", "id, itemId, shownMs, delayMs, result, reactionMs, at", "result: correct / wrong / timeout"],
        ["ai_providers", "id, name, baseUrl, model, paramsJson, isDefault, taskRoutingJson", "不存明文 Key（Key 入 Keystore）"],
        ["ai_calls", "id, providerId, taskType, promptVersion, inputChars, outputChars, promptTokens, completionTokens, latencyMs, status, errorCode, at, costEstimate",
         "成本与质量分析的唯一数据源"],
        ["plans / plan_tasks", "id, profileId, weekStart, payloadJson, completed", "训练计划"],
    ],
    widths=[3.6, 8.4, 4.6],
    size=8.5,
)

h2("迁移与口径变更", "7.3")
para(
    "Room 开启 schema 导出（exportSchema = true）并纳入版本控制，每次改表都要有迁移测试。"
    "口径变更走「加版本 → 后台重算 → 双写对照一周」的流程，不要在用户无感知的情况下改算法，否则家长会发现「上周 120，这周变成 96」。"
)

# ============================================================ 八、AI ===
doc.add_page_break()
h1("AI 子系统设计", "八")

h2("只用一种协议：OpenAI 兼容", "8.1")
para(
    "把所有 Provider 归一到 /chat/completions（含少量差异适配），不为每家写 SDK。国内主流服务与本地 Ollama、vLLM 基本都兼容这个协议，"
    "这直接实现了计划书要的「供应商无关」。差异点集中在三处，用能力标记处理："
)
table(
    ["差异点", "处理方式"],
    [
        ["结构化输出", "能力位 supportsJsonSchema / supportsJsonMode / 只能靠提示词；降级链：schema → json_object → 纯提示 + 严格解析"],
        ["流式输出", "训练页不做流式（一次生成完再展示），文章生成可用流式；统一在 Provider 层屏蔽"],
        ["字段命名与错误码", "适配层映射为统一 LlmError(code, httpStatus, retryable)，重试策略只看 retryable"],
        ["模型名", "一律来自配置，不硬编码。服务商模型名和别名变动频繁，代码里出现 deepseek-* 之类的字面量就算缺陷"],
    ],
    widths=[3.2, 13.4],
)

h2("任务类型与输出契约", "8.2")
table(
    ["任务", "输入", "输出", "耗时/成本量级", "V1"],
    [
        ["ARTICLE_GEN 文章生成", "年级、字数、主题、生字范围", "标题 + 正文 + 难度自评", "2～5s / 低", "做"],
        ["QUESTION_GEN 出题", "原文（≤3000 字）、年级、题型配比", "3～5 题，含答案/解析/证据区间/置信度", "4～10s / 低", "做"],
        ["PHRASE_SPLIT 词组切分", "一段文本", "语义单元数组 + 每单元难度", "<2s / 极低", "做"],
        ["DIFFICULTY_EVAL 难度评估", "文章正文", "1～6 级 + 依据", "<3s / 极低", "V1.1"],
        ["ERROR_ANALYSIS 错因分析", "错题 + 原文", "错因标签 + 建议", "3～8s / 低", "V1.1"],
        ["WEEKLY_PLAN 个性化计划", "近 4 周数据", "下周计划 JSON", "5～10s / 中", "V1.2"],
    ],
    widths=[4.4, 4.6, 4.4, 2.6, 1.6],
    size=9,
)
para(
    "出题的 JSON 契约必须极严格：字段名、类型、枚举值、数组长度全部限定，并明确「evidenceQuote 必须是原文的连续子串」。完整示例见附录 B。"
)

h2("三道质量防线与成本控制", "8.3")
para("具体校验规则见 P5，这里补充工程侧的三个约束：")
bullet("生成的题目落库缓存，键为 (materialId, taskType, promptVersion, modelId)。同一篇文章第二次打开不再调用 API。", bold_prefix="缓存：")
bullet("出题时只发送选中的段落（≤3000 字），不要把整本书塞进上下文——既省钱，也显著降低幻觉率。", bold_prefix="分块：")
bullet("AI 全部功能可关闭；关闭后自动使用本地题库；任何 API 失败都在 3 秒内降级并给出一句人话提示（「网络不太好，先做这套题」），不弹技术错误。", bold_prefix="降级：")

h2("成本估算", "8.4")
table(
    ["场景", "单次消耗（估）", "单次成本（估）", "每天 5 次 × 30 天", "说明"],
    [
        ["生成一篇文章（300 字）", "~400 in / ~600 out tokens", "≈ $0.0004", "≈ ¥0.4/月", "按主流国产模型 $0.28/$0.42 每百万 token 量级估算"],
        ["一组阅读理解题（5 题）", "~3000 in / ~1200 out tokens", "≈ $0.0013", "≈ ¥1.4/月", "含原文与解析"],
        ["词组切分（一段）", "~500 in / ~300 out tokens", "≈ $0.0002", "≈ ¥0.2/月", "可用本地词表替代"],
    ],
    widths=[4.6, 4.4, 2.8, 3.2, 4.6],
    size=8.5,
)
callout(
    "结论：成本不是瓶颈，质量才是",
    ["按上面的量级，一个孩子每天高频使用的 AI 成本在每月 2 元人民币以内。这意味着不该为了省钱而牺牲出题质量——"
     "真正的稀缺资源是「家长的信任」和「孩子做错的题」。把预算花在证据校验、二次校验和坏题回收上，比省 token 划算得多。"],
    fill=OK_FILL,
    bar=OK,
)

h2("密钥与隐私", "8.5")
bullet("Key 用 Android Keystore 生成不可导出的 AES 密钥，加密后存 DataStore；不使用已停止维护的 androidx.security-crypto。", bold_prefix="存储：")
bullet("Key 只在发起请求时解密到内存，用完清引用；不写入日志、不进入崩溃上报、不进入备份（Android 备份需显式排除）。", bold_prefix="使用：")
bullet("日志只记字符数与状态码，不记正文；如需排查，提供「用户主动导出脱敏请求记录」的开关。", bold_prefix="日志：")
bullet("界面上明确告知「使用 AI 时，所选段落会发送给您配置的模型服务商」，并给出关闭入口。这是合规要求，也是信任基础。", bold_prefix="告知：")

h2("Prompt 版本管理", "8.6")
para(
    "把 Prompt 当代码管理：放在 :core:ai 的 assets/prompts/ 下，文件名带版本（question_gen.v3.txt），"
    "每份 Prompt 有元信息（适用年级、输出契约版本、变更说明）。所有生成记录都带 promptVersion，"
    "这样「换个说法后坏题率从 8% 降到 3%」这类结论才能被验证。"
)

# ============================================================ 九、墨水屏 ===
doc.add_page_break()
h1("彩色墨水屏适配方案", "九")

h2("先承认硬件事实", "9.1")
table(
    ["事实", "对设计的影响"],
    [
        ["E Ink Kaleido 3：4096 色、16 灰阶；黑白 300ppi，彩色仅 150ppi",
         "彩色区域的分辨率只有黑白的一半，细线（<2dp）、小字彩色、浅色底纹会糊成一片。彩色只能用来做大面积、高饱和的强调。"],
        ["彩色饱和度显著低于 LCD，颜色偏灰",
         "不要用「浅红 / 浅绿」区分内容，要用深色 + 形状/图标双重编码（色弱用户同样受益）。"],
        ["Android 没有统一的 EPD 刷新 API",
         "全刷/局刷的实际行为由系统 EPD 控制器决定；Onyx 等厂商提供 EpdController 一类接口，但需要向厂商申请 SDK。"],
        ["刷新耗时：局刷数十毫秒到百毫秒级，全刷（GC）可达约 600ms 并伴随黑白闪烁",
         "翻页必须整页一次绘制，禁止逐元素渐入；全刷只在必要时（如进入新章节、退出阅读）触发。"],
        ["残影是物理特性，不是 bug",
         "需要在「清晰度」与「闪烁频率」之间做产品取舍，并把策略做成可配置项。"],
    ],
    widths=[6.4, 10.2],
    size=9,
)
para(
    "参考：E Ink 官方 Kaleido 3 规格页、Onyx 公开的 Android Demo 仓库（Apache-2.0）与 EPD 更新模式说明，链接见文末。",
    size=8.5,
    color=MUTED,
)

h2("EInkAdapter：接口在 core，实现在可插拔模块", "9.2")
para("核心原则（也是计划书强调的）：业务模块只依赖接口，厂商 SDK 通过反射加载，绝不出现在编译期依赖里。")
code_block(
    """
// :core:eink —— 业务层只见这些类型
enum class RefreshMode { QUALITY, BALANCED, FAST }

data class EInkCapabilities(
    val vendor: String?,          // "onyx" / "bigme" / null(通用)
    val supportsRegionRefresh: Boolean,
    val supportsColor: Boolean,
    val colorGamutNote: String?,
)

interface EInkController {
    fun capabilities(): EInkCapabilities
    fun setAppRefreshMode(mode: RefreshMode)
    /** 整屏高质量刷新，用于清残影（例如每翻 10 页、退出阅读时） */
    fun requestQualityRefresh(view: View)
    /** 局部区域刷新；不支持时退化为 invalidate(rect) */
    fun requestRegionRefresh(view: View, rect: Rect)
    /** 进入/退出阅读页时的模式切换，成对调用 */
    fun enterReadingMode(view: View)
    fun exitReadingMode(view: View)
}

// 默认实现：不依赖任何厂商 SDK
class NoOpEInkController : EInkController { /* invalidate + 版本号控制降级 */ }

// 厂商实现放在 :core:eink-onyx，通过反射或 ServiceLoader 装配，
// :app 在启动时按 Build 配置与运行时探测结果选择实现。
"""
)

h2("刷新策略表（可配置，不是硬编码）", "9.3")
table(
    ["场景", "刷新模式", "策略", "预期观感"],
    [
        ["阅读页翻页", "BALANCED（局刷）", "整页一次绘制，不逐元素动画", "轻微闪一下，可接受"],
        ["每 10 页 / 章节切换", "QUALITY（GC 全刷）", "主动清残影", "明显黑白闪一次"],
        ["进入阅读页", "QUALITY", "清一次残影再开始", "开场闪一次，之后稳定"],
        ["训练页选项切换", "FAST（局刷）", "只刷变化区域", "基本无感"],
        ["结果页 / 图表", "QUALITY", "静态一次成图", "清晰无残影"],
        ["家长列表滚动", "FAST", "允许滚动但限制列表项复杂度", "轻微拖影"],
    ],
    widths=[3.6, 3.4, 5.2, 4.4],
    size=9,
)

h2("排版与视觉规范", "9.4")
table(
    ["项目", "规范", "理由"],
    [
        ["正文", "20～24sp 可调（默认 22sp），行距 1.6，首行缩进 2 字", "墨水屏实际观感比 LCD「小一号」，24sp 起步才舒适"],
        ["每页字数", "14 行 × 22 字 ≈ 308 字（10.3 寸）", "页大小固定，分页可预测，进度可恢复"],
        ["字体", "系统黑体/宋体优先，灰度抗锯齿", "次像素抗锯齿在低色域屏上会发虚"],
        ["正文颜色", "#1A1A1A 而非纯黑，背景 #FAFAF7 米白", "降低反差刺激，长时间阅读更舒适"],
        ["强调色", "深红 #8C2F1E / 深蓝 #0B4F8A / 深绿 #1E6B3A，线宽 ≥ 2dp", "Kaleido 3 彩色 150ppi，浅色细线不可见"],
        ["按钮", "最小 48dp，实心块状，禁用描边按钮", "描边在墨水屏上易断裂"],
        ["图标", "面性图标，不用线性细图标", "细线在低分辨率彩色层上丢失"],
        ["禁用项", "涟漪、转场动画、阴影/海拔、渐变、半透明遮罩", "每一项都会触发额外重绘或显示为噪点"],
        ["翻页手势", "点击左右 1/3 区域或大按钮翻页，禁用滑动翻页", "滑动翻页需要连续重绘，墨水屏体验极差"],
    ],
    widths=[2.4, 8.0, 6.2],
    size=9,
)

h2("验收标准（可量化，写进测试用例）", "9.5")
table(
    ["项目", "门槛", "测量方法"],
    [
        ["翻页响应", "点击到画面更新完成 ≤ 400ms（BALANCED 模式）", "埋点：onClick → onDraw 完成"],
        ["残影", "连续翻 20 页后，正文区域无可见上一页残留", "人工目视，固定测试文章"],
        ["全刷频率", "正常阅读 10 分钟内被动全刷 ≤ 2 次", "计数 EPD 全刷调用与系统触发"],
        ["单页渲染", "PDF 页面渲染 ≤ 300ms（缓存命中 ≤ 30ms）", "Trace 采样"],
        ["长时稳定", "连续阅读 60 分钟无崩溃、Native 内存增长 < 20MB", "LeakCanary + Android Studio Profiler"],
        ["色彩可辨识", "5 米外/正常距离下能区分红/绿/蓝强调色", "3 人盲测，正确率 ≥ 90%"],
    ],
    widths=[2.8, 7.0, 6.8],
    size=9,
)

h2("目标机型专项：文石 BOOX Tab10C Pro", "9.6")
para("机型已锁定，下面这些参数直接改变了三个设计决定：版心字数、Bitmap 缓存策略、以及刷新模式的归属。")
table(
    ["项目", "参数", "对本项目的含义"],
    [
        ["屏幕", "10.3 英寸 Kaleido 3；黑白 2480×1860（300ppi），彩色 1240×930（150ppi）",
         "版心可做到 16 行 × 22～24 字；彩色层只有黑白层 1/4 的像素数，彩色只能用于大色块"],
        ["刷新", "自研 BSR 快刷芯片 + 残影自清除",
         "彩墨里刷新体验最好的机型之一；但「何时全刷」由系统决定，App 只争取部分控制权"],
        ["SoC / 内存", "高通八核最高 2.8GHz；6GB LPDDR4X；128GB + TF 扩展",
         "PDF 整页 Bitmap 缓存必须有硬上限，见下面的内存算术"],
        ["系统", "Android 12，可装 GMS",
         "后续 OCR 可用 ML Kit；同时意味着这是台通用平板，儿童模式的应用约束要靠 App 自己做"],
        ["价格", "约 4799 元",
         "测试预算按 1 台主力 + 1 台备用估算，别指望「多买几台做兼容矩阵」"],
    ],
    widths=[2.2, 7.4, 7.0],
    size=9,
)

h3("内存算术：为什么 PDF 不能整页缓存")
para(
    "2480 × 1860 像素 × 4 字节（ARGB_8888）≈ 18.4MB / 页。缓存 5 页就是 92MB，再加上 pdfium 的原生内存和解码缓冲，"
    "在 6GB 内存的设备上很容易撞到 Android 的应用堆上限（通常 256～512MB）。",
    size=9.5,
)
bullet("PdfRenderer 只接受 ARGB_8888，传 RGB_565 会直接抛 IllegalArgumentException: unsupported pixel format（M0 实测踩到）。内存只能靠尺寸省，不能靠降格式。", bold_prefix="像素格式：")
bullet("先按可用区域算出「刚好放得下」的位图尺寸再渲染，单页 5–18MB；只缓存当前页，翻页时释放上一页（重新渲染比 OOM 便宜）。", bold_prefix="尺寸与缓存：")
bullet("缩放时先降采样渲染再上屏，不要渲染原尺寸后靠 ImageView 缩小——那是最常见的内存爆点。", bold_prefix="缩放：")

h3("八项实测清单（M0 的验收依据）")
table(
    ["#", "测什么", "怎么测", "通过标准", "不通过时的退路"],
    [
        ["1", "翻页残影", "系统「应用优化」分别设高清 / 普通 / 快速，各连翻 20 页", "快速模式下正文区无可见残影", "App 内主动触发全刷（见第 4 项）"],
        ["2", "翻页延迟", "打点 onClick → onDraw 完成", "快速 ≤400ms，高清 ≤800ms", "降像素密度；阅读页改 View 实现"],
        ["3", "Compose 可行性", "分页阅读 Demo，禁用全部动画", "无闪屏、无整屏重绘、无涟漪", "阅读页退回传统 View"],
        ["4", "全刷可控性", "接 onyxsdk-device，试 EpdController.invalidate(view, FULL)", "能主动触发一次干净的全刷", "改为提示家长用系统手势清残影"],
        ["5", "PDF 渲染", "PdfRenderer 与 pdfium 各渲 20 页，记录耗时与内存", "≤300ms/页且无 OOM", "降低渲染倍率 + 预渲染下一页"],
        ["6", "彩色可辨识", "红 / 蓝 / 绿块与 2dp 线条，正常阅读距离目视", "3 人盲测辨识率 ≥90%", "改用深色大色块 + 形状双重编码"],
        ["7", "中文 PDF 提取", "20 份真实文件（教材、绘本、扫描件各若干）", "可用率 ≥80%", "把 OCR 从 V1.1 提到 V1"],
        ["8", "长时稳定", "连续翻 300 页，记录内存曲线", "内存增长 <50MB，无崩溃", "查 Bitmap 泄漏与缓存未释放"],
    ],
    widths=[0.8, 2.6, 5.6, 4.0, 3.6],
    size=8.5,
)

callout(
    "这台机器上最容易被忽略的一条规则",
    ["BOOX 的刷新模式有两层：系统级，和每个 App 的应用级。据官方说明，只有当系统处于「普通模式」时，App 级设置才生效；"
     "系统切到「快速 / 极速」时以系统为准。这意味着我们的 EInkAdapter 只能「争取」控制权，不能「假定」拥有它。",
     ("所以产品上要有一步「刷新引导」：", "首次进入阅读页时，用一屏图文告诉家长把本 App 的应用优化设为哪个模式，并在检测到模式不匹配时给一个非打扰提示。"
      "这一步看起来土，但它能把「翻页有残影」的差评挡在门外。")],
    fill=WARN_FILL,
    bar=DANGER,
)

# ============================================================ 十、执行 ===
doc.add_page_break()
h1("执行方案", "十")

h2("策略调整：从「六阶段瀑布」改为「风险前置 + 垂直切片」", "10.1")
para(
    "计划书的六阶段是按模块横切的：先全部基础，再做阅读，再做测试，再做 PDF，再做 AI，最后优化。"
    "这种排法的问题是：任何一个模块都要等到很晚才有真实用户反馈，而最早暴露风险的阶段被排在了最后。"
)
para("建议改成两条原则叠加：")
numbered(
    [
        ("风险前置。", "把「最可能推翻架构」的事情放在第 0 阶段做完：真机墨水屏表现、PDF 渲染与提取、Compose 在阅读页的可用性。"),
        ("垂直切片。", "M2 结束时就要有一个「选文章 → 计时读完 → 答 3 题 → 看到速度」的完整可跑闭环，而不是「阅读模块做完了但还不能答题」。"
         "有了这个闭环，才能让自己孩子每天用，才能在两三周内推翻错误的交互假设。"),
    ]
)
table(
    ["对比项", "计划书原方案", "本方案", "差异原因"],
    [
        ["墨水屏验证", "第 6 阶段（约第 16 周）", "M0（第 1～2 周）", "它会反向约束 UI 架构，晚发现等于返工"],
        ["PDF", "第 4 阶段，V1 必须", "M5，V1.1 前半可接受", "技术风险最高、用户价值可用「内置文章 + 粘贴文本」先替代"],
        ["AI", "第 5 阶段，V1 必须", "M6，可用本地题库 + 手工填题过渡", "AI 是增强，不是闭环前提"],
        ["首个可用版本", "第 6 阶段末", "M4 末（约第 10～12 周）", "先让自己孩子用起来，再谈功能"],
    ],
    widths=[2.6, 4.6, 4.6, 5.8],
    size=9,
)

h2("里程碑", "10.2")
table(
    ["阶段", "周期", "核心交付", "验收标准", "主要风险"],
    [
        ["M0 技术验证", "1～2 周", "真机验证报告 + 3 个 Demo（分页阅读、PDF 渲染、文本提取）",
         "9.6 节八项实测全部有结论；据此确定 D2/D3/D6 与版心参数", "系统刷新模式不可控；Onyx SDK 授权或签名校验受阻"],
        ["M1 工程地基", "2 周", "多模块工程、Room schema v1、DI、导航、E-Ink 主题、EInkAdapter 接口 + NoOp 实现、CI 编译与单测",
         "干净 clone 后一条命令能编译并跑通导航；schema 导出进版本库", "模块划分过度设计，拖慢进度"],
        ["M2 计时阅读闭环", "2～3 周", "选材料 → 分页阅读 → 计时（含失焦暂停）→ 结算 → 落库 → 历史列表",
         "孩子能独立完成一次阅读；速度计算有单元测试；失焦暂停可验证", "文本度量口径反复"],
        ["M3 词组训练", "2 周", "词组集、闪现 + 延迟回忆 + 四选一、难度升降级、attempts 落库",
         "正确率门槛生效；反应时统计正确", "语义切分质量差（需人工抽检 100 条）"],
        ["M4 理解测试 + 成长", "3 周", "题库（每年级 ≥30 篇）、答题、判分、错因标签、成长图表、家长概览",
         "完整闭环可跑；错因标签能产出推荐；图表在真机可读", "图表在墨水屏上不可读"],
        ["M5 PDF 书库", "3～4 周", "导入、文本层检测、分页阅读、章节、选段转训练材料",
         "中文 PDF 兼容性样本 ≥ 20 份，可用率 ≥ 80%", "扫描版与 CID 字体乱码；内存溢出"],
        ["M6 AI 接入", "2～3 周", "Provider 配置、连通性测试、出题与文章生成、三道校验、成本面板、降级",
         "100 道生成题人工抽检：可作答 ≥95%、答案正确 ≥90%", "幻觉题；API 不稳定"],
        ["M7 打磨与内测", "2 周", "墨水屏专项优化、无障碍、崩溃与性能、安装包",
         "第九节验收标准全过；5 个孩子连续使用 1 周无阻断问题", "长时阅读内存增长"],
    ],
    widths=[2.6, 1.8, 5.4, 5.0, 4.4],
    size=8.5,
)

h2("人力与时间估算", "10.3")
table(
    ["口径", "M0–M4（可用版本）", "M0–M7（完整 V1）", "说明"],
    [
        ["1 人全时", "10～12 周", "17～21 周", "有 Android 经验、无墨水屏经验"],
        ["1 人业余（每周 10～12 小时）", "5～6 个月", "9～12 个月", "按 2.4 倍系数折算，含上下文切换成本"],
        ["2 人（1 前端 UI + 1 数据/AI）", "6～7 周", "10～12 周", "需要先花 1 周对齐接口与数据模型"],
    ],
    widths=[4.6, 4.2, 4.2, 4.6],
    size=9,
)
callout(
    "一个现实建议",
    ["如果目标是「给自家孩子用」，M4 结束（约 10 周内）就该停止加功能，让孩子用两周。"
     "这两周会告诉你：孩子到底会不会每天打开、一页放多少字最舒服、错题解析他想不想看。"
     "这些问题现在谁都答不上来，包括计划书。"],
    fill=OK_FILL,
    bar=OK,
)

h2("每周节奏与完成定义（DoD）", "10.4")
para("每个功能合入主分支前必须满足以下五条，否则视为未完成：")
numbered(
    [
        ("有单元测试。", "涉及度量、判分、难度计算的代码，分支覆盖率 ≥ 80%。"),
        ("在真机跑过。", "至少一台目标墨水屏机型 + 一台普通平板。"),
        ("有降级路径。", "涉及网络的必须有超时、重试与本地兜底。"),
        ("没有新权限。", "新增 Android 权限需在 PR 里说明用途并经确认。"),
        ("数据可重算。", "新增的派生指标必须能从原始记录重算，不允许只存结果。"),
    ]
)

# ============================================================ 十一、测试 ===
h1("测试与验收", "十一")

h2("设备矩阵", "11.1")
table(
    ["类型", "用途", "数量"],
    [
        ["目标彩色墨水屏（10.3 寸）", "主力验证：排版、刷新、色彩", "1（必备）"],
        ["目标彩色墨水屏（7 寸）", "兼容性抽测：小屏排版、字体下限", "1（可选）"],
        ["普通 Android 平板（LCD）", "功能开发与回归；开发期主力", "1"],
        ["低端机（4GB 内存）", "PDF 内存与性能下限", "1（或模拟器限内存）"],
    ],
    widths=[6.0, 8.6, 2.0],
    size=9,
)

h2("儿童可用性测试脚本（30 分钟 / 人）", "11.2")
para("找 3～5 个目标年级的孩子，只做观察，不做指导。记录「首次成功时间」和「求助次数」两项即可，不需要问卷。")
table(
    ["#", "任务", "观察点", "通过标准"],
    [
        ["1", "「打开 App，找到今天要读的文章」", "是否能在 10 秒内找到主入口", "5/5 孩子 10 秒内完成"],
        ["2", "「读完了，告诉 App 你读完了」", "是否理解「我读完了」按钮；是否误点暂停", "4/5 一次成功"],
        ["3", "「回答接下来这几道题」", "是否理解需要点选选项；是否知道要滑动", "5/5 无需帮助完成 1 题"],
        ["4", "「看看你今天读得快不快」", "是否能读懂结果页；是否把速度当分数", "关键：至少 3/5 能说出「我读得比上次快」而不是「我得了 90 分」"],
        ["5", "「让爸爸/妈妈看看你这周的成绩」", "家长能否在 30 秒内找到成长曲线", "3/3 家长成功"],
    ],
    widths=[0.8, 5.6, 5.6, 4.6],
    size=9,
)

h2("内容质量抽检", "11.3")
table(
    ["对象", "抽检量", "判据", "门槛"],
    [
        ["AI 生成的阅读题", "每模型 50 题", "能由原文作答？答案与解析一致？干扰项是否也成立？", "可作答 ≥95%，答案正确 ≥90%，干扰项唯一 ≥95%"],
        ["AI 生成的文章", "每年级 10 篇", "字数、生字率、句长是否符合年级；有无事实错误", "合格 ≥90%"],
        ["词组切分", "100 条", "语义单元是否自然（人工判定）", "自然率 ≥85%"],
        ["PDF 文本提取", "20 份真实中文 PDF", "可提取且无乱码的比例", "可用率 ≥80%"],
    ],
    widths=[3.4, 2.8, 7.0, 4.4],
    size=9,
)

h2("性能与稳定性门槛", "11.4")
table(
    ["指标", "门槛", "备注"],
    [
        ["冷启动", "≤ 2.5s（目标机型）", "含首屏可交互"],
        ["阅读页打开", "≤ 800ms", "含分页计算"],
        ["数据库查询", "P95 ≤ 50ms", "成长页聚合查询"],
        ["APK 体积", "≤ 30MB（不含 PDF 引擎 ABI 裁剪前评估）", "pdfium 多 ABI 会显著增大"],
        ["崩溃率", "内测期 < 0.5% 会话", "—"],
        ["电量", "连续阅读 1 小时耗电 < 8%", "墨水屏设备的差异化优势，值得专项测"],
    ],
    widths=[3.4, 7.2, 7.0],
    size=9,
)

# ======================================================= 十二、任务块 ===
doc.add_page_break()
h1("可直接交给 AI 编程代理的第一批任务", "十二")

para(
    "计划书第十节给了一段任务描述，方向是对的，但粒度仍偏大（「创建整个工程 + 8 个模块 + 文档」），"
    "代理容易生成一堆编译不过或只有空壳的代码。建议拆成 SPRINT-0 与 SPRINT-1 两个可验收的块，逐块交付、逐块编译。"
)

h2("SPRINT-0：技术验证（1～2 周，先做这个）", "12.1")
para("目标不是产出产品，而是产出「结论」。以下文本可直接复制给编程代理：")
code_block(
    """
你是资深 Android 架构师。任务：为彩色墨水屏阅读 App 做技术验证 Spike，只产出
可运行的验证 Demo 与一份结论报告，不要实现业务功能。

目标设备：文石 BOOX Tab10C Pro（10.3 英寸 Kaleido 3，黑白 2480x1860 / 彩色 1240x930，
Android 12，6GB 内存）。所有 Demo 按这个分辨率设计，不要用手机尺寸。

请创建一个最小 Gradle 工程（Kotlin + Compose + 单 module），实现三个页面：

1) 分页阅读 Demo
   - 一段 800 字中文，按 10.3 英寸版心（约 16 行 × 22 字）分页，点击左右区域翻页
   - 全局禁用：ripple、所有 transition、阴影、AnimatedVisibility
   - 每页整页一次绘制，不用 LazyColumn 滚动
   - 提供开关：翻页后是否请求一次整屏刷新（invalidate 全屏）
   - 屏幕角落显示：本页绘制耗时(ms)、累计翻页次数

2) PDF 渲染 Demo
   - 用 PdfRenderer 打开系统文件选择器选中的 PDF
   - 渲染当前页为 Bitmap（RGB_565，不要 ARGB_8888），支持上一页/下一页
   - 显示：单页渲染耗时、Bitmap 内存占用、页面尺寸
   - 同时用 PDFBox-Android 提取该页文本，显示提取到的字符数与前 80 字
   - 对提取结果做乱码检测：非常用字占比 > 30% 时显示「疑似乱码」

3) 压力 Demo
   - 连续翻页 200 次，记录：总耗时、最大单页耗时、是否出现 OOM
   - 输出一份可复制的统计文本

另外输出 VERIFY_REPORT.md，包含：
- 三个 Demo 在目标机型上的实测数据（留空由我填写）
- 你建议的 EInkController 接口草案
- 分页引擎的实现要点与已知限制
- 你不确定、必须真机验证的清单

约束：不要引入 Hilt、Room、Retrofit；不要写单元测试；代码量控制在 800 行以内；
每个文件加一行注释说明它在验证什么。
"""
)

h2("SPRINT-1：工程地基（2 周）", "12.2")
code_block(
    """
你是资深 Android 架构师和 Kotlin 工程师。基于 SPRINT-0 的验证结论，为 ReadFlow AI
建立工程地基。不要实现任何训练业务逻辑。

一、工程结构（Gradle 多模块 + version catalog + convention plugin）
   :app
   :core:common     文本度量 TextMetrics、时间工具、Result 类型
   :core:database   Room（schema 导出到 schemas/）
   :core:designsystem  E-Ink 主题、排版参数、通用组件
   :core:eink       EInkController 接口 + NoOpEInkController
   :domain          实体 + 仓库接口 + 用例
   :data            仓库实现 + DataStore
   :feature:home / :feature:reading / :feature:settings（仅空壳页面 + 导航）

二、必须具备
  - Hilt 装配，Application 可注入
  - Room 数据库 v1，包含 profiles / materials / reading_sessions 三张表，
    字段含 profileId、startedAtUtc、localDateKey、metricSchemaVersion
  - DataStore 保存「儿童/家长」最近模式、字号、行距
  - TextMetrics 及单元测试（中英混排、全角标点、emoji、换行、零宽字符）
  - E-Ink 主题：isEink 开关，关闭 ripple/动画/阴影
  - 三个空壳页面可通过底部导航切换
  - GitHub Actions 或本地脚本：一条命令完成 assembleDebug + test

三、禁止
  - 不要引入厂商墨水屏 SDK
  - 不要写 PDF、AI、网络相关代码
  - 不要生成占位业务逻辑或 TODO 空实现来凑模块

四、验收（必须逐条自检并在 README 输出结果）
  - ./gradlew assembleDebug 成功
  - ./gradlew test 成功，TextMetrics 覆盖率 > 80%
  - Room schema JSON 已生成
  - 输出文件清单与每个模块职责说明
  - 输出第二阶段的建议任务拆分
"""
)

# ============================================================ 十三、风险 ===
h1("风险登记册", "十三")
table(
    ["#", "风险", "概率", "影响", "缓解措施", "预警信号"],
    [
        ["R1", "目标机型上翻页残影/闪屏不可接受", "中", "高：阅读页 UI 重做", "M0 实测；预留 View 实现方案；刷新策略可配置", "连续翻 20 页后正文区可读性下降"],
        ["R2", "厂商 SDK 拿不到或申请周期长", "中高", "中：刷新优化受限", "接口化 + NoOp 兜底；优先选开放度高的机型", "厂商回复「需商务合作」"],
        ["R3", "中文 PDF 文本提取乱码率高", "高", "中：PDF 价值打折", "乱码检测 + 明确的「需 OCR」提示 + V1.1 接 OCR", "抽检 20 份可用率 < 70%"],
        ["R4", "AI 出题质量不稳定", "高", "中高：伤孩子信任", "三道校验 + 家长复核 + 坏题回收 + 本地题库兜底", "抽检答案正确率 < 90%"],
        ["R5", "范围膨胀导致长期无法交付", "高", "高", "不做清单 + 里程碑验收 + M4 后先停两周给孩子用", "连续两次里程碑延期"],
        ["R6", "孩子不愿每天用", "中高", "高：产品前提失效", "M4 后真实使用两周；连续天数而非分数激励", "第二周打开率 < 30%"],
        ["R7", "儿童合规问题被下架", "低", "高", "监护人同意、最小采集、无广告 SDK、定位为工具类", "审核反馈要求补充资质"],
        ["R8", "单人开发的上下文成本拖慢进度", "高", "中", "里程碑粒度 ≤ 3 周；每阶段结束写一页交接说明", "同一模块反复返工"],
    ],
    widths=[0.8, 4.4, 1.4, 3.4, 4.6, 3.4],
    size=8.5,
)

# ============================================================ 附录 ===
doc.add_page_break()
h1("附录", "十四")

h2("文本字数统计口径（可直接实现）", "A")
code_block(
    """
/**
 * 全工程唯一的可读字数口径。
 * 计入：汉字（CJK 统一表意文字）、拉丁字母、数字
 * 不计入：标点、空白、emoji、控制字符、零宽字符
 * 注意：计数单位是「字符」不是「词」，与课标一致，便于家长对照。
 */
object TextMetrics {
    private val COUNTED = Regex(
        "[\\\\u4E00-\\\\u9FFF\\\\u3400-\\\\u4DBF]" +   // 基本汉字 + 扩展 A
        "|[a-zA-Z]" +                              // 拉丁字母
        "|[0-9]"                                   // 数字
    )

    fun countReadableChars(text: String): Int =
        COUNTED.findAll(text).count()

    fun countAllChars(text: String): Int = text.codePointCount(0, text.length)
}

// 阅读速度（字/分钟），activeMs 不含暂停时长
fun speedCpm(countedChars: Int, activeMs: Long): Double =
    if (activeMs <= 0) 0.0 else countedChars * 60_000.0 / activeMs

// 可信度判定
fun confidenceOf(activeMs: Long, countedChars: Int): Confidence = when {
    activeMs < 20_000 || activeMs > 20 * 60_000 -> Confidence.LOW
    countedChars < 50 -> Confidence.LOW
    activeMs < 25_000 -> Confidence.MEDIUM
    else -> Confidence.HIGH
}
"""
)
para(
    "扩展 A 区（U+3400–U+4DBF）是常见生僻字区，儿童读物里会出现；扩展 B 区（如「𠮷」）属于增补平面，建议单独处理或不计入统计。"
    "口径一旦定稿，写入 tests 用例并冻结，任何修改都必须同时提升 metricSchemaVersion。",
    size=9,
    color=MUTED,
)

h2("AI 出题的输出契约（JSON）", "B")
code_block(
    """
{
  "taskType": "QUESTION_GEN",
  "schemaVersion": 1,
  "materialId": 1024,
  "gradeLevel": 3,
  "questions": [
    {
      "type": "multiple_choice",        // multiple_choice | true_false | word_meaning | summary
      "stem": "小鸟为什么每天飞到花园里？",
      "options": [
        {"key": "A", "text": "为了找虫子吃", "errorTag": null},
        {"key": "B", "text": "为了等小朋友", "errorTag": "detail_confusion"},
        {"key": "C", "text": "为了晒太阳", "errorTag": "locate_failure"},
        {"key": "D", "text": "为了唱歌给花听", "errorTag": "word_meaning"}
      ],
      "answerKey": "A",
      "explanation": "原文说「它每天都来，因为草丛里有它爱吃的虫子」。",
      "evidence": { "start": 212, "end": 236, "quote": "它每天都来，因为草丛里有它爱吃的虫子" },
      "bloom": "retrieval",             // retrieval | inference | evaluation
      "difficulty": 2,                  // 1-5
      "confidence": 0.92
    }
  ]
}
"""
)
para(
    "校验规则（必须在代码里实现，不能只写在 Prompt 里）：",
    size=9.5,
)
numbered(
    [
        ("evidence.quote 必须是原文中 [start, end) 区间的精确子串。", "允许空白差异，不允许字符差异。"),
        ("answerKey 必须存在于 options 里，且只能有一个。", ""),
        ("非空 errorTag 的选项不得为正确答案。", ""),
        ("options 数量为 3～4，且至少一个选项的 errorTag 为 null（即答案项）。", ""),
        ("confidence < 0.6 的题不进入孩子可见队列。", "转家长复核。"),
        ("任何字段缺失或类型不符，整题丢弃并记日志，不做「尽量解析」。", ""),
    ]
)

h2("V1.0 不做清单（Out of Scope）", "C")
para("这份清单和功能清单同等重要。建议把它写进 README，每次需求讨论先对照它。")
table(
    ["不做的事", "为什么现在不做", "什么时候重新评估"],
    [
        ["MOBI 格式", "专有容器、可维护的解析库极少、用户占比低", "有 ≥10 个真实用户提出时"],
        ["EPUB 格式", "中文排版与 DRM 成本高，Readium 集成需 2～3 周", "V1.1，PDF 稳定之后"],
        ["扫描版 OCR", "ML Kit 中文竖排/手写效果需大量调优；计算开销大", "V1.1，先明确「需 OCR」的提示"],
        ["家长远程查看报告", "需要账号体系 + 云同步 + 儿童数据传输合规", "V1.2，且必须走自建后端"],
        ["多孩子档案切换 UI", "数据模型已预留 profileId，UI 可后补", "V1.1（成本很低的加分项）"],
        ["本地小模型（Ollama）", "平板算力有限；但 Provider 层天然支持填本地地址", "V1.2，做「同一套代码连局域网 Ollama」"],
        ["语音朗读判读", "噪声、口音、未成年人语音合规成本高", "不确定是否要做"],
        ["社交/排行榜", "与「只和自己比」的儿童产品原则冲突", "永不"],
        ["积分商城/虚拟货币", "容易演变成游戏化上瘾设计，偏离阅读目标", "永不"],
        ["AI 个性化周计划", "数据量不足时生成的计划没有意义（< 3 次记录）", "V1.2，且需 ≥ 4 周数据"],
    ],
    widths=[4.0, 7.4, 5.2],
    size=9,
)

h2("参考资料")
items = [
    ("E Ink Kaleido 3 官方规格（4096 色 / 16 灰阶 / 黑白 300ppi、彩色 150ppi）",
     "https://cn.eink.com/brand/detail/Kaleido3"),
    ("Onyx BOOX Android SDK 公开示例（EPD 刷新、UpdateOption 更新模式）",
     "https://github.com/onyx-intl/OnyxAndroidDemo"),
    ("Readium Kotlin Toolkit（EPUB/PDF/有声书，模块化）",
     "https://readium.org/kotlin-toolkit/"),
    ("PDFBox-Android（Apache-2.0 文本提取）",
     "https://github.com/TomRoush/PdfBox-Android"),
    ("Android PdfRenderer 官方文档（仅渲染，不提供文本）",
     "https://developer.android.com/reference/android/graphics/pdf/PdfRenderer"),
    ("DeepSeek API 文档（OpenAI 兼容、JSON 输出；模型名与定价以官方为准）",
     "https://api-docs.deepseek.com/"),
]
for i, (label, url) in enumerate(items, 1):
    p = doc.add_paragraph()
    p.paragraph_format.space_after = Pt(1)
    p.paragraph_format.space_before = Pt(3)
    p.paragraph_format.left_indent = Cm(0.8)
    p.paragraph_format.first_line_indent = Cm(-0.55)
    p.paragraph_format.keep_with_next = True
    r = p.add_run(f"{i}. {label}")
    _set_run_font(r, BODY_FONT, 9, False, INK)
    p2 = doc.add_paragraph()
    p2.paragraph_format.space_after = Pt(4)
    p2.paragraph_format.left_indent = Cm(0.8)
    add_hyperlink(p2, url, url, size=8.5)

para(
    "说明：本文对设备规格、SDK 能力、库许可的判断基于上述公开资料核对；具体机型是否存在对应 SDK、以及 API 资费，"
    "以实际获取与官方当期文档为准。计划书中提到的模型服务（DeepSeek / Kimi / 本地 Ollama）均需在开发期逐个做连通性与结构化输出验证。",
    size=8.5,
    color=MUTED,
)

# ============================================================ 结尾 ===
doc.add_paragraph()
callout(
    "如果只记一件事",
    ["先用一周确认这台机器能不能好好翻页，再用三周做出「读完一篇文章并看到自己变快」的闭环，"
     "然后拿给自己孩子用两周。PDF 和大模型，等你确认孩子愿意每天打开这个 App 之后再动手。"],
    fill=OK_FILL,
    bar=OK,
    size=10.5,
)

doc.save(OUT)
print("saved:", OUT)
print("paragraphs:", len(doc.paragraphs), "tables:", len(doc.tables))
