#!/usr/bin/env bash
# Runs inside reactivecircus/android-emulator-runner. Installs the patched APK, launches it, and records what happened.
# Deliberately does not log in: this only proves the patched app installs, starts and does not crash on ARM translation.
set -u
mkdir -p emu
APK="${1:-out/patched.apk}"
{
  echo "abilist: $(adb shell getprop ro.product.cpu.abilist | tr -d '\r')"
  echo "sdk: $(adb shell getprop ro.build.version.sdk | tr -d '\r')"
  adb install -g "$APK" 2>&1 | tail -2
} > emu/install.txt 2>&1
adb logcat -c
adb shell monkey -p com.twitter.android -c android.intent.category.LAUNCHER 1 > emu/launch.txt 2>&1
sleep 30
{ echo "pid: $(adb shell pidof com.twitter.android | tr -d '\r')"; adb shell dumpsys activity activities | grep -m3 -i "mResumedActivity\|topResumedActivity"; } > emu/state.txt 2>&1
adb logcat -d > emu/logcat-full.txt 2>&1
grep -E "FATAL EXCEPTION|AndroidRuntime|VerifyError|NoSuchMethodError|ClassNotFound|PikoQuotaFilter" emu/logcat-full.txt | head -40 > emu/crashes.txt
adb exec-out screencap -p > emu/screen.png 2>/dev/null
echo "done" > emu/done.txt
