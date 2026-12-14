import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Map;

/**
 * 桌面端 PDF 探针：渲染某一页 PNG，并按「与 App 相同的算法」打印判定结果。
 * 先在桌面上验证算法，再打包，避免每轮都靠真机试错。
 *
 * 关键点：按字符间隙切段（不是按行）。同一基线上并排的页边批注与正文，
 * 在行级会被合成一行，只有按字符间隙才能分开。
 */
public class PdfProbe {

    /** 一个文字段，对应 App 里的 BlockInfo。 */
    static class Row {
        float x0, x1, y0, y1, size;
        String text = "";

        float centerY() { return (y0 + y1) / 2f; }
        float width() { return Math.max(x1 - x0, 0.1f); }
        int charCount() { return text.replaceAll("\\s", "").length(); }
        String label = "待定";
        boolean inBody;
    }

    /** 一个列，对应 App 里的 Column。 */
    static class Column {
        float x0, x1;
        List<Row> rows = new ArrayList<>();
        int chars() { int n = 0; for (Row r : rows) n += r.charCount(); return n; }
        float width() { return x1 - x0; }
    }

    static class LineCollector extends PDFTextStripper {
        LineCollector() throws IOException { super(); }

        final List<Row> rows = new ArrayList<>();
        private Row cur;
        private final StringBuilder sb = new StringBuilder();
        private float prevX1 = -1e9f;

        @Override
        protected void startPage(PDPage page) throws IOException {
            flush();
            super.startPage(page);
        }

        @Override
        protected void endPage(PDPage page) throws IOException {
            flush();
            super.endPage(page);
        }

        @Override
        protected void writeString(String text, List<TextPosition> positions) throws IOException {
            if (positions == null) return;
            // PDFBox 也按内容流顺序给字符：同一基线上两栏会交错。先按 x 排成视觉顺序。
            List<TextPosition> sorted = new ArrayList<>(positions);
            sorted.sort(Comparator.comparingDouble(TextPosition::getXDirAdj));
            for (TextPosition tp : sorted) {
                float x = tp.getXDirAdj();
                float w = tp.getWidthDirAdj();
                float size = tp.getFontSizeInPt();
                float y = tp.getYDirAdj();
                String u = tp.getUnicode();
                if (u == null) u = "";

                if (cur != null) {
                    boolean newLine = Math.abs(y - cur.y0) > size * 0.8f;
                    float gap = x - prevX1;
                    float limit = Math.max(6f, 0.6f * size);
                    // gap < -limit 说明这一段的横坐标往回跳了：内容流顺序与视觉顺序不一致
                    // （两栏各自成串），必须当成新的一段，否则两栏会被拼进同一段。
                    if (newLine || gap > limit || gap < -limit) flush();
                }
                if (cur == null) {
                    cur = new Row();
                    cur.y0 = y;
                    cur.y1 = y + size;
                    cur.size = size;
                    cur.x0 = x;
                    cur.x1 = x + w;
                } else {
                    cur.x0 = Math.min(cur.x0, x);
                    cur.x1 = Math.max(cur.x1, x + w);
                    cur.size = Math.max(cur.size, size);
                    cur.y1 = Math.max(cur.y1, y + size);
                }
                sb.append(u);
                prevX1 = x + w;
            }
        }

        private void flush() {
            if (cur != null && sb.length() > 0) {
                String t = sb.toString().replace('\u00A0', ' ').trim();
                if (!t.isEmpty()) {
                    cur.text = t;
                    rows.add(cur);
                }
            }
            sb.setLength(0);
            cur = null;
            prevX1 = -1e9f;
        }
    }

