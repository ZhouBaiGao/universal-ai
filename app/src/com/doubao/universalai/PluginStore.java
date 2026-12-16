package com.doubao.universalai;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 自定义插件（= 用户自己定义的模式：名字 + 系统提示词），存本地 */
public class PluginStore {

    private final SharedPreferences sp;

    public PluginStore(Context c) {
        sp = c.getSharedPreferences("universal_ai_plugins", Context.MODE_PRIVATE);
    }

    public List<String[]> all() {
        List<String[]> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp.getString("list", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new String[]{o.optString("name"), o.optString("prompt")});
            }
        } catch (Exception ignore) { }
        return out;
    }

    public void add(String name, String prompt) {
        List<String[]> l = all();
        l.add(new String[]{name.trim(), prompt.trim()});
        persist(l);
    }

    public void remove(int index) {
        List<String[]> l = all();
        if (index >= 0 && index < l.size()) {
            l.remove(index);
            persist(l);
        }
    }

    private void persist(List<String[]> l) {
        JSONArray arr = new JSONArray();
        try {
            for (String[] p : l) {
                JSONObject o = new JSONObject();
                o.put("name", p[0]);
                o.put("prompt", p[1]);
                arr.put(o);
            }
        } catch (Exception ignore) { }
        sp.edit().putString("list", arr.toString()).apply();
    }
}
