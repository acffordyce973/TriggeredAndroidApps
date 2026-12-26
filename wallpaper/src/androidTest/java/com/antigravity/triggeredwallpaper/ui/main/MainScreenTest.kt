package com.antigravity.triggeredwallpaper.ui.main

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.antigravity.triggeredcore.data.writeAtomicConfig
import com.antigravity.triggeredwallpaper.theme.TriggeredWallpaperTheme
import java.io.File
import java.io.IOException
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test

/** Verifies that the real Wallpaper screen exposes its primary navigation. */
class MainScreenTest {

	@get:Rule
	val objComposeRule = createAndroidComposeRule<ComponentActivity>()

	/**
	 * Renders the actual application screen and checks all five tabs.
	 *
	 * @return Unit.
	 */
	@Test
	fun displayPrimaryNavigation() {
		objComposeRule.setContent { TriggeredWallpaperTheme { MainScreen() } }
		for (stringTab in listOf("Status", "Sets", "Tokens", "Rules", "Settings")) {
			objComposeRule.onNodeWithText(stringTab).assertExists()
		}
	}

	/**
	 * Checks atomic replacement and cleanup when Android refuses a replacement.
	 *
	 * @return Unit.
	 */
	@Test
	fun preserveExistingDataWhenConfigReplacementFails() {
		val objContext = InstrumentationRegistry.getInstrumentation().targetContext
		val dirTest = File(objContext.cacheDir, "config-test-${UUID.randomUUID()}").apply { check(mkdir()) }
		val fileConfig = File(dirTest, "config.json")
		val dirBlocked = File(dirTest, "blocked.json")
		val fileExisting = File(dirBlocked, "existing")
		try {
			writeAtomicConfig(fileConfig, "first")
			writeAtomicConfig(fileConfig, "second")
			assertEquals("second", fileConfig.readText())

			dirBlocked.mkdir()
			fileExisting.writeText("keep")
			assertThrows(IOException::class.java) { writeAtomicConfig(dirBlocked, "failed") }
			assertEquals("keep", fileExisting.readText())
			assertEquals(setOf(fileConfig, dirBlocked), dirTest.listFiles()?.toSet())
		} finally {
			fileExisting.delete()
			dirBlocked.delete()
			fileConfig.delete()
			dirTest.delete()
		}
	}
}
