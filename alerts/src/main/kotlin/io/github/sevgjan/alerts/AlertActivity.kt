package io.github.sevgjan.alerts

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import java.lang.ref.WeakReference

/** The full-screen alert: big time, title, a line of text, and up to three buttons. Wakes the screen over the lock screen. */
class AlertActivity : ComponentActivity() {
    private val alert = mutableStateOf<Alert?>(null)
    private val snoozing = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep the screen lit for a minute so the alert is noticed, then let it time out as usual: an
        // unattended alert used to hold the screen on until CLOSE (a 50-minute Fajr alert cost ~120 mAh).
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.postDelayed({ window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }, LIT_MS)
        current = WeakReference(this)
        if (!take(intent)) return
        setContent {
            val colors by LightThemeController.colors.collectAsState()
            LightTheme(colors = colors) {
                alert.value?.let { AlertScreen(it, snoozing.value, { snoozing.value = it }, ::press) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    override fun onDestroy() {
        if (current?.get() === this) current = null
        super.onDestroy()
    }

    private fun take(intent: Intent): Boolean {
        val a = Alert.from(intent) ?: run { finish(); return false }
        if (a != alert.value) snoozing.value = false
        alert.value = a
        return true
    }

    private fun press(action: String) {
        alert.value?.let { FullScreenAlerts.act(applicationContext, it, action) }
        finishAndRemoveTask()
    }

    companion object {
        private const val LIT_MS = 60_000L
        private var current: WeakReference<AlertActivity>? = null

        fun close(id: String) {
            val a = current?.get() ?: return
            a.runOnUiThread { if (a.alert.value?.id == id) a.finishAndRemoveTask() }
        }
    }
}

@Composable
private fun AlertScreen(alert: Alert, snoozing: Boolean, setSnoozing: (Boolean) -> Unit, press: (String) -> Unit) {
    val colors = LightThemeTokens.colors
    // Back leaves the snooze choice first, then dismisses.
    BackHandler { if (snoozing) setSnoozing(false) else press("CLOSE") }
    Column(
        Modifier.fillMaxSize().background(colors.background).systemBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Spacer(Modifier.weight(1f))
        if (alert.big.isNotBlank()) {
            LightText(alert.big, LightTextVariant.Title, Modifier.fillMaxWidth().padding(horizontal = 24.dp), align = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
        }
        LightText(alert.title, LightTextVariant.Heading, Modifier.fillMaxWidth().padding(horizontal = 24.dp), align = TextAlign.Center)
        if (alert.text.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            LightText(alert.text, LightTextVariant.Paragraph, Modifier.fillMaxWidth().padding(horizontal = 24.dp), align = TextAlign.Center, lighten = true)
        }
        Spacer(Modifier.weight(1f))
        if (snoozing) {
            LightText("Snooze for", LightTextVariant.Detail, align = TextAlign.Center, lighten = true)
            LightBottomBar(listOf(15, 30, 60).map { m -> LightBarButton.Text("$m MIN", onClick = { press("SNOOZE:$m") }) })
        } else {
            val actions = alert.actions.map { if (it == "DISMISS") "CLOSE" else it }.ifEmpty { listOf("CLOSE") }.take(3) // DISMISS: alerts saved by older builds
            LightBottomBar(actions.map { label ->
                LightBarButton.Text(label, onClick = { if (label == "SNOOZE") setSnoozing(true) else press(label) })
            })
        }
    }
}
