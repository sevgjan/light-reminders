package io.github.sevgjan.reminders

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.rememberKeyboardOptions
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextInputEditor
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable

/**
 * Full-screen LP3 keyboard entry. Returns the text, or nothing when the user backs out.
 *
 * DONE sits top right rather than in the editor's bar under the keyboard, where it was too easy to hit
 * when aiming for the spacebar. The editor always draws that bar, so its slot is left blank and covered.
 */
class TextEditorScreen(
    sealedActivity: SealedLightActivity,
    private val title: String,
    private val initialValue: String = "",
) : SimpleLightScreen<String>(sealedActivity) {

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val keyboardOptions = rememberKeyboardOptions()
        val state = rememberTextFieldState(initialValue)
        LightTheme(colors = themeColors) {
            Box(modifier = Modifier.fillMaxSize()) {
                LightTextInputEditor(
                    title = title,
                    state = state,
                    keyboardOptionsFlow = keyboardOptions,
                    onSubmit = { goBack(it.toString()) },
                    onBack = { goBack() },
                    submitLabel = "",
                    singleLine = true,
                    autoCapitalize = initialValue.isEmpty(),
                    modifier = Modifier.background(LightThemeTokens.colors.background),
                )
                // Swallow taps on the editor's own submit bar, so a near-miss on the spacebar does nothing.
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(4f.gridUnitsAsDp())
                        .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() } },
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .height(3f.gridUnitsAsDp())
                        .lightClickable { goBack(state.text.toString()) }
                        .padding(horizontal = 1f.gridUnitsAsDp()),
                    contentAlignment = Alignment.Center,
                ) {
                    LightText(text = "DONE", variant = LightTextVariant.Fine)
                }
            }
        }
    }
}
