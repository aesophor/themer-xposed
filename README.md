# Themer

An Xposed module that themes the phone without modifying apps or system files.

- **App icons:** changed system-wide (Settings, recents, share sheet, launcher). Use any image or an installed icon pack, and export, import or reset them.
- **System font:** Google Sans Flex, the font of Pixel phones, or your own font files (TTF, OTF, TTC) instead of Roboto. Select all files of a font at once: regular, italic, Chinese. Fonts shaped like an attack on CVE-2025-27363 (FreeType up to 2.13.0) are refused, but only import fonts you trust.

Requires Android 14 and an LSPosed-based framework, such as Vector.

## Usage

1. Install the APK, enable the module with its suggested scope, and reboot.
2. Open Themer. For icons, tap an app and choose one, or use **Apply icon pack** in the menu to change all apps the pack covers at once. For the font, choose one and restart the phone.

Updating from 1.0.0: also tick **System Framework** in the module's scope, or the font won't change.

If a font makes the phone hard to use, restart it three times in a row, each time within 90 seconds: the fourth start uses the default font. Tap your font in Themer to try it again.

If an app still *shows* old icons, add it to the scope. Notification icons, shortcuts and logos inside apps don't change.

Apps that bundle their own font keep it, and so do some web pages. Characters Google Sans Flex lacks, such as Cyrillic, use Roboto.

## Build

```sh
KEYSTORE=~/.android/debug.keystore ./build.sh
```

Needs JDK 11+ and the Android SDK (platform 34, build-tools 36.0.0).

`assets/fonts/GoogleSansFlex.ttf` is [Google Sans Flex](https://github.com/googlefonts/googlesans-flex) (SIL OFL 1.1) with Roboto's line height, made with `tools/make_font.py`.
