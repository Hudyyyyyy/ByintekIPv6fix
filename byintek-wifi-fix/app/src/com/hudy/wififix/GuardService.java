package com.hudy.wififix;

import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.AccessibilityEvent;

import java.io.File;
import java.io.FileWriter;

/**
 * Accessibility services are bound by the system itself after every boot, so this starts
 * even on firmware that blocks BOOT_COMPLETED for apps. It only runs the fix; it reads nothing.
 */
public class GuardService extends AccessibilityService {
    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        new Thread(() -> {
            final File logf = new File(getFilesDir(), "boot-log.txt");
            AdbClient.Log log = s -> {
                try (FileWriter w = new FileWriter(logf, true)) {
                    w.write(new java.util.Date() + "  [auto] " + s + "\n");
                } catch (Exception ignored) {}
            };
            log.log("Started by system after boot");
            try { Thread.sleep(20000); } catch (InterruptedException ignored) {} // let Wi-Fi/adbd come up
            Fixer.run(getFilesDir(), log, 60, 15000);
        }).start();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override
    public void onInterrupt() { }
}
