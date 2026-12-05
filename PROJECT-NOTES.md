# Byintek U14 Pro – project notes (handoff)

Written 2026-12-05. Everything needed to continue the work or ship an upgrade of the WiFi Fix app.
Folder on the PC: `D:\---Claude---\Byintek`

---

## 1. Device

| Item | Value |
|---|---|
| Model | Byintek U14 Pro (`U14_Pro_Version`), MediaTek MT5889 (`mt5889_k32`) |
| Android | 11, build `RP1A.200720.011`, **userdebug / dev-keys** (so `adb root` works) |
| Network ADB | port **5555** (`persist.adb.tcp.port=5555`) |
| IP on Vodafone-19962 (home) | **192.168.0.155** |
| IP on PLERY-7D62 (other network) | 192.168.0.100 |
| Wi‑Fi MAC | 0c:cd:d0:bb:91:62 · LAN port `eth0` exists (74:25:84:de:16:59) |
| PC | Windows, name `hudy-games`; adb in `D:\---Claude---\Byintek\platform-tools\adb.exe` |

## 2. Changes made on the projector

| Change | State | Undo |
|---|---|---|
| Developer options unlocked via **Developer Options Shortcut** (`com.jami.tool.developeroptions` 2.7.0, from apkpure.com/developer-options-shortcut/com.jami.tool.developeroptions) | USB debugging + network debugging ON | Turn off in Developer options |
| **VK Store** (`ru.vk.store.tv`) | disabled | `restore-extras.bat` or `adb shell pm enable ru.vk.store.tv` |
| **Projectivy Launcher** (`com.spocky.projengmenu`) installed from Play Store, set as default home | active | `adb shell pm enable com.zeasn.whale.saas` |
| **Whale launcher** (`com.zeasn.whale.saas`), the stock home screen with the Disney+/Rutube tiles | disabled | `restore-extras.bat` (re-enables it) |
| **X-plore File Manager** (`com.lonelycatgames.Xplore`) | installed | uninstall normally |
| Misspelled saved Wi‑Fi networks `Vodafone-199624` and `Vodafone-19965` (hidden) | deleted | – |
| **WiFi Fix** (`com.hudy.wififix`) **v1.3** + accessibility service "WiFi Fix auto-start" | active | Settings → Accessibility → off, uninstall, restart |

⚠️ Lesson learned: never disable `com.zeasn.whale.saas` unless another launcher is installed **and** set as home first; otherwise the screen goes black.

## 3. The Wi‑Fi problem and root cause

- Symptom: connected/disconnected every ~5 s on **Vodafone-19962**, a Vodafone cable router (DOCSIS) with **DS‑Lite** at http://192.168.0.1.
- Log (`dumpsys wifi`): `CMD_IP_REACHABILITY_LOST … LOST_PROVISIONING … NUD_FAILED` for the router's IPv6 address `2a04:241e:a00:3200:9ec8:fcff:fe39:5866`, then `NETWORK_DISCONNECTION_EVENT reason=3`.
- The router announces IPv6 but doesn't answer IPv6 neighbour checks, so Android drops Wi‑Fi.
- The router has **no option** to turn off LAN IPv6 (checked Settings → LAN/WAN and Internet, in Expert Mode).
- Fix: `echo 1 > /proc/sys/net/ipv6/conf/{all,default,wlan0}/disable_ipv6` as root. This resets on every reboot, and Android re-enables it on Wi‑Fi reconnects, hence the app.
- Signal is fine (−34 dBm, 5 GHz); a LAN cable would avoid the problem completely.

## 4. WiFi Fix app – how it works

Source: `WiFiFix-project\byintek-wifi-fix\app\…` (package `com.hudy.wififix`)

