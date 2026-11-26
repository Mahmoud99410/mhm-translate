package com.mhm.translate;

import android.content.Context;
import android.content.SharedPreferences;

/** Small wrapper around the app's saved settings. */
public final class Prefs {
    public static final String DEFAULT_MODEL = "gemini-flash-latest";

    private static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences("mhm_translate", Context.MODE_PRIVATE);
    }

    public static String key(Context c) { return p(c).getString("api_key", "").trim(); }
    public static void setKey(Context c, String k) { p(c).edit().putString("api_key", k == null ? "" : k.trim()).apply(); }

    public static String model(Context c) { return p(c).getString("model", DEFAULT_MODEL); }
    public static void setModel(Context c, String m) { p(c).edit().putString("model", m).apply(); }

    public static boolean autoIncoming(Context c) { return p(c).getBoolean("auto_incoming", true); }
    public static void setAutoIncoming(Context c, boolean v) { p(c).edit().putBoolean("auto_incoming", v).apply(); }

    public static boolean offlineReady(Context c) { return p(c).getBoolean("offline_ready", false); }
    public static void setOfflineReady(Context c, boolean v) { p(c).edit().putBoolean("offline_ready", v).apply(); }

    public static int bubbleX(Context c, int def) { return p(c).getInt("bx", def); }
    public static int bubbleY(Context c, int def) { return p(c).getInt("by", def); }
    public static void setBubble(Context c, int x, int y) { p(c).edit().putInt("bx", x).putInt("by", y).apply(); }

    /** true in the full edition (WhatsApp accessibility helper included), false in Lite. */
    public static boolean hasWaHelper(Context c) {
        try {
            c.getPackageManager().getServiceInfo(new android.content.ComponentName(c, WaAccessibilityService.class), 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private Prefs() {}
}
