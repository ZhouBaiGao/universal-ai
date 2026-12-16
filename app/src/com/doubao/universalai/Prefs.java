package com.doubao.universalai;

import android.content.Context;
import android.content.SharedPreferences;

public class Prefs {
    private final SharedPreferences sp;

    public Prefs(Context c) {
        sp = c.getSharedPreferences("universal_ai", Context.MODE_PRIVATE);
    }

    public String baseUrl() { return sp.getString("base_url", "https://api.openai.com/v1"); }
    public String apiKey() { return sp.getString("api_key", ""); }
    public String chatModel() { return sp.getString("chat_model", "gpt-4o-mini"); }
    public String imageModel() { return sp.getString("image_model", "gpt-image-1"); }
    public boolean stream() { return sp.getBoolean("stream", true); }

    // 看图通道（可留空，留空则复用上面的接口和密钥）
    public String visionBase() { return sp.getString("vision_base", ""); }
    public String visionKey() { return sp.getString("vision_key", ""); }
    public String visionModel() { return sp.getString("vision_model", ""); }

    public void save(String base, String key, String chatModel, String imageModel, boolean stream) {
        sp.edit().putString("base_url", base)
                .putString("api_key", key)
                .putString("chat_model", chatModel)
                .putString("image_model", imageModel)
                .putBoolean("stream", stream)
                .apply();
    }

    public void saveVision(String base, String key, String model) {
        sp.edit().putString("vision_base", base)
                .putString("vision_key", key)
                .putString("vision_model", model)
                .apply();
    }
}
