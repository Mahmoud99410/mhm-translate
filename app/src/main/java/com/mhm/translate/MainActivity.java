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
import android.text.InputType;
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
    private TextView stOverlay, stMic, stNotif, stOffline, testOut, srcSummary;
    private Button startBtn;
    private EditText testIn;
    private final List<TextView> srcStatus = new ArrayList<>();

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

        // ---- 1) translation sources
        LinearLayout src = card("1️⃣ مصادر الترجمة المجانية");
        src.addView(text("أضف مفتاحاً واحداً على الأقل، وكلما أضفت أكثر لن تتوقف الترجمة أبداً: "
                + "التطبيق يبدأ بالأدق، وإذا انتهت الحصة المجانية لمصدر ينتقل تلقائياً للذي بعده بدون أن يزعجك. "
                + "كل المصادر مجانية، وكل واحد يحتاج تسجيل دخول ثم «إنشاء مفتاح» ونسخه ولصقه هنا.", 13, 0xFF555555, false));
        srcSummary = text("", 14, 0xFF1B5E20, true);
        src.addView(srcSummary);
        for (int i = 0; i < Tr.SOURCES.length; i++) addSource(src, Tr.SOURCES[i], i + 1);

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
        LinearLayout o = card("3️⃣ ترجمة جوجل بدون إنترنت (آخر احتياط)");
        o.addView(text("تُستخدم فقط إذا لم يتوفر أي مصدر من الأعلى (لا إنترنت أو انتهت كل الحصص). دقتها أقل. حجمها تقريباً 60 ميغا — يُفضّل التنزيل على الواي فاي.", 13, 0xFF555555, false));
        stOffline = text("", 14, 0xFF333333, false);
        o.addView(stOffline);
        o.addView(button("⬇️ تنزيل ترجمة جوجل بدون إنترنت", 0xFF6D4C41, new View.OnClickListener() {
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
              + "• اسحب الفقاعة لتغيير مكانها. للإيقاف: من الإشعار ← إيقاف.\n"
              + "• ملاحظة: النص الذي تطلب ترجمته يُرسل لمصدر الترجمة الذي أضفت مفتاحه.", 14, 0xFF333333, false));
    }

    private void addSource(LinearLayout parent, final Tr.Src s, int n) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(rounded(0xFFF4F6FB, 12));
        box.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(6), 0, dp(6));
        box.setLayoutParams(lp);

        box.addView(text(n + ". " + s.name, 15, 0xFF111111, true));
        box.addView(text(s.info, 12, 0xFF555555, false));

        final EditText key = new EditText(this);
        key.setHint("الصق المفتاح هنا (" + s.keyHint + ")");
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        key.setSingleLine(true);
        key.setTextSize(14);
        key.setText(Prefs.srcKey(this, s.id));
        key.setTextDirection(View.TEXT_DIRECTION_LTR);
        box.addView(key);

        final TextView st = text("", 12, 0xFF333333, false);
        st.setTag(s.id);
        srcStatus.add(st);

        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, dp(42), 1f);
        bl.setMargins(dp(3), dp(4), dp(3), dp(4));
        r.addView(small("🔑 احصل على مفتاح", 0xFF455A64, new View.OnClickListener() {
            @Override public void onClick(View v) { open(s.keyUrl); }
        }), bl);
        LinearLayout.LayoutParams bl2 = new LinearLayout.LayoutParams(0, dp(42), 1f);
        bl2.setMargins(dp(3), dp(4), dp(3), dp(4));
        r.addView(small("💾 حفظ واختبار", 0xFF2E7D32, new View.OnClickListener() {
            @Override public void onClick(View v) {
                String k = key.getText().toString().trim();
                Prefs.setSrcKey(MainActivity.this, s.id, k);
                updateSummary();
                if (k.isEmpty()) { st.setText("⚪ لا يوجد مفتاح"); return; }
                st.setText("⏳ جاري الاختبار...");
                Tr.testSource(MainActivity.this, s.id, new Tr.Cb() {
                    @Override public void done(Tr.Result res, String err) {
                        if (res == null) { st.setText("❌ " + err); return; }
                        st.setText("✅ يعمل — مثال: «هلا كيفك؟ بدي أحكي معك بكرا إذا فاضي» ← " + res.main);
                    }
                });
            }
        }), bl2);
        box.addView(r);
        box.addView(st);
        parent.addView(box);
    }

    private void updateSummary() {
        int n = 0;
        for (Tr.Src s : Tr.SOURCES) if (!Prefs.srcKey(this, s.id).isEmpty()) n++;
        srcSummary.setText(n == 0 ? "⚠️ لم تضف أي مفتاح بعد — الترجمة ستكون من جوجل بدون إنترنت (أقل دقة)"
                : "✅ عدد المصادر المفعّلة: " + n + " من " + Tr.SOURCES.length);
        srcSummary.setTextColor(n == 0 ? 0xFFC62828 : 0xFF1B5E20);
    }

    private void refresh() {
        boolean ov = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this);
        boolean mic = Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        boolean notif = Build.VERSION.SDK_INT < 33 || checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED;
        set(stOverlay, ov); set(stMic, mic); set(stNotif, notif);
        stOffline.setText(Prefs.offlineReady(this) ? "✅ جاهزة" : "⚪ غير منزّلة بعد");
        long now = System.currentTimeMillis();
        for (TextView st : srcStatus) {
            String cur = st.getText().toString();
            if (cur.startsWith("❌") || cur.startsWith("✅ يعمل") || cur.startsWith("⏳")) continue; // keep test results
            String id = (String) st.getTag();
            if (Prefs.srcKey(this, id).isEmpty()) st.setText("⚪ لا يوجد مفتاح");
            else if (Prefs.coolUntil(this, id) > now) st.setText("💤 انتهت حصته مؤقتاً — يعود تلقائياً بعد قليل");
            else st.setText("✅ محفوظ");
        }
        updateSummary();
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
        if (!Tr.anyKey(this))
            Toast.makeText(this, "الفقاعة تعمل ✅ — أضف مفتاح مصدر ترجمة واحد على الأقل لترجمة أدق", Toast.LENGTH_LONG).show();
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

    private void open(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) {}
    }
}
