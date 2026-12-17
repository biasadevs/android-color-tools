# Zoom Fix

Makes a four-finger pinch in a three-app split zoom out to show all the apps, as on the OnePlus Open,
instead of turning them into floating windows. For the OPPO Find N5 on ColorOS 17.

The secure setting `panoramic_forced_disable_state` picks the behaviour: 1 turns Free-Flow Window off
and brings the zoom-out back. The ColorOS launcher rewrites it to 0 each time it re-checks the default
home app, so this app watches it and puts it back. An hourly job restarts the watch if it was lost.

## Install

In Developer options, turn on **USB debugging** and **Disable system optimization** (ColorOS refuses the
grant without it), then:

    .\gradlew.bat :zoomfix:assembleRelease
    adb install -r zoomfix\build\outputs\apk\release\zoomfix-release.apk
    adb shell pm grant dev.local.zoomfix android.permission.WRITE_SECURE_SETTINGS
    adb shell dumpsys deviceidle whitelist +dev.local.zoomfix

The last line exempts it from battery limits. Without it, Android stops running the watch once the app
has not been opened for a while.

Then open Zoom Fix once. Updating keeps the permission; uninstalling loses it and leaves the setting as it was.
Turning the switch off in the app sets it back to 0.
