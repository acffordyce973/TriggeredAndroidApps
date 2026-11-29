package com.antigravity.triggeredwallpaper.engine

import com.antigravity.triggeredwallpaper.model.ChargingCondition
import com.antigravity.triggeredwallpaper.model.ConflictInfo
import com.antigravity.triggeredwallpaper.model.FoldCondition
import com.antigravity.triggeredwallpaper.model.FolderSet
import com.antigravity.triggeredwallpaper.model.OrientationCondition
import com.antigravity.triggeredwallpaper.model.TimeWindowCondition
import com.antigravity.triggeredwallpaper.model.WallpaperTarget

object ConflictDetector {

	fun detectConflicts(listFolderSets: List<FolderSet>): List<ConflictInfo> {
		val listConflicts = mutableListOf<ConflictInfo>()
		val listActiveSets = listFolderSets.filter { it.boolIsEnabled }

		for (intIndexA in listActiveSets.indices) {
			for (intIndexB in intIndexA + 1 until listActiveSets.size) {
				val objSetA = listActiveSets[intIndexA]
				val objSetB = listActiveSets[intIndexB]

				val stringConflictReason = checkPairConflict(objSetA, objSetB)
				if (stringConflictReason != null) {
					listConflicts.add(
						ConflictInfo(
							stringSetIdA = objSetA.stringId,
							stringSetNameA = objSetA.stringName,
							stringSetIdB = objSetB.stringId,
							stringSetNameB = objSetB.stringName,
							stringReason = stringConflictReason
						)
					)
				}
			}
		}

		return listConflicts
	}

	fun checkPairConflict(objSetA: FolderSet, objSetB: FolderSet): String? {
		// 1. Check target screen overlap
		val boolScreenOverlaps = objSetA.wallpaperTarget == WallpaperTarget.BOTH ||
			objSetB.wallpaperTarget == WallpaperTarget.BOTH ||
			objSetA.wallpaperTarget == objSetB.wallpaperTarget
		if (!boolScreenOverlaps) return null

		// 2. Check Orientation overlap
		val boolOrientationOverlaps = objSetA.orientationCondition == OrientationCondition.ANY ||
			objSetB.orientationCondition == OrientationCondition.ANY ||
			objSetA.orientationCondition == objSetB.orientationCondition
		if (!boolOrientationOverlaps) return null

		// 3. Check Fold condition overlap
		val boolFoldOverlaps = objSetA.foldCondition == FoldCondition.ANY ||
			objSetB.foldCondition == FoldCondition.ANY ||
			objSetA.foldCondition == objSetB.foldCondition
		if (!boolFoldOverlaps) return null

		// 4. Check Charging condition overlap
		val boolChargingOverlaps = objSetA.chargingCondition == ChargingCondition.ANY ||
			objSetB.chargingCondition == ChargingCondition.ANY ||
			objSetA.chargingCondition == objSetB.chargingCondition
		if (!boolChargingOverlaps) return null

		// 5. Check Time window overlap
		if (!checkTimeWindowOverlap(objSetA.timeWindowCondition, objSetB.timeWindowCondition)) {
			return null
		}

		// 6. Check Days of Week overlap
		val setDaysA = if (objSetA.listDaysOfWeek.isEmpty()) (1..7).toSet() else objSetA.listDaysOfWeek.toSet()
		val setDaysB = if (objSetB.listDaysOfWeek.isEmpty()) (1..7).toSet() else objSetB.listDaysOfWeek.toSet()
		if (setDaysA.intersect(setDaysB).isEmpty()) {
			return null
		}

		// 7. Check Months overlap
		val setMonthsA = if (objSetA.listMonths.isEmpty()) (1..12).toSet() else objSetA.listMonths.toSet()
		val setMonthsB = if (objSetB.listMonths.isEmpty()) (1..12).toSet() else objSetB.listMonths.toSet()
		if (setMonthsA.intersect(setMonthsB).isEmpty()) {
			return null
		}

		// 8. Check Geofence condition overlap (including "Any" saved location disjointness)
		if (!checkGeofenceOverlap(objSetA, objSetB)) {
			return null
		}

		// If all dimensions overlap, there is a conflict!
		val listReasons = mutableListOf<String>()
		if (objSetA.orientationCondition != OrientationCondition.ANY ||
			objSetB.orientationCondition != OrientationCondition.ANY
		) {
			listReasons.add("Orientation overlap (${objSetA.orientationCondition} vs ${objSetB.orientationCondition})")
		}
		if (objSetA.timeWindowCondition.boolEnabled || objSetB.timeWindowCondition.boolEnabled) {
			val stringTimeA = if (objSetA.timeWindowCondition.boolEnabled) {
				String.format("%02d:%02d-%02d:%02d", objSetA.timeWindowCondition.intStartHour, objSetA.timeWindowCondition.intStartMinute, objSetA.timeWindowCondition.intEndHour, objSetA.timeWindowCondition.intEndMinute)
			} else "All Day"
			val stringTimeB = if (objSetB.timeWindowCondition.boolEnabled) {
				String.format("%02d:%02d-%02d:%02d", objSetB.timeWindowCondition.intStartHour, objSetB.timeWindowCondition.intStartMinute, objSetB.timeWindowCondition.intEndHour, objSetB.timeWindowCondition.intEndMinute)
			} else "All Day"
			listReasons.add("Time window overlap ($stringTimeA vs $stringTimeB)")
		}
		if (objSetA.foldCondition != FoldCondition.ANY || objSetB.foldCondition != FoldCondition.ANY) {
			listReasons.add("Fold posture overlap")
		}
		if (objSetA.chargingCondition != ChargingCondition.ANY || objSetB.chargingCondition != ChargingCondition.ANY) {
			listReasons.add("Charging state overlap")
		}
		if (objSetA.geofenceCondition.boolEnabled || objSetB.geofenceCondition.boolEnabled) {
			listReasons.add("Geofence condition overlap")
		}

		val stringDetails = if (listReasons.isEmpty()) "Identical default/all-matching conditions" else listReasons.joinToString(", ")
		return "Overlapping conditions on ${objSetA.wallpaperTarget}: $stringDetails"
	}

