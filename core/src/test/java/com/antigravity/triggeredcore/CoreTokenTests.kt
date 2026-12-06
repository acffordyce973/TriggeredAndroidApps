package com.antigravity.triggeredcore

import com.antigravity.triggeredcore.model.CoreGeofenceData
import com.antigravity.triggeredcore.model.CoreListItemKind
import com.antigravity.triggeredcore.model.TokenKeyHelper
import com.antigravity.triggeredcore.model.TokenType
import com.antigravity.triggeredcore.model.UserToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for shared [UserToken] key normalization, template resolution, and per-device import rules.
 */
class CoreTokenTests {

	@Test
	fun testNormalizeTokenKeyForcesLowercaseSlug() {
		assertEquals("home", TokenKeyHelper.normalizeTokenKey("Home"))
		assertEquals("device_name", TokenKeyHelper.normalizeTokenKey("Device Name"))
		assertEquals("my_work_hq_2", TokenKeyHelper.normalizeTokenKey("  My-Work HQ #2! "))
		assertEquals("{home}", TokenKeyHelper.formatTokenPlaceholder("Home"))
	}

	@Test
	fun testReservedKeysBlockedAndUniqueGenerated() {
		assertTrue(TokenKeyHelper.isReservedKey("trigger"))
		assertTrue(TokenKeyHelper.isReservedKey("DEVICE_BATTERY"))
		assertFalse(TokenKeyHelper.isReservedKey("device_name"))

		val stringUnique = TokenKeyHelper.generateUniqueKey(
			"Home",
			setOf("home", "home_2")
		)
		assertEquals("home_3", stringUnique)

		val stringNonReserved = TokenKeyHelper.generateUniqueKey("trigger", emptySet())
		assertEquals("custom_trigger", stringNonReserved)
	}

	@Test
	fun testResolveTokenMapIncludesUndefinedAndGeofenceFields() {
		val listTokens = listOf(
			UserToken(
				stringKey = "device_name",
				stringDisplayName = "Device Name",
				enumType = TokenType.TEXT,
				boolPerDevice = true,
				boolIsUndefined = false,
				stringTextValue = "Pixel 9 Pro"
			),
			UserToken(
				stringKey = "home",
				stringDisplayName = "Home",
				enumType = TokenType.GEOFENCE,
				objGeofence = CoreGeofenceData(51.507400, -0.127800, 150f)
			),
			UserToken(
				stringKey = "local_ringtone",
				stringDisplayName = "Local Ringtone",
				enumType = TokenType.SOUND,
				boolPerDevice = true,
				boolIsUndefined = true
			)
		)

		val mapResolved = TokenKeyHelper.resolveTokenMap(listTokens)
		assertEquals("Pixel 9 Pro", mapResolved["device_name"])
		assertEquals("Home", mapResolved["home"])
		assertEquals("51.507400", mapResolved["home.lat"])
		assertEquals("-0.127800", mapResolved["home.lng"])
		assertEquals("150", mapResolved["home.radius"])
		assertEquals("[undefined]", mapResolved["local_ringtone"])
	}

	@Test
	fun testPerDeviceImportMarksNewTokensUndefinedAndPreservesLocalValues() {
		val objSharedToken = UserToken(
			stringId = "t-home",
			stringKey = "home",
			stringDisplayName = "Home",
			enumType = TokenType.GEOFENCE,
			boolPerDevice = false,
			objGeofence = CoreGeofenceData(51.5, -0.1, 200f)
		)
		val objPerDeviceExisting = UserToken(
			stringId = "t-dev",
			stringKey = "device_name",
			stringDisplayName = "Device Name",
			enumType = TokenType.TEXT,
			boolPerDevice = true,
			stringTextValue = "Phone A"
		)
		val objPerDeviceNew = UserToken(
			stringId = "t-folder",
			stringKey = "screenshots",
			stringDisplayName = "Screenshots",
			enumType = TokenType.FILE_PATH,
			boolPerDevice = true,
			stringTextValue = "/storage/emulated/0/DCIM/Screenshots"
		)

		val listLocalExisting = listOf(
			UserToken(
				stringId = "local-dev",
				stringKey = "device_name",
				stringDisplayName = "Device Name",
				enumType = TokenType.TEXT,
				boolPerDevice = true,
				stringTextValue = "Tablet B"
			)
		)

		val listImportedCrossDevice = TokenKeyHelper.applyPerDeviceImport(
			listImported = listOf(objSharedToken, objPerDeviceExisting, objPerDeviceNew),
			listExistingLocal = listLocalExisting,
			boolSameDevice = false,
			boolKeepExistingLocalValues = true
		)

		assertEquals(3, listImportedCrossDevice.size)
		assertFalse(listImportedCrossDevice[0].boolIsUndefined)
		assertEquals(51.5, listImportedCrossDevice[0].objGeofence!!.doubleLatitude, 0.0001)

		// Existing local per-device token keeps Tablet B
		assertFalse(listImportedCrossDevice[1].boolIsUndefined)
		assertEquals("Tablet B", listImportedCrossDevice[1].stringTextValue)

		// New per-device token becomes [undefined]
		assertTrue(listImportedCrossDevice[2].boolIsUndefined)
		assertEquals("", listImportedCrossDevice[2].stringTextValue)
		assertEquals("[undefined]", listImportedCrossDevice[2].getDisplaySummary())

		// Same-device restore preserves everything
		val listSameDevice = TokenKeyHelper.applyPerDeviceImport(
			listImported = listOf(objSharedToken, objPerDeviceExisting, objPerDeviceNew),
			listExistingLocal = emptyList(),
			boolSameDevice = true
		)
		assertFalse(listSameDevice[2].boolIsUndefined)
		assertEquals("/storage/emulated/0/DCIM/Screenshots", listSameDevice[2].stringTextValue)
	}

