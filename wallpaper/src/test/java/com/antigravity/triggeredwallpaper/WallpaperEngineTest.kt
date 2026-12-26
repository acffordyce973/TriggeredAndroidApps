package com.antigravity.triggeredwallpaper

import com.antigravity.triggeredwallpaper.data.WallpaperRepository
import com.antigravity.triggeredwallpaper.engine.ConditionEvaluator
import com.antigravity.triggeredwallpaper.engine.ConflictDetector
import com.antigravity.triggeredwallpaper.model.AppSettings
import com.antigravity.triggeredwallpaper.model.DeviceState
import com.antigravity.triggeredwallpaper.model.FoldCondition
import com.antigravity.triggeredwallpaper.model.FolderSet
import com.antigravity.triggeredwallpaper.model.GeofenceArea
import com.antigravity.triggeredwallpaper.model.GeofenceCondition
import com.antigravity.triggeredwallpaper.model.ImageItem
import com.antigravity.triggeredwallpaper.model.OrientationCondition
import com.antigravity.triggeredwallpaper.model.OverlayPosition
import com.antigravity.triggeredwallpaper.model.TimeWindowCondition
import com.antigravity.triggeredwallpaper.model.WallpaperTarget
import com.antigravity.triggeredwallpaper.scheduler.WallpaperAlarmScheduler
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for Triggered Live Wallpaper condition evaluation (including "Any" saved geofence)
 * and conflict detection (Days of Week, Months, Time Window, and Geofence disjointness).
 */
class WallpaperEngineTest {

	@Test
	fun testAnyLocationGeofenceConditionEvaluation() {
		val listGeos = listOf(
			GeofenceArea("geo_home", "Home", 51.5074, -0.1278, 200f),
			GeofenceArea("geo_work", "Work", 51.5200, -0.0900, 200f)
		)
		val objInsideAnySet = FolderSet(
			stringId = "inside_any",
			stringName = "Inside Any Saved Location",
			geofenceCondition = GeofenceCondition(boolEnabled = true, stringGeofenceId = "", boolInside = true)
		)
		val objOutsideAnySet = FolderSet(
			stringId = "outside_any",
			stringName = "Outside All Saved Locations",
			geofenceCondition = GeofenceCondition(boolEnabled = true, stringGeofenceId = "", boolInside = false)
		)

		val objAtWorkState = DeviceState(
			orientationCondition = OrientationCondition.PORTRAIT,
			foldCondition = FoldCondition.ANY,
			boolCharging = false,
			intHour = 12,
			intMinute = 0,
			doubleLatitude = 51.5200,
			doubleLongitude = -0.0900,
			boolSupportsLocation = true
		)
		val objAwayState = objAtWorkState.copy(doubleLatitude = 52.0000, doubleLongitude = -1.0000)

		assertTrue(ConditionEvaluator.isSetMatching(objInsideAnySet, objAtWorkState, WallpaperTarget.HOME, listGeos))
		assertFalse(ConditionEvaluator.isSetMatching(objOutsideAnySet, objAtWorkState, WallpaperTarget.HOME, listGeos))
		assertFalse(ConditionEvaluator.isSetMatching(objInsideAnySet, objAwayState, WallpaperTarget.HOME, listGeos))
		assertTrue(ConditionEvaluator.isSetMatching(objOutsideAnySet, objAwayState, WallpaperTarget.HOME, listGeos))
	}

