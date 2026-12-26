# Changelog

## 1.3.2 - 2026-12-26

Icon Changer is now **Themer**. It keeps your icons and settings.

### Added
- System font: use Google Sans Flex, the font of Pixel phones, instead of Roboto.
- Import your own font files (TTF, OTF, TTC), including Traditional and Simplified Chinese, and delete them again.
- A preview of each font.
- Fonts that are damaged or shaped like an attack on CVE-2025-27363 are refused. Other malicious fonts are not detected, so only import fonts you trust.
- If the phone fails to start three times in a row with a changed font, the next start uses the stock one.

### Changed
- A new home screen leads to app icons and the system font.

### Updating from 1.0.0
Tick **System Framework** in the module's scope, then restart the phone. Without it, the font doesn't change.

## 1.0.0 - 2026-12-26

- First release: change app icons system-wide with any image or an icon pack, and export, import or reset them.
