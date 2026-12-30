package com.example.ridernav.recording

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import androidx.core.content.FileProvider
import com.example.ridernav.navigation.RouteGeometry
import com.mapbox.geojson.Point
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject

/**
 * The ride log: one JSON Lines file per day in [dir], every line
 * {"t": epoch millis, "k": kind, "leg": leg id, ...}. Raw data only; all analysis runs on the PC.
 * Writes happen on one background thread and reach the disk every few seconds, so a crash loses
 * at most those seconds (and at worst leaves one cut-off last line, which readers skip).
 */
class RideLog(private val dir: File, private val header: () -> JSONObject = { JSONObject() },
              private val clock: () -> Long = System::currentTimeMillis, private val prefix: String = "rides") {
    private val writer = Executors.newSingleThreadScheduledExecutor { Thread(it, "ride-log").apply { isDaemon = true } }
    private var out: BufferedWriter? = null
    private var outDay = ""
    @Volatile var legId: String? = null
        private set
    private var legSerial = 0

    init {
        dir.mkdirs()
        writer.scheduleWithFixedDelay({ runCatching { out?.flush() } }, FLUSH_SECONDS, FLUSH_SECONDS, TimeUnit.SECONDS)
    }

    /** Starts a leg; a leg still open is ended first as "replaced" (a new address came in). */
    fun startLeg(fields: JSONObject): String {
        if (legId != null) endLeg("replaced")
        val now = clock()
        val id = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(now)) + "-" + (++legSerial)
        legId = id
        write("leg_start", fields)
        return id
    }

    fun endLeg(reason: String, fields: JSONObject = JSONObject()) {
        if (legId == null) return
        write("leg_end", fields.put("reason", reason))
        legId = null
        flush()
    }

    /** Adds one line of [kind]; only while a leg is open unless [always]. */
    fun write(kind: String, fields: JSONObject = JSONObject(), always: Boolean = false) {
        val leg = legId
        if (leg == null && !always) return
        val now = clock()
        val line = fields.put("t", now).put("k", kind).apply { if (leg != null) put("leg", leg) }.toString()
        writer.execute {
            runCatching {
                val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
                if (day != outDay || out == null) {
                    out?.close()
                    val file = File(dir, "$prefix-$day.jsonl")
                    out = FileOutputStream(file, true).bufferedWriter(Charsets.UTF_8)
                    outDay = day
                    // Each new file (and each app start) says which app and schema wrote what follows.
                    out!!.write(header().put("t", now).put("k", "session").put("schema", SCHEMA).toString())
                    out!!.newLine()
                }
                out!!.write(line)
                out!!.newLine()
            }
        }
    }

    fun flush() {
        writer.execute { runCatching { out?.flush() } }
    }

    /** Writes everything still queued and closes the file; waits at most two seconds. */
    fun close() {
        writer.execute { runCatching { out?.flush(); out?.close() }; out = null }
        writer.shutdown()
        runCatching { writer.awaitTermination(2, TimeUnit.SECONDS) }
    }

    companion object {
        const val SCHEMA = 1
        private const val FLUSH_SECONDS = 3L

        /** Every readable line of a log file (plain or .gz); a cut-off or broken line is skipped. */
        fun read(file: File): List<JSONObject> = lines(file).mapNotNull { line ->
            if (line.isBlank()) null else runCatching { JSONObject(line) }.getOrNull()
        }

        fun lines(file: File): List<String> =
            if (file.name.endsWith(".gz")) gzLines(file) else file.readLines(Charsets.UTF_8)

        private fun gzLines(file: File): List<String> =
            GZIPInputStream(file.inputStream()).bufferedReader(Charsets.UTF_8).use { it.readLines() }

        /**
         * Gzips every day file (ride data and app log) except [today]'s: about 22 MB a
         * day of ride data becomes 2-3 MB.
         * The original is only deleted once the packed copy reads back with the same lines.
         */
        fun compressFinishedDays(dir: File, today: String): Int {
            var packed = 0
            dir.listFiles { f -> f.name.endsWith(".jsonl") && !f.name.endsWith("-$today.jsonl") }
                .orEmpty().forEach { plain ->
                    val tmp = File(dir, plain.name + ".gz.tmp")
                    val gz = File(dir, plain.name + ".gz")
                    runCatching {
                        GZIPOutputStream(tmp.outputStream()).use { out -> plain.inputStream().use { it.copyTo(out) } }
                        if (gzLines(tmp) == plain.readLines(Charsets.UTF_8) && (!gz.exists() || gz.delete()) && tmp.renameTo(gz)) {
                            plain.delete()
                            packed++
                        }
                    }
                    tmp.delete()
                }
            return packed
        }
    }
}