	@Test
	fun testConflictDetectorRespectsDaysMonthsAndAnyGeofence() {
		val objWeekdaySet = FolderSet(
			stringId = "weekdays",
			stringName = "Weekdays",
			listDaysOfWeek = listOf(1, 2, 3, 4, 5)
		)
		val objWeekendSet = FolderSet(
			stringId = "weekends",
			stringName = "Weekends",
			listDaysOfWeek = listOf(6, 7)
		)
		assertTrue(ConflictDetector.detectConflicts(listOf(objWeekdaySet, objWeekendSet)).isEmpty())

		val objOctoberSet = FolderSet(
			stringId = "oct",
			stringName = "Halloween",
			listMonths = listOf(10)
		)
		val objDecemberSet = FolderSet(
			stringId = "dec",
			stringName = "Winter",
			listMonths = listOf(12)
		)
		assertTrue(ConflictDetector.detectConflicts(listOf(objOctoberSet, objDecemberSet)).isEmpty())

		val objInsideAnySet = FolderSet(
			stringId = "geo_in_any",
			stringName = "At Any Saved Location",
			geofenceCondition = GeofenceCondition(boolEnabled = true, stringGeofenceId = "", boolInside = true)
		)
		val objOutsideAnySet = FolderSet(
			stringId = "geo_out_any",
			stringName = "Away From All Locations",
			geofenceCondition = GeofenceCondition(boolEnabled = true, stringGeofenceId = "", boolInside = false)
		)
		assertTrue(ConflictDetector.detectConflicts(listOf(objInsideAnySet, objOutsideAnySet)).isEmpty())

		val objDayTime = FolderSet(
			stringId = "day",
			stringName = "Day",
			timeWindowCondition = TimeWindowCondition(true, 8, 0, 18, 0)
		)
		val objOverlapDayTime = FolderSet(
			stringId = "day_overlap",
			stringName = "Midday",
			timeWindowCondition = TimeWindowCondition(true, 12, 0, 20, 0)
		)
		assertFalse(ConflictDetector.detectConflicts(listOf(objDayTime, objOverlapDayTime)).isEmpty())
	}

	@Test
	fun testOverlayPositionAndOffsetResolveFromPerDeviceTokensWithFallbacks() {
		val objPosTop = com.antigravity.triggeredcore.model.UserToken(
			stringKey = "overlay_pos",
			stringDisplayName = "Overlay Position",
			enumType = com.antigravity.triggeredcore.model.TokenType.TEXT,
			boolPerDevice = true,
			stringTextValue = "Top"
		)
		val objPosMiddle = objPosTop.copy(stringTextValue = "middle")
		val objPosUndefined = objPosTop.copy(boolIsUndefined = true, stringTextValue = "")
		val objOffsetTok = com.antigravity.triggeredcore.model.UserToken(
			stringKey = "overlay_offset",
			stringDisplayName = "Overlay Offset",
			enumType = com.antigravity.triggeredcore.model.TokenType.NUMBER,
			boolPerDevice = true,
			stringTextValue = "64"
		)
		val objOffsetOutOfRange = objOffsetTok.copy(stringTextValue = "500")
		val objOffsetUndefined = objOffsetTok.copy(boolIsUndefined = true, stringTextValue = "")

		val objSettings = AppSettings(
			overlayPosition = OverlayPosition.BOTTOM,
			stringOverlayPositionToken = "{overlay_pos}",
			intOverlayVerticalOffsetDp = 12,
			stringOverlayOffsetToken = "{overlay_offset}"
		)

		assertEquals(OverlayPosition.TOP, objSettings.resolveEffectiveOverlayPosition(listOf(objPosTop)))
		assertEquals(OverlayPosition.CENTER, objSettings.resolveEffectiveOverlayPosition(listOf(objPosMiddle)))
		assertEquals(OverlayPosition.BOTTOM, objSettings.resolveEffectiveOverlayPosition(listOf(objPosUndefined)))
		assertEquals(OverlayPosition.BOTTOM, objSettings.resolveEffectiveOverlayPosition(emptyList()))

		assertEquals(64, objSettings.resolveEffectiveOverlayOffsetDp(listOf(objOffsetTok)))
		assertEquals(300, objSettings.resolveEffectiveOverlayOffsetDp(listOf(objOffsetOutOfRange)))
		assertEquals(12, objSettings.resolveEffectiveOverlayOffsetDp(listOf(objOffsetUndefined)))
		assertEquals(12, objSettings.resolveEffectiveOverlayOffsetDp(emptyList()))
	}

