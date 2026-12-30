package com.example.ridernav.recording

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.GnssStatus
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import org.json.JSONObject

/**
 * Extra ride data for learning: GPS satellite status,
 * steps (walking or pushing the moped), screen on/off, battery and network. Runs only while a leg
 * is being recorded, and writes summaries rather than every sensor event, so it stays light.
 */
class RideSensors(private val context: Context, private val write: (kind: String, fields: JSONObject) -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private val locations = context.getSystemService(LocationManager::class.java)
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var running = false

    private var satellites: GnssStatus? = null
    private var steps = 0
    private var lastNetwork = ""

    private val gnss = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            satellites = status
        }
    }

    private val stepListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            steps += event.values.firstOrNull()?.toInt()?.coerceAtLeast(1) ?: 1
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            write("event", JSONObject().put("name", "screen")
                .put("state", if (intent.action == Intent.ACTION_SCREEN_ON) "on" else "off"))
        }
    }

    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = noteNetwork()
        override fun onLost(network: Network) = noteNetwork()
    }

    /** Every 5 s: satellites and steps since the last tick. Every 5 min: battery. */
    private val tick = object : Runnable {
        var count = 0
        override fun run() {
            if (!running) return
            satellites?.let { status ->
                val used = (0 until status.satelliteCount).filter { status.usedInFix(it) }
                write("gnss", JSONObject()
                    .put("inView", status.satelliteCount)
                    .put("used", used.size)
                    .put("cn0Used", if (used.isEmpty()) null else used.map { status.getCn0DbHz(it).toDouble() }.average())
                    .put("systems", used.map { status.getConstellationType(it) }.distinct().size)
                    .apply {
                        if (Build.VERSION.SDK_INT >= 30) put("dualBand", used.any { status.hasCarrierFrequencyHz(it) &&
                            status.getCarrierFrequencyHz(it) < 1.3e9f })
                    })
            }
            if (steps > 0) {
                write("steps", JSONObject().put("count", steps).put("seconds", 5))
                steps = 0
            }
            if (count % 60 == 0) noteBattery()
            count++
            handler.postDelayed(this, 5_000)
        }
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        running = true
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            runCatching { locations?.registerGnssStatusCallback(gnss, handler) }
        }
        val stepsAllowed = Build.VERSION.SDK_INT < 29 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
        if (stepsAllowed) sensors?.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)?.let {
            runCatching { sensors.registerListener(stepListener, it, SensorManager.SENSOR_DELAY_NORMAL, handler) }
        }
        runCatching {
            ContextCompat.registerReceiver(context, screen, IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        runCatching { connectivity?.registerDefaultNetworkCallback(network, handler) }
        lastNetwork = ""
        noteNetwork()
        tick.count = 0
        handler.post(tick)
    }

    fun stop() {
        if (!running) return
        running = false
        handler.removeCallbacks(tick)
        noteBattery()
        runCatching { locations?.unregisterGnssStatusCallback(gnss) }
        runCatching { sensors?.unregisterListener(stepListener) }
        runCatching { context.unregisterReceiver(screen) }
        runCatching { connectivity?.unregisterNetworkCallback(network) }
        satellites = null
        steps = 0
    }

    private fun noteBattery() {
        val status = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull() ?: return
        val level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = status.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val plugged = status.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        write("battery", JSONObject().put("percent", level * 100 / scale).put("charging", plugged)
            .put("tempC", status.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0))
    }

    private fun noteNetwork() {
        val caps = runCatching { connectivity?.getNetworkCapabilities(connectivity.activeNetwork) }.getOrNull()
        val kind = when {
            caps == null -> "none"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"
            else -> "other"
        }
        val online = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val state = "$kind/$online"
        if (state == lastNetwork) return
        lastNetwork = state
        write("event", JSONObject().put("name", "network").put("type", kind).put("online", online))
    }
}
