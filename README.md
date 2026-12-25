# Icon Changer

Xposed module + app: replaces an app's icon everywhere it is shown (Settings > App info, recents, share sheet, launcher)
without touching the app's APK.

- Build: `./build.sh` (needs JDK 11+, Android SDK). It prints the path of the signed APK; install that with `adb install -r --no-incremental`.
- Enable in Vector with the suggested scope, then reboot.
- To cover another app that *displays* icons, add that app to the scope. The app whose icon changes doesn't need to be.
- Icons come from an image file or any installed ADW/Nova-format icon pack (e.g. Moxy).
- Menu > Export / Import settings: a zip with `settings.json` (package -> shape) and `icons/<package>.png`.
- Menu > Reset: restores every original icon (asks you to type RESET).
- Logs: `adb logcat -d | grep IconChanger`. Each count in "loaded in" should be at least 1.

Not covered: notification small icons, in-app logos, shortcut icons, and icons a launcher overrides itself
(clear the icon in Smart Launcher to see this one).