	@Test
	fun testPreserveLocalFolderSetEnabledStatesOnImport() {
		val listLocal = listOf(
			FolderSet(stringId = "f1", stringName = "Home", boolIsEnabled = false, intIntervalMinutes = 30),
			FolderSet(stringId = "f2", stringName = "Night", boolIsEnabled = true, intIntervalMinutes = 60)
		)
		val listImported = listOf(
			FolderSet(stringId = "f1", stringName = "Home", boolIsEnabled = true, intIntervalMinutes = 15),
			FolderSet(stringId = "f2", stringName = "Night", boolIsEnabled = false, intIntervalMinutes = 45),
			FolderSet(stringId = "f3", stringName = "Travel", boolIsEnabled = true, intIntervalMinutes = 20)
		)
		val listMerged = com.antigravity.triggeredwallpaper.data.WallpaperRepository
			.preserveLocalFolderSetEnabledStates(listImported, listLocal)
		assertEquals(3, listMerged.size)
		assertEquals(15, listMerged[0].intIntervalMinutes)
		assertFalse(listMerged[0].boolIsEnabled)
		assertEquals(45, listMerged[1].intIntervalMinutes)
		assertTrue(listMerged[1].boolIsEnabled)
		assertTrue(listMerged[2].boolIsEnabled)
	}

	/** Checks that ordered rotation progresses and wraps using the screen's current URI. */
	@Test
	fun advanceSequentialImagesInOrder() {
		val objA = ImageItem("file:///a.png", "a.png", "Pictures")
		val objB = ImageItem("file:///b.png", "b.png", "Pictures")
		val listImages = listOf(objA, objB)
		assertEquals(objA, WallpaperRepository.findNextSequentialImage(listImages, null))
		assertEquals(objB, WallpaperRepository.findNextSequentialImage(listImages, objA.stringUri))
		assertEquals(objA, WallpaperRepository.findNextSequentialImage(listImages, objB.stringUri))
		assertNull(WallpaperRepository.findNextSequentialImage(emptyList(), objA.stringUri))
	}

	/** Checks that home and lock deadlines follow different sets and different rotation timestamps. */
	@Test
	fun calculateIntervalFromEachScreensLastChange() {
		val objHome = FolderSet("home", "Home", intIntervalMinutes = 5)
		val objLock = FolderSet("lock", "Lock", intIntervalMinutes = 15)
		assertEquals(301_000L, WallpaperAlarmScheduler.getIntervalDeadlineMs(objHome, "home", 1_000L, 9_000L))
		assertEquals(905_000L, WallpaperAlarmScheduler.getIntervalDeadlineMs(objLock, "lock", 5_000L, 9_000L))
		assertNull(WallpaperAlarmScheduler.getIntervalDeadlineMs(null, "lock", 5_000L, 9_000L))
	}

	/** Checks calendar wakeups at the first excluded minute and at date boundaries. */
	@Test
	fun scheduleCalendarBoundaries() {
		val objZone = TimeZone.getTimeZone("UTC")
		val objNow = Calendar.getInstance(objZone).apply { clear()
			set(2026, Calendar.DECEMBER, 31, 18, 0) }
		val objWindow = TimeWindowCondition(true, 8, 0, 18, 0)
		val objTimedSet = FolderSet("time", "Time", timeWindowCondition = objWindow)
		val longNow = objNow.timeInMillis
		assertTrue(objWindow.isWithinTimeWindow(18, 0))
		assertFalse(objWindow.isWithinTimeWindow(18, 1))
		assertEquals(longNow + 60_000L, WallpaperAlarmScheduler.getNextCalendarBoundaryMs(listOf(objTimedSet), longNow, objZone))
		assertEquals(longNow + 6 * 3_600_000L, WallpaperAlarmScheduler.getNextCalendarBoundaryMs(
			listOf(FolderSet("days", "Days", listDaysOfWeek = listOf(5))), longNow, objZone
		))
		assertEquals(longNow + 6 * 3_600_000L, WallpaperAlarmScheduler.getNextCalendarBoundaryMs(
			listOf(FolderSet("months", "Months", listMonths = listOf(1))), longNow, objZone
		))
	}
}
