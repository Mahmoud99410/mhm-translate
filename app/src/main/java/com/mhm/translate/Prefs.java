package com.mhm.translate;

import android.content.Context;
import android.content.SharedPreferences;

/** Small wrapper around the app's saved settings. */
public final class Prefs {
    public static final String DEFAULT_MODEL = "gemini-flash-latest";

    private static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences("mhm_translate", Context.MODE_PRIVATE);
    }

    // ---- per-source keys (Gemini/Groq keep their old storage names so saved keys survive the update)
    private static String keyName(String id) {
        if ("gemini".equals(id)) return "api_key";
        if ("groq".equals(id)) return "groq_key";
        return "key_" + id;
    }
    public static String srcKey(Context c, String id) { return p(c).getString(keyName(id), "").trim(); }
    public static void setSrcKey(Context c, String id, String k) {
        p(c).edit().putString(keyName(id), k == null ? "" : k.trim()).remove("model_" + id).remove("cool_" + id).apply();
        if ("gemini".equals(id)) setModel(c, DEFAULT_MODEL);
    }

    public static String srcModel(Context c, String id, String def) { return p(c).getString("model_" + id, def); }
    public static void setSrcModel(Context c, String id, String m) { p(c).edit().putString("model_" + id, m).apply(); }

    /** A source that ran out of free quota is skipped until this time. */
    public static long coolUntil(Context c, String id) { return p(c).getLong("cool_" + id, 0); }
    public static void setCool(Context c, String id, long untilMs) { p(c).edit().putLong("cool_" + id, untilMs).apply(); }

    // ---- Gemini model
    public static String model(Context c) { return p(c).getString("model", DEFAULT_MODEL); }
    public static void setModel(Context c, String m) { p(c).edit().putString("model", m).apply(); }

    public static boolean offlineReady(Context c) { return p(c).getBoolean("offline_ready", false); }
    public static void setOfflineReady(Context c, boolean v) { p(c).edit().putBoolean("offline_ready", v).apply(); }

    public static int bubbleX(Context c, int def) { return p(c).getInt("bx", def); }
    public static int bubbleY(Context c, int def) { return p(c).getInt("by", def); }
    public static void setBubble(Context c, int x, int y) { p(c).edit().putInt("bx", x).putInt("by", y).apply(); }

    public static int panelX(Context c) { return p(c).getInt("px", 0); }
    public static int panelY(Context c, int def) { return p(c).getInt("py", def); }
    public static void setPanel(Context c, int x, int y) { p(c).edit().putInt("px", x).putInt("py", y).apply(); }

    private Prefs() {}
}
