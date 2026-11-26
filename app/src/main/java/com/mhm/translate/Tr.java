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
import java.net.URLEncoder;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * Translation engine — no API keys, no accounts, nothing to pay.
 *  1) Pollinations AI (free, no key)  → natural casual English, understands Jordanian dialect
 *  2) Google Translate website (free, no key) → if Pollinations is busy
 *  3) Google ML Kit on the phone (offline) → if there is no internet
 */
public final class Tr {

    public static class Result {
        public String main = "";   // the translation
        public String back = "";   // back-translation to Arabic (Arabic → English only)
        public String note = "";   // short meaning/slang note (may be empty)
        public String engine = ""; // which source translated it
    }

    public interface Cb { void done(Result r, String error); }

    private static final ExecutorService EX = Executors.newCachedThreadPool();
    private static final Handler UI = new Handler(Looper.getMainLooper());

    // ------------------------------------------------------------------ language helpers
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

    // ------------------------------------------------------------------ prompts
    private static final String SYS_TO_EN =
        "You are an expert Arabic to English chat translator for a Jordanian man who texts English speakers on WhatsApp, Messenger and Instagram.\n" +
        "INPUT: Arabic, usually Jordanian/Levantine colloquial (e.g. بدي=I want, هسا/هلأ=now, شو=what, ليش=why, وين=where, منيح/تمام=good/fine, " +
        "يلا=come on/let's go, خلص=ok/done/enough, ماشي=ok, إشي=something, ولا إشي=nothing, زلمة=man/guy, والله=honestly/I swear, " +
        "إن شاء الله=hopefully/I'll try, يعطيك العافية=thanks for your effort, مش=not, بكرا=tomorrow, لسا=still/not yet). " +
        "It often comes from speech-to-text, so silently fix obvious recognition mistakes using the most likely intended meaning.\n" +
        "OUTPUT STYLE: everyday casual spoken English exactly like a normal native speaker texting a friend — contractions (I'm, don't, can't), " +
        "simple common words, natural word order. NOT formal, NOT literary, NOT word-for-word. " +
        "Write it like a normal person types in chat: NO punctuation marks at all (no periods, commas, question marks or exclamation marks), only apostrophes inside words like I'm.\n" +
        "ACCURACY RULES: keep the exact meaning and intent (question vs statement, tense, who does what, negation, numbers, times, prices, " +
        "names, places, emojis). Never add, drop or soften information. Translate religious/cultural phrases by their real function, not literally.\n" +
        "If a previous message from the other person is given as context, use it only to choose the right wording — do not translate the context.\n" +
        "THEN translate your English back into simple everyday Arabic (Jordanian-friendly) faithfully, so the user can verify the meaning.\n" +
        "Return ONLY a JSON object, nothing else: {\"english\":\"...\",\"back_arabic\":\"...\"}";

    private static final String SYS_TO_AR =
        "You are an expert English to Arabic translator for a Jordanian man reading chat messages (WhatsApp, Messenger, Instagram, comments, posts).\n" +
        "Translate the message into accurate, natural, easy everyday Arabic that a Jordanian understands immediately.\n" +
        "Convey the exact meaning, tone and intent (joke, sarcasm, question, request). Keep names, numbers, prices, dates, links and emojis. " +
        "Understand slang, abbreviations and idioms by their real meaning (lol, btw, idk, tbh, ngl, gonna, wanna, brb, np, ty, smh, " +
        "\"no worries\", \"I'm down\", \"hit me up\", \"my bad\"...), never literally. Translate everything — do not summarize.\n" +
        "Return ONLY a JSON object, nothing else: {\"arabic\":\"...\",\"note_ar\":\"\"}\n" +
        "note_ar: a very short Arabic explanation of any slang or abbreviation used (e.g. \"idk = لا أعرف\"), otherwise empty.";

    private static String userText(String text, String context) {
        if (context == null || context.trim().isEmpty()) return text;
        return "Context — the other person's previous message (do NOT translate this): " + context.trim()
                + "\n\nTranslate this:\n" + text;
    }

