package com.doubao.universalai;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * 自研 PPTX 生成器：读一个空白模板，往里面塞幻灯片，产出可被 PowerPoint / WPS 打开的文件。
 * 不依赖任何第三方库，纯手写 OOXML。
 */
public class PptxWriter {

    public static class Slide {
        public String title;
        public List<String> bullets = new ArrayList<String>();
    }

    public static void build(InputStream template, List<Slide> slides, OutputStream out) throws Exception {
        Map<String, byte[]> parts = new LinkedHashMap<String, byte[]>();
        ZipInputStream zis = new ZipInputStream(template);
        ZipEntry e;
        byte[] buf = new byte[8192];
        while ((e = zis.getNextEntry()) != null) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            int n;
            while ((n = zis.read(buf)) > 0) bos.write(buf, 0, n);
            parts.put(e.getName(), bos.toByteArray());
            zis.closeEntry();
        }
        zis.close();

        int count = Math.max(1, slides.size());

        // [Content_Types].xml
        String ct = str(parts.get("[Content_Types].xml"));
        StringBuilder ctAdd = new StringBuilder();
        for (int i = 1; i <= count; i++) {
            ctAdd.append("<Override PartName=\"/ppt/slides/slide").append(i)
                    .append(".xml\" ContentType=\"application/vnd.openxmlformats-officedocument")
                    .append(".presentationml.slide+xml\"/>");
        }
        ct = ct.replace("</Types>", ctAdd + "</Types>");
        parts.put("[Content_Types].xml", ct.getBytes("UTF-8"));