    public static void main(String[] args) throws Exception {

        if (args.length < 3) {
            // 参数里有中文和空格，走 bat 传参太容易出错；改为从 UTF-8 文本文件读
            String spec = System.getenv("PROBE_ARGS");
            if (spec != null && !spec.isEmpty()) {
                List<String> lines = java.nio.file.Files.readAllLines(
                        java.nio.file.Paths.get(spec), java.nio.charset.StandardCharsets.UTF_8);
                List<String> cleaned = new ArrayList<>();
                for (String line : lines) {
                    if (line != null && !line.trim().isEmpty()) cleaned.add(line.trim());
                }
                args = cleaned.toArray(new String[0]);
            }
        }
        if (args.length < 3) {
            System.out.println("usage: PdfProbe <pdf> <pageIndex0Based> <outPng> [dpi]");
            return;
        }
        // grep 模式：找哪几页含有指定文字，用来定位用户报的段落
        if (args.length >= 4 && "grep".equals(args[0])) {
            try (PDDocument doc = PDDocument.load(new File(args[1]))) {
                String needle = args[2].replaceAll("\\s+", "");
                java.io.PrintStream out = new java.io.PrintStream(
                        new java.io.FileOutputStream(args[3]), true, java.nio.charset.StandardCharsets.UTF_8);
                int hit = 0;
                for (int i = 0; i < doc.getNumberOfPages(); i++) {
                    PDFTextStripper st = new PDFTextStripper();
                    st.setSortByPosition(true);
                    st.setStartPage(i + 1);
                    st.setEndPage(i + 1);
                    String t = st.getText(doc).replaceAll("\\s+", "");
                    if (t.contains(needle)) {
                        out.println("page=" + i);
                        hit++;
                        if (hit >= 12) break;
                    }
                }
                out.close();
            }
            return;
        }

        if (args.length >= 3 && "toc".equals(args[0])) {
            tocReport(args[1], java.util.Arrays.copyOfRange(args, 2, args.length));
            return;
        }
        File pdf = new File(args[0]);
        boolean batchMode = "all".equals(args[1]);
        int index = batchMode ? 0 : Integer.parseInt(args[1]);
        File out = new File(args[2]);
        int dpi = args.length > 3 ? Integer.parseInt(args[3]) : 150;

        // Windows 控制台默认 GBK，中文会被写坏，肉眼看报告很费劲。
        // 直接让 System.out 指向 UTF-8 文件，报告用普通文本编辑器就能看。
        if (args.length > 4) {
            java.io.PrintStream ps = new java.io.PrintStream(
                    new java.io.FileOutputStream(args[4]), true, java.nio.charset.StandardCharsets.UTF_8);
            System.setOut(ps);
        }

        try (PDDocument doc = PDDocument.load(pdf)) {
            if (batchMode) {
                batchReport(doc);
                return;
            }
            PageStat stat = analyzePage(doc, index);
            float pw = stat.pw;
            float ph = stat.ph;
            List<Row> rows = stat.rows;
            List<float[]> regions = stat.regions;
            List<Row> bodyRows = new ArrayList<>();
            for (Row r : rows) if (r.inBody) bodyRows.add(r);
            float bodyTop = stat.bodyTop;
            float bodyBottom = stat.bodyBottom;
            float bodySize = stat.bodySize;
            System.out.println("pages=" + doc.getNumberOfPages() + " index=" + index
                    + " size=" + pw + "x" + ph + " rotation=" + doc.getPage(index).getRotation());

            System.out.println("--- 文字段（" + rows.size() + "）---");
            for (Row r : rows) {
                System.out.println(String.format("y=%6.1f x=%6.1f-%6.1f size=%4.1f %s",
                        r.y0, r.x0, r.x1, r.size, abbreviate(r.text, 40)));
            }

            System.out.println();
            System.out.println("--- 正文区（按横向覆盖） ---");
            for (float[] rg : regions) {
                int n = 0, ch = 0;
                for (Row r : bodyRows) if (r.x0 >= rg[0] - 1 && r.x1 <= rg[1] + 1) { n++; ch += r.charCount(); }
                System.out.println(String.format("区 x %.0f–%.0f（%.0f%% 页宽）· %d 段 · %d 字",
                        rg[0], rg[1], (rg[1] - rg[0]) / pw * 100, n, ch));
            }

            Map<String, Integer> counts = new HashMap<>();
            for (Row r : rows) counts.merge(r.label, 1, Integer::sum);
            System.out.println();
            System.out.println(String.format("段数：正文 %d / 批注 %d / 页眉 %d / 脚注 %d / 页码 %d",
                    counts.getOrDefault("正文", 0), counts.getOrDefault("批注", 0),
                    counts.getOrDefault("页眉", 0), counts.getOrDefault("脚注", 0),
                    counts.getOrDefault("页码", 0)));
            System.out.println(String.format("正文上下界：y %.0f–%.0f（字号 %.1f）", bodyTop, bodyBottom, bodySize));

            System.out.println();
            System.out.println("--- 判为非正文的段 ---");
            for (Row r : rows) {
                if (!"正文".equals(r.label)) {
                    System.out.println(String.format("[%s] y=%.0f x=%.0f–%.0f 字%.1f %d字 %s",
                            r.label, r.y0, r.x0, r.x1, r.size, r.charCount(), abbreviate(r.text, 30)));
                }
            }

            if (out.getParentFile() != null) out.getParentFile().mkdirs();
            PDFRenderer renderer = new PDFRenderer(doc);
            BufferedImage img = renderer.renderImageWithDPI(index, dpi, ImageType.RGB);
            ImageIO.write(img, "png", out);
            System.out.println("rendered: " + out.getAbsolutePath() + " " + img.getWidth() + "x" + img.getHeight());
        }
    }

