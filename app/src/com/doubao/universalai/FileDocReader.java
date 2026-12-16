package com.doubao.universalai;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Inflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 自研「读文件包」：不依赖任何第三方库，尽量把各种格式里的文字抠出来。
 * 支持 PDF(FlateDecode + ToUnicode 基础映射)、RTF、HTML、EPUB、老版 Office(.doc/.xls/.ppt) 启发式提取。
 * 说明：PDF 是排版格式不是文本格式，抽出来的是「文字内容」，排版、表格、图片都会丢。
 */
public class FileDocReader {

    // ---------------- PDF ----------------

    public static String pdf(byte[] b) {
        StringBuilder out = new StringBuilder();
        try {
            Map<Integer, String> unicodeMap = buildToUnicode(b);
            List<byte[]> streams = collectStreams(b);
            for (byte[] data : streams) {
                String text = streamsToText(data, unicodeMap);
                if (text != null && !text.trim().isEmpty()) out.append(text).append('\n');
            }
        } catch (Exception e) {
            return null;
        }
        String s = out.toString().replaceAll("[ \\t]+\\n", "\n").replaceAll("\\n{3,}", "\n\n").trim();
        return s.isEmpty() ? null : s;
    }

    /** 找出所有 stream 并解压（FlateDecode 用 zlib 解） */
    private static List<byte[]> collectStreams(byte[] b) {
        List<byte[]> out = new ArrayList<>();
        String raw = new String(b, java.nio.charset.StandardCharsets.ISO_8859_1);
        int idx = 0;
        while (true) {
            int s = raw.indexOf("stream", idx);
            if (s < 0) break;
            int dictStart = Math.max(0, s - 600);
            String dict = raw.substring(dictStart, s);
            int dataStart = s + 6;
            if (dataStart < b.length && b[dataStart] == '\r') dataStart++;
            if (dataStart < b.length && b[dataStart] == '\n') dataStart++;
            int e = raw.indexOf("endstream", dataStart);
            if (e < 0) break;
            int dataLen = e - dataStart;
            if (dataLen > 0 && dataLen < 8 * 1024 * 1024) {
                byte[] chunk = new byte[dataLen];
                System.arraycopy(b, dataStart, chunk, 0, dataLen);
                boolean flate = dict.contains("FlateDecode");
                if (flate) {
                    byte[] inf = inflate(chunk);
                    if (inf != null) out.add(inf);
                } else if (looksLikeText(chunk)) {
                    out.add(chunk);
                }
            }
            idx = e + 9;
        }
        return out;
    }

    private static boolean looksLikeText(byte[] c) {
        int ok = 0, n = Math.min(c.length, 800);
        for (int i = 0; i < n; i++) {
            int x = c[i] & 0xFF;
            if ((x >= 32 && x < 127) || x == 10 || x == 13 || x == 9) ok++;
        }
        return n > 0 && ok > n * 0.85;
    }

    private static byte[] inflate(byte[] in) {
        try {
            Inflater inf = new Inflater();
            inf.setInput(in);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            while (!inf.finished()) {
                int n = inf.inflate(buf);
                if (n == 0) {
                    if (inf.needsInput() || inf.needsDictionary()) break;
                }
                bos.write(buf, 0, n);
            }
            inf.end();
            byte[] r = bos.toByteArray();
            return r.length == 0 ? null : r;
        } catch (Exception e) {
            return null;
        }
    }

