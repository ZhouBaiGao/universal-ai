package com.doubao.universalai;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** 不装任何库，直接读 APK：清单(二进制 XML)、文件构成、DEX 字符串 */
public class ApkInspector {

    public static String inspect(byte[] data, String fileName) {
        StringBuilder sb = new StringBuilder();
        sb.append("【APK 分析】").append(fileName).append("\n");
        sb.append("大小：").append(data.length / 1024).append(" KB\n\n");

        Map<String, Integer> dirs = new LinkedHashMap<>();
        List<String> dexNames = new ArrayList<>();
        List<byte[]> dexBytes = new ArrayList<>();
        byte[] manifest = null;
        int entries = 0;

        try {
            ZipInputStream zis = new ZipInputStream(new java.io.ByteArrayInputStream(data));
            ZipEntry e;
            byte[] buf = new byte[8192];
            while ((e = zis.getNextEntry()) != null) {
                entries++;
                String n = e.getName();
                String top = n.contains("/") ? n.substring(0, n.indexOf('/')) + "/" : "（根目录）";
                Integer c = dirs.get(top);
                dirs.put(top, c == null ? 1 : c + 1);

                if (n.equals("AndroidManifest.xml")) {
                    manifest = readEntry(zis, buf, 2 * 1024 * 1024);
                } else if (n.matches("classes[0-9]*\\.dex")) {
                    dexNames.add(n);
                    dexBytes.add(readEntry(zis, buf, 24 * 1024 * 1024));
                }
                zis.closeEntry();
            }
        } catch (Exception ex) {
            sb.append("读取压缩包失败：").append(ex.getMessage()).append("\n");
        }

        sb.append("条目数：").append(entries).append("\n");
        sb.append("文件构成：\n");
        for (Map.Entry<String, Integer> en : dirs.entrySet()) {
            sb.append("  ").append(en.getKey()).append(" ").append(en.getValue()).append(" 个\n");
        }
        sb.append("DEX：").append(dexNames.isEmpty() ? "无" : join(dexNames)).append("\n\n");

        if (manifest != null) {
            sb.append("【Manifest】\n").append(parseManifest(manifest)).append("\n");
        } else {
            sb.append("【Manifest】未找到 AndroidManifest.xml\n\n");
        }

        Set<String> interesting = new LinkedHashSet<>();
        Set<String> urls = new LinkedHashSet<>();
        for (byte[] dex : dexBytes) {
            if (dex == null) continue;
            for (String s : dexStrings(dex)) {
                if (s.startsWith("http://") || s.startsWith("https://")) {
                    if (urls.size() < 40) urls.add(s);
                } else if (s.length() >= 5 && s.length() <= 80 && interesting.size() < 900) {
                    interesting.add(s);
                }
            }
        }
        if (!urls.isEmpty()) {
            sb.append("【DEX 里的网址】\n");
            for (String u : urls) sb.append("  ").append(u).append("\n");
            sb.append("\n");
        }
        sb.append("【DEX 字符串样本（共抓到 ").append(interesting.size()).append(" 条，列前 400 条）】\n");
        int i = 0;
        for (String s : interesting) {
            if (i++ >= 400) break;
            sb.append("  ").append(s).append("\n");
        }
        if (interesting.isEmpty()) sb.append("  （没抓到可读字符串）\n");
        return sb.toString();
    }

    private static String join(List<String> l) {
        StringBuilder b = new StringBuilder();
        for (String s : l) b.append(s).append(" ");
        return b.toString().trim();
    }

