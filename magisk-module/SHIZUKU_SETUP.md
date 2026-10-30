# Screen Recorder's Calls tab — no-root setup via Shizuku

## What this is

An alternative to the Magisk module in this same folder, for devices that aren't (or won't be) rooted. Both paths solve the same problem — Android's audio HAL silences call audio for any normal app, root or not, regardless of permissions — but they get around it differently:

- **Magisk path**: makes the whole Screen Recorder app a privileged system app permanently. Fully automatic once flashed; needs root. Premium edition only.
- **Shizuku path** (this document): borrows a one-time ADB/shell privilege grant, just for the moment recording is happening. No root, no `/system` changes, no impact on how the rest of the app is installed — but the privilege has to be re-established after every reboot on a non-rooted device (see "The catch" below), a real limitation of Shizuku itself, not something this app can work around.

Technically: Shizuku lets an app spawn a small helper process that runs with the identity of the `shell` user (the same identity `adb shell` itself has). Android's own platform permission list grants that identity `CAPTURE_AUDIO_OUTPUT`, so recording happens inside that helper process, not in Screen Recorder's own process. This is the same technique used by other no-root call recorders like ShizuCallRecorder and Cally.

## One-time setup

1. Install the **Shizuku** app from the [Play Store](https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api) or [GitHub releases](https://github.com/RikkaApps/Shizuku/releases).
2. Start it. On Android 11+, the easiest way is **wireless debugging pairing**, entirely on-device, no PC needed:
   - In Shizuku, tap **"Wireless debugging"** under the ADB section — it walks you to Android's Developer Options → Wireless debugging screen.
   - Enable Wireless debugging if it isn't already, tap **"Pair device with pairing code"**, and enter the code Android shows into the prompt Shizuku gives you.
   - Once paired, go back to Shizuku and tap **Start**.
   - (If you have a PC handy, `adb pair`/`adb shell sh /sdcard/Android/data/moe.shizuku.privileged.api/start.sh` from a PC works too — the in-app wireless pairing above is just simpler since it needs no PC.)
3. Open **Screen Recorder**, go to the **Calls** tab. It will show a screen asking to grant Shizuku access — tap **Grant**. You should then see the normal call-recordings list.
4. Make a real phone call and confirm afterward that the recording is not silent.

## The catch: this doesn't survive a reboot

Wireless debugging's *pairing* is remembered by Android, but Shizuku's *service* is not — after the phone restarts, Shizuku will say "not running" again, and the Calls tab won't be able to record until you reopen Shizuku and tap **Start** again. This is a Shizuku limitation on non-rooted devices, not something in Screen Recorder's control; there's no reliable way to auto-start it without root.

A few ways to make this less annoying:
- Add a **Shizuku Start** shortcut to your home screen (Shizuku's own app usually offers this) so restarting it after a reboot is one tap.
- If you rarely reboot your phone, this may just not come up often in practice.
- If this is too inconvenient, the Magisk (root) path in the main `README.md` is the fully-automatic alternative — for rooted devices.

## If recordings come back silent anyway

Same as the Magisk path: some OEM audio HALs only unlock call-audio sources for their own signed dialer, even for a privileged shell-identity process. Check logcat during a call:

```
adb logcat -s CallRecorderUserSvc:* ShizukuCallEngine:* CallRecorderService:*
```

`CallRecorderUserSvc` logs which audio source (if any) actually accepted the configuration inside the Shizuku helper process. If none did, this device's HAL restriction goes deeper than what either path here can reach — there's no generic fix beyond what's already tried (`VOICE_CALL` → `VOICE_DOWNLINK`+`VOICE_UPLINK` → `VOICE_COMMUNICATION`).

## Uninstalling / revoking access

Open Shizuku's app and revoke Screen Recorder's access, or simply stop the Shizuku service. Nothing persists on the system partition — this path never touches `/system`.
