package com.example.ridernav

import android.Manifest
import android.app.PictureInPictureParams
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import com.example.ridernav.map.RiderMap
import com.example.ridernav.recording.AppLog
import com.example.ridernav.recording.json
import com.example.ridernav.search.AddressField
import com.example.ridernav.search.ExternalDestination
import com.example.ridernav.search.ExternalDestinationParser
import com.example.ridernav.search.RiderAddress
import com.example.ridernav.ui.RiderActions
import com.example.ridernav.ui.RiderScreen
import java.util.Locale
import kotlinx.coroutines.launch

const val ACTION_PASTE_AND_GO = "com.example.ridernav.PASTE_AND_GO"

class MainActivity : ComponentActivity(), RiderActions {
    private lateinit var model: RiderViewModel
    private lateinit var map: RiderMap
    /** True while RiderNav runs as a small floating window over other apps. */
    private var floating by mutableStateOf(false)
    private var waitingToStart = false
    private var notificationAsked = false
    private var dictationField: AddressField? = null
    private var pasteWhenFocused = false

    private val locationPermission = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        map.enableMapLocation()
        if (waitingToStart) {
            waitingToStart = false
            requestStart()
        } else askForNotificationsOnce()
    }

    private var startAfterNotificationPrompt = false
    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        if (startAfterNotificationPrompt) {
            startAfterNotificationPrompt = false
            model.start()
        } else askForStepsOnce()
    }

    private val stepsPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    /** Lab only, asked once ever: the step detector tells walking from riding in the ride data. */
    private fun askForStepsOnce() {
        val prefs = getSharedPreferences("rider", MODE_PRIVATE)
        if (!BuildConfig.RECORD_RIDES || Build.VERSION.SDK_INT < 29 || prefs.getBoolean("stepsAsked", false) ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED) return
        prefs.edit().putBoolean("stepsAsked", true).apply()
        stepsPermission.launch(Manifest.permission.ACTIVITY_RECOGNITION)
    }

    private val speechInput = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val field = dictationField
        dictationField = null
        if (result.resultCode == RESULT_OK && field != null) {
            val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!text.isNullOrBlank()) {
                if (field == AddressField.FROM) model.editFrom(text) else model.editTo(text)
                model.search(field)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLog.init(applicationContext)
        AppLog.event("app_start", org.json.JSONObject().put("restored", savedInstanceState != null))
        model = ViewModelProvider(
            this, ViewModelProvider.AndroidViewModelFactory.getInstance(application)
        )[RiderViewModel::class.java]
        dictationField = savedInstanceState?.getString("dictationField")?.let { name ->
            AddressField.entries.firstOrNull { it.name == name }
        }
        notificationAsked = savedInstanceState?.getBoolean("notificationAsked") ?: false
        waitingToStart = savedInstanceState?.getBoolean("waitingToStart") ?: false
        map = RiderMap(this, model)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (model.searchField != null) model.dismissSearch()
                else if (model.active) {
                    if (!enterFloatingWindow()) moveTaskToBack(true)
                }
                else finish()
            }
        })
        setContent { MaterialTheme { RiderScreen(model, map, this, floating) } }
        if (!model.hasLocationPermission()) {
            locationPermission.launch(arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION
            ))
        }
        else askForNotificationsOnce()
        if (savedInstanceState == null) handleIncoming(intent)
    }

    /** Leaving the app mid-ride (Home, recent apps) shrinks it into the floating window. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 12+ enters automatically through setAutoEnterEnabled.
        if (Build.VERSION.SDK_INT < 31) enterFloatingWindow()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        floating = isInPictureInPictureMode
        map.floating = isInPictureInPictureMode
        model.noteAppState(if (isInPictureInPictureMode) "pip_on" else "pip_off")
        if (isInPictureInPictureMode && model.active) model.recenter()
    }

    private fun floatingWindowSupported() =
        packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private fun floatingWindowParams(): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder().setAspectRatio(Rational(3, 4))
        if (Build.VERSION.SDK_INT >= 31) builder.setAutoEnterEnabled(model.active).setSeamlessResizeEnabled(true)
        return builder.build()
    }

    /** The screen stays on during a ride, and leaving the app shrinks it into the floating window. */
    override fun rideStateChanged() {
        if (model.active) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (floatingWindowSupported()) runCatching { setPictureInPictureParams(floatingWindowParams()) }
    }

    private fun enterFloatingWindow(): Boolean {
        if (!model.active || !floatingWindowSupported() || isInPictureInPictureMode) return false
        return runCatching { enterPictureInPictureMode(floatingWindowParams()) }.getOrDefault(false)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && pasteWhenFocused) pasteAndGo()
    }

    /** Paste & go: routes to the copied address or map link and starts navigating when the route is ready. */
    private fun pasteAndGo() {
        pasteWhenFocused = false
        val text = getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
        if (text.isNullOrBlank()) toast("Copy an address first, then tap Paste & go.")
        else model.openExternal(text, startWhenReady = true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncoming(intent)
    }

    /** An address opened or shared from another app: "Open in maps", a map link or plain text. */
    private fun handleIncoming(intent: Intent?) {
        val debuggable = applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
        if (debuggable && intent?.action == "com.example.ridernav.DEBUG_PATH_CLOSED") {
            model.reportPathClosed()
            return
        }
        if (debuggable && intent?.action == "com.example.ridernav.DEBUG_OVERVIEW") {
            model.overview()
            return
        }
        if (debuggable && intent?.action == "com.example.ridernav.DEBUG_OFFLINE_DOWNLOAD") {
            model.downloadOfflineMap()
            return
        }
        // Debug builds only: a deliberate crash, to check the app log catches it.
        if (debuggable && intent?.action == "com.example.ridernav.DEBUG_CRASH") {
            throw IllegalStateException("Test crash from the PC (DEBUG_CRASH)")
        }
        if (debuggable && intent?.action == "com.example.ridernav.DEBUG_REOPEN_ALL") {
            model.clearClosedPaths()
            return
        }
        if (intent?.action == ACTION_PASTE_AND_GO) {
            // Android only lets the app read the clipboard once its window has focus.
            pasteWhenFocused = true
            if (hasWindowFocus()) pasteAndGo()
            return
        }
        val shared = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT) ?: intent.getStringExtra(Intent.EXTRA_SUBJECT)
            else -> null
        }
        if (shared.isNullOrBlank()) return
        if (debuggable && intent?.getBooleanExtra("ridernav.practice", false) == true) model.practiceTo(shared)
        else model.openExternal(shared)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Level 20 only means the screen was hidden; anything else is real memory pressure.
        if (level != TRIM_MEMORY_UI_HIDDEN) AppLog.event("low_memory", org.json.JSONObject().put("level", level))
    }

    override fun onStart() {
        super.onStart()
        model.noteAppState("foreground")
        map.onStart()
    }

    override fun onStop() {
        model.noteAppState("background")
        AppLog.flush()
        map.onStop()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("dictationField", dictationField?.name)
        outState.putBoolean("notificationAsked", notificationAsked)
        outState.putBoolean("waitingToStart", waitingToStart)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        map.onDestroy()
        super.onDestroy()
    }

    override fun requestStart() {
        if (!model.canStart) return
        if (!model.hasLocationPermission()) {
            waitingToStart = true
            locationPermission.launch(arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION
            ))
            return
        }
        if (Build.VERSION.SDK_INT >= 33 && !notificationAsked &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationAsked = true
            startAfterNotificationPrompt = true
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else model.start()
    }

    /** Rides start automatically now, so the guidance notification permission is asked up front. */
    private fun askForNotificationsOnce() {
        if (Build.VERSION.SDK_INT >= 33 && !notificationAsked &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationAsked = true
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else askForStepsOnce()
    }

    override fun copyAddress(address: RiderAddress) {
        getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("Address", address.fullAddress))
        // Android 13+ shows its own "Copied" confirmation.
        if (Build.VERSION.SDK_INT < 33) toast("Address copied")
    }

    override fun dictate(field: AddressField) {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Say the street, house number and city")
        if (intent.resolveActivity(packageManager) == null) {
            android.widget.Toast.makeText(this, "Voice input is unavailable. Use your keyboard microphone or type the address.", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        dictationField = field
        speechInput.launch(intent)
    }

    /** Uses copied text: a map link or coordinates go straight to routing, an address is searched. */
    override fun pasteDestination(closeEditor: () -> Unit) {
        val clipboard = getSystemService(ClipboardManager::class.java)
        val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
            ?.coerceToText(this)?.toString()?.trim()
        val parsed = text?.let { ExternalDestinationParser.parse(it) }
        when {
            text.isNullOrBlank() -> toast("Copy an address first, then tap Paste.")
            ExternalDestinationParser.shortLink(text) != null || parsed is ExternalDestination.Coordinates -> {
                closeEditor()
                model.openExternal(text)
            }
            parsed is ExternalDestination.Query -> {
                model.editTo(parsed.text)
                model.search(AddressField.TO)
            }
            else -> toast("No address found in the copied text.")
        }
    }

    private fun toast(message: String) =
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show()
}
