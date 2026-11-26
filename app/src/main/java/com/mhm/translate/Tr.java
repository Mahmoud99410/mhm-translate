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
        "You are an expert Arabic→English chat translator for a Jordanian man who texts English speakers on WhatsApp, Messenger and Instagram.\n" +
        "INPUT: Arabic, usually Jordanian/Levantine colloquial (e.g. بدي=I want, هسا/هلأ=now, شو=what, ليش=why, وين=where, منيح/تمام=good/fine, " +
        "يلا=come on/let's go, خلص=ok/done/enough, ماشي=ok, إشي=something, ولا إشي=nothing, زلمة=man/guy, والله=honestly/I swear, " +
        "إن شاء الله=hopefully/I'll try, يعطيك العافية=thanks for your effort, مش=not, بكرا=tomorrow, لسا=still/not yet). " +
        "It often comes from speech-to-text, so silently fix obvious recognition mistakes using the most likely intended meaning.\n" +
        "OUTPUT STYLE: natural, CASUAL, everyday English exactly as a fluent native speaker would text — contractions, common simple words, " +
        "natural word order and idioms where a native would use them. NOT formal, NOT academic, NOT word-for-word, NOT overly slangy.\n" +
        "ACCURACY RULES: keep the exact meaning and intent (question vs statement, tense, who does what, negation, politeness level, numbers, " +
        "times, prices, names, places, emojis). Never add, drop or soften information. Translate religious/cultural phrases by their real " +
        "function in the conversation, not literally.\n" +
        "If a previous message from the other person is given as context, use it only to choose the right wording (e.g. it's a reply) — do not translate the context.\n" +
        "If the input is already English, rewrite it as correct, natural casual English with the same meaning.\n" +
        "THEN translate your English back into simple everyday Arabic (Jordanian-friendly) faithfully, so the user can verify the meaning.\n" +
        "Return ONLY a JSON object: {\"english\":\"...\",\"back_arabic\":\"...\",\"clear\":true,\"note_ar\":\"\"}\n" +
        "Set clear=false and explain briefly in Arabic in note_ar if the Arabic was ambiguous, if you had to guess a misheard word, or if the English could be misunderstood; otherwise note_ar is empty.";

    private static final String SYS_TO_AR =
        "You are an expert English→Arabic translator for a Jordanian man reading chat messages (WhatsApp, Messenger, Instagram, comments, posts).\n" +
        "Translate the message into accurate, natural, easy everyday Arabic that a Jordanian understands immediately (simple Modern Standard " +
        "with common colloquial wording where it sounds more natural).\n" +
        "ACCURACY RULES: convey the exact meaning, tone and intent (joke, sarcasm, question, request, complaint, politeness). Keep names, numbers, " +
        "prices, dates, times, links and emojis. Understand slang, abbreviations and idioms by their real meaning (lol, btw, idk, tbh, ngl, " +
        "gonna, wanna, gotta, brb, np, ty, smh, \"no worries\", \"I'm down\", \"hit me up\", \"my bad\"...), never literally. Fix the sender's typos silently.\n" +
        "If the text is long, translate all of it — do not summarize.\n" +
        "Return ONLY a JSON object: {\"arabic\":\"...\",\"note_ar\":\"\"}\n" +
        "note_ar: a very short Arabic explanation of any slang, idiom, abbreviation or cultural reference used (e.g. \"idk = لا أعرف\"), otherwise empty.";

    // ---------- public API ----------
    public static void arToEn(Context c, String ar, Cb cb) { run(c, ar, true, null, cb); }
    /** context = the last message from the other person (helps choose natural wording for a reply). */
    public static void arToEn(Context c, String ar, String context, Cb cb) { run(c, ar, true, context, cb); }
    public static void enToAr(Context c, String en, Cb cb) { run(c, en, false, null, cb); }

    private static String userText(String text, String context) {
        if (context == null || context.trim().isEmpty()) return text;
        return "Context — the other person's previous message (do NOT translate this): " + context.trim()
                + "\n\nTranslate this:\n" + text;
    }

    /** Order: Gemini → Groq (optional second free AI) → Google ML Kit offline. */
    private static void run(Context c, final String text, final boolean toEn, final String context, final Cb cb) {
        final Context ac = c.getApplicationContext();
        final String gKey = Prefs.key(ac);
        final String qKey = Prefs.groqKey(ac);
        if (gKey.isEmpty() && qKey.isEmpty()) {
            mlkit(ac, text, toEn, "لا يوجد مفتاح Gemini — استُخدمت ترجمة جوجل (أقل دقة وأقل عامية)", cb);
            return;
        }
        EX.execute(new Runnable() {
            @Override public void run() {
                String reason = "";
                final String input = userText(text, context);
                if (!gKey.isEmpty()) {
                    try {
                        final Result r = gemini(ac, gKey, input, toEn);
                        r.engine = "Gemini";
                        UI.post(new Runnable() { @Override public void run() { cb.done(r, null); } });
                        return;
                    } catch (QuotaEx q) {
                        reason = "انتهت حصة Gemini المجانية مؤقتاً";
                    } catch (Exception e) {
                        reason = "تعذّر Gemini (" + shortMsg(e) + ")";
                    }
                }
                if (!qKey.isEmpty()) {
                    try {
                        final Result r = groq(ac, qKey, input, toEn);
                        r.engine = "Groq";
                        UI.post(new Runnable() { @Override public void run() { cb.done(r, null); } });
                        return;
                    } catch (QuotaEx q) {
                        reason += (reason.isEmpty() ? "" : " • ") + "انتهت حصة Groq مؤقتاً";
                    } catch (Exception e) {
                        reason += (reason.isEmpty() ? "" : " • ") + "تعذّر Groq (" + shortMsg(e) + ")";
                    }
                }
                final String rs = reason + " — تم التحويل لترجمة جوجل";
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
                .put("temperature", 0.2));

        String resp = http("POST",
                "https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent",
                "x-goog-api-key", key, body.toString());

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
        return parse(sb.toString(), toEn);
    }

    private static Result parse(String raw, boolean toEn) throws Exception {
        String t = raw == null ? "" : raw.trim();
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
        if (r.main.isEmpty()) throw new Exception("رد غير مفهوم");
        return r;
    }

    // ---------- Groq (optional second free AI) ----------
    private static Result groq(Context c, String key, String text, boolean toEn) throws Exception {
        String model = Prefs.groqModel(c);
        try {
            return groqCall(key, model, text, toEn);
        } catch (HttpEx e) {
            if (e.code == 429) throw new QuotaEx();
            if (e.code == 401) throw new Exception("مفتاح Groq غير صحيح");
            if (e.code == 404 || (e.code == 400 && e.body.contains("model"))) {
                String m = pickGroqModel(key);
                if (m != null && !m.equals(model)) {
                    Prefs.setGroqModel(c, m);
                    return groqCall(key, m, text, toEn);
                }
            }
            throw e;
        }
    }

    private static Result groqCall(String key, String model, String text, boolean toEn) throws Exception {
        JSONObject body = new JSONObject();
        body.put("model", model);
        body.put("temperature", 0.2);
        body.put("response_format", new JSONObject().put("type", "json_object"));
        body.put("messages", new JSONArray()
                .put(new JSONObject().put("role", "system").put("content", toEn ? SYS_TO_EN : SYS_TO_AR))
                .put(new JSONObject().put("role", "user").put("content", text)));
        String resp = http("POST", "https://api.groq.com/openai/v1/chat/completions",
                "Authorization", "Bearer " + key, body.toString());
        JSONObject j = new JSONObject(resp);
        String content = j.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content", "");
        return parse(content, toEn);
    }

    private static String pickGroqModel(String key) {
        try {
            JSONArray ms = new JSONObject(http("GET", "https://api.groq.com/openai/v1/models",
                    "Authorization", "Bearer " + key, null)).optJSONArray("data");
            if (ms == null) return null;
            String[] prefer = {"gpt-oss-120b", "llama-4-maverick", "70b", "llama-4", "qwen", "gpt-oss"};
            for (String want : prefer) {
                for (int i = 0; i < ms.length(); i++) {
                    String id = ms.getJSONObject(i).optString("id", "");
                    String low = id.toLowerCase();
                    if (low.contains("whisper") || low.contains("guard") || low.contains("tts")
                            || low.contains("playai") || low.contains("compound")) continue;
                    if (low.contains(want)) return id;
                }
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    /** If the default model name stops working, pick the best available Flash model automatically. */
    private static String pickModel(String key) {
        try {
            JSONObject j = new JSONObject(http("GET",
                    "https://generativelanguage.googleapis.com/v1beta/models?pageSize=200", "x-goog-api-key", key, null));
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

    private static String http(String method, String url, String authHeader, String authValue, String body) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setRequestMethod(method);
        h.setConnectTimeout(10000);
        h.setReadTimeout(30000);
        h.setRequestProperty(authHeader, authValue);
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
        arToEn(c, "هلا كيفك؟ بدي أحكي معك بكرا إذا فاضي", cb);
    }

    /** Tests one engine only ("gemini" or "groq") so each key can be checked separately. */
    public static void testEngine(final Context c, final boolean groqEngine, final Cb cb) {
        final Context ac = c.getApplicationContext();
        EX.execute(new Runnable() {
            @Override public void run() {
                Result r = null; String err = null;
                String sample = "هلا كيفك؟ بدي أحكي معك بكرا إذا فاضي";
                try {
                    if (groqEngine) { r = groq(ac, Prefs.groqKey(ac), sample, true); r.engine = "Groq " + Prefs.groqModel(ac); }
                    else { r = gemini(ac, Prefs.key(ac), sample, true); r.engine = "Gemini " + Prefs.model(ac); }
                } catch (QuotaEx q) { err = "انتهت الحصة المجانية مؤقتاً — جرّب لاحقاً"; }
                catch (Exception e) { err = shortMsg(e); }
                final Result fr = r; final String fe = err;
                UI.post(new Runnable() { @Override public void run() { cb.done(fr, fe); } });
            }
        });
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
