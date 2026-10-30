package com.osmanit.screenrecorder.calls.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Log
import com.osmanit.screenrecorder.calls.CallOutputFile
import com.osmanit.screenrecorder.calls.CallRecordingBackend
import com.osmanit.screenrecorder.calls.ICallRecorderUserService
import rikka.shizuku.Shizuku
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * App-process side of the no-root path. The actual MediaRecorder lives across a Shizuku UserService binder
 * call in [CallRecorderUserService], which runs as the shell UID - this class just drives it and, once
 * stopped, moves the shell-writable temp file it produced into the real MediaStore entry, reusing
 * [CallOutputFile]'s pending-entry machinery exactly as the priv-app path does.
 */
class ShizukuCallRecordingEngine(private val context: Context) : CallRecordingBackend {

    private var service: ICallRecorderUserService? = null
    private var connection: ServiceConnection? = null
    private var tempFile: File? = null

    // Held between start() and stop(); a single engine instance only ever records one call at a time.
    private var pendingOutput: CallOutputFile? = null

    override fun start(output: CallOutputFile): Boolean {
        val bound = bindBlocking() ?: return false
        val temp = File(context.getExternalFilesDir(null), "${TEMP_DIR}/${System.nanoTime()}.m4a")
        temp.parentFile?.mkdirs()
        val started = try {
            bound.startRecording(temp.absolutePath)
        } catch (e: Exception) {
            Log.w(TAG, "UserService rejected startRecording", e)
            false
        }
        if (!started) {
            unbind()
            return false
        }
        tempFile = temp
        pendingOutput = output
        return true
    }

    override fun stop(): Boolean {
        val bound = service
        val temp = tempFile
        tempFile = null
        val output = pendingOutput
        pendingOutput = null
        if (bound == null || temp == null) {
            // The shell-side process died mid-call (Shizuku stopped); its unfinished file can't be played
            unbind()
            temp?.delete()
            return false
        }
        val stopped = try {
            bound.stopRecording()
        } catch (e: Exception) {
            Log.w(TAG, "UserService stopRecording call failed", e)
            false
        }
        unbind()
        val kept = stopped && output != null && copyIntoOutput(temp, output)
        temp.delete()
        return kept
    }

    private fun copyIntoOutput(source: File, output: CallOutputFile): Boolean = try {
        // An empty file means the recorder never got audio; publishing it would only leave a broken entry behind
        if (source.length() == 0L) {
            false
        } else {
            FileInputStream(source).use { input ->
                output.outputStream().use { fileOut -> input.copyTo(fileOut) }
            }
            true
        }
    } catch (e: Exception) {
        Log.e(TAG, "Copying Shizuku recording into MediaStore failed", e)
        false
    }

    /** Binds synchronously (short timeout) since CallRecorderService already runs this off the main thread. */
    private fun bindBlocking(): ICallRecorderUserService? {
        if (ShizukuAvailability.state() != ShizukuState.READY) return null
        val latch = CountDownLatch(1)
        var bound: ICallRecorderUserService? = null
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                bound = ICallRecorderUserService.Stub.asInterface(binder)
                latch.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName) {
                service = null
            }
        }
        val args = Shizuku.UserServiceArgs(ComponentName(context.packageName, CallRecorderUserService::class.java.name))
            .daemon(false)
            .processNameSuffix("callrecorder")
            .debuggable(false)
            .version(1)
        try {
            Shizuku.bindUserService(args, conn)
        } catch (e: Exception) {
            Log.w(TAG, "bindUserService failed", e)
            return null
        }
        val connected = latch.await(BIND_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        connection = conn
        service = bound
        if (!connected || bound == null) {
            // Without this the half-open binding would stay registered with Shizuku for the rest of the process
            unbind()
            return null
        }
        return bound
    }

    private fun unbind() {
        val conn = connection ?: return
        connection = null
        service = null
        try {
            Shizuku.unbindUserService(
                Shizuku.UserServiceArgs(ComponentName(context.packageName, CallRecorderUserService::class.java.name)),
                conn,
                true,
            )
        } catch (e: Exception) {
            Log.w(TAG, "unbindUserService failed", e)
        }
    }

    private companion object {
        const val TAG = "ShizukuCallEngine"
        const val TEMP_DIR = "shizuku_temp"
        const val BIND_TIMEOUT_MS = 5_000L
    }
}
