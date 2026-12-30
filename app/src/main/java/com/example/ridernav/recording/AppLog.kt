package com.example.ridernav.recording

import android.content.Context
import android.os.Build
import android.os.Process
import com.example.ridernav.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import org.json.JSONObject

/**
 * The app log (fixes and improvements, not ride data): crashes, route requests and their timing,
 * GPS fixes for planning, cycle-track and Cross-here decisions, Mapbox warnings and app lifecycle.
 * One small file per day, `app-log-YYYY-MM-DD.jsonl`, next to the ride data; packed after the day
 * and kept until deleted. Written in both apps, and included in Export / Send.
 */
object AppLog {
    @Volatile private var log: RideLog? = null
    private var dir: File? = null
    private var appVersion = "?"

    fun init(context: Context) {
        if (log != null) return
        synchronized(this) {
            if (log != null) return
            val folder = File(context.getExternalFilesDir(null) ?: context.filesDir, "rides")
            dir = folder
            appVersion = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
                .getOrNull() ?: "?"
            log = RideLog(folder, header = {
                JSONObject().put("app", appVersion).put("edition", if (BuildConfig.RECORD_RIDES) "lab" else "stable")
                    .put("debug", BuildConfig.DEBUG).put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
                    .put("android", Build.VERSION.SDK_INT)
            }, prefix = "app-log")
            installCrashHandler()
        }
    }

    /** One event, e.g. AppLog.event("route", JSONObject().put("ms", 820)). Does nothing before [init]. */
    fun event(name: String, fields: JSONObject = JSONObject()) {
        log?.write(name, fields, always = true)
    }

    /** An error, with the app's own recent warnings and errors from the system log (incl. Mapbox's). */
    fun error(name: String, fields: JSONObject = JSONObject(), withSystemLog: Boolean = true) {
        if (withSystemLog) fields.put("systemLog", recentSystemLog(80))
        event(name, fields.put("level", "error"))
    }

    fun flush() = log?.flush()

    /** This app's own warnings and errors from logcat (an app may read its own lines). */
    fun recentSystemLog(lines: Int): String = runCatching {
        val proc = ProcessBuilder("logcat", "-d", "-t", lines.toString(), "--pid=${Process.myPid()}", "*:W")
            .redirectErrorStream(true).start()
        val text = proc.inputStream.bufferedReader().use { it.readText() }
        proc.waitFor(2, TimeUnit.SECONDS)
        text.takeLast(12_000)
    }.getOrDefault("")

    /**
     * Crashes are written straight to the file (the normal writer may not get the chance), with the
     * stack trace and recent system log, then the app crashes as it would have.
     */
    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val now = System.currentTimeMillis()
                val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
                val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
                val line = JSONObject().put("t", now).put("k", "crash").put("level", "error")
                    .put("thread", thread.name).put("error", error.toString()).put("stack", trace.take(20_000))
                    .put("app", appVersion).put("systemLog", recentSystemLog(150))
                dir?.let { folder ->
                    FileOutputStream(File(folder, "app-log-$day.jsonl"), true).bufferedWriter().use {
                        it.write(line.toString()); it.newLine()
                    }
                }
            }
            previous?.uncaughtException(thread, error)
        }
    }
}
