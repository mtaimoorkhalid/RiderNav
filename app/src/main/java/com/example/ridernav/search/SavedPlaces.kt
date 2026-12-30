package com.example.ridernav.search

import com.example.ridernav.recording.json
import org.json.JSONArray
import org.json.JSONObject

/** A place the rider named and keeps, like "Moped" or "Home". */
data class SavedPlace(val name: String, val address: RiderAddress) {
    companion object {
        const val MAX = 12

        fun listToJson(places: List<SavedPlace>): String = JSONArray().apply {
            places.forEach { place ->
                put(JSONObject()
                    .put("name", place.name)
                    .put("address", JSONArray(RiderAddress.listToJson(listOf(place.address))).getJSONObject(0)))
            }
        }.toString()

        fun listFromJson(json: String?): List<SavedPlace> {
            if (json == null) return emptyList()
            return runCatching {
                val array = JSONArray(json)
                (0 until array.length()).mapNotNull { i ->
                    val item = array.optJSONObject(i) ?: return@mapNotNull null
                    val address = RiderAddress.listFromJson(JSONArray().put(item.optJSONObject("address")).toString())
                        .firstOrNull() ?: return@mapNotNull null
                    SavedPlace(item.optString("name").ifBlank { address.streetAddress }, address)
                }
            }.getOrDefault(emptyList())
        }
    }
}
