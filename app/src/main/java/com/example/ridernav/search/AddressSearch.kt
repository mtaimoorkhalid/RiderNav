package com.example.ridernav.search

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import com.example.ridernav.navigation.RouteGeometry
import com.example.ridernav.recording.AppLog
import com.example.ridernav.recording.json
import com.mapbox.geojson.Point
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * [point] is where the route ends (the entrance on the street, when Mapbox knows it).
 * [pin] is the building itself, used for the marker and the building highlight.
 */
data class RiderAddress(
    val streetAddress: String,
    val locality: String,
    val fullAddress: String,
    val point: Point,
    val pin: Point = point,
    val confident: Boolean = false,
    /** A named place (shop, restaurant, centre, station) rather than a street address. */
    val isPlace: Boolean = false
) {
    companion object {
        fun listToJson(addresses: List<RiderAddress>): String = JSONArray().apply {
            addresses.forEach { address ->
                put(JSONObject()
                    .put("street", address.streetAddress)
                    .put("locality", address.locality)
                    .put("full", address.fullAddress)
                    .put("lon", address.point.longitude())
                    .put("lat", address.point.latitude())
                    .put("pinLon", address.pin.longitude())
                    .put("pinLat", address.pin.latitude()))
            }
        }.toString()

        fun listFromJson(json: String?): List<RiderAddress> {
            if (json == null) return emptyList()
            return runCatching {
                val array = JSONArray(json)
                (0 until array.length()).mapNotNull { i ->
                    val item = array.optJSONObject(i) ?: return@mapNotNull null
                    val lon = item.optDouble("lon", Double.NaN)
                    val lat = item.optDouble("lat", Double.NaN)
                    val street = item.optString("street")
                    if (!lon.isFinite() || !lat.isFinite() || street.isBlank()) return@mapNotNull null
                    val point = Point.fromLngLat(lon, lat)
                    val pinLon = item.optDouble("pinLon", Double.NaN)
                    val pinLat = item.optDouble("pinLat", Double.NaN)
                    val pin = if (pinLon.isFinite() && pinLat.isFinite()) Point.fromLngLat(pinLon, pinLat) else point
                    RiderAddress(street, item.optString("locality"), item.optString("full"), point, pin)
                }
            }.getOrDefault(emptyList())
        }
    }
}

enum class AddressField { FROM, TO }

class AddressSearch(private val token: String, context: Context) {
    private val connectivity = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private fun online(): Boolean = connectivity?.getNetworkCapabilities(connectivity.activeNetwork)
        ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true

    /**
     * Searches addresses online. Text without a house number, like "Stockholm C" or
     * "Kista Galleria", also looks for named places. (Mapbox only offers offline search to
     * accounts it enables, so without internet the rider uses saved and recent places.)
     */
    suspend fun search(query: String, near: Point?): List<RiderAddress> {
        if (!online()) throw IOException("offline")
        val wantsPlaces = query.none { it.isDigit() }
        return coroutineScope {
            val places = async {
                if (wantsPlaces) runCatching { searchPlaces(query, near) }.getOrDefault(emptyList()) else emptyList()
            }
            // Nearest first: Mapbox can rank "Madenvägen 3, Smögen" (400 km away) above the one nearby.
            val streets = searchOnline(query, near).let { found ->
                if (near == null) found else found.sortedBy { RouteGeometry.distanceMeters(near, it.pin) }
            }
            // Address points often sit at the edge of the plot, far from the door. For the top
            // addresses, also offer the businesses registered at exactly that street and number
            // (e.g. "McDonald's, Madenvägen 3"), each as its own choice, listed just above it.
            val businesses = if (wantsPlaces) emptyList() else streets.take(2).map { address ->
                async { runCatching { businessesAt(address) }.getOrDefault(emptyList()) }
            }.awaitAll()
            val withBusinesses = streets.flatMapIndexed { i, address -> businesses.getOrElse(i) { emptyList() } + address }
            (places.await() + withBusinesses).distinctBy { it.fullAddress }.take(8)
        }
    }

