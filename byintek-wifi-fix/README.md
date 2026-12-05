# WiFi Fix for Byintek projectors (IPv6 connect/disconnect loop)

A small Android TV app that stops the endless **"Connected… Disconnected…"** Wi‑Fi loop on Byintek projectors (tested on the **Byintek U14 Pro**, Android 11, MediaTek MT5889) when they are connected to routers that announce IPv6 but don't answer the projector's IPv6 checks, which is common with DS‑Lite cable routers such as the Vodafone Connect Box.

> ⚠️ **Use at your own risk.** The app relies on the projector's firmware allowing `adb root` (a *userdebug* build). It does not change system files, and you can undo everything (see [Uninstall](#uninstall)).

---

## The problem

- The projector connects to Wi‑Fi, gets an IP address, and about 3 seconds later disconnects. This repeats every ~5 seconds.
- The Wi‑Fi log (`dumpsys wifi`) shows:
  `CMD_IP_REACHABILITY_LOST … LOST_PROVISIONING … NUD_FAILED` for the router's **IPv6** address, followed by `NETWORK_DISCONNECTION_EVENT`.
- The router announces IPv6 but never answers the projector's IPv6 neighbour check, so Android decides the network is broken and drops it.
- Many cable routers (DS‑Lite) have **no option to turn IPv6 off**.

## The fix

The app switches IPv6 off on the projector's Wi‑Fi (`/proc/sys/net/ipv6/conf/{all,default,wlan0}/disable_ipv6 = 1`) and keeps it off:

1. It connects to the projector's **own** adb service (`127.0.0.1:5555`) with its own key.
2. It requests root through adb (`adb root`, available on userdebug firmware).
3. It starts a small root background loop that re-applies the setting every 3 seconds, because Android switches IPv6 back on whenever Wi‑Fi reconnects.
4. It **starts automatically after every restart** through an accessibility service. This firmware blocks the normal "boot completed" signal for apps, but accessibility services are started by Android itself. The service reads nothing on screen; it is only used as a start trigger.

Your internet keeps working: inside your home network the projector uses IPv4, and the router handles IPv6 towards your provider.

---

## Requirements

- A Byintek projector (or similar MediaTek Android TV device) with the IPv6 disconnect loop
- Firmware that allows `adb root` (check with Claude Code or `adb root` from a PC; see below)
- A USB stick
- A PC is only needed if you want to check `adb root` first

## Installation

### 1. Enable Developer options

Byintek's own settings menu hides Developer options, so use a shortcut app:

1. On a PC, download **Developer Options Shortcut**: <https://apkpure.com/developer-options-shortcut/com.jami.tool.developeroptions>
2. Copy the APK to a USB stick, plug the stick into the projector, open the APK in the projector's file manager, allow **Install unknown apps**, and install it.
3. Open the app → **About** → tap **Build number** 7 times until it says you are a developer.
4. In **Developer options**, turn on:
   - **USB debugging**
   - **ADB over network / Network debugging** (port 5555), if listed

### 2. Install WiFi Fix

1. Download `WiFiFix.apk` from the [Releases](../../releases) page.
2. Copy it to the USB stick, open it on the projector with the file manager, and install it.

### 3. Run it once

1. Open **WiFi Fix** from the app list.
2. The projector asks **"Allow USB debugging?"** (the app is connecting to the projector's own adb). Tick **Always allow** and press **Allow**.
3. Wait for:
   ```
   Root OK. Applying IPv6 fix...
   IPv6 on Wi-Fi: OFF, background guard: running
   Auto-start after restart: ON
   DONE - Wi-Fi fix is active.
   ```

That's it. After every restart the fix applies itself within about a minute. A few connect/disconnect messages in the first ~30 seconds after boot are normal.

---

## Check, troubleshoot and undo

**Logs:** the app writes its automatic runs to `/data/data/com.hudy.wififix/files/boot-log.txt` (readable with `adb root`). Lines marked `[auto]` come from the automatic start after boot.

**"Waiting for permission" forever:** USB debugging or network debugging is off, or you didn't press Allow. Turn them on and open the app again.

**"Asking adb for root…" repeating, then "Gave up":** your firmware doesn't allow `adb root`. This app can't work on that firmware; use a LAN cable or ask your provider to change the router's IPv6 setting.

### Uninstall

1. Settings → Accessibility → switch off **WiFi Fix auto-start**.
2. Uninstall **WiFi Fix**.
3. Restart the projector. IPv6 is back to normal.

## ⚠️ Firmware updates

A **firmware update can remove root access or reset these settings**, and then the fix stops working. If the disconnects come back after an update, open WiFi Fix again and check its messages. Keep **Developer options**, **USB/network debugging** and **WiFi Fix auto-start** switched on.

The most reliable fix is always a **LAN cable**, if your projector has a LAN port.

---

## How it was found (Claude Code prompts)

These prompts were used with [Claude Code](https://claude.com/claude-code) on a Windows PC to diagnose the problem and build this app:

1. **Connect:** "I'm on Windows. My Byintek projector (Android 11) is on my network at `<PROJECTOR-IP>` and has USB debugging and network debugging turned on. Download Google's Android platform-tools into this folder, connect with `adb connect <PROJECTOR-IP>:5555`, and tell me the model, Android version, build type (user or userdebug) and whether `adb root` works. Tell me when I need to press Allow on the projector."
2. **Diagnose:** "The projector keeps connecting and disconnecting from my Wi‑Fi network `<SSID>`. The connection drops every few seconds, so retry any adb command that fails. List the saved Wi‑Fi networks (without passwords), read the Wi‑Fi connection history from `dumpsys wifi` and logcat, and tell me the exact disconnect reason."
3. **Clean up (if needed):** "Forget every saved Wi‑Fi network on the projector whose name does not exactly match `<SSID>`. Don't touch the network I'm connected to."
4. **Test:** "The log shows IP reachability lost for the router's IPv6 address, and my router has no option to disable IPv6. Get root with `adb root` (retry through the Wi‑Fi drops), set `/proc/sys/net/ipv6/conf/all`, `default` and `wlan0` `disable_ipv6` to 1, then watch the Wi‑Fi history for 40 seconds and confirm the disconnects stopped."
5. **Verify after restart:** "I restarted the projector. Check the WiFi Fix log in `/data/data/com.hudy.wififix/files/boot-log.txt`, confirm IPv6 is off on wlan0 and the guard loop is running, and show me the Wi‑Fi disconnect history since boot."

---

## Building from source

No Gradle needed. Requirements: JDK 11+, Android SDK `build-tools;30.0.3` and `platforms;android-30`.

```bash
export ANDROID_SDK_ROOT=~/Android/Sdk
export KEYSTORE=/path/to/your-release.jks KS_PASS=yourpassword KEY_ALIAS=yourkey
./build.sh
```

Create a keystore once with:

```bash
keytool -genkeypair -keystore your-release.jks -alias yourkey -keyalg RSA -keysize 2048 -validity 10000
```

Never commit your keystore.

### Project layout

| File | Purpose |
|---|---|
| `app/src/.../AdbClient.java` | Minimal adb-over-TCP client (auth, `shell:`, `root:`) |
| `app/src/.../Fixer.java` | Gets root, starts and verifies the IPv6 guard loop, enables auto-start |
| `app/src/.../GuardService.java` | Accessibility service used only as an auto-start trigger after boot |
| `app/src/.../MainActivity.java` | Shows progress when you open the app |
| `app/src/.../FixService.java`, `BootReceiver.java` | Fallback start on firmware that does deliver BOOT_COMPLETED |

## License

MIT
