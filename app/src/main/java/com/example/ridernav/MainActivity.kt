package com.example.ridernav

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.PictureInPictureParams
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Rational
import android.speech.RecognizerIntent
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.mapbox.android.gestures.MoveGestureDetector
import com.mapbox.android.gestures.RotateGestureDetector
import com.mapbox.android.gestures.StandardScaleGestureDetector
import com.mapbox.common.Cancelable
import com.mapbox.geojson.Feature
import com.mapbox.geojson.FeatureCollection
import com.mapbox.geojson.LineString
import com.mapbox.geojson.MultiPolygon
import com.mapbox.geojson.Polygon
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.ImageHolder
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.MapView
import com.mapbox.maps.RenderedQueryGeometry
import com.mapbox.maps.RenderedQueryOptions
import com.mapbox.maps.ScreenBox
import com.mapbox.maps.ScreenCoordinate
import com.mapbox.maps.Style
import com.mapbox.maps.extension.style.expressions.generated.Expression
import com.mapbox.maps.extension.style.image.image
import com.mapbox.maps.extension.style.layers.generated.symbolLayer
import com.mapbox.maps.extension.style.layers.generated.SymbolLayer
import com.mapbox.maps.extension.style.layers.Layer
import com.mapbox.maps.extension.style.layers.addLayer
import com.mapbox.maps.extension.style.layers.addLayerBelow
import com.mapbox.maps.extension.style.layers.getLayer
import com.mapbox.maps.extension.style.layers.generated.fillLayer
import com.mapbox.maps.extension.style.layers.generated.lineLayer
import com.mapbox.maps.extension.style.layers.properties.generated.LineCap
import com.mapbox.maps.extension.style.layers.properties.generated.LineJoin
import com.mapbox.maps.extension.style.sources.addSource
import com.mapbox.maps.extension.style.sources.generated.GeoJsonSource
import com.mapbox.maps.extension.style.sources.generated.geoJsonSource
import com.mapbox.maps.extension.style.sources.getSourceAs
import com.mapbox.maps.extension.style.layers.getLayerAs
import com.mapbox.maps.extension.style.layers.properties.generated.IconRotationAlignment
import com.mapbox.maps.extension.style.layers.properties.generated.TextAnchor
import com.mapbox.maps.extension.style.layers.properties.generated.Visibility
import com.mapbox.maps.extension.style.sources.generated.vectorSource
import com.mapbox.maps.extension.style.style
import com.mapbox.maps.plugin.animation.MapAnimationOptions
import com.mapbox.maps.plugin.animation.camera
import com.mapbox.maps.plugin.annotation.annotations
import com.mapbox.maps.plugin.annotation.AnnotationConfig
import com.mapbox.maps.plugin.annotation.generated.CircleAnnotationManager
import com.mapbox.maps.plugin.annotation.generated.CircleAnnotationOptions
import com.mapbox.maps.plugin.annotation.generated.PolylineAnnotationManager
import com.mapbox.maps.plugin.annotation.generated.PolylineAnnotationOptions
import com.mapbox.maps.plugin.annotation.generated.createCircleAnnotationManager
import com.mapbox.maps.plugin.annotation.generated.createPolylineAnnotationManager
import com.mapbox.maps.plugin.attribution.attribution
import com.mapbox.maps.plugin.compass.compass
import com.mapbox.maps.plugin.gestures.OnMapClickListener
import com.mapbox.maps.plugin.gestures.OnMoveListener
import com.mapbox.maps.plugin.gestures.OnRotateListener
import com.mapbox.maps.plugin.gestures.OnScaleListener
import com.mapbox.maps.plugin.gestures.gestures
import com.mapbox.maps.plugin.locationcomponent.LocationProvider
import com.mapbox.maps.plugin.locationcomponent.OnIndicatorPositionChangedListener
import com.mapbox.maps.plugin.locationcomponent.OnIndicatorBearingChangedListener
import com.mapbox.maps.plugin.LocationPuck2D
import com.mapbox.maps.plugin.PuckBearing
import com.mapbox.maps.plugin.locationcomponent.location
import com.mapbox.maps.plugin.logo.logo
import com.mapbox.maps.plugin.scalebar.scalebar
import com.mapbox.navigation.ui.maps.NavigationStyles
import com.mapbox.navigation.ui.maps.route.RouteLayerConstants
import com.mapbox.navigation.ui.maps.route.line.api.MapboxRouteLineApi
import com.mapbox.navigation.ui.maps.route.line.api.MapboxRouteLineView
import com.mapbox.navigation.ui.maps.route.line.model.MapboxRouteLineApiOptions
import com.mapbox.navigation.ui.maps.route.line.model.MapboxRouteLineViewOptions
import com.mapbox.navigation.ui.maps.route.line.model.RouteLineColorResources
import com.mapbox.navigation.ui.maps.route.line.model.RouteLineScaleExpressions
import com.mapbox.navigation.ui.maps.location.NavigationLocationProvider
import com.mapbox.navigation.base.trip.model.RouteProgressState
import com.mapbox.navigation.ui.maps.route.arrow.api.MapboxRouteArrowApi
import com.mapbox.navigation.ui.maps.route.arrow.api.MapboxRouteArrowView
import com.mapbox.navigation.ui.maps.route.arrow.model.RouteArrowOptions
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

class MainActivity : ComponentActivity() {
    private lateinit var model: RiderViewModel
    private lateinit var map: MapView
    private var styleReady by mutableStateOf(false)
    private var screenVisible by mutableStateOf(false)
    /** True while RiderNav runs as a small floating window over other apps. */
    private var inPip by mutableStateOf(false)
    private var defaultLocationProvider: LocationProvider? = null
    private var navigationLocationProvider = NavigationLocationProvider()
    private var usingNavigationSource = false
    private var renderedPoint: Point? = null
    private var renderedBearing: Double? = null
    private var lastAppliedLocationRevision = -1L
    private var lastLocationAnimationAt = 0L
    private val routeArrowApi = MapboxRouteArrowApi()
    private var routeArrowView: MapboxRouteArrowView? = null
    // The route line fades out behind the rider as the ride progresses.
    private val routeLineApi = MapboxRouteLineApi(
        MapboxRouteLineApiOptions.Builder().vanishingRouteLineEnabled(true).build())
    private var routeLineView: MapboxRouteLineView? = null
    private var routeGeometry: List<Point> = emptyList()
    private var smoothBearing: Double? = null
    private var arrowBearing: Double? = null
    private val travelDirection = TravelDirection()
    /** The same rule for the map's rotation, checked every frame. */
    private val cameraDirection = TravelDirection()
    /** A recenter glide in progress: the camera blends from where it was into following the rider. */
    private var glide: ValueAnimator? = null
    private var glideFrom: com.mapbox.maps.CameraState? = null
    private var lastFollowFrame = 0L
    private var markers: CircleAnnotationManager? = null
    private var cameraSerial = 0L
    private var initiallyCentered = false
    private var waitingToStart = false
    private var notificationAsked = false
    private var dictationField: AddressField? = null
    private var topOverlayPixels = 0
    private var bottomOverlayPixels = 0
    private var nightMap: Boolean? = null
    private var idleWatch: Cancelable? = null
    private var highlightedFor: Point? = null
    private var pasteWhenFocused = false

    private val positionListener = OnIndicatorPositionChangedListener { point ->
        renderedPoint = point
        if (model.active) {
            // This callback receives the animated puck position on every rendering frame.
            // Following that position keeps the camera and puck aligned through bends.
            if (screenVisible) {
                map.mapboxMap.style?.let { style ->
                    routeLineView?.renderRouteLineUpdate(style, routeLineApi.updateTraveledRouteLine(point))
                }
                if (model.following) followRenderedPosition()
            }
        } else model.onMapPosition(point)
    }
    private val bearingListener = OnIndicatorBearingChangedListener { bearing ->
        renderedBearing = bearing
        if (model.active && model.following && screenVisible) followRenderedPosition()
    }
    /** Naming, renaming or removing a saved place. */
    private sealed interface PlaceDialog {
        data class SaveAddress(val address: RiderAddress) : PlaceDialog
        data object SaveHere : PlaceDialog
        data class Edit(val place: SavedPlace) : PlaceDialog
    }
    private var placeDialog by mutableStateOf<PlaceDialog?>(null)
    private var entranceFor: Point? = null
    private var lastBitFor: Pair<Point, Point>? = null

