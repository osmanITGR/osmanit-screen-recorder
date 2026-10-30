package com.osmanit.screenrecorder.calls

/**
 * Common shape for the two ways this app can reach privileged call audio: [CallRecordingEngine] (in-process,
 * requires the Magisk priv-app mount) and the Shizuku-backed engine (no root, requires the Shizuku daemon).
 * CallRecorderService picks whichever is available without needing to know which one it got.
 */
interface CallRecordingBackend {
    /** Starts recording into [output]; returns true if some audio source accepted the configuration. */
    fun start(output: CallOutputFile): Boolean

    /** True when only one side of the call (or a degraded source) is being captured, so the user can be told. */
    val oneSided: Boolean get() = false

    /**
     * Stops and releases the backend. Safe to call even if [start] failed or was never called.
     * Returns true only if the output now holds a complete recording that is worth keeping.
     */
    fun stop(): Boolean
}