    /** 一页的判定结果，供单页报告和整本批量报告共用。 */
    static class PageStat {
        int index;
        float pw, ph;
        List<Row> rows = new ArrayList<>();
        List<float[]> regions = new ArrayList<>();
        List<float[]> blocks = new ArrayList<>();
        float bodyTop, bodyBottom, bodySize;
        boolean unsafe;
        Map<String, Integer> counts = new HashMap<>();

        int count(String label) { return counts.getOrDefault(label, 0); }
        int chars(String label) {
            int n = 0;
            for (Row r : rows) if (label.equals(r.label)) n += r.charCount();
            return n;
        }
    }

    /** 与 App 的 MupdfBook.analyze() 一一对应的判定流程。 */
    static PageStat analyzePage(PDDocument doc, int index) throws IOException {
        PageStat s = new PageStat();
        s.index = index;
        PDPage page = doc.getPage(index);
        s.pw = page.getCropBox().getWidth();
        s.ph = page.getCropBox().getHeight();

        LineCollector lc = new LineCollector();
        lc.setSortByPosition(true);
        lc.setStartPage(index + 1);
        lc.setEndPage(index + 1);
        lc.getText(doc);
        s.rows = lc.rows;

        // 页脚纯数字的页码必须在算正文块之前摘出来，否则它会被并进正文块，
        // 重排后每页末尾多一个数字。注意不能顺手把 2 字行全删掉——段落末尾
        // 「的。」这种两字行是正文，删了就是丢字。
        List<Row> pageNums = new ArrayList<>();
        for (Row r : s.rows) {
            if (isPageNumber(r.text) && r.y0 > s.ph * 0.80f) {
                r.label = "页码";
                pageNums.add(r);
            }
        }

        // 横向覆盖直方图：正文每行都横跨正文区，页边批注只覆盖自己那一条。
        float[] cover = new float[(int) Math.ceil(s.pw) + 2];
        for (Row r : s.rows) {
            int a = Math.max(0, (int) Math.floor(r.x0));
            int b = Math.min(cover.length - 1, (int) Math.ceil(r.x1));
            for (int k = a; k <= b; k++) cover[k] += 1;
        }
        float maxC = 0;
        for (float v : cover) maxC = Math.max(maxC, v);
        float gapTol = s.pw * 0.02f;
        int k = 0;
        while (k < cover.length) {
            if (cover[k] < maxC * 0.5f) { k++; continue; }
            int lastOn = k;
            int j = k;
            while (j < cover.length - 1) {
                j++;
                if (cover[j] >= maxC * 0.5f) lastOn = j;
                else if (j - lastOn > gapTol) break;
            }
            if (lastOn - k > s.pw * 0.15f) s.regions.add(new float[]{k, lastOn});
            k = lastOn + 1;
        }
        // 找不到正文区（插图页、章节扉页）就整页当正文，什么都不删。
        // 没有这条兜底，那类页会把每一行都判成批注。
        if (s.regions.isEmpty()) s.regions.add(new float[]{0, s.pw});

        List<Row> bodyRows = new ArrayList<>();
        for (Row r : s.rows) {
            if (pageNums.contains(r)) { r.inBody = true; continue; }
            float ov = 0;
            for (float[] rg : s.regions) ov += Math.max(0, Math.min(r.x1, rg[1]) - Math.max(r.x0, rg[0]));
            r.inBody = ov / r.width() >= 0.5f;
            if (r.inBody) bodyRows.add(r);
        }
        Map<Integer, Integer> sizeHist = new HashMap<>();
        for (Row r : bodyRows) sizeHist.merge(Math.round(r.size * 2), r.charCount(), Integer::sum);
        int bestBucket = 0, bestW = 0;
        for (Map.Entry<Integer, Integer> e : sizeHist.entrySet())
            if (e.getValue() > bestW) { bestW = e.getValue(); bestBucket = e.getKey(); }
        s.bodySize = bestBucket / 2f;
        // 正文可以有多个纵向块。一页里同时有「正文 + 词海拾贝 + 阅读鉴赏」这种混合版面时，
        // 只取一个块会把上半页正文当成页眉删掉——那是在丢正文，比漏判批注严重得多。
        List<float[]> blocks = verticalBlocks(bodyRows, s.bodySize);
        if (blocks.isEmpty()) blocks.add(new float[]{0, s.ph});
        s.blocks = blocks;
        s.bodyTop = blocks.get(0)[0];
        s.bodyBottom = blocks.get(blocks.size() - 1)[1];

        float topZone = s.ph * 0.12f;
        float botZone = s.ph * 0.88f;
        for (Row r : s.rows) {
            if (pageNums.contains(r)) { r.label = "页码"; continue; }
            boolean inBlock = false;
            for (float[] b : blocks) {
                if (r.y0 >= b[0] - s.bodySize * 0.5f && r.y1 <= b[1] + s.bodySize * 0.5f) { inBlock = true; break; }
            }
            if (inBlock) { r.label = r.inBody ? "正文" : "批注"; }
            else if (r.y1 < topZone) r.label = "页眉";
            else if (r.y0 > botZone) r.label = r.charCount() <= 6 ? "页码" : "脚注";
            else r.label = r.inBody ? "正文" : "批注";
            // 正文区外的 1–2 字碎片（装饰边框、换行处的孤立字）既不是正文也不是批注，
            // 单独标成「丢弃」。留在正文区内的两字行不碰——那可能是段落的最后一截。
            if (!r.inBody && r.charCount() <= 2 && !"页码".equals(r.label)) r.label = "丢弃";
        }

        // 安全阀：判成「非正文」的字数一旦超过正文，说明这一页判歪了。
        // 宁可一个字都不删，也不能删掉孩子要读的正文。
        int bodyC = 0, otherC = 0;
        for (Row r : s.rows) {
            if ("正文".equals(r.label) || "丢弃".equals(r.label)) bodyC += r.charCount(); else otherC += r.charCount();
        }
        if (otherC > bodyC) {
            for (Row r : s.rows) r.label = "正文";
            s.unsafe = true;
        }
        for (Row r : s.rows) if (!"丢弃".equals(r.label)) s.counts.merge(r.label, 1, Integer::sum);
        return s;
    }