	@Test
	fun testListTokenExpansionAndGeofenceGroupResolution() {
		val objAppList = UserToken(
			stringId = "tok-apps",
			stringKey = "otp_excluded_apps",
			stringDisplayName = "OTP Excluded Apps",
			enumType = TokenType.LIST,
			enumListItemKind = CoreListItemKind.APP_PACKAGE,
			listValues = listOf("com.microsoft.xboxone.smartglass", "com.amazon.mShop")
		)
		val objWifiList = UserToken(
			stringId = "tok-wifi",
			stringKey = "trusted_wifi",
			stringDisplayName = "Trusted Wi-Fi",
			enumType = TokenType.LIST,
			enumListItemKind = CoreListItemKind.TEXT,
			listValues = listOf("Home-5G", "Home-2.4G")
		)
		val objGeoGroup = UserToken(
			stringId = "tok-safe",
			stringKey = "safe_places",
			stringDisplayName = "Safe Places",
			enumType = TokenType.LIST,
			enumListItemKind = CoreListItemKind.GEOFENCE,
			listValues = listOf("geo-home", "geo-parents")
		)
		val listTokens = listOf(objAppList, objWifiList, objGeoGroup)

		val mapResolved = TokenKeyHelper.resolveTokenMap(listTokens)
		assertEquals("Home-5G, Home-2.4G", mapResolved["trusted_wifi"])
		assertEquals("2", mapResolved["trusted_wifi.count"])

		val listExpandedApps = TokenKeyHelper.expandListEntries(
			listOf("{otp_excluded_apps}", "com.ebay.mobile"),
			listTokens
		)
		assertEquals(
			listOf("com.microsoft.xboxone.smartglass", "com.amazon.mShop", "com.ebay.mobile"),
			listExpandedApps
		)

		val listExpandedWifi = TokenKeyHelper.expandCommaOrTokenPattern("{trusted_wifi}, Office-Guest", listTokens)
		assertEquals(listOf("Home-5G", "Home-2.4G", "Office-Guest"), listExpandedWifi)

		val setGeoById = TokenKeyHelper.expandGeofenceSelection("tok-safe", listTokens)
		assertEquals(setOf("geo-home", "geo-parents"), setGeoById)

		val setGeoByPlaceholder = TokenKeyHelper.expandGeofenceSelection("{safe_places}", listTokens)
		assertEquals(setOf("geo-home", "geo-parents"), setGeoByPlaceholder)
	}

	@Test
	fun testTimeDateDatetimeAndNumericTokenHelpersAndGeofenceGroupDisplay() {
		assertTrue(TokenKeyHelper.isReservedKey("app_name"))
		assertTrue(TokenKeyHelper.isReservedKey("app_version"))

		val objHospital = UserToken(
			stringId = "geo-hosp",
			stringKey = "city_hospital",
			stringDisplayName = "City Hospital",
			enumType = TokenType.GEOFENCE,
			objGeofence = CoreGeofenceData(51.5, -0.1, 200f)
		)
		val objDoctor = UserToken(
			stringId = "geo-doc",
			stringKey = "local_gp",
			stringDisplayName = "Local GP",
			enumType = TokenType.GEOFENCE,
			objGeofence = CoreGeofenceData(51.51, -0.11, 100f)
		)
		val objMedicalGroup = UserToken(
			stringId = "grp-med",
			stringKey = "medical_centre",
			stringDisplayName = "Medical Centre",
			enumType = TokenType.LIST,
			enumListItemKind = CoreListItemKind.GEOFENCE,
			listValues = listOf("geo-hosp", "geo-doc")
		)
		val objMaxBatDefined = UserToken(
			stringKey = "max_battery",
			stringDisplayName = "Max Battery",
			enumType = TokenType.NUMBER,
			boolPerDevice = true,
			boolIsUndefined = false,
			stringTextValue = "80"
		)
		val objMaxBatUndefined = UserToken(
			stringKey = "tablet_battery",
			stringDisplayName = "Tablet Battery",
			enumType = TokenType.NUMBER,
			boolPerDevice = true,
			boolIsUndefined = true,
			stringTextValue = ""
		)
		val objDayStart = UserToken(
			stringKey = "time_day_start",
			stringDisplayName = "Time Day Start",
			enumType = TokenType.TIME,
			stringTextValue = "07:30"
		)
		val objTripDate = UserToken(
			stringKey = "trip_date",
			stringDisplayName = "Trip Date",
			enumType = TokenType.DATE,
			stringTextValue = "2026-12-25"
		)
		val objApptDt = UserToken(
			stringKey = "appt_dt",
			stringDisplayName = "Appointment",
			enumType = TokenType.DATETIME,
			stringTextValue = "2026-12-25 09:15"
		)

		val listTokens = listOf(
			objHospital, objDoctor, objMedicalGroup,
			objMaxBatDefined, objMaxBatUndefined, objDayStart, objTripDate, objApptDt
		)

		// Human-readable geofence group summary & template resolution
		assertEquals("Geofence Locations (2): City Hospital, Local GP", objMedicalGroup.getDisplaySummary(listTokens))
		val mapResolved = TokenKeyHelper.resolveTokenMap(listTokens)
		assertEquals("City Hospital, Local GP", mapResolved["medical_centre"])
		assertEquals("07:30", mapResolved["time_day_start"])
		assertEquals("2026-12-25", mapResolved["trip_date"])
		assertEquals("2026-12-25 09:15", mapResolved["appt_dt"])

		// Number & Time resolution including [undefined] per-device handling
		assertEquals(80.0, TokenKeyHelper.resolveNumberToken("{max_battery}", listTokens))
		assertEquals(null, TokenKeyHelper.resolveNumberToken("{tablet_battery}", listTokens))
		assertEquals(7 to 30, TokenKeyHelper.resolveTimeToken("{time_day_start}", listTokens))
		assertEquals(null, TokenKeyHelper.resolveTimeToken("{missing_time}", listTokens))
	}

