# Quiet Shade

A small Android app with a Quick Settings tile that silences ordinary
notifications and hides them from the notification shade, lock screen and
status bar while enabled. Turn it off to show undismissed notifications again.

Built to restore the notification-hiding behavior missing from DND on an
OPPO Find N5 running ColorOS 17.

Part of [Android Color Tools](../README.md).

**[Download Quiet Shade 0.5](https://github.com/biasadevs/android-color-tools/raw/refs/heads/main/quietshade/downloads/QuietShade-0.5.apk)**

## Features

- One-tap Quick Settings toggle, labeled **Quiet Shade**, with On / Off status.
- DND launcher icon and an optional crescent-moon Quick Settings icon.
- Uses Android's own DND rule and visual-hiding policy.
- Ordinary calls and message alerts are silenced; alarms and media stay allowed.
- No root, Shizuku, notification-reading access, accessibility service,
  network permission, ads or analytics.

Allowed alarms, DND-bypass channels, system-critical notifications and some
ongoing items may remain visible. This does not guarantee an empty panel.

## Install

1. Download the APK and install it. Android may ask you to allow installation
   from your browser or file manager.
2. Open **Quiet Shade** and grant it **Do Not Disturb access**.
3. Tap **Add Quick Settings tile**, or add it through Quick Settings > Edit.
4. Tap the tile to switch the mode on or off.
5. For a crescent icon, enable **Use moon icon in Quick Settings** in the app.

Version 0.5 updates Quiet Shade Test 0.4 in place. If ColorOS caches the old
tile label or icon, open the app, then collapse and expand Quick Settings;
remove and re-add the tile if needed. Earlier builds using `dev.quietshade.app`
are separate apps; switch those off and remove their old tiles.

Switch Quiet Shade off before uninstalling or revoking its DND access.
Turning it off removes only its own rule; other active DND modes may remain on.

## Why the unusual package name?

The application ID is **`android.app.stubs`**, while the displayed name is
**Quiet Shade**. This is intentional and is required for this workaround.

Read-only inspection of the tested Find N5's framework found that
`OplusZenModeHelperExtImpl.isUseManualConfig()` substitutes the global/manual
DND policy for a rule's custom policy, except when the rule's package is
`android.app.stubs`. `ZenModeHelper.applyCustomPolicy()` returns early when
that substitution occurs. Global DND configuration also forces notification
list, status-icon and badge hiding off. Those behaviors explain why normal
automatic-rule and legacy-global builds did not hide notifications.

Using the exempt application ID allows the app's own visual-hiding policy
to be applied on this firmware. No system files are changed. This app is
not Google's official compatibility-test package, is not system-signed,
and gains no system permissions from the name.

Only one app with a given application ID can be installed at a time. This
app conflicts with a genuine Android test package or another workaround
using the same ID. An OPPO update can change or remove the exception.
This is a firmware-specific workaround, not a supported OPPO API.

## Compatibility and validation

- Minimum Android version: **Android 10 / API 29**.
- Target SDK: **36**. The standalone script compiles with SDK **36**; the
  collection's Gradle module compiles with SDK **37**.
- Notification hiding was confirmed by the user on an **OPPO Find N5,
  CPH2671, Android 17 / API 37, ColorOS build CPH2671_17.0.0.100(EX01)**
  using version 0.4. Version 0.5 retains that DND implementation and adds
  the branding, icons and icon preference.
- A OnePlus 8T on OxygenOS 14 was inspected as a working Bedtime reference;
  that is not a claim that this APK was tested there.
- Version 0.5 was compiled and its signature, alignment, metadata and signing
  continuity with 0.4 were verified. Its UI changes still need device testing.

If something does not work, use **Copy diagnostics** and include the report
with the phone model and firmware version in an issue. Reports contain device
and DND-policy information, not notification contents. Review before sharing.

## Build from source

This is a minimal Java Android project using platform APIs directly. From
the Android Color Tools repository root, build its Gradle module with:

```powershell
.\gradlew.bat :quietshade:assembleDebug
```

This produces `quietshade/build/outputs/apk/debug/quietshade-debug.apk` and
uses the collection's JDK 21, SDK 37 and Gradle setup. A normal debug signing
key cannot update the downloadable APK; see the signing note below.

Alternatively, from the `quietshade` directory, the standalone Windows
build script invokes the official SDK tools without Gradle or other
third-party runtime dependencies.

Requirements:

- Windows and PowerShell.
- JDK 17 or newer, with `java`, `javac`, `jar` and `keytool` on PATH.
- Official Android SDK **platform 36** and **build-tools 36.0.0**.

```powershell
.\build.ps1 `
  -PlatformDirectory 'C:\Android\Sdk\platforms\android-36' `
  -BuildToolsDirectory 'C:\Android\Sdk\build-tools\36.0.0'
```

The script produces `QuietShade-0.5.apk` at the project root. Intermediates
and a local development signing key go under `build/`; use `-BuildDirectory`
to choose another directory. Generated files and private keys are ignored by Git.

The script creates a development key if one does not exist. A self-built APK
using a new key **cannot update the downloadable APK**: Android requires a
matching signing certificate. The original app signing key is not published
in this repository. Turn the installed app off before uninstalling it to
switch to your own build.

## License

[MIT](LICENSE).
