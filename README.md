# Android Color Tools

Small apps that fix things ColorOS and Android get wrong. No root, no internet permission.
Made for, and tested only on, an OPPO Find N5 with ColorOS 17.

| App | What it does |
| --- | --- |
| [Battery View](batteryview/README.md) | Screen-on time, a battery graph and charge history, read from Android's own battery log. |
| [Zoom Fix](zoomfix/README.md) | Brings back the four-finger pinch that zooms out to show every app in a three-app split. |
| [Quiet Shade](quietshade/README.md) | A Quick Settings DND toggle that hides ordinary notifications from the shade, lock screen and status bar. |
| [Width Keeper](widthkeeper/README.md) | Saves cover and inner screen widths, reapplies them from Quick Settings, and optionally restores them after reboot or folding. |

## Install

**Quiet Shade:** [download version 0.5](https://github.com/biasadevs/android-color-tools/raw/refs/heads/main/quietshade/downloads/QuietShade-0.5.apk),
install it, and grant Do Not Disturb access in the app. No ADB grant is needed.

**Battery View, Zoom Fix and Width Keeper:** build from source with JDK 21, the Android SDK and `adb`.
In the phone's Developer options, turn on **USB debugging** and **Disable system optimization**. ColorOS
refuses the permissions those apps need without the second one. Each app's README has its own commands.