	@Test
	fun testParseTokensFromExternalJsonSupportsTypedTokensAndLegacyGeofences() {
		val stringJson = """
			{
				"listUserTokens": [
					{"stringId":"t1","stringKey":"morning","stringDisplayName":"Morning","enumType":"TIME","stringTextValue":"07:00"},
					{"stringId":"t2","stringKey":"my_webhook","stringDisplayName":"Discord","enumType":"WEBHOOK"}
				],
				"listGeofences": [
					{"stringId":"g1","stringName":"Home","doubleLatitude":51.5,"doubleLongitude":-0.1,"floatRadiusMeters":150.0}
				]
			}
		""".trimIndent()

		val listAll = TokenKeyHelper.parseTokensFromExternalJson(stringJson)!!
		assertEquals(3, listAll.size)

		// Filtering to Wallpaper-supported types excludes WEBHOOK
		val listWallpaperOnly = TokenKeyHelper.parseTokensFromExternalJson(
			stringJson,
			setOf(TokenType.GEOFENCE, TokenType.TIME, TokenType.TEXT)
		)!!
		assertEquals(2, listWallpaperOnly.size)
		assertTrue(listWallpaperOnly.any { it.stringKey == "morning" && it.enumType == TokenType.TIME })
		assertTrue(listWallpaperOnly.any { it.stringKey == "home" && it.enumType == TokenType.GEOFENCE })
	}

	@Test
	fun testFilterAndRankInstalledAppsPrioritizesLabelOverPackage() {
		val listApps = listOf(
			"Calculator" to "com.google.android.calculator",
			"Calendar" to "com.google.android.calendar",
			"Firefox" to "org.mozilla.firefox",
			"Gallery" to "com.sec.android.gallery3d",
			"Google Play Games" to "com.google.android.play.games",
			"My Pocket Galaxy" to "com.example.pocketgalaxy",
			"Navigation Bar" to "com.android.internal.systemui.navbar",
			"Terraria" to "com.and.games505.TerrariaPaid"
		)

		// Empty query returns all apps without arbitrary truncation
		assertEquals(listApps.size, TokenKeyHelper.filterAndRankInstalledApps(listApps, "").size)

		// Searching "g" puts label-prefix matches first (Gallery, Google Play Games), then word-prefix (My Pocket Galaxy),
		// then label-contains (Navigation Bar), and package-only matches (Calculator, Calendar, Firefox, Terraria) last.
		val listQueryG = TokenKeyHelper.filterAndRankInstalledApps(listApps, "g").map { it.first }
		assertEquals("Gallery", listQueryG[0])
		assertEquals("Google Play Games", listQueryG[1])
		assertEquals("My Pocket Galaxy", listQueryG[2])
		assertEquals("Navigation Bar", listQueryG[3])
		assertTrue(listQueryG.indexOf("Calculator") > listQueryG.indexOf("Navigation Bar"))

		// Refining "g" -> "ga" narrows consistently with Gallery first, then Google Play Games & My Pocket Galaxy,
		// then Navigation Bar ("naviGAtion"), and package-only Terraria ("games505") last.
		val listQueryGa = TokenKeyHelper.filterAndRankInstalledApps(listApps, "ga").map { it.first }
		assertEquals(
			listOf("Gallery", "Google Play Games", "My Pocket Galaxy", "Navigation Bar", "Terraria"),
			listQueryGa
		)
	}
}
