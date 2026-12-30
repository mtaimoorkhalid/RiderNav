package com.example.ridernav.map

import android.content.Context
import androidx.compose.ui.graphics.Color
import com.mapbox.geojson.FeatureCollection
import com.mapbox.geojson.LineString
import com.mapbox.geojson.Point
import com.mapbox.maps.Style
import com.mapbox.maps.extension.style.StyleContract
import com.mapbox.maps.extension.style.expressions.generated.Expression
import com.mapbox.maps.extension.style.image.image
import com.mapbox.maps.extension.style.layers.Layer
import com.mapbox.maps.extension.style.layers.addLayer
import com.mapbox.maps.extension.style.layers.addLayerBelow
import com.mapbox.maps.extension.style.layers.generated.SymbolLayer
import com.mapbox.maps.extension.style.layers.generated.fillLayer
import com.mapbox.maps.extension.style.layers.generated.lineLayer
import com.mapbox.maps.extension.style.layers.generated.symbolLayer
import com.mapbox.maps.extension.style.layers.getLayer
import com.mapbox.maps.extension.style.layers.getLayerAs
import com.mapbox.maps.extension.style.layers.properties.generated.IconRotationAlignment
import com.mapbox.maps.extension.style.layers.properties.generated.LineCap
import com.mapbox.maps.extension.style.layers.properties.generated.LineJoin
import com.mapbox.maps.extension.style.layers.properties.generated.TextAnchor
import com.mapbox.maps.extension.style.layers.properties.generated.Visibility
import com.mapbox.maps.extension.style.sources.addSource
import com.mapbox.maps.extension.style.sources.generated.geoJsonSource
import com.mapbox.maps.extension.style.style
import com.mapbox.navigation.ui.maps.NavigationStyles
import com.mapbox.navigation.ui.maps.route.RouteLayerConstants
import com.mapbox.navigation.ui.maps.route.arrow.api.MapboxRouteArrowView
import com.mapbox.navigation.ui.maps.route.arrow.model.RouteArrowOptions
import com.mapbox.navigation.ui.maps.route.line.api.MapboxRouteLineView
import com.mapbox.navigation.ui.maps.route.line.model.MapboxRouteLineViewOptions
import com.mapbox.navigation.ui.maps.route.line.model.RouteLineColorResources
import com.mapbox.navigation.ui.maps.route.line.model.RouteLineScaleExpressions

/**
 * Both map styles already carry Mapbox's street data in their "composite" source, so RiderNav's
 * own layers (house numbers, restaurants, cycle tracks) reuse it instead of loading it again.
 */
private const val DETAILS_SOURCE = "composite"
internal const val BUILDING_SOURCE = "rider-destination-building-source"
internal const val CLOSURES_SOURCE = "rider-closures-source"
internal const val ENTRANCE_SOURCE = "rider-entrance-source"
internal const val LAST_BIT_SOURCE = "rider-last-bit-source"
internal const val CROSS_SOURCE = "rider-cross-source"
internal const val CLOSURES_LAYER = "rider-closures"
internal const val ROUTE_LABELS_SOURCE = "rider-route-labels-source"
internal const val ROUTE_LABELS_LAYER = "rider-route-labels"

/** The views that draw the route line and the turn arrow on a loaded style. */
class RouteViews(val routeLine: MapboxRouteLineView, val arrow: MapboxRouteArrowView)

/** The day or night base map with house numbers and restaurants. */
fun riderStyle(night: Boolean): StyleContract.StyleExtension {
    val halo = if (night) "#1B232C" else "#FFFFFF"
    return style(if (night) NavigationStyles.NAVIGATION_NIGHT_STYLE else Style.MAPBOX_STREETS) {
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
    }
}

/** Adds what RiderNav draws itself: destination, closed paths, cycle tracks, route and labels. */
fun addRiderLayers(loadedStyle: Style, night: Boolean, context: Context): RouteViews {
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
    val routeLine = MapboxRouteLineView(MapboxRouteLineViewOptions.Builder(context)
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
    val arrowOptions = RouteArrowOptions.Builder(context)
        .withAboveLayerId(RouteLayerConstants.TOP_LEVEL_ROUTE_LINE_LAYER_ID)
        .withArrowColor(android.graphics.Color.WHITE)
        .withArrowCasingColor(android.graphics.Color.rgb(20, 72, 117))
        .withArrowShaftScalingExpression(arrowScale(1.7, 8.5))
        .withArrowShaftCasingScalingExpression(arrowScale(2.8, 13.0))
        .withArrowheadScalingExpression(arrowScale(0.14, 0.55))
        .withArrowheadCasingScalingExpression(arrowScale(0.135, 0.545))
        .build()
    return RouteViews(routeLine, MapboxRouteArrowView(arrowOptions))
}