    /** 纯数字且不超过 4 位的短行，基本就是页码。 */
    static boolean isPageNumber(String t) {
        String v = t.trim().replace(" ", "");
        if (v.isEmpty() || v.length() > 4) return false;
        for (char c : v.toCharArray()) if (c < '0' || c > '9') return false;
        return true;
    }

    /** 按行距把正文行切成若干纵向块，行距突然变大的地方就是块与块的分界。 */
    static List<float[]> verticalBlocks(List<Row> bodyRows, float bodySize) {
        List<Row> cand = new ArrayList<>();
        for (Row r : bodyRows) if (r.size >= bodySize * 0.95f) cand.add(r);
        cand.sort(Comparator.comparingDouble(r -> r.y0));
        List<float[]> out = new ArrayList<>();
        if (cand.isEmpty()) return out;
        List<Float> diffs = new ArrayList<>();
        for (int i = 1; i < cand.size(); i++) {
            float d = cand.get(i).y0 - cand.get(i - 1).y0;
            if (d > 0) diffs.add(d);
        }
        diffs.sort(Float::compare);
        float pitch = diffs.isEmpty() ? bodySize * 2f : diffs.get(diffs.size() / 2);
        float limit = Math.max(pitch * 1.9f, bodySize * 1.6f);
        int start = 0;
        for (int i = 1; i < cand.size(); i++) {
            if (cand.get(i).y0 - cand.get(i - 1).y0 > limit) {
                out.add(new float[]{cand.get(start).y0, cand.get(i - 1).y1});
                start = i;
            }
        }
        out.add(new float[]{cand.get(start).y0, cand.get(cand.size() - 1).y1});
        return out;
    }

