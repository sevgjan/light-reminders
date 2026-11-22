package io.github.sevgjan.reminders

import android.Manifest
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.viewModelScope
import com.thelightphone.sdk.InitialScreen
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightVibrationUsage
import com.thelightphone.sdk.LightVibrationWaveform
import com.thelightphone.sdk.LightVibrator
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SealedLightContext
import com.thelightphone.sdk.checkPermission
import com.thelightphone.sdk.rememberPermissionRequestLauncher
import com.thelightphone.sdk.shared.LightServiceMethod
import com.thelightphone.sdk.shared.asKotlinResult
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightIcon
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightScrollView
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import com.thelightphone.sdk.vibrationAmplitudesOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.Duration.Companion.milliseconds

enum class Tab(val label: String) { TODAY("TODAY"), ALL("ALL"), DONE("DONE") }

private val ALERT_PATTERN = LightVibrationWaveform(
    durations = listOf(300, 150, 300, 150, 300).map { it.milliseconds },
    amplitudes = vibrationAmplitudesOf(255, 0, 255, 0, 255),
)

class HomeViewModel(
    private val store: ReminderStore,
    private val context: SealedLightContext,
    private val vibrator: LightVibrator,
) : LightViewModel<Unit>() {
    val tab = MutableStateFlow(Tab.TODAY)

    init {
        // While the tool is open, alert right on time instead of waiting for the background check.
        viewModelScope.launch {
            while (true) {
                if (Alerts.check(context)) vibrator.vibrate(ALERT_PATTERN, LightVibrationUsage.Alarm)
                val now = System.currentTimeMillis()
                val next = ReminderLogic.nextAlert(store.reminders.first(), now, ZoneId.systemDefault())
                delay(((next ?: (now + 60_000)) - now).coerceIn(1_000, 60_000))
            }
        }
    }

    fun toggle(reminder: Reminder) = viewModelScope.launch {
        val now = System.currentTimeMillis()
        val updated = if (reminder.done) {
            reminder.copy(done = false, doneAt = null)
        } else {
            ReminderLogic.complete(reminder, ReminderLogic.localDate(now, ZoneId.systemDefault()), now)
        }
        store.save(updated)
    }

    fun clearDone() = viewModelScope.launch { store.clearDone() }

    /** Back on the list: clear the notification and re-arm the background alerts for any new or changed reminder. */
    fun shown() {
        Alerts.clear(context)
        viewModelScope.launch { Alerts.schedule(context) }
    }

    /** Asks for notifications once. LightOS 582 refuses tools this permission, and asking on every open would nag. */
    suspend fun shouldAskForNotifications(): Boolean = store.markAskedForNotifications()
}

@InitialScreen
class HomeScreen(private val sealedActivity: SealedLightActivity) : LightScreen<Unit, HomeViewModel>(sealedActivity) {
    private val store = ReminderStore(lightContext.dataStore)

    override val viewModelClass: Class<HomeViewModel>
        get() = HomeViewModel::class.java

    override fun createViewModel() = HomeViewModel(store, lightContext, sealedActivity.vibrator)

    override fun willShow() {
        viewModel.shown()
    }

