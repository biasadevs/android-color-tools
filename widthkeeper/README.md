# Width Keeper

Saves your preferred smallest width for the cover and inner screens of the OPPO Find N5 on ColorOS 17.
Reapply it with an **Apply width** Quick Settings tile, restore it after reboot, or apply it automatically
when folding. Presets start at 371 dp for the cover and 732 dp for the inner screen and can be edited in the app.

## Install

In Developer options, turn on **USB debugging** and **Disable system optimization** (older ColorOS:
"Disable permission monitoring"). ColorOS refuses the grant without the second one. Then run:

    .\gradlew.bat :widthkeeper:assembleRelease
    adb install -r widthkeeper\build\outputs\apk\release\widthkeeper-release.apk
    adb shell pm grant dev.local.densitytile android.permission.WRITE_SECURE_SETTINGS

Then open Width Keeper, edit the widths, and tap **Save & apply to current screen**. Tap **Add Quick
Settings tile** to add the tile; long-pressing the tile opens the app. The package name remains
`dev.local.densitytile` so an APK signed with the same key can update the original standalone app.

On the tested Find N5, permission monitoring could be turned back on after the grant and the app still
changed density successfully. Updating keeps the permission; uninstalling loses it. Installing an APK
signed with a different key requires uninstalling first, which also removes the saved presets.

## Automatic restore

- **Restore after reboot** reapplies the active screen's preset after first unlock. It makes up to three
  attempts to account for ColorOS startup timing. Allow auto-launch/background activity if ColorOS
  blocks startup. Force-stopping the app prevents boot restore until it is opened again.
- **Apply automatically when folding** watches panel changes with a foreground service and an ongoing
  notification. With this off, the tile still selects the right preset for the active screen.
- **Restore system default** disables both automatic features and clears the active screen's density
  override. Your saved widths are kept. From a computer, use `adb shell wm density reset` to clear it.

## How it works

- Uses the WindowManager density API with the ADB-granted `WRITE_SECURE_SETTINGS` permission. No root,
  running Shizuku service, or internet permission is needed. Preferences stay on the phone.
- Uses [LSPosed HiddenApiBypass 6.2](https://github.com/LSPosed/AndroidHiddenApiBypass) (Apache-2.0) to access
  the non-public WindowManager methods. The library does not grant the permission itself.
- Changes logical display 0, which ColorOS maps to the active panel. Inactive display IDs are left alone.
- Panel detection and conversion are tailored to the N5's 1140-pixel cover and 2248-pixel inner widths.
  Both initial presets convert to 491 DPI, so a fold watcher is not needed for this pair if ColorOS carries
  the density across panels. Other models and screen-resolution changes have not been validated.

## Test

After installing and granting permission:

    adb shell am instrument -w dev.local.densitytile/.SmokeTest

This briefly raises density by 1 DPI and restores it. A PASS verifies permission, non-public API access,
the density change and restoration, and both initial preset conversions. It passed on the Find N5,
including after restoring permission monitoring. The user reports the app works; a real reboot and
physical fold were not part of the automated test.
