package com.mhm.translate;

import android.accessibilityservice.AccessibilityService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Works with the app that is open (WhatsApp, Messenger, Instagram, Telegram...):
 *  - puts the English translation into the message box (and can press Send)
 *  - reads the text you typed in the message box
 *  - reads English messages on screen when you ask
 *  - in WhatsApp: spots new incoming English messages so they get translated automatically
 */
public class WaAccessibilityService extends AccessibilityService {

    public static WaAccessibilityService instance;

    private final Handler h = new Handler(Looper.getMainLooper());
    private final LinkedHashSet<String> seen = new LinkedHashSet<>();
    private boolean baseline = true;
    private String pkg = "com.whatsapp";

    private final Runnable scan = new Runnable() {
        @Override public void run() { scanForNewMessage(); }
    };

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override public void onDestroy() {
        instance = null;
        super.onDestroy();
    }

    @Override public boolean onUnbind(android.content.Intent intent) {
        instance = null;
        return super.onUnbind(intent);
    }

    @Override public void onInterrupt() {}

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        CharSequence p = e.getPackageName();
        if (p == null || !p.toString().startsWith("com.whatsapp")) return;
        pkg = p.toString();
        if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) baseline = true;
        h.removeCallbacks(scan);
        h.postDelayed(scan, 700);
    }

    // ------------------------------------------------------------------
    static class Msg {
        final String text; final boolean incoming;
        Msg(String t, boolean in) { text = t; incoming = in; }
    }

    /** Root node of the app the user is using (skips our own bubble/panel, the keyboard and the status bar). */
    private AccessibilityNodeInfo waRoot() {
        String me = getPackageName();
        try {
            List<AccessibilityWindowInfo> ws = getWindows();
            if (ws != null) {
                for (AccessibilityWindowInfo w : ws) {
                    if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                    AccessibilityNodeInfo r = w.getRoot();
                    if (r == null || r.getPackageName() == null) continue;
                    String rp = r.getPackageName().toString();
                    if (rp.equals(me)) continue;
                    pkg = rp;
                    return r;
                }
            }
        } catch (Exception ignored) {}
        AccessibilityNodeInfo r = getRootInActiveWindow();
        if (r != null && r.getPackageName() != null && !r.getPackageName().toString().equals(me)) {
            pkg = r.getPackageName().toString();
            return r;
        }
        return null;
    }

    private boolean isWhatsApp() { return pkg != null && pkg.startsWith("com.whatsapp"); }

    public boolean whatsAppOpen() { return waRoot() != null; }

    private static AccessibilityNodeInfo first(List<AccessibilityNodeInfo> l) {
        return (l == null || l.isEmpty()) ? null : l.get(0);
    }

    private AccessibilityNodeInfo findEntry(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo n = null;
        try { n = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT); } catch (Exception ignored) {}
        if (n != null && n.isEditable()) return n;
        n = first(root.findAccessibilityNodeInfosByViewId(pkg + ":id/entry"));
        if (n == null) n = findEditable(root, 0);
        return n;
    }

    private AccessibilityNodeInfo findEditable(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 40) return null;
        if (n.isEditable()) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo r = findEditable(n.getChild(i), depth + 1);
            if (r != null) return r;
        }
        return null;
    }

    /** Put text into the WhatsApp message box. Returns false if no open chat was found. */
    public boolean insertText(String text, boolean send) {
        AccessibilityNodeInfo root = waRoot();
        if (root == null) return false;
        AccessibilityNodeInfo entry = findEntry(root);
        if (entry == null) return false;
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        boolean ok = entry.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
        if (ok && send) h.postDelayed(new Runnable() { @Override public void run() { clickSend(); } }, 450);
        return ok;
    }

    private void clickSend() {
        AccessibilityNodeInfo root = waRoot();
        if (root == null) return;
        AccessibilityNodeInfo s = first(root.findAccessibilityNodeInfosByViewId(pkg + ":id/send"));
        if (s == null) s = findByDesc(root, 0);
        while (s != null && !s.isClickable()) s = s.getParent();
        if (s != null) s.performAction(AccessibilityNodeInfo.ACTION_CLICK);
    }

    private AccessibilityNodeInfo findByDesc(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 40) return null;
        CharSequence d = n.getContentDescription();
        if (d != null) {
            String s = d.toString().trim();
            if (s.equalsIgnoreCase("Send") || s.equals("إرسال") || s.equals("ارسال")) return n;
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo r = findByDesc(n.getChild(i), depth + 1);
            if (r != null) return r;
        }
        return null;
    }

    /** The text currently typed in the WhatsApp message box (empty if none). */
    public String entryText() {
        AccessibilityNodeInfo root = waRoot();
        if (root == null) return "";
        AccessibilityNodeInfo entry = findEntry(root);
        if (entry == null || entry.getText() == null) return "";
        if (Build.VERSION.SDK_INT >= 26 && entry.isShowingHintText()) return "";
        return entry.getText().toString();
    }

    // ------------------------------------------------------------------
    private List<Msg> collectMessages(AccessibilityNodeInfo root) {
        List<Msg> out = new ArrayList<>();
        List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByViewId(pkg + ":id/message_text");
        if (nodes == null) return out;
        String statusId = pkg + ":id/status";
        String textId = pkg + ":id/message_text";
        for (AccessibilityNodeInfo n : nodes) {
            if (n.getText() == null) continue;
            String t = n.getText().toString().trim();
            if (t.isEmpty()) continue;
            boolean outgoing = false;
            AccessibilityNodeInfo p = n.getParent();
            for (int d = 0; d < 4 && p != null; d++) {
                List<AccessibilityNodeInfo> texts = p.findAccessibilityNodeInfosByViewId(textId);
                if (texts != null && texts.size() > 1) break;       // reached the list itself — stop
                List<AccessibilityNodeInfo> st = p.findAccessibilityNodeInfosByViewId(statusId);
                if (st != null && !st.isEmpty()) { outgoing = true; break; } // ✓✓ ticks = my message
                p = p.getParent();
            }
            out.add(new Msg(t, !outgoing));
        }
        return out;
    }

    /** Fallback when WhatsApp ids change: any English-looking text on screen. */
    private void collectEnglishTexts(AccessibilityNodeInfo n, List<String> out, int depth) {
        if (n == null || depth > 45) return;
        if (!n.isEditable() && n.getText() != null) {
            String t = n.getText().toString().trim();
            if (t.length() >= 4 && t.contains(" ") && Tr.looksEnglish(t)) out.add(t);
        }
        for (int i = 0; i < n.getChildCount(); i++) collectEnglishTexts(n.getChild(i), out, depth + 1);
    }

    /** Last few incoming English messages visible in the open chat. */
    public List<String> visibleIncomingEnglish(int max) {
        List<String> res = new ArrayList<>();
        AccessibilityNodeInfo root = waRoot();
        if (root == null) return res;
        List<Msg> msgs = isWhatsApp() ? collectMessages(root) : new ArrayList<Msg>();
        for (Msg m : msgs) if (m.incoming && Tr.looksEnglish(m.text) && !Tr.isMine(m.text)) res.add(m.text);
        if (msgs.isEmpty()) {
            collectEnglishTexts(root, res, 0);
            Iterator<String> it = res.iterator();
            while (it.hasNext()) if (Tr.isMine(it.next())) it.remove();
        }
        while (res.size() > max) res.remove(0);
        return res;
    }

    private void scanForNewMessage() {
        BubbleService bs = BubbleService.instance;
        if (bs == null || !Prefs.autoIncoming(this)) { baseline = true; return; }
        AccessibilityNodeInfo root = waRoot();
        if (root == null || !isWhatsApp()) return;
        List<Msg> msgs = collectMessages(root);
        if (msgs.isEmpty()) return;

        if (baseline) {            // chat just opened: remember what's there, don't translate old messages
            for (Msg m : msgs) remember(m.text);
            baseline = false;
            return;
        }
        Msg last = msgs.get(msgs.size() - 1);
        boolean isNew = !seen.contains(last.text);
        for (Msg m : msgs) remember(m.text);
        if (isNew && last.incoming && Tr.looksEnglish(last.text) && !Tr.isMine(last.text)) {
            bs.onIncoming(last.text);
        }
    }

    private void remember(String t) {
        seen.remove(t);
        seen.add(t);
        while (seen.size() > 400) {
            Iterator<String> it = seen.iterator();
            it.next();
            it.remove();
        }
    }
}
