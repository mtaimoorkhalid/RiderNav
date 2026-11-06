// The practice ride uses Mapbox's route replay, which Mapbox marks as a preview API.
@file:OptIn(com.mapbox.navigation.base.ExperimentalPreviewMapboxNavigationAPI::class)

package com.example.ridernav

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location as AndroidLocation
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import com.mapbox.common.MapboxOptions
import com.mapbox.common.location.Location
import com.mapbox.geojson.LineString
import com.mapbox.geojson.Point
import com.mapbox.navigation.core.routealternatives.AlternativeRouteMetadata
import com.mapbox.navigation.base.options.NavigationOptions
import com.mapbox.navigation.base.route.NavigationRoute
import com.mapbox.navigation.base.trip.model.RouteProgress
import com.mapbox.navigation.base.trip.model.RouteProgressState
import com.mapbox.navigation.core.MapboxNavigationProvider
import com.mapbox.navigation.core.directions.session.RoutesExtra
import com.mapbox.navigation.core.directions.session.RoutesObserver
import com.mapbox.navigation.core.replay.route.ReplayRouteOptions
import com.mapbox.navigation.core.replay.route.ReplayRouteSession
import com.mapbox.navigation.core.replay.route.ReplayRouteSessionOptions
import com.mapbox.navigation.core.trip.session.LocationMatcherResult
import com.mapbox.navigation.core.trip.session.LocationObserver
import com.mapbox.navigation.core.trip.session.RouteProgressObserver
import com.mapbox.navigation.core.trip.session.VoiceInstructionsObserver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

enum class MapTheme { AUTO, DAY, NIGHT }

data class RiderGuidance(
    val instruction: String = "Starting guidance…",
    val road: String = "",
    val sign: TurnSign = TurnSign(),
    val turnDistance: String = "",
    val thenRoad: String = "",
    val thenSign: TurnSign? = null,
    val remaining: String = "",
    val eta: String = ""
)

