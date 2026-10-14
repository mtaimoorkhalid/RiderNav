package com.example.ridernav

import android.net.Uri
import com.mapbox.geojson.Point
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class RiderAddress(
    val streetAddress: String,
    val locality: String,
    val fullAddress: String,
    val point: Point
) {
    companion object {
        fun listToJson(addresses: List<RiderAddress>): String = JSONArray().apply {
            addresses.forEach { address ->
                put(JSONObject()
                    .put("street", address.streetAddress)
                    .put("locality", address.locality)
                    .put("full", address.fullAddress)
                    .put("lon", address.point.longitude())
                    .put("lat", address.point.latitude()))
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
                    if (!lon.isFinite() || !lat.isFinite() || street.isBlank()) null
                    else RiderAddress(street, item.optString("locality"), item.optString("full"),
                        Point.fromLngLat(lon, lat))
                }
            }.getOrDefault(emptyList())
        }
    }
}

enum class AddressField { FROM, TO }

class AddressSearch(private val token: String) {
    suspend fun search(query: String, near: Point?): List<RiderAddress> =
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
            val connection = URL(uri.build().toString()).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 15000
                connection.readTimeout = 15000
                connection.requestMethod = "GET"
                val code = connection.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException(when (code) {
                        401 -> "Mapbox rejected the access token."
                        403 -> "Address search is unavailable for this Mapbox account/token."
                        429 -> "Address-search limit reached. Try again later."
                        else -> "Address search failed (HTTP $code)."
                    })
                }
                val json = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
                val features = json.optJSONArray("features") ?: return@withContext emptyList()
                buildList {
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
                        routePoint = routePoint ?: coordinates?.pointOrNull()
                        if (routePoint == null) {
                            val xy = feature.optJSONObject("geometry")?.optJSONArray("coordinates")
                            if (xy != null && xy.length() >= 2) {
                                val lon = xy.optDouble(0, Double.NaN)
                                val lat = xy.optDouble(1, Double.NaN)
                                if (lon.isFinite() && lat.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0) {
                                    routePoint = Point.fromLngLat(lon, lat)
                                }
                            }
                        }
                        if (routePoint != null && street.isNotBlank()) {
                            add(RiderAddress(street, place, full, routePoint))
                        }
                    }
                }.distinctBy { it.fullAddress }
            } finally {
                connection.disconnect()
            }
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
