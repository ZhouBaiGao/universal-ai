package com.doubao.universalai;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

public class SettingsActivity extends Activity {

    private Prefs prefs;
    private PluginStore plugins;

    private EditText eBase, eKey, eChat, eImage, ePlugName, ePlugPrompt;
    private EditText eVBase, eVKey, eVModel;
    private EditText eSBase, eSKey, eSModel;
    private CheckBox cbStream;
    private LinearLayout pluginList;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        plugins = new PluginStore(this);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 32));
        sv.addView(root);

        root.addView(h1("接口设置"));
        root.addView(hint("填任何 OpenAI 兼容接口都行：官方、中转站、本地 LM Studio / Ollama 都支持。"));

        eBase = field(root, "接口地址", prefs.baseUrl(),
                "例：https://api.openai.com/v1");
        eKey = field(root, "API 密钥", prefs.apiKey(), "sk-…（只存本机）");
        eChat = field(root, "聊天模型名", prefs.chatModel(), "例：gpt-4o-mini / deepseek-chat / qwen-plus");
        eImage = field(root, "绘图模型名", prefs.imageModel(), "例：gpt-image-1 / dall-e-3");

        cbStream = new CheckBox(this);
        cbStream.setText("流式输出（边生成边显示）");
        cbStream.setTextSize(14);
        cbStream.setTextColor(Ui.TEXT);
        cbStream.setChecked(prefs.stream());
        cbStream.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
        root.addView(cbStream);

        root.addView(h1("看图通道（可选，发图片时用这个模型）"));
        root.addView(hint("免费方案：智谱管文字，硅基流动管看图。填了这里，发图会自动切过去；不填就用上面的。"));
        eVBase = field(root, "看图接口地址", prefs.visionBase(), "例：https://api.siliconflow.cn/v1");
        eVKey = field(root, "看图密钥", prefs.visionKey(), "可留空，留空就用上面的密钥");
        eVModel = field(root, "看图模型名", prefs.visionModel(), "例：THUDM/GLM-4.1V-9B-Thinking");

        root.addView(h1("语音识别（云端，替掉手机自带的那个）"));
        root.addView(hint("手机自带的语音识别在不少机型上不可用，这里接云端：默认硅基流动 SenseVoice（免费，中文准）。\n"
                + "密钥留空就用上面的主密钥，所以主接口若已是硅基流动，这里什么都不用填。\n"
                + "录一段话上传识别，最长 50MB / 1 小时。"));
        eSBase = field(root, "语音识别接口", prefs.asrBase(), "例：https://api.siliconflow.cn/v1");
        eSKey = field(root, "语音识别密钥", prefs.asrKey(), "留空则复用上面的密钥");
        eSModel = field(root, "语音识别模型", prefs.asrModel(), "例：FunAudioLLM/SenseVoiceSmall");

        TextView save = button("保存设置", Ui.PRIMARY);
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                prefs.save(eBase.getText().toString().trim(),
                        eKey.getText().toString().trim(),
                        eChat.getText().toString().trim(),
                        eImage.getText().toString().trim(),
                        cbStream.isChecked());
                prefs.saveVision(eVBase.getText().toString().trim(),
                        eVKey.getText().toString().trim(),
                        eVModel.getText().toString().trim());
                prefs.saveAsr(eSBase.getText().toString().trim(),
                        eSKey.getText().toString().trim(),
                        eSModel.getText().toString().trim());
                Toast.makeText(SettingsActivity.this, "已保存", Toast.LENGTH_SHORT).show();
            }
        });
        root.addView(save);

        root.addView(h1("一键填常用服务商"));
        root.addView(hint("点一下自动填地址和模型名，再自己补 API 密钥即可。\n"
                + "最上面那条「免密钥直连」不用注册、不实名、不填密钥，聊天和出图都能用；"
                + "缺点是高峰期会被限流（提示 503 就等 10 秒重试），看图/语音仍需要别的渠道。"));
        String[][] presets = {
                {"免密钥直连（不用注册、不实名）", "https://text.pollinations.ai",
                        "openai-fast", "flux"},
                {"智谱 GLM-4.7-Flash（免费）", "https://open.bigmodel.cn/api/paas/v4",
                        "glm-4.7-flash", "cogview-3-flash"},
                {"硅基流动（免费模型）", "https://api.siliconflow.cn/v1",
                        "Qwen/Qwen3-8B", "Kolors"},
                {"硅基流动·看图（免费视觉）", "https://api.siliconflow.cn/v1",
                        "THUDM/GLM-4.1V-9B-Thinking", ""},
                {"硅基流动·语音识别（免费）", "https://api.siliconflow.cn/v1",
                        "FunAudioLLM/SenseVoiceSmall", ""},
                {"DeepSeek（自费，便宜）", "https://api.deepseek.com/v1",
                        "deepseek-chat", ""},
                {"魔搭 ModelScope（每日额度）", "https://api-inference.modelscope.cn/v1",
                        "Qwen/Qwen3-8B", ""}
        };
        for (final String[] p : presets) {
            TextView pbtn = button(p[0], 0xFF3B4A63);
            pbtn.setTextSize(14);
            pbtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (p[0].contains("语音识别")) {
                        if (eSBase != null) {
                            eSBase.setText(p[1]);
                            eSModel.setText(p[2]);
                        }
                    } else if (p[0].contains("看图")) {
                        if (eVBase != null) {
                            eVBase.setText(p[1]);
                            eVModel.setText(p[2]);
                        }
                    } else {
                        eBase.setText(p[1]);
                        eChat.setText(p[2]);
                        if (!p[3].isEmpty()) eImage.setText(p[3]);
                        if (p[1].contains("pollinations")) {
                            eKey.setText("");
                            Toast.makeText(SettingsActivity.this,
                                    "免密钥模式：密钥留空，直接点保存即可", Toast.LENGTH_LONG).show();
                        }
                    }
                    Toast.makeText(SettingsActivity.this,
                            "已填入 " + p[0] + "，别忘了填密钥再点保存", Toast.LENGTH_LONG).show();
                }
            });
            root.addView(pbtn);
        }

        root.addView(h1("插件"));
        root.addView(hint("插件＝你自己定义的技能：起个名字，写清楚它该怎么回答，就会出现在首页模式条里。\n比如「小红书文案」「合同审阅」「游戏策划」。"));
        ePlugName = field(root, "插件名称", "", "例：小红书文案");
        ePlugPrompt = field(root, "它的说话规则", "",
                "例：你是小红书爆款文案写手，正文带 emoji、口语化，结尾给 5 个标签。");
        TextView addPlug = button("添加插件", 0xFF12A150);
        addPlug.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String n = ePlugName.getText().toString().trim();
                String p = ePlugPrompt.getText().toString().trim();
                if (n.isEmpty() || p.isEmpty()) {
                    Toast.makeText(SettingsActivity.this, "名称和规则都要填", Toast.LENGTH_SHORT).show();
                    return;
                }
                plugins.add(n, p);
                ePlugName.setText("");
                ePlugPrompt.setText("");
                renderPlugins();
                Toast.makeText(SettingsActivity.this, "插件已添加", Toast.LENGTH_SHORT).show();
            }
        });
        root.addView(addPlug);

        pluginList = new LinearLayout(this);
        pluginList.setOrientation(LinearLayout.VERTICAL);
        root.addView(pluginList);
        renderPlugins();

        setContentView(sv);
    }

    private void renderPlugins() {
        pluginList.removeAllViews();
        List<String[]> list = plugins.all();
        if (list.isEmpty()) {
            pluginList.addView(hint("还没有插件。"));
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            final int idx = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(Ui.roundStroke(Ui.CARD, Ui.LINE, 12, this));
            row.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10));
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rp.topMargin = Ui.dp(this, 8);
            row.setLayoutParams(rp);

            TextView t = Ui.text(this, list.get(i)[0], 15, Ui.TEXT);
            t.setLayoutParams(new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(t);

            TextView del = Ui.text(this, "删除", 13, 0xFFD14343);
            del.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
            del.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    plugins.remove(idx);
                    renderPlugins();
                }
            });
            row.addView(del);
            pluginList.addView(row);
        }
    }

    private TextView h1(String s) {
        TextView t = Ui.text(this, s, 17, Ui.TEXT);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setPadding(0, Ui.dp(this, 18), 0, Ui.dp(this, 6));
        return t;
    }

    private TextView hint(String s) {
        TextView t = Ui.text(this, s, 12, Ui.SUB);
        t.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 8));
        return t;
    }

    private EditText field(LinearLayout root, String label, String value, String hintText) {
        TextView l = Ui.text(this, label, 13, Ui.SUB);
        l.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 4));
        root.addView(l);
        EditText e = new EditText(this);
        e.setText(value);
        e.setHint(hintText);
        e.setTextSize(14);
        e.setTextColor(Ui.TEXT);
        e.setHintTextColor(0xFFB3BAC8);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT);
        e.setBackground(Ui.roundStroke(Ui.CARD, Ui.LINE, 12, this));
        e.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        e.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(e);
        return e;
    }

    private TextView button(String label, int color) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(15);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(this, 13), 0, Ui.dp(this, 13));
        t.setBackground(Ui.round(color, 14, this));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = Ui.dp(this, 14);
        t.setLayoutParams(p);
        return t;
    }
}
