# Battery View

Screen-on time, battery graph and charge history for ColorOS 17, read from Android's own battery log.
No tracker runs in the background, and the app has no internet permission.

## Install

1. In Developer options, turn on **USB debugging** and **Disable system optimization**
   (older ColorOS: "Disable permission monitoring"). ColorOS refuses the grants without it.
2. Build and install: `.\gradlew.bat :app:assembleRelease`, then
   `adb install -r app\build\outputs\apk\release\app-release.apk`
3. Grant the three permissions. Updating the app keeps them; uninstalling loses them.

       adb shell pm grant dev.local.batteryview android.permission.DUMP
       adb shell pm grant dev.local.batteryview android.permission.PACKAGE_USAGE_STATS
       adb shell pm grant dev.local.batteryview android.permission.INTERACT_ACROSS_USERS

Android 17 refuses `dumpsys batterystats` if any one is missing. `BATTERY_STATS` is not needed.

## How it works

- `HistoryParser` reads `dumpsys batterystats -c --history-start 0` and rejects incomplete output.
- `Merge` / `Store`: each sync replaces the whole period the log covers, in one transaction, so
  nothing is counted twice. If the log was wiped since the last sync, the hole is saved as "not
  recorded". `Gaps` then fills it in, marked as estimated, unless the phone may have charged in it:
  screen times come from usage events and the battery level is a straight line.
- `Timeline` does the sums. `Sync` also saves per-app sessions from `UsageStatsManager`.
- Syncs happen when the app opens or is refreshed and, through `SyncJob`, about hourly while charging.
- ColorOS wipes the log about 24 hours after the last wipe, so `SaveAlarm` also syncs once or twice
  shortly before that. ColorOS can run even exact alarms up to an hour late.

## Test

`.\gradlew.bat :app:testDebugUnitTest`

Some tests compare against a real log from the phone at `app/src/test/resources/real_history.txt` and are
skipped without it. It is git-ignored because it lists app names and usage times. The expected figures in
`RealLogTest` belong to that one log.

## Also in this repo

[Zoom Fix](zoomfix/README.md) brings back the four-finger zoom-out for three-app splits on the OPPO Find N5.
