package com.osmanit.screenrecorder.calls.shizuku

import android.media.MediaRecorder
import android.util.Log
import com.osmanit.screenrecorder.calls.ICallRecorderUserService

/**
 * Bound by the app process via Shizuku.bindUserService(), but this class itself runs in a separate
 * process as UID 2000 (shell) - Shizuku starts it that way, not this code. That identity is what makes
 * CAPTURE_AUDIO_OUTPUT actually work here: com.android.shell holds it in AOSP's own platform permission
 * whitelist, so AudioFlinger accepts the recording when it's *this* process asking, not the app's own.
 *
 * Deliberately duplicates CallRecordingEngine's source-fallback loop rather than sharing code across the
 * AIDL boundary - it's ~20 lines and this class must stay independently loadable by Shizuku without
 * pulling in the rest of the app's classes.
 */
class CallRecorderUserService : ICallRecorderUserService.Stub() {

    @Volatile
    private var recorder: MediaRecorder? = null

    override fun startRecording(outputPath: String): Boolean {
        if (recorder != null) return false
        for (source in CANDIDATE_SOURCES) {
            val created = tryStart(source, outputPath)
            if (created != null) {
                recorder = created
                Log.i(TAG, "Recording using audio source $source")
                return true
            }
        }
        Log.w(TAG, "No audio source accepted recording under the shell UID either")
        return false
    }

    override fun stopRecording(): Boolean {
        val current = recorder ?: return false
        recorder = null
        return try {
            current.stop()
            true
        } catch (e: RuntimeException) {
            Log.w(TAG, "Recorder stop failed, recording is likely empty", e)
            false
        } finally {
            current.release()
        }
    }

    override fun isRecording(): Boolean = recorder != null

    /** Called by Shizuku when the app unbinds or the process is torn down; not part of the AIDL contract. */
    fun destroy() {
        recorder?.release()
        recorder = null
    }

    private fun tryStart(source: Int, outputPath: String): MediaRecorder? {
        @Suppress("DEPRECATION") // No Context available in this process; the no-arg ctor is the only option here
        val recorder = MediaRecorder()
        return try {
            recorder.apply {
                setAudioSource(source)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(128_000)
                setAudioSamplingRate(44_100)
                setOutputFile(outputPath)
                prepare()
                start()
            }
            recorder
        } catch (e: Exception) {
            Log.w(TAG, "Audio source $source unavailable", e)
            recorder.release()
            null
        }
    }

    private companion object {
        const val TAG = "CallRecorderUserSvc"

        val CANDIDATE_SOURCES = listOf(
            MediaRecorder.AudioSource.VOICE_CALL,
            MediaRecorder.AudioSource.VOICE_DOWNLINK,
            MediaRecorder.AudioSource.VOICE_UPLINK,
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
        )
    }
}
