package com.osmanit.screenrecorder.recording

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import android.media.audiofx.NoiseSuppressor
import android.media.projection.MediaProjection
import android.os.Build
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.Surface
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import com.osmanit.screenrecorder.settings.OrientationLock
import com.osmanit.screenrecorder.settings.RecordingSettings
import com.osmanit.screenrecorder.settings.VideoCodec
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Captures the screen and audio into an MP4. [start] and [stop] block, so call them off the main thread;
 * [pause], [resume] and [captureFrame] are cheap. Worker-thread failures are reported through [Listener.onEngineError].
 */
class RecordingEngine(
    private val context: Context,
    private val projection: MediaProjection,
    private val settings: RecordingSettings,
    private val output: OutputFile,
    private val listener: Listener,
) {
    interface Listener {
        fun onEngineError(error: Throwable)

        /** The foreground app blocks recording (FLAG_SECURE), so the screen is being captured black. */
        fun onSecureContentDetected()

        /** The live stream dropped and is reconnecting, or ([gaveUp]) has stopped for good. The recording carries on. */
        fun onStreamTrouble(gaveUp: Boolean) = Unit
    }

    /** True when audio was requested but some or all of it couldn't be captured. */
    var audioLimited = false
        private set

    private val streamingEnabled = settings.rtmpEnabled && settings.rtmpUrl.isNotBlank()

    // RTMP here carries H.264 only; an HEVC picture sent as AVC would give viewers a broken stream
    private val videoSettings = if (streamingEnabled) settings.copy(codec = VideoCodec.H264) else settings

    private val streamListener = object : RtmpStreamer.Listener {
        override fun onReconnecting() = listener.onStreamTrouble(gaveUp = false)
        override fun onGaveUp(reason: String) = listener.onStreamTrouble(gaveUp = true)
    }

    private val timeline = RecordingTimeline()
    private val stopRequested = AtomicBoolean(false)
    private val capturingFrame = AtomicBoolean(false)

    private var muxer: MuxerWrapper? = null
    private var videoCodec: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var videoSize: VideoSize? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var videoTrack = -1
    private var secureSampler: SecureContentSampler? = null
    private var screenWidth = 0
    private var screenHeight = 0
    private var densityDpi = 0

    private var audioCodec: MediaCodec? = null
    private var micReader: AudioSourceReader? = null
    private var internalReader: AudioSourceReader? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var audioTrack = -1
    private var sampleRate = 0
    private var audioChannels = 1
    private val audioInfo = MediaCodec.BufferInfo()

    private var videoThread: Thread? = null
    private var audioThread: Thread? = null
    private var rtmpStreamer: RtmpStreamer? = null
    private var videoBitrate = 0
    private var videoStartBitrate = 0
    // Video encoder thread only
    private var streamBitrate: StreamBitrateController? = null
    private var uplinkSampleNs = 0L
    private var uplinkSampleBytes = 0L
    private var uplinkVideoBps = 0
    // Share of the live bitrate allowed while the phone runs hot; set from the service, applied on the video thread
    @Volatile private var heatScale = 1f
    private var appliedHeatScale = 1f
    @Volatile private var lastSyncRequestNs = 0L

    fun start() {
        try {
            setupVideo()
            setupAudio()
            if (streamingEnabled) {
                rtmpStreamer = RtmpStreamer(
                    settings.rtmpUrl,
                    settings.rtmpStreamKey,
                    streamListener,
                    // Viewers see a picture right after (re)connecting instead of waiting up to a key-frame interval
                    keyFrameRequester = { requestSyncFrame(force = false) },
                ).apply { connect() }
                streamBitrate = StreamBitrateController(ceiling = videoBitrate, initial = videoStartBitrate, startNs = System.nanoTime())
            }
            muxer = MuxerWrapper(output.newMuxer(), expectedTracks = if (audioCodec != null) 2 else 1)
            micReader?.start()
            internalReader?.start()
            videoThread = Thread({ guarded(::videoLoop) }, "video-encoder").apply { start() }
            if (audioCodec != null) {
                audioThread = Thread({ guarded(::audioLoop) }, "audio-encoder").apply { start() }
            }
            // Not started: a second createVirtualDisplay() on the same MediaProjection instance is rejected by
            // the platform (Android throws and revokes the whole projection token), which killed every recording
            // a few hundred ms in. Detecting secure/blocked content needs a different approach that doesn't touch
            // MediaProjection a second time - see SecureContentSampler's remaining callers before re-enabling this.
        } catch (e: Exception) {
            stopRequested.set(true)
            muxer?.finish()
            release()
            throw e
        }
    }

    fun pause() {
        if (stopRequested.get() || timeline.isPaused()) return
        timeline.pause(nowUs())
        setVideoInputSuspended(true)
        rtmpStreamer?.pause()
    }

    fun resume() {
        if (stopRequested.get() || !timeline.isPaused()) return
        timeline.resume(nowUs())
        rtmpStreamer?.resume()
        setVideoInputSuspended(false)
        requestSyncFrame(force = true)
    }

    /**
     * Grabs the current screen at the recording's resolution by pointing the capture at an image reader for a
     * moment; the video just holds its last frame meanwhile. [callback] runs on a background thread.
     */
    fun captureFrame(callback: (Bitmap?) -> Unit) {
        val display = virtualDisplay
        val size = videoSize
        val encoderSurface = inputSurface
        if (display == null || size == null || encoderSurface == null || stopRequested.get() || !capturingFrame.compareAndSet(false, true)) {
            callback(null)
            return
        }
        ScreenCapture.grab(
            width = size.width,
            height = size.height,
            attach = { display.surface = it },
            done = { bitmap ->
                if (!stopRequested.get()) runCatching { display.surface = encoderSurface }
                capturingFrame.set(false)
                callback(bitmap)
            },
        )
    }

    /** Flushes both encoders to end of stream and finalizes the file. Returns true if it holds playable media. */
    fun stop(): Boolean {
        if (!stopRequested.compareAndSet(false, true)) return false
        if (timeline.isPaused()) setVideoInputSuspended(false)
        try {
            videoCodec?.signalEndOfInputStream()
        } catch (e: Exception) {
            Log.w(TAG, "signalEndOfInputStream failed", e)
        }
        audioThread?.join(JOIN_TIMEOUT_MS)
        videoThread?.join(JOIN_TIMEOUT_MS)
        val playable = muxer?.finish() ?: false
        release()
        return playable
    }

    // region Video

    private fun setupVideo() {
        val metrics = DisplayMetrics()
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        @Suppress("DEPRECATION")
        display.getRealMetrics(metrics)
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
        densityDpi = metrics.densityDpi

        var targetWidth = screenWidth
        var targetHeight = screenHeight
        // The frame size is fixed for the whole recording, so a stream gets the shape its players expect
        // A live has no "Auto": the shape stays as it started, so an older saved Auto streams in landscape
        val liveOrientation = if (settings.rtmpOrientation == OrientationLock.PORTRAIT) OrientationLock.PORTRAIT else OrientationLock.LANDSCAPE
        when (if (streamingEnabled) liveOrientation else settings.orientationLock) {
            OrientationLock.PORTRAIT -> {
                if (targetWidth > targetHeight) {
                    targetWidth = screenHeight
                    targetHeight = screenWidth
                }
            }
            OrientationLock.LANDSCAPE -> {
                if (targetWidth < targetHeight) {
                    targetWidth = screenHeight
                    targetHeight = screenWidth
                }
            }
            OrientationLock.AUTO -> {}
        }

        // A live can't fall behind; with game mode a recording doesn't push the encoder to its limit either, so the
        // encoder and the screen mirroring it feeds on leave the GPU and CPU to the game
        val encodeSettings = if (streamingEnabled || settings.gameMode) {
            val shortSide = VideoEncoderSelector.realtimeShortSide(targetWidth, targetHeight, videoSettings.frameRate, videoSettings.resolution)
            Log.i(TAG, "Frame ${targetWidth}x$targetHeight, encoding at short side $shortSide (asked ${videoSettings.resolution}, live=$streamingEnabled, game=${settings.gameMode})")
            videoSettings.copy(resolution = shortSide)
        } else {
            videoSettings
        }
        val candidates = VideoEncoderSelector.candidates(targetWidth, targetHeight, encodeSettings)
        var lastError: Exception? = null
        attempts@ for (spec in candidates.take(MAX_ENCODER_ATTEMPTS)) {
            // Some vendor encoders reject optional keys outright, so retry each size with less: first without the
            // High profile request, then with the bare minimum
            for (tier in FormatTier.entries) {
                if (tier == FormatTier.HIGH_PROFILE && !wantsHighProfile(spec)) continue
                try {
                    startVideoEncoder(spec, tier)
                    break@attempts
                } catch (e: Exception) {
                    Log.w(TAG, "Encoder rejected $spec ($tier)", e)
                    lastError = e
                }
            }
        }
        val surface = inputSurface ?: throw IllegalStateException("No usable video encoder", lastError)
        val size = videoSize!!
        virtualDisplay = projection.createVirtualDisplay(
            "ScreenRecorder",
            size.width,
            size.height,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            surface, null, null,
        ) ?: throw IllegalStateException("Could not create virtual display")
    }

    /** How much of the format to ask for; each step down drops keys that some vendor encoders refuse. */
    private enum class FormatTier { HIGH_PROFILE, STANDARD, MINIMAL }

    // High profile gives a visibly cleaner picture at the same bitrate than the Baseline many encoders default to.
    // Only from Android 10, where B-frames can be ruled out: RTMP here sends no composition offsets, and on older
    // versions some encoders turn B-frames on along with High profile.
    private fun wantsHighProfile(spec: VideoEncoderSpec) =
        spec.codec == VideoCodec.H264 && spec.avcHighLevel != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    /** The live stream has to fit a phone's uplink; the saved file shares the encoder, so it shares this limit too. */
    private fun encoderBitrate(spec: VideoEncoderSpec) =
        if (streamingEnabled) minOf(spec.bitrate, STREAM_MAX_BITRATE) else spec.bitrate

    // A live starts low and climbs to what the uplink carries: starting at the top chokes a slow connection in the
    // first seconds, and with it every other app on the phone that needs the network
    private fun startBitrate(spec: VideoEncoderSpec) =
        if (streamingEnabled) minOf(encoderBitrate(spec), STREAM_START_BITRATE) else spec.bitrate

    private fun startVideoEncoder(spec: VideoEncoderSpec, tier: FormatTier) {
        var codec: MediaCodec? = null
        var surface: Surface? = null
        try {
            codec = MediaCodec.createByCodecName(spec.codecName)
            codec.configure(videoFormat(spec, tier), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            surface = codec.createInputSurface()
            codec.start()
        } catch (e: Exception) {
            surface?.release()
            codec?.release()
            throw e
        }
        videoCodec = codec
        inputSurface = surface
        videoSize = spec.size
        videoBitrate = encoderBitrate(spec)
        videoStartBitrate = startBitrate(spec)
        Log.i(TAG, "Video: $spec tier=$tier bitrate=$videoStartBitrate (up to $videoBitrate)")
    }

    private fun videoFormat(spec: VideoEncoderSpec, tier: FormatTier) =
        MediaFormat.createVideoFormat(spec.codec.mimeType, spec.size.width, spec.size.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, startBitrate(spec))
            setInteger(MediaFormat.KEY_FRAME_RATE, spec.frameRate)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            if (tier == FormatTier.MINIMAL) return@apply
            if (tier == FormatTier.HIGH_PROFILE && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileHigh)
                setInteger(MediaFormat.KEY_LEVEL, spec.avcHighLevel!!)
                setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
            }
            // A static screen produces no new frames; repeating keeps the timeline and final frame duration right
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 1_000_000L / spec.frameRate)
            setInteger(MediaFormat.KEY_PRIORITY, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // 90/120 Hz displays would otherwise push every frame into a 30 fps encoder
                setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, spec.frameRate.toFloat())
            }
        }

    private fun videoLoop() {
        val codec = videoCodec ?: return
        val muxer = muxer ?: return
        val info = MediaCodec.BufferInfo()
        var clockOffsetUs: Long? = null
        var needKeyFrame = false
        var eosDeadlineNs = Long.MAX_VALUE
        while (true) {
            if (stopRequested.get() && eosDeadlineNs == Long.MAX_VALUE) eosDeadlineNs = System.nanoTime() + EOS_TIMEOUT_NS
            val index = codec.dequeueOutputBuffer(info, DEQUEUE_TIMEOUT_US)
            when {
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    videoTrack = muxer.addTrack(codec.outputFormat)
                    rtmpStreamer?.onVideoFormat(codec.outputFormat)
                }
                index >= 0 -> {
                    val endOfStream = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (info.size > 0 && !isConfig) {
                        // Surface frames normally use the System.nanoTime clock; correct devices that don't
                        val offset = clockOffsetUs ?: (nowUs() - info.presentationTimeUs)
                            .let { if (abs(it) > CLOCK_MISMATCH_US) it else 0L }
                            .also { clockOffsetUs = it }
                        val outPts = timeline.map(info.presentationTimeUs + offset)
                        val isKeyFrame = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
                        when {
                            outPts == RecordingTimeline.DROPPED -> needKeyFrame = true
                            needKeyFrame && !isKeyFrame -> requestSyncFrame(force = false)
                            else -> {
                                needKeyFrame = false
                                val data = codec.getOutputBuffer(index)!!
                                data.position(info.offset)
                                data.limit(info.offset + info.size)
                                muxer.writeSample(videoTrack, data, outPts, info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv())
                                data.position(info.offset)
                                rtmpStreamer?.let { streamer ->
                                    streamer.sendVideoSample(data, isKeyFrame, outPts)
                                    adaptStreamBitrate(streamer)
                                }
                            }
                        }
                    }
                    codec.releaseOutputBuffer(index, false)
                    if (endOfStream) return
                }
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> if (System.nanoTime() > eosDeadlineNs) return
            }
        }
    }

    private fun setVideoInputSuspended(suspended: Boolean) {
        try {
            videoCodec?.setParameters(bundleOf(MediaCodec.PARAMETER_KEY_SUSPEND to if (suspended) 1 else 0))
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Suspend failed", e)
        }
    }

    /** Video encoder thread only. */
    private fun adaptStreamBitrate(streamer: RtmpStreamer) {
        val controller = streamBitrate ?: return
        val now = System.nanoTime()
        val scale = heatScale
        if (scale != appliedHeatScale) {
            appliedHeatScale = scale
            Log.i(TAG, "Phone temperature: live bitrate limited to ${(scale * 100).toInt()}%")
            controller.setCap((videoBitrate * scale).toInt(), now)?.let(::setVideoBitrate)
        }
        // While connecting (or reconnecting) nothing goes out, which would look like a wide open connection
        if (!streamer.isPublishing) {
            uplinkSampleNs = 0
            return
        }
        if (uplinkSampleNs == 0L || now - uplinkSampleNs >= UPLINK_SAMPLE_NS) {
            val sent = streamer.sentBytes
            if (uplinkSampleNs != 0L) {
                val totalBps = (sent - uplinkSampleBytes) * 8 * 1_000_000_000L / (now - uplinkSampleNs)
                val audioBps = if (audioCodec != null) audioBitrate(audioChannels, streamingEnabled) else 0
                uplinkVideoBps = (totalBps - audioBps).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
            }
            uplinkSampleNs = now
            uplinkSampleBytes = sent
        }
        controller.update(streamer.sendDelayNs, uplinkVideoBps, now)?.let(::setVideoBitrate)
    }

    /**
     * The phone is running hot: [scale] of the usual live bitrate, 1 when it has cooled. Less to encode, encrypt and
     * transmit is less heat, and a throttled phone makes the game being streamed stutter.
     */
    fun setHeatScale(scale: Float) {
        heatScale = scale
    }

    private fun setVideoBitrate(bitrate: Int) {
        try {
            videoCodec?.setParameters(bundleOf(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE to bitrate))
            Log.i(TAG, "Live stream bitrate now ${bitrate / 1000} kbps")
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Bitrate change failed", e)
        }
    }

    private fun requestSyncFrame(force: Boolean) {
        val now = System.nanoTime()
        if (!force && now - lastSyncRequestNs < SYNC_REQUEST_INTERVAL_NS) return
        lastSyncRequestNs = now
        try {
            videoCodec?.setParameters(bundleOf(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME to 0))
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Sync frame request failed", e)
        }
    }

    // endregion

    // region Audio

    private fun setupAudio() {
        val source = settings.audioSource
        val wantsMic = source.usesMic
        // Playback capture only exists from Android 10; older phones record the mic only
        val wantsInternal = source.usesInternal && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        if (source.usesInternal && !wantsInternal) audioLimited = true
        if (!wantsMic && !wantsInternal) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            audioLimited = true
            return
        }
        try {
            // All sources must share one sample rate; settle for a partial set only if no rate suits them all
            val attempts = SAMPLE_RATES.map { it to true } + (SAMPLE_RATES.first() to false)
            for ((rate, requireAll) in attempts) {
                val mic = if (wantsMic) createMicReader(rate) else null
                val internal = if (wantsInternal) createInternalReader(rate) else null
                val complete = (!wantsMic || mic != null) && (!wantsInternal || internal != null)
                if (complete || (!requireAll && (mic != null || internal != null))) {
                    micReader = mic
                    internalReader = internal
                    sampleRate = rate
                    if (!complete) audioLimited = true
                    break
                }
                mic?.release()
                internal?.release()
            }
            if (micReader == null && internalReader == null) {
                audioLimited = true
                return
            }
            if (micReader != null && settings.bluetoothMicEnabled) {
                val am = context.getSystemService(AudioManager::class.java)
                @Suppress("DEPRECATION")
                runCatching {
                    if (am?.isBluetoothScoAvailableOffCall == true) {
                        am.startBluetoothSco()
                        am.isBluetoothScoOn = true
                    }
                }
            }
            val micSession = micReader?.audioSessionId
            if (micSession != null && settings.noiseSuppression && NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(micSession)?.apply { enabled = true }
            }
            audioChannels = if (internalReader != null) 2 else 1
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, audioChannels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, audioBitrate(audioChannels, streamingEnabled))
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, AAC_FRAME_SIZE * audioChannels * 2 * 4)
            }
            audioCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }
            Log.i(TAG, "Audio: $sampleRate Hz, $audioChannels ch, mic=${micReader != null}, internal=${internalReader != null}")
        } catch (e: Exception) {
            Log.e(TAG, "Audio setup failed, recording video only", e)
            releaseAudio()
            audioLimited = true
        }
    }

    @SuppressLint("MissingPermission") // checked in setupAudio
    private fun createMicReader(rate: Int): AudioSourceReader? {
        // AudioSource.MIC on purpose, not VOICE_COMMUNICATION: during a WhatsApp/Messenger/imo call on speakerphone,
        // the remote party's voice can only be captured acoustically through the speaker. VOICE_COMMUNICATION would
        // apply echo cancellation and strip exactly that, leaving only the near end. (Android never lets a normal app
        // capture the call's audio stream directly.) MIC keeps both sides when the call is on speaker.
        val record = buildRecord(rate, AudioFormat.CHANNEL_IN_MONO) { setAudioSource(MediaRecorder.AudioSource.MIC) } ?: return null
        return AudioSourceReader(record, channels = 1, sampleRate = rate, name = "mic-reader")
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    @SuppressLint("MissingPermission") // checked in setupAudio
    private fun createInternalReader(rate: Int): AudioSourceReader? {
        val config = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build()
        val record = buildRecord(rate, AudioFormat.CHANNEL_IN_STEREO) { setAudioPlaybackCaptureConfig(config) } ?: return null
        return AudioSourceReader(record, channels = 2, sampleRate = rate, name = "internal-reader")
    }

    @SuppressLint("MissingPermission")
    private fun buildRecord(rate: Int, channelMask: Int, configure: AudioRecord.Builder.() -> Unit): AudioRecord? {
        val minBuffer = AudioRecord.getMinBufferSize(rate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) return null
        val channels = if (channelMask == AudioFormat.CHANNEL_IN_STEREO) 2 else 1
        val record = try {
            AudioRecord.Builder()
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate)
                        .setChannelMask(channelMask)
                        .build()
                )
                .setBufferSizeInBytes(max(minBuffer * 2, rate / 5 * channels * 2)) // at least 200 ms
                .apply(configure)
                .build()
        } catch (e: Exception) {
            Log.w(TAG, "AudioRecord at $rate Hz unavailable", e)
            return null
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return null
        }
        return record
    }

    private fun audioLoop() {
        val codec = audioCodec ?: return
        val master = micReader ?: internalReader ?: return
        val secondary = if (master === micReader) internalReader else null
        val micGain = AudioMath.gainFromPercentAndBoost(settings.micVolume, settings.micBoostDb)
        val internalGain = AudioMath.gainFromPercent(settings.internalVolume)

        val masterSamples = ShortArray(AAC_FRAME_SIZE * master.channels)
        val secondarySamples = ShortArray(AAC_FRAME_SIZE * audioChannels)
        val mixed = ShortArray(AAC_FRAME_SIZE * audioChannels)
        val maxSecondaryBacklog = sampleRate / 10 // 100 ms
        var baseUs = -1L
        var framesSinceBase = 0L
        var lastFeedNs = System.nanoTime()
        var lastPtsUs = 0L

        while (!stopRequested.get()) {
            if (!master.buffer.awaitAvailable(AAC_FRAME_SIZE * master.channels, WAIT_MS)) {
                // Keep the encoder (and so the muxer) moving if the source goes quiet, e.g. no playback yet
                if (System.nanoTime() - lastFeedNs > SILENCE_FILL_NS) {
                    val pts = timeline.map(nowUs())
                    if (pts != RecordingTimeline.DROPPED) {
                        mixed.fill(0)
                        lastPtsUs = feedAudio(codec, mixed, AAC_FRAME_SIZE * audioChannels, max(pts, lastPtsUs + 1))
                    }
                    lastFeedNs = System.nanoTime()
                    baseUs = -1
                }
                drainAudio(codec, untilEndOfStream = false)
                continue
            }

            val startFrame = master.buffer.position() / master.channels
            val frames = master.buffer.read(masterSamples, 0, AAC_FRAME_SIZE * master.channels) / master.channels
            val now = nowUs()
            val backlogFrames = master.buffer.available() / master.channels
            val estimatedUs = now - (backlogFrames + frames) * 1_000_000L / sampleRate
            val captureUs = master.captureTimeUs(startFrame)?.takeIf { it in (now - MAX_TIMESTAMP_AGE_US)..now } ?: estimatedUs

            // Sample-count timestamps are smooth; re-anchor only when they drift from the capture clock
            val expectedUs = if (baseUs < 0) -1 else baseUs + framesSinceBase * 1_000_000L / sampleRate
            if (baseUs < 0 || abs(captureUs - expectedUs) > RESYNC_THRESHOLD_US) {
                baseUs = captureUs
                framesSinceBase = 0
            }
            val chunkUs = baseUs + framesSinceBase * 1_000_000L / sampleRate
            framesSinceBase += frames

            var secondaryFrames = 0
            if (secondary != null) {
                val backlog = secondary.buffer.available() / secondary.channels - frames
                if (backlog > maxSecondaryBacklog) secondary.buffer.skip((backlog - maxSecondaryBacklog / 2) * secondary.channels)
                secondaryFrames = secondary.buffer.read(secondarySamples, 0, frames * secondary.channels) / secondary.channels
            }

            val outPts = timeline.map(chunkUs)
            if (outPts == RecordingTimeline.DROPPED) continue

            if (master === micReader) {
                AudioMath.mix(masterSamples, frames, micGain, if (secondary != null) secondarySamples else null, secondaryFrames, internalGain, mixed, frames, audioChannels)
            } else {
                AudioMath.mix(null, 0, micGain, masterSamples, frames, internalGain, mixed, frames, audioChannels)
            }
            lastPtsUs = feedAudio(codec, mixed, frames * audioChannels, max(outPts, lastPtsUs + 1))
            lastFeedNs = System.nanoTime()
            drainAudio(codec, untilEndOfStream = false)
        }

        queueEndOfStream(codec, lastPtsUs + 1)
        drainAudio(codec, untilEndOfStream = true)
    }

    /** Feeds interleaved samples, splitting across input buffers as needed. Returns the last timestamp queued. */
    private fun feedAudio(codec: MediaCodec, samples: ShortArray, count: Int, ptsUs: Long): Long {
        var offset = 0
        var pts = ptsUs
        var lastQueuedPts = ptsUs
        var attempts = 0
        while (offset < count) {
            val index = codec.dequeueInputBuffer(DEQUEUE_TIMEOUT_US)
            if (index < 0) {
                drainAudio(codec, untilEndOfStream = false)
                if (++attempts > MAX_INPUT_ATTEMPTS || stopRequested.get()) break
                continue
            }
            val input = codec.getInputBuffer(index)!!
            input.clear()
            val n = min(count - offset, input.remaining() / 2 / audioChannels * audioChannels)
            input.order(ByteOrder.nativeOrder()).asShortBuffer().put(samples, offset, n)
            codec.queueInputBuffer(index, 0, n * 2, pts, 0)
            lastQueuedPts = pts
            offset += n
            pts += (n / audioChannels) * 1_000_000L / sampleRate
        }
        return lastQueuedPts
    }

    private fun queueEndOfStream(codec: MediaCodec, ptsUs: Long) {
        repeat(MAX_INPUT_ATTEMPTS) {
            val index = codec.dequeueInputBuffer(DEQUEUE_TIMEOUT_US)
            if (index >= 0) {
                codec.queueInputBuffer(index, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                return
            }
            drainAudio(codec, untilEndOfStream = false)
        }
    }

    private fun drainAudio(codec: MediaCodec, untilEndOfStream: Boolean) {
        val muxer = muxer ?: return
        val deadlineNs = System.nanoTime() + EOS_TIMEOUT_NS
        while (true) {
            val index = codec.dequeueOutputBuffer(audioInfo, if (untilEndOfStream) DEQUEUE_TIMEOUT_US else 0)
            when {
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    audioTrack = muxer.addTrack(codec.outputFormat)
                    rtmpStreamer?.onAudioFormat(codec.outputFormat)
                }
                index >= 0 -> {
                    val endOfStream = audioInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    if (audioInfo.size > 0 && audioInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        val data = codec.getOutputBuffer(index)!!
                        data.position(audioInfo.offset)
                        data.limit(audioInfo.offset + audioInfo.size)
                        muxer.writeSample(audioTrack, data, audioInfo.presentationTimeUs, audioInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv())
                        data.position(audioInfo.offset)
                        rtmpStreamer?.sendAudioSample(data, audioInfo.presentationTimeUs)
                    }
                    codec.releaseOutputBuffer(index, false)
                    if (endOfStream) return
                }
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!untilEndOfStream || System.nanoTime() > deadlineNs) return
            }
        }
    }

    // endregion

    private fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            if (!stopRequested.get()) {
                Log.e(TAG, "Recording failed", t)
                listener.onEngineError(t)
            }
        }
    }

    private fun release() {
        rtmpStreamer?.disconnect()
        rtmpStreamer = null
        secureSampler?.stop()
        secureSampler = null
        virtualDisplay?.release()
        virtualDisplay = null
        releaseCodec(videoCodec)
        videoCodec = null
        inputSurface?.release()
        inputSurface = null
        releaseAudio()
    }

    private fun releaseAudio() {
        val am = context.getSystemService(AudioManager::class.java)
        @Suppress("DEPRECATION")
        runCatching {
            if (am?.isBluetoothScoOn == true) {
                am.stopBluetoothSco()
                am.isBluetoothScoOn = false
            }
        }
        micReader?.release()
        micReader = null
        internalReader?.release()
        internalReader = null
        noiseSuppressor?.release()
        noiseSuppressor = null
        releaseCodec(audioCodec)
        audioCodec = null
    }

    private fun releaseCodec(codec: MediaCodec?) {
        if (codec == null) return
        try {
            codec.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Codec stop failed", e)
        }
        codec.release()
    }

    private fun nowUs() = System.nanoTime() / 1000

    companion object {
        private const val TAG = "RecordingEngine"
        private val SAMPLE_RATES = listOf(48_000, 44_100)
        private const val AAC_FRAME_SIZE = 1024
        private const val MAX_ENCODER_ATTEMPTS = 8
        private const val MAX_INPUT_ATTEMPTS = 50
        private const val DEQUEUE_TIMEOUT_US = 10_000L
        private const val WAIT_MS = 60L
        private const val JOIN_TIMEOUT_MS = 4_000L
        private const val EOS_TIMEOUT_NS = 2_500_000_000L
        private const val SILENCE_FILL_NS = 200_000_000L
        private const val SYNC_REQUEST_INTERVAL_NS = 500_000_000L
        // Within what YouTube and Facebook recommend for 1080p, and what a good mobile uplink sustains
        private const val STREAM_MAX_BITRATE = 8_000_000
        private const val STREAM_START_BITRATE = 2_500_000
        private const val UPLINK_SAMPLE_NS = 1_000_000_000L
        private const val RESYNC_THRESHOLD_US = 80_000L
        private const val MAX_TIMESTAMP_AGE_US = 2_000_000L
        private const val CLOCK_MISMATCH_US = 1_000_000L

        /** Live audio is lighter: every bit of it shares the uplink with the picture and an online game's traffic. */
        fun audioBitrate(channels: Int, live: Boolean = false) = when {
            live -> if (channels >= 2) 128_000 else 96_000
            channels >= 2 -> 192_000
            else -> 128_000
        }
    }
}
