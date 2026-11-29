package com.antigravity.triggeredcore.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val CorePurple80 = Color(0xFFD0BCFF)
val CorePurpleGrey80 = Color(0xFFCCC2DC)
val CorePink80 = Color(0xFFEFB8C8)
val CorePurple40 = Color(0xFF6650A4)
val CorePurpleGrey40 = Color(0xFF625B71)
val CorePink40 = Color(0xFF7D5260)

private val objDarkColorScheme = darkColorScheme(
	primary = CorePurple80,
	secondary = CorePurpleGrey80,
	tertiary = CorePink80
)

private val objLightColorScheme = lightColorScheme(
	primary = CorePurple40,
	secondary = CorePurpleGrey40,
	tertiary = CorePink40
)

val CoreTypography = Typography(
	bodyLarge = TextStyle(
		fontFamily = FontFamily.Default,
		fontWeight = FontWeight.Normal,
		fontSize = 16.sp,
		lineHeight = 24.sp,
		letterSpacing = 0.5.sp
	)
)

/**
 * Shared Material 3 theme (with Android 12+ dynamic color support) used across Triggered Android Apps.
 *
 * @param boolDarkTheme Whether dark color scheme is active.
 * @param boolDynamicColor Whether Material You dynamic colors are enabled on Android 12+.
 * @param content Composable content tree.
 */
@Composable
fun TriggeredAppsTheme(
	boolDarkTheme: Boolean = isSystemInDarkTheme(),
	boolDynamicColor: Boolean = true,
	content: @Composable () -> Unit
) {
	val objColorScheme = when {
		boolDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
			val objContext = LocalContext.current
			if (boolDarkTheme) dynamicDarkColorScheme(objContext) else dynamicLightColorScheme(objContext)
		}
		boolDarkTheme -> objDarkColorScheme
		else -> objLightColorScheme
	}

	MaterialTheme(
		colorScheme = objColorScheme,
		typography = CoreTypography,
		content = content
	)
}
