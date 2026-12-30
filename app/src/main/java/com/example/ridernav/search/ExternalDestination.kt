package com.example.ridernav.search

import java.net.URI
import java.net.URLDecoder

/** A destination handed to RiderNav by another app: exact coordinates, or an address to look up. */
sealed interface ExternalDestination {
    data class Coordinates(val latitude: Double, val longitude: Double, val label: String?) : ExternalDestination
    data class Query(val text: String) : ExternalDestination
}

/**
 * Reads the links and text that delivery and map apps send when they "open in maps":
 * geo: URIs, google.navigation:, Google Maps and Waze links, and plain shared addresses.
 */
object ExternalDestinationParser {
    private val linkPattern = Regex("""(https?://\S+|geo:\S+|google\.navigation:\S+|waze://\S+)""", RegexOption.IGNORE_CASE)
    private val coordinatePattern = Regex("""^\s*(-?\d{1,3}(?:\.\d+)?)\s*,\s*(-?\d{1,3}(?:\.\d+)?)\s*(?:\((.*)\))?\s*$""")
    private val atPattern = Regex("""@(-?\d{1,3}\.\d+),(-?\d{1,3}\.\d+)""")
    private val shortLinkHosts = setOf("maps.app.goo.gl", "goo.gl", "g.co")

    /** A link that must be followed (redirects) before it names a place. */
    fun shortLink(text: String): String? = findLink(text)?.takeIf { link ->
        val host = runCatching { URI(link).host?.lowercase() }.getOrNull()
        host in shortLinkHosts
    }

    fun parse(raw: String?): ExternalDestination? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        findLink(text)?.let { link -> parseLink(link)?.let { return it } }
        // Plain shared text: use it as an address, on one line.
        val address = text.lines().map { it.trim() }.filter { it.isNotEmpty() && linkPattern.find(it) == null }
            .joinToString(", ").replace(";", ",").take(256)
        if (address.length < 3) return null
        return coordinates(address, null) ?: ExternalDestination.Query(address)
    }

    private fun findLink(text: String): String? {
        // A link handed over on its own (an intent's data) may contain spaces: take the whole line.
        val firstLine = text.lineSequence().first().trim()
        if (linkPattern.matchAt(firstLine, 0) != null && text.lines().size == 1) return firstLine
        val link = linkPattern.find(text)?.value?.trimEnd('.', ',') ?: return null
        // Drop a closing bracket that belongs to the surrounding sentence, not to a "(label)".
        return if (link.endsWith(")") && !link.contains("(")) link.dropLast(1) else link
    }

    private fun parseLink(link: String): ExternalDestination? {
        val lower = link.lowercase()
        return when {
            lower.startsWith("geo:") -> parseGeo(link.substring(4))
            lower.startsWith("google.navigation:") -> {
                val params = queryParams(link.substringAfter(':'))
                place(params["q"]) ?: place(params["ll"])
            }
            lower.startsWith("waze://") -> {
                val params = queryParams(link.substringAfter('?', ""))
                waze(params)
            }
            else -> parseWeb(link)
        }
    }

    private fun parseGeo(body: String): ExternalDestination? {
        val coordinatePart = body.substringBefore('?').substringBefore(';')
        val params = queryParams(body.substringAfter('?', ""))
        val pin = coordinates(coordinatePart, null) as? ExternalDestination.Coordinates
        val query = params["q"]?.takeIf { it.isNotBlank() }
        val queryPlace = query?.let { place(it) }
        return when {
            queryPlace is ExternalDestination.Coordinates -> queryPlace
            pin != null && !(pin.latitude == 0.0 && pin.longitude == 0.0) -> pin.copy(label = query)
            queryPlace != null -> queryPlace
            else -> null
        }
    }

    private fun parseWeb(link: String): ExternalDestination? {
        val uri = runCatching { URI(link.replace(" ", "%20")) }.getOrNull() ?: return null
        val host = uri.host?.lowercase().orEmpty()
        val params = queryParams(uri.rawQuery.orEmpty())
        if (host.endsWith("waze.com")) return waze(params)
        if (!host.contains("google.") && host != "maps.google.com") return null
        listOf("destination", "daddr", "q", "query", "ll").forEach { key ->
            place(params[key])?.let { return it }
        }
        val path = URLDecoder.decode(uri.rawPath.orEmpty().replace("+", "%2B"), "UTF-8")
        atPattern.find(path)?.let { match ->
            val name = Regex("""/place/([^/]+)""").find(path)?.groupValues?.get(1)?.replace('+', ' ')
            return coordinates("${match.groupValues[1]},${match.groupValues[2]}", name)
        }
        // /maps/dir/<from>/<to> or /maps/place/<name> or /maps/search/<query>
        val segments = path.split('/').filter { it.isNotBlank() && !it.startsWith("@") && !it.startsWith("data=") }
        val marker = segments.indexOfFirst { it in setOf("dir", "place", "search") }
        if (marker >= 0) {
            val target = segments.drop(marker + 1).lastOrNull()?.replace('+', ' ')
            return place(target)
        }
        return null
    }

    private fun waze(params: Map<String, String>): ExternalDestination? =
        place(params["ll"])?.let { found ->
            if (found is ExternalDestination.Coordinates) found.copy(label = params["q"]?.takeIf { it.isNotBlank() })
            else found
        } ?: place(params["q"])

    /** "lat,lng", "lat,lng(label)" or an address. */
    private fun place(value: String?): ExternalDestination? {
        val text = value?.trim().orEmpty()
        if (text.length < 3) return null
        return coordinates(text, null) ?: ExternalDestination.Query(text.replace(";", ",").take(256))
    }

    private fun coordinates(text: String, label: String?): ExternalDestination? {
        val match = coordinatePattern.matchEntire(text) ?: return null
        val lat = match.groupValues[1].toDoubleOrNull() ?: return null
        val lng = match.groupValues[2].toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lng !in -180.0..180.0) return null
        val name = match.groupValues[3].takeIf { it.isNotBlank() } ?: label
        return ExternalDestination.Coordinates(lat, lng, name?.trim())
    }

    private fun queryParams(query: String): Map<String, String> = query.split('&')
        .mapNotNull { part ->
            val key = part.substringBefore('=', "").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val value = part.substringAfter('=', "")
            key.lowercase() to runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
        }.toMap()
}
