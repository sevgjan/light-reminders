# Reminders

Simple reminders for the Light Phone III. One list, no accounts, no sync.

<p>
  <img src="screenshots/today.png" width="240" alt="TODAY: five reminders, two of them overdue">
  <img src="screenshots/reminder.png" width="240" alt="A reminder: Water the plants, today at 18:00, every day">
  <img src="screenshots/alert.png" width="240" alt="A full-screen alert at 15:49: Take out the recycling, with DONE, SNOOZE and CLOSE">
</p>

- **TODAY** shows what's due today and anything overdue. **ALL** shows every open reminder by date, with undated ones last. **DONE** shows what you've checked off.
- Each reminder has an optional date, time and repeat (every day, week or month). A repeating reminder alerts at every time, whether or not you checked off the last one; checking it off moves it to its next date.
- Optional morning summary (7, 8 or 9 o'clock) of what's due that day.

There are two builds of the same tool:

| | Sideload build ([Releases](../../releases)) | Tool Library build |
|---|---|---|
| Alert | Full screen: the time, the reminder, **DONE · SNOOZE · CLOSE**. Wakes the screen and opens over any app. | A notification. LightOS marks the tool with an asterisk until you open it. |
| Timing | At the minute, from exact alarms. Nothing runs in between. | At the minute, from background checks that wake the phone every 15 minutes (below). |
| Snooze | 15, 30 or 60 minutes | – |

## Install the sideload build

You need a computer with [adb](https://developer.android.com/tools/releases/platform-tools) (Android platform-tools), a USB cable, and USB debugging turned on on the phone.

1. Download `reminders-<version>.apk` from [Releases](../../releases).
2. Plug in the phone and run:

   ```sh
   adb install -r reminders-0.1.0.apk
   adb shell pm grant io.github.sevgjan.reminders android.permission.POST_NOTIFICATIONS
   adb shell appops set io.github.sevgjan.reminders SYSTEM_ALERT_WINDOW allow
   ```

   The second line lets it post alerts, which LightOS doesn't yet let tools ask for. The third lets an alert open over another app you're using.
3. Open Reminders once, so it sets its alarms. After that it keeps them set by itself, through restarts too.

## How the sideload build alerts

Reminders sets one exact alarm per reminder time, up to 30 days ahead, plus one for the morning summary. Each alarm wakes the phone only at its minute; there's no background job in between. Each alert tops the plan up again. If the phone was off at a reminder's time, it alerts once at the next morning summary, or when you next open Reminders.

The alert screen stays lit for a minute, then the screen times out as usual; the alert is still there when you wake the phone.

## About the Tool Library build's timing

The Light SDK has no exact-time alarms yet. The Tool Library build gets close the way the Pray tool does: a background check runs every 15 minutes, and when a reminder is less than 20 minutes away it hands off to a short background job that waits for the minute and posts the notification. While the tool is open it alerts on its own timer. When LightOS offers scheduled notifications to tools, Reminders will switch to them.

## Privacy

Everything stays on the phone. No network permission, no account, no analytics. The Tool Library build asks for notifications and vibration; the sideload build adds exact alarms, full-screen alerts, drawing over apps (only to open an alert), and starting after a restart (to set its alarms again).

## Build

This repo holds the `tool/` module and, for the sideload build, the `alerts/` module. Both build inside a checkout of [light-sdk](https://github.com/lightphone/light-sdk) (0.2.3 or newer, for notifications).

**Tool Library build:** copy `tool/` into light-sdk, replacing its `tool/`, then:

```sh
./gradlew :tool:testDebugUnitTest :tool:assembleRelease
```

**Sideload build:** as above, and also:

1. Copy `alerts/` into light-sdk next to `tool/`.
2. Replace `tool/src/main/kotlin/io/github/sevgjan/reminders/FullScreen.kt` with `alerts/bridge/FullScreen.kt`, and change its first line to `package io.github.sevgjan.reminders`.
3. Add to light-sdk's `settings.gradle.kts`:

   ```kotlin
   include(":alerts")
   gradle.afterProject {
       if (path == ":tool") dependencies.add("implementation", project(":alerts"))
   }
   ```

The APK is `tool/build/outputs/apk/release/tool-release.apk`. Release APKs are signed with the Light SDK's public development key, as SDK tools are by default, so an APK you build yourself installs over a downloaded one, keeping your reminders.

## License

MIT, see `LICENSE`.