/**
 * RiderNav's own arrival rule, since Mapbox only arrives at the very end of the route line:
 * within [nearMeters] of the door (or the route's end point), or within [slowMeters] and
 * stopped or walking for [slowMillis]. Only after having been at least [awayMeters] away, so a
 * leg that starts at the door doesn't arrive at once.
 */
class ArrivalDetector(private val targets: List<Point>, private val nearMeters: Double = 15.0,
                      private val slowMeters: Double = 40.0, private val slowMillis: Long = 15_000,
                      private val awayMeters: Double = 60.0, private val walkSpeed: Double = 2.0) {
    private var wasAway = false
    private var slowSince: Long? = null

    /** Feeds one position; true once arrived. */
    fun update(here: Point, speedMps: Double?, timeMillis: Long): Boolean {
        if (targets.isEmpty()) return false
        val distance = targets.minOf { RouteGeometry.distanceMeters(here, it) }
        if (distance > awayMeters) wasAway = true
        if (!wasAway) return false
        if (distance <= nearMeters) return true
        if (distance <= slowMeters && (speedMps ?: 0.0) < walkSpeed) {
            val since = slowSince ?: timeMillis.also { slowSince = it }
            return timeMillis - since >= slowMillis
        }
        slowSince = null
        return false
    }
}

/** The phone's own GPS, once a second, unsnapped: the main signal for learning. */
class GpsTap(context: Context, private val onFix: (Location) -> Unit) {
    private val manager = context.getSystemService(LocationManager::class.java)
    private val listener = LocationListener { onFix(it) }
    private var running = false

    @SuppressLint("MissingPermission")
    fun start() {
        if (running || manager == null) return
        running = runCatching {
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
        }.isSuccess
    }

    fun stop() {
        if (!running) return
        runCatching { manager?.removeUpdates(listener) }
        running = false
    }
}

/**
 * Recording during rides, plus export: [RideLog] with the Android parts around it.
 * [full] (Lab) records everything; otherwise (the stable app) it keeps a small trip log, enough to
 * see what went wrong on a trip: trips, routes without voice and banner text, the matched position
 * every 2 s, reroutes and turn instructions. No raw GPS, sensors or map tiles. Kept until deleted.
 */
class RideRecorder(private val context: Context, private val full: Boolean = true) {
    private var lastMatchAt = 0L
    val dir: File = File(context.getExternalFilesDir(null) ?: context.filesDir, "rides")
    private val tilesDir = File(dir, "tiles")
    private val log by lazy { RideLog(dir, header = ::header) }
    private val gps = GpsTap(context) { fix -> log.write("gps", fix.toJson()) }
    private val sensors = RideSensors(context) { kind, fields -> log.write(kind, fields) }
    private val archivedTiles = HashSet<String>()

    val legOpen: Boolean get() = log.legId != null

