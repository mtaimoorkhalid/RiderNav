package com.example.ridernav.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.example.ridernav.MapTheme
import com.example.ridernav.RiderViewModel
import com.example.ridernav.map.RiderMap
import com.example.ridernav.map.SunClock
import kotlinx.coroutines.delay

/** Redraws the map whenever the ride, the route or the screen changes. */
@Composable
fun MapEffects(model: RiderViewModel, map: RiderMap) {
    // Day or night map; checked every minute so it changes at sunset and sunrise.
    LaunchedEffect(model.mapTheme) {
        while (true) {
            val here = model.currentPoint
            map.loadMapStyle(when (model.mapTheme) {
                MapTheme.DAY -> false
                MapTheme.NIGHT -> true
                MapTheme.AUTO -> SunClock.isNight(here?.latitude() ?: 59.33, here?.longitude() ?: 18.07,
                    System.currentTimeMillis())
            })
            delay(60_000)
        }
    }
    LaunchedEffect(model.locationRevision, model.active, map.styleReady, map.screenVisible) {
        if (map.styleReady && map.screenVisible) {
            if (model.active) {
                map.updateAnimatedLocation()
            } else map.centerOnFirstFix()
        }
    }
    LaunchedEffect(model.routeRevision, map.styleReady, map.screenVisible) {
        if (map.styleReady && map.screenVisible) {
            map.drawRoute()
            if (!model.active) map.fitRoute()
        }
    }
    LaunchedEffect(model.latestProgress, model.routeRevision, model.active, map.styleReady, map.screenVisible) {
        if (map.styleReady && map.screenVisible) {
            map.drawManeuverArrow()
            model.latestProgress?.takeIf { model.active }?.let { map.showRouteProgress(it) }
        }
    }
    // Starting or ending a ride redraws the full route (nothing ridden yet / preview again).
    LaunchedEffect(model.active) {
        if (map.styleReady && map.screenVisible) map.drawRoute()
    }
    LaunchedEffect(model.nearArrival, model.arrived, model.destination, map.styleReady) {
        if (map.styleReady) map.highlightEntrance()
    }
    LaunchedEffect(model.crossHere, map.styleReady) {
        if (map.styleReady) map.drawCrossHere()
    }
    LaunchedEffect(model.closedList, map.styleReady) {
        if (map.styleReady) map.drawClosures()
    }
    LaunchedEffect(model.destination, model.fromAddress, model.fromGps, map.styleReady, map.screenVisible) {
        if (map.styleReady && map.screenVisible) {
            map.drawMarkers()
            map.highlightDestinationBuilding()
            map.drawLastBit()
        }
    }
    LaunchedEffect(model.cameraCommand, map.styleReady, map.screenVisible) {
        if (map.styleReady && map.screenVisible && model.cameraCommand > 0) {
            if (model.wantOverview) map.fitRoute() else map.centerHere()
        }
    }
}
