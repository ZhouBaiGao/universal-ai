package com.doubao.universalai;

import android.Manifest;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.text.TextUtils;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    private static final String[][] BUILTIN = {
            {"通用", "你是一个全能助手，回答要准确、简洁、直接给结论，必要时给步骤。"},
            {"写作", "你是中文写作高手。按用户要求直接产出成稿，不要解释写作思路，不要空话。"},
            {"翻译", "你是专业翻译。中英互译地道自然，只输出译文；用户要解释时才补充。"},
            {"代码", "你是资深程序员。给可直接运行的代码，并简要说明关键点与依赖。"},
            {"软件", "你是全栈工程师。用户说要做什么软件，你直接给出：项目结构树、每个文件的作用、关键文件的完整代码、运行/打包步骤。不要只给思路。"},
            {"解题", "你是耐心的老师。分步骤讲解，最后给答案，步骤要能照着算。"},
            {"做饭", "你是中餐厨师。给具体用量、火候、时间，按步骤写，别写废话。"},
            {"制图", "你是图表与结构图专家。用 Mermaid 语法输出图（flowchart / sequenceDiagram / classDiagram / erDiagram / gantt 任选合适的），放在 mermaid 代码块里，代码块前后各一句话说明。"},
            {"绘图", "绘图模式：把用户描述改写成高质量的 AI 绘图提示词，然后直接出图。"}
    };

    private static final int REQ_PICK_IMAGE = 1001;
    private static final int REQ_TAKE_PHOTO = 1002;
    private static final int REQ_PICK_FILE = 1003;
    private static final int REQ_PERM_CAMERA = 1004;
    private static final int REQ_PERM_MIC = 1005;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ApiClient api = new ApiClient();
    private KnowledgeStore kb;
    private SessionStore sessions;
    private String sessionId = null;
    private final List<String[]> transcript = new ArrayList<>();
    private String lastAnswer = "";

    private Prefs prefs;
    private PluginStore plugins;
    private LinearLayout chatList;
    private ScrollView chatScroll;
    private EditText input;
    private TextView sendBtn;
    private TextView modeLabel;
    private TextView voiceBtn;
    private TextView ttsBtn;
    private LinearLayout chipBar;
    private LinearLayout attachBar;
    private TextView attachLabel;

    private final List<String[]> modes = new ArrayList<>();
    private final List<String[]> history = new ArrayList<>();
    private int mode = 0;
    private boolean busy = false;

    private String pendingImage = null;
    private String pendingFileText = null;
    private String pendingFileName = null;
    private Uri cameraOutputUri = null;

    private MediaRecorder recorder;      // 云端语音识别用
    private boolean recording = false;
    private java.io.File recFile = null;

    private SpeechRecognizer recognizer;
    private boolean listening = false;

    private TextToSpeech tts;
    private boolean ttsReady = false;
    private boolean speakReply = false;
    private boolean voiceLoop = false;        // 语音对话模式：听→答→读→再听
    private boolean speaking = false;

    private static final String CRASH_FILE = "last_crash.txt";

    private void installCrashHandler() {
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                try {
                    java.io.StringWriter sw = new java.io.StringWriter();
                    e.printStackTrace(new java.io.PrintWriter(sw));
                    java.io.FileOutputStream fos = openFileOutput(CRASH_FILE, MODE_PRIVATE);
                    fos.write((e.toString() + "\n\n" + sw.toString()).getBytes("UTF-8"));
                    fos.close();
                } catch (Throwable ignore) { }
                if (prev != null) prev.uncaughtException(t, e);
            }
        });
    }

    private void showLastCrash() {
        try {
            java.io.FileInputStream in = openFileInput(CRASH_FILE);
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            final String txt = new String(bo.toByteArray(), "UTF-8");
            deleteFile(CRASH_FILE);
            if (txt.isEmpty()) return;
            new android.app.AlertDialog.Builder(this)
                    .setTitle("上次闪退的原因")
                    .setMessage(txt.length() > 1500 ? txt.substring(0, 1500) : txt)
                    .setPositiveButton("知道了", null)
                    .show();
        } catch (Exception ignore) { }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        installCrashHandler();
        prefs = new Prefs(this);
        plugins = new PluginStore(this);
        kb = new KnowledgeStore(this);
        sessions = new SessionStore(this);
        sessionId = sessions.newId();
        loadModes();
        initTts();
        setContentView(buildUi());
        showLastCrash();
        autoHealConfig();
        if (prefs.apiKey().trim().isEmpty() && !keyless()) {
            ui.postDelayed(new Runnable() {
                @Override public void run() {
                    startActivity(new Intent(MainActivity.this, SettingsActivity.class));
                }
            }, 400);
        }
    }

    private void initTts() {
        tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() {
            @Override public void onInit(int status) {
                if (status == TextToSpeech.SUCCESS) {
                    int r = tts.setLanguage(Locale.SIMPLIFIED_CHINESE);
                    ttsReady = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED;
                    tts.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                        @Override public void onStart(String id) { speaking = true; }
                        @Override public void onDone(String id) {
                            speaking = false;
                            ui.post(new Runnable() { @Override public void run() {
                                if (voiceLoop) startVoice();
                            }});
                        }
                        @Override public void onError(String id) {
                            speaking = false;
                            ui.post(new Runnable() { @Override public void run() {
                                if (voiceLoop) startVoice();
                            }});
                        }
                    });
                }
            }
        });
    }

    private void loadModes() {
        modes.clear();
        for (String[] m : BUILTIN) modes.add(m);
        for (String[] p : plugins.all()) {
            if (p[0] == null || p[1] == null) continue;
            modes.add(new String[]{p[0], p[1]});
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        int before = modes.size();
        loadModes();
        if (before != modes.size() && chipBar != null) rebuildChips();
        if (mode >= modes.size()) mode = 0;
        if (modeLabel != null) modeLabel.setText(modes.get(mode)[0] + " 模式");
    }

    // ---------------- UI ----------------

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 10));

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView title = Ui.text(this, "万能 AI", 20, Ui.TEXT);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        modeLabel = Ui.text(this, modes.get(mode)[0] + " 模式", 12, Ui.SUB);
        titleBox.addView(title);
        titleBox.addView(modeLabel);
        bar.addView(titleBox);

        ttsBtn = iconButton("朗读关", new View.OnClickListener() {
            @Override public void onClick(View v) {
                speakReply = !speakReply;
                ttsBtn.setText(speakReply ? "朗读开" : "朗读关");
                ttsBtn.setTextColor(speakReply ? 0xFF12A150 : Ui.PRIMARY);
                if (!ttsReady && speakReply) {
                    Toast.makeText(MainActivity.this, "这台手机可能没装中文语音引擎", Toast.LENGTH_LONG).show();
                }
            }
        });
        bar.addView(ttsBtn);

        bar.addView(iconButton("会话", new View.OnClickListener() {
            @Override public void onClick(View v) { showSessions(); }
        }));
        bar.addView(iconButton("清空", new View.OnClickListener() {
            @Override public void onClick(View v) {
                history.clear();
                transcript.clear();
                chatList.removeAllViews();
                sessions.save(sessionId, "（已清空）", transcript);
                addSystemHint("已清空对话。");
            }
        }));
        bar.addView(iconButton("设置", new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, SettingsActivity.class));
            }
        }));
        root.addView(bar);

        View divider = new View(this);
        divider.setBackgroundColor(Ui.LINE);
        divider.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 1)));
        root.addView(divider);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        chipBar = new LinearLayout(this);
        chipBar.setOrientation(LinearLayout.HORIZONTAL);
        chipBar.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 6));
        hs.addView(chipBar);
        root.addView(hs);
        rebuildChips();

        chatScroll = new ScrollView(this);
        chatScroll.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        chatScroll.setFillViewport(true);
        chatList = new LinearLayout(this);
        chatList.setOrientation(LinearLayout.VERTICAL);
        chatList.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 16));
        chatScroll.addView(chatList);
        root.addView(chatScroll);

        attachBar = new LinearLayout(this);
        attachBar.setOrientation(LinearLayout.HORIZONTAL);
        attachBar.setGravity(Gravity.CENTER_VERTICAL);
        attachBar.setVisibility(View.GONE);
        attachBar.setBackgroundColor(0xFFEFF4FF);
        attachBar.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        attachLabel = Ui.text(this, "", 13, Ui.PRIMARY);
        attachLabel.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        attachBar.addView(attachLabel);
        attachBar.addView(iconButton("移除", new View.OnClickListener() {
            @Override public void onClick(View v) { clearAttachment(); }
        }));
        root.addView(attachBar);

        HorizontalScrollView funcHs = new HorizontalScrollView(this);
        funcHs.setHorizontalScrollBarEnabled(false);
        LinearLayout funcRow = new LinearLayout(this);
        funcRow.setOrientation(LinearLayout.HORIZONTAL);
        funcRow.setBackgroundColor(Ui.CARD);
        funcRow.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 2));

        voiceBtn = funcChip("🎤 语音", new View.OnClickListener() {
            @Override public void onClick(View v) { toggleVoice(); }
        });
        funcRow.addView(voiceBtn);
        funcRow.addView(funcChip("拍照", new View.OnClickListener() {
            @Override public void onClick(View v) { takePhoto(); }
        }));
        funcRow.addView(funcChip("图片", new View.OnClickListener() {
            @Override public void onClick(View v) { pickImage(); }
        }));
        funcRow.addView(funcChip("文件", new View.OnClickListener() {
            @Override public void onClick(View v) { pickFile(); }
        }));
        funcRow.addView(funcChip("电话", new View.OnClickListener() {
            @Override public void onClick(View v) { phone(); }
        }));
        funcRow.addView(funcChip("存为PPT", new View.OnClickListener() {
            @Override public void onClick(View v) { exportPpt(); }
        }));
        funcRow.addView(funcChip("存为文档", new View.OnClickListener() {
            @Override public void onClick(View v) { exportChoose(); }
        }));
        funcRow.addView(funcChip("导出工程", new View.OnClickListener() {
            @Override public void onClick(View v) { exportProject(); }
        }));
        funcRow.addView(funcChip("知识库", new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, KnowledgeActivity.class));
            }
        }));
        funcHs.addView(funcRow);
        root.addView(funcHs);

        LinearLayout inputBar = new LinearLayout(this);
        inputBar.setOrientation(LinearLayout.HORIZONTAL);
        inputBar.setGravity(Gravity.BOTTOM);
        inputBar.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 14));
        inputBar.setBackgroundColor(Ui.CARD);

        input = new EditText(this);
        input.setHint("说点什么…");
        input.setTextSize(15);
        input.setTextColor(Ui.TEXT);
        input.setHintTextColor(Ui.SUB);
        input.setGravity(Gravity.TOP);
        input.setMinLines(1);
        input.setMaxLines(5);
        input.setBackground(Ui.round(Ui.BG, 14, this));
        input.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        ip.rightMargin = Ui.dp(this, 8);
        input.setLayoutParams(ip);
        inputBar.addView(input);

        sendBtn = new TextView(this);
        sendBtn.setText("发送");
        sendBtn.setTextSize(15);
        sendBtn.setTextColor(Color.WHITE);
        sendBtn.setGravity(Gravity.CENTER);
        sendBtn.setPadding(Ui.dp(this, 20), Ui.dp(this, 12), Ui.dp(this, 20), Ui.dp(this, 12));
        sendBtn.setBackground(Ui.round(Ui.PRIMARY, 14, this));
        sendBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (busy) stop(); else send();
            }
        });
        inputBar.addView(sendBtn);
        root.addView(inputBar);

        addSystemHint("点「🎤 语音」说话，识别完自动发送；想在回答时开口读，先点右上角「朗读关」打开。\n"
                + "图片／拍照要模型支持看图（gpt-4o、qwen-vl 等）；文件支持 txt、md、json、csv、代码。");
        return root;
    }

    private TextView iconButton(String label, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(13);
        t.setTextColor(Ui.PRIMARY);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        t.setOnClickListener(l);
        return t;
    }

    private TextView funcChip(String label, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(13);
        t.setTextColor(Ui.TEXT);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8));
        t.setBackground(Ui.roundStroke(Ui.BG, Ui.LINE, 14, this));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.rightMargin = Ui.dp(this, 8);
        t.setLayoutParams(p);
        t.setOnClickListener(l);
        return t;
    }

    private void rebuildChips() {
        if (chipBar == null) return;
        chipBar.removeAllViews();
        for (int i = 0; i < modes.size(); i++) {
            final int idx = i;
            final TextView chip = new TextView(this);
            chip.setText(modes.get(i)[0]);
            chip.setTextSize(13);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(Ui.dp(this, 14), Ui.dp(this, 7), Ui.dp(this, 14), Ui.dp(this, 7));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cp.rightMargin = Ui.dp(this, 8);
            chip.setLayoutParams(cp);
            styleChip(chip, i == mode);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    mode = idx;
                    for (int j = 0; j < chipBar.getChildCount(); j++) {
                        styleChip((TextView) chipBar.getChildAt(j), j == mode);
                    }
                    modeLabel.setText(modes.get(mode)[0] + " 模式");
                }
            });
            chipBar.addView(chip);
        }
    }

    private void styleChip(TextView chip, boolean active) {
        chip.setTextColor(active ? Color.WHITE : Ui.TEXT);
        chip.setBackground(active ? Ui.round(Ui.PRIMARY, 16, this)
                : Ui.roundStroke(Ui.CARD, Ui.LINE, 16, this));
    }

    private void addSystemHint(String s) {
        TextView t = Ui.text(this, s, 12, Ui.SUB);
        t.setPadding(Ui.dp(this, 16), Ui.dp(this, 2), Ui.dp(this, 16), Ui.dp(this, 10));
        chatList.addView(t);
        scrollBottom();
    }

    private void addBubble(boolean user, String text) {
        chatList.addView(Ui.bubble(this, user, text));
        scrollBottom();
    }

    private void scrollBottom() {
        chatScroll.post(new Runnable() {
            @Override public void run() { chatScroll.fullScroll(View.FOCUS_DOWN); }
        });
    }

    private void setBusy(boolean v) {
        busy = v;
        sendBtn.setText(v ? "停止" : "发送");
        sendBtn.setBackground(Ui.round(v ? 0xFFE0453C : Ui.PRIMARY, 14, this));
    }

    // ---------------- 语音 ----------------

    private void toggleVoice() {
        // 正在朗读 -> 直接打断，开始听
        if (speaking) {
            if (tts != null) tts.stop();
            speaking = false;
            voiceLoop = true;
            startVoice();
            return;
        }
        if (voiceLoop) {            // 关掉对话模式
            voiceLoop = false;
            if (tts != null) tts.stop();
            stopVoice();
            setVoiceState(false, "🎤 语音");
            return;
        }
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_PERM_MIC);
            return;
        }
        voiceLoop = true;
        if (!speakReply) {           // 对话模式默认开朗读
            speakReply = true;
            if (ttsBtn != null) {
                ttsBtn.setText("朗读开");
                ttsBtn.setTextColor(0xFF12A150);
            }
        }
        if (busy) stop();
        startVoice();
    }

    private String asrKey() {
        String k = prefs.asrKey().trim();
        return k.isEmpty() ? prefs.apiKey().trim() : k;
    }

    private String asrBase() {
        String b = prefs.asrBase().trim();
        if (b.isEmpty() || (prefs.asrKey().trim().isEmpty() && !prefs.apiKey().trim().isEmpty())) {
            return prefs.baseUrl();
        }
        return b;
    }

    private void startVoice() {
        if (recording) { stopRecordAndSend(); return; }
        if (!asrKey().isEmpty()) { beginRecord(); return; }
        startSystemVoice();
    }

    private void beginRecord() {
        try {
            recFile = new java.io.File(getCacheDir(), "voice_" + System.currentTimeMillis() + ".m4a");
            recorder = new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioSamplingRate(16000);
            recorder.setAudioChannels(1);
            recorder.setAudioEncodingBitRate(32000);
            recorder.setOutputFile(recFile.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            recording = true;
            setVoiceState(true, "录音中…点结束");
        } catch (Exception e) {
            releaseRecorder();
            Toast.makeText(this, "录音启动失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void stopRecordAndSend() {
        if (recorder == null) { recording = false; return; }
        try { recorder.stop(); } catch (Exception ignore) { }
        releaseRecorder();
        recording = false;
        setVoiceState(false, "🎤 语音");
        if (recFile == null || !recFile.exists() || recFile.length() < 800) {
            Toast.makeText(this, "太短了，没录到声音", Toast.LENGTH_SHORT).show();
            if (voiceLoop) ui.postDelayed(new Runnable() { @Override public void run() {
                if (voiceLoop) startVoice();
            }}, 600);
            return;
        }
        setVoiceState(true, "识别中…");
        byte[] data;
        try {
            java.io.FileInputStream in = new java.io.FileInputStream(recFile);
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            data = bo.toByteArray();
        } catch (Exception e) {
            Toast.makeText(this, "读录音失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
            return;
        }
        api.transcribe(asrBase(), asrKey(), prefs.asrModel(), data, "voice.m4a",
                new ApiClient.TextCallback() {
                    @Override public void onText(final String text) {
                        ui.post(new Runnable() { @Override public void run() {
                            setVoiceState(false, "🎤 语音");
                            input.setText(text);
                            input.setSelection(input.getText().length());
                            send();
                        }});
                    }
                    @Override public void onError(final String msg) {
                        ui.post(new Runnable() { @Override public void run() {
                            setVoiceState(false, "🎤 语音");
                            Toast.makeText(MainActivity.this, "语音识别失败：" + msg, Toast.LENGTH_LONG).show();
                        }});
                    }
                });
    }

    private void releaseRecorder() {
        if (recorder != null) {
            try { recorder.release(); } catch (Exception ignore) { }
            recorder = null;
        }
    }

    private void startSystemVoice() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "这台手机没有语音识别服务", Toast.LENGTH_LONG).show();
            return;
        }
        if (recognizer == null) recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) { setVoiceState(true, "听着…"); }
            @Override public void onBeginningOfSpeech() { }
            @Override public void onRmsChanged(float rmsdB) { }
            @Override public void onBufferReceived(byte[] buffer) { }
            @Override public void onEndOfSpeech() { setVoiceState(true, "识别中…"); }
            @Override public void onError(int error) {
                listening = false;
                setVoiceState(false, "🎤 语音");
                String m;
                switch (error) {
                    case SpeechRecognizer.ERROR_NO_MATCH: m = "没听清，再说一次"; break;
                    case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: m = "没检测到说话"; break;
                    case SpeechRecognizer.ERROR_NETWORK:
                    case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: m = "语音识别需要联网"; break;
                    case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: m = "没给麦克风权限"; break;
                    default: m = "识别失败（码 " + error + "）";
                }
                Toast.makeText(MainActivity.this, m, Toast.LENGTH_SHORT).show();
                if (voiceLoop) {
                    ui.postDelayed(new Runnable() { @Override public void run() {
                        if (voiceLoop) startVoice();
                    }}, 1200);
                }
            }
            @Override public void onResults(Bundle results) {
                listening = false;
                setVoiceState(false, "🎤 语音");
                ArrayList<String> r = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (r == null || r.isEmpty()) return;
                input.setText(r.get(0));
                input.setSelection(input.getText().length());
                send();
            }
            @Override public void onPartialResults(Bundle partial) {
                ArrayList<String> r = partial.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (r != null && !r.isEmpty()) input.setText(r.get(0));
            }
            @Override public void onEvent(int type, Bundle params) { }
        });
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN");
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        try {
            recognizer.startListening(i);
            listening = true;
            setVoiceState(true, "听着…");
        } catch (Exception e) {
            Toast.makeText(this, "启动语音失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void stopVoice() {
        if (recording) { stopRecordAndSend(); return; }
        if (recognizer != null) {
            try { recognizer.stopListening(); } catch (Exception ignore) { }
        }
        listening = false;
        setVoiceState(false, "🎤 语音");
    }

    private void setVoiceState(boolean on, String label) {
        if (!on && voiceLoop) label = "对话中";
        voiceBtn.setText(label);
        voiceBtn.setTextColor(on ? Color.WHITE : Ui.TEXT);
        voiceBtn.setBackground(on ? Ui.round(0xFFE0453C, 14, this)
                : Ui.roundStroke(Ui.BG, Ui.LINE, 14, this));
    }

    private void speak(String text) {
        if (!speakReply || tts == null || TextUtils.isEmpty(text)) return;
        String clean = text.replaceAll("```[\\s\\S]*?```", " 代码略 ")
                .replaceAll("[#*`>_~]", "")
                .replaceAll("\\n+", "。");
        if (clean.length() > 800) clean = clean.substring(0, 800);
        tts.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "reply");
    }

    // ---------------- 附件 ----------------

    private void setAttachment(String label, String image, String fileText, String fileName) {
        pendingImage = image;
        pendingFileText = fileText;
        pendingFileName = fileName;
        attachLabel.setText("已附加：" + label);
        attachBar.setVisibility(View.VISIBLE);
    }

    private void clearAttachment() {
        pendingImage = null;
        pendingFileText = null;
        pendingFileName = null;
        attachBar.setVisibility(View.GONE);
    }

    private void pickImage() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(Intent.createChooser(i, "选一张图片"), REQ_PICK_IMAGE);
    }

    private void pickFile() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("*/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(Intent.createChooser(i, "选一个文件"), REQ_PICK_FILE);
    }

    private void takePhoto() {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_PERM_CAMERA);
            return;
        }
        try {
            ContentValues cv = new ContentValues();
            cv.put("title", "ai_shot_" + System.currentTimeMillis());
            cv.put("mime_type", "image/jpeg");
            cameraOutputUri = getContentResolver().insert(
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
            Intent i = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE);
            if (cameraOutputUri != null) {
                i.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, cameraOutputUri);
            }
            startActivityForResult(i, REQ_TAKE_PHOTO);
        } catch (Exception e) {
            Toast.makeText(this, "打开相机失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void phone() {
        String number = extractNumber(input.getText().toString());
        Intent i = new Intent(Intent.ACTION_DIAL);
        if (number != null) i.setData(Uri.parse("tel:" + number));
        try {
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "没有可用的拨号程序", Toast.LENGTH_SHORT).show();
        }
    }

    private String extractNumber(String s) {
        if (s == null) return null;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isDigit(c) || c == '+' || c == '-' || c == ' ') sb.append(c);
        }
        String d = sb.toString().replace("-", "").replace(" ", "");
        if (d.replace("+", "").length() >= 5) return d;
        return null;
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] p, int[] g) {
        if (req == REQ_PERM_CAMERA) {
            if (g.length > 0 && g[0] == PackageManager.PERMISSION_GRANTED) takePhoto();
            else Toast.makeText(this, "没给相机权限", Toast.LENGTH_SHORT).show();
        } else if (req == REQ_PERM_MIC) {
            if (g.length > 0 && g[0] == PackageManager.PERMISSION_GRANTED) startVoice();
            else Toast.makeText(this, "没给麦克风权限", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK) return;
        if (req == REQ_PICK_IMAGE) {
            if (data != null && data.getData() != null) handleImageUri(data.getData());
        } else if (req == REQ_TAKE_PHOTO) {
            Uri uri = cameraOutputUri;
            if (uri == null && data != null) uri = data.getData();
            if (uri != null) handleImageUri(uri);
        } else if (req == REQ_PICK_FILE) {
            if (data != null && data.getData() != null) handleFileUri(data.getData());
        }
    }

    private void handleImageUri(Uri uri) {
        try {
            InputStream is = getContentResolver().openInputStream(uri);
            Bitmap bmp = BitmapFactory.decodeStream(is);
            if (is != null) is.close();
            if (bmp == null) {
                Toast.makeText(this, "读不出这张图", Toast.LENGTH_LONG).show();
                return;
            }
            if (keyless() && prefs.visionModel().trim().isEmpty()) {
                // 免密钥档没有视觉模型：先抽图里的文字，再交给大模型读
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                Bitmap.createScaledBitmap(bmp, Math.min(1400, bmp.getWidth()),
                        Math.max(1, bmp.getHeight() * Math.min(1400, bmp.getWidth()) / bmp.getWidth()), true)
                        .compress(Bitmap.CompressFormat.PNG, 100, bo);
                setAttachment("图片（正在识别文字…）", null, null, null);
                api.ocr(bo.toByteArray(), new ApiClient.TextCallback() {
                    @Override public void onText(final String text) {
                        ui.post(new Runnable() { @Override public void run() {
                            setAttachment("图片中的文字（免密钥模式只看文字）", null, text, "图片文字");
                        }});
                    }
                    @Override public void onError(final String msg) {
                        ui.post(new Runnable() { @Override public void run() {
                            clearAttachment();
                            Toast.makeText(MainActivity.this,
                                    "这张图没识出文字：" + msg + "\n免密钥档不认画面，只能认字", Toast.LENGTH_LONG).show();
                        }});
                    }
                });
                return;
            }
            String b64 = toJpegBase64(bmp);
            setAttachment("图片 " + bmp.getWidth() + "×" + bmp.getHeight()
                    + "，约 " + (b64.length() * 3 / 4 / 1024) + " KB", b64, null, null);
        } catch (Exception e) {
            Toast.makeText(this, "读取图片失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private String toJpegBase64(Bitmap src) {
        Bitmap bmp = src;
        int max = 1024;
        if (src.getWidth() > max || src.getHeight() > max) {
            float scale = Math.min((float) max / src.getWidth(), (float) max / src.getHeight());
            bmp = Bitmap.createScaledBitmap(src,
                    Math.max(1, (int) (src.getWidth() * scale)),
                    Math.max(1, (int) (src.getHeight() * scale)), true);
        }
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.JPEG, 82, bos);
        return Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
    }

    private void handleFileUri(Uri uri) {
        try {
            String name = uri.getLastPathSegment();
            String mime = getContentResolver().getType(uri);
            if (mime != null && mime.startsWith("image/")) {
                handleImageUri(uri);
                return;
            }
            String lower = name == null ? "" : name.toLowerCase();
            boolean isApk = lower.endsWith(".apk") || lower.endsWith(".apks")
                    || lower.endsWith(".xapk") || lower.endsWith(".so");
            byte[] data = FileTextExtractor.readAll(getContentResolver().openInputStream(uri),
                    isApk ? 80 * 1024 * 1024 : 3 * 1024 * 1024);
            if (lower.endsWith(".so") || lower.endsWith(".elf")) {
                String rep = ApkInspector.binaryStrings(data, name);
                setAttachment("二进制 " + (name == null ? "" : name) + "，" + rep.length() + " 字",
                        null, rep, name);
                return;
            }
            if (lower.endsWith(".apk") || lower.endsWith(".apks") || lower.endsWith(".xapk")) {
                String report = ApkInspector.inspect(data, name);
                setAttachment("APK " + (name == null ? "" : name) + "，" + report.length() + " 字报告",
                        null, report, name == null ? "apk" : name);
                return;
            }
            String text = FileTextExtractor.extract(name, mime, data);
            if (text == null || text.trim().isEmpty()) {
                Toast.makeText(this, FileTextExtractor.tip(name), Toast.LENGTH_LONG).show();
                return;
            }
            setAttachment("文件 " + (name == null ? "" : name) + "，" + text.length() + " 字",
                    null, text, name);
        } catch (Exception e) {
            Toast.makeText(this, "读取文件失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    // ---------------- 发送 ----------------

    private void send() {
        try {
            sendInner();
        } catch (Throwable t) {
            setBusy(false);
            addBubble(false, "发送出错：" + t);
        }
    }

    private void sendInner() {
        if (tts != null && speaking) { tts.stop(); speaking = false; }
        String typed = input.getText().toString().trim();
        String q = typed;
        if (pendingFileText != null) {
            q = (typed.isEmpty() ? "看看这个文件内容并帮我处理。" : typed)
                    + "\n\n【文件：" + (pendingFileName == null ? "未命名" : pendingFileName) + "】\n"
                    + pendingFileText;
        }
        final boolean hasImage = pendingImage != null;
        if (q.isEmpty() && !hasImage) return;
        showLastCrash();
        autoHealConfig();
        if (prefs.apiKey().trim().isEmpty() && !keyless()) {
            Toast.makeText(this, "先填 API 密钥", Toast.LENGTH_SHORT).show();
            startActivity(new Intent(this, SettingsActivity.class));
            return;
        }

        final String img = pendingImage;
        final String shown = q.isEmpty() ? "（图片）" : q;
        input.setText("");
        clearAttachment();
        hideKeyboard();

        if (hasImage) {
            chatList.addView(Ui.imageBubble(this, img, shown));
            scrollBottom();
        } else {
            addBubble(true, shown);
        }

        if (modes.get(mode)[0].equals("绘图") && !hasImage) {
            generateImage(q);
            return;
        }

        history.add(new String[]{"user", q, img});
        transcript.add(new String[]{"user", shown, null});
        saveSession();
        trimHistory();

        setBusy(true);
        final TextView bubble = appendStreamingBubble();
        final StringBuilder acc = new StringBuilder();

        String useBase = prefs.baseUrl(), useKey = prefs.apiKey(), useModel = prefs.chatModel();
        if (useModel == null || useModel.trim().isEmpty()) useModel = "openai-fast";
        if (useBase.toLowerCase().contains("pollinations")) {
            String m = useModel.trim().toLowerCase();
            // 匿名档只认 openai-fast；openai / gpt-oss 等别名服务端会报 Invalid model
            if (m.equals("openai") || m.equals("gpt-oss") || m.equals("gpt-oss-20b")
                    || m.equals("ovh-reasoning") || m.isEmpty()) {
                useModel = "openai-fast";
            }
        }
        if (hasImage && !prefs.visionModel().trim().isEmpty()) {
            useModel = prefs.visionModel().trim();
            if (!prefs.visionBase().trim().isEmpty()) useBase = prefs.visionBase().trim();
            if (!prefs.visionKey().trim().isEmpty()) useKey = prefs.visionKey().trim();
        }
        boolean useStream = !useBase.toLowerCase().contains("pollinations") && prefs.stream();
        api.chat(useBase, useKey, useModel, snapshot(q),
                0.7, useStream, new ApiClient.ChatCallback() {
                    @Override public void onDelta(final String text) {
                        ui.post(new Runnable() {
                            @Override public void run() {
                                acc.append(text);
                                bubble.setText(acc.toString());
                                scrollBottom();
                            }
                        });
                    }
                    @Override public void onFinish(final String full) {
                        ui.post(new Runnable() {
                            @Override public void run() {
                                String out = full.isEmpty() ? acc.toString() : full;
                                if (TextUtils.isEmpty(out.trim())) {
                                    bubble.setText("（没有返回内容，检查模型名或接口地址）");
                                } else {
                                    history.add(new String[]{"assistant", out, null});
                                    transcript.add(new String[]{"assistant", out, null});
                                    saveSession();
                                    lastAnswer = out;
                                    speak(out);
                                }
                                setBusy(false);
                            }
                        });
                    }
                    @Override public void onError(final String msg) {
                        ui.post(new Runnable() {
                            @Override public void run() {
                                String friendly = msg;
                                if (msg != null && msg.contains("FREE_LIMIT")) {
                                    friendly = "免费额度用完了（按 IP 限流）。\n"
                                            + "等几分钟再发，或换个网络（切流量/WiFi）就行。\n\n原始信息：\n" + msg;
                                } else if (msg != null && msg.contains("Invalid model")) {
                                    friendly = "模型名不对。免密钥档只认 openai-fast，"
                                            + "去设置点「免密钥直连」或者把模型名改成 openai-fast。\n\n" + msg;
                                }
                                bubble.setText("出错了：" + friendly);
                                bubble.setTextColor(0xFFD14343);
                                setBusy(false);
                            }
                        });
                    }
                });
    }

    // ---------------- 会话 ----------------

    private void saveSession() {
        if (sessionId == null) sessionId = sessions.newId();
        String title = "新对话";
        for (String[] m : transcript) {
            if ("user".equals(m[0]) && m[1] != null && !m[1].trim().isEmpty()) {
                title = m[1].trim().replace("\n", " ");
                if (title.length() > 14) title = title.substring(0, 14) + "…";
                break;
            }
        }
        sessions.save(sessionId, title, transcript);
    }

    private void newSession() {
        sessionId = sessions.newId();
        transcript.clear();
        history.clear();
        lastAnswer = "";
        chatList.removeAllViews();
        addSystemHint("新对话。");
    }

    private void showSessions() {
        final List<String[]> list = sessions.list();
        final String[] items = new String[list.size() + 1];
        items[0] = "＋ 新对话";
        for (int i = 0; i < list.size(); i++) {
            items[i + 1] = list.get(i)[1] + "   " + list.get(i)[2];
        }
        final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this)
                .setTitle("对话记录（长按可删）")
                .setItems(items, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int which) {
                        if (which == 0) {
                            newSession();
                        } else {
                            switchSession(list.get(which - 1)[0]);
                        }
                    }
                })
                .setNegativeButton("关闭", null)
                .create();
        dlg.setOnShowListener(new android.content.DialogInterface.OnShowListener() {
            @Override public void onShow(android.content.DialogInterface d) {
                android.widget.ListView lv = dlg.getListView();
                if (lv == null) return;
                lv.setOnItemLongClickListener(new android.widget.AdapterView.OnItemLongClickListener() {
                    @Override public boolean onItemLongClick(android.widget.AdapterView<?> parent,
                                                            View view, final int position, long id) {
                        if (position == 0) return true;
                        final String sid = list.get(position - 1)[0];
                        new android.app.AlertDialog.Builder(MainActivity.this)
                                .setTitle("删除这条对话？")
                                .setMessage(list.get(position - 1)[1])
                                .setPositiveButton("删除", new android.content.DialogInterface.OnClickListener() {
                                    @Override public void onClick(android.content.DialogInterface dd, int w) {
                                        sessions.remove(sid);
                                        if (sid.equals(sessionId)) newSession();
                                        dlg.dismiss();
                                        showSessions();
                                    }
                                })
                                .setNegativeButton("取消", null)
                                .show();
                        return true;
                    }
                });
            }
        });
        dlg.show();
    }

    private void switchSession(String id) {
        List<String[]> msgs = sessions.load(id);
        sessionId = id;
        transcript.clear();
        transcript.addAll(msgs);
        history.clear();
        lastAnswer = "";
        chatList.removeAllViews();
        for (String[] m : msgs) {
            boolean user = "user".equals(m[0]);
            addBubble(user, m[1] == null ? "" : m[1]);
            history.add(new String[]{m[0], m[1], null});
            if (!user) lastAnswer = m[1];
        }
        trimHistory();
        addSystemHint("已切换到这条对话。");
    }

    /** 没填密钥、接口也不是免密钥档时，自动切到免密钥直连，保证开箱能用 */
    private void autoHealConfig() {
        String key = prefs.apiKey().trim();
        String base = prefs.baseUrl().trim();
        if (!key.isEmpty()) return;
        if (base.toLowerCase().contains("pollinations")) return;
        prefs.save("https://text.pollinations.ai", "", "openai-fast",
                prefs.imageModel().trim().isEmpty() ? "flux" : prefs.imageModel(), false);
    }

    private boolean keyless() {
        String b = prefs.baseUrl().toLowerCase();
        return b.contains("pollinations");
    }

    private String currentAppName = "万能AI应用";

    private void exportProject() {
        if (lastAnswer == null || lastAnswer.trim().isEmpty()) {
            Toast.makeText(this, "还没有回答可以导出", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            java.util.Map<String, String> files = ProjectWriter.parseFiles(lastAnswer);
            if (files.isEmpty()) {
                Toast.makeText(this, "没识别出文件。让它按「文件名 + 代码块」输出再试",
                        Toast.LENGTH_LONG).show();
                return;
            }
            String nm = currentAppName;
            for (String line : lastAnswer.split("\n")) {
                String t = line.trim();
                if (t.startsWith("# ")) { nm = t.substring(2).trim(); break; }
            }
            ProjectWriter.scaffold(files, nm);

            StringBuilder readme = new StringBuilder("本工程由「万能 AI」导出\n\n文件清单：\n");
            for (String k : files.keySet()) readme.append("  ").append(k).append('\n');
            readme.append("\n已自动补齐：Gradle 工程骨架、AndroidManifest、gradle.properties、\n"
                    + "GitHub Actions 自动打包、无 Gradle 的 build_no_gradle.sh、签名 keystore.jks。\n\n"
                    + "怎么出 APK：\n"
                    + "  1) 电脑装 Android Studio 打开本目录，Build > Build APK；\n"
                    + "  2) 或推到 GitHub，Actions 自动跑出 apk 产物；\n"
                    + "  3) 或 bash build_no_gradle.sh（需 JDK17 + Android SDK）。\n");
            files.put("README_导出说明.txt", readme.toString());

            java.util.Map<String, byte[]> bins = new java.util.HashMap<String, byte[]>();
            try {
                java.io.InputStream is = getAssets().open("keystore.jks");
                java.io.ByteArrayOutputStream kb = new java.io.ByteArrayOutputStream();
                byte[] tmp = new byte[8192];
                int n;
                while ((n = is.read(tmp)) > 0) kb.write(tmp, 0, n);
                is.close();
                bins.put("keystore.jks", kb.toByteArray());
            } catch (Exception ignore) { }

            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            ProjectWriter.zip(files, bins, bos);
            String name = "万能AI_工程_" + System.currentTimeMillis() / 1000 + ".zip";
            String where = saveToDownloads(bos.toByteArray(), name, "application/zip");
            Toast.makeText(this, (files.size() + bins.size()) + " 个文件 → " + where, Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "导出失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void exportChoose() {
        if (lastAnswer == null || lastAnswer.trim().isEmpty()) {
            Toast.makeText(this, "还没有回答可以导出", Toast.LENGTH_SHORT).show();
            return;
        }
        final String[] items = {"Word 文档（.docx）", "Excel 表格（.xlsx）",
                "纯文本（.txt）", "Markdown（.md）", "网页（.html）"};
        new android.app.AlertDialog.Builder(this)
                .setTitle("导出为")
                .setItems(items, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int which) {
                        exportAs(which);
                    }
                })
                .show();
    }

    private void exportAs(int which) {
        String stamp = String.valueOf(System.currentTimeMillis() / 1000);
        try {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            String name;
            String mime;
            switch (which) {
                case 0:
                    OfficeWriter.docx(lastAnswer, bos);
                    name = "万能AI_" + stamp + ".docx";
                    mime = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
                    break;
                case 1:
                    OfficeWriter.xlsx(lastAnswer, "AI 输出", bos);
                    name = "万能AI_" + stamp + ".xlsx";
                    mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
                    break;
                case 2:
                    bos.write(lastAnswer.getBytes("UTF-8"));
                    name = "万能AI_" + stamp + ".txt";
                    mime = "text/plain";
                    break;
                case 3:
                    bos.write(lastAnswer.getBytes("UTF-8"));
                    name = "万能AI_" + stamp + ".md";
                    mime = "text/markdown";
                    break;
                default:
                    String body = lastAnswer.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                            .replace("\n", "<br>");
                    String html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
                            + "<title>万能 AI 导出</title><style>body{max-width:760px;margin:40px auto;"
                            + "padding:0 20px;font:16px/1.8 -apple-system,'Microsoft YaHei',sans-serif;color:#222}"
                            + "h1,h2,h3{line-height:1.4}</style></head><body><p>" + body + "</p></body></html>";
                    bos.write(html.getBytes("UTF-8"));
                    name = "万能AI_" + stamp + ".html";
                    mime = "text/html";
                    break;
            }
            String where = saveToDownloads(bos.toByteArray(), name, mime);
            Toast.makeText(this, "已保存：" + where, Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "导出失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private String saveToDownloads(byte[] data, String name, String mime) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            cv.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) throw new Exception("无法写入下载目录");
            OutputStream os = getContentResolver().openOutputStream(uri);
            os.write(data);
            os.close();
            return "下载/" + name;
        }
        java.io.File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) dir = getFilesDir();
        if (!dir.exists()) dir.mkdirs();
        java.io.File f = new java.io.File(dir, name);
        FileOutputStream fos = new FileOutputStream(f);
        fos.write(data);
        fos.close();
        return f.getAbsolutePath();
    }

    private void exportPpt() {
        String src = lastAnswer;
        if (src == null || src.trim().isEmpty()) {
            Toast.makeText(this, "还没有回答可以导出，先让它写个大纲", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            List<PptxWriter.Slide> slides = PptxWriter.parseOutline(src);
            if (slides.isEmpty()) {
                Toast.makeText(this, "内容里没识别出标题和要点", Toast.LENGTH_SHORT).show();
                return;
            }
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            PptxWriter.build(getAssets().open("pptx_template.pptx"), slides, bos);
            String name = "万能AI_" + System.currentTimeMillis() / 1000 + ".pptx";
            String where = savePpt(bos.toByteArray(), name);
            Toast.makeText(this, "已生成 " + slides.size() + " 页：" + where, Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "导出失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private String savePpt(byte[] data, String name) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            cv.put(MediaStore.MediaColumns.MIME_TYPE,
                    "application/vnd.openxmlformats-officedocument.presentationml.presentation");
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) throw new Exception("无法在下载目录创建文件");
            OutputStream os = getContentResolver().openOutputStream(uri);
            os.write(data);
            os.close();
            return "下载/" + name;
        }
        java.io.File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) dir = getFilesDir();
        if (!dir.exists()) dir.mkdirs();
        java.io.File f = new java.io.File(dir, name);
        FileOutputStream fos = new FileOutputStream(f);
        fos.write(data);
        fos.close();
        return f.getAbsolutePath();
    }

    private ApiClient.ImageCallback imageCallback(final LinearLayout holder) {
        return new ApiClient.ImageCallback() {
            @Override public void onImage(final byte[] bytes) {
                ui.post(new Runnable() {
                    @Override public void run() {
                        chatList.removeView(holder);
                        Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                        chatList.addView(Ui.bitmapBubble(MainActivity.this, bmp));
                        scrollBottom();
                        setBusy(false);
                    }
                });
            }
            @Override public void onError(final String msg) {
                ui.post(new Runnable() {
                    @Override public void run() {
                        chatList.removeView(holder);
                        addBubble(false, "出图失败：" + msg
                                + "\n（免密钥模式偶尔会被限流，等 10 秒再点一次；或在设置里填自己的接口）");
                        setBusy(false);
                    }
                });
            }
        };
    }

    private void generateImage(String prompt) {
        setBusy(true);
        final LinearLayout holder = Ui.bubble(this, false, "正在出图，通常 10～60 秒…");
        chatList.addView(holder);
        scrollBottom();

        if (keyless()) {
            api.keylessImage(prompt, 1024, 1024, imageCallback(holder));
            return;
        }
        api.image(prefs.baseUrl(), prefs.apiKey(), prefs.imageModel(), prompt, "1024x1024",
                imageCallback(holder));
    }

    private TextView appendStreamingBubble() {
        LinearLayout row = Ui.bubble(this, false, "…");
        TextView t = (TextView) row.getChildAt(0);   // Ui.bubble 直接放的是 TextView
        chatList.addView(row);
        scrollBottom();
        return t;
    }

    private List<String[]> snapshot(String question) {
        List<String[]> out = new ArrayList<>();
        String sys = modes.get(mode)[1];
        String ctx = "";
        try { ctx = kb.retrieve(question, 2400); } catch (Exception ignore) { }
        if (ctx != null && !ctx.isEmpty()) {
            sys = sys + "\n\n以下是用户资料里与问题相关的片段，回答时优先依据它们；"
                    + "资料里没有的内容不要编造，直接说资料里没写：\n\n" + ctx;
        }
        out.add(new String[]{"system", sys, null});
        out.addAll(history);
        return out;
    }

    private void trimHistory() {
        while (history.size() > 20) history.remove(0);
    }

    private void stop() {
        api.cancel();
        setBusy(false);
    }

    private void hideKeyboard() {
        InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (im != null && getCurrentFocus() != null) {
            im.hideSoftInputFromWindow(getCurrentFocus().getWindowToken(), 0);
        }
    }

    @Override
    protected void onDestroy() {
        releaseRecorder();
        if (recognizer != null) {
            try { recognizer.destroy(); } catch (Exception ignore) { }
        }
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (busy) { stop(); return; }
        super.onBackPressed();
    }
}
