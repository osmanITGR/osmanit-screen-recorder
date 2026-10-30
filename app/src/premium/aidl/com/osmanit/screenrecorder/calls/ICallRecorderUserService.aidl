package com.osmanit.screenrecorder.calls;

/**
 * Runs inside a Shizuku UserService process (UID 2000, package identity com.android.shell), which is
 * the only way a non-privileged app can reach android.permission.CAPTURE_AUDIO_OUTPUT without root:
 * AudioFlinger checks the actual calling UID+package at MediaRecorder.start(), not just whether some
 * permission string is in a granted-list, so recording has to happen in this process, not the app's own.
 */
interface ICallRecorderUserService {
    /** outputPath must be a plain absolute path writable by both shell and this app (its own external files dir). */
    boolean startRecording(String outputPath);
    boolean stopRecording();
    boolean isRecording();
}