    init {
        // Finished days are packed in the background; today's file keeps being written plainly.
        Thread {
            RideLog.compressFinishedDays(dir, SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()))
        }.apply { isDaemon = true; name = "ride-pack" }.start()
    }

    private fun header(): JSONObject = JSONObject()
        .put("app", runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "?")
        .put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
        .put("android", Build.VERSION.SDK_INT)
        .put("edition", if (full) "lab" else "stable")

    fun startLeg(fields: JSONObject, listenToGps: Boolean) {
        log.startLeg(fields)
        if (!full) return
        if (listenToGps) gps.start() else gps.stop()
        sensors.start()
    }

    fun endLeg(reason: String, fields: JSONObject = JSONObject()) {
        if (!legOpen) return
        sensors.stop()
        log.endLeg(reason, fields)
        gps.stop()
    }

    fun write(kind: String, fields: JSONObject = JSONObject(), always: Boolean = false) {
        if (!full) {
            if (kind == "match") {
                val now = System.currentTimeMillis()
                if (now - lastMatchAt < 2_000) return
                lastMatchAt = now
            }
            if (kind == "routes") fields.optJSONArray("new")?.let { routes ->
                for (i in 0 until routes.length()) routes.optJSONObject(i)?.let(::trimRoute)
            }
        }
        log.write(kind, fields, always)
    }

    /** The trip log keeps the route line, distances and turns, not the voice and banner text. */
    private fun trimRoute(route: JSONObject) {
        route.optJSONArray("legs")?.let { legs ->
            for (l in 0 until legs.length()) legs.optJSONObject(l)?.optJSONArray("steps")?.let { steps ->
                for (st in 0 until steps.length()) steps.optJSONObject(st)?.apply {
                    remove("voiceInstructions")
                    remove("bannerInstructions")
                    remove("intersections")
                }
            }
            for (l in 0 until legs.length()) legs.optJSONObject(l)?.remove("annotation")
        }
    }

    fun event(name: String, fields: JSONObject = JSONObject()) = write("event", fields.put("name", name))

    /** Keeps a dated copy of each map tile used for the cycle-track check, for reproducible training. */
    fun archiveTile(name: String, source: File) {
        if (!full) return
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val key = "$day/$name"
        synchronized(archivedTiles) { if (!archivedTiles.add(key)) return }
        runCatching {
            val file = File(tilesDir, "$day/$name.pbf")
            if (!file.exists() && source.exists()) source.copyTo(file)
        }
    }

    /** "N legs · X MB" for the controls sheet. */
    fun summary(): String {
        val logs = dir.listFiles { f -> f.name.startsWith("rides-") &&
            (f.name.endsWith(".jsonl") || f.name.endsWith(".jsonl.gz")) }.orEmpty()
        val bytes = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val legs = logs.sumOf { file -> runCatching { RideLog.lines(file).count { "\"k\":\"leg_start\"" in it } }.getOrDefault(0) }
        return "$legs legs · ${"%.1f".format(Locale.UK, bytes / 1_000_000.0)} MB"
    }

    /** Zips all ride data and returns a share intent for it. */
    fun exportIntent(): Intent {
        log.flush()
        Thread.sleep(200)
        val outDir = File(context.cacheDir, "export").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val zip = File(outDir, "ridernav-rides-" + SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(Date()) + ".zip")
        ZipOutputStream(zip.outputStream().buffered()).use { out ->
            dir.walkTopDown().filter { it.isFile }.forEach { file ->
                out.putNextEntry(ZipEntry(file.relativeTo(dir).invariantSeparatorsPath))
                file.inputStream().use { it.copyTo(out) }
                out.closeEntry()
            }
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", zip)
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun close() {
        gps.stop()
        sensors.stop()
        log.close()
    }
}

fun Location.toJson(): JSONObject = JSONObject()
    .put("lat", latitude)
    .put("lon", longitude)
    .put("fix", time)
    .put("provider", provider)
    .apply {
        if (hasAccuracy()) put("acc", accuracy.toDouble())
        if (hasSpeed()) put("speed", speed.toDouble())
        if (hasBearing()) put("bearing", bearing.toDouble())
        if (hasAltitude()) put("alt", altitude)
        if (hasSpeedAccuracy()) put("speedAcc", speedAccuracyMetersPerSecond.toDouble())
        if (hasBearingAccuracy()) put("bearingAcc", bearingAccuracyDegrees.toDouble())
        if (hasVerticalAccuracy()) put("altAcc", verticalAccuracyMeters.toDouble())
        extras?.getInt("satellites", -1)?.takeIf { it >= 0 }?.let { put("sats", it) }
        if (Build.VERSION.SDK_INT >= 31 && isMock) put("mock", true)
    }

fun Point.json(): JSONObject = JSONObject().put("lat", latitude()).put("lon", longitude())
