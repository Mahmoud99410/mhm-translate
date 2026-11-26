package com.mhm.translate;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class BubbleService extends Service {

    public static BubbleService instance;
    public static final String ACTION_STOP = "com.mhm.translate.STOP";
    private static final String CH = "mhm_bubble";

    private final Handler h = new Handler(Looper.getMainLooper());
    private WindowManager wm;

    // bubble
    private TextView bubble;
    private WindowManager.LayoutParams bp;
    private GradientDrawable bubbleBg;

    // panel
    private LinearLayout panel;
    private WindowManager.LayoutParams pp;
    private boolean panelShown, panelFocusable;
    private EditText arEdit;
    private TextView statusTv, enTv, backTv, noteTv;
    private LinearLayout resultBox, incomingBox;
    private String lastEnglish = "";
    private String lastIncoming = "";   // last message from the other person (context for replies)
    private ScrollView bodyScroll;
    private boolean minimized;
    private TextView minBtn;

    // banner for incoming messages
    private TextView banner;
    private WindowManager.LayoutParams banp;
    private boolean bannerShown;
    private final Runnable hideBanner = new Runnable() { @Override public void run() { removeBanner(); } };

    // speech
    private SpeechRecognizer sr;
    private boolean listening;
    private String partial = "";
    private TextToSpeech tts;
    private boolean ttsReady;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        instance = this;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        startFg();
        buildBubble();
        buildPanel();
        tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() {
            @Override public void onInit(int s) {
                if (s == TextToSpeech.SUCCESS) { tts.setLanguage(Locale.US); ttsReady = true; }
            }
        });
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        instance = null;
        h.removeCallbacksAndMessages(null);
        safeRemove(bubble);
        if (panelShown) safeRemove(panel);
        if (bannerShown) safeRemove(banner);
        if (sr != null) { try { sr.destroy(); } catch (Exception ignored) {} }
        if (tts != null) tts.shutdown();
        super.onDestroy();
    }

    private void safeRemove(View v) {
        try { if (v != null && v.getParent() != null) wm.removeView(v); } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------------ foreground
    private void startFg() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CH, "فقاعة الترجمة", NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(ch);
        }
        int piFlags = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, BubbleService.class).setAction(ACTION_STOP), piFlags);
        PendingIntent open = PendingIntent.getActivity(this, 2,
                new Intent(this, MainActivity.class), piFlags);
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        nb.setSmallIcon(android.R.drawable.ic_btn_speak_now)
          .setContentTitle("MHM Translate يعمل")
          .setContentText("اضغط الفقاعة 🎙 وتكلم بالعربي")
          .setContentIntent(open)
          .setOngoing(true)
          .addAction(android.R.drawable.ic_menu_close_clear_cancel, "إيقاف", stop);
        Notification n = nb.build();
        if (Build.VERSION.SDK_INT >= 30) {
            int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
            try { startForeground(7, n, type); }
            catch (Exception e) { startForeground(7, n); }
        } else {
            startForeground(7, n);
        }
    }

    // ------------------------------------------------------------------ helpers
    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private static int ovType() {
        return Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    private int screenW() { DisplayMetrics m = getResources().getDisplayMetrics(); return m.widthPixels; }
    private int screenH() { DisplayMetrics m = getResources().getDisplayMetrics(); return m.heightPixels; }

    private GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private TextView label(String s, int color, float size, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(size);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button btn(String s, int bg, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(13);
        b.setTextColor(Color.WHITE);
        b.setBackground(rounded(bg, 10));
        b.setPadding(dp(6), 0, dp(6), 0);
        b.setMinHeight(0);
        b.setMinimumHeight(dp(40));
        b.setOnClickListener(l);
        return b;
    }

    private LinearLayout row(View... vs) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        for (View v : vs) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            lp.setMargins(dp(3), dp(3), dp(3), dp(3));
            r.addView(v, lp);
        }
        return r;
    }

    private void toast(String s) { android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show(); }

    // ------------------------------------------------------------------ bubble
    private void buildBubble() {
        bubble = new TextView(this);
        bubble.setText("🎙");
        bubble.setTextSize(24);
        bubble.setGravity(Gravity.CENTER);
        bubbleBg = new GradientDrawable();
        bubbleBg.setShape(GradientDrawable.OVAL);
        bubbleBg.setColor(0xFF1F4FD1);
        bubbleBg.setStroke(dp(2), Color.WHITE);
        bubble.setBackground(bubbleBg);
        if (Build.VERSION.SDK_INT >= 21) bubble.setElevation(dp(6));

        bp = new WindowManager.LayoutParams(dp(58), dp(58), ovType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        bp.gravity = Gravity.TOP | Gravity.START;
        bp.x = Prefs.bubbleX(this, screenW() - dp(70));
        bp.y = Prefs.bubbleY(this, screenH() / 3);

        bubble.setOnTouchListener(new View.OnTouchListener() {
            float sx, sy; int ox, oy; boolean drag, longDone;
            final Runnable longPress = new Runnable() {
                @Override public void run() {
                    if (drag) return;
                    longDone = true;
                    showPanel();
                    translateClipboard();
                }
            };
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        sx = e.getRawX(); sy = e.getRawY(); ox = bp.x; oy = bp.y; drag = false; longDone = false;
                        h.postDelayed(longPress, 600);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - sx, dy = e.getRawY() - sy;
                        if (!drag && (Math.abs(dx) > dp(8) || Math.abs(dy) > dp(8))) { drag = true; h.removeCallbacks(longPress); }
                        if (drag) {
                            bp.x = (int) (ox + dx); bp.y = (int) (oy + dy);
                            try { wm.updateViewLayout(bubble, bp); } catch (Exception ignored) {}
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        h.removeCallbacks(longPress);
                        if (drag) Prefs.setBubble(BubbleService.this, bp.x, bp.y);
                        else if (!longDone) onBubbleTap();
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        h.removeCallbacks(longPress);
                        return true;
                }
                return false;
            }
        });
        wm.addView(bubble, bp);
    }

    private void setBubbleRecording(boolean rec) {
        bubbleBg.setColor(rec ? 0xFFD32F2F : 0xFF1F4FD1);
        bubble.setText(rec ? "⏹" : "🎙");
    }

    private void onBubbleTap() {
        if (listening) {
            try { sr.stopListening(); } catch (Exception ignored) {}
            status("⏳ جاري المعالجة...");
            return;
        }
        showPanel();
        startListening();
    }

    // ------------------------------------------------------------------ panel
    private void buildPanel() {
        panel = new LinearLayout(this) {
            @Override public boolean dispatchKeyEvent(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                    if (e.getAction() == KeyEvent.ACTION_UP) hidePanel();
                    return true;
                }
                return super.dispatchKeyEvent(e);
            }
        };
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(rounded(0xFFFFFFFF, 18));
        panel.setPadding(dp(12), dp(10), dp(12), dp(10));
        if (Build.VERSION.SDK_INT >= 21) panel.setElevation(dp(10));
        panel.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        // header
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = label("⠿ MHM ترجمة", 0xFF1F4FD1, 16, true);
        title.setPadding(0, dp(6), 0, dp(6));
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(headBtn("⬆", new View.OnClickListener() { @Override public void onClick(View v) { movePanel(true); } }));
        head.addView(headBtn("⬇", new View.OnClickListener() { @Override public void onClick(View v) { movePanel(false); } }));
        minBtn = headBtn("➖", new View.OnClickListener() { @Override public void onClick(View v) { toggleMinimize(); } });
        head.addView(minBtn);
        head.addView(headBtn("✕", new View.OnClickListener() { @Override public void onClick(View v) { hidePanel(); } }));
        // drag the window by its title bar
        head.setOnTouchListener(new View.OnTouchListener() {
            float sx, sy; int ox, oy;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        sx = e.getRawX(); sy = e.getRawY(); ox = pp.x; oy = pp.y; return true;
                    case MotionEvent.ACTION_MOVE:
                        pp.x = (int) (ox + (e.getRawX() - sx));
                        pp.y = Math.max(0, (int) (oy + (e.getRawY() - sy)));
                        try { wm.updateViewLayout(panel, pp); } catch (Exception ignored) {}
                        return true;
                    case MotionEvent.ACTION_UP:
                        Prefs.setPanel(BubbleService.this, pp.x, pp.y);
                        return true;
                }
                return false;
            }
        });
        panel.addView(head);

        statusTv = label("", 0xFF666666, 12, false);
        panel.addView(statusTv);

        final int maxH = (int) (screenH() * 0.62f);
        ScrollView sv = new ScrollView(this) {
            @Override protected void onMeasure(int w, int hs) {
                super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST));
            }
        };
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        sv.addView(body);
        bodyScroll = sv;
        panel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // what I said (editable)
        body.addView(label("🗣 قلتَ (يمكنك التعديل):", 0xFF333333, 12, true));
        arEdit = new EditText(this);
        arEdit.setTextSize(16);
        arEdit.setTextColor(0xFF111111);
        arEdit.setBackground(rounded(0xFFF1F3F8, 10));
        arEdit.setPadding(dp(10), dp(8), dp(10), dp(8));
        arEdit.setMinLines(1);
        arEdit.setMaxLines(4);
        arEdit.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        arEdit.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (!panelFocusable) setPanelFocusable(true);
                return false;
            }
        });
        body.addView(arEdit);

        // result box
        resultBox = new LinearLayout(this);
        resultBox.setOrientation(LinearLayout.VERTICAL);
        resultBox.setVisibility(View.GONE);
        body.addView(resultBox);

        resultBox.addView(spacer(6));
        resultBox.addView(label("🇬🇧 بالإنجليزي:", 0xFF333333, 12, true));
        enTv = label("", 0xFF0D2E8A, 18, true);
        enTv.setTextIsSelectable(true);
        enTv.setBackground(rounded(0xFFE8EEFF, 10));
        enTv.setPadding(dp(10), dp(8), dp(10), dp(8));
        enTv.setTextDirection(View.TEXT_DIRECTION_LTR);
        resultBox.addView(enTv);

        resultBox.addView(spacer(6));
        resultBox.addView(label("🔁 المعنى بالعربي (للتأكد):", 0xFF333333, 12, true));
        backTv = label("", 0xFF1B5E20, 15, false);
        backTv.setBackground(rounded(0xFFE9F7EC, 10));
        backTv.setPadding(dp(10), dp(8), dp(10), dp(8));
        resultBox.addView(backTv);

        noteTv = label("", 0xFFB45309, 12, false);
        noteTv.setPadding(0, dp(4), 0, 0);
        resultBox.addView(noteTv);

        resultBox.addView(row(
                btn("✔ ضعها في خانة الكتابة", 0xFF2E7D32, new View.OnClickListener() { @Override public void onClick(View v) { insert(false); } }),
                btn("📤 ضع وأرسل", 0xFF1565C0, new View.OnClickListener() { @Override public void onClick(View v) { insert(true); } })));
        resultBox.addView(row(
                btn("📋 نسخ", 0xFF546E7A, new View.OnClickListener() { @Override public void onClick(View v) { copy(lastEnglish); toast("تم النسخ"); } }),
                btn("🔊 استمع", 0xFF6A1B9A, new View.OnClickListener() { @Override public void onClick(View v) { speak(lastEnglish); } }),
                btn("🔄 ترجم مجدداً", 0xFF8D6E63, new View.OnClickListener() { @Override public void onClick(View v) { translateArabic(arEdit.getText().toString()); } })));

        body.addView(spacer(4));
        body.addView(row(
                btn("🎙 تكلم", 0xFFD32F2F, new View.OnClickListener() { @Override public void onClick(View v) { startListening(); } }),
                btn("✍ ترجم ما كتبته", 0xFF00838F, new View.OnClickListener() { @Override public void onClick(View v) { translateTyped(); } })));
        body.addView(row(
                btn("💬 ترجم رسائل الشاشة", 0xFF37474F, new View.OnClickListener() { @Override public void onClick(View v) { translateVisible(); } }),
                btn("📋 ترجم المنسوخ", 0xFF5D4037, new View.OnClickListener() { @Override public void onClick(View v) { translateClipboard(); } })));

        // incoming translations
        incomingBox = new LinearLayout(this);
        incomingBox.setOrientation(LinearLayout.VERTICAL);
        body.addView(incomingBox);

        pp = new WindowManager.LayoutParams(screenW() - dp(16), ViewGroup.LayoutParams.WRAP_CONTENT, ovType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        pp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        pp.x = Prefs.panelX(this);
        pp.y = Prefs.panelY(this, dp(36));
        pp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
    }

    private TextView headBtn(String s, View.OnClickListener l) {
        TextView t = label(s, 0xFF37474F, 17, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(rounded(0xFFECEFF1, 8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(36), dp(34));
        lp.setMargins(dp(3), 0, dp(3), 0);
        t.setLayoutParams(lp);
        t.setOnClickListener(l);
        return t;
    }

    /** Jump the window to the top or bottom of the screen so you can read the chat behind it. */
    private void movePanel(boolean top) {
        int hgt = panel.getHeight() > 0 ? panel.getHeight() : dp(300);
        pp.x = 0;
        pp.y = top ? dp(24) : Math.max(0, screenH() - hgt - dp(56));
        try { wm.updateViewLayout(panel, pp); } catch (Exception ignored) {}
        Prefs.setPanel(this, pp.x, pp.y);
    }

    /** Shrink the window to its title bar (tap again to restore). */
    private void toggleMinimize() {
        minimized = !minimized;
        bodyScroll.setVisibility(minimized ? View.GONE : View.VISIBLE);
        statusTv.setVisibility(minimized || TextUtils.isEmpty(statusTv.getText()) ? View.GONE : View.VISIBLE);
        minBtn.setText(minimized ? "➕" : "➖");
    }

    private View spacer(int h) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(h)));
        return v;
    }

    private void setPanelFocusable(boolean f) {
        panelFocusable = f;
        if (f) pp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        else pp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        if (panelShown) { try { wm.updateViewLayout(panel, pp); } catch (Exception ignored) {} }
    }

    private void showPanel() {
        if (minimized) toggleMinimize();
        if (panelShown) return;
        panelFocusable = false;
        pp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        try { wm.addView(panel, pp); panelShown = true; } catch (Exception e) { toast("تعذّر فتح النافذة"); }
        removeBanner();
        // keep the bubble above the panel
        try { wm.removeView(bubble); wm.addView(bubble, bp); } catch (Exception ignored) {}
    }

    public void hidePanel() {
        if (listening) { try { sr.cancel(); } catch (Exception ignored) {} listening = false; setBubbleRecording(false); }
        if (panelShown) { safeRemove(panel); panelShown = false; }
    }

    private void status(String s) { statusTv.setText(s); statusTv.setVisibility(TextUtils.isEmpty(s) ? View.GONE : View.VISIBLE); }

    // ------------------------------------------------------------------ speech
    private void startListening() {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            status("❌ لا يوجد إذن الميكروفون — افتح التطبيق وامنحه الإذن");
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status("❌ خدمة تحويل الصوت لنص غير متوفرة — ثبّت أو حدّث تطبيق Google");
            return;
        }
        if (sr == null) {
            sr = SpeechRecognizer.createSpeechRecognizer(this);
            sr.setRecognitionListener(listener);
        }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-JO");
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar-JO");
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L);
        partial = "";
        arEdit.setText("");
        resultBox.setVisibility(View.GONE);
        listening = true;
        setBubbleRecording(true);
        status("🎙 تكلّم الآن بالعربي... (اضغط الفقاعة ⏹ للإنهاء)");
        try { sr.startListening(i); }
        catch (Exception e) { listening = false; setBubbleRecording(false); status("❌ تعذّر تشغيل الميكروفون"); }
    }

    private final RecognitionListener listener = new RecognitionListener() {
        @Override public void onReadyForSpeech(Bundle b) {}
        @Override public void onBeginningOfSpeech() {}
        @Override public void onRmsChanged(float v) {}
        @Override public void onBufferReceived(byte[] b) {}
        @Override public void onEndOfSpeech() { status("⏳ جاري المعالجة..."); }
        @Override public void onEvent(int t, Bundle b) {}

        @Override public void onPartialResults(Bundle b) {
            ArrayList<String> l = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (l != null && !l.isEmpty() && !TextUtils.isEmpty(l.get(0))) {
                partial = l.get(0);
                arEdit.setText(partial);
            }
        }

        @Override public void onResults(Bundle b) {
            listening = false;
            setBubbleRecording(false);
            ArrayList<String> l = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            String t = (l != null && !l.isEmpty()) ? l.get(0) : partial;
            if (TextUtils.isEmpty(t)) { status("لم أسمع كلاماً واضحاً — اضغط 🎙 وحاول مرة أخرى"); return; }
            arEdit.setText(t);
            translateArabic(t);
        }

        @Override public void onError(int code) {
            listening = false;
            setBubbleRecording(false);
            if (!TextUtils.isEmpty(partial)) { translateArabic(partial); return; }
            String m;
            switch (code) {
                case SpeechRecognizer.ERROR_NO_MATCH:
                case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: m = "لم أسمع كلاماً واضحاً — اضغط 🎙 وحاول مرة أخرى"; break;
                case SpeechRecognizer.ERROR_NETWORK:
                case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: m = "❌ مشكلة إنترنت في تحويل الصوت"; break;
                case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: m = "❌ لا يوجد إذن الميكروفون"; break;
                case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                    try { sr.cancel(); } catch (Exception ignored) {}
                    m = "الميكروفون مشغول — حاول مرة أخرى"; break;
                default: m = "❌ خطأ في التعرف على الصوت (" + code + ")";
            }
            status(m);
        }
    };

    // ------------------------------------------------------------------ translate
    private void translateArabic(String text) {
        text = text == null ? "" : text.trim();
        if (text.isEmpty()) { status("لا يوجد نص للترجمة"); return; }
        status("⏳ جاري الترجمة...");
        Tr.arToEn(this, text, lastIncoming, new Tr.Cb() {
            @Override public void done(Tr.Result r, String err) {
                if (r == null) { status("❌ " + err); return; }
                lastEnglish = r.main;
                Tr.markMine(r.main);
                enTv.setText(r.main);
                backTv.setText(TextUtils.isEmpty(r.back) ? "—" : r.back);
                String note = r.note;
                noteTv.setText(TextUtils.isEmpty(note) ? "" : "⚠️ " + note);
                noteTv.setVisibility(TextUtils.isEmpty(note) ? View.GONE : View.VISIBLE);
                resultBox.setVisibility(View.VISIBLE);
                status("✅ تمت الترجمة (" + r.engine + ") — راجع المعنى ثم اضغط «ضعها في خانة الكتابة» أو «نسخ»");
            }
        });
    }

    private void insert(boolean send) {
        if (TextUtils.isEmpty(lastEnglish)) return;
        WaAccessibilityService a = WaAccessibilityService.instance;
        if (a == null) {
            copy(lastEnglish);
            if (Prefs.hasWaHelper(this)) {
                status("⚠️ خدمة «خانة الكتابة» غير مفعّلة (من إعدادات إمكانية الوصول) — تم النسخ، الصقها يدوياً");
            } else {
                hidePanel();
                toast("✅ تم النسخ — اضغط مطولاً على خانة الكتابة في واتساب ← لصق");
            }
            return;
        }
        if (a.insertText(lastEnglish, send)) {
            hidePanel();
            toast(send ? "تم الإرسال ✅" : "وُضعت في خانة الكتابة ✅");
        } else {
            copy(lastEnglish);
            status("⚠️ لم أجد خانة كتابة مفتوحة — اضغط على خانة الكتابة في المحادثة أولاً. تم النسخ، الصقها يدوياً");
        }
    }

    private void translateTyped() {
        WaAccessibilityService a = WaAccessibilityService.instance;
        if (a == null) { status(Prefs.hasWaHelper(this) ? "⚠️ فعّل خدمة MHM في إمكانية الوصول أولاً" : "في النسخة الخفيفة: حدّد النص في واتساب واختر «ترجم MHM» من القائمة"); return; }
        String t = a.entryText().trim();
        if (t.isEmpty()) { status("خانة الكتابة فارغة — اكتب بالعربي في المحادثة ثم اضغط هنا"); return; }
        if (Tr.isArabic(t)) {
            arEdit.setText(t);
            translateArabic(t);
        } else {
            translateIncoming(t, true);
        }
    }

    private void translateVisible() {
        WaAccessibilityService a = WaAccessibilityService.instance;
        if (a == null) { status(Prefs.hasWaHelper(this) ? "⚠️ فعّل خدمة MHM في إمكانية الوصول أولاً" : "في النسخة الخفيفة: حدّد النص في واتساب واختر «ترجم MHM» من القائمة"); return; }
        List<String> msgs = a.visibleIncomingEnglish(5);
        if (msgs.isEmpty()) { status("لا توجد رسائل إنجليزية ظاهرة على الشاشة"); return; }
        incomingBox.removeAllViews();
        status("⏳ ترجمة " + msgs.size() + " رسائل...");
        for (String m : msgs) translateIncoming(m, false);
    }

    private void translateClipboard() {
        setPanelFocusable(true); // Android only lets the focused app read the clipboard
        h.postDelayed(new Runnable() {
            @Override public void run() {
                String t = "";
                try {
                    ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    ClipData cd = cm.getPrimaryClip();
                    if (cd != null && cd.getItemCount() > 0 && cd.getItemAt(0).getText() != null)
                        t = cd.getItemAt(0).getText().toString().trim();
                } catch (Exception ignored) {}
                setPanelFocusable(false); // give focus back to the chat app
                if (t.isEmpty()) { status("الحافظة فارغة — انسخ رسالة أولاً، أو حدّد النص واختر «ترجم MHM»"); return; }
                if (Tr.isArabic(t)) { arEdit.setText(t); translateArabic(t); }
                else { incomingBox.removeAllViews(); translateIncoming(t, true); }
            }
        }, 200);
    }

    /** English → Arabic, shown as a card in the panel. */
    private void translateIncoming(final String en, final boolean single) {
        lastIncoming = en;
        if (single) status("⏳ جاري الترجمة...");
        Tr.enToAr(this, en, new Tr.Cb() {
            @Override public void done(Tr.Result r, String err) {
                if (r == null) { status("❌ " + err); return; }
                addIncomingCard(en, r);
                status("✅ تمت الترجمة (" + r.engine + ")");
            }
        });
    }

    private void addIncomingCard(String en, Tr.Result r) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(0xFFFFF8E1, 10));
        card.setPadding(dp(10), dp(8), dp(10), dp(8));
        TextView e = label(en, 0xFF555555, 13, false);
        e.setTextDirection(View.TEXT_DIRECTION_LTR);
        card.addView(e);
        TextView a = label(r.main, 0xFF111111, 16, true);
        a.setTextIsSelectable(true);
        card.addView(a);
        if (!TextUtils.isEmpty(r.note)) card.addView(label("💡 " + r.note, 0xFFB45309, 12, false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(6), 0, 0);
        incomingBox.addView(card, 0, lp);
        while (incomingBox.getChildCount() > 8) incomingBox.removeViewAt(incomingBox.getChildCount() - 1);
    }

    // ------------------------------------------------------------------ automatic incoming translation
    /** Called by the accessibility service when a new English message arrives in the open chat. */
    public void onIncoming(final String en) {
        lastIncoming = en;
        Tr.enToAr(this, en, new Tr.Cb() {
            @Override public void done(Tr.Result r, String err) {
                if (r == null) return;
                addIncomingCard(en, r);
                if (!panelShown) showBanner(en, r);
            }
        });
    }

    private void showBanner(String en, Tr.Result r) {
        if (banner == null) {
            banner = new TextView(this);
            banner.setTextColor(Color.WHITE);
            banner.setTextSize(15);
            banner.setBackground(rounded(0xEE1B2331, 14));
            banner.setPadding(dp(14), dp(10), dp(14), dp(10));
            banner.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { removeBanner(); showPanel(); }
            });
            banp = new WindowManager.LayoutParams(screenW() - dp(24), ViewGroup.LayoutParams.WRAP_CONTENT, ovType(),
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSLUCENT);
            banp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            banp.y = dp(30);
        }
        String shortEn = en.length() > 90 ? en.substring(0, 90) + "…" : en;
        String txt = "💬 " + shortEn + "\n🇯🇴 " + r.main + (TextUtils.isEmpty(r.note) ? "" : "\n💡 " + r.note);
        banner.setText(txt);
        if (!bannerShown) {
            try { wm.addView(banner, banp); bannerShown = true; } catch (Exception ignored) {}
        }
        h.removeCallbacks(hideBanner);
        h.postDelayed(hideBanner, 12000);
    }

    private void removeBanner() {
        h.removeCallbacks(hideBanner);
        if (bannerShown) { safeRemove(banner); bannerShown = false; }
    }

    // ------------------------------------------------------------------ misc
    private void copy(String s) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("MHM", s));
    }

    private void speak(String s) {
        if (!ttsReady || TextUtils.isEmpty(s)) { toast("القارئ الصوتي غير جاهز"); return; }
        tts.speak(s, TextToSpeech.QUEUE_FLUSH, null, "mhm");
    }
}
