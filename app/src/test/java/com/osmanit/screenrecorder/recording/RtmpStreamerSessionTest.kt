package com.osmanit.screenrecorder.recording

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Drives the real streamer against a small in-process RTMP server over loopback. */
class RtmpStreamerSessionTest {

    private class FakeRtmpServer(
        private val refusePublish: Boolean = false,
        private val dropFirstConnection: Boolean = false,
        /** After accepting the first publish, stop reading, as a server behind a dead network would. */
        private val stallFirstConnection: Boolean = false,
    ) {
        private val server = ServerSocket().apply {
            // A small window makes the client's writes block quickly once nothing is read
            receiveBufferSize = 8 * 1024
            bind(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 5)
        }
        val port: Int get() = server.localPort
        val received = LinkedBlockingQueue<RtmpMessage>()
        val commands = LinkedBlockingQueue<String>()
        val connections = AtomicInteger(0)

        init {
            Thread {
                try {
                    while (true) {
                        val socket = server.accept()
                        val number = connections.incrementAndGet()
                        val first = number == 1
                        Thread { serve(socket, drop = dropFirstConnection && first, stall = stallFirstConnection && first) }
                            .apply { isDaemon = true }.start()
                    }
                } catch (_: IOException) {
                    // closed by the test
                }
            }.apply { isDaemon = true }.start()
        }

        fun close() = server.close()

        private fun serve(socket: Socket, drop: Boolean, stall: Boolean) {
            try {
                socket.use {
                    val input = DataInputStream(socket.getInputStream())
                    val out = DataOutputStream(socket.getOutputStream())
                    input.readFully(ByteArray(1 + 1536)) // C0 and C1
                    val s1 = ByteArray(1536)
                    out.write(3)
                    out.write(s1)
                    out.write(s1) // S2
                    out.flush()
                    input.readFully(ByteArray(1536)) // C2
                    val reader = RtmpMessageReader(input)
                    while (true) {
                        val message = reader.read()
                        if (message.type != RtmpMessage.TYPE_COMMAND_AMF0) {
                            received.add(message)
                            continue
                        }
                        val name = Amf0.readAll(message.payload).firstOrNull() as? String ?: continue
                        commands.add(name)
                        when (name) {
                            "connect" -> send(out, 0, ByteArrayOutputStream().apply { str("_result"); num(1.0); nul(); nul() }.toByteArray())
                            "createStream" -> send(out, 0, ByteArrayOutputStream().apply { str("_result"); num(4.0); nul(); num(1.0) }.toByteArray())
                            "publish" -> {
                                send(out, 1, status(if (refusePublish) "error" else "status", if (refusePublish) "NetStream.Publish.BadName" else "NetStream.Publish.Start"))
                                if (drop) return
                                if (stall) {
                                    // Hold the connection open without reading until the client gives up on it
                                    while (input.read() >= 0) Thread.sleep(60_000)
                                    return
                                }
                            }
                        }
                    }
                }
            } catch (_: IOException) {
                // the client hung up
            }
        }

        private fun status(level: String, code: String) = ByteArrayOutputStream().apply {
            str("onStatus"); num(0.0); nul()
            u8(0x03)
            key("level"); str(level)
            key("code"); str(code)
            u16(0); u8(0x09)
        }.toByteArray()

        private fun send(out: DataOutputStream, streamId: Int, payload: ByteArray) {
            val buffer = ByteArrayOutputStream()
            buffer.u8(3)
            buffer.u24(0)
            buffer.u24(payload.size)
            buffer.u8(RtmpMessage.TYPE_COMMAND_AMF0)
            buffer.u8(streamId); buffer.u8(0); buffer.u8(0); buffer.u8(0)
            buffer.write(payload)
            out.write(buffer.toByteArray())
            out.flush()
        }

        private fun ByteArrayOutputStream.u8(v: Int) = write(v and 0xFF)
        private fun ByteArrayOutputStream.u16(v: Int) { u8(v shr 8); u8(v) }
        private fun ByteArrayOutputStream.u24(v: Int) { u8(v shr 16); u8(v shr 8); u8(v) }
        private fun ByteArrayOutputStream.str(s: String) { u8(0x02); u16(s.length); write(s.toByteArray()) }
        private fun ByteArrayOutputStream.key(s: String) { u16(s.length); write(s.toByteArray()) }
        private fun ByteArrayOutputStream.nul() = u8(0x05)
        private fun ByteArrayOutputStream.num(d: Double) {
            u8(0x00)
            val bits = java.lang.Double.doubleToRawLongBits(d)
            for (shift in 56 downTo 0 step 8) u8((bits shr shift).toInt())
        }
    }

