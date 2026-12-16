package com.doubao.universalai;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

public class Ui {

    public static final int PRIMARY = 0xFF2F6BFF;
    public static final int BG = 0xFFF5F7FB;
    public static final int CARD = 0xFFFFFFFF;
    public static final int TEXT = 0xFF1B1F27;
    public static final int SUB = 0xFF8A93A5;
    public static final int LINE = 0xFFE6EAF2;

    public static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics());
    }

    public static GradientDrawable round(int color, float radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    public static GradientDrawable roundStroke(int color, int strokeColor, float radiusDp, Context c) {
        GradientDrawable d = round(color, radiusDp, c);
        d.setStroke(dp(c, 1), strokeColor);
        return d;
    }

    public static TextView text(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setLineSpacing(dp(c, 3), 1f);
        return t;
    }

    /** 消息气泡 */
    public static LinearLayout bubble(Context c, boolean user, String content) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rp.topMargin = dp(c, 8);
        rp.leftMargin = dp(c, 12);
        rp.rightMargin = dp(c, 12);
        row.setLayoutParams(rp);
        row.setGravity(user ? Gravity.END : Gravity.START);

        TextView t = text(c, content, 15, user ? Color.WHITE : TEXT);
        t.setTextIsSelectable(true);
        int pad = dp(c, 12);
        t.setPadding(pad, pad - dp(c, 2), pad, pad - dp(c, 2));
        t.setBackground(user ? round(PRIMARY, 14, c) : roundStroke(CARD, LINE, 14, c));
        t.setMaxWidth((int) (c.getResources().getDisplayMetrics().widthPixels * 0.82f));
        row.addView(t);
        return row;
    }

    /** 带图片的用户气泡：图 + 文字 */
    public static LinearLayout imageBubble(Context c, String base64, String caption) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rp.topMargin = dp(c, 8);
        rp.leftMargin = dp(c, 12);
        rp.rightMargin = dp(c, 12);
        row.setLayoutParams(rp);
        row.setGravity(Gravity.END);

        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(c, 10);
        box.setPadding(pad, pad, pad, pad);
        box.setBackground(round(PRIMARY, 14, c));

        ImageView iv = new ImageView(c);
        byte[] bytes = android.util.Base64.decode(base64, android.util.Base64.DEFAULT);
        iv.setImageBitmap(android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length));
        iv.setAdjustViewBounds(true);
        int w = (int) (c.getResources().getDisplayMetrics().widthPixels * 0.62f);
        iv.setLayoutParams(new LinearLayout.LayoutParams(w, LinearLayout.LayoutParams.WRAP_CONTENT));
        box.addView(iv);

        if (caption != null && !caption.trim().isEmpty() && !caption.equals("（图片）")) {
            TextView t = text(c, caption, 14, Color.WHITE);
            t.setTextIsSelectable(true);
            t.setPadding(0, dp(c, 6), 0, 0);
            box.addView(t);
        }
        row.addView(box);
        return row;
    }

    /** AI 出图气泡 */
    public static LinearLayout bitmapBubble(Context c, android.graphics.Bitmap bmp) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rp.topMargin = dp(c, 8);
        rp.leftMargin = dp(c, 12);
        rp.rightMargin = dp(c, 12);
        row.setLayoutParams(rp);
        row.setGravity(Gravity.START);

        LinearLayout box = new LinearLayout(c);
        int pad = dp(c, 8);
        box.setPadding(pad, pad, pad, pad);
        box.setBackground(roundStroke(CARD, LINE, 14, c));
        ImageView iv = new ImageView(c);
        iv.setAdjustViewBounds(true);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int w = (int) (c.getResources().getDisplayMetrics().widthPixels * 0.74f);
        iv.setLayoutParams(new LinearLayout.LayoutParams(w, LinearLayout.LayoutParams.WRAP_CONTENT));
        iv.setImageBitmap(bmp);
        box.addView(iv);
        row.addView(box);
        return row;
    }

}
