package com.hudy.wififix;

import java.io.File;

/** Gets root via the projector's own adb and starts a small root loop that keeps IPv6 off on Wi-Fi. */
public class Fixer {
    private static final String PID = "/data/local/tmp/wififix.pid";
    private static final String P = "/proc/sys/net/ipv6/conf/";

    // Root loop: every 3 s make sure IPv6 stays disabled (Wi-Fi reconnects switch it back on).
    private static final String LOOP =
        "echo $$ > " + PID + "; while true; do "
        + "for i in all default wlan0; do "
        + "[ -f " + P + "$i/disable_ipv6 ] && [ \"$(cat " + P + "$i/disable_ipv6)\" != 1 ] && echo 1 > " + P + "$i/disable_ipv6; "
        + "done; sleep 3; done";

    // The guard counts as alive only if the saved PID really is our loop (after a reboot the
    // old PID file survives and the number can belong to a different process).
    private static final String ALIVE =
        "[ -f " + PID + " ] && grep -q disable_ipv6 /proc/$(cat " + PID + ")/cmdline 2>/dev/null";

    private static final String START =
        "if " + ALIVE + "; then echo LOOP_ALREADY_RUNNING; "
        + "else setsid sh -c '" + LOOP + "' </dev/null >/dev/null 2>&1 & sleep 1; echo LOOP_STARTED; fi; "
        + "echo wlan0_disable_ipv6=$(cat " + P + "wlan0/disable_ipv6 2>/dev/null)";

    private static final String SVC = "com.hudy.wififix/com.hudy.wififix.GuardService";
    private static final String ENABLE_AUTOSTART =
        "C=$(settings get secure enabled_accessibility_services); "
        + "case \"$C\" in *" + SVC + "*) ;; \"\"|null) settings put secure enabled_accessibility_services " + SVC + " ;; "
        + "*) settings put secure enabled_accessibility_services \"$C:" + SVC + "\" ;; esac; "
        + "settings put secure accessibility_enabled 1; "
        + "case \"$(settings get secure enabled_accessibility_services)\" in *" + SVC + "*) echo AUTOSTART_ON ;; esac";

    public static boolean run(File dir, AdbClient.Log log, int maxTries, int authWaitMs) {
        AdbClient adb = new AdbClient(dir, log);
        for (int t = 1; t <= maxTries; t++) {
            try {
                log.log("Connecting to projector adb (try " + t + ")...");
                if (!adb.connect("127.0.0.1", 5555, authWaitMs)) {
                    log.log("Waiting for permission: on the projector tick \"Always allow\" and press Allow.");
                    sleep(3000);
                    continue;
                }
                String id = adb.run("shell:id");
                if (!id.contains("uid=0(")) {
                    log.log("Asking adb for root...");
                    adb.run("root:");
                    adb.close();
                    sleep(4000);
                    continue; // reconnect as root
                }
                log.log("Root OK. Applying IPv6 fix...");
                String r = adb.run("shell:" + START);
                if (!r.trim().isEmpty()) log.log(r.trim());
                // Verify with a separate, simple command (the start command's own output can come back empty).
                sleep(1500);
                String v = adb.run("shell:cat " + P + "wlan0/disable_ipv6; "
                        + "if " + ALIVE + "; then echo GUARD_RUNNING; fi");
                // Make sure the auto-start (accessibility service) is switched on, keeping any others.
                String a = adb.run("shell:" + ENABLE_AUTOSTART);
                log.log(a.contains("AUTOSTART_ON") ? "Auto-start after restart: ON" : "Auto-start could not be switched on");
                adb.close();
                boolean ipv6Off = v.trim().startsWith("1");
                boolean guard = v.contains("GUARD_RUNNING");
                log.log("IPv6 on Wi-Fi: " + (ipv6Off ? "OFF" : "still ON") + ", background guard: " + (guard ? "running" : "not running"));
                boolean ok = ipv6Off && guard;
                log.log(ok ? "DONE - Wi-Fi fix is active." : "Fix not confirmed, retrying...");
                if (ok) return true;
            } catch (Exception e) {
                log.log("Error: " + e.getMessage());
                adb.close();
            }
            sleep(3000);
        }
        log.log("Gave up. Check that Developer options, USB debugging and network debugging (port 5555) are on, and that this firmware allows adb root.");
        return false;
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }
}