        // presentation.xml.rels
        String rels = str(parts.get("ppt/_rels/presentation.xml.rels"));
        StringBuilder relAdd = new StringBuilder();
        for (int i = 1; i <= count; i++) {
            relAdd.append("<Relationship Id=\"rIdSlide").append(i)
                    .append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide\"")
                    .append(" Target=\"slides/slide").append(i).append(".xml\"/>");
        }
        rels = rels.replace("</Relationships>", relAdd + "</Relationships>");
        parts.put("ppt/_rels/presentation.xml.rels", rels.getBytes("UTF-8"));

        // presentation.xml：注册 sldId
        String pres = str(parts.get("ppt/presentation.xml"));
        StringBuilder ids = new StringBuilder();
        for (int i = 1; i <= count; i++) {
            ids.append("<p:sldId id=\"").append(255 + i).append("\" r:id=\"rIdSlide").append(i).append("\"/>");
        }
        if (pres.contains("</p:sldIdLst>")) {
            pres = pres.replace("</p:sldIdLst>", ids + "</p:sldIdLst>");
        } else if (pres.contains("<p:sldIdLst/>")) {
            pres = pres.replace("<p:sldIdLst/>", "<p:sldIdLst>" + ids + "</p:sldIdLst>");
        } else {
            pres = pres.replace("<p:sldMasterIdLst>",
                    "<p:sldIdLst>" + ids + "</p:sldIdLst><p:sldMasterIdLst>");
        }
        parts.put("ppt/presentation.xml", pres.getBytes("UTF-8"));

        // 幻灯片
        String layoutRel = "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/"
                + "officeDocument/2006/relationships/slideLayout\" Target=\"../slideLayouts/slideLayout1.xml\"/>";
        for (int i = 1; i <= count; i++) {
            Slide s = i <= slides.size() ? slides.get(i - 1) : new Slide();
            parts.put("ppt/slides/slide" + i + ".xml", slideXml(s).getBytes("UTF-8"));
            parts.put("ppt/slides/_rels/slide" + i + ".xml.rels",
                    ("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                            + layoutRel + "</Relationships>").getBytes("UTF-8"));
        }

        ZipOutputStream zos = new ZipOutputStream(out);
        for (Map.Entry<String, byte[]> en : parts.entrySet()) {
            zos.putNextEntry(new ZipEntry(en.getKey()));
            zos.write(en.getValue());
            zos.closeEntry();
        }
        zos.finish();
        zos.flush();
    }

    private static String slideXml(Slide s) {
        StringBuilder body = new StringBuilder();
        List<String> bs = s.bullets.isEmpty()
                ? java.util.Collections.singletonList("") : s.bullets;
        for (String b : bs) {
            body.append("<a:p><a:pPr marL=\"285750\" indent=\"-285750\"/>")
                    .append("<a:r><a:rPr lang=\"zh-CN\" sz=\"1800\"/><a:t>")
                    .append(esc("• " + b)).append("</a:t></a:r></a:p>");
        }
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<p:sld xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\""
                + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\""
                + " xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\">"
                + "<p:cSld><p:spTree>"
                + "<p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>"
                + "<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/>"
                + "<a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>"
                + "<p:sp><p:nvSpPr><p:cNvPr id=\"2\" name=\"Title\"/><p:cNvSpPr txBox=\"1\"/><p:nvPr/></p:nvSpPr>"
                + "<p:spPr><a:xfrm><a:off x=\"762000\" y=\"508000\"/><a:ext cx=\"10566400\" cy=\"1143000\"/></a:xfrm>"
                + "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr>"
                + "<p:txBody><a:bodyPr wrap=\"square\" lIns=\"0\" tIns=\"0\"/><a:lstStyle/>"
                + "<a:p><a:r><a:rPr lang=\"zh-CN\" sz=\"3600\" b=\"1\"/><a:t>"
                + esc(s.title == null ? "" : s.title) + "</a:t></a:r></a:p></p:txBody></p:sp>"
                + "<p:sp><p:nvSpPr><p:cNvPr id=\"3\" name=\"Body\"/><p:cNvSpPr txBox=\"1\"/><p:nvPr/></p:nvSpPr>"
                + "<p:spPr><a:xfrm><a:off x=\"762000\" y=\"1778000\"/><a:ext cx=\"10566400\" cy=\"4572000\"/></a:xfrm>"
                + "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr>"
                + "<p:txBody><a:bodyPr wrap=\"square\" lIns=\"0\" tIns=\"0\"/><a:lstStyle/>"
                + body + "</p:txBody></p:sp>"
                + "</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>";
    }

    private static String str(byte[] b) throws Exception {
        return b == null ? "" : new String(b, "UTF-8");
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** 把 AI 的 markdown 大纲切成幻灯片 */
    public static List<Slide> parseOutline(String md) {
        List<Slide> out = new ArrayList<Slide>();
        Slide cur = null;
        for (String raw : md.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("```")) continue;
            String plain = line.replaceAll("^#+\\s*", "").replaceAll("^[-*+]\\s+", "")
                    .replaceAll("^\\d+[.、)]\\s*", "").replace("**", "").trim();
            if (plain.isEmpty()) continue;

            boolean isHeading = line.startsWith("#");
            boolean isBullet = line.startsWith("-") || line.startsWith("*") || line.startsWith("+")
                    || line.matches("^\\d+[.、)].*");

            if (isHeading && !line.startsWith("##")) {
                if (cur == null || !cur.bullets.isEmpty() || cur.title != null) {
                    cur = new Slide();
                    out.add(cur);
                }
                cur.title = plain;
            } else if (isHeading) {
                cur = new Slide();
                cur.title = plain;
                out.add(cur);
            } else if (isBullet) {
                if (cur == null) { cur = new Slide(); cur.title = "要点"; out.add(cur); }
                cur.bullets.add(plain);
            } else {
                if (cur == null) { cur = new Slide(); cur.title = "概述"; out.add(cur); }
                cur.bullets.add(plain);
            }
        }
        // 每页最多 7 条要点，多的另起一页
        List<Slide> ret = new ArrayList<Slide>();
        for (Slide s : out) {
            if (s.bullets.size() <= 7) { ret.add(s); continue; }
            int i = 0, page = 1;
            while (i < s.bullets.size()) {
                Slide p = new Slide();
                p.title = s.title + (page > 1 ? "（" + page + "）" : "");
                for (int k = 0; k < 7 && i < s.bullets.size(); k++) p.bullets.add(s.bullets.get(i++));
                ret.add(p);
                page++;
            }
        }
        return ret;
    }
}
