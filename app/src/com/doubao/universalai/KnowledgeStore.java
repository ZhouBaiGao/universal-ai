package com.doubao.universalai;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/** 本地知识库：文档存在 App 私有目录，索引存 SharedPreferences */
public class KnowledgeStore {

    private final Context ctx;
    private final SharedPreferences sp;

    public KnowledgeStore(Context c) {
        ctx = c;
        sp = c.getSharedPreferences("universal_ai_kb", Context.MODE_PRIVATE);
        File dir = new File(c.getFilesDir(), "kb");
        if (!dir.exists()) dir.mkdirs();
    }

    public static class Doc {
        public String id;
        public String name;
        public int chars;
    }

    private File dir() { return new File(ctx.getFilesDir(), "kb"); }

    public List<Doc> docs() {
        List<Doc> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp.getString("index", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Doc d = new Doc();
                d.id = o.optString("id");
                d.name = o.optString("name");
                d.chars = o.optInt("chars");
                if (new File(dir(), d.id + ".txt").exists()) out.add(d);
            }
        } catch (Exception ignore) { }
        return out;
    }

    public boolean save(String name, String text) {
        try {
            String id = "d" + System.currentTimeMillis();
            FileOutputStream fos = new FileOutputStream(new File(dir(), id + ".txt"));
            fos.write(text.getBytes("UTF-8"));
            fos.close();
            List<Doc> l = docs();
            Doc d = new Doc();
            d.id = id;
            d.name = name;
            d.chars = text.length();
            l.add(d);
            persist(l);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public void remove(String id) {
        try { new File(dir(), id + ".txt").delete(); } catch (Exception ignore) { }
        List<Doc> l = docs();
        List<Doc> keep = new ArrayList<>();
        for (Doc d : l) if (!d.id.equals(id)) keep.add(d);
        persist(keep);
    }

    private void persist(List<Doc> l) {
        JSONArray arr = new JSONArray();
        try {
            for (Doc d : l) {
                JSONObject o = new JSONObject();
                o.put("id", d.id);
                o.put("name", d.name);
                o.put("chars", d.chars);
                arr.put(o);
            }
        } catch (Exception ignore) { }
        sp.edit().putString("index", arr.toString()).apply();
    }

    public boolean enabled() { return sp.getBoolean("enabled", true); }
    public void setEnabled(boolean v) { sp.edit().putBoolean("enabled", v).apply(); }

    private String read(String id) {
        try {
            File f = new File(dir(), id + ".txt");
            byte[] buf = new byte[(int) f.length()];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            in.read(buf);
            in.close();
            return new String(buf, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    /** 极简检索：按问句里的 2 字片段命中数给段落打分 */
    public String retrieve(String query, int maxChars) {
        if (!enabled()) return "";
        List<Doc> list = docs();
        if (list.isEmpty()) return "";

        String q = query == null ? "" : query;
        List<String> grams = new ArrayList<>();
        for (int i = 0; i + 2 <= q.length() && grams.size() < 60; i++) {
            String g = q.substring(i, i + 2);
            if (g.trim().length() == 2) grams.add(g);
        }

        List<int[]> scored = new ArrayList<>();   // {score, index}
        List<String> chunks = new ArrayList<>();
        for (Doc d : list) {
            String text = read(d.id);
            if (text.isEmpty()) continue;
            String[] parts = text.split("\\n\\s*\\n|\\r\\n\\s*\\r\\n");
            for (String p : parts) {
                String c = p.trim();
                if (c.length() < 8) continue;
                while (c.length() > 600) {
                    chunks.add(c.substring(0, 600));
                    c = c.substring(600);
                }
                chunks.add(c);
            }
        }
        for (int i = 0; i < chunks.size(); i++) {
            int score = 0;
            String c = chunks.get(i);
            for (String g : grams) {
                int idx = c.indexOf(g);
                if (idx >= 0) score += 3;
                if (idx > 0 && c.indexOf(g, idx + 1) > 0) score += 2;
            }
            if (score > 0) scored.add(new int[]{score, i});
        }
        if (scored.isEmpty()) return "";

        java.util.Collections.sort(scored, new java.util.Comparator<int[]>() {
            @Override public int compare(int[] a, int[] b) { return b[0] - a[0]; }
        });

        StringBuilder sb = new StringBuilder();
        int used = 0;
        for (int i = 0; i < scored.size() && used < maxChars; i++) {
            String c = chunks.get(scored.get(i)[1]);
            if (used + c.length() > maxChars) c = c.substring(0, Math.max(0, maxChars - used));
            if (c.trim().isEmpty()) continue;
            sb.append("— ").append(c.trim()).append("\n\n");
            used += c.length();
        }
        return sb.toString().trim();
    }
}