    // ------------------------------------------------------------------ public API
    public static void arToEn(Context c, String ar, String context, Cb cb) { run(c, ar, true, context, cb); }
    public static void enToAr(Context c, String en, Cb cb) { run(c, en, false, null, cb); }

    private static void run(Context c, final String text, final boolean toEn, final String context, final Cb cb) {
        final Context ac = c.getApplicationContext();
        EX.execute(new Runnable() {
            @Override public void run() {
                Result r = null;
                try {
                    r = pollinations(userText(text, context), toEn);
                    r.engine = "Pollinations AI";
                } catch (Exception e1) {
                    try {
                        r = googleWeb(text, toEn);
                        r.engine = "Google Translate";
                    } catch (Exception e2) {
                        r = null;
                    }
                }
                if (r != null) {
                    if (toEn) r.main = casual(r.main);
                    final Result fr = r;
                    UI.post(new Runnable() { @Override public void run() { cb.done(fr, null); } });
                } else {
                    UI.post(new Runnable() { @Override public void run() { mlkit(ac, text, toEn, cb); } });
                }
            }
        });
    }

    // ------------------------------------------------------------------ 1) Pollinations AI (free, no key)
    private static final String[] POLL_URLS = {
        "https://text.pollinations.ai/openai",
        "https://gen.pollinations.ai/v1/chat/completions",
    };

    private static Result pollinations(String text, boolean toEn) throws Exception {
        Exception last = null;
        for (String url : POLL_URLS) {
            try {
                return pollCall(url, text, toEn, true);
            } catch (HttpEx e) {
                last = e;
                if (e.code == 400) {   // maybe JSON mode isn't supported → plain request
                    try { return pollCall(url, text, toEn, false); } catch (Exception e2) { last = e2; }
                }
            } catch (Exception e) {
                last = e;
            }
        }
        throw last != null ? last : new Exception("Pollinations unavailable");
    }

