package com.doubao.universalai;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;

/** 本地多会话存储：filesDir/sessions/&lt;id&gt;.json */
public class SessionStore {

    private final File dir;

    public SessionStore(Context c) {
        dir = new File(c.getFilesDir(), "sessions");
        if (!dir.exists()) dir.mkdirs();
    }

    public String newId() {
        return "s" + System.currentTimeMillis();
    }

    public void save(String id, String title, List<String[]> transcript) {
        try {
            JSONArray arr = new JSONArray();
            for (String[] m : transcript) {
                JSONObject o = new JSONObject();
                o.put("r", m[0]);
                o.put("t", m[1] == null ? "" : m[1]);
                arr.put(o);
            }
            JSONObject root = new JSONObject();
            root.put("title", title == null ? "" : title);
            root.put("time", System.currentTimeMillis());
            root.put("messages", arr);
            File f = new File(dir, id + ".json");
            FileOutputStream fos = new FileOutputStream(f);
            fos.write(root.toString().getBytes("UTF-8"));
            fos.close();
        } catch (Exception ignore) { }
    }

    public List<String[]> load(String id) {
        List<String[]> out = new ArrayList<String[]>();
        try {
            File f = new File(dir, id + ".json");
            if (!f.exists()) return out;
            JSONObject root = new JSONObject(read(f));
            JSONArray arr = root.optJSONArray("messages");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new String[]{o.optString("r", "user"), o.optString("t", ""), null});
            }
        } catch (Exception ignore) { }
        return out;
    }

    public String title(String id) {
        try {
            File f = new File(dir, id + ".json");
            if (!f.exists()) return "";
            return new JSONObject(read(f)).optString("title", "");
        } catch (Exception e) {
            return "";
        }
    }

    /** 返回 {id, 标题, 时间} 的列表，最近的在前 */
    public List<String[]> list() {
        List<String[]> out = new ArrayList<String[]>();
        File[] fs = dir.listFiles();
        if (fs == null) return out;
        Arrays.sort(fs, new Comparator<File>() {
            @Override public int compare(File a, File b) {
                return Long.compare(b.lastModified(), a.lastModified());
            }
        });
        SimpleDateFormat fmt = new SimpleDateFormat("MM-dd HH:mm");
        for (File f : fs) {
            String name = f.getName();
            if (!name.endsWith(".json")) continue;
            String id = name.substring(0, name.length() - 5);
            String t = title(id);
            if (t == null || t.trim().isEmpty()) t = "（未命名对话）";
            out.add(new String[]{id, t, fmt.format(new Date(f.lastModified()))});
        }
        return out;
    }

    public void remove(String id) {
        File f = new File(dir, id + ".json");
        if (f.exists()) f.delete();
    }

    private static String read(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return new String(bo.toByteArray(), "UTF-8");
    }
}
