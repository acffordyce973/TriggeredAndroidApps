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
}
