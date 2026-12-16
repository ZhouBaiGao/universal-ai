package com.doubao.universalai;

import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 自研 DOCX / XLSX 生成器（纯手写 OOXML，无第三方库） */
public class OfficeWriter {

    // ---------------- DOCX ----------------

    public static void docx(String markdown, OutputStream out) throws Exception {
        String body = docxBody(markdown);
        ZipOutputStream zos = new ZipOutputStream(out);

        put(zos, "[Content_Types].xml",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                        + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                        + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                        + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                        + "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
                        + "</Types>");

        put(zos, "_rels/.rels",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                        + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                        + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>"
                        + "</Relationships>");

        put(zos, "word/_rels/document.xml.rels",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                        + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                        + "</Relationships>");

        put(zos, "word/document.xml",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                        + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
                        + "<w:body>" + body
                        + "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>"
                        + "<w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\"/></w:sectPr>"
                        + "</w:body></w:document>");

        zos.finish();
        zos.flush();
    }

    private static String docxBody(String md) {
        StringBuilder sb = new StringBuilder();
        for (String raw : md.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty()) {
                sb.append("<w:p/>");
                continue;
            }
            boolean code = line.startsWith("```");
            if (code) continue;

            int level = 0;
            while (level < line.length() && line.charAt(level) == '#') level++;
            boolean bullet = line.startsWith("- ") || line.startsWith("* ") || line.startsWith("+ ");
            boolean numbered = line.matches("^\\d+[.、)].*");

            String text = line;
            if (level > 0) text = text.substring(level).trim();
            else if (bullet) text = text.substring(2).trim();
            else if (numbered) text = text.replaceAll("^\\d+[.、)]\\s*", "");
            text = text.replace("**", "").replace("__", "");

            int size = level == 1 ? 36 : level == 2 ? 30 : level == 3 ? 26 : 22;
            boolean bold = level > 0;

            sb.append("<w:p><w:pPr>");
            if (bullet || numbered) {
                sb.append("<w:ind w:left=\"420\"/>");
            }
            sb.append("</w:pPr>");
            sb.append("<w:r><w:rPr>");
            sb.append("<w:rFonts w:ascii=\"Microsoft YaHei\" w:eastAsia=\"微软雅黑\" w:hAnsi=\"Microsoft YaHei\"/>");
            if (bold) sb.append("<w:b/>");
            sb.append("<w:sz w:val=\"").append(size).append("\"/>");
            sb.append("</w:rPr><w:t xml:space=\"preserve\">")
                    .append(esc(bullet ? "• " + text : (numbered ? "• " + text : text)))
                    .append("</w:t></w:r></w:p>");
        }
        return sb.toString();
    }

    // ---------------- XLSX ----------------

    public static void xlsx(String markdown, String sheetName, OutputStream out) throws Exception {
        List<List<String>> rows = tableRows(markdown);
        StringBuilder sheet = new StringBuilder();
        sheet.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
                .append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>");
        for (int r = 0; r < rows.size(); r++) {
            sheet.append("<row r=\"").append(r + 1).append("\">");
            List<String> row = rows.get(r);
            for (int c = 0; c < row.size(); c++) {
                String ref = colName(c) + (r + 1);
                sheet.append("<c r=\"").append(ref).append("\" t=\"inlineStr\"")
                        .append(r == 0 ? " s=\"1\"" : "").append("><is><t xml:space=\"preserve\">")
                        .append(esc(row.get(c))).append("</t></is></c>");
            }
            sheet.append("</row>");
        }
        sheet.append("</sheetData><cols>")
                .append("<col min=\"1\" max=\"8\" width=\"22\" customWidth=\"1\"/></cols></worksheet>");

        ZipOutputStream zos = new ZipOutputStream(out);
        put(zos, "[Content_Types].xml",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                        + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                        + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                        + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                        + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
                        + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
                        + "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>"
                        + "</Types>");

        put(zos, "_rels/.rels",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                        + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                        + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>"
                        + "</Relationships>");

        put(zos, "xl/workbook.xml",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                        + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\""
                        + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
                        + "<sheets><sheet name=\"" + esc(safeSheet(sheetName)) + "\" sheetId=\"1\" r:id=\"rId1\"/></sheets>"
                        + "</workbook>");

        put(zos, "xl/_rels/workbook.xml.rels",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                        + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                        + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
                        + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
                        + "</Relationships>");

        put(zos, "xl/styles.xml",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                        + "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                        + "<fonts count=\"2\"><font><sz val=\"11\"/><name val=\"微软雅黑\"/></font>"
                        + "<font><b/><sz val=\"11\"/><name val=\"微软雅黑\"/></font></fonts>"
                        + "<fills count=\"1\"><fill><patternFill patternType=\"none\"/></fill></fills>"
                        + "<borders count=\"1\"><border/></borders>"
                        + "<cellStyleXfs count=\"1\"><xf/></cellStyleXfs>"
                        + "<cellXfs count=\"2\"><xf xfId=\"0\"/><xf xfId=\"0\" fontId=\"1\" applyFont=\"1\"/></cellXfs>"
                        + "</styleSheet>");

        put(zos, "xl/worksheets/sheet1.xml", sheet.toString());
        zos.finish();
        zos.flush();
    }

    private static String safeSheet(String s) {
        if (s == null || s.trim().isEmpty()) return "Sheet1";
        String t = s.replaceAll("[\\\\/*\\[\\]:?]", "").trim();
        if (t.length() > 28) t = t.substring(0, 28);
        return t.isEmpty() ? "Sheet1" : t;
    }

    /** 把 markdown 表格 / 列表 / 普通行 转成二维表 */
    public static List<List<String>> tableRows(String md) {
        List<List<String>> rows = new ArrayList<List<String>>();
        for (String raw : md.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("```")) continue;
            if (line.matches("^\\|?[\\s:-]*\\|[\\s:|-]*$")) continue;   // 表格分隔行
            if (line.matches("^[\\s:|-]+$")) continue;

            if (line.startsWith("|")) {
                String[] cells = line.replaceAll("^\\|", "").replaceAll("\\|$", "").split("\\|");
                List<String> row = new ArrayList<String>();
                for (String c : cells) row.add(c.trim().replace("**", ""));
                rows.add(row);
                continue;
            }
            if (line.startsWith("- ") || line.startsWith("* ") || line.startsWith("+ ")) {
                String t = line.substring(2).trim().replace("**", "");
                List<String> row = new ArrayList<String>();
                row.add(t);
                rows.add(row);
                continue;
            }
            if (line.startsWith("#")) {
                String t = line.replaceAll("^#+\\s*", "").replace("**", "");
                List<String> row = new ArrayList<String>();
                row.add(t);
                rows.add(row);
                continue;
            }
            String plain = line.replace("**", "").replaceAll("^\\d+[.、)]\\s*", "");
            if (plain.contains("：") && plain.indexOf("：") < 20) {
                int i = plain.indexOf("：");
                List<String> row = new ArrayList<String>();
                row.add(plain.substring(0, i));
                row.add(plain.substring(i + 1));
                rows.add(row);
                continue;
            }
            List<String> row = new ArrayList<String>();
            row.add(plain);
            rows.add(row);
        }
        return rows;
    }

    private static String colName(int i) {
        StringBuilder sb = new StringBuilder();
        int n = i;
        while (true) {
            sb.insert(0, (char) ('A' + n % 26));
            n = n / 26 - 1;
            if (n < 0) break;
        }
        return sb.toString();
    }

    private static void put(ZipOutputStream zos, String name, String content) throws Exception {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(content.getBytes("UTF-8"));
        zos.closeEntry();
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