    /** Businesses Mapbox lists at exactly [address]'s street and number, at their own location. */
    private suspend fun businessesAt(address: RiderAddress): List<RiderAddress> =
        withContext(Dispatchers.IO) {
            val uri = Uri.parse("https://api.mapbox.com/search/searchbox/v1/reverse")
                .buildUpon()
                .appendQueryParameter("longitude", address.pin.longitude().toString())
                .appendQueryParameter("latitude", address.pin.latitude().toString())
                .appendQueryParameter("types", "poi")
                .appendQueryParameter("language", "en")
                .appendQueryParameter("limit", "10")
                .appendQueryParameter("access_token", token)
            val street = address.streetAddress.trim().lowercase()
            val features = request(uri.build().toString()).optJSONArray("features") ?: return@withContext emptyList()
            (0 until features.length()).mapNotNull { i ->
                val properties = features.optJSONObject(i)?.optJSONObject("properties") ?: return@mapNotNull null
                val name = properties.cleanString("name")
                val where = properties.cleanString("full_address")
                // Same street and number only ("Madenvägen 3," not "Madenvägen 30,"), and not the address itself.
                if (name.isBlank() || name.equals(address.streetAddress, ignoreCase = true) ||
                    !where.lowercase().startsWith("$street,")) return@mapNotNull null
                val coordinates = properties.optJSONObject("coordinates") ?: return@mapNotNull null
                val pin = coordinates.pointOrNull() ?: return@mapNotNull null
                val entrance = coordinates.optJSONArray("routable_points")?.optJSONObject(0)?.pointOrNull() ?: pin
                RiderAddress(name, where, "$name, $where", entrance, pin, isPlace = true)
            }.distinctBy { it.streetAddress }
        }

    private suspend fun searchOnline(query: String, near: Point?): List<RiderAddress> =
        withContext(Dispatchers.IO) {
            require(query.trim().length >= 3) { "Enter a street and house number." }
            require(query.length <= 256 && !query.contains(';')) {
                "Use an address of up to 256 characters without semicolons."
            }
            val uri = Uri.parse("https://api.mapbox.com/search/geocode/v6/forward")
                .buildUpon()
                .appendQueryParameter("q", query.trim())
                .appendQueryParameter("access_token", token)
                .appendQueryParameter("country", "se")
                .appendQueryParameter("types", "address")
                .appendQueryParameter("language", "en")
                .appendQueryParameter("limit", "6")
                .appendQueryParameter("autocomplete", "true")
            near?.let {
                uri.appendQueryParameter("proximity", "${it.longitude()},${it.latitude()}")
            }
            parseFeatures(request(uri.build().toString()))
        }

    /** The street address at a point, used when another app shares only coordinates. */
    /**
     * The way in by road from where a bike route stops to the destination, e.g. a car-park
     * driveway that bike routes may not use but a moped can. Null if roads get no closer.
     */
    suspend fun roadApproach(from: Point, to: Point): List<Point>? =
        withContext(Dispatchers.IO) {
            if (!online()) return@withContext null
            val coordinates = "${from.longitude()},${from.latitude()};${to.longitude()},${to.latitude()}"
            val uri = Uri.parse("https://api.mapbox.com/directions/v5/mapbox/driving/$coordinates")
                .buildUpon()
                .appendQueryParameter("geometries", "geojson")
                .appendQueryParameter("overview", "full")
                .appendQueryParameter("exclude", "motorway,ferry")
                .appendQueryParameter("access_token", token)
            val route = runCatching { request(uri.build().toString()) }.getOrNull()
                ?.optJSONArray("routes")?.optJSONObject(0) ?: return@withContext null
            val line = route.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@withContext null
            val points = (0 until line.length()).mapNotNull { i ->
                line.optJSONArray(i)?.let { Point.fromLngLat(it.optDouble(0), it.optDouble(1)) }
            }
            val end = points.lastOrNull() ?: return@withContext null
            // Only worth showing if it gets clearly closer, and is a short way in, not a tour.
            val closer = RouteGeometry.distanceMeters(end, to) < RouteGeometry.distanceMeters(from, to) - 10
            if (closer && route.optDouble("distance", Double.MAX_VALUE) < 600.0) points + to else null
        }

    /**
     * Mapbox's walking path through [points] (e.g. kerb, crossing, kerb), with its length in
     * metres. Null offline, or when a point is more than 15 m from any footway, so the drawn
     * path never pretends to use a crossing the walking network doesn't reach.
     */
    suspend fun walkingPath(points: List<Point>): Pair<List<Point>, Double>? =
        withContext(Dispatchers.IO) {
            if (!online() || points.size < 2) return@withContext null
            val coordinates = points.joinToString(";") { "${it.longitude()},${it.latitude()}" }
            val uri = Uri.parse("https://api.mapbox.com/directions/v5/mapbox/walking/$coordinates")
                .buildUpon()
                .appendQueryParameter("geometries", "geojson")
                .appendQueryParameter("overview", "full")
                .appendQueryParameter("access_token", token)
            val response = runCatching { request(uri.build().toString()) }.getOrNull() ?: return@withContext null
            val snaps = response.optJSONArray("waypoints") ?: return@withContext null
            val inner = 1 until points.size - 1
            if (inner.any { (snaps.optJSONObject(it)?.optDouble("distance", 99.0) ?: 99.0) > 15.0 }) return@withContext null
            val route = response.optJSONArray("routes")?.optJSONObject(0) ?: return@withContext null
            val line = route.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@withContext null
            val path = (0 until line.length()).mapNotNull { i ->
                line.optJSONArray(i)?.let { Point.fromLngLat(it.optDouble(0), it.optDouble(1)) }
            }
            if (path.size < 2) null else path to route.optDouble("distance")
        }

