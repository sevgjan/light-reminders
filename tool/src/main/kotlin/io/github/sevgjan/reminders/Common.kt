package io.github.sevgjan.reminders

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable

/** Themed full-screen column used by every screen. */
@Composable
fun RemindersPage(content: @Composable ColumnScope.() -> Unit) {
    val themeColors by LightThemeController.colors.collectAsState()
    LightTheme(colors = themeColors) {
        Column(modifier = Modifier.fillMaxSize().background(LightThemeTokens.colors.background), content = content)
    }
}

/** A label over its value; tapping it edits or cycles the value. */
@Composable
fun Field(label: String, value: String, enabled: Boolean = true, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .lightClickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 0.5f.gridUnitsAsDp()),
    ) {
        LightText(text = label, variant = LightTextVariant.Fine, lighten = true)
        LightText(text = value, variant = LightTextVariant.Copy, lighten = !enabled)
    }
}

/** One column of a date or time picker: + above the value, − below. Tapping the value calls [onValue]. */
@Composable
fun Stepper(
    value: String,
    label: String,
    onUp: () -> Unit,
    onDown: () -> Unit,
    modifier: Modifier = Modifier,
    onValue: (() -> Unit)? = null,
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        LightText(
            text = "+",
            variant = LightTextVariant.Subtitle,
            modifier = Modifier.lightClickable(onClick = onUp).padding(horizontal = 1.5f.gridUnitsAsDp()),
        )
        LightText(
            text = value,
            variant = LightTextVariant.Subtitle,
            modifier = if (onValue != null) Modifier.lightClickable(onClick = onValue) else Modifier,
        )
        LightText(text = label, variant = LightTextVariant.Fine, lighten = true)
        LightText(
            text = "−",
            variant = LightTextVariant.Subtitle,
            modifier = Modifier.lightClickable(onClick = onDown).padding(horizontal = 1.5f.gridUnitsAsDp()),
        )
    }
}
