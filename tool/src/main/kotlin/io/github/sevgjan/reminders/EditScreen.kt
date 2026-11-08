package io.github.sevgjan.reminders

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewModelScope
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightScrollView
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

class EditViewModel(private val store: ReminderStore, initial: Reminder) : LightViewModel<Unit>() {
    val draft = MutableStateFlow(initial)

    /** Changing when a reminder is due lets it alert again. */
    fun setWhen(date: String?, time: String?) {
        draft.value = draft.value.copy(
            date = date,
            time = if (date == null) null else time,
            repeat = if (date == null) Repeat.NEVER else draft.value.repeat,
            alerted = null,
        )
    }

    fun save(onSaved: () -> Unit) = viewModelScope.launch {
        store.save(draft.value)
        onSaved()
    }

    fun delete(onDeleted: () -> Unit) = viewModelScope.launch {
        store.delete(draft.value.id)
        onDeleted()
    }
}

class EditScreen(
    sealedActivity: SealedLightActivity,
    private val store: ReminderStore,
    private val initial: Reminder,
    private val isNew: Boolean,
) : LightScreen<Unit, EditViewModel>(sealedActivity) {

    override val viewModelClass: Class<EditViewModel>
        get() = EditViewModel::class.java

    override fun createViewModel() = EditViewModel(store, initial)

    @Composable
    override fun Content() {
        val r by viewModel.draft.collectAsState()
        val today = LocalDate.now(ZoneId.systemDefault())

        RemindersPage {
            LightTopBar(
                leftButton = LightBarButton.LightIcon(icon = LightIcons.BACK, onClick = { goBack() }),
                center = LightTopBarCenter.Text(if (isNew) "New" else "Reminder"),
                modifier = Modifier.padding(bottom = 0.5f.gridUnitsAsDp()),
            )
            LightScrollView(modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 1f.gridUnitsAsDp())) {
                Field("Reminder", r.title) {
                    navigateTo(screenFactory = { TextEditorScreen(it, title = "Reminder", initialValue = r.title) }) { title ->
                        if (title.isNotBlank()) viewModel.draft.value = viewModel.draft.value.copy(title = title.trim())
                    }
                }
                Field("Date & Time", r.localDate?.let { listOfNotNull(ReminderLogic.dateLabel(it, today), r.time).joinToString(" ") } ?: "None") {
                    navigateTo(screenFactory = { WhenScreen(it, When(r.localDate, r.localTime)) }) { picked ->
                        viewModel.setWhen(picked.date?.toString(), picked.time?.let(ReminderLogic::formatTime))
                    }
                }
                Field("Repeat", r.repeat.label, enabled = r.date != null) {
                    viewModel.draft.value = r.copy(repeat = Repeat.entries[(r.repeat.ordinal + 1) % Repeat.entries.size])
                }
            }
            LightBottomBar(
                listOfNotNull(
                    if (isNew) null else LightBarButton.Text(text = "DELETE", onClick = { viewModel.delete { goBack() } }),
                    LightBarButton.Text(text = "SAVE", onClick = { viewModel.save { goBack() } }),
                ),
            )
        }
    }
}