class RiderViewModel(application: Application) : AndroidViewModel(application) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val token = application.getString(R.string.mapbox_access_token).trim()
    private val navigation = run {
        MapboxOptions.accessToken = token
        MapboxNavigationProvider.create(NavigationOptions.Builder(application).build())
    }
    private val planner = BikeRoutePlanner(navigation)
    private val buzzer = TurnBuzzer(application)
    private val addresses = AddressSearch(token, application)
    private val trackMap = CycleTrackMap(token, application)
    private val freshFix = FreshFix(application)
    /** The ride log for learning from the rider. */
    private val recorder = RideRecorder(application, full = BuildConfig.RECORD_RIDES)
    private var arrival: ArrivalDetector? = null
    /** Mapbox's own routes for the current preview, before the cycle-track check changed them. */
    private var plannedRoutes: List<NavigationRoute> = emptyList()
    /** Routes already written to this leg's log, so each is stored once. */
    private val loggedRoutes = HashSet<String>()
    /** Where the current destination came from: shared (another app), typed, or queued. */
    private var addressSource = "typed"
    private var lastProgressState: RouteProgressState? = null
    /** When the last address arrived from another app, for the app log's timings. */
    private var openedAt = 0L
    private fun sinceOpen(): Long? = (System.currentTimeMillis() - openedAt).takeIf { openedAt > 0 && it < 600_000 }
    /** Closes the trip 5 s after arriving, as ✕ would. */
    private val speed = SpeedReading()
    /** The phone's own direction of travel and speed from the last GPS fix. */
    var rawCourse: Double? = null
        private set
    var rawSpeed: Double? = null
        private set
    var rawAt = 0L
        private set
    private var speedTicker: Job? = null
    /** Speed for the bubble during a ride, in whole km/h; null shows "–". */
    var speedKmh by mutableStateOf<Int?>(null)
        private set
    /** Metres left on the ride, for the floating window. */
    var remainingMeters by mutableStateOf<Double?>(null)
        private set
    private val arrivalClose = AutoCloser(scope, ARRIVAL_CLOSE_MILLIS) { if (!active && arrived) clearRoute() }
    /** Reroutes already checked for cycle tracks, so each is only tried once. */
    private val trackChecked = HashSet<String>()
    /** Points RiderNav forced routes through to keep them on cycle tracks. */
    private val trackViaPoints = mutableListOf<Point>()
    private val voice = VoiceGuide(application) { voiceStatus = it }
    private val prefs = application.getSharedPreferences("rider", Context.MODE_PRIVATE)
    private val offline = OfflineMaps(navigation) { offlineState = it }
    private var autoRoutePending = false
    private var autoStartPending = false
    private var practiceOnStart = false
    private var replaySession: ReplayRouteSession? = null
    private var smoothedSpeed = 0.0
    /** Where the rider was when they last touched the map; distance from here triggers auto-follow. */
    private var freeLookAnchor: Point? = null
    private val closures = ClosedPaths.fromJson(prefs.getString("closedPaths", null))
    private var lastAvoidAt = 0L
    private var searchJob: Job? = null
    private var searchSerial = 0L
    private var routeSerial = 0L
    private var requestId: Long? = null
    private var previewOrigin: Point? = null
    private var closed = false
    private var arrivalQueued = false
    private var legIndex = 0
    private var stepIndex = 0
    private var lastSpokenKey = ""

    var fromGps by mutableStateOf(true)
        private set
    var fromQuery by mutableStateOf("")
        private set
    var toQuery by mutableStateOf("")
        private set
    var fromAddress by mutableStateOf<RiderAddress?>(null)
        private set
    var destination by mutableStateOf<RiderAddress?>(null)
        private set
    var searchField by mutableStateOf<AddressField?>(null)
        private set
    var searchResults by mutableStateOf<List<RiderAddress>>(emptyList())
        private set
    var searching by mutableStateOf(false)
        private set
    var searchError by mutableStateOf("")
        private set
    var routing by mutableStateOf(false)
        private set
    var routes by mutableStateOf<List<NavigationRoute>>(emptyList())
        private set
    var selectedIndex by mutableStateOf(0)
        private set
    var active by mutableStateOf(false)
        private set
    var following by mutableStateOf(false)
        private set
    var voiceEnabled by mutableStateOf(prefs.getBoolean("voice", false))
        private set
    var mapTheme by mutableStateOf(runCatching { MapTheme.valueOf(prefs.getString("theme", null)!!) }
        .getOrDefault(MapTheme.AUTO))
        private set
    /** The rider's own zoom preference while following, added to the speed-based zoom. */
    var zoomOffset by mutableStateOf(prefs.getFloat("zoomOffset", 0f).toDouble())
        private set
    /** Metres ridden after the last map touch before the map follows again; 0 turns it off. */
    var autoFollowMeters by mutableStateOf(prefs.getInt("autoFollowMeters", 100))
        private set
    /** Buzz before and at each turn. */
    var vibrateTurns by mutableStateOf(prefs.getBoolean("vibrateTurns", true))
        private set
    /** Keep off gravel and other unpaved paths (for winter). */
    var avoidGravel by mutableStateOf(prefs.getBoolean("avoidGravel", false))
        private set
    /** Paths the rider marked closed today (each expires at midnight unless reopened earlier). */
    var closedList by mutableStateOf(closures.list())
        private set
    val closedCount: Int get() = closedList.size
    /** A marked crossing that skips a loop in the current route, shown on the map. */
    var crossHere by mutableStateOf<CrossHere?>(null)
        private set
    private var crossHereRoute: String? = null
    private var crossHereBuzzed = false
    /** Looking for a way around a closed path. */
    var avoiding by mutableStateOf(false)
        private set
    var offlineState by mutableStateOf<OfflineState>(OfflineState.Checking)
        private set
    /** An address that arrived from another app during a ride, waiting for the rider's choice. */
    var pendingExternal by mutableStateOf<RiderAddress?>(null)
        private set
    /** The stop to go to after this ride arrives. */
    var nextDestination by mutableStateOf<RiderAddress?>(null)
        private set
    /** Bumped to ask the screen to open the address editor, e.g. to pick from shared-address matches. */
    var editorRequest by mutableStateOf(0L)
        private set
    /** A practice ride: the route is ridden by simulated GPS, to test the app at home. */
    var practicing by mutableStateOf(false)
        private set
    /** The ride reached its destination; the bottom bar only offers closing the trip. */
    var arrived by mutableStateOf(false)
        private set
    var practiceSpeed by mutableStateOf(1.0)
        private set
    var voiceStatus by mutableStateOf("Preparing voice…")
        private set
    var status by mutableStateOf(
        if (token.isBlank()) "Mapbox token missing. Add MAPBOX_ACCESS_TOKEN to local.properties."
        else "Enter a destination address, including the house number."
    )
        private set
    var recents by mutableStateOf(RiderAddress.listFromJson(prefs.getString("recents", null)))
        private set
    /** Named places the rider keeps, like "Moped". */
    var savedPlaces by mutableStateOf(SavedPlace.listFromJson(prefs.getString("saved", null)))
        private set
    var guidance by mutableStateOf(RiderGuidance())
        private set
    var currentPoint by mutableStateOf<Point?>(null)
        private set
    var matcher by mutableStateOf<LocationMatcherResult?>(null)
        private set
    var latestProgress by mutableStateOf<RouteProgress?>(null)
        private set
    var locationRevision by mutableStateOf(0L)
        private set
    var routeRevision by mutableStateOf(0L)
        private set
    var cameraCommand by mutableStateOf(0L)
        private set
    var wantOverview by mutableStateOf(false)
        private set

    val chosenRoute: NavigationRoute? get() = routes.getOrNull(selectedIndex)
    val canFindRoute: Boolean get() = !active && !routing && destination != null &&
            (fromGps || fromAddress != null)
    val canStart: Boolean get() = !active && !routing && chosenRoute != null && destination != null
    val canSwap: Boolean get() = !active && !fromGps
    val nearArrival: Boolean get() = active && (latestProgress?.distanceRemaining ?: Float.MAX_VALUE) < 150f
    /** Closer when slow or arriving, wider when fast, so the road ahead stays readable. */
    val followZoom: Double get() {
        val speed = smoothedSpeed
        val base = when {
            nearArrival -> 18.9
            speed <= 2.5 -> 18.3
            speed >= 9.0 -> 17.2
            else -> 18.3 - (speed - 2.5) / 6.5 * 1.1
        }
        return (base + zoomOffset).coerceIn(14.0, 20.0)
    }
    val followPitch: Double get() = if (nearArrival) 15.0 else 40.0

    private val locationObserver = object : LocationObserver {
        override fun onNewRawLocation(rawLocation: Location) {
            if (!active || closed) return
            speed.update(rawLocation.speed, rawLocation.horizontalAccuracy, System.currentTimeMillis())
            rawCourse = rawLocation.bearing?.takeIf { (rawLocation.horizontalAccuracy ?: 0.0) <= 25.0 }
            rawSpeed = rawLocation.speed
            rawAt = System.currentTimeMillis()
            speedKmh = speed.kmh(System.currentTimeMillis())
        }
        override fun onNewLocationMatcherResult(locationMatcherResult: LocationMatcherResult) {
            if (!active || closed) return
            matcher = locationMatcherResult
            val location = locationMatcherResult.enhancedLocation
            location.speed?.takeIf { it.isFinite() && it >= 0.0 }?.let { smoothedSpeed = smoothedSpeed * 0.7 + it * 0.3 }
            val here = Point.fromLngLat(location.longitude, location.latitude)
            currentPoint = here
            locationRevision++
            noteRiddenThrough(here)
            crossHere?.let { if (distanceBetween(here, it.to) < 25.0) crossHere = null }
            recorder.write("match", here.json()
                .put("speed", location.speed)
                .put("bearing", location.bearing)
                .put("acc", location.horizontalAccuracy)
                .put("offRoad", locationMatcherResult.isOffRoad)
                .put("edgeProb", locationMatcherResult.roadEdgeMatchProbability.toDouble())
                .put("teleport", locationMatcherResult.isTeleport)
                .put("travelled", latestProgress?.distanceTraveled?.toDouble())
                .put("remaining", latestProgress?.distanceRemaining?.toDouble())
                .put("state", latestProgress?.currentState?.name))
            if (!arrivalQueued && arrival?.update(here, location.speed, System.currentTimeMillis()) == true) {
                arrivalQueued = true
                scope.launch {
                    yield()
                    if (active && !closed) stop(arrived = true, arrivedBy = "ridernav")
                }
            }
            // Gloves-friendly: after looking around, the map follows again once the rider has
            // moved far enough. Every new touch restarts the distance, so browsing isn't interrupted.
            val anchor = freeLookAnchor
            if (!following && anchor != null && autoFollowMeters > 0 &&
                distanceBetween(anchor, here) >= autoFollowMeters) recenter()
        }
    }
    private val progressObserver = object : RouteProgressObserver {
        override fun onRouteProgressChanged(routeProgress: RouteProgress) {
            if (active && !closed) updateProgress(routeProgress)
        }
    }
    private val routesObserver = RoutesObserver { update ->
        if (active && !closed && update.navigationRoutes.isNotEmpty()) {
            voice.stop()
            latestProgress = null
            routes = update.navigationRoutes
            selectedIndex = 0
            routeRevision++
            lastSpokenKey = ""
            logRoutes(update.reason, update.navigationRoutes)
            findCrossHere(update.navigationRoutes.first())
            val now = System.currentTimeMillis()
            if (!avoiding && now - lastAvoidAt > 20_000 && blocked(update.navigationRoutes.first())) {
                avoidClosures(announce = false)
            } else if (update.reason == RoutesExtra.ROUTES_UPDATE_REASON_REROUTE) {
                keepOnTracks(update.navigationRoutes)
            }
        }
    }
    private val voiceObserver = VoiceInstructionsObserver { instructions ->
        if (active && voiceEnabled && !closed) {
            val text = instructions.announcement()
            if (!text.isNullOrBlank()) {
                val key = "$legIndex:$stepIndex:$text"
                if (key != lastSpokenKey) {
                    lastSpokenKey = key
                    voice.speak(text)
                }
            }
        }
    }

    init {
        navigation.setContinuousAlternativesEnabled(false)
        navigation.setRerouteEnabled(true)
        navigation.registerLocationObserver(locationObserver)
        navigation.registerRouteProgressObserver(progressObserver)
        navigation.registerRoutesObserver(routesObserver)
        navigation.registerVoiceInstructionsObserver(voiceObserver)
        planner.avoidUnpaved = avoidGravel
        offline.refresh()
        trackMap.onTileUsed = recorder::archiveTile
    }

    fun hasLocationPermission(): Boolean = listOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION
    ).any { ContextCompat.checkSelfPermission(getApplication(), it) == PackageManager.PERMISSION_GRANTED }

    fun onMapPosition(point: Point) {
        if (active || closed) return
        currentPoint = point
        locationRevision++
        noteRiddenThrough(point)
        if (autoRoutePending && destination != null && !routing) {
            autoRoutePending = false
            findRoutes(startWhenReady = autoStartPending)
        }
    }

    /**
     * Takes a link or text from another app (geo:, Google Maps, Waze, a shared address) and
     * routes there from GPS. During a ride the rider chooses: switch now, or go there next.
     */
    fun openExternal(raw: String, startWhenReady: Boolean = false) {
        if (closed) return
        recorder.write("address_in", JSONObject().put("raw", raw).put("riding", active), always = true)
        openedAt = System.currentTimeMillis()
        AppLog.event("open", JSONObject().put("riding", active)
            .put("kind", raw.substringBefore(':').take(12).takeIf { ':' in raw } ?: "text"))
        status = "Reading shared address…"
        scope.launch {
            try {
                val text = ExternalDestinationParser.shortLink(raw)?.let { addresses.expandLink(it) } ?: raw
                when (val parsed = ExternalDestinationParser.parse(text)) {
                    null -> status = "Couldn't find an address in what was shared."
                    is ExternalDestination.Coordinates -> deliver(addressAt(parsed), startWhenReady)
                    is ExternalDestination.Query -> {
                        val matches = addresses.search(parsed.text, currentPoint)
                        val best = matches.firstOrNull()
                        when {
                            best != null && (best.confident || active) -> deliver(best, startWhenReady)
                            else -> {
                                // Not sure which address was meant: let the rider pick.
                                useGps()
                                destination = null
                                toQuery = parsed.text
                                searchField = AddressField.TO
                                searchResults = matches
                                searchError = if (matches.isEmpty()) "No address found for \"${parsed.text}\"." else ""
                                editorRequest++
                            }
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                status = if (error is IOException) "No internet to look up the shared address."
                else error.message ?: "Couldn't open the shared address."
            }
        }
    }

    private suspend fun addressAt(shared: ExternalDestination.Coordinates): RiderAddress {
        val pin = Point.fromLngLat(shared.longitude, shared.latitude)
        val nearest = runCatching { addresses.reverse(pin) }.getOrNull()
        // The nearest address only counts as "this address" when it sits right at the shared
        // point. Otherwise it's a neighbour (e.g. the petrol station next to the restaurant).
        val exact = nearest != null && distanceBetween(nearest.pin, pin) < EXACT_ADDRESS_METERS
        val name = shared.label ?: when {
            nearest == null -> "Shared location"
            exact -> nearest.streetAddress
            else -> "Near ${nearest.streetAddress}"
        }
        val full = shared.label ?: when {
            nearest == null -> name
            exact -> nearest.fullAddress
            else -> "Near ${nearest.fullAddress}"
        }
        // Trust the sender's point. An address's street access point can sit across the road
        // (33 m away at a McDonald's pickup), so it's only used when it is right at the point.
        val routeTo = nearest?.point?.takeIf { exact && distanceBetween(it, pin) < EXACT_ADDRESS_METERS } ?: pin
        return RiderAddress(name, nearest?.locality.orEmpty(), full, routeTo, pin)
    }

    private fun deliver(address: RiderAddress, startWhenReady: Boolean = false) {
        addressSource = "shared"
        if (active) pendingExternal = address else goTo(address, startWhenReady)
    }

    private fun goTo(address: RiderAddress, startWhenReady: Boolean = false) {
        arrivalClose.cancel()
        dismissSearch()
        fromGps = true
        fromQuery = ""
        fromAddress = null
        invalidatePreview()
        destination = address
        toQuery = address.fullAddress
        rememberAddress(address)
        if (currentPoint != null) findRoutes(startWhenReady) else {
            autoRoutePending = true
            autoStartPending = startWhenReady
            status = "Waiting for GPS to plan the route…"
        }
    }

    fun switchToPending() {
        val address = pendingExternal ?: return
        pendingExternal = null
        stop(reason = "replaced")
        addressSource = "shared"
        goTo(address)
    }
    fun queuePending() {
        nextDestination = pendingExternal ?: return
        pendingExternal = null
    }
    fun dismissPending() {
        pendingExternal = null
    }
    fun goToNext() {
        val next = nextDestination ?: return
        if (active) stop(reason = "replaced")
        nextDestination = null
        addressSource = "queued"
        goTo(next)
    }

    fun editFrom(text: String) {
        if (active) return
        fromGps = false
        fromQuery = text
        fromAddress = null
        invalidatePreview()
        search(AddressField.FROM, debounceMillis = 350)
    }
    fun enterFromAddress() {
        if (active) return
        dismissSearch()
        fromGps = false
        fromQuery = ""
        fromAddress = null
        invalidatePreview()
    }
    fun useGps() {
        if (active) return
        dismissSearch()
        fromGps = true
        fromQuery = ""
        fromAddress = null
        invalidatePreview()
    }
    fun editTo(text: String) {
        if (active) return
        toQuery = text
        destination = null
        invalidatePreview()
        search(AddressField.TO, debounceMillis = 350)
    }
    fun swapAddresses() {
        if (!canSwap) return
        dismissSearch()
        val address = fromAddress
        val query = fromQuery
        fromAddress = destination
        fromQuery = toQuery
        destination = address
        toQuery = query
        invalidatePreview()
    }

    /** Looks up suggestions for [field]. Typing waits [debounceMillis] so each keystroke is not a request. */
    fun search(field: AddressField, debounceMillis: Long = 0L) {
        if (active) return
        val query = (if (field == AddressField.FROM) fromQuery else toQuery).trim()
        val serial = ++searchSerial
        searchJob?.cancel()
        searchJob = null
        if (searchField != field) searchResults = emptyList()
        searchField = field
        searchError = ""
        if (query.length < 3) {
            searching = false
            searchResults = emptyList()
            return
        }
        searching = true
        searchJob = scope.launch {
            try {
                delay(debounceMillis)
                val matches = addresses.search(query, currentPoint)
                if (serial == searchSerial && !closed) {
                    searchResults = matches
                    if (matches.isEmpty()) searchError = "No address found. Try adding the house number."
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (serial == searchSerial && !closed) {
                    searchError = if (error is IOException) {
                        "No internet. Saved and recent places still work; new addresses need a connection."
                    } else error.message ?: "Address search failed."
                }
            } finally {
                if (serial == searchSerial) searching = false
            }
        }
    }

    fun chooseAddress(field: AddressField, address: RiderAddress) {
        if (active) return
        dismissSearch()
        invalidatePreview()
        if (field == AddressField.FROM) {
            fromGps = false
            fromAddress = address
            fromQuery = address.fullAddress
        } else {
            destination = address
            toQuery = address.fullAddress
            addressSource = "typed"
        }
        rememberAddress(address)
        status = "Address selected. Tap Find cycling routes."
    }

    /** The road way in for the stretch a bike route can't cover (see [AddressSearch.roadApproach]). */
    suspend fun roadApproach(from: Point, to: Point): List<Point>? = addresses.roadApproach(from, to)

    fun isSaved(address: RiderAddress): Boolean = savedPlaces.any { it.address.fullAddress == address.fullAddress }

    fun savePlace(name: String, address: RiderAddress) {
        val label = name.trim().ifBlank { address.streetAddress }
        savedPlaces = (savedPlaces.filter { it.name != label && it.address.fullAddress != address.fullAddress } +
            SavedPlace(label, address)).takeLast(SavedPlace.MAX)
        prefs.edit().putString("saved", SavedPlace.listToJson(savedPlaces)).apply()
        status = "Saved \"$label\"."
    }

    /** Saves the rider's current spot, e.g. where the moped is parked, with the street address if known. */
    fun saveCurrentLocation(name: String) {
        val here = currentPoint ?: run {
            status = "Waiting for GPS before saving this spot."
            return
        }
        scope.launch {
            val nearest = runCatching { addresses.reverse(here) }.getOrNull()
            val address = when {
                nearest != null && distanceBetween(nearest.pin, here) < 40.0 -> nearest.copy(pin = here)
                nearest != null -> RiderAddress("Near ${nearest.streetAddress}", nearest.locality,
                    "Near ${nearest.fullAddress}", here, here)
                else -> RiderAddress("Saved spot", "", "Saved spot", here, here)
            }
            savePlace(name, address)
        }
    }

    fun renamePlace(place: SavedPlace, name: String) {
        val label = name.trim().ifBlank { return }
        savedPlaces = savedPlaces.map { if (it == place) it.copy(name = label) else it }
        prefs.edit().putString("saved", SavedPlace.listToJson(savedPlaces)).apply()
    }

    fun removePlace(place: SavedPlace) {
        savedPlaces = savedPlaces.filter { it != place }
        prefs.edit().putString("saved", SavedPlace.listToJson(savedPlaces)).apply()
    }

    private fun rememberAddress(address: RiderAddress) {
        recents = (listOf(address) + recents.filter { it.fullAddress != address.fullAddress }).take(8)
        prefs.edit().putString("recents", RiderAddress.listToJson(recents)).apply()
    }

    fun dismissSearch() {
        searchSerial++
        searchJob?.cancel()
        searchJob = null
        searching = false
        searchField = null
        searchResults = emptyList()
        searchError = ""
    }

    private fun invalidatePreview() {
        arrived = false
        latestProgress = null
        routeSerial++
        requestId?.let { navigation.cancelRouteRequest(it) }
        requestId = null
        routing = false
        clearCrossHere()
        if (routes.isNotEmpty()) {
            routes = emptyList()
            routeRevision++
        }
        selectedIndex = 0
        previewOrigin = null
        status = "Search and select the addresses, then find cycling routes."
    }

    fun findRoutes(startWhenReady: Boolean = false) {
        if (active) return
        val target = destination
        val origin = if (fromGps) currentPoint else fromAddress?.point
        if (target == null) {
            status = "Search and select the To address first."
            return
        }
        if (origin == null && !fromGps) {
            status = "Search and select the From address first."
            return
        }
        routeSerial++
        val serial = routeSerial
        requestId?.let { navigation.cancelRouteRequest(it) }
        requestId = null
        routing = true
        routes = emptyList()
        selectedIndex = 0
        routeRevision++
        clearCrossHere()
        if (!fromGps) {
            requestRoutesFrom(origin!!, null, serial, target, startWhenReady)
            return
        }
        // From GPS: the last known position can be minutes old (e.g. the previous drop-off, while
        // the app sat in the background), so get a fresh fix first.
        status = "Getting your position…"
        scope.launch {
            val fixStarted = System.currentTimeMillis()
            val fix = if (hasLocationPermission()) runCatching { freshFix.get() }.getOrNull() else null
            AppLog.event("fresh_fix", JSONObject().put("ms", System.currentTimeMillis() - fixStarted)
                .put("found", fix != null).put("acc", fix?.accuracy?.toDouble()).put("provider", fix?.provider)
                .put("moving", fix?.let { it.hasSpeed() && it.speed >= 2f }).put("sinceOpen", sinceOpen()))
            if (serial != routeSerial || closed) return@launch
            val here = fix?.let { Point.fromLngLat(it.longitude, it.latitude) } ?: origin
            if (here == null) {
                routing = false
                status = "Waiting for GPS. Enable phone location and allow precise location."
                return@launch
            }
            if (fix != null && !active) currentPoint = here
            val heading = fix?.takeIf { it.hasBearing() && it.hasSpeed() && it.speed >= 2f }?.bearing?.toDouble()
            requestRoutesFrom(here, heading, serial, target, startWhenReady)
        }
    }

    private fun requestRoutesFrom(origin: Point, heading: Double?, serial: Long, target: RiderAddress,
                                  startWhenReady: Boolean) {
        previewOrigin = origin
        status = "Calculating cycling routes…"
        requestId = planner.requestRoutes(
            origin = origin,
            destination = target.point,
            originName = if (fromGps) "Current location" else fromAddress?.streetAddress.orEmpty(),
            destinationName = target.streetAddress,
            onReady = { result ->
                if (serial == routeSerial && !closed) {
                    requestId = null
                    scope.launch { useRoutes(serial, origin, target, result, startWhenReady) }
                }
            },
            onError = { message ->
                if (serial == routeSerial && !closed) {
                    requestId = null
                    routing = false
                    status = message
                }
            },
            onCancelled = {
                if (serial == routeSerial && !closed) {
                    requestId = null
                    routing = false
                    status = "Route request cancelled."
                }
            },
            originBearing = heading
        )
    }

    /**
     * Mapbox lists the best route first. Routes through a marked closure are dropped, and if
     * all of them pass one, a detour is searched. Planning from GPS starts the ride right away.
     */
    private suspend fun useRoutes(serial: Long, origin: Point, target: RiderAddress,
                                  found: List<NavigationRoute>, startWhenReady: Boolean) {
        var usable = found.filter { !blocked(it) }
        if (usable.isEmpty()) {
            status = "Finding a way around a closed path\u2026"
            usable = runCatching { detour(origin, target, found.first()) }.getOrDefault(emptyList())
        } else {
            status = "Checking cycle tracks\u2026"
            usable = preferTracks(origin, usable)
        }
        if (serial != routeSerial || closed) return
        plannedRoutes = found
        routing = false
        routes = usable.ifEmpty { found }
        selectedIndex = 0
        routeRevision++
        status = if (usable.isEmpty()) "This route passes a path you marked closed."
            else "Choose a route, then tap Start navigation."
        chosenRoute?.let { findCrossHere(it) }
        AppLog.event("routes_shown", JSONObject().put("routes", routes.size).put("sinceOpen", sinceOpen())
            .put("meters", routes.firstOrNull()?.directionsRoute?.distance()))
        if (startWhenReady || fromGps) beginGuidance(practice = practiceOnStart.also { practiceOnStart = false })
    }

    /**
     * Prefer cycle tracks: where the best of [found] rides a road with a cycle track right beside
     * it going the same way, try the same ride forced onto the track (ending on it when the road
     * part runs to the destination). Kept only if at most a minute slower, with no extra U-turns.
     */
    private suspend fun preferTracks(origin: Point, found: List<NavigationRoute>): List<NavigationRoute> {
        val main = found.firstOrNull() ?: return found
        if (main.directionsRoute.routeOptions()?.coordinatesList()?.size != 2) return found
        val started = System.currentTimeMillis()
        var stretchCount = 0
        val result = withTimeoutOrNull(8_000) {
            val line = routeLine(main)
            val ways = runCatching { trackMap.waysAlong(line) }.getOrNull() ?: return@withTimeoutOrNull found
            val stretches = withContext(Dispatchers.Default) { TrackPreference.stretches(line, ways) }
                .take(MAX_TRACK_POINTS)
            stretchCount = stretches.size
            if (stretches.isEmpty()) return@withTimeoutOrNull found
            suspend fun attempt(picked: List<TrackStretch>): NavigationRoute? {
                val end = picked.lastOrNull { it.atEnd }
                val vias = picked.filter { !it.atEnd }.map { it.trackPoint to it.bearing }
                return runCatching { planner.routesThrough(main, vias, end?.let { it.trackPoint to it.bearing }) }
                    .getOrNull()?.firstOrNull()?.takeIf { goodTrackRoute(it, main, origin) }
            }
            // All at once first; if that fails, each alone, then the ones that worked together.
            val better = attempt(stretches) ?: if (stretches.size == 1) null else {
                val alone = coroutineScope { stretches.map { async { it to attempt(listOf(it)) } }.awaitAll() }
                    .filter { it.second != null }
                (if (alone.size > 1) attempt(alone.map { it.first }) else null)
                    ?: alone.minByOrNull { it.second!!.directionsRoute.duration() }?.second
            }
            if (better == null) found else {
                better.directionsRoute.routeOptions()?.coordinatesList()?.let { coordinates ->
                    trackViaPoints += coordinates.drop(1).dropLast(1)
                    while (trackViaPoints.size > 60) trackViaPoints.removeAt(0)
                }
                listOf(better) + found.drop(1)
            }
        }
        // Whether the cycle-track check helped, and what it cost (app log).
        AppLog.event("tracks", JSONObject().put("ms", System.currentTimeMillis() - started)
            .put("stretches", stretchCount)
            .put("outcome", when { result == null -> "timeout"; result.first() != main -> "kept"
                stretchCount == 0 -> "none"; else -> "rejected" })
            .put("baseSeconds", main.directionsRoute.duration())
            .put("newSeconds", result?.firstOrNull()?.takeIf { it != main }?.directionsRoute?.duration()))
        return result ?: found
    }

    private fun goodTrackRoute(candidate: NavigationRoute, base: NavigationRoute, origin: Point): Boolean =
        !blocked(candidate) &&
            candidate.directionsRoute.duration() <= base.directionsRoute.duration() + 60.0 &&
            candidate.directionsRoute.distance() <= base.directionsRoute.distance() * 1.3 + 100.0 &&
            uTurns(candidate, origin) <= uTurns(base, origin)

    /** After a reroute, the same cycle-track check; the new route is swapped in if it's better. */
    private fun keepOnTracks(found: List<NavigationRoute>) {
        val route = found.firstOrNull() ?: return
        if (!trackChecked.add(route.id)) return
        scope.launch {
            val origin = routeLine(route).firstOrNull() ?: return@launch
            val options = route.directionsRoute.routeOptions()
            val coordinates = options?.coordinatesList().orEmpty()
            // A reroute keeps the old forced cycle-track points, which would send the rider back to
            // them however far they've gone another way. Plan afresh without them.
            val start = if (TrackPreference.onlyTrackPoints(coordinates.drop(1).dropLast(1), trackViaPoints)) {
                val target = destination ?: return@launch
                val heading = options?.bearingsList()?.firstOrNull()?.angle()
                (runCatching { planner.routes(origin, coordinates.last(), target.streetAddress, originBearing = heading,
                    purpose = "replan") }.getOrNull()?.filter { !blocked(it) }?.takeIf { it.isNotEmpty() } ?: found)
                    .also { fresh -> AppLog.event("replan", JSONObject().put("staleMeters", route.directionsRoute.distance())
                        .put("freshMeters", fresh.first().directionsRoute.distance()).put("replaced", fresh !== found)) }
            } else found
            val result = preferTracks(origin, start)
            if (result.first() != route && active && !closed && !avoiding && routes.firstOrNull()?.id == route.id) {
                navigation.setNavigationRoutes(result)
            }
        }
    }

    private fun startLeg(route: NavigationRoute, practice: Boolean) {
        val target = destination
        loggedRoutes.clear()
        lastProgressState = null
        recorder.startLeg(JSONObject()
            .put("practice", practice)
            .put("source", addressSource)
            .put("fromGps", fromGps)
            .put("origin", currentPoint?.json())
            .put("destination", target?.let {
                JSONObject().put("street", it.streetAddress).put("full", it.fullAddress)
                    .put("point", it.point.json()).put("pin", it.pin.json()).put("place", it.isPlace)
            })
            .put("settings", JSONObject().put("avoidGravel", avoidGravel).put("vibrate", vibrateTurns)
                .put("voice", voiceEnabled).put("autoFollow", autoFollowMeters)),
            listenToGps = !practice && hasLocationPermission())
        // Mapbox's own suggestion, then what was actually shown (after the cycle-track check).
        if (plannedRoutes.any { it.id !in routes.map { r -> r.id } }) logRoutes("mapbox", plannedRoutes)
        logRoutes("start", listOf(route) + routes.filter { it != route })
        arrival = target?.let { ArrivalDetector(listOfNotNull(it.pin, it.point, routeLine(route).lastOrNull())) }
    }

    /** Writes routes to the ride log as Mapbox returned them; each route once per leg. */
    private fun logRoutes(reason: String, list: List<NavigationRoute>) {
        if (!recorder.legOpen || list.isEmpty()) return
        val json = org.json.JSONArray()
        list.forEach { route ->
            if (loggedRoutes.add(route.id)) runCatching {
                json.put(JSONObject(route.directionsRoute.toJson().replace(Regex("access_token=[^&\"]+"), "access_token=x")))
            }
        }
        recorder.write("routes", JSONObject().put("reason", reason)
            .put("ids", org.json.JSONArray(list.map { it.id })).put("new", json))
    }

    /** The rider is doing something on screen after arriving: leave the trip open. */
    fun keepArrivalOpen() = arrivalClose.cancel()

    /** Ride log entry for each destination-building highlight (find the cause). */
    fun noteBuildingHighlight(pin: Point, x: Double, y: Double, before: com.mapbox.maps.CameraState,
                              after: com.mapbox.maps.CameraState, outline: com.mapbox.geojson.Geometry?,
                              layer: String?, hits: Int) {
        fun camera(c: com.mapbox.maps.CameraState) = JSONObject().put("center", c.center.json())
            .put("zoom", c.zoom).put("bearing", c.bearing).put("pitch", c.pitch)
        val ring = when (outline) {
            is com.mapbox.geojson.Polygon -> outline.coordinates().firstOrNull()
            is com.mapbox.geojson.MultiPolygon -> outline.coordinates().firstOrNull()?.firstOrNull()
            else -> null
        }.orEmpty()
        recorder.write("building_highlight", JSONObject()
            .put("pin", pin.json()).put("x", x).put("y", y)
            .put("before", camera(before)).put("after", camera(after))
            .put("layer", layer).put("hits", hits)
            .put("containsPin", ring.isNotEmpty() && RouteGeometry.contains(ring, pin))
            .put("pinToOutline", if (ring.isEmpty()) null else RouteGeometry.distanceToLine(pin, ring))
            .put("outline", org.json.JSONArray(ring.map { org.json.JSONArray(listOf(it.longitude(), it.latitude())) })),
            always = true)
    }

    fun noteAppState(state: String) = recorder.event("app", JSONObject().put("state", state))

    fun rideDataSummary(): String = recorder.summary()

    suspend fun exportRideData(): android.content.Intent = withContext(Dispatchers.IO) { recorder.exportIntent() }

    private fun routeLine(route: NavigationRoute): List<Point> = route.directionsRoute.geometry()?.let {
        runCatching { LineString.fromPolyline(it, 6).coordinates() }.getOrNull()
    }.orEmpty()

    private fun blocked(route: NavigationRoute): Boolean = closures.blocks(routeLine(route))

    /**
     * Tries routes forced through points all around the closure (8 directions, near and far)
     * and returns up to three clear ones, best first: the best is ridden, the others are shown
     * faded so the rider can tap one. If every detour runs into another closure, a second round
     * also goes around that one.
     */
    private suspend fun detour(origin: Point, target: RiderAddress, through: NavigationRoute): List<NavigationRoute> {
        val firstRound = detoursAround(origin, target, through, keep = emptyList(),
            distances = listOf(80.0, 160.0, 300.0))
        val clear = bestClear(firstRound.map { it.first }, origin)
        if (clear.isNotEmpty()) return clear
        val secondRound = firstRound.sortedBy { detourCost(it.first, origin) }.take(3).flatMap { (route, vias) ->
            detoursAround(origin, target, route, keep = vias, distances = listOf(150.0))
        }
        return bestClear(secondRound.map { it.first }, origin)
    }

    /** Clear routes, cheapest first, without near-duplicates. */
    private fun bestClear(routes: List<NavigationRoute>, origin: Point): List<NavigationRoute> =
        routes.filter { !blocked(it) }
            .sortedBy { detourCost(it, origin) }
            .distinctBy { (it.directionsRoute.distance() / 25).toInt() to (it.directionsRoute.duration() / 15).toInt() }
            .take(3)

    /**
     * Riding time plus five minutes for every U-turn after the start, so a detour that doubles
     * back loses to one that flows. Turning around right where the rider stands is often the
     * real way out of a closure, so U-turns near the start are free.
     */
    private fun detourCost(route: NavigationRoute, origin: Point): Double =
        route.directionsRoute.duration() + uTurns(route, origin) * 300.0

    private fun uTurns(route: NavigationRoute, origin: Point): Int =
        route.directionsRoute.legs().orEmpty().flatMap { it.steps().orEmpty() }.count { step ->
            val maneuver = step.maneuver()
            (maneuver.modifier() == "uturn" || maneuver.type() == "uturn") &&
                distanceBetween(maneuver.location(), origin) > 40.0
        }

    /** Routes via points beside the first closure on [through], plus any [keep] vias; each with its vias. */
    private suspend fun detoursAround(origin: Point, target: RiderAddress, through: NavigationRoute,
                                      keep: List<Point>, distances: List<Double>): List<Pair<NavigationRoute, List<Point>>> {
        val line = routeLine(through)
        val hit = closures.firstHit(line) ?: return emptyList()
        val heading = RouteGeometry.bearingNear(hit, line)
        // A ring of points around the closure, so short ways round (like the next street over)
        // are tried as well as wide loops.
        val options = distances.flatMap { meters ->
            (0 until 8).map { i -> RouteGeometry.offset(hit, heading + i * 45.0, meters) }
        }.map { via -> (keep + via).sortedBy { RouteGeometry.distanceMeters(origin, it) } }
        return coroutineScope {
            options.map { vias ->
                async {
                    runCatching { planner.routes(origin, target.point, target.streetAddress, vias) }
                        .getOrDefault(emptyList()).map { it to vias }
                }
            }.awaitAll()
        }.flatten()
    }

    /**
     * "Cross here": if the route rides out and comes back on the other side of a road (within
     * 60 m of itself after 300+ m), look for a mapped pedestrian crossing linking both sides and
     * show the one that saves the most, preferring one with traffic lights if it saves within a
     * minute of the best. Shown on the route preview too, so the rider can plan; the buzz and
     * voice only come during a ride. Nothing to tap; if the rider crosses, rerouting takes over.
     */
    private fun findCrossHere(route: NavigationRoute) {
        if (route.id == crossHereRoute) return
        crossHereRoute = route.id
        crossHere = null
        crossHereBuzzed = false
        val line = routeLine(route)
        scope.launch {
            val travelled = latestProgress?.distanceTraveled?.toDouble() ?: 0.0
            val pass = withContext(Dispatchers.Default) { RouteLoops.findSelfPass(line, startAlong = travelled) }
                ?: return@launch
            AppLog.event("cross_here_check", JSONObject().put("skip", pass.skippedMeters).put("gap", pass.gapMeters))
            val middle = Point.fromLngLat((pass.from.longitude() + pass.to.longitude()) / 2,
                (pass.from.latitude() + pass.to.latitude()) / 2)
            val (crosswalks, signals) = runCatching { addresses.crossingsNear(middle) }.getOrNull() ?: return@launch
            AppLog.event("cross_here_crossings", JSONObject().put("crosswalks", crosswalks.size).put("signals", signals.size))
            if (crosswalks.isEmpty() || crossHereRoute != route.id) return@launch
            val speed = route.directionsRoute.distance() / route.directionsRoute.duration().coerceAtLeast(1.0)
            val options = withContext(Dispatchers.Default) {
                RouteLoops.crossingLinks(line, crosswalks, signals, startAlong = travelled)
            }.map { link -> link to (link.skippedMeters / speed - link.walkMeters / WALK_SPEED) }
            val best = options.maxByOrNull { it.second } ?: return@launch
            val withLights = options.filter { it.first.hasLights }.maxByOrNull { it.second }
            val (link, guess) = if (withLights != null && withLights.second >= best.second - 60.0) withLights else best
            if (guess < 60.0) return@launch
            // Draw the real way on foot (pavement, over the crossing, pavement) and time it with
            // that walk; offline, fall back to straight lines.
            val walked = runCatching { addresses.walkingPath(listOf(link.from, link.crossing, link.to)) }.getOrNull()
            val walk = walked?.let { listOf(link.from) + it.first + link.to } ?: listOf(link.from, link.crossing, link.to)
            val saved = if (walked == null) guess else link.skippedMeters / speed - walked.second / WALK_SPEED
            AppLog.event("cross_here_result", JSONObject().put("guessSeconds", guess).put("savedSeconds", saved)
                .put("walked", walked?.second).put("shown", saved >= 60.0 && crossHereRoute == route.id))
            if (saved < 60.0 || crossHereRoute != route.id) return@launch
            crossHere = CrossHere(link.from, link.crossing, link.to, walk, link.fromAlong, link.skippedMeters, saved)
            recorder.event("cross_here", JSONObject().put("route", route.id).put("crossing", link.crossing.json())
                .put("along", link.fromAlong).put("skipped", link.skippedMeters).put("saved", saved)
                .put("lights", link.hasLights))
        }
    }

    private fun clearCrossHere() {
        crossHere = null
        crossHereRoute = null
    }

    fun savedMinutes(cross: CrossHere): Int = (cross.savedSeconds / 60).roundToInt().coerceAtLeast(1)

    /** "Path closed ahead": marks the next stretch of the route as closed and finds a way around it. */
    fun reportPathClosed() {
        if (!active || avoiding) return
        val progress = latestProgress ?: return
        val here = currentPoint ?: return
        val route = chosenRoute ?: return
        val ahead = RouteGeometry.pointsAhead(routeLine(route), progress.currentRouteGeometryIndex, here,
            from = 20.0, to = 80.0, step = 10.0)
        if (ahead.isEmpty()) {
            status = "Nothing ahead on the route to mark as closed."
            return
        }
        val leg = progress.currentLegProgress
        val name = listOfNotNull(leg?.currentStepProgress?.step?.name(), leg?.upcomingStep?.name())
            .firstOrNull { it.isNotBlank() }
        closures.add(ahead, name ?: "Unnamed path")
        saveClosures()
        recorder.event("path_closed", JSONObject().put("name", name).put("from", ahead.first().json())
            .put("to", ahead.last().json()))
        avoidClosures(announce = true)
    }

    /** The rider says a marked path is open again: stop avoiding it, and look for a shorter way. */
    fun reopenClosure(id: Long) {
        recorder.event("path_reopened", JSONObject().put("id", id))
        closures.remove(id)
        saveClosures()
        if (active) avoidClosures(announce = false, working = "Checking for a shorter route\u2026",
            found = "Route updated now that the path is open.")
        else status = "Path marked open again."
    }

    /** Riding through a marked closure proves it is open, so it stops being avoided. */
    private fun noteRiddenThrough(here: Point) {
        // A practice ride follows the route blindly, closures included, so it proves nothing.
        if (closedList.isEmpty() || practicing) return
        val reopened = closures.noteRiderAt(here)
        if (reopened.isEmpty()) return
        saveClosures()
        status = "You rode through ${reopened.first().label}, so it is open again and no longer avoided."
    }

    private fun avoidClosures(
        announce: Boolean,
        working: String = "Finding a way around the closed path\u2026",
        found: String = "New route around the closed path."
    ) {
        val here = currentPoint ?: return
        val target = destination ?: return
        avoiding = true
        lastAvoidAt = System.currentTimeMillis()
        status = working
        if (announce && voiceEnabled) voice.speak("Finding a way around.")
        scope.launch {
            try {
                val direct = planner.routes(here, target.point, target.streetAddress)
                val clear = direct.filter { !blocked(it) }
                val result = clear.ifEmpty { detour(here, target, direct.first()) }
                if (!active || closed) return@launch
                if (result.isNotEmpty()) {
                    navigation.setNavigationRoutes(result)
                    status = found
                    if (announce && voiceEnabled) voice.speak("New route found.")
                } else status = "No way around found nearby. Keep riding and tap again if needed."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                status = error.message ?: "Couldn't find a new route."
            } finally {
                avoiding = false
            }
        }
    }

    private fun saveClosures() {
        prefs.edit().putString("closedPaths", closures.toJson()).apply()
        closedList = closures.list()
    }
    fun clearClosedPaths() {
        closures.clear()
        saveClosures()
    }

    /** Where each alternative leaves the main route, so only the part that differs is drawn. */
    fun alternativeMetadata(ordered: List<NavigationRoute>): List<AlternativeRouteMetadata> =
        if (!active) emptyList() else runCatching { navigation.getAlternativeMetadataFor(ordered) }.getOrDefault(emptyList())

    /** Ride an alternative instead of the current route. */
    /** The rider tapped a faded route on the map. */
    fun switchToRoute(routeId: String) {
        val index = routes.indexOfFirst { it.id == routeId }
        if (index >= 0 && routes[index] != chosenRoute) switchRoute(index)
    }

    fun switchRoute(index: Int) {
        val pick = routes.getOrNull(index) ?: return
        if (active) recorder.event("alternative_tapped", JSONObject().put("route", pick.id))
        if (active) navigation.setNavigationRoutes(listOf(pick) + routes.filter { it != pick })
        else selectRoute(index)
    }

    fun selectRoute(index: Int) {
        if (!active && index in routes.indices) {
            selectedIndex = index
            routeRevision++
            findCrossHere(routes[index])
        }
    }

    fun start() {
        if (!canStart) return
        val here = currentPoint
        val origin = previewOrigin
        if (!hasLocationPermission() || here == null) {
            status = "Live GPS is required to start navigation."
            return
        }
        if (!fromGps && origin != null && distanceBetween(here, origin) > 150.0) {
            status = "The chosen From address is ${formatDistance(distanceBetween(here, origin))} away. Use GPS as From to navigate from here."
            return
        }
        if (fromGps && origin != null && distanceBetween(here, origin) > 75.0) {
            findRoutes(startWhenReady = true)
        } else beginGuidance()
    }

    @SuppressLint("MissingPermission")
    /** Rides the chosen route with simulated GPS: turns, voice, camera and arrival all run as normal. */
    /** Debug builds only: route to a test address and practice-ride it, so rides can be checked from a PC. */
    fun practiceTo(raw: String) {
        practiceOnStart = true
        openExternal(raw, startWhenReady = true)
    }
    /** Rides start by themselves now; this swaps the current ride for a simulated one on the same route. */
    fun practiceInstead() {
        if (!active || practicing) return
        stop(reason = "practice_instead")
        startPractice()
    }
    fun startPractice() {
        if (canStart) beginGuidance(practice = true)
    }
    fun choosePracticeSpeed(speed: Double) {
        practiceSpeed = speed
        if (practicing) navigation.mapboxReplayer.playbackSpeed(speed)
    }

    private fun beginGuidance(practice: Boolean = false) {
        if (closed || active || (!practice && !hasLocationPermission())) return
        val route = chosenRoute ?: return
        arrivalQueued = false
        arrived = false
        lastSpokenKey = ""
        latestProgress = null
        matcher = null
        active = true
        following = true
        wantOverview = false
        status = "Starting navigation…"
        guidance = RiderGuidance(road = destination?.streetAddress.orEmpty(), remaining = routeSummary(route))
        buzzer.reset()
        speed.reset()
        speedKmh = null
        // Once a second, so the bubble falls back to "–" when GPS fixes stop (e.g. in a tunnel).
        speedTicker?.cancel()
        speedTicker = scope.launch {
            while (true) {
                delay(1_000)
                speedKmh = speed.kmh(System.currentTimeMillis())
            }
        }
        startLeg(route, practice)
        AppLog.event("ride_start", JSONObject().put("practice", practice).put("sinceOpen", sinceOpen()))
        try {
            navigation.setNavigationRoutes(listOf(route) + routes.filter { it != route })
            if (practice) {
                practicing = true
                // The session starts a simulated trip and rides the route at bike speeds.
                replaySession = ReplayRouteSession().also { session ->
                    session.setOptions(ReplayRouteSessionOptions.Builder()
                        .locationResetEnabled(false)
                        .replayRouteOptions(ReplayRouteOptions.Builder()
                            .maxSpeedMps(6.5)
                            .turnSpeedMps(3.0)
                            .uTurnSpeedMps(1.5)
                            .build())
                        .build())
                    session.onAttached(navigation)
                }
                navigation.mapboxReplayer.playbackSpeed(practiceSpeed)
            } else navigation.startTripSession()
            if (voiceEnabled) voice.speak(if (practice) "Starting practice ride."
                else "Starting cycling navigation to ${destination?.streetAddress.orEmpty()}.")
            cameraCommand++
        } catch (error: Exception) {
            active = false
            following = false
            endPractice()
            navigation.stopTripSession()
            navigation.setNavigationRoutes(emptyList())
            status = "Could not start navigation: ${error.message ?: "check location permission"}"
        }
    }

    private fun updateProgress(progress: RouteProgress) {
        latestProgress = progress
        remainingMeters = progress.distanceRemaining.toDouble()
        val leg = progress.currentLegProgress
        val step = leg?.currentStepProgress
        legIndex = leg?.legIndex ?: 0
        val newStep = step?.stepIndex ?: 0
        if (newStep != stepIndex || (leg?.legIndex ?: 0) != legIndex || lastProgressState == null) {
            // Each new instruction, so the data shows where a turn was missed or ignored.
            val next = leg?.upcomingStep?.maneuver()
            recorder.write("step", JSONObject().put("index", newStep).put("travelled", progress.distanceTraveled.toDouble())
                .put("type", next?.type()).put("modifier", next?.modifier()).put("instruction", next?.instruction())
                .put("at", next?.location()?.json()).put("street", leg?.upcomingStep?.name()))
        }
        stepIndex = newStep
        val upcoming = leg?.upcomingStep
        val maneuver = upcoming?.maneuver()
        val offRoute = progress.currentState == RouteProgressState.OFF_ROUTE
        val instruction = if (offRoute) "Recalculating route…" else {
            maneuver?.instruction()?.takeIf { it.isNotBlank() } ?: "Continue to your destination"
        }
        // The banner names the road after the turn, like the Mapbox and Foodora banners.
        val banner = progress.bannerInstructions?.primary()
        val sign = if (offRoute) TurnSign() else TurnSign(
            type = banner?.type() ?: maneuver?.type(),
            modifier = banner?.modifier() ?: maneuver?.modifier(),
            degrees = banner?.degrees(),
            leftHandTraffic = upcoming?.drivingSide() == "left"
        )
        val road = if (offRoute) instruction else banner?.text()?.takeIf { it.isNotBlank() }
            ?: upcoming?.name()?.takeIf { it.isNotBlank() } ?: instruction
        // Show the maneuver after next when it follows closely, so two quick turns are not a surprise.
        val then = leg?.routeLeg?.steps()?.getOrNull(stepIndex + 2)
        val thenManeuver = then?.maneuver()
        val showThen = !offRoute && upcoming != null && thenManeuver != null && upcoming.distance() <= 150.0
        guidance = RiderGuidance(
            instruction = instruction,
            road = road,
            sign = sign,
            thenSign = if (showThen) TurnSign(thenManeuver?.type(), thenManeuver?.modifier(),
                null, then?.drivingSide() == "left") else null,
            thenRoad = when {
                !showThen -> ""
                thenManeuver?.type() == "arrive" -> destination?.streetAddress.orEmpty().ifBlank { "Destination" }
                else -> then?.name()?.takeIf { it.isNotBlank() } ?: thenManeuver?.instruction().orEmpty()
            },
            turnDistance = if (offRoute) "" else step?.let { formatDistance(it.distanceRemaining.toDouble()) }.orEmpty(),
            remaining = "${formatDistance(progress.distanceRemaining.toDouble())} · ${minutes(progress.durationRemaining)} min left",
            eta = "Arrival ${SimpleDateFormat("HH:mm", Locale.UK).format(Date(System.currentTimeMillis() + (progress.durationRemaining * 1000).toLong()))}"
        )
        // The turn is identified by where it is, so a reroute doesn't buzz the same corner twice.
        val turnAt = maneuver?.location()
        if (vibrateTurns && !offRoute && step != null && turnAt != null) {
            buzzer.onApproach("%.4f,%.4f".format(Locale.UK, turnAt.latitude(), turnAt.longitude()),
                step.distanceRemaining.toDouble(), sign)
        }
        if (progress.currentState != lastProgressState) {
            if (progress.currentState == RouteProgressState.OFF_ROUTE || lastProgressState == RouteProgressState.OFF_ROUTE) {
                recorder.event(if (progress.currentState == RouteProgressState.OFF_ROUTE) "off_route" else "back_on_route",
                    JSONObject().put("travelled", progress.distanceTraveled.toDouble()))
            }
            lastProgressState = progress.currentState
        }
        crossHere?.let { cross ->
            val ahead = cross.alongMeters - progress.distanceTraveled
            if (!crossHereBuzzed && ahead in 0.0..110.0) {
                crossHereBuzzed = true
                if (vibrateTurns) buzzer.crossingAhead()
                if (voiceEnabled) voice.speak("Crossing ahead. Walk across here to save ${savedMinutes(cross)} minutes.")
            }
            if (ahead < -40.0) crossHere = null
        }
        status = if (progress.stale) "Waiting for a reliable GPS update…" else when (progress.currentState) {
            RouteProgressState.INITIALIZED -> "Acquiring navigation position…"
            RouteProgressState.TRACKING -> "Navigating"
            RouteProgressState.OFF_ROUTE -> "Recalculating route…"
            RouteProgressState.UNCERTAIN -> "Checking your position…"
            RouteProgressState.COMPLETE -> "Arrived"
            else -> "Navigating"
        }
        if (progress.currentState == RouteProgressState.COMPLETE && !arrivalQueued) {
            arrivalQueued = true
            scope.launch {
                yield()
                if (active && !closed) stop(arrived = true, arrivedBy = "mapbox")
            }
        }
    }

    fun stop(arrived: Boolean = false, reason: String = if (arrived) "arrived" else "stopped",
             arrivedBy: String? = null) {
        if (!active) return
        recorder.endLeg(reason, JSONObject()
            .put("by", arrivedBy)
            .put("at", currentPoint?.json())
            .put("remaining", latestProgress?.distanceRemaining?.toDouble()))
        AppLog.event("ride_end", JSONObject().put("reason", reason).put("by", arrivedBy))
        arrival = null
        speedTicker?.cancel()
        speedTicker = null
        speedKmh = null
        remainingMeters = null
        clearCrossHere()
        active = false
        following = false
        latestProgress = null
        voice.stop()
        if (arrived && voiceEnabled) voice.speak("You have arrived at ${destination?.streetAddress.orEmpty()}.")
        endPractice()
        navigation.stopTripSession()
        navigation.setNavigationRoutes(emptyList())
        status = if (arrived) "You have arrived." else "Navigation stopped."
        this.arrived = arrived
        cameraCommand++
        // A queued delivery is planned as soon as this one arrives; otherwise the trip closes by itself.
        if (arrived) nextDestination?.let { next ->
            nextDestination = null
            goTo(next)
        } ?: arrivalClose.schedule()
    }
    private fun endPractice() {
        replaySession?.onDetached(navigation)
        replaySession = null
        if (practicing) {
            navigation.mapboxReplayer.stop()
            navigation.mapboxReplayer.clearEvents()
        }
        practicing = false
    }
    fun toggleVoice() {
        voiceEnabled = !voiceEnabled
        prefs.edit().putBoolean("voice", voiceEnabled).apply()
        if (!voiceEnabled) voice.stop() else if (active) repeatInstruction()
    }
    fun chooseMapTheme(theme: MapTheme) {
        mapTheme = theme
        prefs.edit().putString("theme", theme.name).apply()
    }
    fun adjustZoomOffset(delta: Double) {
        zoomOffset = (zoomOffset + delta).coerceIn(-2.0, 1.5)
        prefs.edit().putFloat("zoomOffset", zoomOffset.toFloat()).apply()
    }
    fun downloadOfflineMap() = offline.download()
    fun cancelOfflineMap() = offline.cancel()
    fun removeOfflineMap() = offline.remove()
    fun repeatInstruction() {
        if (active && voiceEnabled) {
            val distance = guidance.turnDistance.takeIf { it.isNotBlank() }?.let { "In $it" }
            voice.speak(listOfNotNull(distance, guidance.instruction).joinToString(", "))
        }
    }
    fun recenter() {
        if (active && !following) recorder.event("recenter")
        freeLookAnchor = null
        following = active
        wantOverview = false
        cameraCommand++
    }
    fun overview() {
        freeLookAnchor = if (active) currentPoint else null
        following = false
        wantOverview = true
        cameraCommand++
    }
    fun userMovedMap() {
        if (!active) return
        if (following) recorder.event("map_moved")
        following = false
        freeLookAnchor = currentPoint
    }
    fun toggleVibrateTurns() {
        vibrateTurns = !vibrateTurns
        prefs.edit().putBoolean("vibrateTurns", vibrateTurns).apply()
    }

    /** Switching gravel on or off mid-ride re-plans from here with the new setting. */
    fun toggleAvoidGravel() {
        avoidGravel = !avoidGravel
        planner.avoidUnpaved = avoidGravel
        prefs.edit().putBoolean("avoidGravel", avoidGravel).apply()
        if (active) avoidClosures(announce = false,
            working = if (avoidGravel) "Finding a route without gravel\u2026" else "Updating route\u2026",
            found = if (avoidGravel) "Route updated to avoid gravel." else "Route updated.")
    }

    fun chooseAutoFollow(meters: Int) {
        autoFollowMeters = meters
        prefs.edit().putInt("autoFollowMeters", meters).apply()
    }
    /** Closes the trip completely: route, destination and queued stop, back to "Ready to ride". */
    fun clearRoute() {
        arrivalClose.cancel()
        if (active) stop(reason = "closed")
        arrived = false
        dismissSearch()
        invalidatePreview()
        autoRoutePending = false
        autoStartPending = false
        nextDestination = null
        destination = null
        toQuery = ""
        fromGps = true
        fromQuery = ""
        fromAddress = null
        guidance = RiderGuidance()
        status = "Enter a destination address, including the house number."
        // Back to following the rider's own position.
        wantOverview = false
        cameraCommand++
    }

    override fun onCleared() {
        recorder.endLeg("app_stopped", JSONObject().put("at", currentPoint?.json()))
        recorder.close()
        offline.cancel()
        closed = true
        active = false
        searchSerial++
        routeSerial++
        requestId?.let { navigation.cancelRouteRequest(it) }
        scope.cancel()
        navigation.unregisterLocationObserver(locationObserver)
        navigation.unregisterRouteProgressObserver(progressObserver)
        navigation.unregisterRoutesObserver(routesObserver)
        navigation.unregisterVoiceInstructionsObserver(voiceObserver)
        endPractice()
        navigation.stopTripSession()
        MapboxNavigationProvider.destroy()
        voice.close()
        super.onCleared()
    }
}

/**
 * How close the nearest address must be to a shared point to be named as that point's address,
 * and how close its street access must be to be used as the route's end.
 */
private const val EXACT_ADDRESS_METERS = 15.0

/** How long "You have arrived" shows before the trip closes by itself. */
private const val ARRIVAL_CLOSE_MILLIS = 5_000L

/** At most this many cycle-track points are forced into one route. */
private const val MAX_TRACK_POINTS = 6

/** Walking pace while pushing a moped, in metres per second (about 4.3 km/h). */
private const val WALK_SPEED = 1.2

fun formatDistance(meters: Double): String {
    if (!meters.isFinite()) return "—"
    val value = meters.coerceAtLeast(0.0)
    return if (value < 1000) "${value.roundToInt()} m" else String.format(Locale.UK, "%.1f km", value / 1000)
}
fun minutes(seconds: Double): Int = if (seconds.isFinite()) ceil(seconds.coerceAtLeast(0.0) / 60).toInt().coerceAtLeast(1) else 0
fun routeSummary(route: NavigationRoute): String = "${formatDistance(route.directionsRoute.distance())} · ${minutes(route.directionsRoute.duration())} min"
fun distanceBetween(a: Point, b: Point): Double {
    val distance = FloatArray(1)
    AndroidLocation.distanceBetween(a.latitude(), a.longitude(), b.latitude(), b.longitude(), distance)
    return distance[0].toDouble()
}
