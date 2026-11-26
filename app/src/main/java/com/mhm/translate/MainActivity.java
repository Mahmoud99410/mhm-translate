package com.mhm.translate;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    private LinearLayout root;
    private TextView stOverlay, stMic, stNotif, stOffline, testOut;
    private Button startBtn;
    private EditText testIn;

    @Override protected void onCreate(Bundle s) {
        super.onCreate(s);
        ScrollView sv = new ScrollView(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(16), dp(16), dp(32));
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sv.addView(root);
        setContentView(sv);
        build();
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private GradientDrawable rounded(int c, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(c);
        g.setCornerRadius(dp(r));
        return g;
    }

    private TextView text(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }

    private Button button(String s, int color, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(15);
        b.setBackground(rounded(color, 12));
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
        lp.setMargins(0, dp(6), 0, dp(6));
        b.setLayoutParams(lp);
        return b;
    }

    private Button small(String s, int color, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(13);
        b.setBackground(rounded(color, 10));
        b.setOnClickListener(l);
        return b;
    }

    private LinearLayout card(String title) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(rounded(Color.WHITE, 16));
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(8), 0, dp(8));
        c.setLayoutParams(lp);
        c.addView(text(title, 17, 0xFF1F4FD1, true));
        root.addView(c);
        return c;
    }

    private TextView permRow(LinearLayout card, String name, View.OnClickListener l) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(4), 0, dp(4));
        TextView st = text("", 15, 0xFF222222, false);
        r.addView(st, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button b = new Button(this);
        b.setText("منح");
        b.setTextColor(Color.WHITE);
        b.setBackground(rounded(0xFF1F4FD1, 10));
        b.setOnClickListener(l);
        r.addView(b, new LinearLayout.LayoutParams(dp(80), dp(40)));
        st.setTag(name);
        card.addView(r);
        return st;
    }

    private void build() {
        TextView h = text("MHM Translate", 26, 0xFF1F4FD1, true);
        h.setGravity(Gravity.CENTER);
        root.addView(h);
        TextView sub = text("تكلّم بالعربي → إنجليزي عامي طبيعي، والصق أي رسالة إنجليزية لتفهمها — فوق أي تطبيق", 14, 0xFF555555, false);
        sub.setGravity(Gravity.CENTER);
        root.addView(sub);

        startBtn = button("", 0xFFD32F2F, new View.OnClickListener() {
            @Override public void onClick(View v) { toggleBubble(); }
        });
        startBtn.setTextSize(18);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(60));
        slp.setMargins(0, dp(10), 0, dp(6));
        root.addView(startBtn, slp);
        root.addView(button("⚡ أضف زر التشغيل السريع (القائمة العلوية)", 0xFF455A64, new View.OnClickListener() {
            @Override public void onClick(View v) { addTile(); }
        }));

        // ---- 1) translation source info
        LinearLayout src = card("1️⃣ الترجمة مجانية بالكامل — بدون مفاتيح أو اشتراكات");
        src.addView(text("• الترجمة الأساسية: ذكاء اصطناعي مجاني (Pollinations AI) يفهم اللهجة الأردنية ويكتب الإنجليزي العامي كأنه شخص عادي، بدون علامات ترقيم.\n"
                + "• إذا كان مشغولاً: ترجمة Google المجانية من موقعها تلقائياً.\n"
                + "• إذا لم يتوفر إنترنت: الترجمة بدون إنترنت (إذا نزّلتها من الأسفل).\n"
                + "لا تحتاج أي حساب أو مفتاح — فقط إنترنت.", 13, 0xFF333333, false));

        // ---- 2) permissions
        LinearLayout p = card("2️⃣ الأذونات");
        stOverlay = permRow(p, "الظهور فوق التطبيقات (للفقاعة)", new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (Build.VERSION.SDK_INT >= 23)
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            }
        });
        stMic = permRow(p, "الميكروفون (للتسجيل)", new View.OnClickListener() {
            @Override public void onClick(View v) { askRuntime(); }
        });
        stNotif = permRow(p, "الإشعارات", new View.OnClickListener() {
            @Override public void onClick(View v) { askRuntime(); }
        });

        // ---- 3) offline
        LinearLayout o = card("3️⃣ الترجمة بدون إنترنت (احتياط)");
        o.addView(text("تُستخدم فقط عند انقطاع الإنترنت. دقتها أقل من الترجمة على الإنترنت. حجمها تقريباً 60 ميغا — يُفضّل التنزيل على الواي فاي.", 13, 0xFF555555, false));
        stOffline = text("", 14, 0xFF333333, false);
        o.addView(stOffline);
        o.addView(button("⬇️ تنزيل الترجمة بدون إنترنت", 0xFF6D4C41, new View.OnClickListener() {
            @Override public void onClick(View v) {
                stOffline.setText("⏳ جاري التنزيل...");
                Tr.downloadOffline(MainActivity.this, new Tr.Cb() {
                    @Override public void done(Tr.Result r, String err) {
                        stOffline.setText(r != null ? "✅ جاهزة" : "❌ " + err);
                    }
                });
            }
        }));

        // ---- quick test
        LinearLayout t = card("🧪 تجربة سريعة");
        testIn = new EditText(this);
        testIn.setHint("اكتب جملة عربية أو إنجليزية");
        t.addView(testIn);
        t.addView(button("ترجم", 0xFF1F4FD1, new View.OnClickListener() {
            @Override public void onClick(View v) { quickTest(); }
        }));
        testOut = text("", 15, 0xFF111111, false);
        testOut.setTextIsSelectable(true);
        t.addView(testOut);

        LinearLayout help = card("📖 طريقة الاستخدام");
        help.addView(text(
                "• اضغط الفقاعة 🎙 وتكلّم بالعربي براحتك — التسجيل لا يتوقف حتى تضغط الفقاعة ⏹ مرة أخرى.\n"
              + "• تظهر الترجمة الإنجليزية العامية، ومعناها بالعربي للتأكد، ثم اضغط «نسخ الإنجليزي» والصقه في المحادثة.\n"
              + "• يمكنك تعديل النص العربي ثم الضغط على «ترجم».\n"
              + "• لفهم رسالة إنجليزية: انسخها ثم اضغط مطولاً على الفقاعة، أو اضغط «الصق وترجم» في النافذة.\n"
              + "• حرّك النافذة بسحب شريط العنوان ⠿، أو اضغط ⬆ / ⬇ لرفعها أو إنزالها، و➖ لتصغيرها حتى تقرأ ما خلفها.\n"
              + "• يمكنك أيضاً تحديد أي نص في أي تطبيق واختيار «ترجم MHM» من القائمة.\n"
              + "• اسحب الفقاعة لتغيير مكانها.\n"
              + "• تشغيل وإيقاف سريع: من زر «MHM ترجمة» في القائمة العلوية (التشغيل السريع)، أو من الإشعار ← إيقاف.\n"
              + "• ملاحظة: النص الذي تطلب ترجمته يُرسل لموقع الترجمة لترجمته.", 14, 0xFF333333, false));
    }

    private void refresh() {
        boolean ov = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this);
        boolean mic = Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        boolean notif = Build.VERSION.SDK_INT < 33 || checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED;
        set(stOverlay, ov); set(stMic, mic); set(stNotif, notif);
        stOffline.setText(Prefs.offlineReady(this) ? "✅ جاهزة" : "⚪ غير منزّلة بعد");
        boolean running = BubbleService.instance != null;
        startBtn.setText(running ? "⏹ إيقاف الفقاعة" : "▶️ تشغيل فقاعة الترجمة");
        startBtn.setBackground(rounded(running ? 0xFF757575 : 0xFFD32F2F, 12));
    }

    private void set(TextView t, boolean ok) {
        t.setText((ok ? "✅ " : "❌ ") + t.getTag());
        View b = ((ViewGroup) t.getParent()).getChildAt(1);
        b.setVisibility(ok ? View.INVISIBLE : View.VISIBLE);
    }

    private void askRuntime() {
        if (Build.VERSION.SDK_INT < 23) return;
        List<String> need = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED)
            need.add("android.permission.POST_NOTIFICATIONS");
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), 5);
    }

    @Override public void onRequestPermissionsResult(int rc, String[] p, int[] g) {
        super.onRequestPermissionsResult(rc, p, g);
        refresh();
    }

    private void toggleBubble() {
        if (BubbleService.instance != null) {
            stopService(new Intent(this, BubbleService.class));
            startBtn.postDelayed(new Runnable() { @Override public void run() { refresh(); } }, 300);
            return;
        }
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "امنح إذن «الظهور فوق التطبيقات» أولاً", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            return;
        }
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "امنح إذن الميكروفون أولاً", Toast.LENGTH_LONG).show();
            askRuntime();
            return;
        }
        Intent i = new Intent(this, BubbleService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
        } catch (Exception e) {
            Toast.makeText(this, "تعذّر التشغيل: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, "الفقاعة تعمل ✅ — افتح أي تطبيق واضغط 🎙", Toast.LENGTH_SHORT).show();
        startBtn.postDelayed(new Runnable() { @Override public void run() { refresh(); } }, 300);
    }

    private void quickTest() {
        final String t = testIn.getText().toString().trim();
        if (t.isEmpty()) return;
        testOut.setText("⏳ ...");
        Tr.Cb cb = new Tr.Cb() {
            @Override public void done(Tr.Result r, String err) {
                if (r == null) { testOut.setText("❌ " + err); return; }
                StringBuilder sb = new StringBuilder();
                sb.append(r.main);
                if (!TextUtils.isEmpty(r.back)) sb.append("\n\n🔁 المعنى: ").append(r.back);
                if (!TextUtils.isEmpty(r.note)) sb.append("\n\n💡 ").append(r.note);
                sb.append("\n\n✅ ").append(r.engine);
                testOut.setText(sb.toString());
            }
        };
        if (Tr.isArabic(t)) Tr.arToEn(this, t, null, cb); else Tr.enToAr(this, t, cb);
    }

    /** Adds the "MHM ترجمة" tile to the Quick Settings panel. */
    private void addTile() {
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                android.app.StatusBarManager sbm = getSystemService(android.app.StatusBarManager.class);
                sbm.requestAddTileService(new android.content.ComponentName(this, BubbleTileService.class),
                        "MHM ترجمة", android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_tile),
                        getMainExecutor(), new java.util.function.Consumer<Integer>() {
                            @Override public void accept(Integer result) {
                                if (result != null && result == android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED)
                                    Toast.makeText(MainActivity.this, "الزر موجود مسبقاً في التشغيل السريع ✅", Toast.LENGTH_LONG).show();
                            }
                        });
                return;
            } catch (Exception ignored) {}
        }
        Toast.makeText(this, "اسحب القائمة العلوية مرتين ← اضغط ✏️ (تعديل) ← اسحب «MHM ترجمة» إلى الأزرار", Toast.LENGTH_LONG).show();
    }

    private void open(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) {}
    }
}
