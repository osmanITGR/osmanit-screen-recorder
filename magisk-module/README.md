# Osmanit Screen Recorder — privileged Magisk module

## What this is, and why it exists

Screen Recorder's **Calls** tab cannot capture the other party's voice during a phone or VoIP call on a normal install. That's not a bug in the app — Android's audio HAL silences every microphone stream belonging to a normal (non-privileged) app the instant a call is active, regardless of audio source. There is no permission, dialog, or code change that lifts this for a normal app; it's enforced below the layer apps can see.

The only real way around it is to make the app a **privileged system app** (`priv-app`), which is what this Magisk module does: it mounts the **entire Screen Recorder Premium app** — `com.osmanit.screenrecorder.premium` — into `/system/priv-app` and grants it `android.permission.CAPTURE_AUDIO_OUTPUT`, a permission Android reserves for privileged/pre-installed apps. This is the same mechanism the well-known **BCR (Basic Call Recorder)** project uses.

**Important — this is the whole app, not a separate small one.** Call recording used to be a standalone companion app; it's now a tab inside Screen Recorder itself, so this module mounts the entire APK (screen recording, screenshots, everything) as a priv-app, not just a small helper.

This only works on a **rooted device with Magisk installed**. Call recording exists only in the **premium edition** (`com.osmanit.screenrecorder.premium`), which is distributed directly, not through Google Play. The Play Store edition (`com.osmanit.screenrecorder`) has no Calls tab, is a separate app, and is not touched by this module, so both can be installed side by side.

**Don't want to root the device?** The Calls tab also supports a no-root alternative through [Shizuku](https://shizuku.rikka.app/) — see `SHIZUKU_SETUP.md` in this same folder. It's less convenient (the Shizuku service has to be restarted manually after every reboot on a non-rooted device) but needs no bootloader unlock and no `/system` modification at all, and doesn't require giving up any other distribution method for the rest of the app. This Magisk module stays the fully-automatic option for devices that are already rooted.

## Before you flash: read this

- **This modifies `/system`.** A misconfigured priv-app mount can, in the worst case, cause a boot loop. Magisk mounts modules non-destructively (your original `/system` files aren't touched), so the standard recovery is: boot into recovery/fastboot and disable the module, or boot to safe mode a few times, which makes Magisk disable all modules automatically. Still, only flash this on a device you're comfortable troubleshooting, and ideally test on a secondary/non-critical phone first.
- **Whether call recording actually works is device-dependent.** Some OEM audio HALs only unlock `VOICE_CALL` for their own signed dialer app, even for a generic priv-app. The Calls tab tries a fallback chain (`VOICE_CALL` → `VOICE_DOWNLINK`+`VOICE_UPLINK` → `VOICE_COMMUNICATION`) but there's no way to know which one (if any) works on a given device without testing on real hardware with a real call.
- **If `com.osmanit.screenrecorder.premium` is already installed as a normal app** (sideloaded), uninstall it first — `adb uninstall com.osmanit.screenrecorder.premium`. (Upgrading from version 4.0.0 or older? That build used the package `com.osmanit.screenrecorder`; uninstall it and its old module too.) A priv-app mount and a regular install of the same package conflict, and since this mounts the whole app now, a leftover normal install would break all of Screen Recorder, not just the Calls tab.

## Build the module zip

The release APK is already built and signed. From the repo root:

```
./gradlew.bat :app:assemblePremiumRelease
bash magisk-module/build.sh
```

This produces `screenrecorder-magisk-module.zip` at the repo root. (If `bash`/`zip` aren't available, `Compress-Archive` in PowerShell over `module.prop`, `customize.sh`, `META-INF`, and `system` — as one flat zip, not a zip-of-a-folder — works identically.)

## Flash it

1. Copy `screenrecorder-magisk-module.zip` to the phone.
2. Open the **Magisk** app → **Modules** → **Install from storage** → select the zip.
3. Let it finish, then **reboot**.
4. After reboot, open **Screen Recorder**, go to the **Calls** tab, and grant the microphone / phone-state / notification permissions it asks for.
5. Make a real phone call (regular carrier call, not just VoIP) and check afterward whether the recording captured both sides.

## Verify the permission actually got granted

```
adb shell dumpsys package com.osmanit.screenrecorder.premium | grep -A2 CAPTURE_AUDIO_OUTPUT
```

You should see `android.permission.CAPTURE_AUDIO_OUTPUT: granted=true`. If it says `granted=false` or doesn't appear at all, the priv-app whitelist didn't take — double check the module actually mounted (`adb shell ls -la /system/priv-app/ScreenRecorder/` should show `ScreenRecorder.apk`) and that `/system/etc/permissions/privapp-permissions-com.osmanit.screenrecorder.premium.xml` is present and matches the package name exactly.

## If recordings come back silent anyway

That means this device's audio HAL doesn't unlock any of `VOICE_CALL`/`VOICE_DOWNLINK`/`VOICE_UPLINK`/`VOICE_COMMUNICATION` for a third-party priv-app — only for the OEM's own dialer. Check logcat during a call:

```
adb logcat -s CallRecordingEngine:* CallRecorderService:*
```

`CallRecordingEngine` logs which audio source (if any) actually accepted the configuration, and warns if none did. At that point the remaining options are OEM-specific (e.g. some ROMs expose a system property or a different privileged API for their own recorder) and would need to be investigated per-device — there's no generic fix beyond what this module already tries.

## Uninstalling

Magisk app → Modules → tap the module → Remove → reboot. This removes the priv-app mount; `/system` is restored to its original state (Magisk never actually touches the real partition). Screen Recorder itself will need reinstalling as a normal app afterward if you still want it.
