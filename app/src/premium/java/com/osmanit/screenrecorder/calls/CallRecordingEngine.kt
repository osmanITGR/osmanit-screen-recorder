package com.osmanit.screenrecorder.calls

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.util.Log

/**
 * Thin [MediaRecorder] wrapper around the privileged call-audio sources. Only works when this APK is mounted
 * as a priv-app and whitelisted for android.permission.CAPTURE_AUDIO_OUTPUT (see the Magisk module); on a
 * normal, non-privileged install every one of these sources is silently silenced by the audio HAL during a
 * call, same as MIC would be.
 *
 * Tries each candidate source until one both configures and actually starts, since which sources are unlocked
 * for a priv-app (as opposed to only the OEM's own signed dialer) varies by device and Android build.
 */
class CallRecordingEngine(private val context: Context) : CallRecordingBackend {

    private var recorder: MediaRecorder? = null
    var activeSourceName: String? = null
        private set

    // Anything but VOICE_CALL hears one side only (the far end, the near end, or the mic), not the whole conversation
    override var oneSided = false
        private set

    /** Starts recording into [output]; returns true if some audio source accepted the configuration. */
    override fun start(output: CallOutputFile): Boolean {
        for (candidate in CANDIDATE_SOURCES) {
            val created = tryStart(candidate, output)
            if (created != null) {
                recorder = created
                activeSourceName = candidate.toString()
                oneSided = candidate != MediaRecorder.AudioSource.VOICE_CALL
                Log.i(TAG, "Recording using audio source $candidate")
                return true
            }
        }
        Log.w(TAG, "No audio source accepted recording; is the priv-app permission actually granted?")
        return false
    }

    /** Stops and releases the recorder. Safe to call even if [start] failed or was never called. */
    override fun stop(): Boolean {
        val current = recorder ?: return false
        recorder = null
        activeSourceName = null
        return try {
            current.stop()
            true
        } catch (e: RuntimeException) {
            // Recorder never received any samples (e.g. call ended within the first instant) - the output is invalid
            Log.w(TAG, "Recorder stop failed, recording is likely empty", e)
            false
        } finally {
            current.release()
        }
    }

    private fun tryStart(source: Int, output: CallOutputFile): MediaRecorder? {
        @Suppress("DEPRECATION") // MediaRecorder() ctor is fine below API 31, and simplest across the whole minSdk range
        val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()
        return try {
            recorder.apply {
                setAudioSource(source)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(128_000)
                setAudioSamplingRate(44_100)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setOutputFile(output.fileDescriptor)
                } else {
                    setOutputFile(output.legacyPath)
                }
                prepare()
                start()
            }
            recorder
        } catch (e: Exception) {
            // IllegalStateException (source rejected) or IOException (prepare failed) both mean "try the next one"
            Log.w(TAG, "Audio source $source unavailable", e)
            recorder.release()
            null
        }
    }

    private companion object {
        const val TAG = "CallRecordingEngine"

        // Ordered by fidelity: VOICE_CALL mixes both parties in one stream where the device supports it, the
        // uplink/downlink pair covers devices that only expose the call halves separately, VOICE_COMMUNICATION
        // is the last resort (works on some OEMs' priv-app whitelist even when VOICE_CALL itself doesn't).
        val CANDIDATE_SOURCES = listOf(
            MediaRecorder.AudioSource.VOICE_CALL,
            MediaRecorder.AudioSource.VOICE_DOWNLINK,
            MediaRecorder.AudioSource.VOICE_UPLINK,
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
        )
    }
}
