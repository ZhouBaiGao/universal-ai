package com.doubao.universalai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.List;

/** 知识库：把资料喂给 AI，让它按你的资料回答（不训练模型） */
public class KnowledgeActivity extends Activity {

    private static final int REQ_FILE = 2001;

    private KnowledgeStore kb;
    private LinearLayout list;
    private TextView switchBtn;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        kb = new KnowledgeStore(this);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 32));
        sv.addView(root);

        TextView t1 = Ui.text(this, "知识库", 19, Ui.TEXT);
        t1.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(t1);
        root.addView(hint("把资料放进来，提问时会自动挑出最相关的段落塞给模型。"
                + "这不是训练模型，是让模型「照着你的资料说话」，改动资料立刻生效。"));

        switchBtn = button("", Ui.PRIMARY);
        root.addView(switchBtn);
        renderSwitch();

        root.addView(step("加资料", 0xFF12A150, new View.OnClickListener() {
            @Override public void onClick(View v) { pickFile(); }
        }));
        root.addView(step("粘贴一段文字", 0xFF3B4A63, new View.OnClickListener() {
            @Override public void onClick(View v) { pasteDialog(); }
        }));

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);
        renderList();

        setContentView(sv);
    }

    private void renderSwitch() {
        switchBtn.setText(kb.enabled() ? "知识库：已开启（点我关闭）" : "知识库：已关闭（点我开启）");
        switchBtn.setBackground(Ui.round(kb.enabled() ? Ui.PRIMARY : 0xFF9AA3B2, 14, this));
        switchBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                kb.setEnabled(!kb.enabled());
                renderSwitch();
            }
        });
    }

    private void renderList() {
        list.removeAllViews();
        List<KnowledgeStore.Doc> docs = kb.docs();
        if (docs.isEmpty()) {
            list.addView(hint("还没有资料。"));
            return;
        }
        for (final KnowledgeStore.Doc d : docs) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(Ui.roundStroke(Ui.CARD, Ui.LINE, 12, this));
            row.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10));
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rp.topMargin = Ui.dp(this, 8);
            row.setLayoutParams(rp);

            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setLayoutParams(new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            box.addView(Ui.text(this, d.name, 15, Ui.TEXT));
            box.addView(Ui.text(this, d.chars + " 字", 12, Ui.SUB));
            row.addView(box);

            TextView del = Ui.text(this, "删除", 13, 0xFFD14343);
            del.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
            del.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    kb.remove(d.id);
                    renderList();
                }
            });
            row.addView(del);
            list.addView(row);
        }
    }

    private void pickFile() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("*/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(Intent.createChooser(i, "选一个文本文件"), REQ_FILE);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_FILE || res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try {
            byte[] bytes = FileTextExtractor.readAll(getContentResolver().openInputStream(uri),
                    3 * 1024 * 1024);
            String text = FileTextExtractor.extract(uri.getLastPathSegment(),
                    getContentResolver().getType(uri), bytes);
            if (text == null || text.trim().isEmpty()) {
                Toast.makeText(this, FileTextExtractor.tip(uri.getLastPathSegment()),
                        Toast.LENGTH_LONG).show();
                return;
            }
            String name = uri.getLastPathSegment();
            if (kb.save(name == null ? "未命名资料" : name, text)) {
                renderList();
                Toast.makeText(this, "已加入，共 " + text.length() + " 字", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "保存失败", Toast.LENGTH_SHORT).show();
            }
        } catch (Exception e) {
            Toast.makeText(this, "读取失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void pasteDialog() {
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));

        final EditText en = new EditText(this);
        en.setHint("资料名称，例如：产品手册");
        en.setTextSize(14);
        box.addView(en);

        final EditText et = new EditText(this);
        et.setHint("把文字粘进来");
        et.setTextSize(14);
        et.setMinLines(5);
        et.setGravity(Gravity.TOP);
        box.addView(et);

        new AlertDialog.Builder(this)
                .setTitle("粘贴资料")
                .setView(box)
                .setPositiveButton("保存", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        String text = et.getText().toString().trim();
                        if (text.isEmpty()) return;
                        String name = en.getText().toString().trim();
                        if (name.isEmpty()) name = "粘贴资料 " + System.currentTimeMillis() % 10000;
                        if (kb.save(name, text)) {
                            renderList();
                            Toast.makeText(KnowledgeActivity.this,
                                    "已保存 " + text.length() + " 字", Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private TextView step(String label, int color, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(15);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
        t.setBackground(Ui.round(color, 12, this));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = Ui.dp(this, 10);
        t.setLayoutParams(p);
        t.setOnClickListener(l);
        return t;
    }

    private TextView button(String label, int color) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(14);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
        t.setBackground(Ui.round(color, 12, this));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = Ui.dp(this, 10);
        t.setLayoutParams(p);
        return t;
    }

    private TextView hint(String s) {
        TextView t = Ui.text(this, s, 12, Ui.SUB);
        t.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 4));
        return t;
    }
}
