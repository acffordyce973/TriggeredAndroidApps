package com.antigravity.triggeredwallpaper.engine

import android.location.Location
import com.antigravity.triggeredcore.model.TokenKeyHelper
import com.antigravity.triggeredcore.model.UserToken
import com.antigravity.triggeredwallpaper.model.AppSettings
import com.antigravity.triggeredwallpaper.model.ChargingCondition
import com.antigravity.triggeredwallpaper.model.DeviceState
import com.antigravity.triggeredwallpaper.model.FoldCondition
import com.antigravity.triggeredwallpaper.model.FolderSet
import com.antigravity.triggeredwallpaper.model.GeofenceArea
import com.antigravity.triggeredwallpaper.model.OrientationCondition
import com.antigravity.triggeredwallpaper.model.WallpaperTarget

object ConditionEvaluator {

	fun evaluateMatchingSet(
		objDeviceState: DeviceState,
		targetScreen: WallpaperTarget,
		listFolderSets: List<FolderSet>,
		listGeofences: List<GeofenceArea>,
		objSettings: AppSettings? = null,
		listUserTokens: List<UserToken> = emptyList()
	): FolderSet? {
		// 1. Quick Settings Tile override:
		// When active, force the enabled set marked with Quick Tile trigger regardless of other conditions and triggers
		if (objSettings?.boolQuickTileActive == true) {
			val objQuickTileSet = listFolderSets.firstOrNull { objSet ->
				objSet.boolIsEnabled &&
					objSet.boolQuickTileEnabled &&
					(objSet.wallpaperTarget == WallpaperTarget.BOTH || objSet.wallpaperTarget == targetScreen)
			}
			if (objQuickTileSet != null) {
				return objQuickTileSet
			}
		}

		val boolIgnoreUnsupported = objSettings?.boolIgnoreUnsupportedConditions ?: true
		val listMatchingSets = listFolderSets.filter { objSet ->
			isSetMatching(objSet, objDeviceState, targetScreen, listGeofences, boolIgnoreUnsupported, listUserTokens)
		}

		if (listMatchingSets.isEmpty()) {
			return null
		}

		// Calculate specificity score so more specific rules take precedence over generic (ANY) rules
		return listMatchingSets.maxByOrNull { objSet ->
			calculateSpecificityScore(objSet)
		}
	}

	fun isSetMatching(
		objSet: FolderSet,
		objDeviceState: DeviceState,
		targetScreen: WallpaperTarget,
		listGeofences: List<GeofenceArea>,
		boolIgnoreUnsupported: Boolean = true,
		listUserTokens: List<UserToken> = emptyList()
	): Boolean {
		// 0. Enabled check
		if (!objSet.boolIsEnabled) {
			return false
		}

		// 1. Target screen
		if (objSet.wallpaperTarget != WallpaperTarget.BOTH && objSet.wallpaperTarget != targetScreen) {
			return false
		}

		// 2. Orientation
		if (objSet.orientationCondition != OrientationCondition.ANY &&
			objSet.orientationCondition != objDeviceState.orientationCondition
		) {
			return false
		}

		// 3. Fold posture
		// If the device does not have fold/hinge hardware and ignore unsupported is enabled, ignore fold condition
		val boolSkipFoldCheck = boolIgnoreUnsupported && !objDeviceState.boolSupportsFold
		if (!boolSkipFoldCheck) {
			if (objSet.foldCondition != FoldCondition.ANY &&
				objSet.foldCondition != objDeviceState.foldCondition
			) {
				return false
			}
		}

		// 4. Charging
		when (objSet.chargingCondition) {
			ChargingCondition.CHARGING -> if (!objDeviceState.boolCharging) return false
			ChargingCondition.DISCHARGING -> if (objDeviceState.boolCharging) return false
			ChargingCondition.ANY -> Unit
		}

		// 5. Time window
		if (!objSet.timeWindowCondition.isWithinTimeWindow(objDeviceState.intHour, objDeviceState.intMinute)) {
			return false
		}

		// 6. Days of week (1 = Mon .. 7 = Sun)
		if (objSet.listDaysOfWeek.isNotEmpty() && !objSet.listDaysOfWeek.contains(objDeviceState.intDayOfWeek)) {
			return false
		}

		// 7. Months (1 = Jan .. 12 = Dec)
		if (objSet.listMonths.isNotEmpty() && !objSet.listMonths.contains(objDeviceState.intMonth)) {
			return false
		}

		// 8. Geofence (supports specific geofence ID or blank ID = "Any" saved location)
		if (objSet.geofenceCondition.boolEnabled) {
			val boolSkipLocationCheck = boolIgnoreUnsupported && !objDeviceState.boolSupportsLocation
			if (!boolSkipLocationCheck) {
				val doubleLat = objDeviceState.doubleLatitude
				val doubleLon = objDeviceState.doubleLongitude
				if (doubleLat == null || doubleLon == null) {
					return false
				}

				if (objSet.geofenceCondition.stringGeofenceId.isBlank()) {
					if (listGeofences.isEmpty()) return false
					val boolInsideAny = listGeofences.any { objGeo ->
						computeDistanceMeters(doubleLat, doubleLon, objGeo.doubleLatitude, objGeo.doubleLongitude) <= objGeo.floatRadiusMeters
					}
					if (boolInsideAny != objSet.geofenceCondition.boolInside) {
						return false
					}
				} else {
					val setTargetIds = TokenKeyHelper.expandGeofenceSelection(
						objSet.geofenceCondition.stringGeofenceId,
						listUserTokens
					)
					val listTargets = listGeofences.filter { it.stringId in setTargetIds }
					if (listTargets.isEmpty()) return false
					val boolInside = listTargets.any { objTargetArea ->
						computeDistanceMeters(
							doubleLat,
							doubleLon,
							objTargetArea.doubleLatitude,
							objTargetArea.doubleLongitude
						) <= objTargetArea.floatRadiusMeters
					}
					if (boolInside != objSet.geofenceCondition.boolInside) {
						return false
					}
				}
			}
		}

		return true
	}

