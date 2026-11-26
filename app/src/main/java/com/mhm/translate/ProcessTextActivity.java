package com.mhm.translate;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Select text in WhatsApp → "ترجم MHM" → translation pops up on top of the chat. */
public class ProcessTextActivity extends Activity {

    private String result = "";
    private boolean readOnly;
    private boolean toEnglish;

    @Override protected void onCreate(Bundle s) {
        super.onCreate(s);
        CharSequence cs = getIntent().getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT);
        readOnly = getIntent().getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true);
        final String text = cs == null ? "" : cs.toString().trim();
        if (text.isEmpty()) { finish(); return; }
        toEnglish = Tr.isArabic(text);

        ScrollView sv = new ScrollView(this);
        final LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(18), dp(16), dp(18), dp(12));
        l.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sv.addView(l);
        setContentView(sv);

        l.addView(tv(toEnglish ? "🇯🇴 ← 🇬🇧  ترجمة للإنجليزي" : "🇬🇧 ← 🇯🇴  ترجمة للعربي", 15, 0xFF1F4FD1, true));
        TextView src = tv(text, 13, 0xFF666666, false);
        l.addView(src);
        final TextView out = tv("⏳ جاري الترجمة...", 18, 0xFF111111, true);
        out.setTextIsSelectable(true);
        l.addView(out);
        final TextView back = tv("", 14, 0xFF1B5E20, false);
        l.addView(back);
        final TextView note = tv("", 12, 0xFFB45309, false);
        l.addView(note);

        final LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        l.addView(buttons);
        buttons.addView(btn("📋 نسخ", 0xFF546E7A, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (result.isEmpty()) return;
                ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("MHM", result));
                Toast.makeText(ProcessTextActivity.this, "تم النسخ", Toast.LENGTH_SHORT).show();
                finish();
            }
        }));
        if (!readOnly && toEnglish) {
            buttons.addView(btn("✔ استبدل النص", 0xFF2E7D32, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (result.isEmpty()) return;
                    Tr.markMine(result);
                    setResult(RESULT_OK, new Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, result));
                    finish();
                }
            }));
        }
        buttons.addView(btn("إغلاق", 0xFF9E9E9E, new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        }));

        Tr.Cb cb = new Tr.Cb() {
            @Override public void done(Tr.Result r, String err) {
                if (isFinishing()) return;
                if (r == null) { out.setText("❌ " + err); return; }
                result = r.main;
                if (toEnglish) Tr.markMine(r.main);
                out.setText(r.main);
                out.setTextDirection(toEnglish ? View.TEXT_DIRECTION_LTR : View.TEXT_DIRECTION_RTL);
                if (!TextUtils.isEmpty(r.back)) back.setText("🔁 المعنى: " + r.back);
                note.setText((TextUtils.isEmpty(r.note) ? "" : "💡 " + r.note + "\n") + "(" + r.engine + ")");
            }
        };
        if (toEnglish) Tr.arToEn(this, text, cb); else Tr.enToAr(this, text, cb);
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView tv(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }

    private Button btn(String s, int color, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(10));
        b.setBackground(g);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        lp.setMargins(dp(4), dp(8), dp(4), 0);
        b.setLayoutParams(lp);
        return b;
    }
}
