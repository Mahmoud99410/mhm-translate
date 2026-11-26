package com.mhm.translate;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile: tap to start the translation bubble, tap again to close it. */
public class BubbleTileService extends TileService {

    /** Ask the system to refresh the tile (called when the bubble starts or stops). */
    public static void refresh(Context c) {
        try { TileService.requestListeningState(c, new ComponentName(c, BubbleTileService.class)); } catch (Exception ignored) {}
    }

    @Override public void onStartListening() {
        super.onStartListening();
        update();
    }

    @Override public void onTileAdded() {
        super.onTileAdded();
        update();
    }

    @Override public void onClick() {
        super.onClick();
        if (BubbleService.instance != null) {
            stopService(new Intent(this, BubbleService.class));
            Tile t = getQsTile();
            if (t != null) { t.setState(Tile.STATE_INACTIVE); t.updateTile(); }
            return;
        }
        // Start through a tiny invisible screen: Android only lets the microphone service start from the foreground.
        Intent i = new Intent(this, QuickStartActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                PendingIntent pi = PendingIntent.getActivity(this, 11, i,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                startActivityAndCollapse(pi);
            } else {
                startActivityAndCollapse(i);
            }
        } catch (Exception e) {
            try { startActivity(i); } catch (Exception ignored) {}
        }
    }

    private void update() {
        Tile t = getQsTile();
        if (t == null) return;
        boolean on = BubbleService.instance != null;
        t.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.setLabel("MHM ترجمة");
        if (Build.VERSION.SDK_INT >= 29) t.setSubtitle(on ? "تعمل" : "متوقفة");
        t.updateTile();
    }
}