1. `AdbClient.java` is a minimal adb-over-TCP client. It connects to **127.0.0.1:5555**, authenticates with its own RSA key (stored in the app's files dir; the user must tick "Always allow" once), and runs `shell:` and `root:` services. It ignores messages for other stream IDs; without that, the second command in a session returned empty output (the bug in v1.0).
2. `Fixer.java`:
   - Calls `root:`, reconnects, then starts a **root loop** (`setsid sh -c …`) that sets `disable_ipv6=1` every 3 s.
   - Stores the loop's PID in `/data/local/tmp/wififix.pid`.
   - Considers the guard alive only if `/proc/<pid>/cmdline` contains `disable_ipv6`, because the PID file survives a reboot (the bug in v1.1).
   - Enables its accessibility service with `settings put secure` (v1.3).
3. `GuardService.java` is an **AccessibilityService** used only as the auto-start trigger. The firmware **discards BOOT_COMPLETED** for apps (`am_broadcast_discard_filter/app` in logcat), so `BootReceiver` never fires (the bug in v1.1/1.2). Android binds accessibility services itself after boot. The service waits 20 s, then runs `Fixer` (60 tries).
4. `MainActivity.java` runs `Fixer` with progress on screen. `FixService` + `BootReceiver` are a fallback for firmware that does deliver boot broadcasts.
5. Log: `/data/data/com.hudy.wififix/files/boot-log.txt` (`[auto]` = started after boot). Read it with `adb root`.

### Version history

| Version | Change |
|---|---|
| 1.0 | First build: adb self-connect, root loop, BOOT_COMPLETED auto-start |
| 1.1 | Fixed the adb stream mix-up ("Fix not confirmed" loop); separate verification |
| 1.2 | Accessibility-service auto-start; PID check via `/proc/<pid>/cmdline` |
| 1.3 | App enables its own auto-start, so a USB install works without a PC; clearer messages |

Verified: after a real reboot the fix applied itself at boot +~1 min; last drop 30 s after boot, then stable.

## 5. Building an upgrade

1. Install JDK 11+ and Android SDK `build-tools;30.0.3` + `platforms;android-30`.
2. Edit the code in `byintek-wifi-fix\app\`.
3. In `app\AndroidManifest.xml`, raise **both** `versionCode` (currently 4) and `versionName` (currently 1.3).
4. Build:
   ```bash
   export ANDROID_SDK_ROOT=<sdk path>
   export KEYSTORE=<path>\PRIVATE-signing-key\keystore.jks KS_PASS=wififix KEY_ALIAS=k
   ./build.sh          # creates WiFiFix.apk next to build.sh
   ```
   `build.sh` is a bash script; on Windows use Git Bash or WSL, or let Claude Code build it.
5. **Always sign with `PRIVATE-signing-key\keystore.jks`** (alias `k`, password `wififix`). A different key means users must uninstall first. Never upload the key to GitHub.
6. Install on the projector: `adb install -r WiFiFix.apk`, then open the app. Or use `update-wififix.bat` (it installs `WiFiFix.apk` from this folder, opens it and saves a screenshot to `wififix3.png`).
7. Test: open the app (expect "DONE"), restart the projector, then run `verify-after-reboot.bat` and read `verify-reboot-log.txt`.
8. On GitHub: commit and push, create a new release tag (e.g. `v1.4`), and attach the APK.

### Ideas for future upgrades

- Settings screen inside the app: on/off switch, show the log, uninstall helper.
- Handle firmware without `adb root`: detect it and show a clear message (partly done: "Gave up…").
- Detect when IPv6 is not the cause (e.g. a different disconnect reason) and say so.
- Optional: only disable IPv6 on Wi‑Fi networks that show the problem.

## 6. Useful scripts in `D:\---Claude---\Byintek`

| Script | What it does |
|---|---|
| `connect-projector.bat` | Downloads platform-tools if missing, connects (old IP .100, edit `IP=`) |
| `verify-after-reboot.bat` | Checks uptime, IPv6 state, guard, app log, Wi‑Fi drops (IP .155) |
| `update-wififix.bat` | Installs `WiFiFix.apk` from the folder and opens it |
| `install-wififix-12.bat` + `e.sh` | Robust install through Wi‑Fi drops (push + install on device) |
| `wifi-diag.bat`, `pull-drops.bat` | Wi‑Fi diagnostics (scan, saved networks, disconnect history) |
| `disable-ipv6-retry.bat` / `enable-ipv6.bat` | Manual IPv6 off/on without the app (resets on reboot) |
| `restore-extras.bat` | Re-enables VK Store, Whale, Zeasn store, Guide, Music |
| `diag-boot3.bat` + `d.sh` | Boot diagnostics (logcat boot broadcasts, app log), run on the device |

Most scripts use IP `192.168.0.155` (the `DEV=` line). Change it if the projector gets a new address.

## 7. Related deliverables

- `WiFiFix-project\byintek-wifi-fix\`: the GitHub repository (README with install guide, Claude Code prompts, firmware warning; MIT license).
- `WiFiFix-project\release\WiFiFix-1.3.apk`: release APK. SHA-256 `06d48f09fd4394880f52b316d5633b7a792390fd0854c4ebf6f0aefb0cb9057a`.
- `WiFiFix-project\VIDEO-SCRIPT.md`: the OpenArt video script (15 scenes + Claude Code prompts).