    /** 整本跑一遍，输出每页一行，附异常标记与汇总。用来量「这套规则到底有多通用」。 */
    static void batchReport(PDDocument doc) throws IOException {
        int n = doc.getNumberOfPages();
        System.out.println("index,total,body,note,head,foot,pageNo,regions,rx0,rx1,top,bottom,size,bodyChars,noteChars,flag,blocks,unsafe");
        int[] hist = new int[5];
        int fNoNote = 0, fNoBody = 0, fManyNote = 0, fMulti = 0, fNoteDominant = 0, fEmpty = 0, fUnsafe = 0, fMultiBlock = 0;
        for (int i = 0; i < n; i++) {
            PageStat s;
            try {
                s = analyzePage(doc, i);
            } catch (Throwable t) {
                System.out.println(i + ",ERROR,,,,,,,,,,,,,," + t.getClass().getSimpleName());
                continue;
            }
            int note = s.count("批注");
            int body = s.count("正文");
            StringBuilder flag = new StringBuilder();
            if (s.rows.isEmpty()) { flag.append("空页;"); fEmpty++; }
            if (body < 3 && !s.rows.isEmpty()) { flag.append("少正文;"); fNoBody++; }
            if (note == 0 && body >= 3) { flag.append("无批注;"); fNoNote++; }
            if (note > 30) { flag.append("批注过多;"); fManyNote++; }
            if (s.regions.size() > 1) { flag.append("多正文区;"); fMulti++; }
            if (note > 0 && s.chars("批注") > s.chars("正文")) { flag.append("批注多于正文;"); fNoteDominant++; }
            if (s.unsafe) { flag.append("保险未删;"); fUnsafe++; }
            if (s.blocks.size() > 1) { flag.append("多块;"); fMultiBlock++; }
            if (s.count("页眉") > 3) { flag.append("页眉过多;"); }
            if (note == 0) hist[0]++;
            else if (note <= 3) hist[1]++;
            else if (note <= 8) hist[2]++;
            else if (note <= 15) hist[3]++;
            else hist[4]++;
            System.out.println(String.format("%d,%d,%d,%d,%d,%d,%d,%d,%.0f,%.0f,%.0f,%.0f,%.1f,%d,%d,%s,%d,%s",
                    i, s.rows.size(), body, note, s.count("页眉"), s.count("脚注"), s.count("页码"),
                    s.regions.size(),
                    s.regions.isEmpty() ? 0 : s.regions.get(0)[0],
                    s.regions.isEmpty() ? 0 : s.regions.get(0)[1],
                    s.bodyTop, s.bodyBottom, s.bodySize, s.chars("正文"), s.chars("批注"), flag,
                    s.blocks.size(), s.unsafe));
        }
        System.out.println();
        System.out.println("SUMMARY pages=" + n);
        System.out.println("批注行数分布 0:" + hist[0] + "  1-3:" + hist[1] + "  4-8:" + hist[2]
                + "  9-15:" + hist[3] + "  16+:" + hist[4]);
        System.out.println("空页=" + fEmpty + " 少正文=" + fNoBody + " 无批注=" + fNoNote
                + " 批注过多=" + fManyNote + " 多正文区=" + fMulti + " 批注多于正文=" + fNoteDominant
                + " 保险未删=" + fUnsafe + " 多块=" + fMultiBlock);
    }

    /** 与 App 的 bodyRange 一致：剔除小字号行后，以字数最多的行为种子按行距扩展。 */
    static float[] bodyRange(List<Row> lines, float bodySize) {
        List<Row> cand = new ArrayList<>();
        for (Row r : lines) if (r.size >= bodySize * 0.95f) cand.add(r);
        cand.sort(Comparator.comparingDouble(r -> r.y0));
        if (cand.isEmpty()) return new float[]{0f, 0f};
        List<Float> diffs = new ArrayList<>();
        for (int i = 1; i < cand.size(); i++) {
            float d = cand.get(i).y0 - cand.get(i - 1).y0;
            if (d > 0) diffs.add(d);
        }
        diffs.sort(Float::compare);
        float pitch = diffs.isEmpty() ? bodySize * 2f : diffs.get(diffs.size() / 2);
        float limit = Math.max(pitch * 1.6f, bodySize * 1.2f);
        int seed = 0;
        for (int i = 0; i < cand.size(); i++) if (cand.get(i).charCount() > cand.get(seed).charCount()) seed = i;
        int lo = seed, hi = seed;
        while (lo > 0 && cand.get(lo).y0 - cand.get(lo - 1).y0 <= limit) lo--;
        while (hi < cand.size() - 1 && cand.get(hi + 1).y0 - cand.get(hi).y0 <= limit) hi++;
        return new float[]{cand.get(lo).y0, cand.get(hi).y1};
    }

