package com.example.ridernav.navigation

import com.mapbox.geojson.Point
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.sinh
import kotlin.math.tan

/** Just enough of the Mapbox Vector Tile format to read the lines in a tile's "road" layer. */
object VectorTiles {
    private val skipped = setOf("major_rail", "minor_rail", "service_rail", "aerialway", "ferry", "golf")

    fun tileOf(p: Point, z: Int): Pair<Int, Int> {
        val n = 1 shl z
        val x = floor((p.longitude() + 180.0) / 360.0 * n).toInt()
        val y = floor((1.0 - asinh(tan(Math.toRadians(p.latitude()))) / PI) / 2.0 * n).toInt()
        return x to y
    }

    fun roadWays(data: ByteArray, z: Int, x: Int, y: Int): List<MapWay> {
        val ways = mutableListOf<MapWay>()
        val tile = Pbf(data, 0, data.size)
        while (tile.next()) {
            if (tile.field == 3 && tile.wire == 2) readLayer(tile.message(), z, x, y, ways) else tile.skip()
        }
        return ways
    }

    private fun readLayer(layer: Pbf, z: Int, x: Int, y: Int, out: MutableList<MapWay>) {
        var name = ""
        var extent = 4096
        val keys = mutableListOf<String>()
        val values = mutableListOf<String?>()
        val features = mutableListOf<Pbf>()
        while (layer.next()) {
            when {
                layer.field == 1 && layer.wire == 2 -> name = layer.string()
                layer.field == 2 && layer.wire == 2 -> features += layer.message()
                layer.field == 3 && layer.wire == 2 -> keys += layer.string()
                layer.field == 4 && layer.wire == 2 -> {
                    val value = layer.message()
                    var text: String? = null
                    while (value.next()) if (value.field == 1 && value.wire == 2) text = value.string() else value.skip()
                    values += text
                }
                layer.field == 5 && layer.wire == 0 -> extent = layer.varint().toInt()
                else -> layer.skip()
            }
        }
        if (name != "road") return
        val n = (1 shl z).toDouble()
        for (feature in features) {
            var tags = IntArray(0)
            var type = 0
            var geometry = IntArray(0)
            while (feature.next()) {
                when {
                    feature.field == 2 && feature.wire == 2 -> tags = feature.packed()
                    feature.field == 3 && feature.wire == 0 -> type = feature.varint().toInt()
                    feature.field == 4 && feature.wire == 2 -> geometry = feature.packed()
                    else -> feature.skip()
                }
            }
            if (type != 2) continue
            val props = HashMap<String, String?>()
            for (t in 0 until tags.size - 1 step 2) {
                val key = keys.getOrNull(tags[t]) ?: continue
                props[key] = values.getOrNull(tags[t + 1])
            }
            if (props["class"] in skipped) continue
            val cycleway = props["type"] == "cycleway"
            val oneway = props["oneway"] == "true"
            // Commands: MoveTo starts a line, LineTo extends it; coordinates are zigzag deltas.
            var i = 0
            var cx = 0
            var cy = 0
            var current: MutableList<Point>? = null
            while (i < geometry.size) {
                val command = geometry[i] and 7
                val count = geometry[i] ushr 3
                i++
                if (command != 1 && command != 2) continue
                repeat(count) {
                    if (i + 1 >= geometry.size) return@repeat
                    cx += zigzag(geometry[i])
                    cy += zigzag(geometry[i + 1])
                    i += 2
                    val px = (x + cx.toDouble() / extent) / n
                    val py = (y + cy.toDouble() / extent) / n
                    val point = Point.fromLngLat(px * 360.0 - 180.0, Math.toDegrees(atan(sinh(PI * (1 - 2 * py)))))
                    if (command == 1) {
                        current?.takeIf { it.size > 1 }?.let { out += MapWay(it, cycleway, oneway) }
                        current = mutableListOf(point)
                    } else current?.add(point)
                }
            }
            current?.takeIf { it.size > 1 }?.let { out += MapWay(it, cycleway, oneway) }
        }
    }

    private fun zigzag(v: Int): Int = (v ushr 1) xor -(v and 1)

    /** A minimal protobuf reader over part of a byte array. */
    private class Pbf(private val buf: ByteArray, private var pos: Int, private val end: Int) {
        var field = 0
            private set
        var wire = 0
            private set

        fun next(): Boolean {
            if (pos >= end) return false
            val key = varint()
            field = (key ushr 3).toInt()
            wire = (key and 7).toInt()
            return true
        }

        fun varint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                val b = buf[pos++].toInt() and 0xff
                result = result or ((b and 0x7f).toLong() shl shift)
                if (b < 0x80) return result
                shift += 7
            }
        }

        fun message(): Pbf {
            val length = varint().toInt()
            val sub = Pbf(buf, pos, pos + length)
            pos += length
            return sub
        }

        fun string(): String {
            val length = varint().toInt()
            val text = String(buf, pos, length, Charsets.UTF_8)
            pos += length
            return text
        }

        fun packed(): IntArray {
            val length = varint().toInt()
            val stop = pos + length
            val out = ArrayList<Int>()
            while (pos < stop) out += varint().toInt()
            return out.toIntArray()
        }

        fun skip() {
            when (wire) {
                0 -> varint()
                1 -> pos += 8
                2 -> pos += varint().toInt()
                5 -> pos += 4
                else -> throw IllegalStateException("Unsupported protobuf wire type $wire")
            }
        }
    }
}
