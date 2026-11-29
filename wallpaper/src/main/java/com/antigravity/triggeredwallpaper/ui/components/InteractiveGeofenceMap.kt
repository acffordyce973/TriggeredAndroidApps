package com.antigravity.triggeredwallpaper.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.antigravity.triggeredcore.ui.components.InteractiveGeofenceMap as CoreInteractiveGeofenceMap

/**
 * Delegates to the shared `:core` [CoreInteractiveGeofenceMap] component.
 */
@Composable
fun InteractiveGeofenceMap(
	doubleLatitude: Double,
	doubleLongitude: Double,
	floatRadiusMeters: Float,
	modifier: Modifier = Modifier,
	onLocationChanged: (Double, Double) -> Unit
) {
	CoreInteractiveGeofenceMap(
		doubleLatitude = doubleLatitude,
		doubleLongitude = doubleLongitude,
		floatRadiusMeters = floatRadiusMeters,
		modifier = modifier,
		onLocationChanged = onLocationChanged
	)
}
