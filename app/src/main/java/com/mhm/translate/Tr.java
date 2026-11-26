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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Translation engine with many free sources.
 * The app tries them in order; when one runs out of free quota it is skipped for a while
 * and the next one is used automatically. Google ML Kit (offline) is the last resort.
 */
public final class Tr {

    public static class Result {
        public String main = "";   // the translation
        public String back = "";   // back-translation to Arabic (Arabic → English only)
        public String note = "";   // short meaning/slang note from the AI (may be empty)
        public String engine = ""; // which source translated it
    }

    public interface Cb { void done(Result r, String error); }

    // ------------------------------------------------------------------ sources
    public static final int T_GEMINI = 0, T_OPENAI = 1, T_DEEPL = 2;

    public static class Src {
        public final String id, name, info, keyUrl, keyHint;
        final int type;
        final String url, modelsUrl, defModel;
        final String[] prefer;
        final boolean freeOnly;
        Src(String id, String name, int type, String url, String modelsUrl, String defModel, String[] prefer,
            boolean freeOnly, String keyUrl, String keyHint, String info) {
            this.id = id; this.name = name; this.type = type; this.url = url; this.modelsUrl = modelsUrl;
            this.defModel = defModel; this.prefer = prefer; this.freeOnly = freeOnly;
            this.keyUrl = keyUrl; this.keyHint = keyHint; this.info = info;
        }
    }

    /** Order = quality first. */
    public static final Src[] SOURCES = {
        new Src("gemini", "Gemini (Google)", T_GEMINI, null, null, null, null, false,
            "https://aistudio.google.com/apikey", "AIza...",
            "ممتاز للهجة الأردنية والإنجليزي العامي. مجاني بحساب جوجل لكن حصته اليومية صغيرة."),
        new Src("github", "GitHub Models (GPT-4.1)", T_OPENAI,
            "https://models.github.ai/inference/chat/completions", "https://models.github.ai/catalog/models",
            "openai/gpt-4.1-mini", new String[]{"openai/gpt-4.1-mini", "openai/gpt-4.1", "openai/gpt-4o-mini", "openai/gpt-4o"}, false,
            "https://github.com/settings/personal-access-tokens/new", "github_pat_...",
            "دقة عالية جداً. مجاني بحسابك في GitHub: أنشئ Token وفي Permissions اختر Models ← Read-only."),
        new Src("mistral", "Mistral", T_OPENAI,
            "https://api.mistral.ai/v1/chat/completions", "https://api.mistral.ai/v1/models",
            "mistral-large-latest", new String[]{"mistral-large-latest", "mistral-medium-latest", "mistral-small-latest"}, false,
            "https://console.mistral.ai/api-keys", "...",
            "قوي في العربية. الخطة المجانية Experiment (تحتاج تأكيد رقم الهاتف) وحصتها كبيرة."),
        new Src("groq", "Groq", T_OPENAI,
            "https://api.groq.com/openai/v1/chat/completions", "https://api.groq.com/openai/v1/models",
            "llama-3.3-70b-versatile", new String[]{"llama-3.3-70b", "gpt-oss-120b", "kimi-k2", "llama-4-maverick", "qwen"}, false,
            "https://console.groq.com/keys", "gsk_...",
            "سريع جداً ومجاني بحصة يومية جيدة."),
        new Src("cerebras", "Cerebras", T_OPENAI,
            "https://api.cerebras.ai/v1/chat/completions", "https://api.cerebras.ai/v1/models",
            "gpt-oss-120b", new String[]{"gpt-oss-120b", "qwen-3-235b", "llama-3.3-70b", "llama"}, false,
            "https://cloud.cerebras.ai/", "csk-...",
            "مجاني بحصة يومية كبيرة جداً (حوالي مليون كلمة يومياً)."),
        new Src("openrouter", "OpenRouter (نماذج مجانية)", T_OPENAI,
            "https://openrouter.ai/api/v1/chat/completions", "https://openrouter.ai/api/v1/models",
            "", new String[]{"deepseek/deepseek-chat", "deepseek", "meta-llama/llama-3.3-70b", "qwen", "google/gemma", "mistral"}, true,
            "https://openrouter.ai/keys", "sk-or-...",
            "يستخدم النماذج المجانية فقط (:free). حصة يومية محدودة."),
        new Src("deepl", "DeepL", T_DEEPL, null, null, null, null, false,
            "https://www.deepl.com/your-account/keys", "...:fx",
            "من أدق المترجمين في العالم (لكن أسلوبه رسمي أكثر). مجاني 500 ألف حرف شهرياً — يحتاج بطاقة للتحقق فقط."),
    };

