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
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    private LinearLayout root;
    private TextView stOverlay, stMic, stAcc, stNotif, stOffline, stKey, testOut;
    private Button startBtn;
    private EditText keyEdit, testIn, groqEdit;
    private TextView stGroq;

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
        TextView sub = text("تكلّم بالعربي → إنجليزي عامي طبيعي، وترجمة الرسائل الإنجليزية للعربي — فوق أي تطبيق بدون الخروج منه", 14, 0xFF555555, false);
        sub.setGravity(Gravity.CENTER);
        root.addView(sub);

        // 1) Gemini key
        LinearLayout k = card("1️⃣ مفتاح Gemini المجاني");
        k.addView(text("احصل على مفتاح مجاني من Google AI Studio (تسجيل دخول بحساب جوجل ← Create API key) ثم الصقه هنا. بدون مفتاح سيعمل التطبيق بترجمة جوجل فقط.", 13, 0xFF555555, false));
        k.addView(button("🔑 افتح صفحة المفتاح", 0xFF455A64, new View.OnClickListener() {
            @Override public void onClick(View v) { open("https://aistudio.google.com/apikey"); }
        }));
        keyEdit = new EditText(this);
        keyEdit.setHint("الصق المفتاح هنا (يبدأ بـ AIza...)");
        keyEdit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        keyEdit.setSingleLine(true);
        keyEdit.setText(Prefs.key(this));
        keyEdit.setTextDirection(View.TEXT_DIRECTION_LTR);
        k.addView(keyEdit);
        k.addView(button("💾 حفظ واختبار المفتاح", 0xFF2E7D32, new View.OnClickListener() {
            @Override public void onClick(View v) { saveAndTestKey(); }
        }));
        stKey = text("", 13, 0xFF333333, false);
        k.addView(stKey);

        // 1b) Groq (optional)
        LinearLayout g = card("➕ مفتاح Groq المجاني (اختياري — لدقة أعلى عند انتهاء حصة Gemini)");
        g.addView(text("ذكاء اصطناعي ثانٍ مجاني يُستخدم تلقائياً إذا انتهت حصة Gemini أو تعطّل، قبل اللجوء لترجمة جوجل. "
                + "سجّل في console.groq.com ← API Keys ← Create API Key.", 13, 0xFF555555, false));
        g.addView(button("🔑 افتح صفحة مفتاح Groq", 0xFF455A64, new View.OnClickListener() {
            @Override public void onClick(View v) { open("https://console.groq.com/keys"); }
        }));
        groqEdit = new EditText(this);
        groqEdit.setHint("الصق مفتاح Groq هنا (يبدأ بـ gsk_...)");
        groqEdit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        groqEdit.setSingleLine(true);
        groqEdit.setText(Prefs.groqKey(this));
        groqEdit.setTextDirection(View.TEXT_DIRECTION_LTR);
        g.addView(groqEdit);
        g.addView(button("💾 حفظ واختبار مفتاح Groq", 0xFF2E7D32, new View.OnClickListener() {
            @Override public void onClick(View v) { saveAndTestGroq(); }
        }));
        stGroq = text(Prefs.groqKey(this).isEmpty() ? "⚪ لا يوجد مفتاح (اختياري)" : "✅ يوجد مفتاح محفوظ", 13, 0xFF333333, false);
        g.addView(stGroq);

        // 2) permissions
        LinearLayout p = card("2️⃣ الأذونات");
        stOverlay = permRow(p, "الظهور فوق التطبيقات (للفقاعة)", new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (Build.VERSION.SDK_INT >= 23)
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            }
        });
        stMic = permRow(p, "الميكروفون (للتكلم)", new View.OnClickListener() {
            @Override public void onClick(View v) { askRuntime(); }
        });
        stAcc = permRow(p, "خانة الكتابة (إمكانية الوصول)", new View.OnClickListener() {
            @Override public void onClick(View v) {
                Toast.makeText(MainActivity.this, "اختر «MHM Translate — خانة الكتابة» وفعّله", Toast.LENGTH_LONG).show();
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            }
        });
        stNotif = permRow(p, "الإشعارات", new View.OnClickListener() {
            @Override public void onClick(View v) { askRuntime(); }
        });
        if (!Prefs.hasWaHelper(this)) {
            ((View) stAcc.getParent()).setVisibility(View.GONE);
            p.addView(text("ℹ️ هذه النسخة الخفيفة: الترجمة تُنسخ وتلصقها أنت في واتساب. لترجمة رسالة وصلتك: حدّدها واختر «ترجم MHM». "
                    + "ولتحويل ما كتبته بالعربي: حدّده في خانة الكتابة ← «ترجم MHM» ← «استبدل النص».", 12, 0xFF666666, false));
        } else
        p.addView(text("ℹ️ خدمة «خانة الكتابة» تسمح بوضع الترجمة مباشرة في خانة الكتابة في أي تطبيق (واتساب، ماسنجر، إنستغرام...)، وبترجمة رسائل الشاشة بدون نسخ، وبالترجمة التلقائية للرسائل الواردة في واتساب. "
                + "إذا ظهرت رسالة «إعداد محظور» على أندرويد 13 أو أحدث: افتح «معلومات التطبيق» ← النقاط الثلاث ⋮ ← «السماح بالإعدادات المحظورة» ثم فعّل الخدمة.", 12, 0xFF666666, false));
        p.addView(button("⚙️ معلومات التطبيق", 0xFF607D8B, new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
            }
        }));

        // 3) offline
        LinearLayout o = card("3️⃣ ترجمة جوجل بدون إنترنت (احتياطي)");
        o.addView(text("تُستخدم تلقائياً إذا انتهت حصة Gemini المجانية أو انقطع الإنترنت. حجمها تقريباً 60 ميغا — يُفضّل التنزيل على الواي فاي.", 13, 0xFF555555, false));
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

        // 4) options
        LinearLayout opt = card("4️⃣ الخيارات");
        final CheckBox auto = new CheckBox(this);
        auto.setText("ترجمة الرسائل الإنجليزية الواردة في واتساب تلقائياً (تظهر أعلى الشاشة)");
        auto.setChecked(Prefs.autoIncoming(this));
        auto.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean c) { Prefs.setAutoIncoming(MainActivity.this, c); }
        });
        if (Prefs.hasWaHelper(this)) opt.addView(auto);
        else opt.addView(text("الترجمة التلقائية للرسائل الواردة متوفرة في النسخة الكاملة فقط.", 13, 0xFF666666, false));

        // 5) start
        startBtn = button("", 0xFFD32F2F, new View.OnClickListener() {
            @Override public void onClick(View v) { toggleBubble(); }
        });
        startBtn.setTextSize(18);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(60));
        slp.setMargins(0, dp(12), 0, dp(6));
        root.addView(startBtn, slp);

        // 6) quick test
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
                "• اضغط الفقاعة 🎙 وتكلّم بالعربي، ثم اضغطها ⏹ أو اسكت قليلاً.\n"
              + "• تظهر نافذة صغيرة: ما قلته (يمكنك تعديله)، الترجمة الإنجليزية العامية، ومعناها بالعربي للتأكد.\n"
              + "• «ضعها في خانة الكتابة» تضع الجملة في خانة الكتابة في التطبيق المفتوح، و«ضع وأرسل» ترسلها، و«نسخ» تنسخها.\n"
              + "• حرّك النافذة بسحب شريط العنوان ⠿، أو اضغط ⬆ / ⬇ لرفعها أو إنزالها، و➖ لتصغيرها حتى تقرأ ما خلفها.\n"
              + "• انسخ أي نص ثم اضغط مطولاً على الفقاعة ← يترجمه فوراً (أو زر «ترجم المنسوخ»).\n"
              + "• «ترجم رسائل الشاشة» يترجم الرسائل الإنجليزية الظاهرة بدون نسخ.\n"
              + "• «ترجم ما كتبته» يترجم ما كتبته بالعربي في خانة الكتابة.\n"
              + "• في واتساب: الرسائل الإنجليزية الواردة تُترجم تلقائياً في شريط أعلى الشاشة.\n"
              + "• يمكنك أيضاً تحديد أي نص واختيار «ترجم MHM» من القائمة.\n"
              + "• اسحب الفقاعة لتغيير مكانها. للإيقاف: من الإشعار ← إيقاف.\n"
              + "• ملاحظة: النصوص التي تطلب ترجمتها تُرسل إلى Google (Gemini) أو Groq لترجمتها.", 14, 0xFF333333, false));
    }

    private void refresh() {
        boolean ov = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this);
        boolean mic = Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        boolean acc = accEnabled();
        boolean notif = Build.VERSION.SDK_INT < 33 || checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED;
        set(stOverlay, ov); set(stMic, mic); set(stNotif, notif);
        if (Prefs.hasWaHelper(this)) set(stAcc, acc);
        stOffline.setText(Prefs.offlineReady(this) ? "✅ جاهزة" : "⚪ غير منزّلة بعد");
        if (TextUtils.isEmpty(stKey.getText()))
            stKey.setText(Prefs.key(this).isEmpty() ? "⚪ لا يوجد مفتاح" : "✅ يوجد مفتاح محفوظ");
        boolean running = BubbleService.instance != null;
        startBtn.setText(running ? "⏹ إيقاف الفقاعة" : "▶️ تشغيل فقاعة الترجمة");
        startBtn.setBackground(rounded(running ? 0xFF757575 : 0xFFD32F2F, 12));
    }

    private void set(TextView t, boolean ok) {
        t.setText((ok ? "✅ " : "❌ ") + t.getTag());
        View b = ((ViewGroup) t.getParent()).getChildAt(1);
        b.setVisibility(ok ? View.INVISIBLE : View.VISIBLE);
    }

    private boolean accEnabled() {
        if (WaAccessibilityService.instance != null) return true;
        String s = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return s != null && s.contains(getPackageName() + "/");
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
        if (Prefs.hasWaHelper(this) && !accEnabled())
            Toast.makeText(this, "الفقاعة تعمل ✅ — فعّل «خانة الكتابة» ليتم وضع الترجمة في المحادثة مباشرة", Toast.LENGTH_LONG).show();
        startBtn.postDelayed(new Runnable() { @Override public void run() { refresh(); } }, 300);
    }

    private void saveAndTestKey() {
        String key = keyEdit.getText().toString().trim();
        Prefs.setKey(this, key);
        Prefs.setModel(this, Prefs.DEFAULT_MODEL);
        if (key.isEmpty()) { stKey.setText("⚪ تم حذف المفتاح — سيُستخدم مترجم جوجل"); return; }
        stKey.setText("⏳ جاري الاختبار...");
        Tr.testEngine(this, false, new Tr.Cb() {
            @Override public void done(Tr.Result r, String err) {
                if (r == null) { stKey.setText("❌ " + err); return; }
                stKey.setText("✅ المفتاح يعمل (" + r.engine + ")\nمثال: «هلا كيفك؟ بدي أحكي معك بكرا إذا فاضي» ← " + r.main);
            }
        });
    }

    private void saveAndTestGroq() {
        String key = groqEdit.getText().toString().trim();
        Prefs.setGroqKey(this, key);
        Prefs.setGroqModel(this, Prefs.DEFAULT_GROQ_MODEL);
        if (key.isEmpty()) { stGroq.setText("⚪ لا يوجد مفتاح (اختياري)"); return; }
        stGroq.setText("⏳ جاري الاختبار...");
        Tr.testEngine(this, true, new Tr.Cb() {
            @Override public void done(Tr.Result r, String err) {
                if (r == null) { stGroq.setText("❌ " + err); return; }
                stGroq.setText("✅ المفتاح يعمل (" + r.engine + ")\nمثال ← " + r.main);
            }
        });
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
                sb.append("\n\n(").append(r.engine).append(")");
                testOut.setText(sb.toString());
            }
        };
        if (Tr.isArabic(t)) Tr.arToEn(this, t, cb); else Tr.enToAr(this, t, cb);
    }

    private void open(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) {}
    }

    private void openWhatsApp() {
        Intent i = getPackageManager().getLaunchIntentForPackage("com.whatsapp");
        if (i == null) i = getPackageManager().getLaunchIntentForPackage("com.whatsapp.w4b");
        if (i != null) startActivity(i);
        else Toast.makeText(this, "واتساب غير مثبت", Toast.LENGTH_SHORT).show();
    }
}
