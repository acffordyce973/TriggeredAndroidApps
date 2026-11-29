package com.antigravity.triggeredcore.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged

/**
 * Shared [OutlinedTextField] displaying an example placeholder when unfocused and empty,
 * disappearing immediately on focus so the user can type without clearing boilerplate.
 *
 * @param stringValue Current field text.
 * @param onValueChange Callback when the text changes.
 * @param stringLabel Floating label text.
 * @param stringExamplePlaceholder Example placeholder shown only while unfocused and empty.
 * @param modifier Optional Compose modifier.
 * @param boolSingleLine Whether the input is constrained to a single line.
 * @param intMinLines Minimum visible text lines.
 * @param intMaxLines Maximum visible text lines.
 * @param stringSupportingText Optional helper text displayed beneath the field.
 */
@Composable
fun PlaceholderHintTextField(
	stringValue: String,
	onValueChange: (String) -> Unit,
	stringLabel: String,
	stringExamplePlaceholder: String,
	modifier: Modifier = Modifier,
	boolSingleLine: Boolean = true,
	intMinLines: Int = 1,
	intMaxLines: Int = if (boolSingleLine) 1 else Int.MAX_VALUE,
	stringSupportingText: String? = null
) {
	var boolIsFocused by remember { mutableStateOf(false) }

	OutlinedTextField(
		value = stringValue,
		onValueChange = onValueChange,
		label = { Text(stringLabel) },
		placeholder = if (!boolIsFocused && stringExamplePlaceholder.isNotBlank()) {
			{
				Text(
					text = stringExamplePlaceholder,
					style = MaterialTheme.typography.bodyMedium,
					color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
				)
			}
		} else {
			null
		},
		supportingText = if (!stringSupportingText.isNullOrBlank()) {
			{ Text(stringSupportingText) }
		} else {
			null
		},
		singleLine = boolSingleLine,
		minLines = intMinLines,
		maxLines = intMaxLines,
		modifier = modifier.onFocusChanged { objFocusState ->
			boolIsFocused = objFocusState.isFocused
		}
	)
}