    /**
     * Pedestrian crossings and traffic signals within [radius] metres of [center], from Mapbox's
     * map data (the same crosswalks drawn on the map). Needs internet; empty lists without it.
     */
    suspend fun crossingsNear(center: Point, radius: Int = 150): Pair<List<Point>, List<Point>> =
        withContext(Dispatchers.IO) {
            if (!online()) return@withContext emptyList<Point>() to emptyList()
            fun query(layer: String): List<Pair<Point, JSONObject>> {
                val uri = Uri.parse("https://api.mapbox.com/v4/mapbox.mapbox-streets-v8/tilequery/" +
                    "${center.longitude()},${center.latitude()}.json").buildUpon()
                    .appendQueryParameter("radius", radius.toString())
                    .appendQueryParameter("limit", "50")
                    .appendQueryParameter("layers", layer)
                    .appendQueryParameter("geometry", "point")
                    .appendQueryParameter("dedupe", "true")
                    .appendQueryParameter("access_token", token)
                val features = runCatching { request(uri.build().toString()) }.getOrNull()
                    ?.optJSONArray("features") ?: return emptyList()
                return (0 until features.length()).mapNotNull { i ->
                    val feature = features.optJSONObject(i) ?: return@mapNotNull null
                    val xy = feature.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
                    Point.fromLngLat(xy.optDouble(0), xy.optDouble(1)) to (feature.optJSONObject("properties") ?: JSONObject())
                }
            }
            val crosswalks = query("structure").filter { it.second.optString("type") == "crosswalk" }.map { it.first }
            val signals = query("road").filter {
                it.second.optString("class") == "traffic_signals" || it.second.optString("type") == "traffic_signals"
            }.map { it.first }
            crosswalks to signals
        }

    suspend fun reverse(point: Point): RiderAddress? =
        if (online()) runCatching { reverseOnline(point) }.getOrNull() else null

    private suspend fun reverseOnline(point: Point): RiderAddress? =
        withContext(Dispatchers.IO) {
            val uri = Uri.parse("https://api.mapbox.com/search/geocode/v6/reverse")
                .buildUpon()
                .appendQueryParameter("longitude", point.longitude().toString())
                .appendQueryParameter("latitude", point.latitude().toString())
                .appendQueryParameter("access_token", token)
                .appendQueryParameter("types", "address")
                .appendQueryParameter("language", "en")
                .appendQueryParameter("limit", "1")
            parseFeatures(request(uri.build().toString())).firstOrNull()
        }

    /** Follows a short link (maps.app.goo.gl) to the full map link it stands for. */
    suspend fun expandLink(link: String): String =
        withContext(Dispatchers.IO) {
            var current = link
            repeat(5) {
                val connection = URL(current).openConnection() as HttpURLConnection
                try {
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = 10000
                    connection.readTimeout = 10000
                    connection.requestMethod = "GET"
                    val next = connection.getHeaderField("Location")
                    if (connection.responseCode !in 300..399 || next.isNullOrBlank()) return@withContext current
                    current = URL(URL(current), next).toString()
                } finally {
                    connection.disconnect()
                }
            }
            current
        }

