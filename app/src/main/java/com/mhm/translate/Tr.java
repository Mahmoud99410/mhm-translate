package com.mhm.translate;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Translation engine.
 * 1) Gemini (free API key) — casual, everyday English and smart Arabic.
 * 2) If Gemini is out of quota / offline / no key → Google ML Kit (on-device).
 */
public final class Tr {

    public static class Result {
        public String main = "";   // the translation
        public String back = "";   // back-translation to Arabic (for Arabic → English)
        public String note = "";   // warnings / slang explanation / engine notice
        public String engine = ""; // "Gemini" or "Google"
    }

    public interface Cb { void done(Result r, String error); }

    private static final ExecutorService EX = Executors.newCachedThreadPool();
    private static final Handler UI = new Handler(Looper.getMainLooper());

    /** English texts this app produced (so we don't "translate back" our own sent messages). */
    private static final Set<String> MINE = Collections.synchronizedSet(new LinkedHashSet<String>());

    public static void markMine(String s) {
        if (s == null) return;
        MINE.add(s.trim());
        if (MINE.size() > 300) {
            synchronized (MINE) { String first = MINE.iterator().next(); MINE.remove(first); }
        }
    }
    public static boolean isMine(String s) { return s != null && MINE.contains(s.trim()); }

    // ---------- language helpers ----------
    public static int arabicCount(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) { char ch = s.charAt(i); if (ch >= 0x0600 && ch <= 0x06FF) n++; }
        return n;
    }
    public static int latinCount(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) { char ch = s.charAt(i); if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')) n++; }
        return n;
    }
    public static boolean isArabic(String s) { return s != null && arabicCount(s) > latinCount(s); }
    public static boolean looksEnglish(String s) {
        if (s == null) return false;
        int lat = latinCount(s), ar = arabicCount(s);
        return lat >= 2 && ar * 4 <= lat;
    }

    // ---------- prompts ----------
    private static final String SYS_TO_EN =
        "You are a chat translator for a Jordanian Arabic speaker who texts English speakers on WhatsApp and social media.\n" +
        "The input is Arabic (usually Jordanian/Levantine dialect, often from speech-to-text, so it may have small recognition mistakes or no punctuation).\n" +
        "Translate it into natural, CASUAL, everyday spoken English — exactly how a native speaker would text a friend or coworker: " +
        "use contractions (I'm, don't, gonna is fine), common simple words and natural phrasing. " +
        "Do NOT use formal, academic or literary English and do NOT translate word-for-word. " +
        "Keep the meaning, intent, tone, names, numbers and emojis. Do not add new information. " +
        "If the input is already English, just rewrite it as natural casual English.\n" +
        "Then translate YOUR English back into simple Arabic (close to Jordanian everyday Arabic) so the user can check the meaning.\n" +
        "Return ONLY JSON: {\"english\":\"...\",\"back_arabic\":\"...\",\"clear\":true,\"note_ar\":\"\"}\n" +
        "Set clear=false and write a short Arabic note in note_ar if the Arabic was ambiguous or the English might be misunderstood; otherwise note_ar is empty.";

    private static final String SYS_TO_AR =
        "You translate English chat messages (WhatsApp / social media) for a Jordanian Arabic speaker.\n" +
        "Translate into clear, natural, simple Arabic close to everyday Jordanian usage. " +
        "Understand slang, abbreviations (lol, btw, idk, gonna, wanna, brb...) and idioms by their real meaning, not literally.\n" +
        "Return ONLY JSON: {\"arabic\":\"...\",\"note_ar\":\"\"}\n" +
        "note_ar: a very short Arabic explanation of any slang/idiom/abbreviation used, otherwise empty.";

    // ---------- public API ----------
    public static void arToEn(Context c, String ar, Cb cb) { run(c, ar, true, cb); }
    public static void enToAr(Context c, String en, Cb cb) { run(c, en, false, cb); }

    private static void run(Context c, final String text, final boolean toEn, final Cb cb) {
        final Context ac = c.getApplicationContext();
        final String key = Prefs.key(ac);
        if (key.isEmpty()) {
            mlkit(ac, text, toEn, "لا يوجد مفتاح Gemini — استُخدمت ترجمة جوجل (أقل عامية)", cb);
            return;
        }
        EX.execute(new Runnable() {
            @Override public void run() {
                String reason;
                try {
                    final Result r = gemini(ac, key, text, toEn);
                    r.engine = "Gemini";
                    UI.post(new Runnable() { @Override public void run() { cb.done(r, null); } });
                    return;
                } catch (QuotaEx q) {
                    reason = "انتهت حصة Gemini المجانية مؤقتاً — تم التحويل لترجمة جوجل";
                } catch (Exception e) {
                    reason = "تعذّر Gemini (" + shortMsg(e) + ") — تم التحويل لترجمة جوجل";
                }
                final String rs = reason;
                UI.post(new Runnable() { @Override public void run() { mlkit(ac, text, toEn, rs, cb); } });
            }
        });
    }

    private static String shortMsg(Exception e) {
        if (e instanceof HttpEx) return "HTTP " + ((HttpEx) e).code;
        if (e instanceof java.net.UnknownHostException) return "لا يوجد إنترنت";
        if (e instanceof java.net.SocketTimeoutException) return "انتهت المهلة";
        String m = e.getMessage();
        if (m == null) m = e.getClass().getSimpleName();
        return m.length() > 60 ? m.substring(0, 60) : m;
    }

    // ---------- Gemini ----------
    static class HttpEx extends Exception {
        final int code; final String body;
        HttpEx(int code, String body) { super("HTTP " + code); this.code = code; this.body = body == null ? "" : body; }
    }
    static class QuotaEx extends Exception { QuotaEx() { super("quota"); } }

    private static Result gemini(Context c, String key, String text, boolean toEn) throws Exception {
        String model = Prefs.model(c);
        try {
            return geminiCall(key, model, text, toEn);
        } catch (HttpEx e) {
            if (e.code == 404 || (e.code == 400 && e.body.contains("not found"))) {
                String m = pickModel(key);
                if (m != null && !m.equals(model)) {
                    Prefs.setModel(c, m);
                    return geminiCall(key, m, text, toEn);
                }
                throw e;
            }
            if (e.code == 429 || e.code == 503 || e.code == 500) {
                // try the lighter model (separate free quota) before falling back
                String lite = "gemini-flash-lite-latest";
                if (!model.equals(lite)) {
                    try {
                        return geminiCall(key, lite, text, toEn);
                    } catch (HttpEx e2) {
                        if (e2.code == 429 || e.code == 429) throw new QuotaEx();
                        throw e2;
                    }
                }
                if (e.code == 429) throw new QuotaEx();
                throw e;
            }
            if (e.code == 400 || e.code == 401 || e.code == 403) {
                if (e.body.contains("API key") || e.body.contains("API_KEY")) throw new Exception("مفتاح Gemini غير صحيح");
                if (e.body.contains("location") || e.body.contains("region")) throw new Exception("Gemini غير متاح في منطقتك");
            }
            throw e;
        }
    }

    private static Result geminiCall(String key, String model, String text, boolean toEn) throws Exception {
        JSONObject body = new JSONObject();
        body.put("systemInstruction", new JSONObject().put("parts",
                new JSONArray().put(new JSONObject().put("text", toEn ? SYS_TO_EN : SYS_TO_AR))));
        body.put("contents", new JSONArray().put(new JSONObject()
                .put("role", "user")
                .put("parts", new JSONArray().put(new JSONObject().put("text", text)))));
        body.put("generationConfig", new JSONObject()
                .put("responseMimeType", "application/json")
                .put("temperature", 0.4));

        String resp = http("POST",
                "https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent",
                key, body.toString());

        JSONObject j = new JSONObject(resp);
        JSONArray cands = j.optJSONArray("candidates");
        if (cands == null || cands.length() == 0) throw new Exception("رد فارغ من Gemini");
        JSONObject content = cands.getJSONObject(0).optJSONObject("content");
        if (content == null) throw new Exception("رد فارغ من Gemini");
        JSONArray parts = content.optJSONArray("parts");
        StringBuilder sb = new StringBuilder();
        if (parts != null) {
            for (int i = 0; i < parts.length(); i++) {
                JSONObject p = parts.getJSONObject(i);
                if (!p.optBoolean("thought", false)) sb.append(p.optString("text", ""));
            }
        }
        String t = sb.toString().trim();
        int a = t.indexOf('{'), b = t.lastIndexOf('}');
        if (a >= 0 && b > a) t = t.substring(a, b + 1);
        JSONObject o = new JSONObject(t);

        Result r = new Result();
        if (toEn) {
            r.main = o.optString("english", "").trim();
            r.back = o.optString("back_arabic", "").trim();
            r.note = o.optString("note_ar", "").trim();
            if (!o.optBoolean("clear", true) && r.note.isEmpty())
                r.note = "قد لا تكون الجملة واضحة تماماً للطرف الآخر";
        } else {
            r.main = o.optString("arabic", "").trim();
            r.note = o.optString("note_ar", "").trim();
        }
        if (r.main.isEmpty()) throw new Exception("رد غير مفهوم من Gemini");
        return r;
    }

    /** If the default model name stops working, pick the best available Flash model automatically. */
    private static String pickModel(String key) {
        try {
            JSONObject j = new JSONObject(http("GET",
                    "https://generativelanguage.googleapis.com/v1beta/models?pageSize=200", key, null));
            JSONArray ms = j.optJSONArray("models");
            if (ms == null) return null;
            String best = null; int bestScore = -1;
            for (int i = 0; i < ms.length(); i++) {
                JSONObject m = ms.getJSONObject(i);
                String id = m.optString("name", "").replace("models/", "");
                JSONArray meth = m.optJSONArray("supportedGenerationMethods");
                if (meth == null || !meth.toString().contains("generateContent")) continue;
                String low = id.toLowerCase();
                if (!low.contains("flash")) continue;
                if (low.contains("image") || low.contains("tts") || low.contains("live")
                        || low.contains("audio") || low.contains("embed")) continue;
                int score = 0;
                if (!low.contains("preview") && !low.contains("exp")) score += 2;
                if (!low.contains("lite")) score += 1;
                if (score > bestScore || (score == bestScore && best != null && id.compareTo(best) > 0)) {
                    best = id; bestScore = score;
                }
            }
            return best;
        } catch (Exception e) {
            return null;
        }
    }

    private static String http(String method, String url, String key, String body) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setRequestMethod(method);
        h.setConnectTimeout(10000);
        h.setReadTimeout(30000);
        h.setRequestProperty("x-goog-api-key", key);
        if (body != null) {
            h.setDoOutput(true);
            h.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            OutputStream os = h.getOutputStream();
            os.write(body.getBytes("UTF-8"));
            os.close();
        }
        int code = h.getResponseCode();
        InputStream is = code < 400 ? h.getInputStream() : h.getErrorStream();
        String resp = read(is);
        h.disconnect();
        if (code >= 400) throw new HttpEx(code, resp);
        return resp;
    }

    private static String read(InputStream is) throws Exception {
        if (is == null) return "";
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
        is.close();
        return bo.toString("UTF-8");
    }

    /** Quick check used by the "test key" button. */
    public static void testKey(final Context c, final Cb cb) {
        arToEn(c, "هلا كيفك؟ بدي أحكي معك بكرة إذا فاضي", cb);
    }

    // ---------- Google ML Kit (offline fallback) ----------
    private static Translator arEn, enAr;

    private static synchronized Translator arEn() {
        if (arEn == null) arEn = Translation.getClient(new TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ARABIC).setTargetLanguage(TranslateLanguage.ENGLISH).build());
        return arEn;
    }
    private static synchronized Translator enAr() {
        if (enAr == null) enAr = Translation.getClient(new TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ENGLISH).setTargetLanguage(TranslateLanguage.ARABIC).build());
        return enAr;
    }

    /** Downloads both offline language packs (about 30 MB each). */
    public static void downloadOffline(final Context c, final Cb cb) {
        final DownloadConditions cond = new DownloadConditions.Builder().build();
        arEn().downloadModelIfNeeded(cond)
            .addOnSuccessListener(v -> enAr().downloadModelIfNeeded(cond)
                .addOnSuccessListener(v2 -> {
                    Prefs.setOfflineReady(c, true);
                    cb.done(new Result(), null);
                })
                .addOnFailureListener(e -> cb.done(null, "فشل التنزيل: " + e.getMessage())))
            .addOnFailureListener(e -> cb.done(null, "فشل التنزيل: " + e.getMessage()));
    }

    private static void mlkit(final Context ac, final String text, final boolean toEn, final String reason, final Cb cb) {
        final Translator fwd = toEn ? arEn() : enAr();
        fwd.downloadModelIfNeeded()
            .addOnSuccessListener(v -> fwd.translate(text)
                .addOnSuccessListener(out -> {
                    final Result r = new Result();
                    r.main = out;
                    r.engine = "Google";
                    r.note = reason;
                    if (!toEn) { cb.done(r, null); return; }
                    final Translator back = enAr();
                    back.downloadModelIfNeeded()
                        .addOnSuccessListener(v2 -> back.translate(out)
                            .addOnSuccessListener(b -> { r.back = b; cb.done(r, null); })
                            .addOnFailureListener(e -> cb.done(r, null)))
                        .addOnFailureListener(e -> cb.done(r, null));
                })
                .addOnFailureListener(e -> cb.done(null, "فشلت ترجمة جوجل: " + e.getMessage())))
            .addOnFailureListener(e -> cb.done(null, reason
                + "\nولم تُنزَّل ملفات الترجمة بدون إنترنت بعد — افتح التطبيق واضغط «تنزيل ترجمة جوجل بدون إنترنت»."));
    }

    private Tr() {}
}