    /** 与 App 的 clusterColumns 一致：与已有列横向重叠 ≥35% 才算同一列。 */
    static List<Column> cluster(List<Row> rows) {
        List<Row> sorted = new ArrayList<>(rows);
        sorted.sort(Comparator.comparingDouble(r -> r.x0));
        List<Column> cols = new ArrayList<>();
        for (Row r : sorted) {
            Column best = null;
            float bestOverlap = 0f;
            for (Column c : cols) {
                float inter = Math.min(r.x1, c.x1) - Math.max(r.x0, c.x0);
                if (inter <= 0) continue;
                float ratio = inter / r.width();
                if (ratio > bestOverlap) { bestOverlap = ratio; best = c; }
            }
            if (best != null && bestOverlap >= 0.35f) {
                best.x0 = Math.min(best.x0, r.x0);
                best.x1 = Math.max(best.x1, r.x1);
                best.rows.add(r);
            } else {
                Column c = new Column();
                c.x0 = r.x0;
                c.x1 = r.x1;
                c.rows.add(r);
                cols.add(c);
            }
        }
        return cols;
    }

    /** 按字数加权的分位值：6% / 94%，把页眉页码挤到边界之外。 */
    static float percentile(List<Row> rows, float p, boolean top) {
        if (rows.isEmpty()) return 0f;
        List<Row> sorted = new ArrayList<>(rows);
        sorted.sort(Comparator.comparingDouble(r -> top ? r.y0 : r.y1));
        int total = 0;
        for (Row r : sorted) total += r.charCount();
        total = Math.max(total, 1);
        int acc = 0;
        for (Row r : sorted) {
            acc += r.charCount();
            if (acc >= total * p) return top ? r.y0 : r.y1;
        }
        Row last = sorted.get(sorted.size() - 1);
        return top ? last.y0 : last.y1;
    }

    private static String abbreviate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    // ---------------------------------------------------------------- 目录 / 章节探测

    static class TocEntry {
        String title;
        int page;
        TocEntry(String t, int p) { title = t; page = p; }
    }

    /** 取单页的行（每行带字号与 bbox）。 */
    static List<Row> rowsOfPage(PDDocument doc, int index) throws IOException {
        LineCollector st = new LineCollector();
        st.setSortByPosition(true);
        st.setStartPage(index + 1);
        st.setEndPage(index + 1);
        st.getText(doc);
        return st.rows;
    }

    /** 像不像目录页：出现「目录」二字，或过半行以数字结尾。 */
    static boolean looksLikeToc(List<Row> rows) {
        StringBuilder sb = new StringBuilder();
        for (Row r : rows) sb.append(r.text);
        String joined = sb.toString();
        if (joined.contains("目录") || joined.contains("目 录")) return true;
        int n = rows.size();
        if (n < 5) return false;
        int digitEnd = 0;
        for (Row r : rows) {
            if (r.text.trim().matches(".*[0-9]{1,4}$")) digitEnd++;
        }
        return digitEnd >= 5 && digitEnd * 100 / n >= 45;
    }

    static String stripLeaders(String t) {
        return t.replaceAll("[\\s.\u00b7\u2026\uff0e\u30fb/|\uff0f\u3001\uff0c]+$", "")
                .replaceAll("^[\\s/|\u30fb]+", "").trim();
    }

