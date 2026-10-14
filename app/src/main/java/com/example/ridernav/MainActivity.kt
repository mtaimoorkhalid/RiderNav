package com.example.ridernav

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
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
import com.mapbox.android.gestures.MoveGestureDetector
import com.mapbox.android.gestures.RotateGestureDetector
import com.mapbox.android.gestures.StandardScaleGestureDetector
import com.mapbox.geojson.LineString
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.ImageHolder
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.MapView
import com.mapbox.maps.Style
import com.mapbox.maps.extension.style.expressions.generated.Expression
import com.mapbox.maps.extension.style.image.image
import com.mapbox.maps.extension.style.layers.generated.symbolLayer
import com.mapbox.maps.extension.style.layers.generated.SymbolLayer
import com.mapbox.maps.extension.style.layers.getLayerAs
import com.mapbox.maps.extension.style.layers.properties.generated.TextAnchor
import com.mapbox.maps.extension.style.layers.properties.generated.Visibility
import com.mapbox.maps.extension.style.sources.generated.vectorSource
import com.mapbox.maps.extension.style.style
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
import com.mapbox.navigation.ui.maps.location.NavigationLocationProvider
import com.mapbox.navigation.base.trip.model.RouteProgressState
import com.mapbox.navigation.ui.maps.route.arrow.api.MapboxRouteArrowApi
import com.mapbox.navigation.ui.maps.route.arrow.api.MapboxRouteArrowView
import com.mapbox.navigation.ui.maps.route.arrow.model.RouteArrowOptions
import java.util.Locale

class MainActivity : ComponentActivity() {
    private lateinit var model: RiderViewModel
    private lateinit var map: MapView
    private var styleReady by mutableStateOf(false)
    private var screenVisible by mutableStateOf(false)
    private var defaultLocationProvider: LocationProvider? = null
    private var navigationLocationProvider = NavigationLocationProvider()
    private var usingNavigationSource = false
    private var renderedPoint: Point? = null
    private var renderedBearing: Double? = null
    private var lastAppliedLocationRevision = -1L
    private var lastLocationAnimationAt = 0L
    private val routeArrowApi = MapboxRouteArrowApi()
    private var routeArrowView: MapboxRouteArrowView? = null
    private var lines: PolylineAnnotationManager? = null
    private var markers: CircleAnnotationManager? = null
    private var cameraSerial = 0L
    private var initiallyCentered = false
    private var waitingToStart = false
    private var notificationAsked = false
    private var dictationField: AddressField? = null
    private var topOverlayPixels = 0
    private var bottomOverlayPixels = 0

