package com.antigravity.triggeredactions.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import com.antigravity.triggeredcore.ui.theme.TriggeredAppsTheme

/**
 * Delegates to the shared `:core` [TriggeredAppsTheme].
 */
@Composable
fun TriggeredActionsTheme(
	boolDarkTheme: Boolean = isSystemInDarkTheme(),
	boolDynamicColor: Boolean = true,
	content: @Composable () -> Unit
) {
	TriggeredAppsTheme(
		boolDarkTheme = boolDarkTheme,
		boolDynamicColor = boolDynamicColor,
		content = content
	)
}