    /** 从目录页的行里抽「标题 + 页码」，兼容三种排法。 */
    static List<TocEntry> parseToc(List<Row> rows) {
        List<TocEntry> out = new ArrayList<>();
        boolean[] used = new boolean[rows.size()];
        Pattern tail = Pattern.compile("^(.*?)[\\s.\u00b7\u2026\uff0e\u30fb/|]*([0-9]{1,4})$");
        List<float[]> order = new ArrayList<>();

        // 形态 1：标题和页码在同一行末（第一章…………1）
        for (int i = 0; i < rows.size(); i++) {
            String t = rows.get(i).text.replace("\u3000", " ").trim();
            if (t.length() < 3) continue;
            Matcher m = tail.matcher(t);
            if (!m.matches()) continue;
            String title = stripLeaders(m.group(1));
            if (title.length() < 2) continue;
            if (!title.matches(".*[\\u4e00-\\u9fff].*")) continue;
            out.add(new TocEntry(title, Integer.parseInt(m.group(2))));
            order.add(new float[]{rows.get(i).y0});
            used[i] = true;
        }

        // 形态 2/3：页码单独成行（海底两万里在标题上方、鲁滨孙在标题右侧）
        for (int i = 0; i < rows.size(); i++) {
            if (used[i]) continue;
            String t = rows.get(i).text.trim();
            if (!t.matches("[0-9]{1,4}")) continue;
            int page = Integer.parseInt(t);
            int best = -1;
            float bestDy = 9f;
            for (int j = 0; j < rows.size(); j++) {
                if (j == i || used[j]) continue;
                String title = stripLeaders(rows.get(j).text);
                if (title.length() < 2) continue;
                if (!title.matches(".*[\\u4e00-\\u9fff].*")) continue;
                if (title.matches("^(.*?)[0-9]{1,4}$")) continue;
                float dy = Math.abs(rows.get(j).y0 - rows.get(i).y0);
                if (dy < bestDy) { bestDy = dy; best = j; }
            }
            if (best >= 0) {
                out.add(new TocEntry(stripLeaders(rows.get(best).text), page));
                order.add(new float[]{rows.get(best).y0});
                used[best] = true;
                used[i] = true;
            }
        }

        // 按纵向位置还原阅读顺序
        List<Integer> idx = new ArrayList<>();
        for (int i = 0; i < out.size(); i++) idx.add(i);
        final List<TocEntry> list = out;
        final List<float[]> ord = order;
        idx.sort(Comparator.comparingDouble(i -> ord.get(i)[0]));
        List<TocEntry> sorted = new ArrayList<>();
        for (int i : idx) sorted.add(list.get(i));
        return sorted;
    }

    /** 正文字号 = 字数加权的众数（0.5pt 分桶）。 */
    static float estimateBodySize(PDDocument doc, int from) throws IOException {
        int n = doc.getNumberOfPages();
        java.util.TreeMap<Integer, Integer> hist = new java.util.TreeMap<>();
        for (int i = Math.max(0, from); i < Math.min(n, from + 12); i++) {
            for (Row r : rowsOfPage(doc, i)) {
                int bucket = Math.round(r.size * 2);
                hist.merge(bucket, r.charCount(), Integer::sum);
            }
        }
        int best = 0, bestC = -1;
        for (java.util.Map.Entry<Integer, Integer> e : hist.entrySet()) {
            if (e.getValue() > bestC) { bestC = e.getValue(); best = e.getKey(); }
        }
        return best / 2f;
    }

    /** 字号规则找章标题：比正文大 25% 以上、行短。 */
    static List<String> chapterHeadings(PDDocument doc, float bodySize, int from) throws IOException {
        List<String> out = new ArrayList<>();
        int n = doc.getNumberOfPages();
        for (int i = Math.max(0, from); i < n; i++) {
            for (Row r : rowsOfPage(doc, i)) {
                String t = r.text.trim();
                if (t.isEmpty() || t.length() > 30) continue;
                if (t.replace(" ", "").matches("[0-9]{1,4}")) continue;
                if (t.replaceAll("[\\s]", "").length() < 2) continue;
                if (r.size < bodySize * 1.25f) continue;
                out.add(String.format("第 %d 页 y=%.0f 字号 %.1f 「%s」", i + 1, r.y0, r.size, abbreviate(t, 30)));
                if (out.size() >= 40) return out;
            }
        }
        return out;
    }