    /** Named places from Mapbox's place search (one request per search). */
    private suspend fun searchPlaces(query: String, near: Point?): List<RiderAddress> =
        withContext(Dispatchers.IO) {
            val uri = Uri.parse("https://api.mapbox.com/search/searchbox/v1/forward")
                .buildUpon()
                .appendQueryParameter("q", query.trim())
                .appendQueryParameter("access_token", token)
                .appendQueryParameter("country", "se")
                .appendQueryParameter("types", "poi")
                .appendQueryParameter("language", "en")
                .appendQueryParameter("limit", "5")
            near?.let { uri.appendQueryParameter("proximity", "${it.longitude()},${it.latitude()}") }
            val features = request(uri.build().toString()).optJSONArray("features") ?: return@withContext emptyList()
            (0 until features.length()).mapNotNull { i ->
                val properties = features.optJSONObject(i)?.optJSONObject("properties") ?: return@mapNotNull null
                val name = properties.cleanString("name").ifBlank { return@mapNotNull null }
                val where = properties.cleanString("full_address").ifBlank { properties.cleanString("place_formatted") }
                val coordinates = properties.optJSONObject("coordinates") ?: return@mapNotNull null
                val pin = coordinates.pointOrNull() ?: return@mapNotNull null
                val entrance = coordinates.optJSONArray("routable_points")?.optJSONObject(0)?.pointOrNull() ?: pin
                RiderAddress(name, where, listOf(name, where).filter { it.isNotBlank() }.joinToString(", "),
                    entrance, pin, isPlace = true)
            }
        }

    private fun request(url: String): JSONObject {
        val connection = URL(url).openConnection() as HttpURLConnection
        val started = System.currentTimeMillis()
        // For the app log: which Mapbox service, never the token or the address searched for.
        val service = URL(url).path.split('/').filter { it.isNotBlank() }.take(3).joinToString("/")
        try {
            connection.connectTimeout = 8000
            connection.readTimeout = 10000
            connection.requestMethod = "GET"
            val code = runCatching { connection.responseCode }.getOrElse { error ->
                AppLog.error("http_failed", org.json.JSONObject().put("service", service).put("error", error.toString())
                    .put("ms", System.currentTimeMillis() - started), withSystemLog = false)
                throw error
            }
            if (code !in 200..299) {
                AppLog.error("http_failed", org.json.JSONObject().put("service", service).put("code", code)
                    .put("ms", System.currentTimeMillis() - started), withSystemLog = false)
                throw IllegalStateException(when (code) {
                    401 -> "Mapbox rejected the access token."
                    403 -> "Address search is unavailable for this Mapbox account/token."
                    429 -> "Address-search limit reached. Try again later."
                    else -> "Address search failed (HTTP $code)."
                })
            }
            return connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        } finally {
            connection.disconnect()
        }
    }

    private fun parseFeatures(json: JSONObject): List<RiderAddress> {
        val features = json.optJSONArray("features") ?: return emptyList()
        return buildList {
            for (i in 0 until features.length()) {
                val feature = features.optJSONObject(i) ?: continue
                val properties = feature.optJSONObject("properties") ?: continue
                if (properties.optString("feature_type") != "address") continue
                val street = properties.cleanString("name_preferred")
                    .ifBlank { properties.cleanString("name") }
                val place = properties.cleanString("place_formatted")
                val full = properties.cleanString("full_address")
                    .ifBlank { listOf(street, place).filter { it.isNotBlank() }.joinToString(", ") }
                val coordinates = properties.optJSONObject("coordinates")
                var pin = coordinates?.pointOrNull()
                if (pin == null) {
                    val xy = feature.optJSONObject("geometry")?.optJSONArray("coordinates")
                    if (xy != null && xy.length() >= 2) {
                        val lon = xy.optDouble(0, Double.NaN)
                        val lat = xy.optDouble(1, Double.NaN)
                        if (lon.isFinite() && lat.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0) {
                            pin = Point.fromLngLat(lon, lat)
                        }
                    }
                }
                val routable = coordinates?.optJSONArray("routable_points")
                var routePoint: Point? = null
                if (routable != null) {
                    for (r in 0 until routable.length()) {
                        val item = routable.optJSONObject(r) ?: continue
                        if (item.optString("name") == "default") {
                            routePoint = item.pointOrNull()
                            if (routePoint != null) break
                        }
                    }
                }
                routePoint = routePoint ?: pin
                val confidence = properties.optJSONObject("match_code")?.optString("confidence")
                if (routePoint != null && street.isNotBlank()) {
                    add(RiderAddress(street, place, full, routePoint, pin ?: routePoint,
                        confident = confidence == "exact" || confidence == "high"))
                }
            }
        }.distinctBy { it.fullAddress }
    }

    private fun JSONObject.cleanString(key: String): String =
        if (isNull(key)) "" else optString(key).trim()

    private fun JSONObject.pointOrNull(): Point? {
        val lon = optDouble("longitude", Double.NaN)
        val lat = optDouble("latitude", Double.NaN)
        return if (lon.isFinite() && lat.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0) {
            Point.fromLngLat(lon, lat)
        } else null
    }
}
