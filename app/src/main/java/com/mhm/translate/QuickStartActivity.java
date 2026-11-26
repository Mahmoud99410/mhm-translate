package com.mhm.translate;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Toast;

/** Invisible screen used by the Quick Settings tile to start the bubble, then closes itself. */
public class QuickStartActivity extends Activity {
    @Override protected void onCreate(Bundle s) {
        super.onCreate(s);
        boolean overlay = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this);
        boolean mic = Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        if (!overlay || !mic) {
            Toast.makeText(this, "أكمل الأذونات أولاً من التطبيق", Toast.LENGTH_LONG).show();
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else if (BubbleService.instance == null) {
            Intent i = new Intent(this, BubbleService.class);
            try {
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
            } catch (Exception e) {
                Toast.makeText(this, "تعذّر التشغيل: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        }
        finish();
        overridePendingTransition(0, 0);
    }
}
