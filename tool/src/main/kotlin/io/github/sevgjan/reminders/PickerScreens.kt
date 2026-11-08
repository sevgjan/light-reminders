package io.github.sevgjan.reminders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** What [WhenScreen] returns: a date with an optional time, or neither. */
data class When(val date: LocalDate?, val time: LocalTime?)

/**
 * Date and time on one screen. The time steps by 5 minutes; with no time set, the first tap on
 * either time stepper starts from the next full hour. NOW jumps to the current date and time.
 */
class WhenScreen(sealedActivity: SealedLightActivity, private val initial: When) :
    SimpleLightScreen<When>(sealedActivity) {

    @Composable
    override fun Content() {
        val today = LocalDate.now(ZoneId.systemDefault())
        var date by remember { mutableStateOf(initial.date ?: today) }
        var time by remember { mutableStateOf(initial.time) }

        fun stepTime(step: (LocalTime) -> LocalTime) {
            time = time?.let(step) ?: nextHour()
        }

        RemindersPage {
            LightTopBar(
                leftButton = LightBarButton.LightIcon(icon = LightIcons.BACK, onClick = { goBack() }),
                center = LightTopBarCenter.Text("Date & Time"),
            )
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(horizontalArrangement = Arrangement.spacedBy(1f.gridUnitsAsDp())) {
                        Stepper(date.dayOfMonth.toString(), "day", onUp = { date = date.plusDays(1) }, onDown = { date = date.minusDays(1) })
                        Stepper(
                            date.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH),
                            "month",
                            onUp = { date = date.plusMonths(1) },
                            onDown = { date = date.minusMonths(1) },
                        )
                        Stepper(date.year.toString(), "year", onUp = { date = date.plusYears(1) }, onDown = { date = date.minusYears(1) })
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(1f.gridUnitsAsDp()),
                        modifier = Modifier.padding(top = 0.5f.gridUnitsAsDp()),
                    ) {
                        // Tapping the time itself clears it, for a reminder that's just for the day.
                        Stepper(
                            time?.let { "%02d".format(it.hour) } ?: "--",
                            "hour",
                            onUp = { stepTime { it.plusHours(1) } },
                            onDown = { stepTime { it.minusHours(1) } },
                            onValue = { time = null },
                        )
                        Stepper(
                            time?.let { "%02d".format(it.minute) } ?: "--",
                            "minute",
                            onUp = { stepTime { it.plusMinutes(5) } },
                            onDown = { stepTime { it.minusMinutes(5) } },
                            onValue = { time = null },
                        )
                    }
                }
            }
            LightBottomBar(
                listOf(
                    LightBarButton.Text(text = "NONE", onClick = { goBack(When(null, null)) }),
                    LightBarButton.Text(text = "NOW", onClick = {
                        date = today
                        time = LocalTime.now(ZoneId.systemDefault()).withSecond(0).withNano(0)
                    }),
                    LightBarButton.Text(text = "SET", onClick = { goBack(When(date, time)) }),
                ),
            )
        }
    }

    private fun nextHour(): LocalTime = LocalTime.now(ZoneId.systemDefault()).plusHours(1).withMinute(0).withSecond(0).withNano(0)
}
