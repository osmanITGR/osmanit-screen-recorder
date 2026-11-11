package com.osmanit.screenrecorder.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore("settings")

class SettingsRepository(context: Context) {

    private val dataStore = context.applicationContext.dataStore

    val settings: Flow<RecordingSettings> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it.toSettings() }

    suspend fun update(transform: (RecordingSettings) -> RecordingSettings) {
        dataStore.edit { prefs -> transform(prefs.toSettings()).writeTo(prefs) }
    }

    val setupDone: Flow<Boolean> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[Keys.SETUP_DONE] ?: false }

    suspend fun markSetupDone() {
        dataStore.edit { it[Keys.SETUP_DONE] = true }
    }

    private object Keys {
        val RESOLUTION = intPreferencesKey("resolution")
        val FRAME_RATE = intPreferencesKey("frame_rate")
        val QUALITY = stringPreferencesKey("quality")
        val GAME_MODE = booleanPreferencesKey("game_mode")
        val CODEC = stringPreferencesKey("codec")
        val AUDIO_SOURCE = stringPreferencesKey("audio_source")
        val MIC_VOLUME = intPreferencesKey("mic_volume")
        val INTERNAL_VOLUME = intPreferencesKey("internal_volume")
        val NOISE_SUPPRESSION = booleanPreferencesKey("noise_suppression")
        val COUNTDOWN = intPreferencesKey("countdown")
        val FLOATING_BUBBLE = booleanPreferencesKey("floating_bubble")
        val BUBBLE_SHRINKS = booleanPreferencesKey("bubble_shrinks")
        val SHAKE_TO_STOP = booleanPreferencesKey("shake_to_stop")
        val STOP_ON_SCREEN_OFF = booleanPreferencesKey("stop_on_screen_off")
        val FACECAM_ON_START = booleanPreferencesKey("facecam_on_start")
        val FACECAM_FRONT = booleanPreferencesKey("facecam_front")
        val ORIENTATION_LOCK = stringPreferencesKey("orientation_lock")
        val MAX_DURATION = intPreferencesKey("max_duration")
        val CAPTURE_SINGLE_APP = booleanPreferencesKey("capture_single_app")
        val WATERMARK_ENABLED = booleanPreferencesKey("watermark_enabled")
        val WATERMARK_TEXT = stringPreferencesKey("watermark_text")
        val WATERMARK_POSITION = stringPreferencesKey("watermark_position")
        val WATERMARK_OPACITY = intPreferencesKey("watermark_opacity")
        val FACECAM_SHAPE = stringPreferencesKey("facecam_shape")
        val FACECAM_BORDER_COLOR = intPreferencesKey("facecam_border_color")
        val MIC_BOOST_DB = intPreferencesKey("mic_boost_db")
        val BLUETOOTH_MIC = booleanPreferencesKey("bluetooth_mic")
        val CALL_RECORD_RULE = stringPreferencesKey("call_record_rule")
        val RTMP_ENABLED = booleanPreferencesKey("rtmp_enabled")
        val RTMP_URL = stringPreferencesKey("rtmp_url")
        val RTMP_STREAM_KEY = stringPreferencesKey("rtmp_stream_key")
        val RTMP_ORIENTATION = stringPreferencesKey("rtmp_orientation")
        val SETUP_DONE = booleanPreferencesKey("setup_done")
    }

    private fun Preferences.toSettings(): RecordingSettings {
        val d = RecordingSettings()
        return RecordingSettings(
            resolution = this[Keys.RESOLUTION] ?: d.resolution,
            frameRate = this[Keys.FRAME_RATE] ?: d.frameRate,
            quality = enumOrDefault(this[Keys.QUALITY], d.quality),
            gameMode = this[Keys.GAME_MODE] ?: d.gameMode,
            codec = enumOrDefault(this[Keys.CODEC], d.codec),
            audioSource = enumOrDefault(this[Keys.AUDIO_SOURCE], d.audioSource),
            micVolume = this[Keys.MIC_VOLUME] ?: d.micVolume,
            internalVolume = this[Keys.INTERNAL_VOLUME] ?: d.internalVolume,
            noiseSuppression = this[Keys.NOISE_SUPPRESSION] ?: d.noiseSuppression,
            countdownSeconds = this[Keys.COUNTDOWN] ?: d.countdownSeconds,
            floatingBubble = this[Keys.FLOATING_BUBBLE] ?: d.floatingBubble,
            bubbleShrinks = this[Keys.BUBBLE_SHRINKS] ?: d.bubbleShrinks,
            shakeToStop = this[Keys.SHAKE_TO_STOP] ?: d.shakeToStop,
            stopOnScreenOff = this[Keys.STOP_ON_SCREEN_OFF] ?: d.stopOnScreenOff,
            facecamOnStart = this[Keys.FACECAM_ON_START] ?: d.facecamOnStart,
            facecamFrontCamera = this[Keys.FACECAM_FRONT] ?: d.facecamFrontCamera,
            orientationLock = enumOrDefault(this[Keys.ORIENTATION_LOCK], d.orientationLock),
            maxDurationMinutes = this[Keys.MAX_DURATION] ?: d.maxDurationMinutes,
            captureSingleApp = this[Keys.CAPTURE_SINGLE_APP] ?: d.captureSingleApp,
            watermarkEnabled = this[Keys.WATERMARK_ENABLED] ?: d.watermarkEnabled,
            watermarkText = this[Keys.WATERMARK_TEXT] ?: d.watermarkText,
            watermarkPosition = enumOrDefault(this[Keys.WATERMARK_POSITION], d.watermarkPosition),
            watermarkOpacity = this[Keys.WATERMARK_OPACITY] ?: d.watermarkOpacity,
            facecamShape = enumOrDefault(this[Keys.FACECAM_SHAPE], d.facecamShape),
            facecamBorderColor = this[Keys.FACECAM_BORDER_COLOR] ?: d.facecamBorderColor,
            micBoostDb = this[Keys.MIC_BOOST_DB] ?: d.micBoostDb,
            bluetoothMicEnabled = this[Keys.BLUETOOTH_MIC] ?: d.bluetoothMicEnabled,
            callRecordRule = enumOrDefault(this[Keys.CALL_RECORD_RULE], d.callRecordRule),
            rtmpEnabled = this[Keys.RTMP_ENABLED] ?: d.rtmpEnabled,
            rtmpUrl = this[Keys.RTMP_URL] ?: d.rtmpUrl,
            rtmpStreamKey = this[Keys.RTMP_STREAM_KEY] ?: d.rtmpStreamKey,
            rtmpOrientation = enumOrDefault(this[Keys.RTMP_ORIENTATION], d.rtmpOrientation),
        )
    }

    private fun RecordingSettings.writeTo(prefs: MutablePreferences) {
        prefs[Keys.RESOLUTION] = resolution
        prefs[Keys.FRAME_RATE] = frameRate
        prefs[Keys.QUALITY] = quality.name
        prefs[Keys.GAME_MODE] = gameMode
        prefs[Keys.CODEC] = codec.name
        prefs[Keys.AUDIO_SOURCE] = audioSource.name
        prefs[Keys.MIC_VOLUME] = micVolume
        prefs[Keys.INTERNAL_VOLUME] = internalVolume
        prefs[Keys.NOISE_SUPPRESSION] = noiseSuppression
        prefs[Keys.COUNTDOWN] = countdownSeconds
        prefs[Keys.FLOATING_BUBBLE] = floatingBubble
        prefs[Keys.BUBBLE_SHRINKS] = bubbleShrinks
        prefs[Keys.SHAKE_TO_STOP] = shakeToStop
        prefs[Keys.STOP_ON_SCREEN_OFF] = stopOnScreenOff
        prefs[Keys.FACECAM_ON_START] = facecamOnStart
        prefs[Keys.FACECAM_FRONT] = facecamFrontCamera
        prefs[Keys.ORIENTATION_LOCK] = orientationLock.name
        prefs[Keys.MAX_DURATION] = maxDurationMinutes
        prefs[Keys.CAPTURE_SINGLE_APP] = captureSingleApp
        prefs[Keys.WATERMARK_ENABLED] = watermarkEnabled
        prefs[Keys.WATERMARK_TEXT] = watermarkText
        prefs[Keys.WATERMARK_POSITION] = watermarkPosition.name
        prefs[Keys.WATERMARK_OPACITY] = watermarkOpacity
        prefs[Keys.FACECAM_SHAPE] = facecamShape.name
        prefs[Keys.FACECAM_BORDER_COLOR] = facecamBorderColor
        prefs[Keys.MIC_BOOST_DB] = micBoostDb
        prefs[Keys.BLUETOOTH_MIC] = bluetoothMicEnabled
        prefs[Keys.CALL_RECORD_RULE] = callRecordRule.name
        prefs[Keys.RTMP_ENABLED] = rtmpEnabled
        prefs[Keys.RTMP_URL] = rtmpUrl
        prefs[Keys.RTMP_STREAM_KEY] = rtmpStreamKey
        prefs[Keys.RTMP_ORIENTATION] = rtmpOrientation.name
    }
}
