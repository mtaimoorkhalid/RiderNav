package com.example.ridernav.map

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.os.SystemClock
import android.view.animation.LinearInterpolator
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.example.ridernav.RiderViewModel
import com.example.ridernav.navigation.distanceBetween
import com.example.ridernav.navigation.formatDistance
import com.example.ridernav.navigation.ClosedPaths
import com.example.ridernav.navigation.RouteGeometry
import com.example.ridernav.navigation.TravelDirection
import com.example.ridernav.navigation.angleBetween
import com.example.ridernav.navigation.bearingBetween
import com.example.ridernav.navigation.routeSummary
import com.mapbox.android.gestures.MoveGestureDetector
import com.mapbox.android.gestures.RotateGestureDetector
import com.mapbox.android.gestures.StandardScaleGestureDetector
import com.mapbox.common.Cancelable
import com.mapbox.geojson.Feature
import com.mapbox.geojson.FeatureCollection
import com.mapbox.geojson.LineString
import com.mapbox.geojson.MultiPolygon
import com.mapbox.geojson.Point
import com.mapbox.geojson.Polygon
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.ImageHolder
import com.mapbox.maps.MapView
import com.mapbox.maps.RenderedQueryGeometry
import com.mapbox.maps.RenderedQueryOptions
import com.mapbox.maps.ScreenBox
import com.mapbox.maps.ScreenCoordinate
import com.mapbox.maps.extension.style.sources.generated.GeoJsonSource
import com.mapbox.maps.extension.style.sources.getSourceAs
import com.mapbox.maps.extension.style.style
import com.mapbox.maps.plugin.LocationPuck2D
import com.mapbox.maps.plugin.PuckBearing
import com.mapbox.maps.plugin.animation.MapAnimationOptions
import com.mapbox.maps.plugin.animation.camera
import com.mapbox.maps.plugin.annotation.annotations
import com.mapbox.maps.plugin.annotation.generated.CircleAnnotationManager
import com.mapbox.maps.plugin.annotation.generated.CircleAnnotationOptions
import com.mapbox.maps.plugin.annotation.generated.createCircleAnnotationManager
import com.mapbox.maps.plugin.attribution.attribution
import com.mapbox.maps.plugin.compass.compass
import com.mapbox.maps.plugin.gestures.OnMapClickListener
import com.mapbox.maps.plugin.gestures.OnMoveListener
import com.mapbox.maps.plugin.gestures.OnRotateListener
import com.mapbox.maps.plugin.gestures.OnScaleListener
import com.mapbox.maps.plugin.gestures.gestures
import com.mapbox.maps.plugin.locationcomponent.LocationProvider
import com.mapbox.maps.plugin.locationcomponent.OnIndicatorBearingChangedListener
import com.mapbox.maps.plugin.locationcomponent.OnIndicatorPositionChangedListener
import com.mapbox.maps.plugin.locationcomponent.location
import com.mapbox.maps.plugin.logo.logo
import com.mapbox.maps.plugin.scalebar.scalebar
import com.mapbox.navigation.base.trip.model.RouteProgress
import com.mapbox.navigation.base.trip.model.RouteProgressState
import com.mapbox.navigation.ui.maps.location.NavigationLocationProvider
import com.mapbox.navigation.ui.maps.route.arrow.api.MapboxRouteArrowApi
import com.mapbox.navigation.ui.maps.route.arrow.api.MapboxRouteArrowView
import com.mapbox.navigation.ui.maps.route.line.api.MapboxRouteLineApi
import com.mapbox.navigation.ui.maps.route.line.api.MapboxRouteLineView
import com.mapbox.navigation.ui.maps.route.line.model.MapboxRouteLineApiOptions
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** The map: its style, everything RiderNav draws on it, and the camera that follows the rider. */
class RiderMap(private val activity: ComponentActivity, private val model: RiderViewModel) {
    private val map = MapView(activity)
    val view: MapView get() = map
    var styleReady by mutableStateOf(false)
        private set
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
    private var topOverlayPixels = 0
    private var bottomOverlayPixels = 0
    private var nightMap: Boolean? = null
    private var idleWatch: Cancelable? = null
    private var highlightedFor: Point? = null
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
    private var entranceFor: Point? = null
    private var lastBitFor: Pair<Point, Point>? = null
    /** A closed path the rider tapped on the map, waiting for "open again?". */
    var tappedClosure by mutableStateOf<ClosedPaths.Closure?>(null)
    private val mapClickListener = OnMapClickListener { point ->
        if (!styleReady) return@OnMapClickListener false
        val pixel = map.mapboxMap.pixelForCoordinate(point)
        val reach = 14.0 * activity.resources.displayMetrics.density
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
                    (18 * activity.resources.displayMetrics.density)) { closest ->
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

    /** True while the app is on screen; drawing and following pause when it is not. */
    var screenVisible by mutableStateOf(false)
        private set
    /** Set while RiderNav runs as a small floating window, which follows from further out. */
    var floating = false

    init {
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
    }

    fun onStart() {
        screenVisible = true
        map.location.addOnIndicatorPositionChangedListener(positionListener)
        map.location.addOnIndicatorBearingChangedListener(bearingListener)
        enableMapLocation()
    }

    fun onStop() {
        screenVisible = false
        lastAppliedLocationRevision = -1L
        lastLocationAnimationAt = 0L
        map.location.removeOnIndicatorPositionChangedListener(positionListener)
        map.location.removeOnIndicatorBearingChangedListener(bearingListener)
    }

    /** MapView's lifecycle plugin owns its own cleanup. */
    fun onDestroy() {
        cameraSerial++
        map.gestures.removeOnMoveListener(moveListener)
        map.gestures.removeOnScaleListener(scaleListener)
        map.gestures.removeOnRotateListener(rotateListener)
        map.gestures.removeOnMapClickListener(mapClickListener)
        map.location.removeOnIndicatorPositionChangedListener(positionListener)
        map.location.removeOnIndicatorBearingChangedListener(bearingListener)
        routeArrowApi.clearArrows()
        idleWatch?.cancel()
    }

    /** The first GPS fix centres the map once, unless a route is already shown. */
    fun centerOnFirstFix() {
        if (initiallyCentered || model.currentPoint == null) return
        initiallyCentered = true
        if (model.chosenRoute == null) centerHere()
    }

    fun showRouteProgress(progress: RouteProgress) {
        routeLineApi.updateWithRouteProgress(progress) { result ->
            map.mapboxMap.style?.let { routeLineView?.renderRouteLineUpdate(it, result) }
        }
    }

    /** Keeps the logo, compass and camera clear of the cards over the map. */
    fun setOverlays(top: Int, bottom: Int, gap: Float, compassRight: Float) {
        topOverlayPixels = top
        bottomOverlayPixels = bottom
        if (!styleReady || !screenVisible) return
        map.logo.updateSettings { marginBottom = bottom + gap }
        map.attribution.updateSettings { marginBottom = bottom + gap }
        map.compass.updateSettings {
            marginTop = top + gap
            marginRight = compassRight
        }
        // While following, the per-frame follow already picks up the new layout.
        if (!model.active && model.chosenRoute != null) fitRoute()
    }

    /** Loads the day or night map with RiderNav's own layers, then rebuilds what is drawn on it. */
    fun loadMapStyle(night: Boolean) {
        if (nightMap == night) return
        nightMap = night
        styleReady = false
        highlightedFor = null
        markers?.let { map.annotations.removeAnnotationManager(it) }
        routeLineView = null
        markers = null
        routeArrowView = null
        map.mapboxMap.loadStyle(riderStyle(night)) { loadedStyle ->
            if (nightMap != night) return@loadStyle
            val views = addRiderLayers(loadedStyle, night, activity)
            entranceFor = null
            routeLineView = views.routeLine
            routeArrowView = views.arrow
            markers = map.annotations.createCircleAnnotationManager()
            map.location.locationPuck = LocationPuck2D(topImage = ImageHolder.from(locationArrow(activity.resources.displayMetrics.density)))
            map.scalebar.updateSettings { enabled = false }
            styleReady = true
            enableMapLocation()
        }
    }

    fun drawClosures() {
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
    fun highlightEntrance() {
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
        val reach = 80.0 * activity.resources.displayMetrics.density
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
    fun highlightDestinationBuilding() {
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
        val reach = 4.0 * activity.resources.displayMetrics.density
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

    @SuppressLint("MissingPermission")
    fun enableMapLocation() {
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

    private fun routePoints(): List<Point> = model.chosenRoute?.directionsRoute?.geometry()?.let {
        runCatching { LineString.fromPolyline(it, 6).coordinates() }.getOrDefault(emptyList())
    }.orEmpty()

    fun drawRoute() {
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
    fun drawCrossHere() {
        val source = map.mapboxMap.style?.getSourceAs<GeoJsonSource>(CROSS_SOURCE) ?: return
        val cross = model.crossHere
        source.featureCollection(FeatureCollection.fromFeatures(if (cross == null) emptyList() else listOf(
            Feature.fromGeometry(LineString.fromLngLats(cross.walk)),
            Feature.fromGeometry(cross.crossing).apply {
                addStringProperty("label", "Cross here \u00b7 saves ${model.savedMinutes(cross)} min")
            }
        )))
    }

    fun drawLastBit() {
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
        activity.lifecycleScope.launch {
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

    fun drawMarkers() {
        markers?.deleteAll()
        model.destination?.pin?.let { addMarker(it, "#D63C39") }
        if (!model.fromGps) model.fromAddress?.point?.let { addMarker(it, "#237A4A") }
    }

    private fun addMarker(point: Point, color: String) {
        markers?.create(CircleAnnotationOptions().withPoint(point).withCircleRadius(9.0)
            .withCircleColor(color).withCircleStrokeColor("#FFFFFF").withCircleStrokeWidth(3.0))
    }

    fun fitRoute() {
        val points = routePoints()
        if (points.isEmpty()) return
        val serial = ++cameraSerial
        map.mapboxMap.cameraForCoordinates(
            points, CameraOptions.Builder().bearing(0.0).pitch(0.0)
                .padding(EdgeInsets(0.0, 0.0, 0.0, 0.0)).build(),
            overlayInsets(), 17.0, null
        ) { camera ->
            if (serial == cameraSerial && screenVisible && !activity.isDestroyed) {
                stopGlide()
                map.camera.easeTo(camera, MapAnimationOptions.mapAnimationOptions { duration(GLIDE_MILLIS) })
            }
        }
    }

    private fun overlayInsets(): EdgeInsets {
        val unit = activity.resources.displayMetrics.density.toDouble()
        val limit = (map.height.coerceAtLeast(1) * 0.35)
        return EdgeInsets(
            (topOverlayPixels + 24 * unit).coerceAtMost(limit), 20 * unit,
            (bottomOverlayPixels + 56 * unit).coerceAtMost(limit), 72 * unit
        )
    }

    fun updateAnimatedLocation() {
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
    private fun followZoom(): Double = model.followZoom - if (floating) PIP_ZOOM_OUT else 0.0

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
        val unit = activity.resources.displayMetrics.density.toDouble()
        val height = map.height.coerceAtLeast(1).toDouble()
        return EdgeInsets(maxOf(topOverlayPixels + 16 * unit, height * 0.42), 0.0,
            bottomOverlayPixels + 16 * unit, 0.0)
    }

    fun drawManeuverArrow() {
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

    fun centerHere() {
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

    fun zoom(delta: Double) {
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
}

/** How long recentering and overview moves take. */
private const val GLIDE_MILLIS = 900L
/** How far ahead on the route the camera looks to choose its direction. */
private const val CAMERA_LOOK_AHEAD_METERS = 20.0
/** How far ahead on the route the position arrow points; shorter, so it still turns at real corners. */
private const val ARROW_LOOK_AHEAD_METERS = 15.0
/** How many zoom levels further out the floating window follows the rider. */
private const val PIP_ZOOM_OUT = 1.0