    /** A closed path the rider tapped on the map, waiting for "open again?". */
    private var tappedClosure by mutableStateOf<ClosedPaths.Closure?>(null)
    private val mapClickListener = OnMapClickListener { point ->
        if (!styleReady) return@OnMapClickListener false
        val pixel = map.mapboxMap.pixelForCoordinate(point)
        val reach = 14.0 * resources.displayMetrics.density
        // A tap on a red closed path asks to reopen it; a tap on a faded route switches to it.
        map.mapboxMap.queryRenderedFeatures(
            RenderedQueryGeometry(ScreenBox(ScreenCoordinate(pixel.x - reach, pixel.y - reach),
                ScreenCoordinate(pixel.x + reach, pixel.y + reach))),
            RenderedQueryOptions(listOf(CLOSURES_LAYER, ROUTE_LABELS_LAYER), null)
        ) { result ->
            val features = result.value.orEmpty().map { it.queriedFeature.feature }
            val closureId = features.firstNotNullOfOrNull { it.getNumberProperty("id")?.toLong() }
            val labelRoute = features.firstNotNullOfOrNull { it.getStringProperty("routeId") }
            tappedClosure = model.closedList.firstOrNull { it.id == closureId }
            when {
                tappedClosure != null -> {}
                labelRoute != null -> model.switchToRoute(labelRoute)
                model.routes.size > 1 -> routeLineApi.findClosestRoute(point, map.mapboxMap,
                    (18 * resources.displayMetrics.density)) { closest ->
                    closest.value?.navigationRoute?.let { model.switchToRoute(it.id) }
                }
            }
        }
        false
    }
    private val moveListener = object : OnMoveListener {
        override fun onMoveBegin(detector: MoveGestureDetector) {
            stopGlide()
            cameraSerial++
            model.userMovedMap()
        }
        override fun onMove(detector: MoveGestureDetector): Boolean = false
        override fun onMoveEnd(detector: MoveGestureDetector) {}
    }
    private val scaleListener = object : OnScaleListener {
        override fun onScaleBegin(detector: StandardScaleGestureDetector) {
            stopGlide()
            cameraSerial++
            model.userMovedMap()
        }
        override fun onScale(detector: StandardScaleGestureDetector) {}
        override fun onScaleEnd(detector: StandardScaleGestureDetector) {}
    }
    private val rotateListener = object : OnRotateListener {
        override fun onRotateBegin(detector: RotateGestureDetector) {
            stopGlide()
            cameraSerial++
            model.userMovedMap()
        }
        override fun onRotate(detector: RotateGestureDetector) {}
        override fun onRotateEnd(detector: RotateGestureDetector) {}
    }
    private val locationPermission = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        enableMapLocation()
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
        map = MapView(this)
        map.mapboxMap.setCamera(CameraOptions.Builder()
            .center(Point.fromLngLat(18.0686, 59.3293)).zoom(11.0).build())
        map.gestures.addOnMoveListener(moveListener)
        map.gestures.addOnScaleListener(scaleListener)
        map.gestures.addOnRotateListener(rotateListener)
        map.gestures.addOnMapClickListener(mapClickListener)
        idleWatch = map.mapboxMap.subscribeMapIdle {
            highlightDestinationBuilding()
            highlightEntrance()
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (model.searchField != null) model.dismissSearch()
                else if (model.active) {
                    if (!enterFloatingWindow()) moveTaskToBack(true)
                }
                else finish()
            }
        })
        setContent { MaterialTheme { RiderScreen() } }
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
        inPip = isInPictureInPictureMode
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

    private fun updateFloatingWindow() {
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

    /** Loads the day or night map with RiderNav's own layers, then rebuilds what is drawn on it. */
    private fun loadMapStyle(night: Boolean) {
        if (nightMap == night) return
        nightMap = night
        styleReady = false
        highlightedFor = null
        markers?.let { map.annotations.removeAnnotationManager(it) }
        routeLineView = null
        markers = null
        routeArrowView = null
        val halo = if (night) "#1B232C" else "#FFFFFF"
        map.mapboxMap.loadStyle(style(if (night) NavigationStyles.NAVIGATION_NIGHT_STYLE else Style.MAPBOX_STREETS) {
            +image("rider-food-icon", foodIcon())
            +image("rider-zebra", zebraIcon(night))
            +symbolLayer("rider-house-numbers", DETAILS_SOURCE) {
                sourceLayer("housenum_label")
                minZoom(16.5)
                textField(Expression.get("house_num"))
                textSize(12.0)
                textColor(if (night) "#C9D4DE" else "#526273")
                textHaloColor(halo)
                textHaloWidth(1.2)
                textPadding(2.0)
                textAllowOverlap(false)
            }
            +symbolLayer("rider-food-labels", DETAILS_SOURCE) {
                sourceLayer("poi_label")
                minZoom(15.0)
                filter(Expression.eq(Expression.get("class"), Expression.literal("food_and_drink")))
                textField(Expression.get("name"))
                textSize(13.0)
                textColor(if (night) "#F2B46D" else "#9B5413")
                textHaloColor(halo)
                textHaloWidth(1.5)
                textAnchor(TextAnchor.TOP)
                textOffset(listOf(0.0, 0.9))
                textMaxWidth(8.0)
                textPadding(3.0)
                iconImage("rider-food-icon")
                iconSize(0.65)
                iconAllowOverlap(false)
                textAllowOverlap(false)
            }
        }) { loadedStyle ->
            if (nightMap != night) return@loadStyle
            // Use one house-number layer, one set of zebras and one set of food labels, avoiding duplicates.
            listOf("housenum-label", "building-number-label", "crosswalks").forEach {
                loadedStyle.getLayerAs<SymbolLayer>(it)?.visibility(Visibility.NONE)
            }
            loadedStyle.getLayerAs<SymbolLayer>("poi-label")?.let { poi ->
                val notFood = Expression.neq(Expression.get("class"), Expression.literal("food_and_drink"))
                val previous = poi.filter
                poi.filter(if (previous == null) notFood else Expression.all(previous, notFood))
            }
            // Car traffic colours mean nothing on a bike and compete with the route line.
            loadedStyle.styleLayers.filter { it.id.contains("traffic") }
                .forEach { loadedStyle.getLayer(it.id)?.visibility(Visibility.NONE) }
            // Everything RiderNav draws goes under the map's labels, so street names stay readable.
            // The route goes above every road and path layer and below the first label after them.
            val styleLayers = loadedStyle.styleLayers
            val lastRoad = styleLayers.indexOfLast { layer ->
                layer.type == "line" && listOf("road", "bridge", "tunnel").any { layer.id.startsWith(it) }
            }
            val labels = styleLayers.drop(lastRoad + 1).firstOrNull { it.type == "symbol" }?.id
            fun addUnderLabels(layer: Layer) {
                if (labels != null) loadedStyle.addLayerBelow(layer, labels) else loadedStyle.addLayer(layer)
            }
            loadedStyle.addSource(geoJsonSource(BUILDING_SOURCE) {
                featureCollection(FeatureCollection.fromFeatures(emptyList()))
            })
            addUnderLabels(fillLayer("rider-destination-building", BUILDING_SOURCE) {
                fillColor("#D63C39")
                fillOpacity(if (night) 0.4 else 0.28)
            })
            addUnderLabels(lineLayer("rider-destination-building-outline", BUILDING_SOURCE) {
                lineColor("#D63C39")
                lineWidth(2.0)
            })
            // Paths marked closed: red dashes. Tap one to mark it open again.
            loadedStyle.addSource(geoJsonSource(CLOSURES_SOURCE) {
                featureCollection(FeatureCollection.fromFeatures(emptyList()))
            })
            addUnderLabels(lineLayer(CLOSURES_LAYER, CLOSURES_SOURCE) {
                lineColor("#D63C39")
                lineCap(LineCap.ROUND)
                lineDasharray(listOf(1.2, 1.4))
                lineWidth(Expression.interpolate {
                    linear()
                    zoom()
                    stop { literal(12.0); literal(2.5) }
                    stop { literal(17.0); literal(6.0) }
                })
            })
            // Separate cycle tracks, the way the Foodora map shows them.
            addUnderLabels(lineLayer("rider-cycle-tracks", DETAILS_SOURCE) {
                sourceLayer("road")
                filter(Expression.eq(Expression.get("type"), Expression.literal("cycleway")))
                minZoom(12.0)
                lineColor(if (night) "#3FBF7F" else "#1E9E5A")
                lineOpacity(0.85)
                lineCap(LineCap.ROUND)
                lineJoin(LineJoin.ROUND)
                lineWidth(Expression.interpolate {
                    linear()
                    zoom()
                    stop { literal(12.0); literal(1.0) }
                    stop { literal(15.0); literal(2.2) }
                    stop { literal(18.0); literal(4.5) }
                })
            })
            // Zebra crossings: just the stripes, dark on the pale day roads and light at night, so
            // they stand out more than the map's own pale ones while staying inside the road.
            addUnderLabels(symbolLayer("rider-zebras", DETAILS_SOURCE) {
                sourceLayer("structure")
                minZoom(15.0)
                filter(Expression.all(
                    Expression.eq(Expression.get("type"), Expression.literal("crosswalk")),
                    Expression.eq(Expression.geometryType(), Expression.literal("Point"))))
                iconImage("rider-zebra")
                iconRotate(Expression.get("direction"))
                iconRotationAlignment(IconRotationAlignment.MAP)
                iconSize(Expression.interpolate {
                    linear()
                    zoom()
                    stop { literal(16.0); literal(0.45) }
                    stop { literal(17.0); literal(0.6) }
                    stop { literal(18.0); literal(0.85) }
                    stop { literal(20.0); literal(1.6) }
                })
                iconAllowOverlap(true)
                iconIgnorePlacement(true)
            })
            val routeBlue = android.graphics.Color.rgb(22, 118, 234)
            val fadedRoute = android.graphics.Color.argb(110, 90, 140, 200)
            val routeColors = RouteLineColorResources.Builder()
                .routeDefaultColor(routeBlue)
                .routeLowCongestionColor(routeBlue)
                .routeModerateCongestionColor(routeBlue)
                .routeHeavyCongestionColor(routeBlue)
                .routeSevereCongestionColor(routeBlue)
                .routeUnknownCongestionColor(routeBlue)
                .routeCasingColor(android.graphics.Color.WHITE)
                .routeLineTraveledColor(android.graphics.Color.TRANSPARENT)
                .routeLineTraveledCasingColor(android.graphics.Color.TRANSPARENT)
                .alternativeRouteDefaultColor(fadedRoute)
                .alternativeRouteLowCongestionColor(fadedRoute)
                .alternativeRouteModerateCongestionColor(fadedRoute)
                .alternativeRouteHeavyCongestionColor(fadedRoute)
                .alternativeRouteSevereCongestionColor(fadedRoute)
                .alternativeRouteUnknownCongestionColor(fadedRoute)
                .alternativeRouteCasingColor(android.graphics.Color.argb(110, 255, 255, 255))
                .build()
            routeLineView = MapboxRouteLineView(MapboxRouteLineViewOptions.Builder(this)
                .routeLineColorResources(routeColors)
                .scaleExpressions(RouteLineScaleExpressions.Builder()
                    .routeLineScaleExpression(lineWidth(2.5, 4.0, 6.5, 10.0))
                    .routeTrafficLineScaleExpression(lineWidth(2.5, 4.0, 6.5, 10.0))
                    .routeCasingLineScaleExpression(lineWidth(4.0, 6.0, 9.5, 14.0))
                    .build())
                .routeLineBelowLayerId(labels ?: "rider-house-numbers")
                .build())
            // "Cross here": a marked crossing that skips a loop, dotted green with a marker on the crossing.
            loadedStyle.addSource(geoJsonSource(CROSS_SOURCE) {
                featureCollection(FeatureCollection.fromFeatures(emptyList()))
            })
            loadedStyle.addLayer(lineLayer("rider-cross-line", CROSS_SOURCE) {
                filter(Expression.eq(Expression.geometryType(), Expression.literal("LineString")))
                lineColor("#1E9E5A")
                lineWidth(5.0)
                lineCap(LineCap.ROUND)
                lineDasharray(listOf(0.1, 1.8))
            })
            loadedStyle.addLayer(com.mapbox.maps.extension.style.layers.generated.circleLayer(
                "rider-cross-marker", CROSS_SOURCE) {
                filter(Expression.eq(Expression.geometryType(), Expression.literal("Point")))
                circleRadius(9.0)
                circleColor("#1E9E5A")
                circleStrokeColor("#FFFFFF")
                circleStrokeWidth(3.0)
            })
            loadedStyle.addLayer(symbolLayer("rider-cross-label", CROSS_SOURCE) {
                filter(Expression.has("label"))
                textField(Expression.get("label"))
                textSize(14.0)
                textColor(if (night) "#5BD38F" else "#1E7A46")
                textHaloColor(if (night) "#1B232C" else "#FFFFFF")
                textHaloWidth(2.5)
                textAnchor(TextAnchor.BOTTOM)
                textOffset(listOf(0.0, -1.2))
                textAllowOverlap(true)
                textIgnorePlacement(true)
            })
            // The last stretch the route can't cover (e.g. into a car park), drawn dotted to the destination.
            loadedStyle.addSource(geoJsonSource(LAST_BIT_SOURCE) {
                featureCollection(FeatureCollection.fromFeatures(emptyList()))
            })
            loadedStyle.addLayer(lineLayer("rider-last-bit", LAST_BIT_SOURCE) {
                lineColor("#1676EA")
                lineWidth(3.5)
                lineCap(LineCap.ROUND)
                lineDasharray(listOf(0.1, 2.0))
            })
            loadedStyle.addLayer(symbolLayer("rider-last-bit-label", LAST_BIT_SOURCE) {
                filter(Expression.has("label"))
                textField(Expression.get("label"))
                textSize(13.0)
                textColor("#1676EA")
                textHaloColor(if (night) "#1B232C" else "#FFFFFF")
                textHaloWidth(2.5)
                textAllowOverlap(true)
                textIgnorePlacement(true)
            })
            // The destination's entrance, shown big on arrival so the rider finds the door.
            loadedStyle.addSource(geoJsonSource(ENTRANCE_SOURCE) {
                featureCollection(FeatureCollection.fromFeatures(emptyList()))
            })
            loadedStyle.addLayer(com.mapbox.maps.extension.style.layers.generated.circleLayer(
                "rider-entrance", ENTRANCE_SOURCE) {
                circleRadius(9.0)
                circleColor("#FF8F00")
                circleStrokeColor("#FFFFFF")
                circleStrokeWidth(3.0)
            })
            loadedStyle.addLayer(symbolLayer("rider-entrance-label", ENTRANCE_SOURCE) {
                textField("Entrance")
                textSize(13.0)
                textColor(if (night) "#FFC266" else "#B35C00")
                textHaloColor(if (night) "#1B232C" else "#FFFFFF")
                textHaloWidth(2.0)
                textAnchor(TextAnchor.BOTTOM)
                textOffset(listOf(0.0, -1.1))
                textAllowOverlap(true)
                textIgnorePlacement(true)
            })
            entranceFor = null
            // Time and distance labels on each route, like Google Maps. Tap one to take that route.
            loadedStyle.addSource(geoJsonSource(ROUTE_LABELS_SOURCE) {
                featureCollection(FeatureCollection.fromFeatures(emptyList()))
            })
            loadedStyle.addLayer(symbolLayer(ROUTE_LABELS_LAYER, ROUTE_LABELS_SOURCE) {
                textField(Expression.get("label"))
                textSize(14.0)
                textMaxWidth(30.0)
                textColor(Expression.get("color"))
                textHaloColor(if (night) "#1B232C" else "#FFFFFF")
                textHaloWidth(2.5)
                textAllowOverlap(true)
                textIgnorePlacement(true)
            })
            @Suppress("DEPRECATION")
            val arrowOptions = RouteArrowOptions.Builder(this)
                .withAboveLayerId(RouteLayerConstants.TOP_LEVEL_ROUTE_LINE_LAYER_ID)
                .withArrowColor(android.graphics.Color.WHITE)
                .withArrowCasingColor(android.graphics.Color.rgb(20, 72, 117))
                .withArrowShaftScalingExpression(arrowScale(1.7, 8.5))
                .withArrowShaftCasingScalingExpression(arrowScale(2.8, 13.0))
                .withArrowheadScalingExpression(arrowScale(0.14, 0.55))
                .withArrowheadCasingScalingExpression(arrowScale(0.135, 0.545))
                .build()
            routeArrowView = MapboxRouteArrowView(arrowOptions)
            markers = map.annotations.createCircleAnnotationManager()
            map.location.locationPuck = LocationPuck2D(topImage = ImageHolder.from(locationArrow()))
            map.scalebar.updateSettings { enabled = false }
            styleReady = true
            enableMapLocation()
        }
    }

    private fun drawClosures() {
        val source = map.mapboxMap.style?.getSourceAs<GeoJsonSource>(CLOSURES_SOURCE) ?: return
        source.featureCollection(FeatureCollection.fromFeatures(model.closedList.map { closure ->
            val points = if (closure.points.size >= 2) closure.points else closure.points + closure.points
            Feature.fromGeometry(LineString.fromLngLats(points)).apply { addNumberProperty("id", closure.id) }
        }))
    }

    /**
     * On arrival, finds the mapped entrance nearest the destination and marks it. Entrances are
     * drawn by the map from zoom 18, which is where the arrival view is.
     */
    private fun highlightEntrance() {
        if (!styleReady) return
        val style = map.mapboxMap.style ?: return
        val source = style.getSourceAs<GeoJsonSource>(ENTRANCE_SOURCE) ?: return
        val target = model.destination?.pin?.takeIf { model.nearArrival || model.arrived }
        if (target == null || target != entranceFor) {
            source.featureCollection(FeatureCollection.fromFeatures(emptyList()))
            if (target == null) {
                entranceFor = null
                return
            }
        }
        if (target == entranceFor) return
        val layers = style.styleLayers.filter { it.id.contains("entrance") && !it.id.startsWith("rider-") }.map { it.id }
        if (layers.isEmpty() || map.mapboxMap.cameraState.zoom < 17.5) return
        val pixel = map.mapboxMap.pixelForCoordinate(target)
        val reach = 80.0 * resources.displayMetrics.density
        map.mapboxMap.queryRenderedFeatures(
            RenderedQueryGeometry(ScreenBox(ScreenCoordinate(pixel.x - reach, pixel.y - reach),
                ScreenCoordinate(pixel.x + reach, pixel.y + reach))),
            RenderedQueryOptions(layers, null)
        ) { result ->
            val door = result.value.orEmpty().mapNotNull { it.queriedFeature.feature.geometry() as? Point }
                .minByOrNull { RouteGeometry.distanceMeters(it, target) }
                ?.takeIf { RouteGeometry.distanceMeters(it, target) < 60.0 } ?: return@queryRenderedFeatures
            if (model.destination?.pin != target) return@queryRenderedFeatures
            map.mapboxMap.style?.getSourceAs<GeoJsonSource>(ENTRANCE_SOURCE)?.featureCollection(
                FeatureCollection.fromFeatures(listOf(Feature.fromGeometry(door))))
            entranceFor = target
        }
    }

    /** Fills the destination's building in red once it is on screen. */
    private fun highlightDestinationBuilding() {
        if (!styleReady) return
        val style = map.mapboxMap.style ?: return
        val source = style.getSourceAs<GeoJsonSource>(BUILDING_SOURCE) ?: return
        val target = model.destination?.pin
        if (target != highlightedFor && highlightedFor != null) {
            source.featureCollection(FeatureCollection.fromFeatures(emptyList()))
            highlightedFor = null
        }
        if (target == null || target == highlightedFor || map.mapboxMap.cameraState.zoom < 15.0) return
        val pixel = map.mapboxMap.pixelForCoordinate(target)
        if (pixel.x < 0 || pixel.y < 0 || pixel.x > map.width || pixel.y > map.height) return
        val buildingLayers = style.styleLayers
            .filter { it.id.contains("building") && !it.id.startsWith("rider-") && it.type.startsWith("fill") }
            .map { it.id }
        if (buildingLayers.isEmpty()) return
        val reach = 4.0 * resources.displayMetrics.density
        val cameraBefore = map.mapboxMap.cameraState
        map.mapboxMap.queryRenderedFeatures(
            RenderedQueryGeometry(ScreenBox(ScreenCoordinate(pixel.x - reach, pixel.y - reach),
                ScreenCoordinate(pixel.x + reach, pixel.y + reach))),
            RenderedQueryOptions(buildingLayers, null)
        ) { result ->
            val found = result.value?.firstOrNull { it.queriedFeature.feature.geometry() is Polygon ||
                it.queriedFeature.feature.geometry() is MultiPolygon }
            val outline = found?.queriedFeature?.feature?.geometry()
            // Lab only: what the highlight saw, to find why it sometimes picks the wrong building.
            model.noteBuildingHighlight(target, pixel.x, pixel.y, cameraBefore, map.mapboxMap.cameraState,
                outline, found?.layers?.firstOrNull(), result.value?.size ?: 0)
            if (outline == null) return@queryRenderedFeatures
            if (model.destination?.pin != target) return@queryRenderedFeatures
            map.mapboxMap.style?.getSourceAs<GeoJsonSource>(BUILDING_SOURCE)?.geometry(outline)
            highlightedFor = target
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Level 20 only means the screen was hidden; anything else is real memory pressure.
        if (level != TRIM_MEMORY_UI_HIDDEN) AppLog.event("low_memory", org.json.JSONObject().put("level", level))
    }

    override fun onStart() {
        super.onStart()
        screenVisible = true
        model.noteAppState("foreground")
        map.location.addOnIndicatorPositionChangedListener(positionListener)
        map.location.addOnIndicatorBearingChangedListener(bearingListener)
        enableMapLocation()
    }
    override fun onStop() {
        screenVisible = false
        model.noteAppState("background")
        AppLog.flush()
        lastAppliedLocationRevision = -1L
        lastLocationAnimationAt = 0L
        map.location.removeOnIndicatorPositionChangedListener(positionListener)
        map.location.removeOnIndicatorBearingChangedListener(bearingListener)
        super.onStop()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("dictationField", dictationField?.name)
        outState.putBoolean("notificationAsked", notificationAsked)
        outState.putBoolean("waitingToStart", waitingToStart)
        super.onSaveInstanceState(outState)
    }
    override fun onDestroy() {
        cameraSerial++
        map.gestures.removeOnMoveListener(moveListener)
        map.gestures.removeOnScaleListener(scaleListener)
        map.gestures.removeOnRotateListener(rotateListener)
        map.gestures.removeOnMapClickListener(mapClickListener)
        map.location.removeOnIndicatorPositionChangedListener(positionListener)
        map.location.removeOnIndicatorBearingChangedListener(bearingListener)
        routeArrowApi.clearArrows()
        idleWatch?.cancel()
        // MapView's lifecycle plugin owns its cleanup. Navigation is owned by the ViewModel.
        super.onDestroy()
    }

    @SuppressLint("MissingPermission")
    private fun enableMapLocation() {
        if (!styleReady || !model.hasLocationPermission()) return
        map.location.updateSettings {
            enabled = true
            pulsingEnabled = false
            puckBearingEnabled = true
            // While riding the arrow follows the direction of travel; when stopped it follows the compass.
            puckBearing = if (model.active) PuckBearing.COURSE else PuckBearing.HEADING
        }
        if (defaultLocationProvider == null) defaultLocationProvider = map.location.getLocationProvider()
        if (model.active && !usingNavigationSource) {
            navigationLocationProvider = NavigationLocationProvider()
            usingNavigationSource = true
            renderedPoint = null
            renderedBearing = null
            lastAppliedLocationRevision = -1L
            lastLocationAnimationAt = 0L
            map.location.setLocationProvider(navigationLocationProvider)
        } else if (!model.active && usingNavigationSource) {
            usingNavigationSource = false
            defaultLocationProvider?.let { map.location.setLocationProvider(it) }
        }
    }
    private fun requestStart() {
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
    private fun copyAddress(address: RiderAddress) {
        getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("Address", address.fullAddress))
        // Android 13+ shows its own "Copied" confirmation.
        if (Build.VERSION.SDK_INT < 33) toast("Address copied")
    }
    private fun dictate(field: AddressField) {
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

    private fun routePoints(): List<Point> = model.chosenRoute?.directionsRoute?.geometry()?.let {
        runCatching { LineString.fromPolyline(it, 6).coordinates() }.getOrDefault(emptyList())
    }.orEmpty()

    /** Small blue navigation arrow with a white outline, matching the route line colour. */
    private fun locationArrow(): Bitmap {
        val side = (26 * resources.displayMetrics.density).toInt()
        val s = side.toFloat()
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        val arrow = android.graphics.Path().apply {
            moveTo(s * .5f, s * .1f)
            lineTo(s * .84f, s * .86f)
            lineTo(s * .5f, s * .68f)
            lineTo(s * .16f, s * .86f)
            close()
        }
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = s * .1f
            strokeJoin = Paint.Join.ROUND
            setShadowLayer(s * .05f, 0f, s * .02f, android.graphics.Color.argb(90, 0, 0, 0))
        }
        canvas.drawPath(arrow, outline)
        canvas.drawPath(arrow, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(22, 118, 234) })
        return bitmap
    }

    private fun foodIcon(): Bitmap {
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = android.graphics.Color.rgb(219, 137, 43)
        canvas.drawCircle(16f, 16f, 15f, paint)
        paint.color = android.graphics.Color.WHITE
        paint.strokeWidth = 2f
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(11f, 8f, 11f, 24f, paint)
        canvas.drawLine(7f, 8f, 7f, 14f, paint)
        canvas.drawLine(15f, 8f, 15f, 14f, paint)
        canvas.drawLine(7f, 14f, 15f, 14f, paint)
        canvas.drawLine(22f, 8f, 22f, 24f, paint)
        paint.strokeWidth = 4f
        canvas.drawLine(21f, 8f, 21f, 16f, paint)
        return bitmap
    }

    /** Zebra stripes seen from above, walked across top to bottom; no box around them. */
    private fun zebraIcon(night: Boolean): Bitmap {
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = if (night) android.graphics.Color.argb(230, 226, 232, 238)
            else android.graphics.Color.argb(200, 70, 80, 94)
        for (i in 0 until 5) {
            val top = 4f + i * 12.5f
            canvas.drawRoundRect(10f, top, 54f, top + 6f, 1.5f, 1.5f, paint)
        }
        return bitmap
    }

    private fun drawRoute() {
        if (routeLineView == null) return
        routeGeometry = routePoints()
        val route = model.chosenRoute
        if (route == null) routeLineApi.clearRouteLine { result ->
            map.mapboxMap.style?.let { routeLineView?.renderClearRouteLineValue(it, result) }
        } else {
            val ordered = listOf(route) + model.routes.filter { it != route }
            routeLineApi.setNavigationRoutes(ordered, model.alternativeMetadata(ordered)) { result ->
                map.mapboxMap.style?.let { routeLineView?.renderRouteDrawData(it, result) }
            }
        }
        drawRouteLabels()
        drawLastBit()
    }

    /**
     * Mapbox routes can't go into some places (car parks, squares), so a route may stop tens of
     * metres from the destination, even across a road. That gap is drawn dotted, with its length.
     */
    private fun drawCrossHere() {
        val source = map.mapboxMap.style?.getSourceAs<GeoJsonSource>(CROSS_SOURCE) ?: return
        val cross = model.crossHere
        source.featureCollection(FeatureCollection.fromFeatures(if (cross == null) emptyList() else listOf(
            Feature.fromGeometry(LineString.fromLngLats(cross.walk)),
            Feature.fromGeometry(cross.crossing).apply {
                addStringProperty("label", "Cross here \u00b7 saves ${model.savedMinutes(cross)} min")
            }
        )))
    }

    private fun drawLastBit() {
        val source = map.mapboxMap.style?.getSourceAs<GeoJsonSource>(LAST_BIT_SOURCE) ?: return
        val end = routeGeometry.lastOrNull()
        val pin = model.destination?.pin
        val gap = if (end != null && pin != null) RouteGeometry.distanceMeters(end, pin) else 0.0
        if (end == null || pin == null || gap < 15.0) {
            lastBitFor = null
            source.featureCollection(FeatureCollection.fromFeatures(emptyList()))
            return
        }
        showLastBit(listOf(end, pin))
        // Then look up the actual way in by road (a moped can use driveways bike routes can't)
        // and draw that path instead of the straight line.
        val key = end to pin
        lastBitFor = key
        lifecycleScope.launch {
            val path = model.roadApproach(end, pin) ?: return@launch
            if (lastBitFor == key) showLastBit(path)
        }
    }

    private fun showLastBit(path: List<Point>) {
        val source = map.mapboxMap.style?.getSourceAs<GeoJsonSource>(LAST_BIT_SOURCE) ?: return
        val length = path.zipWithNext { a, b -> RouteGeometry.distanceMeters(a, b) }.sum()
        val middle = path[path.size / 2].let { if (path.size == 2) Point.fromLngLat(
            (path[0].longitude() + path[1].longitude()) / 2, (path[0].latitude() + path[1].latitude()) / 2) else it }
        source.featureCollection(FeatureCollection.fromFeatures(listOf(
            Feature.fromGeometry(LineString.fromLngLats(path)),
            Feature.fromGeometry(middle).apply { addStringProperty("label", formatDistance(length)) }
        )))
    }

    /**
     * Puts a label where each route runs on its own. While riding, alternatives show how they
     * compare ("+3 min"); before a ride every route shows its full time and distance.
     */
    private fun drawRouteLabels() {
        val source = map.mapboxMap.style?.getSourceAs<GeoJsonSource>(ROUTE_LABELS_SOURCE) ?: return
        val main = model.chosenRoute
        val routes = model.routes
        if (main == null || routes.size < 2) {
            source.featureCollection(FeatureCollection.fromFeatures(emptyList()))
            return
        }
        val lines = routes.associateWith { route ->
            route.directionsRoute.geometry()?.let {
                runCatching { LineString.fromPolyline(it, 6).coordinates() }.getOrNull()
            }.orEmpty()
        }
        val features = routes.mapNotNull { route ->
            if (model.active && route == main) return@mapNotNull null
            val others = routes.filter { it != route }.mapNotNull { lines[it] }
            val own = lines[route].orEmpty().filter { p -> others.all { RouteGeometry.distanceToLine(p, it) > 40.0 } }
            val spot = own.getOrNull(own.size / 2) ?: return@mapNotNull null
            val text = if (model.active) {
                val minutes = ((route.directionsRoute.duration() - main.directionsRoute.duration()) / 60).roundToInt()
                val meters = route.directionsRoute.distance() - main.directionsRoute.distance()
                val time = when {
                    minutes > 0 -> "+$minutes min"
                    minutes < 0 -> "${-minutes} min faster"
                    else -> "Same time"
                }
                // Plain words: the map font has no minus sign, and words read faster on a bike.
                val length = when {
                    kotlin.math.abs(meters) < 50 -> null
                    meters > 0 -> "${formatDistance(meters)} longer"
                    else -> "${formatDistance(-meters)} shorter"
                }
                listOfNotNull(time, length).joinToString(", ")
            } else routeSummary(route)
            Feature.fromGeometry(spot).apply {
                addStringProperty("label", text)
                addStringProperty("routeId", route.id)
                addStringProperty("color", if (route == main) "#1676EA" else "#5B6B7A")
            }
        }
        source.featureCollection(FeatureCollection.fromFeatures(features))
    }
    private fun drawMarkers() {
        markers?.deleteAll()
        model.destination?.pin?.let { addMarker(it, "#D63C39") }
        if (!model.fromGps) model.fromAddress?.point?.let { addMarker(it, "#237A4A") }
    }
    private fun addMarker(point: Point, color: String) {
        markers?.create(CircleAnnotationOptions().withPoint(point).withCircleRadius(9.0)
            .withCircleColor(color).withCircleStrokeColor("#FFFFFF").withCircleStrokeWidth(3.0))
    }
    private fun fitRoute() {
        val points = routePoints()
        if (points.isEmpty()) return
        val serial = ++cameraSerial
        map.mapboxMap.cameraForCoordinates(
            points, CameraOptions.Builder().bearing(0.0).pitch(0.0)
                .padding(EdgeInsets(0.0, 0.0, 0.0, 0.0)).build(),
            overlayInsets(), 17.0, null
        ) { camera ->
            if (serial == cameraSerial && screenVisible && !isDestroyed) {
                stopGlide()
                map.camera.easeTo(camera, MapAnimationOptions.mapAnimationOptions { duration(GLIDE_MILLIS) })
            }
        }
    }
    private fun overlayInsets(): EdgeInsets {
        val unit = resources.displayMetrics.density.toDouble()
        val limit = (map.height.coerceAtLeast(1) * 0.35)
        return EdgeInsets(
            (topOverlayPixels + 24 * unit).coerceAtMost(limit), 20 * unit,
            (bottomOverlayPixels + 56 * unit).coerceAtMost(limit), 72 * unit
        )
    }
    private fun updateAnimatedLocation() {
        val result = model.matcher ?: return
        if (model.locationRevision == lastAppliedLocationRevision) return
        val now = SystemClock.elapsedRealtime()
        val freshStart = lastLocationAnimationAt == 0L || now - lastLocationAnimationAt > 3000L
        lastAppliedLocationRevision = model.locationRevision
        lastLocationAnimationAt = now
        // Animate between real SDK fixes along its matched key points. A corrected match
        // or a return from the background is placed immediately, without a false sweep.
        val animationMillis = if (freshStart || result.isTeleport) 0L else 1000L
        val transition: ValueAnimator.() -> Unit = {
            duration = animationMillis
            interpolator = LinearInterpolator()
        }
        // The arrow points a little way ahead along the route and eases between fixes, so a
        // quick right-then-left doesn't flip it back and forth. Off the route it uses the GPS course,
        // and also when the rider is clearly riding the other way.
        val raw = result.enhancedLocation
        val ahead = lookAheadBearing(Point.fromLngLat(raw.longitude, raw.latitude), ARROW_LOOK_AHEAD_METERS)
        val fresh = System.currentTimeMillis() - model.rawAt < 3_000
        val target = travelDirection.choose(ahead, model.rawCourse.takeIf { fresh },
            model.rawSpeed.takeIf { fresh }, System.currentTimeMillis()) ?: raw.bearing
        val turnedRound = ahead != null && target != ahead
        val previous = arrowBearing
        val bearing = when {
            target == null -> previous
            previous == null || animationMillis == 0L || turnedRound -> target
            else -> (previous + angleBetween(previous, target) * 0.6).mod(360.0)
        }
        arrowBearing = bearing
        navigationLocationProvider.changePosition(
            location = if (bearing == null) raw else raw.toBuilder().bearing(bearing).build(),
            keyPoints = if (bearing == null) result.keyPoints
                else result.keyPoints.map { it.toBuilder().bearing(bearing).build() },
            latLngTransitionOptions = transition,
            bearingTransitionOptions = transition
        )
    }
    /** The floating window is small, so it shows a bit more around the rider. */
    private fun followZoom(): Double = model.followZoom - if (inPip) PIP_ZOOM_OUT else 0.0

    private fun followRenderedPosition() {
        val point = renderedPoint ?: return
        if (!model.active || !model.following || !screenVisible || !styleReady) return
        // Follow the rendered puck every frame. Zoom and tilt drift towards the speed-based
        // target a little each frame, so speeding up or arriving changes the view smoothly.
        // Frame-rate independent easing: the map turns towards the road ahead over about
        // a second instead of copying every wobble of the arrow, so curves stay calm.
        val now = SystemClock.uptimeMillis()
        val seconds = if (lastFollowFrame == 0L) 0.016 else ((now - lastFollowFrame) / 1000.0).coerceIn(0.0, 0.1)
        lastFollowFrame = now
        val camera = map.mapboxMap.cameraState
        // Along the route ahead, or the way the rider is really going once clearly turned round.
        val fresh = System.currentTimeMillis() - model.rawAt < 3_000
        val target = cameraDirection.choose(lookAheadBearing(point), model.rawCourse.takeIf { fresh },
            model.rawSpeed.takeIf { fresh }, System.currentTimeMillis()) ?: renderedBearing ?: camera.bearing
        val from = glideFrom
        val progress = glide?.animatedValue as? Float
        if (from != null && progress != null) {
            // Recenter glide: move the whole camera from where it was to the moving rider.
            val t = progress.toDouble()
            val bearing = (from.bearing + angleBetween(from.bearing, target) * t).mod(360.0)
            smoothBearing = bearing
            map.mapboxMap.setCamera(CameraOptions.Builder()
                .center(Point.fromLngLat(from.center.longitude() + (point.longitude() - from.center.longitude()) * t,
                    from.center.latitude() + (point.latitude() - from.center.latitude()) * t))
                .zoom(from.zoom + (followZoom() - from.zoom) * t)
                .pitch(from.pitch + (model.followPitch - from.pitch) * t)
                .padding(blend(from.padding, followInsets(), t))
                .bearing(bearing).build())
            return
        }
        val current = smoothBearing ?: camera.bearing
        val turnEase = 1 - exp(-seconds / 0.8)
        val bearing = (current + angleBetween(current, target) * turnEase).mod(360.0)
        smoothBearing = bearing
        val viewEase = 1 - exp(-seconds / 0.9)
        map.mapboxMap.setCamera(CameraOptions.Builder().center(point)
            .zoom(camera.zoom + (followZoom() - camera.zoom) * viewEase)
            .pitch(camera.pitch + (model.followPitch - camera.pitch) * viewEase)
            .padding(followInsets())
            .bearing(bearing).build())
    }

    /** Direction from the rider to a point [meters] further along the route, which changes gently on curves. */
    private fun lookAheadBearing(from: Point, meters: Double = CAMERA_LOOK_AHEAD_METERS): Double? {
        val points = routeGeometry
        val progress = model.latestProgress ?: return null
        if (points.size < 2 || progress.currentState == RouteProgressState.OFF_ROUTE) return null
        var remaining = meters
        var previous = from
        for (i in (progress.currentRouteGeometryIndex + 1).coerceAtLeast(1) until points.size) {
            val next = points[i]
            val step = distanceBetween(previous, next)
            if (step >= remaining) {
                val f = remaining / step
                val ahead = Point.fromLngLat(previous.longitude() + (next.longitude() - previous.longitude()) * f,
                    previous.latitude() + (next.latitude() - previous.latitude()) * f)
                return bearingBetween(from, ahead)
            }
            remaining -= step
            previous = next
        }
        // Close to the end: only trust the remaining stretch if it is long enough to have a direction.
        return if (meters - remaining > 8.0) bearingBetween(from, previous) else null
    }
    /** Places the rider in the lower part of the map, leaving more road ahead in view. */
    private fun followInsets(): EdgeInsets {
        val unit = resources.displayMetrics.density.toDouble()
        val height = map.height.coerceAtLeast(1).toDouble()
        return EdgeInsets(maxOf(topOverlayPixels + 16 * unit, height * 0.42), 0.0,
            bottomOverlayPixels + 16 * unit, 0.0)
    }
    private fun drawManeuverArrow() {
        val style = map.mapboxMap.style ?: return
        val view = routeArrowView ?: return
        val progress = model.latestProgress
        if (!model.active || progress == null || progress.currentState == RouteProgressState.OFF_ROUTE ||
            progress.currentState == RouteProgressState.COMPLETE) {
            view.render(style, routeArrowApi.clearArrows())
            return
        }
        val arrow = routeArrowApi.addUpcomingManeuverArrow(progress)
        arrow.fold(
            { view.render(style, routeArrowApi.clearArrows()) },
            { view.renderManeuverUpdate(style, arrow) }
        )
    }
    private fun centerHere() {
        cameraSerial++
        if (model.active && renderedPoint != null) {
            startGlide()
            return
        }
        val point = model.currentPoint ?: return
        map.camera.easeTo(CameraOptions.Builder().center(point).zoom(16.5).bearing(0.0).pitch(0.0)
            .padding(overlayInsets()).build(), MapAnimationOptions.mapAnimationOptions { duration(GLIDE_MILLIS) })
    }

    /** Glides the camera to the rider over about a second, tracking them as they keep moving. */
    private fun startGlide() {
        stopGlide()
        glideFrom = map.mapboxMap.cameraState
        glide = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = GLIDE_MILLIS
            interpolator = android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f)
            addUpdateListener { followRenderedPosition() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (glide === animation) {
                        glide = null
                        glideFrom = null
                    }
                }
            })
            start()
        }
    }

    private fun stopGlide() {
        glide?.cancel()
        glide = null
        glideFrom = null
    }

    private fun blend(a: EdgeInsets, b: EdgeInsets, t: Double) = EdgeInsets(
        a.top + (b.top - a.top) * t, a.left + (b.left - a.left) * t,
        a.bottom + (b.bottom - a.bottom) * t, a.right + (b.right - a.right) * t)
    private fun zoom(delta: Double) {
        // While following, zoom changes the remembered preference instead of breaking the follow.
        if (model.active && model.following) {
            model.adjustZoomOffset(delta)
            return
        }
        cameraSerial++
        model.userMovedMap()
        map.mapboxMap.setCamera(CameraOptions.Builder()
            .zoom((map.mapboxMap.cameraState.zoom + delta).coerceIn(1.0, 20.0)).build())
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun RiderScreen() {
        var editing by rememberSaveable { mutableStateOf(false) }
        var more by rememberSaveable { mutableStateOf(false) }
        // Opening the editor or the controls right after arriving keeps the trip open.
        LaunchedEffect(editing, more) { if (editing || more) model.keepArrivalOpen() }
        var topHeight by remember { mutableIntStateOf(0) }
        var bottomHeight by remember { mutableIntStateOf(0) }
        val density = LocalDensity.current
        val bottomDp = with(density) { bottomHeight.toDp() }
        val topDp = with(density) { topHeight.toDp() }
        var handledEditorRequest by rememberSaveable { mutableLongStateOf(0L) }
        // Day or night map; checked every minute so it changes at sunset and sunrise.
        LaunchedEffect(model.mapTheme) {
            while (true) {
                val here = model.currentPoint
                loadMapStyle(when (model.mapTheme) {
                    MapTheme.DAY -> false
                    MapTheme.NIGHT -> true
                    MapTheme.AUTO -> SunClock.isNight(here?.latitude() ?: 59.33, here?.longitude() ?: 18.07,
                        System.currentTimeMillis())
                })
                delay(60_000)
            }
        }
        LaunchedEffect(model.editorRequest) {
            if (model.editorRequest != handledEditorRequest) {
                handledEditorRequest = model.editorRequest
                if (!model.active) editing = true
            }
        }
        LaunchedEffect(model.active, styleReady, screenVisible) {
            updateFloatingWindow()
            if (model.active) {
                editing = false
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (screenVisible) enableMapLocation()
        }
        LaunchedEffect(model.locationRevision, model.active, styleReady, screenVisible) {
            if (styleReady && screenVisible) {
                if (model.active) {
                    updateAnimatedLocation()
                } else if (!initiallyCentered && model.currentPoint != null) {
                    initiallyCentered = true
                    if (model.chosenRoute == null) centerHere()
                }
            }
        }
        LaunchedEffect(model.routeRevision, styleReady, screenVisible) {
            if (styleReady && screenVisible) {
                drawRoute()
                if (!model.active) fitRoute()
            }
        }
        LaunchedEffect(model.latestProgress, model.routeRevision, model.active, styleReady, screenVisible) {
            if (styleReady && screenVisible) {
                drawManeuverArrow()
                model.latestProgress?.takeIf { model.active }?.let { progress ->
                    routeLineApi.updateWithRouteProgress(progress) { result ->
                        map.mapboxMap.style?.let { routeLineView?.renderRouteLineUpdate(it, result) }
                    }
                }
            }
        }
        // Starting or ending a ride redraws the full route (nothing ridden yet / preview again).
        LaunchedEffect(model.active) {
            if (styleReady && screenVisible) drawRoute()
        }
        LaunchedEffect(model.nearArrival, model.arrived, model.destination, styleReady) {
            if (styleReady) highlightEntrance()
        }
        LaunchedEffect(model.crossHere, styleReady) {
            if (styleReady) drawCrossHere()
        }
        LaunchedEffect(model.closedList, styleReady) {
            if (styleReady) drawClosures()
        }
        LaunchedEffect(model.destination, model.fromAddress, model.fromGps, styleReady, screenVisible) {
            if (styleReady && screenVisible) {
                drawMarkers()
                highlightDestinationBuilding()
                drawLastBit()
            }
        }
        LaunchedEffect(model.cameraCommand, styleReady, screenVisible) {
            if (styleReady && screenVisible && model.cameraCommand > 0) {
                if (model.wantOverview) fitRoute() else centerHere()
            }
        }
        val landscapeScreen = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
        LaunchedEffect(topHeight, bottomHeight, styleReady, screenVisible, landscapeScreen) {
            topOverlayPixels = topHeight
            bottomOverlayPixels = bottomHeight
            if (styleReady && screenVisible) {
                val gap = with(density) { 8.dp.toPx() }
                map.logo.updateSettings { marginBottom = bottomHeight + gap }
                map.attribution.updateSettings { marginBottom = bottomHeight + gap }
                map.compass.updateSettings {
                    marginTop = topHeight + gap
                    // In landscape the map buttons run down the right edge; keep the compass clear of them.
                    marginRight = with(density) { (if (landscapeScreen) 62.dp else 4.dp).toPx() }
                }
                // While following, the per-frame follow already picks up the new layout.
                if (!model.active && model.chosenRoute != null) fitRoute()
            }
        }
        Surface(Modifier.fillMaxSize(), color = Color(0xFFE9EEF2)) {
            // The map fills the entire usable screen. Every card floats over it.
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
                val landscape = maxWidth > maxHeight
                val cardWidth = if (landscape) Modifier.widthIn(max = 360.dp) else Modifier.fillMaxWidth()
                AndroidView(factory = { map }, modifier = Modifier.matchParentSize())
                if (inPip) {
                    // Floating window: the map, a compact next-turn strip, and where the ride is going.
                    if (!model.active) LaunchedEffect(Unit) { bottomHeight = 0 }
                    DisposableEffect(Unit) {
                        map.compass.updateSettings { enabled = false }
                        onDispose { map.compass.updateSettings { enabled = true } }
                    }
                    if (model.active) Surface(Modifier.fillMaxWidth().align(Alignment.TopStart)
                        .onSizeChanged { topHeight = it.height },
                        color = Color.White, contentColor = Ink, shadowElevation = 2.dp) {
                        val guidance = model.guidance
                        // One line, so the small window keeps as much map as possible.
                        Row(Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            TurnIcon(guidance.sign, Ink, Modifier.size(18.dp))
                            if (guidance.turnDistance.isNotBlank()) Text(guidance.turnDistance,
                                Modifier.padding(start = 5.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                lineHeight = 15.sp, maxLines = 1, softWrap = false)
                            Text(guidance.road.ifBlank { guidance.instruction }, Modifier.padding(start = 5.dp),
                                fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    // Address and distance left; a long address is cut, the distance never is.
                    if (model.active) Surface(Modifier.fillMaxWidth().align(Alignment.BottomStart)
                        .onSizeChanged { bottomHeight = it.height },
                        color = Ink, contentColor = Color.White) {
                        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(model.destination?.streetAddress.orEmpty(), Modifier.weight(1f, fill = false),
                                fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            model.remainingMeters?.let { meters ->
                                Text(" · " + formatDistance(meters), fontSize = 12.sp, lineHeight = 14.sp,
                                    fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                } else {
                if (model.active) {
                    Surface(onClick = model::repeatInstruction,
                        modifier = cardWidth.align(Alignment.TopStart).padding(8.dp)
                            .onSizeChanged { topHeight = it.height },
                        shape = RoundedCornerShape(14.dp), color = Color.White,
                        contentColor = Ink, shadowElevation = 4.dp) {
                        val guidance = model.guidance
                        Column {
                            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.padding(end = 12.dp).widthIn(min = 54.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally) {
                                    TurnIcon(guidance.sign, Ink, Modifier.size(40.dp))
                                    if (guidance.turnDistance.isNotBlank()) Text(guidance.turnDistance,
                                        fontSize = 16.sp, fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(top = 2.dp))
                                }
                                Text(guidance.road.ifBlank { guidance.instruction }, Modifier.weight(1f),
                                    fontSize = 21.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            guidance.thenSign?.let { then ->
                                Row(Modifier.fillMaxWidth().background(Color(0xFFEDF0F3))
                                    .padding(horizontal = 12.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text("Then", fontSize = 12.sp, color = Color(0xFF59636D),
                                        fontWeight = FontWeight.SemiBold)
                                    TurnIcon(then, Ink, Modifier.padding(horizontal = 10.dp).size(20.dp))
                                    Text(guidance.thenRoad, fontSize = 15.sp, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                } else {
                    Surface(onClick = { editing = true },
                        modifier = cardWidth.align(Alignment.TopStart).padding(8.dp)
                            .onSizeChanged { topHeight = it.height },
                        shape = RoundedCornerShape(24.dp), color = Color.White,
                        contentColor = Ink, shadowElevation = 4.dp) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            ControlGlyph(Control.SEARCH, Ink)
                            Text(if (model.destination == null) "Where to?" else "Edit From / To",
                                Modifier.weight(1f).padding(start = 12.dp),
                                fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            Text("RiderNav", fontSize = 11.sp, color = Color(0xFF697581))
                        }
                    }
                }
                Column(Modifier.align(Alignment.BottomEnd)
                    .padding(end = 10.dp, bottom = if (landscape) 14.dp else bottomDp + 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (model.chosenRoute != null) MapControl("Show route overview", Control.OVERVIEW, model::overview)
                    if (landscape) MapControl(if (model.voiceEnabled) "Mute voice" else "Enable voice",
                        if (model.voiceEnabled) Control.SOUND else Control.MUTED, model::toggleVoice)
                    if (landscape && model.active) MapControl("Path closed ahead", Control.CLOSED,
                        model::reportPathClosed, color = if (model.avoiding) Muted else EndRed)
                    MapControl("More controls", Control.MORE, { more = true })
                    MapControl(if (model.active) "Follow my position" else "My location", Control.LOCATION,
                        model::recenter, highlighted = model.following)
                }
                if (!landscape) MapControl(if (model.voiceEnabled) "Mute voice" else "Enable voice",
                    if (model.voiceEnabled) Control.SOUND else Control.MUTED, model::toggleVoice,
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = bottomDp + 38.dp))
                // Speed: above the left-hand buttons in portrait, bottom left in landscape.
                if (model.active) SpeedBubble(model.speedKmh, Modifier.align(Alignment.BottomStart)
                    .padding(start = 6.dp, bottom = if (landscape) 14.dp else bottomDp + 142.dp))
                // Construction: one tap marks the path ahead closed and finds a way around it.
                if (!landscape && model.active) MapControl("Path closed ahead", Control.CLOSED, model::reportPathClosed,
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = bottomDp + 90.dp),
                    color = if (model.avoiding) Muted else EndRed)
                Surface(modifier = cardWidth.align(Alignment.BottomStart)
                    .onSizeChanged { bottomHeight = it.height },
                    shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                    color = Ink, contentColor = Color.White, shadowElevation = 8.dp) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = if (model.active) 7.dp else 10.dp)) {
                        if (model.destination != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                                    // Never truncate the destination street or house number.
                                    val shown = model.destination!!
                                    Text(shown.streetAddress, fontSize = if (model.active) 16.sp else 18.sp,
                                        lineHeight = 20.sp, fontWeight = FontWeight.Bold,
                                        modifier = Modifier.pointerInput(shown) {
                                            detectTapGestures(onLongPress = { copyAddress(shown) })
                                        })
                                    val summary = if (model.active) listOf(model.guidance.remaining,
                                        model.guidance.eta).filter { it.isNotBlank() }.joinToString(" · ")
                                    else model.chosenRoute?.let { routeSummary(it) }.orEmpty()
                                    if (summary.isNotBlank()) Text(summary, fontSize = 13.sp,
                                        color = Color(0xFFCED6DE), modifier = Modifier.padding(top = 1.dp))
                                    if (model.practicing) Text("Practice ride · simulated GPS", fontSize = 12.sp,
                                        color = Amber, fontWeight = FontWeight.SemiBold)
                                }
                                if (model.active) Button(onClick = { model.stop() },
                                    modifier = Modifier.height(36.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5A50), contentColor = Color.White),
                                    shape = RoundedCornerShape(18.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                                    Text("Stop", fontWeight = FontWeight.Bold)
                                }
                                else Surface(onClick = model::clearRoute, shape = CircleShape,
                                    color = Color(0xFF29323B), contentColor = Color.White,
                                    modifier = Modifier.size(40.dp).semantics { contentDescription = "Close trip" }) {
                                    Box(contentAlignment = Alignment.Center) { ControlGlyph(Control.CLEAR, Color.White, 16.dp) }
                                }
                            }
                        } else {
                            Text("Ready to ride", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Text("Choose a destination above", fontSize = 13.sp, color = Color(0xFFCED6DE))
                        }
                        model.nextDestination?.let { next ->
                            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Next: ${next.streetAddress}", Modifier.weight(1f).pointerInput(next) {
                                    detectTapGestures(onLongPress = { copyAddress(next) })
                                }, fontSize = 13.sp,
                                    color = Color(0xFFCED6DE), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                TextButton(onClick = model::goToNext, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                    Text("Go now", color = Color(0xFF8CC4FF), fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        if (!model.active && model.routes.size > 1) {
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                model.routes.forEachIndexed { index, route ->
                                    FilterChip(selected = index == model.selectedIndex,
                                        onClick = { model.selectRoute(index) },
                                        label = { Text("${index + 1} · ${routeSummary(route)}") },
                                        colors = FilterChipDefaults.filterChipColors(
                                            containerColor = Color(0xFF29323B), labelColor = Color.White,
                                            selectedContainerColor = Blue, selectedLabelColor = Color.White))
                                }
                            }
                        }
                        val routine = setOf("Navigating", "Choose a route, then tap Start navigation.",
                            "Enter a destination address, including the house number.",
                            "Search and select the addresses, then find cycling routes.")
                        if (model.status !in routine) Text(model.status, fontSize = 12.sp,
                            color = Color(0xFFE2E8EE), modifier = Modifier.padding(top = 4.dp))
                        if (!model.active && model.destination != null && !model.arrived) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (model.canStart) Button(onClick = ::requestStart, modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(containerColor = Blue),
                                    contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Start navigation") }
                                else Button(onClick = { if (model.canFindRoute) model.findRoutes() else editing = true },
                                    modifier = Modifier.weight(1f), enabled = !model.routing,
                                    colors = ButtonDefaults.buttonColors(containerColor = Blue)) {
                                    Text(if (model.routing) "Finding route…" else "Find route")
                                }
                                if (model.canStart) TextButton(onClick = model::startPractice,
                                    contentPadding = PaddingValues(horizontal = 8.dp)) {
                                    Text("Practice", color = Amber)
                                }
                                TextButton(onClick = { editing = true }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                    Text("Edit", color = Color.White)
                                }
                            }
                        }
                    }
                }
                }
            }
        }
        if (editing && !model.active && !inPip) {
            val close = { editing = false; model.dismissSearch() }
            ModalBottomSheet(onDismissRequest = close,
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Color.White, contentColor = Ink) {
                AddressEditor(onFind = { close(); model.findRoutes() }, onClose = close)
            }
        }
        if (!inPip) placeDialog?.let { PlaceNameDialog(it) }
        if (!inPip) tappedClosure?.let { closure ->
            AlertDialog(onDismissRequest = { tappedClosure = null },
                title = { Text("Path marked closed") },
                text = {
                    Column {
                        Text(closure.label, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text("Marked ${timeAgo(closure.createdAt)}. RiderNav routes around it for the rest of today.",
                            color = Muted, modifier = Modifier.padding(top = 4.dp))
                        Text("Is it open again?", Modifier.padding(top = 10.dp))
                    }
                },
                confirmButton = {
                    TextButton(onClick = { model.reopenClosure(closure.id); tappedClosure = null }) { Text("It's open") }
                },
                dismissButton = { TextButton(onClick = { tappedClosure = null }) { Text("Still closed", color = Muted) } })
        }
        if (!inPip) model.pendingExternal?.let { next ->
            AlertDialog(onDismissRequest = model::dismissPending,
                title = { Text("New address") },
                text = {
                    Column {
                        Text(next.streetAddress, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        if (next.locality.isNotBlank()) Text(next.locality, color = Muted)
                        Text("You're still navigating. Go there now, or after this stop?",
                            Modifier.padding(top = 10.dp))
                    }
                },
                confirmButton = { TextButton(onClick = model::switchToPending) { Text("Go now") } },
                dismissButton = {
                    Row {
                        TextButton(onClick = model::dismissPending) { Text("Ignore", color = Muted) }
                        TextButton(onClick = model::queuePending) { Text("After this stop") }
                    }
                })
        }
        if (more && !inPip) {
            ModalBottomSheet(onDismissRequest = { more = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Color.White, contentColor = Ink) {
                MapControlsSheet(close = { more = false })
            }
        }
    }

    @Composable
    private fun MapControlsSheet(close: () -> Unit) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Map", Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = close) { Text("Close", color = Blue) }
            }
            // Current turn, or where the route goes
            if (model.active || model.destination != null) {
                Surface(shape = RoundedCornerShape(16.dp), color = FieldGrey, modifier = Modifier.fillMaxWidth()
                    .pointerInput(model.destination) {
                        detectTapGestures(onLongPress = { model.destination?.let { copyAddress(it) } })
                    }) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (model.active) TurnIcon(model.guidance.sign, Ink, Modifier.size(30.dp))
                        else ControlGlyph(Control.PIN, EndRed, 24.dp)
                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            Text(if (model.active) model.guidance.instruction else "Destination",
                                fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            model.destination?.let { Text(it.fullAddress, fontSize = 13.sp, color = Muted,
                                maxLines = 2, overflow = TextOverflow.Ellipsis) }
                        }
                        model.destination?.let { shown ->
                            Column(horizontalAlignment = Alignment.End) {
                                if (model.isSaved(shown)) ControlGlyph(Control.STAR, Amber, 20.dp)
                                else TextButton(onClick = { placeDialog = PlaceDialog.SaveAddress(shown) }) {
                                    Text("Save", color = Blue)
                                }
                            }
                        }
                    }
                }
            }
            // Zoom
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ControlTile("Zoom out", null, Control.MINUS, Modifier.weight(1f)) { zoom(-1.0) }
                ControlTile("Zoom in", null, Control.PLUS, Modifier.weight(1f)) { zoom(1.0) }
            }
            if (model.active && model.following) Text(
                "Zoom is remembered for your next rides.", fontSize = 12.sp, color = Muted)
            Text("Follow me again after moving", fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                color = Muted, modifier = Modifier.padding(top = 4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 50, 100, 200).forEach { meters ->
                    ControlTile(if (meters == 0) "Off" else "$meters m", null, null, Modifier.weight(1f),
                        selected = model.autoFollowMeters == meters) { model.chooseAutoFollow(meters) }
                }
            }
            Text("After you move the map, it snaps back to you once you have ridden this far " +
                "without touching it.", fontSize = 12.sp, color = Muted)
            Text("Map style", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Muted,
                modifier = Modifier.padding(top = 4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MapTheme.entries.forEach { theme ->
                    ControlTile(when (theme) {
                        MapTheme.AUTO -> "Auto"
                        MapTheme.DAY -> "Day"
                        MapTheme.NIGHT -> "Night"
                    }, if (theme == MapTheme.AUTO) "Sunset" else null, null, Modifier.weight(1f),
                        selected = model.mapTheme == theme) { model.chooseMapTheme(theme) }
                }
            }
            Text("Riding", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Muted,
                modifier = Modifier.padding(top = 4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ControlTile("Vibrate at turns", if (model.vibrateTurns) "On" else "Off", null, Modifier.weight(1f),
                    selected = model.vibrateTurns, onClick = model::toggleVibrateTurns)
                ControlTile("Avoid gravel", if (model.avoidGravel) "On \u00b7 winter" else "Off", null,
                    Modifier.weight(1f), selected = model.avoidGravel, onClick = model::toggleAvoidGravel)
            }
            OfflineMapCard()
            RideDataCard()
            // Voice, location and overview have their own buttons on the map, so they are not repeated here.
            if (model.active) ControlTile("Repeat turn",
                if (model.voiceEnabled) "Say the next instruction again" else "Turn voice on to use this",
                Control.REPEAT, Modifier.fillMaxWidth(), enabled = model.voiceEnabled) {
                model.repeatInstruction(); close()
            }
            if (model.active) ControlTile("Path closed ahead",
                if (model.avoiding) "Finding a way around…" else "Avoid the next stretch and reroute",
                Control.CLOSED, Modifier.fillMaxWidth(), enabled = !model.avoiding) {
                model.reportPathClosed(); close()
            }
            if (model.active && !model.practicing) ControlTile("Practice this route instead",
                "Simulated GPS, to test at home", null, Modifier.fillMaxWidth()) { model.practiceInstead(); close() }
            if (model.active && model.routes.size > 1) {
                Text("Other routes", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Muted)
                model.routes.forEachIndexed { index, route ->
                    if (index != model.selectedIndex) ControlTile("Route ${index + 1}", routeSummary(route),
                        Control.OVERVIEW, Modifier.fillMaxWidth()) { model.switchRoute(index); close() }
                }
            }
            if (model.closedList.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Closed paths", Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        color = Muted)
                    if (model.closedList.size > 1) TextButton(onClick = model::clearClosedPaths) {
                        Text("All open", color = Blue)
                    }
                }
                model.closedList.sortedByDescending { it.createdAt }.forEach { closure ->
                    Surface(shape = RoundedCornerShape(16.dp), color = FieldGrey, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            ControlGlyph(Control.CLOSED, EndRed, 20.dp)
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(closure.label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("Marked ${timeAgo(closure.createdAt)} \u00b7 avoided until midnight",
                                    fontSize = 12.sp, color = Muted)
                            }
                            TextButton(onClick = { model.reopenClosure(closure.id) }) { Text("It's open", color = Blue) }
                        }
                    }
                }
                Text("Riding through a closed path marks it open automatically. Tap a red dashed path on the map to reopen it.",
                    fontSize = 12.sp, color = Muted)
            }
            if (model.practicing) {
                Text("Practice speed", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1.0, 2.0, 4.0).forEach { speed ->
                        ControlTile("${speed.toInt()}×", if (speed == 1.0) "Real speed" else null, null,
                            Modifier.weight(1f), selected = model.practiceSpeed == speed) {
                            model.choosePracticeSpeed(speed)
                        }
                    }
                }
            }
            if (model.active) {
                Button(onClick = { model.stop(); close() }, modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5A50), contentColor = Color.White)) {
                    Text(if (model.practicing) "End practice ride" else "Stop navigation", fontWeight = FontWeight.Bold)
                }
            } else if (model.destination != null) {
                OutlinedButton(onClick = { model.clearRoute(); close() }, modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(24.dp)) {
                    Text("Close trip", color = EndRed, fontWeight = FontWeight.SemiBold)
                }
            }
            // Only show voice problems, such as a missing English voice.
            if (model.voiceStatus !in setOf("Voice ready", "Preparing voice…"))
                Text(model.voiceStatus, fontSize = 12.sp, color = Muted)
        }
    }

    /** The ride log for learning from the rider: size, and export to share or save the files. */
    @Composable
    private fun RideDataCard() {
        var summary by remember { mutableStateOf("") }
        var exporting by remember { mutableStateOf(false) }
        LaunchedEffect(exporting) { summary = model.rideDataSummary() }
        Surface(shape = RoundedCornerShape(16.dp), color = FieldGrey, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (BuildConfig.RECORD_RIDES) "Ride data" else "Trip log", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (exporting) "Packing…" else if (BuildConfig.RECORD_RIDES) "Recorded on every ride · $summary"
                        else "Only on this phone · send it to report a bad trip · $summary",
                        fontSize = 13.sp, color = Muted, modifier = Modifier.padding(top = 2.dp))
                }
                OutlinedButton(enabled = !exporting, onClick = {
                    exporting = true
                    lifecycleScope.launch {
                        runCatching { model.exportRideData() }
                            .onSuccess { startActivity(Intent.createChooser(it, "Export ride data")) }
                        exporting = false
                    }
                }) { Text(if (BuildConfig.RECORD_RIDES) "Export" else "Send", color = Blue) }
            }
        }
    }

    @Composable
    private fun OfflineMapCard() {
        val state = model.offlineState
        Surface(shape = RoundedCornerShape(16.dp), color = FieldGrey, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Text("Offline map · Stockholm", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(when (state) {
                    OfflineState.Checking -> "Checking…"
                    OfflineState.NotDownloaded ->
                        "Keeps the map and rerouting working without signal. Downloads on Wi-Fi."
                    is OfflineState.Downloading ->
                        "Downloading ${state.part.label.lowercase()}… ${state.percent}% · waits for Wi-Fi"
                    is OfflineState.Ready -> if (state.complete)
                        "Saved on this phone · ${state.megabytes} MB · map and rerouting"
                        else "Partly saved · ${state.megabytes} MB"
                }, fontSize = 13.sp, color = Muted, modifier = Modifier.padding(top = 2.dp))
                // Which parts are missing, and Mapbox's reason when a download failed.
                if (state is OfflineState.Ready && !state.complete) OfflinePart.entries.forEach { part ->
                    val ok = part in state.saved
                    Text(buildString {
                        append(if (ok) "✓ " else "✗ ").append(part.label)
                        if (!ok) append(state.errors[part]?.let { " — $it" } ?: " — not saved yet")
                    }, fontSize = 12.sp, color = if (ok) Muted else EndRed, modifier = Modifier.padding(top = 2.dp))
                }
                if (state is OfflineState.Downloading) LinearProgressIndicator(
                    progress = { state.percent / 100f }, color = Blue,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (state) {
                        OfflineState.Checking -> {}
                        is OfflineState.Downloading -> OutlinedButton(onClick = model::cancelOfflineMap) { Text("Cancel") }
                        is OfflineState.Ready -> {
                            OutlinedButton(onClick = model::downloadOfflineMap) { Text("Update", color = Blue) }
                            TextButton(onClick = model::removeOfflineMap) { Text("Remove", color = EndRed) }
                        }
                        else -> Button(onClick = model::downloadOfflineMap,
                            colors = ButtonDefaults.buttonColors(containerColor = Blue)) { Text("Download") }
                    }
                }
            }
        }
    }

    @Composable
    private fun ControlTile(title: String, subtitle: String?, icon: Control?, modifier: Modifier = Modifier,
                            selected: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
        val content = when {
            !enabled -> Color(0xFFA9B3BD)
            selected -> Color.White
            else -> Ink
        }
        Surface(onClick = onClick, enabled = enabled, modifier = modifier.height(64.dp),
            shape = RoundedCornerShape(16.dp), color = if (selected) Blue else FieldGrey, contentColor = content) {
            Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) ControlGlyph(icon, content, 20.dp)
                Column(Modifier.padding(start = if (icon != null) 12.dp else 0.dp)) {
                    Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    if (subtitle != null) Text(subtitle, fontSize = 12.sp, maxLines = 1,
                        color = if (selected) Color(0xFFDCEBFF) else if (enabled) Muted else content)
                }
            }
        }
    }

    @Composable
    private fun AddressEditor(onFind: () -> Unit, onClose: () -> Unit) {
        val keyboard = LocalSoftwareKeyboardController.current
        val fromFocus = remember { FocusRequester() }
        val toFocus = remember { FocusRequester() }
        var field by rememberSaveable { mutableStateOf(AddressField.TO) }
        LaunchedEffect(Unit) { if (model.destination == null) toFocus.requestFocus() }
        // Picking an address moves straight on: to the To field, or to the route preview.
        fun next() {
            when {
                model.destination == null -> toFocus.requestFocus()
                !model.fromGps && model.fromAddress == null -> fromFocus.requestFocus()
                model.canFindRoute -> { keyboard?.hide(); onFind() }
            }
        }
        val query = (if (field == AddressField.FROM) model.fromQuery else model.toQuery).trim()
        val chosen = if (field == AddressField.FROM) model.fromGps || model.fromAddress != null
            else model.destination != null
        Column(Modifier.fillMaxWidth().fillMaxHeight().imePadding().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Plan your ride", Modifier.weight(1f), fontSize = 24.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = onClose) { Text("Close", color = Blue) }
            }
            Surface(shape = RoundedCornerShape(20.dp), color = FieldGrey, modifier = Modifier.padding(top = 8.dp)) {
                Row(Modifier.height(IntrinsicSize.Min).padding(start = 14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    RouteRail(Modifier.width(14.dp).fillMaxHeight())
                    Column(Modifier.weight(1f)) {
                        AddressBox(AddressField.FROM, fromFocus) { field = AddressField.FROM }
                        HorizontalDivider(Modifier.padding(start = 12.dp), color = Color(0xFFDCE2E8))
                        AddressBox(AddressField.TO, toFocus) { field = AddressField.TO }
                    }
                    IconButton(onClick = model::swapAddresses, enabled = model.canSwap,
                        modifier = Modifier.semantics { contentDescription = "Swap From and To" }) {
                        ControlGlyph(Control.SWAP, if (model.canSwap) Ink else Color(0xFFB4BDC6))
                    }
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
                if (field == AddressField.TO && !chosen && query.length < 3) {
                    Suggestion(Control.PASTE, "Paste address", "From an order, a message or a map link", Blue) {
                        pasteDestination(onClose)
                    }
                }
                if (field == AddressField.FROM && !model.fromGps) {
                    Suggestion(Control.LOCATION, "Your location", "Start from GPS", Blue) {
                        model.useGps()
                        next()
                    }
                }
                when {
                    !chosen && query.length >= 3 -> {
                        if (model.searching && model.searchResults.isEmpty()) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(18.dp), color = Blue, strokeWidth = 2.dp)
                                Text("Searching…", Modifier.padding(start = 12.dp), color = Muted)
                            }
                        }
                        if (model.searchField == field) {
                            if (model.searchError.isNotBlank()) Text(model.searchError,
                                Modifier.padding(12.dp), color = Muted)
                            model.searchResults.forEach { address ->
                                Suggestion(if (address.isPlace) Control.PLACE else Control.PIN,
                                    address.streetAddress, address.locality,
                                    onLongClick = { copyAddress(address) }) {
                                    model.chooseAddress(field, address)
                                    next()
                                }
                            }
                        }
                    }
                    !chosen -> {
                        // Saved places first (long-press to rename or remove), then recent addresses.
                        if (model.savedPlaces.isNotEmpty() || field == AddressField.TO) SectionLabel("Saved")
                        model.savedPlaces.forEach { place ->
                            Suggestion(Control.STAR, place.name, place.address.streetAddress,
                                onLongClick = { placeDialog = PlaceDialog.Edit(place) }) {
                                model.chooseAddress(field, place.address)
                                next()
                            }
                        }
                        if (field == AddressField.TO) Suggestion(Control.PLUS, "Save where I am now",
                            "Like where your moped is parked", Blue) { placeDialog = PlaceDialog.SaveHere }
                        val recent = model.recents.filter { !model.isSaved(it) }
                        if (recent.isNotEmpty()) {
                            SectionLabel("Recent")
                            recent.forEach { address ->
                                Suggestion(Control.CLOCK, address.streetAddress, address.locality,
                                    onLongClick = { copyAddress(address) }) {
                                    model.chooseAddress(field, address)
                                    next()
                                }
                            }
                        } else if (model.savedPlaces.isEmpty()) Text(
                            "Type a street and house number, or a place like Kista Galleria.",
                            Modifier.padding(12.dp), color = Muted)
                    }
                }
            }
            Button(onClick = { keyboard?.hide(); onFind() }, enabled = model.canFindRoute,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).height(52.dp),
                shape = RoundedCornerShape(26.dp), colors = ButtonDefaults.buttonColors(containerColor = Blue)) {
                Text("Show cycling routes", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    /** Uses copied text: a map link or coordinates go straight to routing, an address is searched. */
    private fun pasteDestination(closeEditor: () -> Unit) {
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

    @Composable
    private fun AddressBox(field: AddressField, focus: FocusRequester, onFocused: () -> Unit) {
        val keyboard = LocalSoftwareKeyboardController.current
        val from = field == AddressField.FROM
        val gps = from && model.fromGps
        val value = if (gps) "" else if (from) model.fromQuery else model.toQuery
        TextField(value = value,
            onValueChange = { if (from) model.editFrom(it) else model.editTo(it) },
            modifier = Modifier.fillMaxWidth().focusRequester(focus)
                .onFocusChanged { if (it.isFocused) onFocused() },
            placeholder = {
                if (gps) Text("Your location", color = Blue, fontWeight = FontWeight.SemiBold)
                else Text(if (from) "Start address" else "Where to? Street and number", color = Muted)
            },
            singleLine = true,
            textStyle = LocalTextStyle.current.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
            trailingIcon = {
                Row {
                    if (value.isNotEmpty()) IconButton(
                        onClick = { if (from) model.useGps() else model.editTo("") },
                        modifier = Modifier.semantics { contentDescription = "Clear" }) {
                        ControlGlyph(Control.CLEAR, Muted, 16.dp)
                    }
                    IconButton(onClick = { dictate(field) },
                        modifier = Modifier.semantics { contentDescription = "Speak address" }) {
                        ControlGlyph(Control.MIC, Ink)
                    }
                }
            },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words,
                imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); model.search(field) }),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                cursorColor = Blue, focusedTextColor = Ink, unfocusedTextColor = Ink))
    }

    @Composable
    private fun RouteRail(modifier: Modifier) {
        Canvas(modifier) {
            val x = size.width / 2
            val top = size.height * 0.25f
            val bottom = size.height * 0.75f
            val dash = 3.dp.toPx()
            drawLine(Color(0xFF9AA5B0), Offset(x, top), Offset(x, bottom), 2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)))
            drawCircle(StartGreen, 6.dp.toPx(), Offset(x, top))
            drawCircle(Color.White, 2.5.dp.toPx(), Offset(x, top))
            drawCircle(EndRed, 6.dp.toPx(), Offset(x, bottom))
        }
    }

    @Composable
    private fun SectionLabel(text: String) {
        Text(text, Modifier.padding(start = 4.dp, top = 8.dp, bottom = 4.dp),
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Muted)
    }

    @Composable
    private fun PlaceNameDialog(dialog: PlaceDialog) {
        val editing = dialog as? PlaceDialog.Edit
        var name by rememberSaveable(dialog) { mutableStateOf(editing?.place?.name.orEmpty()) }
        val close = { placeDialog = null }
        AlertDialog(onDismissRequest = close,
            title = { Text(if (editing != null) "Saved place" else "Save place") },
            text = {
                Column {
                    when (dialog) {
                        is PlaceDialog.SaveAddress -> Text(dialog.address.fullAddress, color = Muted)
                        PlaceDialog.SaveHere -> Text("Your current spot, from GPS.", color = Muted)
                        is PlaceDialog.Edit -> Text(dialog.place.address.fullAddress, color = Muted)
                    }
                    OutlinedTextField(value = name, onValueChange = { name = it.take(40) }, singleLine = true,
                        label = { Text("Name") }, placeholder = { Text("Moped, Home, Hub\u2026") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    when (dialog) {
                        is PlaceDialog.SaveAddress -> model.savePlace(name, dialog.address)
                        PlaceDialog.SaveHere -> model.saveCurrentLocation(name.ifBlank { "Saved spot" })
                        is PlaceDialog.Edit -> model.renamePlace(dialog.place, name)
                    }
                    close()
                }) { Text("Save", color = Blue) }
            },
            dismissButton = {
                Row {
                    if (editing != null) TextButton(onClick = { model.removePlace(editing.place); close() }) {
                        Text("Remove", color = EndRed)
                    }
                    TextButton(onClick = close) { Text("Cancel", color = Muted) }
                }
            })
    }

    @Composable
    private fun Suggestion(icon: Control, title: String, subtitle: String, tint: Color = Ink,
                           onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
        Surface(color = Color.Transparent, shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
            Row(Modifier.padding(horizontal = 4.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).background(FieldGrey, CircleShape), contentAlignment = Alignment.Center) {
                    ControlGlyph(icon, tint, 20.dp)
                }
                Column(Modifier.padding(start = 14.dp).weight(1f)) {
                    Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = tint,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (subtitle.isNotBlank()) Text(subtitle, fontSize = 14.sp, color = Muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    @Composable
    private fun SpeedBubble(kmh: Int?, modifier: Modifier) {
        val fast = SpeedReading.tooFast(kmh)
        Surface(modifier = modifier.size(50.dp).semantics { contentDescription = "Speed ${kmh ?: "unknown"} km/h" },
            shape = CircleShape, color = if (fast) Color(0xFFF08A24) else Color.White,
            contentColor = if (fast) Color.White else Ink, shadowElevation = 4.dp) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(kmh?.toString() ?: "–", fontSize = 20.sp, fontWeight = FontWeight.Bold, lineHeight = 20.sp)
                Text("km/h", fontSize = 9.sp, lineHeight = 9.sp,
                    color = if (fast) Color.White else Muted)
            }
        }
    }

    @Composable
    private fun MapControl(label: String, control: Control, click: () -> Unit,
                           modifier: Modifier = Modifier, highlighted: Boolean = false, color: Color? = null) {
        Surface(onClick = click, modifier = modifier.size(42.dp).semantics { contentDescription = label },
            shape = CircleShape, color = color ?: if (highlighted) Blue else Ink,
            contentColor = Color.White, shadowElevation = 4.dp) {
            Box(contentAlignment = Alignment.Center) { ControlGlyph(control, Color.White, 19.dp) }
        }
    }

    @Composable
    private fun ControlGlyph(control: Control, color: Color, glyphSize: Dp = 22.dp) {
        Canvas(Modifier.size(glyphSize)) {
            val w = size.width
            val h = size.height
            val stroke = w / 10f
            fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(color,
                Offset(x1 * w, y1 * h), Offset(x2 * w, y2 * h), stroke, StrokeCap.Round)
            when (control) {
                Control.LOCATION -> {
                    drawCircle(color, w * .31f, style = Stroke(stroke))
                    drawCircle(color, w * .11f)
                    line(.5f, 0f, .5f, .16f); line(.5f, .84f, .5f, 1f)
                    line(0f, .5f, .16f, .5f); line(.84f, .5f, 1f, .5f)
                }
                Control.SEARCH -> {
                    drawCircle(color, w * .3f, Offset(w * .42f, h * .42f), style = Stroke(stroke))
                    line(.65f, .65f, .95f, .95f)
                }
                Control.OVERVIEW -> {
                    line(.2f, .2f, .2f, .5f); line(.2f, .5f, .8f, .5f); line(.8f, .5f, .8f, .8f)
                    drawCircle(color, w * .13f, Offset(w * .2f, h * .15f), style = Stroke(stroke))
                    drawCircle(color, w * .13f, Offset(w * .8f, h * .85f), style = Stroke(stroke))
                }
                Control.MIC -> {
                    drawRoundRect(color, Offset(w * .34f, 0f), Size(w * .32f, h * .6f),
                        androidx.compose.ui.geometry.CornerRadius(w * .16f))
                    drawArc(color, 0f, 180f, false, Offset(w * .18f, h * .22f), Size(w * .64f, h * .54f),
                        style = Stroke(stroke, cap = StrokeCap.Round))
                    line(.5f, .76f, .5f, .96f)
                }
                Control.PLACE -> {
                    // A small shop front: awning and door.
                    drawRoundRect(color, Offset(w * .14f, h * .42f), Size(w * .72f, h * .5f),
                        androidx.compose.ui.geometry.CornerRadius(w * .06f), style = Stroke(stroke))
                    line(.08f, .3f, .92f, .3f); line(.08f, .3f, .18f, .12f)
                    line(.92f, .3f, .82f, .12f); line(.18f, .12f, .82f, .12f)
                    line(.5f, .62f, .5f, .9f)
                }
                Control.STAR -> {
                    val star = Path()
                    for (i in 0 until 10) {
                        val radius = if (i % 2 == 0) .48f else .2f
                        val angle = Math.toRadians(-90.0 + i * 36.0)
                        val x = w * (.5f + radius * kotlin.math.cos(angle).toFloat())
                        val y = h * (.52f + radius * kotlin.math.sin(angle).toFloat())
                        if (i == 0) star.moveTo(x, y) else star.lineTo(x, y)
                    }
                    star.close()
                    drawPath(star, color)
                }
                Control.CLOSED -> {
                    drawCircle(color, w * .42f, style = Stroke(stroke))
                    line(.27f, .5f, .73f, .5f)
                }
                Control.PASTE -> {
                    drawRoundRect(color, Offset(w * .2f, h * .14f), Size(w * .6f, h * .8f),
                        androidx.compose.ui.geometry.CornerRadius(w * .08f), style = Stroke(stroke))
                    line(.38f, .1f, .62f, .1f)
                    line(.36f, .45f, .64f, .45f); line(.36f, .66f, .58f, .66f)
                }
                Control.PLUS -> {
                    line(.15f, .5f, .85f, .5f); line(.5f, .15f, .5f, .85f)
                }
                Control.MINUS -> line(.15f, .5f, .85f, .5f)
                Control.REPEAT -> {
                    drawArc(color, -60f, 290f, false, Offset(w * .12f, h * .12f), Size(w * .76f, h * .76f),
                        style = Stroke(stroke, cap = StrokeCap.Round))
                    line(.69f, .17f, .72f, .4f); line(.69f, .17f, .93f, .12f)
                }
                Control.CLEAR -> {
                    line(.15f, .15f, .85f, .85f); line(.85f, .15f, .15f, .85f)
                }
                Control.SWAP -> {
                    line(.32f, .88f, .32f, .12f); line(.32f, .12f, .14f, .32f); line(.32f, .12f, .5f, .32f)
                    line(.68f, .12f, .68f, .88f); line(.68f, .88f, .5f, .68f); line(.68f, .88f, .86f, .68f)
                }
                Control.CLOCK -> {
                    drawCircle(color, w * .42f, style = Stroke(stroke))
                    line(.5f, .5f, .5f, .26f); line(.5f, .5f, .68f, .6f)
                }
                Control.PIN -> {
                    drawCircle(color, w * .27f, Offset(w * .5f, h * .38f), style = Stroke(stroke))
                    line(.3f, .58f, .5f, .95f); line(.7f, .58f, .5f, .95f)
                    drawCircle(color, w * .08f, Offset(w * .5f, h * .38f))
                }
                Control.MORE -> {
                    for (i in 1..3) drawCircle(color, w * .075f, Offset(w * i / 4, h * .5f))
                }
                Control.SOUND, Control.MUTED -> {
                    val p = Path().apply {
                        moveTo(w * .08f, h * .35f); lineTo(w * .28f, h * .35f)
                        lineTo(w * .52f, h * .12f); lineTo(w * .52f, h * .88f)
                        lineTo(w * .28f, h * .65f); lineTo(w * .08f, h * .65f); close()
                    }
                    drawPath(p, color)
                    if (control == Control.MUTED) {
                        line(.69f, .33f, .96f, .67f); line(.96f, .33f, .69f, .67f)
                    } else {
                        drawArc(color, -60f, 120f, false, Offset(w * .41f, h * .2f), Size(w * .4f, h * .6f),
                            style = Stroke(stroke, cap = StrokeCap.Round))
                        drawArc(color, -60f, 120f, false, Offset(w * .35f, h * .02f), Size(w * .65f, h * .96f),
                            style = Stroke(stroke, cap = StrokeCap.Round))
                    }
                }
            }
        }
    }

}

/** "5 min ago", "3 h ago", "2 days ago". */
private fun timeAgo(millis: Long): String {
    val minutes = (System.currentTimeMillis() - millis) / 60_000
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 48 * 60 -> "${minutes / 60} h ago"
        else -> "${minutes / (24 * 60)} days ago"
    }
}

/** Route line width by zoom: at 10, 14, 17 and 20. */
private fun lineWidth(z10: Double, z14: Double, z17: Double, z20: Double): Expression = Expression.interpolate {
    exponential { literal(1.5) }
    zoom()
    stop { literal(10.0); literal(z10) }
    stop { literal(14.0); literal(z14) }
    stop { literal(17.0); literal(z17) }
    stop { literal(20.0); literal(z20) }
}

/** Compass direction from [a] to [b], in degrees. */
private fun bearingBetween(a: Point, b: Point): Double {
    val lat1 = Math.toRadians(a.latitude())
    val lat2 = Math.toRadians(b.latitude())
    val dLon = Math.toRadians(b.longitude() - a.longitude())
    val y = sin(dLon) * cos(lat2)
    val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
    return Math.toDegrees(atan2(y, x)).mod(360.0)
}

/** The shortest turn from [from] to [to], between -180 and 180 degrees. */
/** How many zoom levels further out the floating window follows the rider. */
private const val PIP_ZOOM_OUT = 1.0

private fun angleBetween(from: Double, to: Double): Double = ((to - from + 540.0).mod(360.0)) - 180.0

/** Zoom-based size curve for the maneuver arrow, the same shape the Mapbox SDK uses. */
private fun arrowScale(atZoom10: Double, atZoom22: Double): Expression = Expression.interpolate {
    exponential { literal(1.5) }
    zoom()
    stop { literal(10.0); literal(atZoom10) }
    stop { literal(22.0); literal(atZoom22) }
}

private enum class Control { LOCATION, OVERVIEW, MORE, SEARCH, SOUND, MUTED, MIC, CLEAR, SWAP, CLOCK, PIN, PLUS, MINUS, REPEAT, PASTE, CLOSED, STAR, PLACE }
private val Ink = Color(0xFF151B22)
private val Blue = Color(0xFF1676EA)
private val Amber = Color(0xFFFFC46B)
const val ACTION_PASTE_AND_GO = "com.example.ridernav.PASTE_AND_GO"
/**
 * Both map styles already carry Mapbox's street data in their "composite" source, so RiderNav's
 * own layers (house numbers, restaurants, cycle tracks) reuse it instead of loading it again.
 */
private const val DETAILS_SOURCE = "composite"
private const val BUILDING_SOURCE = "rider-destination-building-source"
private const val CLOSURES_SOURCE = "rider-closures-source"
private const val ENTRANCE_SOURCE = "rider-entrance-source"
private const val LAST_BIT_SOURCE = "rider-last-bit-source"
private const val CROSS_SOURCE = "rider-cross-source"
/** How long recentering and overview moves take. */
private const val GLIDE_MILLIS = 900L
/** How far ahead on the route the camera looks to choose its direction. */
private const val CAMERA_LOOK_AHEAD_METERS = 20.0
/** How far ahead on the route the position arrow points; shorter, so it still turns at real corners. */
private const val ARROW_LOOK_AHEAD_METERS = 15.0
private const val CLOSURES_LAYER = "rider-closures"
private const val ROUTE_LABELS_SOURCE = "rider-route-labels-source"
private const val ROUTE_LABELS_LAYER = "rider-route-labels"
private val Muted = Color(0xFF6B7783)
private val FieldGrey = Color(0xFFF1F4F7)
private val StartGreen = Color(0xFF237A4A)
private val EndRed = Color(0xFFD63C39)