    private class Events : RtmpStreamer.Listener {
        val reconnecting = CountDownLatch(1)
        val gaveUp = CountDownLatch(1)
        override fun onReconnecting() = reconnecting.countDown()
        override fun onGaveUp(reason: String) = gaveUp.countDown()
    }

    private val keyFrame = ByteBuffer.wrap(byteArrayOf(0, 0, 0, 1, 0x65, 0x11, 0x22, 0x33))
    private val audioFrame = ByteBuffer.wrap(ByteArray(12) { 5 })

    private fun streamerFor(server: FakeRtmpServer, events: Events) =
        RtmpStreamer("rtmp://127.0.0.1:${server.port}/live", "test-key", events)

    /** Keeps sending until the server has seen a message of [type]; the stream is only live once the publish is accepted. */
    private fun awaitMessage(server: FakeRtmpServer, type: Int, send: () -> Unit = {}): RtmpMessage {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (System.nanoTime() < deadline) {
            send()
            val message = server.received.poll(50, TimeUnit.MILLISECONDS) ?: continue
            if (message.type == type) return message
        }
        fail("No message of type $type arrived")
        throw AssertionError()
    }

    @Test
    fun publishesAudioAndVideoOnOneTimeBase() {
        val server = FakeRtmpServer()
        val events = Events()
        val streamer = streamerFor(server, events)
        try {
            streamer.connect()
            // Audio starts first, at 1.000 s; the key frame comes 40 ms later and must land 40 ms after it, not at 0
            val audio = awaitMessage(server, 8) { streamer.sendAudioSample(audioFrame.duplicate(), 1_000_000) }
            streamer.sendVideoSample(keyFrame.duplicate(), true, 1_040_000)
            val video = awaitMessage(server, 9)

            assertEquals(0L, audio.timestamp)
            assertEquals(40L, video.timestamp)
            assertEquals(1, video.streamId)
            assertEquals(1, server.connections.get())
        } finally {
            streamer.disconnect()
            server.close()
        }
    }

    @Test
    fun picturePausesUntilAKeyFrameWhenStartingMidGop() {
        val server = FakeRtmpServer()
        val events = Events()
        val streamer = streamerFor(server, events)
        try {
            streamer.connect()
            awaitMessage(server, 8) { streamer.sendAudioSample(audioFrame.duplicate(), 2_000_000) }
            streamer.sendVideoSample(ByteBuffer.wrap(byteArrayOf(0, 0, 0, 1, 0x41, 1, 2)), false, 2_010_000)
            streamer.sendVideoSample(keyFrame.duplicate(), true, 2_050_000)
            val first = awaitMessage(server, 9)

            // The delta frame before the key frame was skipped, so the first video message is the key frame (tag 0x17)
            assertEquals(50L, first.timestamp)
            assertEquals(0x17, first.payload[0].toInt() and 0xFF)
        } finally {
            streamer.disconnect()
            server.close()
        }
    }

    @Test
    fun refusedPublishStopsWithoutRetrying() {
        val server = FakeRtmpServer(refusePublish = true)
        val events = Events()
        val streamer = streamerFor(server, events)
        try {
            streamer.connect()

            assertTrue("listener was not told", events.gaveUp.await(10, TimeUnit.SECONDS))
            assertEquals(1, server.connections.get())
        } finally {
            streamer.disconnect()
            server.close()
        }
    }

    @Test
    fun reconnectsAfterTheServerDropsTheConnection() {
        val server = FakeRtmpServer(dropFirstConnection = true)
        val events = Events()
        val streamer = streamerFor(server, events)
        try {
            streamer.connect()
            assertTrue("listener was not told", events.reconnecting.await(10, TimeUnit.SECONDS))

            val video = awaitMessage(server, 9) { streamer.sendVideoSample(keyFrame.duplicate(), true, 3_000_000) }

            assertEquals(0x17, video.payload[0].toInt() and 0xFF)
            assertEquals(2, server.connections.get())
            assertEquals(0L, events.gaveUp.count - 1)
        } finally {
            streamer.disconnect()
            server.close()
        }
    }

    @Test
    fun missingStreamKeyIsRefusedBeforeConnecting() {
        val server = FakeRtmpServer()
        val events = Events()
        val streamer = RtmpStreamer("rtmp://127.0.0.1:${server.port}/live", "", events)
        try {
            streamer.connect()

            assertTrue(events.gaveUp.await(5, TimeUnit.SECONDS))
            assertEquals(0, server.connections.get())
        } finally {
            streamer.disconnect()
            server.close()
        }
    }