	/**
	 * Computes distance in meters between two WGS84 coordinates with a pure-JVM Haversine fallback
	 * so unit tests execute cleanly outside the Android runtime.
	 *
	 * @param doubleLat1 First latitude in degrees.
	 * @param doubleLon1 First longitude in degrees.
	 * @param doubleLat2 Second latitude in degrees.
	 * @param doubleLon2 Second longitude in degrees.
	 * @return Distance in meters.
	 */
	internal fun computeDistanceMeters(
		doubleLat1: Double,
		doubleLon1: Double,
		doubleLat2: Double,
		doubleLon2: Double
	): Double {
		return try {
			val arrayDistances = FloatArray(1)
			Location.distanceBetween(doubleLat1, doubleLon1, doubleLat2, doubleLon2, arrayDistances)
			if (arrayDistances[0] > 0f || (doubleLat1 == doubleLat2 && doubleLon1 == doubleLon2)) {
				arrayDistances[0].toDouble()
			} else {
				haversineMeters(doubleLat1, doubleLon1, doubleLat2, doubleLon2)
			}
		} catch (objException: Throwable) {
			haversineMeters(doubleLat1, doubleLon1, doubleLat2, doubleLon2)
		}
	}

	private fun haversineMeters(
		doubleLat1: Double,
		doubleLon1: Double,
		doubleLat2: Double,
		doubleLon2: Double
	): Double {
		val doubleEarthRadius = 6371000.0
		val doubleDLat = Math.toRadians(doubleLat2 - doubleLat1)
		val doubleDLon = Math.toRadians(doubleLon2 - doubleLon1)
		val doubleA = kotlin.math.sin(doubleDLat / 2) * kotlin.math.sin(doubleDLat / 2) +
			kotlin.math.cos(Math.toRadians(doubleLat1)) * kotlin.math.cos(Math.toRadians(doubleLat2)) *
			kotlin.math.sin(doubleDLon / 2) * kotlin.math.sin(doubleDLon / 2)
		val doubleC = 2 * kotlin.math.atan2(kotlin.math.sqrt(doubleA), kotlin.math.sqrt(1.0 - doubleA))
		return doubleEarthRadius * doubleC
	}

	fun calculateSpecificityScore(objSet: FolderSet): Int {
		var intScore = 0
		if (objSet.wallpaperTarget != WallpaperTarget.BOTH) intScore += 10
		if (objSet.orientationCondition != OrientationCondition.ANY) intScore += 10
		if (objSet.foldCondition != FoldCondition.ANY) intScore += 15
		if (objSet.chargingCondition != ChargingCondition.ANY) intScore += 5
		if (objSet.timeWindowCondition.boolEnabled) intScore += 20
		if (objSet.listDaysOfWeek.isNotEmpty()) intScore += 10
		if (objSet.listMonths.isNotEmpty()) intScore += 15
		if (objSet.geofenceCondition.boolEnabled) {
			intScore += if (objSet.geofenceCondition.stringGeofenceId.isBlank()) 20 else 25
		}
		return intScore
	}
}