    /** 在正文页的页眉/页脚里找印刷页码，返回 PDF 页下标。 */
    static int findPrintedPage(PDDocument doc, int printed, int from, int to) throws IOException {
        for (int i = Math.max(0, from); i < Math.min(to, doc.getNumberOfPages()); i++) {
            List<Row> rows = rowsOfPage(doc, i);
            float ph = doc.getPage(i).getMediaBox().getHeight();
            for (Row r : rows) {
                String t = r.text.trim();
                if (!t.matches("[0-9]{1,4}")) continue;
                if (r.y0 < ph * 0.12f || r.y0 > ph * 0.80f) {
                    int v;
                    try { v = Integer.parseInt(t); } catch (Exception ex) { continue; }
                    if (v == printed) return i;
                }
            }
        }
        return -1;
    }

    /** 按目录标题反查正文页：不依赖印刷页码，只要标题在正文里出现。 */
    static int findByTitle(PDDocument doc, String title, int from, int to) throws IOException {
        String want = title.replaceAll("[\\s\u3000]", "");
        if (want.length() < 3) return -1;
        String probe = want.substring(0, Math.min(8, want.length()));
        for (int i = Math.max(0, from); i < Math.min(to, doc.getNumberOfPages()); i++) {
            for (Row r : rowsOfPage(doc, i)) {
                String t = r.text.replaceAll("[\\s\u3000]", "");
                if (t.contains(probe)) return i;
            }
        }
        return -1;
    }

    static void tocReport(String reportPath, String[] pdfs) throws Exception {
        java.io.PrintStream out = new java.io.PrintStream(
                new java.io.FileOutputStream(reportPath), true, java.nio.charset.StandardCharsets.UTF_8);
        for (String path : pdfs) {
            out.println("=== " + new java.io.File(path).getName());
            try (PDDocument doc = PDDocument.load(new java.io.File(path))) {
                int n = doc.getNumberOfPages();
                out.println("总页数: " + n);
                int scan = Math.min(n, 40);
                List<Integer> tocPages = new ArrayList<>();
                List<TocEntry> entries = new ArrayList<>();
                for (int i = 0; i < scan; i++) {
                    List<Row> rows = rowsOfPage(doc, i);
                    if (looksLikeToc(rows)) {
                        tocPages.add(i);
                        entries.addAll(parseToc(rows));
                        if (entries.size() > 300) break;
                    }
                }
                out.println("目录页: " + tocPages);
                out.println("目录条目: " + entries.size());
                int k = 0;
                for (TocEntry e : entries) {
                    if (k++ >= 8) break;
                    out.println("   " + e.title + "  ->  " + e.page);
                }
                int bodyFrom = tocPages.isEmpty() ? 6 : tocPages.get(tocPages.size() - 1) + 2;
                int mapStart = tocPages.isEmpty() ? 0 : tocPages.get(tocPages.size() - 1) + 1;
                float bodySize = estimateBodySize(doc, bodyFrom);
                out.println("正文字号: " + bodySize);
                List<String> heads = chapterHeadings(doc, bodySize, bodyFrom);
                out.println("字号章标题: " + heads.size());
                for (int i = 0; i < Math.min(heads.size(), 10); i++) out.println("   " + heads.get(i));
                if (!entries.isEmpty()) {
                    TocEntry first = entries.get(0);
                    int mapFrom = tocPages.isEmpty() ? 0 : tocPages.get(tocPages.size() - 1) + 1;
                    int byTitle = -1;
                    int anchorPage = first.page;
                    for (int j = 0; j < Math.min(6, entries.size()); j++) {
                        TocEntry cand = entries.get(j);
                        if (cand.title.replaceAll("[\\s\u3000]", "").length() < 3) continue;
                        byTitle = findByTitle(doc, cand.title, mapFrom, mapFrom + 80);
                        if (byTitle >= 0) { first = cand; anchorPage = cand.page; break; }
                    }
                    out.println("标题锚定: 「" + first.title + "」 -> PDF 第 " + (byTitle + 1) + " 页"
                            + (byTitle >= 0 ? ("，偏移 " + (byTitle - (anchorPage - 1)) + "（印刷 " + anchorPage + "）") : " 失败"));
                    int printed = first.page;
                    int found = findPrintedPage(doc, printed, mapFrom, mapFrom + 60);
                    out.println("页码映射: 印刷 " + printed + " -> PDF 第 " + (found + 1) + " 页  "
                            + (found >= 0 ? ("成功，偏移 " + (found - (printed - 1))) : "失败"));
                }
            } catch (Exception ex) {
                out.println("!! 失败: " + ex);
            }
            out.println();
        }
        out.flush();
        out.close();
    }

}
