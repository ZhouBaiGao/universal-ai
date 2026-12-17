package com.doubao.universalai;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import android.util.Base64;
import java.util.List;

/**
 * 极简 OpenAI 兼容客户端：聊天（可选流式）+ 文生图。
 * 不依赖任何第三方库，只用 HttpURLConnection。
 */
public class ApiClient {

    public interface ChatCallback {
        void onDelta(String text);
        void onFinish(String full);
        void onError(String message);
    }

    public interface TextCallback {
        void onText(String text);
        void onError(String message);
    }

    public interface ImageCallback {
        void onImage(byte[] bytes);
        void onError(String message);
    }

    private volatile boolean cancelled = false;

    public void cancel() { cancelled = true; }

    private static String endpoint(String base, String path) {
        String b = base == null ? "" : base.trim();
        if (b.isEmpty()) b = "https://api.openai.com/v1";
        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        if (b.endsWith("/chat/completions") || b.endsWith("/images/generations")) return b;
        if (b.endsWith("/openai")) return b;                      // pollinations 免密钥端
        if (b.contains("pollinations")) return b + "/openai";      // 只填域名时补全
        if (b.matches(".*/v[0-9]+$")) return b + path;   // 智谱 /v4、OpenAI /v1 都走这里
        return b + "/v1" + path;
    }