	fun checkTimeWindowOverlap(objTimeA: TimeWindowCondition, objTimeB: TimeWindowCondition): Boolean {
		if (!objTimeA.boolEnabled || !objTimeB.boolEnabled) {
			return true
		}

		for (intMinuteOfDay in 0 until 1440) {
			val intHour = intMinuteOfDay / 60
			val intMinute = intMinuteOfDay % 60
			if (objTimeA.isWithinTimeWindow(intHour, intMinute) && objTimeB.isWithinTimeWindow(intHour, intMinute)) {
				return true
			}
		}
		return false
	}

	fun checkGeofenceOverlap(objSetA: FolderSet, objSetB: FolderSet): Boolean {
		val objGeoA = objSetA.geofenceCondition
		val objGeoB = objSetB.geofenceCondition

		if (!objGeoA.boolEnabled || !objGeoB.boolEnabled) {
			return true
		}

		val boolSameSpecific = objGeoA.stringGeofenceId.isNotBlank() && objGeoA.stringGeofenceId == objGeoB.stringGeofenceId
		val boolBothAny = objGeoA.stringGeofenceId.isBlank() && objGeoB.stringGeofenceId.isBlank()
		if (boolSameSpecific || boolBothAny) {
			return objGeoA.boolInside == objGeoB.boolInside
		}

		// Inside a specific saved location is mutually exclusive with Outside ALL saved locations ("Outside Any")
		val boolSpecificInsideVsAnyOutside =
			(objGeoA.stringGeofenceId.isNotBlank() && objGeoA.boolInside && objGeoB.stringGeofenceId.isBlank() && !objGeoB.boolInside) ||
				(objGeoB.stringGeofenceId.isNotBlank() && objGeoB.boolInside && objGeoA.stringGeofenceId.isBlank() && !objGeoA.boolInside)
		if (boolSpecificInsideVsAnyOutside) {
			return false
		}

		return true
	}
}