    /** 从内容流里抠出 Tj / TJ 里的字符串 */
    private static String streamsToText(byte[] data, Map<Integer, String> uni) {
        String s = new String(data, java.nio.charset.StandardCharsets.ISO_8859_1);
        if (!s.contains("Tj") && !s.contains("TJ") && !s.contains("Td")) return null;

        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '(') {
                StringBuilder lit = new StringBuilder();
                int depth = 1;
                i++;
                while (i < s.length() && depth > 0) {
                    char ch = s.charAt(i);
                    if (ch == '\\') {
                        i++;
                        if (i < s.length()) {
                            char e = s.charAt(i);
                            switch (e) {
                                case 'n': lit.append('\n'); break;
                                case 'r': lit.append('\r'); break;
                                case 't': lit.append('\t'); break;
                                case '(': lit.append('('); break;
                                case ')': lit.append(')'); break;
                                case '\\': lit.append('\\'); break;
                                default:
                                    if (e >= '0' && e <= '7') {
                                        StringBuilder oc = new StringBuilder();
                                        oc.append(e);
                                        int k = 0;
                                        while (k < 2 && i + 1 < s.length()
                                                && s.charAt(i + 1) >= '0' && s.charAt(i + 1) <= '7') {
                                            i++;
                                            oc.append(s.charAt(i));
                                            k++;
                                        }
                                        try { lit.append((char) Integer.parseInt(oc.toString(), 8)); }
                                        catch (Exception ignore) { }
                                    } else lit.append(e);
                            }
                        }
                    } else if (ch == '(') {
                        depth++;
                        lit.append(ch);
                    } else if (ch == ')') {
                        depth--;
                        if (depth > 0) lit.append(ch);
                    } else {
                        lit.append(ch);
                    }
                    i++;
                }
                String txt = lit.toString();
                // 单字节 ToUnicode 映射
                if (uni != null && !uni.isEmpty() && txt.length() > 0 && uni.containsKey((int) txt.charAt(0))) {
                    StringBuilder m = new StringBuilder();
                    for (int k = 0; k < txt.length(); k++) {
                        String u = uni.get((int) txt.charAt(k));
                        m.append(u == null ? txt.charAt(k) : u);
                    }
                    txt = m.toString();
                }
                out.append(txt);
                continue;
            }
            if (c == '<' && i + 1 < s.length() && s.charAt(i + 1) != '<') {
                int e = s.indexOf('>', i);
                if (e > i) {
                    String hex = s.substring(i + 1, e).replaceAll("[^0-9A-Fa-f]", "");
                    if (hex.length() >= 2 && hex.length() % 2 == 0) {
                        StringBuilder m = new StringBuilder();
                        int step = (uni != null && !uni.isEmpty() && hex.length() % 4 == 0) ? 4 : 2;
                        for (int k = 0; k + step <= hex.length(); k += step) {
                            int code = Integer.parseInt(hex.substring(k, k + step), 16);
                            String u = uni == null ? null : uni.get(code);
                            m.append(u != null ? u : ((char) code));
                        }
                        out.append(m);
                    }
                    i = e + 1;
                    continue;
                }
            }
            if (c == 'T' && i + 1 < s.length()) {
                char n = s.charAt(i + 1);
                if (n == 'd' || n == 'D' || n == 'T' || n == '*' || n == 'J') {
                    if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') out.append('\n');
                    i += 2;
                    continue;
                }
            }
            i++;
        }
        String r = out.toString().replaceAll("\\n{3,}", "\n\n").trim();
        return r.isEmpty() ? null : r;
    }

    /** 解析 /ToUnicode CMap（bfchar / bfrange） */
    private static Map<Integer, String> buildToUnicode(byte[] b) {
        Map<Integer, String> map = new HashMap<>();
        try {
            List<byte[]> streams = collectStreams(b);
            Pattern bfchar = Pattern.compile("beginbfchar(.*?)endbfchar", Pattern.DOTALL);
            Pattern bfrange = Pattern.compile("beginbfrange(.*?)endbfrange", Pattern.DOTALL);
            Pattern pair = Pattern.compile("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>");
            for (byte[] s : streams) {
                String txt = new String(s, java.nio.charset.StandardCharsets.ISO_8859_1);
                if (!txt.contains("beginbfchar") && !txt.contains("beginbfrange")) continue;

                Matcher mc = bfchar.matcher(txt);
                while (mc.find()) {
                    Matcher p = pair.matcher(mc.group(1));
                    while (p.find()) {
                        int code = Integer.parseInt(p.group(1), 16);
                        map.put(code, hexToStr(p.group(2)));
                    }
                }
                Matcher mr = bfrange.matcher(txt);
                while (mr.find()) {
                    String body = mr.group(1);
                    Matcher p = Pattern.compile("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>")
                            .matcher(body);
                    while (p.find()) {
                        int from = Integer.parseInt(p.group(1), 16);
                        int to = Integer.parseInt(p.group(2), 16);
                        int dst = Integer.parseInt(p.group(3), 16);
                        for (int c = from; c <= to && c - from < 2000; c++) {
                            map.put(c, String.valueOf((char) (dst + (c - from))));
                        }
                    }
                }
            }
        } catch (Exception ignore) { }
        return map;
    }

    private static String hexToStr(String hex) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i + 4 <= hex.length(); i += 4) {
            sb.append((char) Integer.parseInt(hex.substring(i, i + 4), 16));
        }
        if (sb.length() == 0 && hex.length() >= 2) {
            sb.append((char) Integer.parseInt(hex.substring(0, 4 > hex.length() ? hex.length() : 4), 16));
        }
        return sb.toString();
    }

    // ---------------- RTF / HTML / EPUB ----------------

    public static String rtf(byte[] b) {
        String s = new String(b, java.nio.charset.StandardCharsets.ISO_8859_1);
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '\\') {
                if (i + 1 < s.length() && (s.charAt(i + 1) == '\\' || s.charAt(i + 1) == '{'
                        || s.charAt(i + 1) == '}')) {
                    out.append(s.charAt(i + 1));
                    i += 2;
                    continue;
                }
                if (i + 3 < s.length() && s.charAt(i + 1) == '\'') {
                    try {
                        int code = Integer.parseInt(s.substring(i + 2, i + 4), 16);
                        byte[] one = new byte[]{(byte) code};
                        out.append(new String(one, "GBK"));
                    } catch (Exception ignore) { }
                    i += 4;
                    continue;
                }
                int j = i + 1;
                while (j < s.length() && Character.isLetter(s.charAt(j))) j++;
                String word = s.substring(i + 1, j);
                if (word.equals("par") || word.equals("line")) out.append('\n');
                while (j < s.length() && (Character.isDigit(s.charAt(j)) || s.charAt(j) == ' ')) j++;
                i = j;
                continue;
            }
            if (c == '{' || c == '}') { i++; continue; }
            out.append(c);
            i++;
        }
        String r = out.toString().replaceAll("[ \\t]+\\n", "\n").replaceAll("\\n{3,}", "\n\n").trim();
        return r.isEmpty() ? null : r;
    }

    public static String html(byte[] b) {
        String s = new String(b, java.nio.charset.StandardCharsets.UTF_8);
        if (s.contains("charset=gb") || s.contains("charset=\"gb")) {
            s = new String(b, java.nio.charset.Charset.forName("GBK"));
        }
        s = s.replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>", " ")
                .replaceAll("(?i)<br\\s*/?>", "\n")
                .replaceAll("(?i)</(p|div|h[1-6]|li|tr)>", "\n")
                .replaceAll("<[^>]+>", " ")
                .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&amp;", "&").replace("&quot;", "\"");
        String r = s.replaceAll("[ \\t]+", " ").replaceAll("\\n\\s*\\n+", "\n\n").trim();
        return r.isEmpty() ? null : r;
    }

    public static String epub(byte[] b) {
        StringBuilder sb = new StringBuilder();
        try {
            ZipInputStream zis = new ZipInputStream(new java.io.ByteArrayInputStream(b));
            ZipEntry e;
            byte[] buf = new byte[8192];
            while ((e = zis.getNextEntry()) != null) {
                String n = e.getName().toLowerCase();
                if (n.endsWith(".xhtml") || n.endsWith(".html") || n.endsWith(".htm")) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    int k;
                    while ((k = zis.read(buf)) > 0) bos.write(buf, 0, k);
                    String t = html(bos.toByteArray());
                    if (t != null) sb.append(t).append("\n\n");
                }
                zis.closeEntry();
            }
        } catch (Exception ignore) { }
        return sb.length() == 0 ? null : sb.toString().trim();
    }

    // ---------------- 老版 Office（OLE，无第三方库） ----------------

    /** 老 .doc/.xls/.ppt 里的文字多半以 UTF-16LE 连续存放，直接扫连续可读片段 */
    public static String oleUtf16(byte[] b, String name) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        int runStart = -1;
        while (i + 1 < b.length) {
            int lo = b[i] & 0xFF, hi = b[i + 1] & 0xFF;
            int cp = lo | (hi << 8);
            boolean ok = (cp >= 0x4E00 && cp <= 0x9FFF)     // 汉字
                    || (cp >= 0x3000 && cp <= 0x303F)       // 中文标点
                    || (cp >= 0x20 && cp <= 0x7E)           // ASCII
                    || cp == 0x0D || cp == 0x0A || cp == 0x09
                    || (cp >= 0xFF00 && cp <= 0xFFEF);
            if (ok) {
                if (runStart < 0) runStart = i;
            } else {
                if (runStart >= 0) {
                    int len = i - runStart;
                    if (len >= 12) {
                        try {
                            String s = new String(b, runStart, len, "UTF-16LE")
                                    .replaceAll("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]", "");
                            if (s.trim().length() >= 6) out.append(s.trim()).append('\n');
                        } catch (Exception ignore) { }
                    }
                    runStart = -1;
                }
            }
            i += 2;
        }
        String r = out.toString().replaceAll("\\n{3,}", "\n\n").trim();
        if (r.length() < 20) return null;
        return r;
    }
}
