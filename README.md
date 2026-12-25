# Icon Changer

An Xposed module that changes app icons system-wide (Settings, recents, share sheet, launcher) without modifying the apps.

- Use any image, or an installed icon pack
- Export, import and reset your settings

Requires Android 14 and an LSPosed-based framework, such as Vector.

## Usage

1. Install the APK, enable the module with its suggested scope, and reboot.
2. Open Icon Changer, tap an app, and choose an icon.

If an app still *shows* old icons, add it to the scope. Notification icons, shortcuts and logos inside apps don't change.

## Build

```sh
KEYSTORE=~/.android/debug.keystore ./build.sh
```

Needs JDK 11+ and the Android SDK (platform 34, build-tools 36.0.0).
