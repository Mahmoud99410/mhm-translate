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
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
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

/**
 * Floating 🎙 bubble + small translation window that works over any app.
 *  - Arabic → casual English: record (until you press stop) or type, then copy the English.
 *  - English → Arabic: paste a message to understand it.
 */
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
    private boolean panelShown, panelFocusable, minimized;
    private ScrollView bodyScroll;
    private TextView minBtn, statusTv;

    private EditText arEdit, enEdit;
    private Button recBtn;
    private LinearLayout arResult, enResult;
    private TextView enOut, backOut, arNote, arOut, enNote;
    private String lastEnglish = "", lastArabic = "", lastIncoming = "";

    // continuous speech
    private SpeechRecognizer sr;
    private boolean wantRec, session;
    private final StringBuilder heard = new StringBuilder();
    private String partial = "";
    private int errorsInRow;
    private AudioManager am;
    private boolean muted;
    private final java.util.List<Integer> mutedStreams = new java.util.ArrayList<>();
    private int savedRinger = -1;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        instance = this;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        am = (AudioManager) getSystemService(AUDIO_SERVICE);
        startFg();
        buildBubble();
        buildPanel();
        BubbleTileService.refresh(this);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) stopSelf();
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        instance = null;
        wantRec = false;
        h.removeCallbacksAndMessages(null);
        mute(false);
        safeRemove(bubble);
        if (panelShown) safeRemove(panel);
        if (sr != null) { try { sr.destroy(); } catch (Exception ignored) {} }
        super.onDestroy();
        BubbleTileService.refresh(this);
    }

    private void safeRemove(View v) {
        try { if (v != null && v.getParent() != null) wm.removeView(v); } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------------ foreground
    private void startFg() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CH, "فقاعة الترجمة", NotificationManager.IMPORTANCE_LOW));
        }
        int piFlags = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, BubbleService.class).setAction(ACTION_STOP), piFlags);
        PendingIntent open = PendingIntent.getActivity(this, 2, new Intent(this, MainActivity.class), piFlags);
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        nb.setSmallIcon(android.R.drawable.ic_btn_speak_now)
          .setContentTitle("MHM Translate يعمل")
          .setContentText("اضغط الفقاعة 🎙 وتكلم بالعربي")
          .setContentIntent(open)
          .setOngoing(true)
          .addAction(android.R.drawable.ic_menu_close_clear_cancel, "إيقاف", stop);
        Notification n = nb.build();
        if (Build.VERSION.SDK_INT >= 30) {
            try { startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE); }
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
        b.setTextSize(14);
        b.setTextColor(Color.WHITE);
        b.setBackground(rounded(bg, 10));
        b.setPadding(dp(6), 0, dp(6), 0);
        b.setMinHeight(0);
        b.setMinimumHeight(dp(42));
        b.setOnClickListener(l);
        return b;
    }

    private LinearLayout row(View... vs) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        for (View v : vs) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
            lp.setMargins(dp(3), dp(4), dp(3), dp(4));
            r.addView(v, lp);
        }
        return r;
    }

    private EditText field(String hint, boolean ltr) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setTextSize(16);
        e.setTextColor(0xFF111111);
        e.setHintTextColor(0xFF9E9E9E);
        e.setBackground(rounded(0xFFF1F3F8, 10));
        e.setPadding(dp(10), dp(8), dp(10), dp(8));
        e.setMinLines(1);
        e.setMaxLines(5);
        e.setTextDirection(ltr ? View.TEXT_DIRECTION_ANY_RTL : View.TEXT_DIRECTION_ANY_RTL);
        e.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent ev) {
                if (!panelFocusable) setPanelFocusable(true); // allow typing / pasting
                return false;
            }
        });
        return e;
    }

    private TextView outBox(int textColor, int bg, float size, boolean bold) {
        TextView t = label("", textColor, size, bold);
        t.setTextIsSelectable(true);
        t.setBackground(rounded(bg, 10));
        t.setPadding(dp(10), dp(8), dp(10), dp(8));
        return t;
    }

    private View spacer(int hh) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(hh)));
        return v;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(0xFFE0E0E0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        lp.setMargins(0, dp(10), 0, dp(8));
        v.setLayoutParams(lp);
        return v;
    }

    private void toast(String s) { android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show(); }

    private void status(String s) {
        statusTv.setText(s);
        statusTv.setVisibility(TextUtils.isEmpty(s) || minimized ? View.GONE : View.VISIBLE);
    }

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
        bubble.setElevation(dp(6));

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
                    pasteAndTranslate();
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
                        else if (!longDone) { showPanel(); toggleRecording(); }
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

    // ------------------------------------------------------------------ panel
    private void buildPanel() {
        panel = new LinearLayout(this) {
            @Override public boolean dispatchKeyEvent(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                    if (e.getAction() == KeyEvent.ACTION_UP) {
                        if (panelFocusable) setPanelFocusable(false); else hidePanel();
                    }
                    return true;
                }
                return super.dispatchKeyEvent(e);
            }
            @Override public boolean onTouchEvent(MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_OUTSIDE) {   // tapped the app behind → give it focus back
                    if (panelFocusable) setPanelFocusable(false);
                    return false;
                }
                return super.onTouchEvent(e);
            }
        };
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(rounded(0xFFFFFFFF, 18));
        panel.setPadding(dp(12), dp(8), dp(12), dp(10));
        panel.setElevation(dp(10));
        panel.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        // ---- header (drag to move)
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
        statusTv.setSingleLine(true);
        statusTv.setEllipsize(TextUtils.TruncateAt.END);
        statusTv.setVisibility(View.GONE);
        panel.addView(statusTv);

        final int maxH = (int) (screenH() * 0.62f);
        bodyScroll = new ScrollView(this) {
            @Override protected void onMeasure(int w, int hs) {
                super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST));
            }
        };
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        bodyScroll.addView(body);
        panel.addView(bodyScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ===== Section 1: Arabic → English
        body.addView(label("🎙 عربي ← إنجليزي", 0xFF1F4FD1, 14, true));
        arEdit = field("تكلم بالضغط على 🎙 أو اكتب بالعربي هنا", false);
        body.addView(arEdit);
        recBtn = btn("🎙 ابدأ التسجيل", 0xFFD32F2F, new View.OnClickListener() { @Override public void onClick(View v) { toggleRecording(); } });
        body.addView(row(recBtn,
                btn("🔄 ترجم", 0xFF1565C0, new View.OnClickListener() { @Override public void onClick(View v) { translateArabic(arEdit.getText().toString()); } })));

        arResult = new LinearLayout(this);
        arResult.setOrientation(LinearLayout.VERTICAL);
        arResult.setVisibility(View.GONE);
        body.addView(arResult);
        arResult.addView(label("🇬🇧 بالإنجليزي:", 0xFF333333, 12, true));
        enOut = outBox(0xFF0D2E8A, 0xFFE8EEFF, 18, true);
        enOut.setTextDirection(View.TEXT_DIRECTION_LTR);
        arResult.addView(enOut);
        arResult.addView(spacer(4));
        arResult.addView(label("🔁 المعنى بالعربي (للتأكد):", 0xFF333333, 12, true));
        backOut = outBox(0xFF1B5E20, 0xFFE9F7EC, 15, false);
        arResult.addView(backOut);
        arNote = label("", 0xFFB45309, 11, false);
        arNote.setPadding(0, dp(2), 0, 0);
        arResult.addView(arNote);
        Button copyEn = btn("📋 نسخ الإنجليزي", 0xFF2E7D32, new View.OnClickListener() {
            @Override public void onClick(View v) { copy(lastEnglish); toast("تم النسخ ✅ — الصقه في المحادثة"); }
        });
        arResult.addView(row(copyEn));

        body.addView(divider());

        // ===== Section 2: English → Arabic (paste)
        body.addView(label("📋 إنجليزي ← عربي (لتفهم الرسالة)", 0xFF1F4FD1, 14, true));
        enEdit = field("الصق هنا الرسالة الإنجليزية", true);
        body.addView(enEdit);
        body.addView(row(
                btn("📋 الصق وترجم", 0xFF5D4037, new View.OnClickListener() { @Override public void onClick(View v) { pasteAndTranslate(); } }),
                btn("🔄 ترجم", 0xFF1565C0, new View.OnClickListener() { @Override public void onClick(View v) { translateEnglish(enEdit.getText().toString()); } })));

        enResult = new LinearLayout(this);
        enResult.setOrientation(LinearLayout.VERTICAL);
        enResult.setVisibility(View.GONE);
        body.addView(enResult);
        arOut = outBox(0xFF111111, 0xFFFFF8E1, 17, true);
        enResult.addView(arOut);
        enNote = label("", 0xFFB45309, 11, false);
        enNote.setPadding(0, dp(2), 0, 0);
        enResult.addView(enNote);
        enResult.addView(row(btn("📋 نسخ العربي", 0xFF546E7A, new View.OnClickListener() {
            @Override public void onClick(View v) { copy(lastArabic); toast("تم النسخ ✅"); }
        })));

        pp = new WindowManager.LayoutParams(screenW() - dp(16), ViewGroup.LayoutParams.WRAP_CONTENT, ovType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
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
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(38), dp(36));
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
        if (minimized && panelFocusable) setPanelFocusable(false);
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
        // keep the bubble above the panel
        try { wm.removeView(bubble); wm.addView(bubble, bp); } catch (Exception ignored) {}
    }

    public void hidePanel() {
        if (wantRec || session) cancelRecording();
        if (panelShown) { safeRemove(panel); panelShown = false; }
    }

    // ------------------------------------------------------------------ continuous recording
    // Android's recognizer stops after a short silence, so we restart it automatically
    // and keep adding the text until YOU press stop.

    private void toggleRecording() {
        if (wantRec) stopRecording(); else startRecording();
    }

    private void setRecUi(boolean rec) {
        bubbleBg.setColor(rec ? 0xFFD32F2F : 0xFF1F4FD1);
        bubble.setText(rec ? "⏹" : "🎙");
        recBtn.setText(rec ? "⏹ إيقاف التسجيل" : "🎙 ابدأ التسجيل");
        recBtn.setBackground(rounded(rec ? 0xFF424242 : 0xFFD32F2F, 10));
    }

    private void startRecording() {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            status("❌ لا يوجد إذن الميكروفون — افتح التطبيق وامنحه الإذن");
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status("❌ خدمة تحويل الصوت لنص غير متوفرة — ثبّت أو حدّث تطبيق Google");
            return;
        }
        if (panelFocusable) setPanelFocusable(false);
        wantRec = true;
        session = true;
        errorsInRow = 0;
        heard.setLength(0);
        partial = "";
        arEdit.setText("");
        arResult.setVisibility(View.GONE);
        setRecUi(true);
        mute(true);
        status("🎙 أسجّل... تكلّم براحتك، واضغط ⏹ عندما تنتهي");
        listenOnce();
    }

    private final Runnable listenRunnable = new Runnable() { @Override public void run() { listenOnce(); } };

    private void listenOnce() {
        if (!wantRec) return;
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
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 10000L);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 10000L);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 600000L);
        if (Build.VERSION.SDK_INT >= 33) {
            // one continuous session (no restarts → no repeated beeps) where the recognizer supports it
            i.putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS);
        }
        try { sr.startListening(i); }
        catch (Exception e) { h.postDelayed(listenRunnable, 500); }
    }

    private void stopRecording() {
        wantRec = false;
        setRecUi(false);
        status("⏳ جاري المعالجة...");
        h.removeCallbacks(listenRunnable);
        try { sr.stopListening(); } catch (Exception ignored) {}
        // if the recognizer doesn't answer quickly, finish with what we have
        h.postDelayed(finishRunnable, 2500);
    }

    private void cancelRecording() {
        wantRec = false;
        session = false;
        h.removeCallbacks(listenRunnable);
        h.removeCallbacks(finishRunnable);
        try { if (sr != null) sr.cancel(); } catch (Exception ignored) {}
        mute(false);
        setRecUi(false);
    }

    private final Runnable finishRunnable = new Runnable() { @Override public void run() { finishRecording(); } };

    private void finishRecording() {
        if (!session) return;
        session = false;
        h.removeCallbacks(finishRunnable);
        mute(false);
        String text = currentText();
        arEdit.setText(text);
        if (text.isEmpty()) { status("لم أسمع كلاماً واضحاً — اضغط 🎙 وحاول مرة أخرى"); return; }
        translateArabic(text);
    }

    private String currentText() {
        String a = heard.toString().trim();
        String p = partial == null ? "" : partial.trim();
        return (a + (a.isEmpty() || p.isEmpty() ? "" : " ") + p).trim();
    }

    private void commitPartial(String t) {
        if (!TextUtils.isEmpty(t)) {
            if (heard.length() > 0) heard.append(' ');
            heard.append(t.trim());
        }
        partial = "";
    }

    private final RecognitionListener listener = new RecognitionListener() {
        @Override public void onReadyForSpeech(Bundle b) {}
        @Override public void onBeginningOfSpeech() {}
        @Override public void onRmsChanged(float v) {}
        @Override public void onBufferReceived(byte[] b) {}
        @Override public void onEndOfSpeech() {}
        @Override public void onEvent(int t, Bundle b) {}

        @Override public void onPartialResults(Bundle b) {
            ArrayList<String> l = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (l != null && !l.isEmpty() && !TextUtils.isEmpty(l.get(0))) {
                partial = l.get(0);
                arEdit.setText(currentText());
            }
        }

        // continuous (segmented) session: a piece of speech is ready, keep listening without restarting
        @Override public void onSegmentResults(Bundle b) {
            errorsInRow = 0;
            ArrayList<String> l = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            commitPartial((l != null && !l.isEmpty()) ? l.get(0) : partial);
            arEdit.setText(currentText());
        }

        @Override public void onEndOfSegmentedSession() {
            if (wantRec) h.postDelayed(listenRunnable, 120);
            else finishRecording();
        }

        @Override public void onResults(Bundle b) {
            errorsInRow = 0;
            ArrayList<String> l = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            commitPartial((l != null && !l.isEmpty()) ? l.get(0) : partial);
            arEdit.setText(currentText());
            if (wantRec) h.postDelayed(listenRunnable, 120);   // keep listening
            else finishRecording();
        }

        @Override public void onError(int code) {
            commitPartial(partial);
            if (!wantRec) { finishRecording(); return; }
            if (code == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                cancelRecording();
                status("❌ لا يوجد إذن الميكروفون");
                return;
            }
            boolean silence = code == SpeechRecognizer.ERROR_NO_MATCH || code == SpeechRecognizer.ERROR_SPEECH_TIMEOUT;
            if (!silence && ++errorsInRow > 8) {
                stopRecording();
                status("❌ مشكلة في الميكروفون أو الإنترنت — تم إيقاف التسجيل");
                return;
            }
            if (code == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) { try { sr.cancel(); } catch (Exception ignored) {} }
            boolean net = code == SpeechRecognizer.ERROR_NETWORK || code == SpeechRecognizer.ERROR_NETWORK_TIMEOUT;
            h.postDelayed(listenRunnable, net ? 1200 : 200);   // silence or hiccup → keep listening
        }
    };

    /**
     * Silences the recognizer's "beep" while recording. Phones play it on different sound channels,
     * so every likely channel is muted during recording and restored right after.
     */
    private void mute(boolean on) {
        if (Build.VERSION.SDK_INT < 23 || am == null || muted == on) return;
        if (on) {
            try { savedRinger = am.getRingerMode(); } catch (Exception e) { savedRinger = -1; }
            int[] streams = {AudioManager.STREAM_MUSIC, AudioManager.STREAM_SYSTEM, AudioManager.STREAM_NOTIFICATION};
            mutedStreams.clear();
            for (int st : streams) {
                try {
                    if (am.isStreamMute(st)) continue;          // already silent — leave it as the user set it
                    am.adjustStreamVolume(st, AudioManager.ADJUST_MUTE, 0);
                    mutedStreams.add(st);
                } catch (Exception ignored) {}
            }
            muted = true;
        } else {
            for (int st : mutedStreams) {
                try { am.adjustStreamVolume(st, AudioManager.ADJUST_UNMUTE, 0); } catch (Exception ignored) {}
            }
            mutedStreams.clear();
            try {
                if (savedRinger >= 0 && am.getRingerMode() != savedRinger) am.setRingerMode(savedRinger);
            } catch (Exception ignored) {}
            muted = false;
        }
    }

    // ------------------------------------------------------------------ translate
    private void translateArabic(String text) {
        text = text == null ? "" : text.trim();
        if (text.isEmpty()) { status("لا يوجد نص للترجمة"); return; }
        if (panelFocusable) setPanelFocusable(false);
        status("⏳ جاري الترجمة...");
        Tr.arToEn(this, text, lastIncoming, new Tr.Cb() {
            @Override public void done(Tr.Result r, String err) {
                if (r == null) { status("❌ " + err); return; }
                lastEnglish = r.main;
                enOut.setText(r.main);
                backOut.setText(TextUtils.isEmpty(r.back) ? "—" : r.back);
                arNote.setText(TextUtils.isEmpty(r.note) ? "" : "⚠️ " + r.note);
                arNote.setVisibility(TextUtils.isEmpty(r.note) ? View.GONE : View.VISIBLE);
                arResult.setVisibility(View.VISIBLE);
                status("✅ " + r.engine);
            }
        });
    }

    private void translateEnglish(String text) {
        text = text == null ? "" : text.trim();
        if (text.isEmpty()) { status("الصق رسالة إنجليزية أولاً"); return; }
        if (panelFocusable) setPanelFocusable(false);
        lastIncoming = text;
        status("⏳ جاري الترجمة...");
        Tr.enToAr(this, text, new Tr.Cb() {
            @Override public void done(Tr.Result r, String err) {
                if (r == null) { status("❌ " + err); return; }
                lastArabic = r.main;
                arOut.setText(r.main);
                enNote.setText(TextUtils.isEmpty(r.note) ? "" : "💡 " + r.note);
                enNote.setVisibility(TextUtils.isEmpty(r.note) ? View.GONE : View.VISIBLE);
                enResult.setVisibility(View.VISIBLE);
                status("✅ " + r.engine);
            }
        });
    }

    /** Reads the copied text (Android only allows this while our window has focus) and translates it. */
    private void pasteAndTranslate() {
        setPanelFocusable(true);
        h.postDelayed(new Runnable() {
            @Override public void run() {
                String t = "";
                try {
                    ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    ClipData cd = cm.getPrimaryClip();
                    if (cd != null && cd.getItemCount() > 0) {
                        CharSequence cs = cd.getItemAt(0).coerceToText(BubbleService.this);
                        if (cs != null) t = cs.toString().trim();
                    }
                } catch (Exception ignored) {}
                setPanelFocusable(false);
                if (t.isEmpty()) {
                    status("لم أستطع قراءة المنسوخ — اضغط مطولاً في الخانة واختر «لصق» ثم «ترجم»");
                    return;
                }
                if (Tr.isArabic(t)) {
                    arEdit.setText(t);
                    translateArabic(t);
                } else {
                    enEdit.setText(t);
                    translateEnglish(t);
                }
            }
        }, 250);
    }

    private void copy(String s) {
        if (TextUtils.isEmpty(s)) return;
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("MHM", s));
    }
}