    @Composable
    override fun Content() {
        val reminders by store.reminders.collectAsState(initial = null)
        val tab by viewModel.tab.collectAsState()
        val permissionLauncher = rememberPermissionRequestLauncher(Manifest.permission.POST_NOTIFICATIONS)

        LaunchedEffect(Unit) {
            if (FullScreen.available) return@LaunchedEffect // sideload: granted with adb; LightOS would only say "Not allowed"
            val granted = checkPermission(Manifest.permission.POST_NOTIFICATIONS).asKotlinResult
                .map { it.permissionResult == LightServiceMethod.GetPermission.Result.Granted }
                .getOrDefault(true)
            if (!granted && viewModel.shouldAskForNotifications()) permissionLauncher?.launch()
        }

        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val today = LocalDate.now(zone)
        val list = reminders
        val rows = when {
            list == null -> null
            tab == Tab.TODAY -> ReminderLogic.today(list, today)
            tab == Tab.ALL -> ReminderLogic.all(list)
            else -> ReminderLogic.done(list)
        }

        fun add() {
            val draft = Reminder(id = System.currentTimeMillis(), title = "", date = if (tab == Tab.TODAY) today.toString() else null)
            navigateTo(screenFactory = { TextEditorScreen(it, title = "New reminder") }) { title ->
                if (title.isNotBlank()) {
                    navigateTo(screenFactory = { EditScreen(it, store, draft.copy(title = title.trim()), isNew = true) })
                }
            }
        }

        RemindersPage {
            LightTopBar(
                center = LightTopBarCenter.Text("Reminders"),
                rightButton = LightBarButton.LightIcon(
                    icon = LightIcons.SETTINGS,
                    onClick = { navigateTo(screenFactory = { SettingsScreen(it, store) }) },
                ),
                modifier = Modifier.padding(bottom = 0.5f.gridUnitsAsDp()),
            )
            when {
                rows == null -> Box(Modifier.weight(1f))
                rows.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    LightText(
                        text = when (tab) {
                            Tab.TODAY -> "Nothing for today."
                            Tab.ALL -> "No reminders."
                            Tab.DONE -> "Nothing done yet."
                        },
                        variant = LightTextVariant.Copy,
                        lighten = true,
                        align = TextAlign.Center,
                    )
                }
                else -> LightScrollView(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 1f.gridUnitsAsDp()),
                ) {
                    rows.forEach { r ->
                        ReminderRow(
                            reminder = r,
                            detail = ReminderLogic.detail(r, today),
                            overdue = !r.done && ReminderLogic.isOverdue(r, now, today, zone),
                            onToggle = { viewModel.toggle(r) },
                            onOpen = { navigateTo(screenFactory = { EditScreen(it, store, r, isNew = false) }) },
                        )
                    }
                    if (tab == Tab.DONE) {
                        LightText(
                            text = "CLEAR ALL",
                            variant = LightTextVariant.Button,
                            modifier = Modifier
                                .lightClickable(onClick = { viewModel.clearDone() })
                                .padding(vertical = 1f.gridUnitsAsDp()),
                        )
                    }
                }
            }
            TabBar(
                selected = tab,
                onSelect = { viewModel.tab.value = it },
                onAdd = ::add,
            )
        }
    }
}

@Composable
private fun ReminderRow(reminder: Reminder, detail: String?, overdue: Boolean, onToggle: () -> Unit, onOpen: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .lightClickable(onClick = onToggle)
                .padding(vertical = 0.5f.gridUnitsAsDp())
                .padding(end = 0.8f.gridUnitsAsDp()),
        ) {
            LightIcon(icon = if (reminder.done) LightIcons.SELECT_ON else LightIcons.SELECT_OFF, size = 1.4f)
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .lightClickable(onClick = onOpen)
                .padding(vertical = 0.5f.gridUnitsAsDp()),
        ) {
            LightText(
                text = reminder.title,
                variant = LightTextVariant.Copy,
                lighten = reminder.done,
                strikethrough = reminder.done,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            detail?.let {
                LightText(text = if (overdue) "$it · overdue" else it, variant = LightTextVariant.Fine, lighten = !overdue)
            }
        }
    }
}

/** TODAY · ALL · DONE · ADD as text labels. LightBottomBar caps text items at three, so this is its own row. */
@Composable
private fun TabBar(selected: Tab, onSelect: (Tab) -> Unit, onAdd: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(4f.gridUnitsAsDp())
            .padding(horizontal = 1f.gridUnitsAsDp()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tab.entries.forEach { tab ->
            BarLabel(tab.label, selected = tab == selected, onClick = { onSelect(tab) })
        }
        BarLabel("ADD", selected = false, onClick = onAdd)
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.BarLabel(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier.weight(1f).lightClickable(onClick = onClick).padding(vertical = 1f.gridUnitsAsDp()),
        contentAlignment = Alignment.Center,
    ) {
        LightText(text = text, variant = LightTextVariant.Button, underline = selected, lighten = !selected && text != "ADD")
    }
}
