package com.osmanit.screenrecorder.recording

import android.net.Uri
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface RecorderState {
    data object Idle : RecorderState
    data class Countdown(val secondsLeft: Int) : RecorderState
    data object Starting : RecorderState

    /** Times are SystemClock.elapsedRealtime() milliseconds. */
    data class Recording(
        val startedAtMs: Long,
        val pausedTotalMs: Long = 0,
        val pausedAtMs: Long? = null,
    ) : RecorderState {
        val isPaused: Boolean get() = pausedAtMs != null

        fun elapsedMs(nowMs: Long): Long = ((pausedAtMs ?: nowMs) - startedAtMs - pausedTotalMs).coerceAtLeast(0)

        fun pausedAt(nowMs: Long): Recording = if (isPaused) this else copy(pausedAtMs = nowMs)

        fun resumedAt(nowMs: Long): Recording =
            if (pausedAtMs == null) this else copy(pausedTotalMs = pausedTotalMs + (nowMs - pausedAtMs), pausedAtMs = null)
    }

    data object Saving : RecorderState
}

enum class FailureReason { START_FAILED, NOTHING_RECORDED, SCREENSHOT_FAILED }

sealed interface RecorderEvent {
    data class Saved(val uri: Uri, val stoppedForLowStorage: Boolean, val stoppedByProjectionRevoked: Boolean = false) : RecorderEvent
    data class Failed(val reason: FailureReason) : RecorderEvent
    data object AudioLimited : RecorderEvent
    data object SecureContentDetected : RecorderEvent
    data class MicSilencedByCall(val assistAvailable: Boolean) : RecorderEvent
    data class ScreenshotSaved(val uri: Uri) : RecorderEvent
}

/** Process-wide recorder status, published by [RecorderService] and observed by the UI and the Quick Settings tile. */
object RecorderStateHolder {
    private val mutableState = MutableStateFlow<RecorderState>(RecorderState.Idle)
    val state: StateFlow<RecorderState> = mutableState.asStateFlow()

    private val mutableEvents = MutableSharedFlow<RecorderEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<RecorderEvent> = mutableEvents.asSharedFlow()

    internal fun set(state: RecorderState) {
        mutableState.value = state
    }

    internal fun emit(event: RecorderEvent) {
        mutableEvents.tryEmit(event)
    }
}