    @Test
    fun stalledNetworkIsDetectedAndReconnected() {
        val server = FakeRtmpServer(stallFirstConnection = true)
        val events = Events()
        val streamer = RtmpStreamer("rtmp://127.0.0.1:${server.port}/live", "test-key", events, stallTimeoutMs = 500)
        val bigKeyFrame = ByteBuffer.wrap(byteArrayOf(0, 0, 0, 1, 0x65) + ByteArray(200_000) { 7 })
        try {
            streamer.connect()
            // Keep feeding frames: the first connection stops draining, so writes block until the watchdog acts
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
            var pts = 0L
            while (events.reconnecting.count > 0 && System.nanoTime() < deadline) {
                streamer.sendVideoSample(bigKeyFrame.duplicate(), true, pts)
                pts += 33_000
                Thread.sleep(20)
            }
            assertEquals("watchdog never fired", 0L, events.reconnecting.count)

            awaitMessage(server, 9) { streamer.sendVideoSample(keyFrame.duplicate(), true, pts) }
            assertEquals(2, server.connections.get())
        } finally {
            streamer.disconnect()
            server.close()
        }
    }

    @Test
    fun asksTheEncoderForAKeyFrameInsteadOfWaitingForOne() {
        val server = FakeRtmpServer()
        val events = Events()
        val requests = AtomicInteger(0)
        val streamer = RtmpStreamer("rtmp://127.0.0.1:${server.port}/live", "test-key", events, keyFrameRequester = { requests.incrementAndGet() })
        try {
            streamer.connect()
            awaitMessage(server, 8) { streamer.sendAudioSample(audioFrame.duplicate(), 1_000_000) }
            val afterConnect = requests.get()
            assertTrue("no request once published", afterConnect >= 1)

            // A delta frame while no key frame has gone out yet is dropped, and prompts another request
            streamer.sendVideoSample(ByteBuffer.wrap(byteArrayOf(0, 0, 0, 1, 0x41, 1)), false, 1_010_000)
            assertTrue(requests.get() > afterConnect)
        } finally {
            streamer.disconnect()
            server.close()
        }
    }

    @Test
    fun stoppingUnpublishesSoThePlatformEndsTheBroadcast() {
        val server = FakeRtmpServer()
        val events = Events()
        val streamer = streamerFor(server, events)
        try {
            streamer.connect()
            awaitMessage(server, 9) { streamer.sendVideoSample(keyFrame.duplicate(), true, 5_000_000) }

            streamer.disconnect()

            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            val seen = ArrayList<String>()
            while (System.nanoTime() < deadline && "deleteStream" !in seen) {
                server.commands.poll(100, TimeUnit.MILLISECONDS)?.let(seen::add)
            }
            assertTrue("commands seen: $seen", "FCUnpublish" in seen && "deleteStream" in seen)
            assertEquals(0L, events.gaveUp.count - 1)
        } finally {
            streamer.disconnect()
            server.close()
        }
    }

    @Test
    fun pauseKeepsTheStreamAliveAndTimeKeepsRunning() {
        val server = FakeRtmpServer()
        val events = Events()
        val streamer = RtmpStreamer("rtmp://127.0.0.1:${server.port}/live", "test-key", events, keepAliveIntervalMs = 100)
        try {
            streamer.connect()
            val first = awaitMessage(server, 9) { streamer.sendVideoSample(keyFrame.duplicate(), true, 10_000_000) }
            assertEquals(0L, first.timestamp)

            streamer.pause()
            Thread.sleep(650)
            streamer.resume()
            // Repeats stop with the resume; collect what arrived (a bounded wait, never "until quiet")
            val repeats = ArrayList<RtmpMessage>()
            val until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(500)
            while (System.nanoTime() < until) {
                server.received.poll(50, TimeUnit.MILLISECONDS)?.takeIf { it.type == 9 }?.let(repeats::add)
            }

            // The last picture was repeated as key frames while paused, with the stream clock still advancing
            assertTrue("only ${repeats.size} keep-alive frames", repeats.size >= 4)
            assertTrue(repeats.all { (it.payload[0].toInt() and 0xFF) == 0x17 })
            assertEquals(repeats.map { it.timestamp }.sorted(), repeats.map { it.timestamp })
            assertTrue(repeats.last().timestamp >= 400)

            // The recording's timeline left the pause out (40 ms later), but the stream must carry on past the repeats
            streamer.sendVideoSample(keyFrame.duplicate(), true, 10_040_000)
            val after = awaitMessage(server, 9)
            assertTrue("${after.timestamp} after ${repeats.last().timestamp}", after.timestamp >= repeats.last().timestamp)
            assertTrue(after.timestamp >= 640)
        } finally {
            streamer.disconnect()
            server.close()
        }
    }
}