    public static Src src(String id) {
        for (Src s : SOURCES) if (s.id.equals(id)) return s;
        return null;
    }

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
        "Set clear=false and explain very briefly in Arabic in note_ar if the Arabic was ambiguous, if you had to guess a misheard word, or if the English could be misunderstood; otherwise note_ar is empty.";

    private static final String SYS_TO_AR =
        "You are an expert English→Arabic translator for a Jordanian man reading chat messages (WhatsApp, Messenger, Instagram, comments, posts).\n" +
        "Translate the message into accurate, natural, easy everyday Arabic that a Jordanian understands immediately (simple Modern Standard " +
        "with common colloquial wording where it sounds more natural).\n" +
        "ACCURACY RULES: convey the exact meaning, tone and intent (joke, sarcasm, question, request, complaint, politeness). Keep names, numbers, " +
        "prices, dates, times, links and emojis. Understand slang, abbreviations and idioms by their real meaning (lol, btw, idk, tbh, ngl, " +
        "gonna, wanna, gotta, brb, np, ty, smh, \"no worries\", \"I'm down\", \"hit me up\", \"my bad\"...), never literally. Fix the sender's typos silently.\n" +
        "If the text is long, translate all of it — do not summarize.\n" +
        "Return ONLY a JSON object: {\"arabic\":\"...\",\"note_ar\":\"\"}\n" +
        "note_ar: a very short Arabic explanation of any slang, idiom or abbreviation used (e.g. \"idk = لا أعرف\"), otherwise empty.";

    private static String userText(String text, String context) {
        if (context == null || context.trim().isEmpty()) return text;
        return "Context — the other person's previous message (do NOT translate this): " + context.trim()
                + "\n\nTranslate this:\n" + text;
    }

    // ------------------------------------------------------------------ public API
    public static void arToEn(Context c, String ar, String context, Cb cb) { run(c, ar, true, context, cb); }
    public static void enToAr(Context c, String en, Cb cb) { run(c, en, false, null, cb); }

    public static boolean anyKey(Context c) {
        for (Src s : SOURCES) if (!Prefs.srcKey(c, s.id).isEmpty()) return true;
        return false;
    }

    private static void run(Context c, final String text, final boolean toEn, final String context, final Cb cb) {
        final Context ac = c.getApplicationContext();
        EX.execute(new Runnable() {
            @Override public void run() {
                long now = System.currentTimeMillis();
                for (Src s : SOURCES) {
                    String key = Prefs.srcKey(ac, s.id);
                    if (key.isEmpty() || Prefs.coolUntil(ac, s.id) > now) continue;
                    try {
                        final Result r = translateWith(ac, s, key, text, toEn, context);
                        r.engine = s.name;
                        UI.post(new Runnable() { @Override public void run() { cb.done(r, null); } });
                        return;
                    } catch (QuotaEx q) {
                        Prefs.setCool(ac, s.id, now + 45 * 60 * 1000L);   // skip this source for 45 minutes
                    } catch (Exception e) {
                        // network hiccup / server error → just try the next source
                    }
                }
                UI.post(new Runnable() { @Override public void run() { mlkit(ac, text, toEn, cb); } });
            }
        });
    }

    private static Result translateWith(Context c, Src s, String key, String text, boolean toEn, String context) throws Exception {
        switch (s.type) {
            case T_GEMINI: return gemini(c, key, userText(text, context), toEn);
            case T_DEEPL: return deepl(key, text, toEn, context);
            default: return openai(c, s, key, userText(text, context), toEn);
        }
    }

    /** Tests one source only, so each key can be checked separately. */
    public static void testSource(final Context c, final String id, final Cb cb) {
        final Context ac = c.getApplicationContext();
        EX.execute(new Runnable() {
            @Override public void run() {
                Result r = null; String err = null;
                Src s = src(id);
                try {
                    r = translateWith(ac, s, Prefs.srcKey(ac, id), "هلا كيفك؟ بدي أحكي معك بكرا إذا فاضي", true, null);
                    r.engine = s.name;
                    Prefs.setCool(ac, id, 0);
                } catch (QuotaEx q) { err = "انتهت الحصة المجانية مؤقتاً — سيعود للعمل لاحقاً"; }
                catch (Exception e) { err = shortMsg(e); }
                final Result fr = r; final String fe = err;
                UI.post(new Runnable() { @Override public void run() { cb.done(fr, fe); } });
            }
        });
    }

