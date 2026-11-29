package com.antigravity.triggeredwallpaper.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import com.antigravity.triggeredcore.ui.theme.TriggeredAppsTheme

/**
 * Delegates to the shared `:core` [TriggeredAppsTheme].
 */
@Composable
fun TriggeredWallpaperTheme(
	darkTheme: Boolean = isSystemInDarkTheme(),
	dynamicColor: Boolean = true,
	content: @Composable () -> Unit
) {
	TriggeredAppsTheme(
		boolDarkTheme = darkTheme,
		boolDynamicColor = dynamicColor,
		content = content
	)
}
