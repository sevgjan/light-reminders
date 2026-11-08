# Reminders

Simple reminders for the Light Phone III. One list, no accounts, no sync.

- **TODAY** shows what's due today and anything overdue. **ALL** shows every open reminder by date, with undated ones last. **DONE** shows what you've checked off.
- Each reminder has an optional date, time and repeat (every day, week or month). Checking off a repeating reminder moves it to its next date.
- Reminders with a time send a notification. LightOS marks the tool with an asterisk until you open it.
- Optional morning summary (7, 8 or 9 o'clock) of what's due that day.

## About notification timing

The Light SDK has no exact-time alarms yet. Reminders gets close the way the Pray tool does: a background check runs every 15 minutes, and when a reminder is less than 20 minutes away it hands off to a short background job that waits for the minute and posts the notification. While the tool is open it alerts on its own timer. When LightOS offers scheduled notifications to tools, Reminders will switch to them.

## Privacy

Everything stays on the phone. No network permission, no account, no analytics. Permissions: notifications and vibration.

## Build

This repo holds only the `tool/` module. Copy it into a checkout of [light-sdk](https://github.com/lightphone/light-sdk) (0.2.3 or newer, for notifications), replacing its `tool/`, then:

```sh
./gradlew :tool:testDebugUnitTest :tool:assembleRelease
```

## License

MIT, see `LICENSE`.