    private static String shortMsg(Exception e) {
        if (e instanceof HttpEx) {
            HttpEx h = (HttpEx) e;
            if (h.code == 401 || h.code == 403 || h.body.contains("API key") || h.body.contains("API_KEY"))
                return "المفتاح غير صحيح أو بلا صلاحية (" + h.code + ")";
            if (h.body.contains("location") || h.body.contains("region") || h.body.contains("country"))
                return "هذا المصدر غير متاح في منطقتك";
            return "خطأ من الخادم " + h.code;
        }
        if (e instanceof java.net.UnknownHostException) return "لا يوجد إنترنت";
        if (e instanceof java.net.SocketTimeoutException) return "انتهت المهلة";
        String m = e.getMessage();
        if (m == null) m = e.getClass().getSimpleName();
        return m.length() > 80 ? m.substring(0, 80) : m;
    }

    static class HttpEx extends Exception {
        final int code; final String body;
        HttpEx(int code, String body) { super("HTTP " + code); this.code = code; this.body = body == null ? "" : body; }
    }
    static class QuotaEx extends Exception { QuotaEx() { super("quota"); } }

    // ------------------------------------------------------------------ Gemini
    private static Result gemini(Context c, String key, String text, boolean toEn) throws Exception {
        String model = Prefs.model(c);
        try {
            return geminiCall(key, model, text, toEn);
        } catch (HttpEx e) {
            if (e.code == 404 || (e.code == 400 && e.body.contains("not found"))) {
                String m = pickGeminiModel(key);
                if (m != null && !m.equals(model)) {
                    Prefs.setModel(c, m);
                    return geminiCall(key, m, text, toEn);
                }
                throw e;
            }
            if (e.code == 429 || e.code == 503 || e.code == 500) {
                String lite = "gemini-flash-lite-latest";   // separate free quota
                if (!model.equals(lite)) {
                    try {
                        return geminiCall(key, lite, text, toEn);
                    } catch (HttpEx e2) {
                        if (e2.code == 429 || e.code == 429) throw new QuotaEx();
                        throw e2;
                    }
                }
                if (e.code == 429) throw new QuotaEx();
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
        if (cands == null || cands.length() == 0) throw new Exception("رد فارغ");
        JSONObject content = cands.getJSONObject(0).optJSONObject("content");
        if (content == null) throw new Exception("رد فارغ");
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

    private static String pickGeminiModel(String key) {
        try {
            JSONArray ms = new JSONObject(http("GET",
                    "https://generativelanguage.googleapis.com/v1beta/models?pageSize=200", "x-goog-api-key", key, null))
                    .optJSONArray("models");
            if (ms == null) return null;
            String best = null; int bestScore = -1;
            for (int i = 0; i < ms.length(); i++) {
                JSONObject m = ms.getJSONObject(i);
                String id = m.optString("name", "").replace("models/", "");
                JSONArray meth = m.optJSONArray("supportedGenerationMethods");
                if (meth == null || !meth.toString().contains("generateContent")) continue;
                String low = id.toLowerCase();
                if (!low.contains("flash")) continue;
                if (low.contains("image") || low.contains("tts") || low.contains("live") || low.contains("audio") || low.contains("embed")) continue;
                int score = 0;
                if (!low.contains("preview") && !low.contains("exp")) score += 2;
                if (!low.contains("lite")) score += 1;
                if (score > bestScore || (score == bestScore && best != null && id.compareTo(best) > 0)) { best = id; bestScore = score; }
            }
            return best;
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ OpenAI-compatible sources
    private static Result openai(Context c, Src s, String key, String text, boolean toEn) throws Exception {
        String model = Prefs.srcModel(c, s.id, s.defModel);
        if (model == null || model.isEmpty()) {
            model = pickModel(s, key);
            if (model == null) throw new Exception("لا يوجد نموذج مجاني متاح الآن");
            Prefs.setSrcModel(c, s.id, model);
        }
        try {
            return openaiCall(s, key, model, text, toEn, true);
        } catch (HttpEx e) {
            if (e.code == 429 || e.code == 402) throw new QuotaEx();
            if (e.code == 401 || e.code == 403) throw e;
            if (e.code == 400 && e.body.contains("response_format"))
                return openaiCall(s, key, model, text, toEn, false);
            if (e.code == 404 || (e.code == 400 && e.body.toLowerCase().contains("model"))) {
                String m = pickModel(s, key);
                if (m != null && !m.equals(model)) {
                    Prefs.setSrcModel(c, s.id, m);
                    try { return openaiCall(s, key, m, text, toEn, true); }
                    catch (HttpEx e2) {
                        if (e2.code == 429 || e2.code == 402) throw new QuotaEx();
                        if (e2.code == 400 && e2.body.contains("response_format")) return openaiCall(s, key, m, text, toEn, false);
                        throw e2;
                    }
                }
            }
            throw e;
        }
    }

    private static Result openaiCall(Src s, String key, String model, String text, boolean toEn, boolean jsonMode) throws Exception {
        JSONObject body = new JSONObject();
        body.put("model", model);
        body.put("temperature", 0.2);
        if (jsonMode) body.put("response_format", new JSONObject().put("type", "json_object"));
        body.put("messages", new JSONArray()
                .put(new JSONObject().put("role", "system").put("content", toEn ? SYS_TO_EN : SYS_TO_AR))
                .put(new JSONObject().put("role", "user").put("content", text)));
        String resp = http("POST", s.url, "Authorization", "Bearer " + key, body.toString());
        JSONObject j = new JSONObject(resp);
        JSONArray ch = j.optJSONArray("choices");
        if (ch == null || ch.length() == 0) throw new Exception("رد فارغ");
        String content = ch.getJSONObject(0).getJSONObject("message").optString("content", "");
        return parse(content, toEn);
    }

    /** Reads the source's model list and picks the best available one. */
    private static String pickModel(Src s, String key) {
        try {
            String raw = http("GET", s.modelsUrl, "Authorization", "Bearer " + key, null).trim();
            JSONArray arr = raw.startsWith("[") ? new JSONArray(raw) : new JSONObject(raw).optJSONArray("data");
            if (arr == null) return null;
            List<String> ids = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                String id = arr.getJSONObject(i).optString("id", "");
                String low = id.toLowerCase();
                if (id.isEmpty() || low.contains("whisper") || low.contains("guard") || low.contains("tts")
                        || low.contains("embed") || low.contains("playai") || low.contains("compound")
                        || low.contains("moderation") || low.contains("ocr") || low.contains("audio")) continue;
                if (s.freeOnly && !low.endsWith(":free")) continue;
                ids.add(id);
            }
            for (String want : s.prefer)
                for (String id : ids) if (id.toLowerCase().contains(want.toLowerCase())) return id;
            return ids.isEmpty() ? null : ids.get(0);
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ DeepL
    private static Result deepl(String key, String text, boolean toEn, String context) throws Exception {
        String host = key.endsWith(":fx") ? "https://api-free.deepl.com" : "https://api.deepl.com";
        Result r = new Result();
        r.main = deeplCall(host, key, text, toEn ? "EN-US" : "AR", context);
        if (toEn) {
            try { r.back = deeplCall(host, key, r.main, "AR", null); } catch (Exception ignored) {}
        }
        return r;
    }

    private static String deeplCall(String host, String key, String text, String target, String context) throws Exception {
        JSONObject body = new JSONObject();
        body.put("text", new JSONArray().put(text));
        body.put("target_lang", target);
        if (context != null && !context.trim().isEmpty()) body.put("context", context);
        try {
            String resp = http("POST", host + "/v2/translate", "Authorization", "DeepL-Auth-Key " + key, body.toString());
            String out = new JSONObject(resp).getJSONArray("translations").getJSONObject(0).optString("text", "").trim();
            if (out.isEmpty()) throw new Exception("رد فارغ");
            return out;
        } catch (HttpEx e) {
            if (e.code == 429 || e.code == 456) throw new QuotaEx();
            throw e;
        }
    }

    // ------------------------------------------------------------------ shared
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

    private static String http(String method, String url, String authHeader, String authValue, String body) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setRequestMethod(method);
        h.setConnectTimeout(10000);
        h.setReadTimeout(40000);
        h.setRequestProperty(authHeader, authValue);
        h.setRequestProperty("Accept", "application/json");
        if (url.contains("openrouter.ai")) {
            h.setRequestProperty("HTTP-Referer", "https://github.com/Mahmoud99410/mhm-translate");
            h.setRequestProperty("X-Title", "MHM Translate");
        }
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

    // ------------------------------------------------------------------ Google ML Kit (offline, last resort)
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
                    r.main = out;
                    r.engine = "Google بدون إنترنت";
                    if (!toEn) { cb.done(r, null); return; }
                    final Translator back = enAr();
                    back.downloadModelIfNeeded()
                        .addOnSuccessListener(v2 -> back.translate(out)
                            .addOnSuccessListener(b -> { r.back = b; cb.done(r, null); })
                            .addOnFailureListener(e -> cb.done(r, null)))
                        .addOnFailureListener(e -> cb.done(r, null));
                })
                .addOnFailureListener(e -> cb.done(null, "فشلت الترجمة")))
            .addOnFailureListener(e -> cb.done(null, "لا يوجد مصدر ترجمة متاح الآن — أضف مفاتيح أكثر أو نزّل ترجمة جوجل بدون إنترنت"));
    }

    private Tr() {}
}