    private static Result pollCall(String url, String text, boolean toEn, boolean jsonMode) throws Exception {
        JSONObject body = new JSONObject();
        body.put("model", "openai");
        body.put("temperature", 0.2);
        body.put("private", true);
        body.put("referrer", "mhm-translate");
        if (jsonMode) body.put("response_format", new JSONObject().put("type", "json_object"));
        body.put("messages", new JSONArray()
                .put(new JSONObject().put("role", "system").put("content", toEn ? SYS_TO_EN : SYS_TO_AR))
                .put(new JSONObject().put("role", "user").put("content", text)));
        String resp = http("POST", url, body.toString(), 25000);
        JSONObject j = new JSONObject(resp);
        JSONArray ch = j.optJSONArray("choices");
        if (ch == null || ch.length() == 0) throw new Exception("empty");
        String content = ch.getJSONObject(0).getJSONObject("message").optString("content", "");
        return parse(content, toEn);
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
        } else {
            r.main = o.optString("arabic", "").trim();
            r.note = o.optString("note_ar", "").trim();
        }
        if (r.main.isEmpty()) throw new Exception("empty");
        return r;
    }

    // ------------------------------------------------------------------ 2) Google Translate website (free, no key)
    private static Result googleWeb(String text, boolean toEn) throws Exception {
        Result r = new Result();
        r.main = gtx(text, toEn ? "ar" : "en", toEn ? "en" : "ar");
        if (toEn) {
            try { r.back = gtx(casual(r.main), "en", "ar"); } catch (Exception ignored) {}
        }
        return r;
    }

    private static String gtx(String text, String sl, String tl) throws Exception {
        String url = "https://translate.googleapis.com/translate_a/single?client=gtx&dt=t&sl=" + sl + "&tl=" + tl
                + "&q=" + URLEncoder.encode(text, "UTF-8");
        JSONArray arr = new JSONArray(http("GET", url, null, 15000));
        JSONArray parts = arr.getJSONArray(0);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length(); i++) {
            JSONArray p = parts.optJSONArray(i);
            if (p != null && !p.isNull(0)) sb.append(p.optString(0, ""));
        }
        String out = sb.toString().trim();
        if (out.isEmpty()) throw new Exception("empty");
        return out;
    }

    // ------------------------------------------------------------------ casual English (like a normal person typing)
    private static final String[][] CONTRACTIONS = {
        {"I am", "I'm"}, {"do not", "don't"}, {"does not", "doesn't"}, {"did not", "didn't"},
        {"is not", "isn't"}, {"are not", "aren't"}, {"was not", "wasn't"}, {"were not", "weren't"},
        {"cannot", "can't"}, {"can not", "can't"}, {"will not", "won't"}, {"would not", "wouldn't"},
        {"should not", "shouldn't"}, {"could not", "couldn't"}, {"have not", "haven't"}, {"has not", "hasn't"},
        {"I will", "I'll"}, {"you will", "you'll"}, {"we will", "we'll"}, {"they will", "they'll"},
        {"you are", "you're"}, {"we are", "we're"}, {"they are", "they're"},
        {"it is", "it's"}, {"that is", "that's"}, {"what is", "what's"}, {"there is", "there's"},
        {"let us", "let's"}, {"I would", "I'd"},
    };

    /** Contractions + no punctuation, so it reads like a normal person texting. */
    public static String casual(String s) {
        if (s == null) return "";
        String t = s;
        for (String[] c : CONTRACTIONS) {
            t = Pattern.compile("\\b" + Pattern.quote(c[0]) + "\\b", Pattern.CASE_INSENSITIVE).matcher(t)
                    .replaceAll(java.util.regex.Matcher.quoteReplacement(c[1]));
        }
        t = t.replace('’', '\'');
        // remove punctuation marks but keep apostrophes inside words, numbers like 3.5 and times like 5:30
        t = t.replaceAll("(?<!\\d)[.:](?!\\d)", " ");
        t = t.replaceAll("[,!?;\"“”«»()\\[\\]…؟،؛]", " ");
        t = t.replaceAll("\\s+-\\s+|\\s+—\\s+|—|–", " ");
        t = t.replaceAll("[ \\t]+", " ").trim();
        // "I'm" stays capital; first letter lowercase like casual texting (except I / I'm / names are kept as-is)
        if (t.length() > 1 && Character.isUpperCase(t.charAt(0)) && Character.isLowerCase(t.charAt(1))
                && !t.startsWith("I ") && !t.startsWith("I'")) {
            t = Character.toLowerCase(t.charAt(0)) + t.substring(1);
        }
        return t;
    }

    // ------------------------------------------------------------------ http
    static class HttpEx extends Exception {
        final int code; final String body;
        HttpEx(int code, String body) { super("HTTP " + code); this.code = code; this.body = body == null ? "" : body; }
    }

    private static String http(String method, String url, String body, int readTimeout) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setRequestMethod(method);
        h.setConnectTimeout(8000);
        h.setReadTimeout(readTimeout);
        h.setRequestProperty("Accept", "application/json");
        h.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) MHM-Translate");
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

    // ------------------------------------------------------------------ 3) Google ML Kit (offline, last resort)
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

    private static void mlkit(final Context ac, final String text, final boolean toEn, final Cb cb) {
        final Translator fwd = toEn ? arEn() : enAr();
        fwd.downloadModelIfNeeded()
            .addOnSuccessListener(v -> fwd.translate(text)
                .addOnSuccessListener(out -> {
                    final Result r = new Result();
                    r.main = toEn ? casual(out) : out;
                    r.engine = "بدون إنترنت";
                    if (!toEn) { cb.done(r, null); return; }
                    final Translator back = enAr();
                    back.downloadModelIfNeeded()
                        .addOnSuccessListener(v2 -> back.translate(out)
                            .addOnSuccessListener(b -> { r.back = b; cb.done(r, null); })
                            .addOnFailureListener(e -> cb.done(r, null)))
                        .addOnFailureListener(e -> cb.done(r, null));
                })
                .addOnFailureListener(e -> cb.done(null, "فشلت الترجمة")))
            .addOnFailureListener(e -> cb.done(null, "لا يوجد إنترنت — نزّل «الترجمة بدون إنترنت» من التطبيق"));
    }

    private Tr() {}
}