    private val positionListener = OnIndicatorPositionChangedListener { point ->
        renderedPoint = point
        if (model.active) {
            // This callback receives the animated puck position on every rendering frame.
            // Following that position keeps the camera and puck aligned through bends.
            if (model.following && screenVisible) followRenderedPosition()
        } else model.onMapPosition(point)
    }
    private val bearingListener = OnIndicatorBearingChangedListener { bearing ->
        renderedBearing = bearing
        if (model.active && model.following && screenVisible) followRenderedPosition()
    }
    private val moveListener = object : OnMoveListener {
        override fun onMoveBegin(detector: MoveGestureDetector) {
            cameraSerial++
            model.userMovedMap()
        }
        override fun onMove(detector: MoveGestureDetector): Boolean = false
        override fun onMoveEnd(detector: MoveGestureDetector) {}
    }
    private val scaleListener = object : OnScaleListener {
        override fun onScaleBegin(detector: StandardScaleGestureDetector) {
            cameraSerial++
            model.userMovedMap()
        }
        override fun onScale(detector: StandardScaleGestureDetector) {}
        override fun onScaleEnd(detector: StandardScaleGestureDetector) {}
    }
    private val rotateListener = object : OnRotateListener {
        override fun onRotateBegin(detector: RotateGestureDetector) {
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
        }
    }
    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { model.start() }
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
        map.mapboxMap.loadStyle(style(Style.MAPBOX_STREETS) {
            +vectorSource("rider-street-details") { url("mapbox://mapbox.mapbox-streets-v8") }
            +image("rider-food-icon", foodIcon())
            +symbolLayer("rider-house-numbers", "rider-street-details") {
                sourceLayer("housenum_label")
                minZoom(16.5)
                textField(Expression.get("house_num"))
                textSize(12.0)
                textColor("#526273")
                textHaloColor("#FFFFFF")
                textHaloWidth(1.2)
                textPadding(2.0)
                textAllowOverlap(false)
            }
            +symbolLayer("rider-food-labels", "rider-street-details") {
                sourceLayer("poi_label")
                minZoom(15.0)
                filter(Expression.eq(Expression.get("class"), Expression.literal("food_and_drink")))
                textField(Expression.get("name"))
                textSize(13.0)
                textColor("#9B5413")
                textHaloColor("#FFFFFF")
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
            // Use one house-number layer and one set of food labels, avoiding duplicates.
            loadedStyle.getLayerAs<SymbolLayer>("housenum-label")?.visibility(Visibility.NONE)
            loadedStyle.getLayerAs<SymbolLayer>("poi-label")?.let { poi ->
                val notFood = Expression.neq(Expression.get("class"), Expression.literal("food_and_drink"))
                val previous = poi.filter
                poi.filter(if (previous == null) notFood else Expression.all(previous, notFood))
            }
            val routeBelow = if (loadedStyle.getLayerAs<SymbolLayer>("road-label") != null)
                "road-label" else "rider-house-numbers"
            lines = map.annotations.createPolylineAnnotationManager(
                annotationConfig = AnnotationConfig(belowLayerId = routeBelow, layerId = "rider-route-line")
            )
            @Suppress("DEPRECATION")
            val arrowOptions = RouteArrowOptions.Builder(this)
                .withAboveLayerId("rider-route-line")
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
            styleReady = true
            map.scalebar.updateSettings { enabled = false }
            enableMapLocation()
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (model.searchField != null) model.dismissSearch()
                else if (model.active) moveTaskToBack(true)
                else finish()
            }
        })
        setContent { MaterialTheme { RiderScreen() } }
        if (!model.hasLocationPermission()) {
            locationPermission.launch(arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION
            ))
        }
    }

    override fun onStart() {
        super.onStart()
        screenVisible = true
        map.location.addOnIndicatorPositionChangedListener(positionListener)
        map.location.addOnIndicatorBearingChangedListener(bearingListener)
        enableMapLocation()
    }
    override fun onStop() {
        screenVisible = false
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
        map.location.removeOnIndicatorPositionChangedListener(positionListener)
        map.location.removeOnIndicatorBearingChangedListener(bearingListener)
        routeArrowApi.clearArrows()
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
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else model.start()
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

    private fun drawRoute() {
        lines?.deleteAll()
        val points = routePoints()
        if (points.size >= 2) {
            lines?.create(PolylineAnnotationOptions()
                .withPoints(points).withLineColor("#D5EFFF").withLineWidth(10.0))
            lines?.create(PolylineAnnotationOptions()
                .withPoints(points).withLineColor("#1676EA").withLineWidth(6.5))
        }
    }
    private fun drawMarkers() {
        markers?.deleteAll()
        model.destination?.point?.let { addMarker(it, "#D63C39") }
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
            if (serial == cameraSerial && screenVisible && !isDestroyed) map.mapboxMap.setCamera(camera)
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
        navigationLocationProvider.changePosition(
            location = result.enhancedLocation,
            keyPoints = result.keyPoints,
            latLngTransitionOptions = transition,
            bearingTransitionOptions = transition
        )
    }
    private fun followRenderedPosition() {
        val point = renderedPoint ?: return
        if (!model.active || !model.following || !screenVisible || !styleReady) return
        // Keep the current zoom, pitch and padding; only follow the rendered puck.
        // These small per-frame camera changes replace jumps to each raw target fix.
        map.mapboxMap.setCamera(CameraOptions.Builder().center(point)
            .bearing(renderedBearing ?: map.mapboxMap.cameraState.bearing).build())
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
        val point = (if (model.active) renderedPoint else null) ?: model.currentPoint ?: return
        cameraSerial++
        map.mapboxMap.setCamera(CameraOptions.Builder().center(point)
            .zoom(if (model.active) 18.0 else 16.5)
            .bearing(if (model.active) renderedBearing ?: model.matcher?.enhancedLocation?.bearing ?: 0.0 else 0.0)
            .pitch(if (model.active) 40.0 else 0.0).padding(overlayInsets()).build())
    }
    private fun zoom(delta: Double) {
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
        var topHeight by remember { mutableIntStateOf(0) }
        var bottomHeight by remember { mutableIntStateOf(0) }
        val density = LocalDensity.current
        val bottomDp = with(density) { bottomHeight.toDp() }
        LaunchedEffect(model.active, styleReady, screenVisible) {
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
            if (styleReady && screenVisible) drawManeuverArrow()
        }
        LaunchedEffect(model.destination, model.fromAddress, model.fromGps, styleReady, screenVisible) {
            if (styleReady && screenVisible) drawMarkers()
        }
        LaunchedEffect(model.cameraCommand, styleReady, screenVisible) {
            if (styleReady && screenVisible && model.cameraCommand > 0) {
                if (model.wantOverview) fitRoute() else centerHere()
            }
        }
        LaunchedEffect(topHeight, bottomHeight, styleReady, screenVisible) {
            topOverlayPixels = topHeight
            bottomOverlayPixels = bottomHeight
            if (styleReady && screenVisible) {
                val gap = with(density) { 8.dp.toPx() }
                map.logo.updateSettings { marginBottom = bottomHeight + gap }
                map.attribution.updateSettings { marginBottom = bottomHeight + gap }
                map.compass.updateSettings { marginTop = topHeight + gap }
                if (model.active && model.following) centerHere()
                else if (!model.active && model.chosenRoute != null) fitRoute()
            }
        }
        Surface(Modifier.fillMaxSize(), color = Color(0xFFE9EEF2)) {
            // The map fills the entire usable screen. Every card floats over it.
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
                val landscape = maxWidth > maxHeight
                val cardWidth = if (landscape) Modifier.widthIn(max = 360.dp) else Modifier.fillMaxWidth()
                AndroidView(factory = { map }, modifier = Modifier.matchParentSize())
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
                    MapControl("More controls", Control.MORE, { more = true })
                    MapControl(if (model.active) "Follow my position" else "My location", Control.LOCATION,
                        model::recenter, highlighted = model.following)
                }
                if (!landscape) MapControl(if (model.voiceEnabled) "Mute voice" else "Enable voice",
                    if (model.voiceEnabled) Control.SOUND else Control.MUTED, model::toggleVoice,
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = bottomDp + 38.dp))
                Surface(modifier = cardWidth.align(Alignment.BottomStart)
                    .onSizeChanged { bottomHeight = it.height },
                    shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                    color = Ink, contentColor = Color.White, shadowElevation = 8.dp) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = if (model.active) 7.dp else 10.dp)) {
                        if (model.destination != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                                    // Never truncate the destination street or house number.
                                    Text(model.destination!!.streetAddress, fontSize = if (model.active) 16.sp else 18.sp,
                                        lineHeight = 20.sp, fontWeight = FontWeight.Bold)
                                    val summary = if (model.active) listOf(model.guidance.remaining,
                                        model.guidance.eta).filter { it.isNotBlank() }.joinToString(" · ")
                                    else model.chosenRoute?.let { routeSummary(it) }.orEmpty()
                                    if (summary.isNotBlank()) Text(summary, fontSize = 13.sp,
                                        color = Color(0xFFCED6DE), modifier = Modifier.padding(top = 1.dp))
                                }
                                if (model.active) Button(onClick = { model.stop() },
                                    modifier = Modifier.height(36.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5A50), contentColor = Color.White),
                                    shape = RoundedCornerShape(18.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                                    Text("Stop", fontWeight = FontWeight.Bold)
                                }
                            }
                        } else {
                            Text("Ready to ride", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Text("Choose a destination above", fontSize = 13.sp, color = Color(0xFFCED6DE))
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
                        if (!model.active && model.destination != null) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (model.canStart) Button(onClick = ::requestStart, modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(containerColor = Blue),
                                    contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Start navigation") }
                                else Button(onClick = { if (model.canFindRoute) model.findRoutes() else editing = true },
                                    modifier = Modifier.weight(1f), enabled = !model.routing,
                                    colors = ButtonDefaults.buttonColors(containerColor = Blue)) {
                                    Text(if (model.routing) "Finding route…" else "Find route")
                                }
                                TextButton(onClick = { editing = true }) { Text("Edit", color = Color.White) }
                            }
                        }
                    }
                }
            }
        }
        if (editing && !model.active) {
            val close = { editing = false; model.dismissSearch() }
            ModalBottomSheet(onDismissRequest = close,
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Color.White, contentColor = Ink) {
                AddressEditor(onFind = { close(); model.findRoutes() }, onClose = close)
            }
        }
        if (more) {
            ModalBottomSheet(onDismissRequest = { more = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Color.White, contentColor = Ink) {
                MapControlsSheet(close = { more = false })
            }
        }
    }

    @Composable
    private fun MapControlsSheet(close: () -> Unit) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Map", Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = close) { Text("Close", color = Blue) }
            }
            // Current turn, or where the route goes
            if (model.active || model.destination != null) {
                Surface(shape = RoundedCornerShape(16.dp), color = FieldGrey, modifier = Modifier.fillMaxWidth()) {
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
                    }
                }
            }
            // Zoom
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ControlTile("Zoom out", null, Control.MINUS, Modifier.weight(1f)) { zoom(-1.0) }
                ControlTile("Zoom in", null, Control.PLUS, Modifier.weight(1f)) { zoom(1.0) }
            }
            // Voice, location and overview have their own buttons on the map, so they are not repeated here.
            if (model.active) ControlTile("Repeat turn",
                if (model.voiceEnabled) "Say the next instruction again" else "Turn voice on to use this",
                Control.REPEAT, Modifier.fillMaxWidth(), enabled = model.voiceEnabled) {
                model.repeatInstruction(); close()
            }
            if (model.active) {
                Button(onClick = { model.stop(); close() }, modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5A50), contentColor = Color.White)) {
                    Text("Stop navigation", fontWeight = FontWeight.Bold)
                }
            } else if (model.destination != null) {
                OutlinedButton(onClick = { model.clearRoute(); close() }, modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(24.dp)) {
                    Text("Clear route", color = EndRed, fontWeight = FontWeight.SemiBold)
                }
            }
            // Only show voice problems, such as a missing English voice.
            if (model.voiceStatus !in setOf("Voice ready", "Preparing voice…"))
                Text(model.voiceStatus, fontSize = 12.sp, color = Muted)
        }
    }

    @Composable
    private fun ControlTile(title: String, subtitle: String?, icon: Control, modifier: Modifier = Modifier,
                            selected: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
        val content = when {
            !enabled -> Color(0xFFA9B3BD)
            selected -> Color.White
            else -> Ink
        }
        Surface(onClick = onClick, enabled = enabled, modifier = modifier.height(64.dp),
            shape = RoundedCornerShape(16.dp), color = if (selected) Blue else FieldGrey, contentColor = content) {
            Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                ControlGlyph(icon, content, 20.dp)
                Column(Modifier.padding(start = 12.dp)) {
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
                                Suggestion(Control.PIN, address.streetAddress, address.locality) {
                                    model.chooseAddress(field, address)
                                    next()
                                }
                            }
                        }
                    }
                    !chosen && model.recents.isNotEmpty() -> {
                        Text("Recent", Modifier.padding(start = 4.dp, top = 8.dp, bottom = 4.dp),
                            fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Muted)
                        model.recents.forEach { address ->
                            Suggestion(Control.CLOCK, address.streetAddress, address.locality) {
                                model.chooseAddress(field, address)
                                next()
                            }
                        }
                    }
                    !chosen -> Text("Type a street and house number, or tap the microphone and say it.",
                        Modifier.padding(12.dp), color = Muted)
                }
            }
            Button(onClick = { keyboard?.hide(); onFind() }, enabled = model.canFindRoute,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).height(52.dp),
                shape = RoundedCornerShape(26.dp), colors = ButtonDefaults.buttonColors(containerColor = Blue)) {
                Text("Show cycling routes", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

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
    private fun Suggestion(icon: Control, title: String, subtitle: String, tint: Color = Ink, onClick: () -> Unit) {
        Surface(onClick = onClick, color = Color.Transparent, shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()) {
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
    private fun MapControl(label: String, control: Control, click: () -> Unit,
                           modifier: Modifier = Modifier, highlighted: Boolean = false) {
        Surface(onClick = click, modifier = modifier.size(42.dp).semantics { contentDescription = label },
            shape = CircleShape, color = if (highlighted) Blue else Ink,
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

/** Zoom-based size curve for the maneuver arrow, the same shape the Mapbox SDK uses. */
private fun arrowScale(atZoom10: Double, atZoom22: Double): Expression = Expression.interpolate {
    exponential { literal(1.5) }
    zoom()
    stop { literal(10.0); literal(atZoom10) }
    stop { literal(22.0); literal(atZoom22) }
}

private enum class Control { LOCATION, OVERVIEW, MORE, SEARCH, SOUND, MUTED, MIC, CLEAR, SWAP, CLOCK, PIN, PLUS, MINUS, REPEAT }
private val Ink = Color(0xFF151B22)
private val Blue = Color(0xFF1676EA)
private val Muted = Color(0xFF6B7783)
private val FieldGrey = Color(0xFFF1F4F7)
private val StartGreen = Color(0xFF237A4A)
private val EndRed = Color(0xFFD63C39)