    private HttpURLConnection open(String url, String key, int connectMs, int readMs) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(connectMs);
        c.setReadTimeout(readMs);
        c.setRequestMethod("POST");
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        c.setRequestProperty("Accept", "text/event-stream, application/json");
        if (key != null && !key.trim().isEmpty()) {
            c.setRequestProperty("Authorization", "Bearer " + key.trim());
        }
        c.setDoOutput(true);
        return c;
    }

    /** 聊天：messages 为 [{role, content}, ...] */
    public void chat(final String baseUrl, final String key, final String model,
                     final List<String[]> messages, final double temperature,
                     final boolean useStream, final ChatCallback cb) {
        cancelled = false;
        new Thread(new Runnable() {
            @Override public void run() {
                HttpURLConnection c = null;
                try {
                    JSONObject body = new JSONObject();
                    body.put("model", model);
                    JSONArray arr = new JSONArray();
                    for (String[] m : messages) {
                        JSONObject o = new JSONObject();
                        o.put("role", m[0]);
                        String img = (m.length > 2) ? m[2] : null;
                        if (img != null && !img.isEmpty() && "user".equals(m[0])) {
                            JSONArray parts = new JSONArray();
                            JSONObject txt = new JSONObject();
                            txt.put("type", "text");
                            txt.put("text", m[1] == null ? "" : m[1]);
                            parts.put(txt);
                            JSONObject ip = new JSONObject();
                            ip.put("type", "image_url");
                            JSONObject iu = new JSONObject();
                            iu.put("url", "data:image/jpeg;base64," + img);
                            ip.put("image_url", iu);
                            parts.put(ip);
                            o.put("content", parts);
                        } else {
                            o.put("content", m[1] == null ? "" : m[1]);
                        }
                        arr.put(o);
                    }
                    body.put("messages", arr);
                    body.put("temperature", temperature);
                    body.put("stream", useStream);

                    c = open(endpoint(baseUrl, "/chat/completions"), key, 20000, 180000);
                    byte[] payload = body.toString().getBytes("UTF-8");
                    c.setFixedLengthStreamingMode(payload.length);
                    OutputStream os = c.getOutputStream();
                    os.write(payload);
                    os.flush();
                    os.close();

                    int code = c.getResponseCode();
                    if (code < 200 || code >= 300) {
                        String err = readAll(c.getErrorStream());
                        cb.onError("HTTP " + code + "\n" + shortErr(err));
                        return;
                    }

                    String ctype = c.getContentType();
                    boolean maybeSse = ctype == null || ctype.contains("event-stream");

                    BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
                    StringBuilder body2 = new StringBuilder();
                    StringBuilder full = new StringBuilder();
                    boolean gotSse = false;
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (cancelled) break;
                        if (line.startsWith("data:")) {
                            gotSse = true;
                            String d = line.substring(5).trim();
                            if (d.equals("[DONE]")) break;
                            if (d.isEmpty()) continue;
                            try {
                                JSONObject o = new JSONObject(d);
                                JSONArray ch = o.optJSONArray("choices");
                                if (ch == null || ch.length() == 0) continue;
                                JSONObject c0 = ch.getJSONObject(0);
                                JSONObject delta = c0.optJSONObject("delta");
                                String piece = null;
                                if (delta != null) piece = delta.optString("content", "");
                                if (piece == null || piece.isEmpty()) {
                                    JSONObject msg = c0.optJSONObject("message");
                                    if (msg != null) piece = msg.optString("content", "");
                                }
                                if (piece != null && !piece.isEmpty()) {
                                    full.append(piece);
                                    cb.onDelta(piece);
                                }
                            } catch (Exception ignore) { }
                        } else if (maybeSse) {
                            if (!line.trim().isEmpty()) body2.append(line).append('\n');
                        } else {
                            body2.append(line).append('\n');
                        }
                    }
                    br.close();

                    if (!gotSse && full.length() == 0) {
                        // 服务端没走 SSE，整体解析
                        JSONObject o = new JSONObject(body2.toString());
                        JSONArray ch = o.optJSONArray("choices");
                        if (ch == null || ch.length() == 0) {
                            cb.onError("返回里没有 choices 字段：\n" + shortErr(body2.toString()));
                            return;
                        }
                        JSONObject m = ch.getJSONObject(0).optJSONObject("message");
                        String txt;
                        if (m == null) {
                            txt = ch.getJSONObject(0).optString("text", "");
                        } else {
                            Object cObj = m.opt("content");
                            if (cObj instanceof JSONArray) {
                                StringBuilder sb = new StringBuilder();
                                JSONArray pa = (JSONArray) cObj;
                                for (int k = 0; k < pa.length(); k++) {
                                    JSONObject pk = pa.optJSONObject(k);
                                    if (pk != null && pk.has("text")) sb.append(pk.optString("text"));
                                }
                                txt = sb.toString();
                            } else {
                                txt = m.optString("content", "");
                            }
                        }
                        full.append(txt);
                        cb.onDelta(txt);
                    }
                    cb.onFinish(full.toString());
                } catch (Exception e) {
                    if (!cancelled) cb.onError(e.getClass().getSimpleName() + ": " + e.getMessage());
                    else cb.onFinish("");
                } finally {
                    if (c != null) c.disconnect();
                }
            }
        }).start();
    }

    /** 文生图：返回图片字节（URL 或 b64 都支持） */
    /** 免密钥看图：OCR.space 公共演示 key，抽出图里的文字（中英文） */
    public void ocr(final byte[] img, final TextCallback cb) {
        new Thread(new Runnable() {
            @Override public void run() {
                HttpURLConnection c = null;
                try {
                    String boundary = "----ocr" + System.currentTimeMillis();
                    c = (HttpURLConnection) new URL("https://api.ocr.space/parse/image").openConnection();
                    c.setConnectTimeout(20000);
                    c.setReadTimeout(120000);
                    c.setRequestMethod("POST");
                    c.setDoOutput(true);
                    c.setRequestProperty("apikey", "helloworld");
                    c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
                    OutputStream os = c.getOutputStream();
                    os.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"language\"\r\n\r\nchs\r\n")
                            .getBytes("UTF-8"));
                    os.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"OCREngine\"\r\n\r\n2\r\n")
                            .getBytes("UTF-8"));
                    os.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"scale\"\r\n\r\ntrue\r\n")
                            .getBytes("UTF-8"));
                    os.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"image.png\"\r\n"
                            + "Content-Type: image/png\r\n\r\n").getBytes("UTF-8"));
                    os.write(img);
                    os.write(("\r\n--" + boundary + "--\r\n").getBytes("UTF-8"));
                    os.flush();
                    os.close();

                    int code = c.getResponseCode();
                    String body = readAll(code >= 400 ? c.getErrorStream() : c.getInputStream());
                    if (code >= 400) { cb.onError("HTTP " + code); return; }
                    JSONObject root = new JSONObject(body);
                    if (root.optBoolean("IsErroredOnProcessing", false)) {
                        cb.onError(root.optString("ErrorMessage", "识别失败"));
                        return;
                    }
                    JSONArray arr = root.optJSONArray("ParsedResults");
                    StringBuilder sb = new StringBuilder();
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            sb.append(arr.getJSONObject(i).optString("ParsedText", ""));
                        }
                    }
                    String text = sb.toString().trim();
                    if (text.isEmpty()) cb.onError("图里没找到文字");
                    else cb.onText(text);
                } catch (Exception e) {
                    cb.onError("" + e.getMessage());
                } finally {
                    if (c != null) c.disconnect();
                }
            }
        }).start();
    }

    /** 免密钥文生图：image.pollinations.ai 直接 GET 出图 */
    public void keylessImage(final String prompt, final int w, final int h, final ImageCallback cb) {
        cancelled = false;
        new Thread(new Runnable() {
            @Override public void run() {
                HttpURLConnection c = null;
                try {
                    String p = java.net.URLEncoder.encode(prompt, "UTF-8");
                    String url = "https://image.pollinations.ai/prompt/" + p
                            + "?width=" + w + "&height=" + h + "&nologo=true&model=flux";
                    c = (HttpURLConnection) new URL(url).openConnection();
                    c.setConnectTimeout(20000);
                    c.setReadTimeout(180000);
                    int code = c.getResponseCode();
                    if (code >= 400) { cb.onError("HTTP " + code); return; }
                    cb.onImage(readBytes(c.getInputStream()));
                } catch (Exception e) {
                    cb.onError("" + e.getMessage());
                } finally {
                    if (c != null) c.disconnect();
                }
            }
        }).start();
    }

    private static byte[] readBytes(InputStream is) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
        is.close();
        return bo.toByteArray();
    }

    public void image(final String baseUrl, final String key, final String model,
                      final String prompt, final String size, final ImageCallback cb) {
        cancelled = false;
        new Thread(new Runnable() {
            @Override public void run() {
                HttpURLConnection c = null;
                try {
                    JSONObject body = new JSONObject();
                    body.put("model", model);
                    body.put("prompt", prompt);
                    body.put("n", 1);
                    body.put("size", size);
                    c = open(endpoint(baseUrl, "/images/generations"), key, 20000, 240000);
                    byte[] payload = body.toString().getBytes("UTF-8");
                    c.setFixedLengthStreamingMode(payload.length);
                    OutputStream os = c.getOutputStream();
                    os.write(payload);
                    os.flush();
                    os.close();

                    int code = c.getResponseCode();
                    String text = readAll(code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream());
                    if (code < 200 || code >= 300) {
                        cb.onError("HTTP " + code + "\n" + shortErr(text));
                        return;
                    }
                    JSONObject o = new JSONObject(text);
                    JSONArray data = o.optJSONArray("data");
                    if (data == null || data.length() == 0) {
                        cb.onError("返回里没有 data：\n" + shortErr(text));
                        return;
                    }
                    JSONObject d0 = data.getJSONObject(0);
                    String b64 = d0.optString("b64_json", "");
                    if (!b64.isEmpty()) {
                        cb.onImage(Base64.decode(b64, Base64.DEFAULT));
                        return;
                    }
                    String url = d0.optString("url", "");
                    if (!url.isEmpty()) {
                        cb.onImage(download(url));
                        return;
                    }
                    cb.onError("返回里既没有 b64_json 也没有 url");
                } catch (Exception e) {
                    cb.onError(e.getClass().getSimpleName() + ": " + e.getMessage());
                } finally {
                    if (c != null) c.disconnect();
                }
            }
        }).start();
    }


    /** 语音转文字：POST /audio/transcriptions（multipart，OpenAI 兼容） */
    public void transcribe(final String baseUrl, final String key, final String model,
                           final byte[] audio, final String fileName,
                           final TextCallback cb) {
        cancelled = false;
        new Thread(new Runnable() {
            @Override public void run() {
                HttpURLConnection c = null;
                try {
                    String url = endpoint(baseUrl, "/audio/transcriptions");
                    String boundary = "----uai" + System.currentTimeMillis();
                    c = open(url, key, 15000, 120000);
                    c.setRequestMethod("POST");
                    c.setDoOutput(true);
                    c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
                    OutputStream os = c.getOutputStream();
                    String head1 = "--" + boundary + "\r\n"
                            + "Content-Disposition: form-data; name=\"model\"\r\n\r\n"
                            + model + "\r\n";
                    os.write(head1.getBytes("UTF-8"));
                    String head2 = "--" + boundary + "\r\n"
                            + "Content-Disposition: form-data; name=\"file\"; filename=\"" + fileName + "\"\r\n"
                            + "Content-Type: audio/mp4\r\n\r\n";
                    os.write(head2.getBytes("UTF-8"));
                    os.write(audio);
                    os.write(("\r\n--" + boundary + "--\r\n").getBytes("UTF-8"));
                    os.flush();
                    os.close();

                    int code = c.getResponseCode();
                    InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
                    final String body = readAll(is);
                    if (code >= 400) {
                        cb.onError("HTTP " + code + " " + shortErr(body));
                        return;
                    }
                    String text = "";
                    try {
                        text = new JSONObject(body).optString("text", "");
                    } catch (Exception e) {
                        text = body;
                    }
                    if (text == null || text.trim().isEmpty()) {
                        cb.onError("没识别到内容");
                    } else {
                        cb.onText(text.trim());
                    }
                } catch (Exception e) {
                    cb.onError("" + e.getMessage());
                } finally {
                    if (c != null) c.disconnect();
                }
            }
        }).start();
    }

    private static byte[] download(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(120000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0");
        InputStream is = c.getInputStream();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        is.close();
        c.disconnect();
        return bos.toByteArray();
    }

    private static String readAll(InputStream is) {
        if (is == null) return "";
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            is.close();
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    private static String shortErr(String s) {
        if (s == null) return "";
        s = s.trim();
        return s.length() > 600 ? s.substring(0, 600) + "…" : s;
    }
}
