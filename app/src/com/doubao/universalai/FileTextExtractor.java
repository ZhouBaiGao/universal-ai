package com.doubao.universalai;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** 纯 Java 抽取 Office 文档文字，不依赖任何第三方库 */
public class FileTextExtractor {

    /** 返回抽取结果；无法处理时返回 null 并给出提示 */
    public static String extract(String name, String mime, byte[] data) {
        String lower = name == null ? "" : name.toLowerCase();
        try {
            if (lower.endsWith(".docx")) return word(data);
            if (lower.endsWith(".xlsx")) return excel(data);
            if (lower.endsWith(".pptx")) return slides(data);
            if (lower.endsWith(".pdf")) return FileDocReader.pdf(data);
            if (lower.endsWith(".rtf")) return FileDocReader.rtf(data);
            if (lower.endsWith(".html") || lower.endsWith(".htm") || lower.endsWith(".xhtml"))
                return FileDocReader.html(data);
            if (lower.endsWith(".epub")) return FileDocReader.epub(data);
            if (lower.endsWith(".doc") || lower.endsWith(".xls") || lower.endsWith(".ppt"))
                return FileDocReader.oleUtf16(data, name);
            // 当作纯文本
            String t = new String(data, "UTF-8");
            return t;
        } catch (Exception e) {
            return null;
        }
    }

    public static String tip(String name) {
        String lower = name == null ? "" : name.toLowerCase();
        if (lower.endsWith(".pdf")) return "这个 PDF 抽不出文字，多半是扫描件（整页是图片）或用了特殊字体编码。"
                + "扫描件需要 OCR，可以截图发给我看图。";
        if (lower.endsWith(".doc") || lower.endsWith(".xls") || lower.endsWith(".ppt"))
            return "老版 Office 文件里没扫到文字（可能加密或内容为空）。"
                + "建议在 WPS/Office 里另存为 .docx/.xlsx/.pptx 再发。";
        if (lower.endsWith(".zip") || lower.endsWith(".rar") || lower.endsWith(".7z"))
            return "压缩包不支持，请先解压。";
        if (lower.endsWith(".apk") || lower.endsWith(".so") || lower.endsWith(".exe"))
            return "这是二进制程序文件，读不出文字。";
        return "这个文件读不出文字内容。";
    }

    private static String word(byte[] data) throws Exception {
        String xml = readEntry(data, "word/document.xml");
        if (xml == null) return null;
        xml = xml.replaceAll("</w:p>", "\n").replaceAll("<w:tab[^>]*/>", "\t")
                .replaceAll("<w:br[^>]*/>", "\n");
        String text = xml.replaceAll("<[^>]+>", "");
        return cleanup(text);
    }

    private static String excel(byte[] data) throws Exception {
        String shared = readEntry(data, "xl/sharedStrings.xml");
        StringBuilder sb = new StringBuilder();
        int sheet = 1;
        while (true) {
            String s = readEntry(data, "xl/worksheets/sheet" + sheet + ".xml");
            if (s == null) break;
            if (sheet > 1) sb.append("\n【工作表 ").append(sheet).append("】\n");
            // 逐行取单元格
            String[] rows = s.split("<row ");
            for (String row : rows) {
                if (!row.contains("<c ")) continue;
                StringBuilder line = new StringBuilder();
                String[] cells = row.split("<c ");
                for (String cell : cells) {
                    if (!cell.contains("<v>")) continue;
                    java.util.regex.Matcher m = java.util.regex.Pattern
                            .compile("<v>([^<]*)</v>").matcher(cell);
                    String v = m.find() ? m.group(1) : "";
                    if (cell.contains("t=\"s\"") && shared != null) {
                        String sv = nthSharedString(shared, parseIntSafe(v));
                        if (sv != null) v = sv;
                    }
                    line.append(v).append('\t');
                }
                if (line.length() > 0) sb.append(line.toString().trim()).append('\n');
            }
            sheet++;
            if (sheet > 20) break;
        }
        return sb.length() == 0 ? null : cleanup(sb.toString());
    }

    private static String slides(byte[] data) throws Exception {
        StringBuilder sb = new StringBuilder();
        int i = 1;
        while (true) {
            String xml = readEntry(data, "ppt/slides/slide" + i + ".xml");
            if (xml == null) break;
            sb.append("【第 ").append(i).append(" 页】\n");
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("<a:t>([^<]*)</a:t>").matcher(xml);
            while (m.find()) sb.append(m.group(1)).append('\n');
            sb.append('\n');
            i++;
            if (i > 100) break;
        }
        return sb.length() == 0 ? null : cleanup(sb.toString());
    }

    private static int parseIntSafe(String s) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return -1; }
    }

    private static String nthSharedString(String xml, int index) {
        if (index < 0) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("<si>(.*?)</si>", java.util.regex.Pattern.DOTALL).matcher(xml);
        int i = 0;
        while (m.find()) {
            if (i == index) return m.group(1).replaceAll("<[^>]+>", "");
            i++;
        }
        return null;
    }

    private static String readEntry(byte[] data, String path) throws Exception {
        ZipInputStream zis = new ZipInputStream(new java.io.ByteArrayInputStream(data));
        ZipEntry e;
        while ((e = zis.getNextEntry()) != null) {
            if (e.getName().equals(path)) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = zis.read(buf)) > 0) bos.write(buf, 0, n);
                zis.closeEntry();
                return new String(bos.toByteArray(), "UTF-8");
            }
            zis.closeEntry();
        }
        return null;
    }

    private static String cleanup(String s) {
        String t = s.replace("\r", "")
                .replaceAll("[ \\t]+\\n", "\n")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
        if (t.length() > 120000) t = t.substring(0, 120000) + "\n…（已截断）";
        return t;
    }

    public static byte[] readAll(InputStream is, int limit) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n, total = 0;
        while ((n = is.read(buf)) > 0) {
            total += n;
            if (total > limit) break;
            bos.write(buf, 0, n);
        }
        is.close();
        return bos.toByteArray();
    }
}
