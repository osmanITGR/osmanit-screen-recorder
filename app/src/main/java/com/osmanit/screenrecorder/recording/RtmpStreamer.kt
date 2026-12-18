package com.osmanit.screenrecorder.recording

import android.media.MediaFormat
import android.util.Log
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.random.Random

/**
 * Lightweight, self-contained RTMP & RTMPS client for live streaming to YouTube, Facebook, Twitch, etc.
 * Formats video as AVC/H.264 and audio as AAC into FLV tags over RTMP chunk streams.
 *
 * Everything is written from one executor thread. Frames wait there in a bounded backlog: when the network can't
 * keep up, video is dropped back to the next key frame instead of piling up in memory.
 */
class RtmpStreamer(
    val url: String,
    val streamKey: String = "",
    private val listener: Listener? = null,
    /** Asks the encoder for a key frame, so the picture can resume at once instead of at the next scheduled one. */
    private val keyFrameRequester: (() -> Unit)? = null,
    private val stallTimeoutMs: Long = STALL_TIMEOUT_MS,
    private val keepAliveIntervalMs: Long = KEEP_ALIVE_INTERVAL_MS,
) {
    interface Listener {
        /** The connection dropped or couldn't be made, and the streamer is trying again. */
        fun onReconnecting()

        /** The server refused the stream, or every retry failed; streaming has stopped for good. */
        fun onGaveUp(reason: String)
    }

    /** The server answered, but said no (bad key, name in use...). Retrying the same request won't help. */
    private class StreamRefused(message: String) : IOException(message)

    companion object {
        private const val TAG = "RtmpStreamer"
        private const val DEFAULT_RTMP_PORT = 1935
        private const val DEFAULT_RTMPS_PORT = 443
        private const val CHUNK_SIZE = 4096
        private const val CONNECT_TIMEOUT_MS = 10000
        private const val REPLY_TIMEOUT_MS = 10000
        private const val WINDOW_ACK_SIZE = 2_500_000
        private const val MAX_PENDING_BYTES = 3L * 1024 * 1024
        // A quarter second at the highest live bitrate, more on a slow uplink: room for a key frame, not for a queue
        private const val SEND_BUFFER_BYTES = 256 * 1024
        private const val TRAFFIC_CLASS_BULK = 0x20
        private const val MAX_RETRIES = 5
        private const val RETRY_DELAY_MS = 2_000L
        private const val MAX_RETRY_DELAY_MS = 10_000L
        private const val EVENT_PING_REQUEST = 6
        private const val EVENT_PING_RESPONSE = 7

        /** A backlog that hasn't moved for this long means the network died without closing the socket. */
        private const val STALL_TIMEOUT_MS = 10_000L

        /** While paused, the last picture is re-sent this often so platforms don't end a stream that went quiet. */
        private const val KEEP_ALIVE_INTERVAL_MS = 1_000L

        /** How long stopping waits for queued frames and the unpublish message to go out. */
        private const val UNPUBLISH_WAIT_MS = 1_500L

        private const val NAL_SPS = 7
        private const val NAL_PPS = 8

        /**
         * Picks the SPS and PPS out of an encoder's codec-specific data. Most encoders put one in csd-0 and the other
         * in csd-1, but some put both in csd-0, and a few omit the start codes; all of those have to work.
         */
        internal fun parameterSets(csd0: ByteArray, csd1: ByteArray?): Pair<ByteArray, ByteArray>? {
            val units = splitNalUnits(csd0) + (csd1?.let(::splitNalUnits) ?: emptyList())
            val sps = units.firstOrNull { it.isNotEmpty() && (it[0].toInt() and 0x1F) == NAL_SPS }
            val pps = units.firstOrNull { it.isNotEmpty() && (it[0].toInt() and 0x1F) == NAL_PPS }
            return if (sps != null && pps != null) sps to pps else null
        }

        /** Splits Annex B data at its start codes; data with no start code is taken as a single NAL unit. */
        internal fun splitNalUnits(data: ByteArray): List<ByteArray> {
            val starts = ArrayList<Pair<Int, Int>>() // start-code position to payload position
            var i = 0
            while (i + 2 < data.size) {
                if (data[i].toInt() == 0 && data[i + 1].toInt() == 0) {
                    if (data[i + 2].toInt() == 1) {
                        starts.add(i to i + 3)
                        i += 3
                        continue
                    }
                    if (i + 3 < data.size && data[i + 2].toInt() == 0 && data[i + 3].toInt() == 1) {
                        starts.add(i to i + 4)
                        i += 4
                        continue
                    }
                }
                i++
            }
            if (starts.isEmpty()) return if (data.isEmpty()) emptyList() else listOf(data)
            return starts.mapIndexedNotNull { index, (_, payload) ->
                val end = if (index + 1 < starts.size) starts[index + 1].first else data.size
                if (end > payload) data.copyOfRange(payload, end) else null
            }
        }
    }

    data class ParsedUrl(
        val isRtmps: Boolean,
        val host: String,
        val port: Int,
        val app: String,
        val key: String,
        val tcUrl: String,
    )

    @Volatile private var socket: Socket? = null
    /**
     * The TCP socket under [socket]; the same object unless the stream is RTMPS. Closing a TLS socket first tries
     * to write a goodbye message, which on a dead network can block as long as the write it is meant to break, so
     * a connection is cut by closing this one.
     */
    @Volatile private var rawSocket: Socket? = null
    @Volatile private var outputStream: DataOutputStream? = null
    @Volatile private var inputStream: DataInputStream? = null
    @Volatile private var executor: ScheduledExecutorService? = null
    @Volatile private var closed = false
    private val isStreaming = AtomicBoolean(false)
    private val reconnecting = AtomicBoolean(false)

    /** Identifies the live connection, so a late failure report from an older one is ignored. */
    @Volatile private var generation = 0
    private var streamId = 1 // executor thread only

    private val pendingBytes = AtomicLong(0)
    // When each queued audio/video write was handed over, oldest first; the writer runs them in this same order
    private val pendingSince = ConcurrentLinkedDeque<Long>()
    private val sentByteCount = AtomicLong(0)
    @Volatile private var waitingForKeyFrame = true
    // Set while video waits for a key frame because the network fell behind, not because a connection just opened
    @Volatile private var droppedForCongestion = false

    // When the writer last finished a frame, or when the backlog last started from empty
    private val lastProgressNs = AtomicLong(System.nanoTime())
    private val stallHandled = AtomicBoolean(false)

    // Audio and video share one time base, or the two tracks drift apart by however much later one of them started
    private val baseMs = AtomicLong(-1)

    // Pausing: the recording's own timeline skips paused spans, but a live stream can't go back in time, so the
    // stream clock runs on through each pause by [pauseOffsetMs] while the last picture is repeated
    @Volatile private var paused = false
    @Volatile private var pausedAtNs = 0L
    @Volatile private var tsAtPauseMs = 0L
    @Volatile private var pauseOffsetMs = 0L
    @Volatile private var lastVideoTs = 0L // written by the writer thread
    private var lastKeyFramePacket: ByteArray? = null // writer thread only
    private var keepAliveTask: ScheduledFuture<*>? = null // main thread (pause/resume)

    @Volatile private var videoConfigSent = false
    @Volatile private var audioConfigSent = false
    @Volatile private var spsBytes: ByteArray? = null
    @Volatile private var ppsBytes: ByteArray? = null
    @Volatile private var audioConfigBytes: ByteArray? = null

    @Volatile private var videoWidth = 1920
    @Volatile private var videoHeight = 1080
    @Volatile private var videoFps = 30
    @Volatile private var videoBitrate = 4000
    @Volatile private var audioSampleRate = 44100
    @Volatile private var audioChannels = 2

    fun parseUrl(rawUrl: String, rawKey: String): ParsedUrl {
        val cleanUrl = rawUrl.trim()
        val isRtmps = cleanUrl.startsWith("rtmps://", ignoreCase = true)
        val withoutScheme = cleanUrl.substringAfter("://")
        val hostAndPort = withoutScheme.substringBefore("/")
        val path = withoutScheme.substringAfter("/", "")

        val host = if (hostAndPort.contains(":")) hostAndPort.substringBefore(":") else hostAndPort
        val port = if (hostAndPort.contains(":")) {
            hostAndPort.substringAfter(":").toIntOrNull() ?: if (isRtmps) DEFAULT_RTMPS_PORT else DEFAULT_RTMP_PORT
        } else {
            if (isRtmps) DEFAULT_RTMPS_PORT else DEFAULT_RTMP_PORT
        }

        val parts = path.split("/").filter { it.isNotBlank() }
        val app = if (parts.isNotEmpty()) parts[0] else "live"
        val embeddedKey = if (parts.size > 1) parts.drop(1).joinToString("/") else ""
        val effectiveKey = rawKey.trim().ifBlank { embeddedKey }
        val tcUrl = "${if (isRtmps) "rtmps" else "rtmp"}://$host:$port/$app"

        return ParsedUrl(
            isRtmps = isRtmps,
            host = host,
            port = port,
            app = app,
            key = effectiveKey,
            tcUrl = tcUrl,
        )
    }

    /** Starts connecting in the background; failures are reported through the [Listener]. */
    fun connect() {
        if (executor != null || closed) return
        // Ordinary priority on purpose: above it the writer would compete with a game being played and streamed
        val exec = Executors.newSingleThreadScheduledExecutor { Thread(it, "rtmp-writer") }
        executor = exec
        exec.execute { establishWithRetries() }
    }

    /** [announced] is true when the caller already told the listener a reconnect is under way. */
    private fun establishWithRetries(announced: Boolean = false) {
        var failures = 0
        while (!closed) {
            try {
                establish()
                return
            } catch (e: InterruptedException) {
                return
            } catch (e: Exception) {
                closeConnection()
                if (closed) return
                Log.w(TAG, "RTMP connection attempt failed", e)
                if (e is StreamRefused || ++failures > MAX_RETRIES) {
                    giveUp(e.message ?: "connection failed")
                    return
                }
                if (failures == 1 && !announced) listener?.onReconnecting()
                try {
                    Thread.sleep(minOf(RETRY_DELAY_MS * failures, MAX_RETRY_DELAY_MS))
                } catch (_: InterruptedException) {
                    return
                }
            }
        }
    }

    private fun giveUp(reason: String) {
        isStreaming.set(false)
        Log.e(TAG, "RTMP streaming stopped: $reason")
        listener?.onGaveUp(reason)
    }

    /** Connects, performs the RTMP handshake and publish sequence, and waits for the server to accept the stream. */
    private fun establish() {
        val parsed = parseUrl(url, streamKey)
        if (parsed.host.isBlank()) throw StreamRefused("No server address")
        if (parsed.key.isBlank()) throw StreamRefused("No stream key")
        Log.i(TAG, "Connecting to ${parsed.host}:${parsed.port} (app=${parsed.app}, rtmps=${parsed.isRtmps})")

        videoConfigSent = false
        audioConfigSent = false
        val plain = Socket()
        var connected: Socket = plain
        try {
            plain.tcpNoDelay = true
            // The kernel would otherwise soak up several seconds of video before a write blocks, so by the time the
            // app saw a backlog the uplink - and everything else on the phone that needs it - would long be choked
            plain.sendBufferSize = SEND_BUFFER_BYTES
            // Marked as bulk traffic (DSCP CS1), so the phone's Wi-Fi and routers that honour it send an online
            // game's packets first and the stream doesn't add to its ping
            runCatching { plain.trafficClass = TRAFFIC_CLASS_BULK }
            socket = plain // visible to disconnect() from here on, so a stop during the handshake can cut it short
            rawSocket = plain
            plain.connect(InetSocketAddress(parsed.host, parsed.port), CONNECT_TIMEOUT_MS)
            if (parsed.isRtmps) {
                // Layering over the connected socket sends the server name (SNI); the HTTPS algorithm makes the
                // handshake check the certificate belongs to this host, so the stream key can't go to an impostor
                val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                val tls = factory.createSocket(plain, parsed.host, parsed.port, true) as SSLSocket
                tls.sslParameters = tls.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
                tls.soTimeout = REPLY_TIMEOUT_MS
                tls.startHandshake()
                // Checked again explicitly: not every Android TLS provider enforces the endpoint algorithm above
                if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(parsed.host, tls.session)) {
                    throw SSLPeerUnverifiedException("Certificate does not match ${parsed.host}")
                }
                connected = tls
                socket = tls
            }
            connected.soTimeout = REPLY_TIMEOUT_MS

            val out = DataOutputStream(BufferedOutputStream(connected.getOutputStream()))
            val input = DataInputStream(BufferedInputStream(connected.getInputStream()))
            outputStream = out
            inputStream = input

            performHandshake(out, input)
            val reader = RtmpMessageReader(input)
            setChunkSize(out, CHUNK_SIZE)
            sendConnect(out, parsed)
            sendWindowAckSize(out)
            awaitResult(reader, out, transaction = 1.0)
            sendReleaseStream(out, parsed.key)
            sendFCPublish(out, parsed.key)
            sendCreateStream(out)
            val created = awaitResult(reader, out, transaction = 4.0)
            streamId = (created.getOrNull(3) as? Double)?.toInt() ?: 1
            sendPublish(out, parsed.key)
            awaitPublishStart(reader, out)

            if (closed) throw IOException("Streaming was stopped while connecting")
            connected.soTimeout = 0 // from here a reader thread waits for the server's messages
            baseMs.set(-1)
            // A new connection starts its clock at zero; a pause in progress is measured from here on
            pauseOffsetMs = 0
            lastVideoTs = 0
            if (paused) {
                pausedAtNs = System.nanoTime()
                tsAtPauseMs = 0
            }
            waitingForKeyFrame = true
            droppedForCongestion = false
            stallHandled.set(false)
            lastProgressNs.set(System.nanoTime())
            generation++
            isStreaming.set(true)
            Log.i(TAG, "RTMP connection established and stream published")
            sendPendingMetadataAndConfigs()
            startReader(reader, generation)
            keyFrameRequester?.invoke()
        } catch (e: Exception) {
            runCatching { connected.close() }
            runCatching { plain.close() }
            throw e
        }
    }

    private fun performHandshake(out: DataOutputStream, `in`: DataInputStream) {
        // C0: RTMP version 3
        out.writeByte(0x03)
        // C1: 1536 bytes (4 bytes timestamp 0, 4 bytes zeros, 1528 random)
        val c1 = ByteArray(1536)
        Random.nextBytes(c1)
        for (i in 0 until 8) c1[i] = 0
        out.write(c1)
        out.flush()

        // S0: 1 byte
        val s0 = `in`.readByte()
        if (s0.toInt() != 0x03) throw IOException("Server responded with unsupported RTMP version: $s0")
        // S1: 1536 bytes
        val s1 = ByteArray(1536)
        `in`.readFully(s1)
        // S2: 1536 bytes
        val s2 = ByteArray(1536)
        `in`.readFully(s2)

        // C2: Echo S1
        out.write(s1)
        out.flush()
    }

    /** Reads server messages until the reply to [transaction] arrives, answering pings on the way. */
    private fun awaitResult(reader: RtmpMessageReader, out: DataOutputStream, transaction: Double): List<Any?> {
        while (true) {
            val message = reader.read()
            pongFor(message)?.let { sendPong(out, it) }
            if (message.type != RtmpMessage.TYPE_COMMAND_AMF0) continue
            val values = Amf0.readAll(message.payload)
            val name = values.firstOrNull() as? String ?: continue
            if ((name == "_result" || name == "_error") && values.getOrNull(1) == transaction) {
                if (name == "_error") throw StreamRefused("Server rejected the request (${statusCode(values) ?: "error"})")
                return values
            }
        }
    }

    private fun awaitPublishStart(reader: RtmpMessageReader, out: DataOutputStream) {
        while (true) {
            val message = reader.read()
            pongFor(message)?.let { sendPong(out, it) }
            if (message.type != RtmpMessage.TYPE_COMMAND_AMF0) continue
            val values = Amf0.readAll(message.payload)
            if (values.firstOrNull() != "onStatus") continue
            val code = statusCode(values)
            if (code == "NetStream.Publish.Start") return
            if (isErrorStatus(values)) throw StreamRefused(code ?: "publish refused")
        }
    }

    private fun statusInfo(values: List<Any?>): Map<*, *>? = values.getOrNull(3) as? Map<*, *>

    private fun statusCode(values: List<Any?>): String? = statusInfo(values)?.get("code") as? String

    private fun isErrorStatus(values: List<Any?>): Boolean {
        val info = statusInfo(values) ?: return false
        val code = info["code"] as? String ?: ""
        return info["level"] == "error" || code.endsWith(".BadName") || code.endsWith(".Rejected") || code.contains("Denied")
    }

    /** The reply to a ping request from the server, or null if [message] isn't one. */
    private fun pongFor(message: RtmpMessage): ByteArray? {
        if (message.type != RtmpMessage.TYPE_USER_CONTROL || message.payload.size < 6) return null
        val event = ((message.payload[0].toInt() and 0xFF) shl 8) or (message.payload[1].toInt() and 0xFF)
        if (event != EVENT_PING_REQUEST) return null
        val pong = ByteArray(6)
        pong[1] = EVENT_PING_RESPONSE.toByte()
        System.arraycopy(message.payload, 2, pong, 2, 4)
        return pong
    }

    private fun sendPong(out: DataOutputStream, pong: ByteArray) {
        writeChunk(out, csid = 2, messageType = RtmpMessage.TYPE_USER_CONTROL, streamId = 0, timestamp = 0, payload = pong)
        out.flush()
    }

    /** Waits for server messages once publishing: answers pings and notices the server hanging up or objecting. */
    private fun startReader(reader: RtmpMessageReader, gen: Int) {
        Thread({
            try {
                while (gen == generation && !closed) {
                    val message = reader.read()
                    pongFor(message)?.let { pong ->
                        executor?.execute {
                            if (gen != generation) return@execute
                            val out = outputStream ?: return@execute
                            try {
                                sendPong(out, pong)
                            } catch (e: IOException) {
                                onConnectionLost(gen)
                            }
                        }
                    }
                    if (message.type == RtmpMessage.TYPE_COMMAND_AMF0) {
                        val values = Amf0.readAll(message.payload)
                        if (values.firstOrNull() == "onStatus" && isErrorStatus(values)) {
                            Log.w(TAG, "Server reported ${statusCode(values)}")
                            onConnectionLost(gen)
                            return@Thread
                        }
                    }
                }
            } catch (e: Exception) {
                if (!closed && gen == generation) {
                    Log.w(TAG, "RTMP connection lost: ${e.message}")
                    onConnectionLost(gen)
                }
            }
        }, "rtmp-reader").apply { isDaemon = true }.start()
    }

    /** Called from any thread when the connection fails; starts a single reconnect for that connection. */
    private fun onConnectionLost(gen: Int) {
        if (closed || gen != generation) return
        if (!reconnecting.compareAndSet(false, true)) return
        isStreaming.set(false)
        listener?.onReconnecting()
        val exec = executor
        if (exec == null) {
            reconnecting.set(false)
            return
        }
        try {
            exec.execute {
                try {
                    closeConnection()
                    establishWithRetries(announced = true)
                } finally {
                    reconnecting.set(false)
                }
            }
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            reconnecting.set(false)
        }
    }

    private fun setChunkSize(out: DataOutputStream, size: Int) {
        val payload = ByteArray(4)
        payload[0] = ((size shr 24) and 0xFF).toByte()
        payload[1] = ((size shr 16) and 0xFF).toByte()
        payload[2] = ((size shr 8) and 0xFF).toByte()
        payload[3] = (size and 0xFF).toByte()
        writeChunk(out, csid = 2, messageType = 0x01, streamId = 0, timestamp = 0, payload = payload)
        out.flush()
    }

    private fun sendWindowAckSize(out: DataOutputStream) {
        val payload = ByteArray(4)
        payload[0] = ((WINDOW_ACK_SIZE shr 24) and 0xFF).toByte()
        payload[1] = ((WINDOW_ACK_SIZE shr 16) and 0xFF).toByte()
        payload[2] = ((WINDOW_ACK_SIZE shr 8) and 0xFF).toByte()
        payload[3] = (WINDOW_ACK_SIZE and 0xFF).toByte()
        writeChunk(out, csid = 2, messageType = RtmpMessage.TYPE_WINDOW_ACK_SIZE, streamId = 0, timestamp = 0, payload = payload)
        out.flush()
    }

    private fun sendConnect(out: DataOutputStream, parsed: ParsedUrl) {
        val amf = ByteArrayOutputStream()
        writeAmfString(amf, "connect")
        writeAmfNumber(amf, 1.0)
        writeAmfObject(amf, mapOf(
            "app" to parsed.app,
            "flashVer" to "FMLE/3.0 (compatible; FMSc/1.0)",
            "tcUrl" to parsed.tcUrl,
            "type" to "nonprivate",
            "fpad" to false,
            "capabilities" to 15.0,
            "audioCodecs" to 3575.0,
            "videoCodecs" to 252.0,
            "videoFunction" to 1.0,
        ))
        writeChunk(out, csid = 3, messageType = 0x14, streamId = 0, timestamp = 0, payload = amf.toByteArray())
        out.flush()
    }

    private fun sendReleaseStream(out: DataOutputStream, key: String) {
        val amf = ByteArrayOutputStream()
        writeAmfString(amf, "releaseStream")
        writeAmfNumber(amf, 2.0)
        writeAmfNull(amf)
        writeAmfString(amf, key)
        writeChunk(out, csid = 3, messageType = 0x14, streamId = 0, timestamp = 0, payload = amf.toByteArray())
        out.flush()
    }

    private fun sendFCPublish(out: DataOutputStream, key: String) {
        val amf = ByteArrayOutputStream()
        writeAmfString(amf, "FCPublish")
        writeAmfNumber(amf, 3.0)
        writeAmfNull(amf)
        writeAmfString(amf, key)
        writeChunk(out, csid = 3, messageType = 0x14, streamId = 0, timestamp = 0, payload = amf.toByteArray())
        out.flush()
    }

    private fun sendCreateStream(out: DataOutputStream) {
        val amf = ByteArrayOutputStream()
        writeAmfString(amf, "createStream")
        writeAmfNumber(amf, 4.0)
        writeAmfNull(amf)
        writeChunk(out, csid = 3, messageType = 0x14, streamId = 0, timestamp = 0, payload = amf.toByteArray())
        out.flush()
    }

    private fun sendPublish(out: DataOutputStream, key: String) {
        val amf = ByteArrayOutputStream()
        writeAmfString(amf, "publish")
        writeAmfNumber(amf, 5.0)
        writeAmfNull(amf)
        writeAmfString(amf, key)
        writeAmfString(amf, "live")
        writeChunk(out, csid = 3, messageType = 0x14, streamId = streamId, timestamp = 0, payload = amf.toByteArray())
        out.flush()
    }

    private fun sendPendingMetadataAndConfigs() {
        val out = outputStream ?: return
        try {
            // Send Metadata
            val amf = ByteArrayOutputStream()
            writeAmfString(amf, "@setDataFrame")
            writeAmfString(amf, "onMetaData")
            writeAmfEcmaArray(amf, mapOf(
                "width" to videoWidth.toDouble(),
                "height" to videoHeight.toDouble(),
                "videocodecid" to 7.0, // AVC
                "videodatarate" to videoBitrate.toDouble(),
                "framerate" to videoFps.toDouble(),
                "audiocodecid" to 10.0, // AAC
                "audiosamplerate" to audioSampleRate.toDouble(),
                "audiosamplesize" to 16.0,
                "stereo" to (audioChannels == 2),
            ))
            writeChunk(out, csid = 3, messageType = 0x12, streamId = streamId, timestamp = 0, payload = amf.toByteArray())

            // Video sequence header
            val sps = spsBytes
            val pps = ppsBytes
            if (sps != null && pps != null) {
                sendAvcSequenceHeader(out, sps, pps)
                videoConfigSent = true
            }

            // Audio sequence header
            val aacConfig = audioConfigBytes
            if (aacConfig != null) {
                sendAacSequenceHeader(out, aacConfig)
                audioConfigSent = true
            }

            out.flush()
        } catch (e: Exception) {
            Log.e(TAG, "Sending metadata/configs failed", e)
            onConnectionLost(generation)
        }
    }

    /**
     * Hands [task] to the writer. Called from the encoder threads, which may race a stop: [disconnect] shuts the
     * writer down, and a task arriving after that is dropped rather than failing the recording.
     */
    private fun onWriter(task: () -> Unit) {
        try {
            executor?.execute { task() }
        } catch (e: RejectedExecutionException) {
            Log.i(TAG, "Writer already stopped; dropped a late task")
        }
    }

    fun onVideoFormat(format: MediaFormat) {
        if (format.containsKey(MediaFormat.KEY_WIDTH)) videoWidth = format.getInteger(MediaFormat.KEY_WIDTH)
        if (format.containsKey(MediaFormat.KEY_HEIGHT)) videoHeight = format.getInteger(MediaFormat.KEY_HEIGHT)
        if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) videoFps = format.getInteger(MediaFormat.KEY_FRAME_RATE)
        if (format.containsKey(MediaFormat.KEY_BIT_RATE)) videoBitrate = format.getInteger(MediaFormat.KEY_BIT_RATE) / 1000

        val csd0 = format.getByteBuffer("csd-0")?.let(::copyOf) ?: return
        val csd1 = format.getByteBuffer("csd-1")?.let(::copyOf)
        val sets = parameterSets(csd0, csd1)
        if (sets == null) {
            Log.w(TAG, "Encoder format has no SPS/PPS; the stream can't be decoded without them")
            return
        }
        run {
            val (sps, pps) = sets
            spsBytes = sps
            ppsBytes = pps
            if (isStreaming.get() && !videoConfigSent) {
                onWriter {
                    outputStream?.let { out ->
                        try {
                            sendAvcSequenceHeader(out, sps, pps)
                            videoConfigSent = true
                            out.flush()
                        } catch (e: IOException) {
                            onConnectionLost(generation)
                        }
                    }
                }
            }
        }
    }

    fun onAudioFormat(format: MediaFormat) {
        if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) audioSampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) audioChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

        val csd0 = format.getByteBuffer("csd-0")
        if (csd0 != null) {
            val bytes = ByteArray(csd0.remaining())
            val dup = csd0.duplicate()
            dup.get(bytes)
            audioConfigBytes = bytes
            if (isStreaming.get() && !audioConfigSent) {
                onWriter {
                    outputStream?.let { out ->
                        try {
                            sendAacSequenceHeader(out, bytes)
                            audioConfigSent = true
                            out.flush()
                        } catch (e: IOException) {
                            onConnectionLost(generation)
                        }
                    }
                }
            }
        }
    }

    /**
     * Stream time of a sample: milliseconds since the first sample of this connection on the clock shared by audio
     * and video, plus the time spent paused (which the recording's timeline leaves out).
     */
    private fun relativeMs(ptsUs: Long): Long {
        val ptsMs = ptsUs / 1000
        baseMs.compareAndSet(-1, ptsMs)
        return (ptsMs - baseMs.get()).coerceAtLeast(0) + pauseOffsetMs
    }

    /**
     * The recording was paused. Viewers keep seeing the last picture (nothing new from the screen, no sound) and the
     * connection stays alive, instead of the platform ending a broadcast that went silent.
     */
    fun pause() {
        if (paused || closed) return
        tsAtPauseMs = lastVideoTs
        pausedAtNs = System.nanoTime()
        paused = true
        val exec = executor ?: return
        keepAliveTask = try {
            exec.scheduleWithFixedDelay(::sendKeepAlive, keepAliveIntervalMs, keepAliveIntervalMs, TimeUnit.MILLISECONDS)
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            null
        }
    }

    fun resume() {
        if (!paused) return
        keepAliveTask?.cancel(false)
        keepAliveTask = null
        pauseOffsetMs += (System.nanoTime() - pausedAtNs) / 1_000_000
        paused = false
    }

    /** Writer thread: repeats the last key frame at the current stream time. */
    private fun sendKeepAlive() {
        if (!paused || !isStreaming.get()) return
        val packet = lastKeyFramePacket ?: return
        val out = outputStream ?: return
        val ts = maxOf(tsAtPauseMs + (System.nanoTime() - pausedAtNs) / 1_000_000, lastVideoTs + 1)
        try {
            writeChunk(out, csid = 6, messageType = 0x09, streamId = streamId, timestamp = ts, payload = packet)
            out.flush()
            lastVideoTs = ts
            lastProgressNs.set(System.nanoTime())
        } catch (e: IOException) {
            onConnectionLost(generation)
        }
    }

    fun sendVideoSample(naluBuffer: ByteBuffer, isKeyFrame: Boolean, ptsUs: Long) {
        if (!isStreaming.get()) return
        checkStall()
        // After a gap the picture can only restart on a key frame; sending the deltas that follow would smear
        if (waitingForKeyFrame && !isKeyFrame) {
            // Right after (re)connecting viewers have no picture yet, so ask for one at once. After a congestion drop
            // the encoder's own key frame is at most a GOP away; asking for more would spend the bitrate on key frames
            // and blur every other frame, in the saved recording too since it comes from the same encoder.
            if (!droppedForCongestion) keyFrameRequester?.invoke()
            return
        }
        val backlog = pendingBytes.get()
        if (backlog > MAX_PENDING_BYTES && (!isKeyFrame || backlog > MAX_PENDING_BYTES * 2)) {
            waitingForKeyFrame = true
            droppedForCongestion = true
            return
        }
        if (isKeyFrame) {
            waitingForKeyFrame = false
            droppedForCongestion = false
        }
        val relativePtsMs = relativeMs(ptsUs)

        // The one copy that has to happen here: the encoder reuses its buffer once this returns
        val annexB = ByteArray(naluBuffer.remaining())
        naluBuffer.duplicate().get(annexB)

        val gen = generation
        enqueue(gen, annexB.size) { out ->
            val packet = FlvVideo.avcPacket(annexB, isKeyFrame) ?: return@enqueue
            // Never behind a repeated pause frame already sent, or players would see time run backwards
            val ts = maxOf(relativePtsMs, lastVideoTs)
            writeChunk(out, csid = 6, messageType = 0x09, streamId = streamId, timestamp = ts, payload = packet)
            out.flush()
            lastVideoTs = ts
            if (isKeyFrame) lastKeyFramePacket = packet
        }
    }

    /**
     * How long the oldest frame still waiting for the network has waited. Unlike a byte count it doesn't jump for one
     * big key frame: it only grows when sending keeps falling behind, from a slow uplink or a starved writer alike.
     */
    val sendDelayNs: Long get() = pendingSince.peekFirst()?.let { System.nanoTime() - it } ?: 0L

    /** Audio and video bytes written to the connection so far; its rate is what the uplink carries while frames queue. */
    val sentBytes: Long get() = sentByteCount.get()

    /** True once the server accepted the stream and until it drops; frames are only sent in between. */
    val isPublishing: Boolean get() = isStreaming.get()

    fun sendAudioSample(audioBuffer: ByteBuffer, ptsUs: Long) {
        if (!isStreaming.get()) return
        checkStall()
        if (pendingBytes.get() > MAX_PENDING_BYTES * 3) return
        val relativePtsMs = relativeMs(ptsUs)

        val rawAac = ByteArray(audioBuffer.remaining())
        val dup = audioBuffer.duplicate()
        dup.get(rawAac)

        val gen = generation
        enqueue(gen, rawAac.size) { out ->
            // FLV Audio Tag Header: 0xAF for Stereo AAC, 0xAE for Mono AAC
            val soundFormatByte = (if (audioChannels == 2) 0xAF else 0xAE).toByte()
            val tagHeader = byteArrayOf(soundFormatByte, 0x01.toByte()) // 1: AAC raw

            val fullPacket = ByteArray(tagHeader.size + rawAac.size)
            System.arraycopy(tagHeader, 0, fullPacket, 0, tagHeader.size)
            System.arraycopy(rawAac, 0, fullPacket, tagHeader.size, rawAac.size)

            writeChunk(out, csid = 4, messageType = 0x08, streamId = streamId, timestamp = relativePtsMs, payload = fullPacket)
            out.flush()
        }
    }

    /**
     * Queues [write] on the writer thread. The [size] counted into the backlog is released once it has run or been
     * skipped. A frame from before a reconnect is skipped, and a write error starts a reconnect.
     */
    private fun enqueue(gen: Int, size: Int, write: (DataOutputStream) -> Unit) {
        val exec = executor ?: return
        // A backlog that starts from empty starts its stall clock now, not at the last write before an idle spell
        if (pendingBytes.addAndGet(size.toLong()) == size.toLong()) lastProgressNs.set(System.nanoTime())
        pendingSince.addLast(System.nanoTime())
        try {
            exec.execute {
                try {
                    val out = outputStream
                    if (gen == generation && isStreaming.get() && out != null) {
                        write(out)
                        sentByteCount.addAndGet(size.toLong())
                    }
                } catch (e: IOException) {
                    Log.w(TAG, "Send failed: ${e.message}")
                    onConnectionLost(gen)
                } finally {
                    pendingBytes.addAndGet(-size.toLong())
                    pendingSince.pollFirst()
                    lastProgressNs.set(System.nanoTime())
                }
            }
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            pendingBytes.addAndGet(-size.toLong())
            pendingSince.pollLast()
        }
    }

    /**
     * A write blocked on a network that vanished without a reset (Wi-Fi dropped, mobile data lost) would hang for many
     * minutes and nothing else would notice. When the backlog stops moving, closing the socket fails that write, which
     * then reconnects as for any other error.
     */
    private fun checkStall() {
        if (pendingBytes.get() == 0L) return
        val stalledNs = System.nanoTime() - lastProgressNs.get()
        if (stalledNs < stallTimeoutMs * 1_000_000 || !stallHandled.compareAndSet(false, true)) return
        Log.w(TAG, "RTMP writes stalled for ${stalledNs / 1_000_000} ms; dropping the connection")
        // This runs on the encoder thread: cut the TCP socket, which can't block, rather than close the TLS one
        runCatching { (rawSocket ?: socket)?.close() }
    }

    private fun copyOf(buffer: ByteBuffer): ByteArray {
        val dup = buffer.duplicate()
        return ByteArray(dup.remaining()).also { dup.get(it) }
    }

    private fun sendUnpublish(out: DataOutputStream) {
        val key = parseUrl(url, streamKey).key
        val fcUnpublish = ByteArrayOutputStream()
        writeAmfString(fcUnpublish, "FCUnpublish")
        writeAmfNumber(fcUnpublish, 6.0)
        writeAmfNull(fcUnpublish)
        writeAmfString(fcUnpublish, key)
        writeChunk(out, csid = 3, messageType = 0x14, streamId = 0, timestamp = 0, payload = fcUnpublish.toByteArray())
        val deleteStream = ByteArrayOutputStream()
        writeAmfString(deleteStream, "deleteStream")
        writeAmfNumber(deleteStream, 7.0)
        writeAmfNull(deleteStream)
        writeAmfNumber(deleteStream, streamId.toDouble())
        writeChunk(out, csid = 3, messageType = 0x14, streamId = 0, timestamp = 0, payload = deleteStream.toByteArray())
        out.flush()
    }

    private fun sendAvcSequenceHeader(out: DataOutputStream, sps: ByteArray, pps: ByteArray) {
        val flvHeader = byteArrayOf(0x17.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte())
        val avcRecord = ByteArrayOutputStream()
        avcRecord.write(0x01) // configurationVersion
        avcRecord.write(if (sps.size > 1) sps[1].toInt() else 0x64) // AVCProfileIndication
        avcRecord.write(if (sps.size > 2) sps[2].toInt() else 0x00) // profile_compatibility
        avcRecord.write(if (sps.size > 3) sps[3].toInt() else 0x1F) // AVCLevelIndication
        avcRecord.write(0xFF) // lengthSizeMinusOneWithReserved (4-byte NALU length)
        avcRecord.write(0xE1) // numOfSequenceParameterSetsWithReserved (1 SPS)
        avcRecord.write((sps.size shr 8) and 0xFF)
        avcRecord.write(sps.size and 0xFF)
        avcRecord.write(sps)
        avcRecord.write(0x01) // numOfPictureParameterSets (1 PPS)
        avcRecord.write((pps.size shr 8) and 0xFF)
        avcRecord.write(pps.size and 0xFF)
        avcRecord.write(pps)

        val recordBytes = avcRecord.toByteArray()
        val payload = ByteArray(flvHeader.size + recordBytes.size)
        System.arraycopy(flvHeader, 0, payload, 0, flvHeader.size)
        System.arraycopy(recordBytes, 0, payload, flvHeader.size, recordBytes.size)

        writeChunk(out, csid = 6, messageType = 0x09, streamId = streamId, timestamp = 0, payload = payload)
    }

    private fun sendAacSequenceHeader(out: DataOutputStream, aacConfig: ByteArray) {
        val flvHeader = byteArrayOf(
            (if (audioChannels == 2) 0xAF else 0xAE).toByte(),
            0x00.toByte(), // 0: AAC sequence header
        )
        val payload = ByteArray(flvHeader.size + aacConfig.size)
        System.arraycopy(flvHeader, 0, payload, 0, flvHeader.size)
        System.arraycopy(aacConfig, 0, payload, flvHeader.size, aacConfig.size)

        writeChunk(out, csid = 4, messageType = 0x08, streamId = streamId, timestamp = 0, payload = payload)
    }

    private fun writeChunk(out: DataOutputStream, csid: Int, messageType: Int, streamId: Int, timestamp: Long, payload: ByteArray) {
        val totalSize = payload.size
        var offset = 0
        val effectiveTs = if (timestamp >= 0xFFFFFFL) 0xFFFFFF else timestamp.toInt()
        val hasExtended = timestamp >= 0xFFFFFFL

        // First Chunk: fmt 0
        out.writeByte((0 shl 6) or (csid and 0x3F))
        out.writeByte((effectiveTs shr 16) and 0xFF)
        out.writeByte((effectiveTs shr 8) and 0xFF)
        out.writeByte(effectiveTs and 0xFF)
        out.writeByte((totalSize shr 16) and 0xFF)
        out.writeByte((totalSize shr 8) and 0xFF)
        out.writeByte(totalSize and 0xFF)
        out.writeByte(messageType and 0xFF)
        // Stream ID (4 bytes, Little-Endian)
        out.writeByte(streamId and 0xFF)
        out.writeByte((streamId shr 8) and 0xFF)
        out.writeByte((streamId shr 16) and 0xFF)
        out.writeByte((streamId shr 24) and 0xFF)

        if (hasExtended) {
            out.writeInt(timestamp.toInt())
        }

        val firstChunkLen = Math.min(CHUNK_SIZE, totalSize)
        out.write(payload, 0, firstChunkLen)
        offset += firstChunkLen

        // Subsequent chunks: fmt 3
        while (offset < totalSize) {
            out.writeByte((3 shl 6) or (csid and 0x3F))
            if (hasExtended) {
                out.writeInt(timestamp.toInt())
            }
            val chunkLen = Math.min(CHUNK_SIZE, totalSize - offset)
            out.write(payload, offset, chunkLen)
            offset += chunkLen
        }
    }

    // region AMF0 Helpers

    private fun writeAmfString(out: ByteArrayOutputStream, str: String) {
        val bytes = str.toByteArray(Charsets.UTF_8)
        out.write(0x02) // String marker
        out.write((bytes.size shr 8) and 0xFF)
        out.write(bytes.size and 0xFF)
        out.write(bytes)
    }

    private fun writeAmfNumber(out: ByteArrayOutputStream, num: Double) {
        out.write(0x00) // Number marker
        val bits = java.lang.Double.doubleToRawLongBits(num)
        for (i in 7 downTo 0) {
            out.write(((bits shr (i * 8)) and 0xFF).toInt())
        }
    }

    private fun writeAmfBoolean(out: ByteArrayOutputStream, b: Boolean) {
        out.write(0x01) // Boolean marker
        out.write(if (b) 1 else 0)
    }

    private fun writeAmfNull(out: ByteArrayOutputStream) {
        out.write(0x05) // Null marker
    }

    private fun writeAmfObject(out: ByteArrayOutputStream, map: Map<String, Any?>) {
        out.write(0x03) // Object marker
        for ((key, value) in map) {
            writeAmfKey(out, key)
            writeAmfValue(out, value)
        }
        // ObjectEnd (0x00 0x00 0x09)
        out.write(0x00)
        out.write(0x00)
        out.write(0x09)
    }

    private fun writeAmfEcmaArray(out: ByteArrayOutputStream, map: Map<String, Any?>) {
        out.write(0x08) // ECMA Array marker
        val count = map.size
        out.write((count shr 24) and 0xFF)
        out.write((count shr 16) and 0xFF)
        out.write((count shr 8) and 0xFF)
        out.write(count and 0xFF)
        for ((key, value) in map) {
            writeAmfKey(out, key)
            writeAmfValue(out, value)
        }
        // ObjectEnd
        out.write(0x00)
        out.write(0x00)
        out.write(0x09)
    }

    private fun writeAmfKey(out: ByteArrayOutputStream, key: String) {
        val bytes = key.toByteArray(Charsets.UTF_8)
        out.write((bytes.size shr 8) and 0xFF)
        out.write(bytes.size and 0xFF)
        out.write(bytes)
    }

    private fun writeAmfValue(out: ByteArrayOutputStream, value: Any?) {
        when (value) {
            is String -> writeAmfString(out, value)
            is Number -> writeAmfNumber(out, value.toDouble())
            is Boolean -> writeAmfBoolean(out, value)
            null -> writeAmfNull(out)
            is Map<*, *> -> {
                @Suppress("UNCHECKED_CAST")
                writeAmfObject(out, value as Map<String, Any?>)
            }
        }
    }

    // endregion

    private fun closeConnection() {
        isStreaming.set(false)
        val raw = rawSocket
        val s = socket
        val o = outputStream
        val i = inputStream
        socket = null
        rawSocket = null
        outputStream = null
        inputStream = null
        // The socket goes first so a write stuck on a dead network fails at once instead of blocking the flush in close();
        // the TCP one before the TLS one, whose goodbye message would otherwise wait on that same dead network
        runCatching { raw?.close() }
        runCatching { s?.close() }
        runCatching { o?.close() }
        runCatching { i?.close() }
    }

    /**
     * Stops streaming. A live connection first gets its queued frames and an unpublish, so the platform ends the
     * broadcast now instead of waiting out a timeout; that is bounded so stopping a recording never hangs on it.
     */
    fun disconnect() {
        closed = true
        val exec = executor
        executor = null
        if (exec != null) {
            if (isStreaming.get()) {
                exec.execute { outputStream?.let { runCatching { sendUnpublish(it) } } }
                exec.shutdown()
                try {
                    if (!exec.awaitTermination(UNPUBLISH_WAIT_MS, TimeUnit.MILLISECONDS)) exec.shutdownNow()
                } catch (e: InterruptedException) {
                    exec.shutdownNow()
                    Thread.currentThread().interrupt()
                }
            } else {
                exec.shutdownNow()
            }
        }
        closeConnection()
        pendingBytes.set(0)
        Log.i(TAG, "RTMP streamer closed")
    }
}