    private static byte[] readEntry(InputStream is, byte[] buf, int limit) {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            int n, total = 0;
            while ((n = is.read(buf)) > 0) {
                total += n;
                if (total > limit) break;
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }

    // ---------------- 二进制 AndroidManifest ----------------

    private static String parseManifest(byte[] b) {
        StringBuilder out = new StringBuilder();
        try {
            int pos = 8;                        // 跳过文件头
            List<String> pool = null;
            List<String> pendingTag = new ArrayList<>();
            Map<String, List<String>> attrs = new LinkedHashMap<>();
            Set<String> permissions = new LinkedHashSet<>();
            List<String> activities = new ArrayList<>();
            String pkg = "", verName = "", verCode = "", minSdk = "", targetSdk = "";

            while (pos + 8 <= b.length) {
                int type = u16(b, pos);
                int headerSize = u16(b, pos + 2);
                int size = u32(b, pos + 4);
                if (size <= 0 || pos + size > b.length) break;

                if (type == 0x0001) {           // StringPool
                    pool = readStringPool(b, pos);
                } else if (type == 0x0102) {    // START_ELEMENT
                    int nameIdx = u32(b, pos + 20);
                    String tag = pool != null && nameIdx < pool.size() ? pool.get(nameIdx) : "?";
                    int attrStart = u16(b, pos + 24);
                    int attrSize = u16(b, pos + 26);
                    int attrCount = u16(b, pos + 28);
                    Map<String, String> map = new LinkedHashMap<>();
                    int ap = pos + headerSize + attrStart - 0;
                    for (int i = 0; i < attrCount; i++) {
                        int p = ap + i * attrSize;
                        if (p + 20 > b.length) break;
                        int nIdx = u32(b, p + 4);
                        int rawIdx = u32(b, p + 8);
                        int dType = b[p + 15] & 0xFF;
                        int dData = u32(b, p + 16);
                        String an = pool != null && nIdx < pool.size() ? pool.get(nIdx) : "?";
                        String av;
                        if (dType == 0x03 && pool != null && dData < pool.size()) av = pool.get(dData);
                        else if (dType == 0x10) av = String.valueOf(dData);
                        else if (dType == 0x12) av = dData != 0 ? "true" : "false";
                        else if (rawIdx != 0xFFFFFFFF && pool != null && rawIdx < pool.size())
                            av = pool.get(rawIdx);
                        else av = "0x" + Integer.toHexString(dData);
                        map.put(an, av);
                    }

                    if ("manifest".equals(tag)) {
                        if (map.containsKey("package")) pkg = map.get("package");
                        if (map.containsKey("versionName")) verName = map.get("versionName");
                        if (map.containsKey("versionCode")) verCode = map.get("versionCode");
                    } else if ("uses-permission".equals(tag) || "uses-permission-sdk-23".equals(tag)) {
                        String n = map.get("name");
                        if (n != null) permissions.add(n);
                    } else if ("uses-sdk".equals(tag)) {
                        if (map.containsKey("minSdkVersion")) minSdk = map.get("minSdkVersion");
                        if (map.containsKey("targetSdkVersion")) targetSdk = map.get("targetSdkVersion");
                    } else if ("activity".equals(tag)) {
                        String n = map.get("name");
                        if (n != null && activities.size() < 30) activities.add(n);
                    }
                }
                pos += size;
            }

            out.append("包名：").append(pkg).append("\n");
            out.append("版本：").append(verName).append("（versionCode ").append(verCode).append("）\n");
            out.append("minSdk ").append(minSdk).append(" / targetSdk ").append(targetSdk).append("\n");
            out.append("权限（").append(permissions.size()).append(" 个）：\n");
            for (String p : permissions) out.append("  ").append(p).append("\n");
            out.append("Activity（前 30 个）：\n");
            for (String a : activities) out.append("  ").append(a).append("\n");
        } catch (Exception e) {
            out.append("解析 Manifest 失败：").append(e.getMessage()).append("\n");
        }
        return out.toString();
    }

    private static List<String> readStringPool(byte[] b, int base) {
        List<String> out = new ArrayList<>();
        try {
            int count = u32(b, base + 8);
            int flags = u32(b, base + 16);
            int stringsStart = u32(b, base + 20);
            boolean utf8 = (flags & 0x100) != 0;
            int offBase = base + 28;
            for (int i = 0; i < count; i++) {
                int off = u32(b, offBase + i * 4);
                int p = base + stringsStart + off;
                String s;
                if (utf8) {
                    p += 1;                       // utf16 长度（1 字节）
                    int len = b[p] & 0xFF;
                    p += 1;
                    if ((len & 0x80) != 0) { len = ((len & 0x7F) << 8) | (b[p] & 0xFF); p += 1; }
                    s = new String(b, p, Math.min(len, b.length - p), "UTF-8");
                } else {
                    int len = u16(b, p);
                    p += 2;
                    if ((len & 0x8000) != 0) { len = ((len & 0x7FFF) << 16) | u16(b, p); p += 2; }
                    s = new String(b, p, Math.min(len * 2, b.length - p), "UTF-16LE");
                }
                out.add(s == null ? "" : s);
            }
        } catch (Exception ignore) { }
        return out;
    }

    // ---------------- DEX 字符串 ----------------

    private static Set<String> dexStrings(byte[] d) {
        Set<String> out = new LinkedHashSet<>();
        try {
            if (d.length < 112) return out;
            int stringIdsSize = u32(d, 56);
            int stringIdsOff = u32(d, 60);
            for (int i = 0; i < stringIdsSize && i < 200000; i++) {
                int p = stringIdsOff + i * 4;
                if (p + 4 > d.length) break;
                int dataOff = u32(d, p);
                if (dataOff <= 0 || dataOff >= d.length) continue;
                int q = dataOff;
                // 跳过 uleb128
                while (q < d.length && (d[q] & 0x80) != 0) q++;
                q++;
                StringBuilder s = new StringBuilder();
                while (q < d.length && d[q] != 0 && s.length() < 200) {
                    s.append((char) (d[q] & 0xFF));
                    q++;
                }
                String str = s.toString();
                if (str.length() >= 4 && printable(str)) out.add(str);
                if (out.size() > 6000) break;
            }
        } catch (Exception ignore) { }
        return out;
    }

    private static boolean printable(String s) {
        int ok = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 32 && c < 127) ok++;
        }
        return ok >= s.length() * 0.9;
    }

    private static int u16(byte[] b, int p) {
        if (p + 2 > b.length) return 0;
        return (b[p] & 0xFF) | ((b[p + 1] & 0xFF) << 8);
    }

    private static int u32(byte[] b, int p) {
        if (p + 4 > b.length) return 0;
        return (b[p] & 0xFF) | ((b[p + 1] & 0xFF) << 8)
                | ((b[p + 2] & 0xFF) << 16) | ((b[p + 3] & 0xFF) << 24);
    }

    /** 任意二进制（如 .so）里扫可读字符串 */
    public static String binaryStrings(byte[] data, String name) {
        StringBuilder sb = new StringBuilder();
        sb.append("【二进制字符串】").append(name)
          .append("（").append(data.length / 1024).append(" KB）\n");
        Set<String> out = new LinkedHashSet<>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < data.length; i++) {
            int c = data[i] & 0xFF;
            if (c >= 32 && c < 127) {
                cur.append((char) c);
            } else {
                if (cur.length() >= 6 && out.size() < 600) out.add(cur.toString());
                cur.setLength(0);
            }
        }
        int i = 0;
        for (String s : out) {
            if (i++ >= 500) break;
            sb.append("  ").append(s).append("\n");
        }
        if (out.isEmpty()) sb.append("  （没有可读字符串，可能是加密/加壳）\n");
        return sb.toString();
    }
}
