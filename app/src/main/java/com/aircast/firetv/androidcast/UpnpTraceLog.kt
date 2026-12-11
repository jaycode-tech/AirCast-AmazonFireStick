package com.aircast.firetv.androidcast

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal object UpnpTraceLog {
    private const val TAG = "UpnpTrace"
    private const val FILE_NAME = "upnp_trace.log"
    private const val MAX_BYTES = 200_000

    private val lock = Any()
    @Volatile
    private var logFile: File? = null

    fun init(context: Context) {
        synchronized(lock) {
            logFile = File(context.applicationContext.filesDir, FILE_NAME)
        }
    }

    fun i(component: String, message: String) {
        runCatching { Log.i(component, message) }
        append("I/$component", message)
    }

    fun w(component: String, message: String, error: Throwable? = null) {
        runCatching {
            if (error != null) Log.w(component, message, error) else Log.w(component, message)
        }
        val suffix = if (error != null) " | ex=${error.javaClass.simpleName}: ${error.message}" else ""
        append("W/$component", "$message$suffix")
    }

    private fun append(levelTag: String, message: String) {
        val target = logFile ?: return
        val ts = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
        val line = "$ts [$levelTag] $message\n"
        synchronized(lock) {
            runCatching {
                if (target.exists() && target.length() > MAX_BYTES) {
                    val bytes = target.readBytes()
                    val keepFrom = (bytes.size - MAX_BYTES / 2).coerceAtLeast(0)
                    target.writeBytes(bytes.copyOfRange(keepFrom, bytes.size))
                }
                target.appendText(line, Charsets.UTF_8)
            }.onFailure {
                runCatching { Log.w(TAG, "Failed writing trace log", it) }
            }
        }
    }
}
