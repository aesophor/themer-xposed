# Changelog

## 1.4.0 - 2026-12-27

### Added
- **Apply icon pack** in the menu of the App icons page: uses an installed icon pack for all apps it has icons for. You can keep the custom icons you already have. Type APPLY to confirm.

### Fixed
- After Themer is updated, icon changes show in the launcher and SystemUI without restarting the phone.

### Updating from 1.3.3
Restart the phone once after installing. Later updates won't need it for icons.

## 1.3.3 - 2026-12-27

### Fixed
- Imported fonts: collections with Japanese, Korean and Chinese versions use the Chinese one, and condensed files no longer replace the normal width. Import a font again to get this.
- Condensed text stays condensed if the imported font has no condensed width.
- The preview of a Chinese font shows Latin letters in Roboto, as the system does.
- Serif text in Simplified Chinese keeps its own font if only a Traditional one was imported, and the other way round.
- If SystemUI or the launcher keeps crashing after a start, the stock font comes back at once. Restarting three times in a row, each time within 90 seconds, also brings it back, e.g. if a font can't be read. It stays until you choose a font again. Safe mode uses the stock font too.
- A failed start is counted once, not twice, so the stock font comes back after three as intended.
- The chosen font stays after Android updates its own fonts.
- Icon pages: a damaged icon or icon pack no longer closes the app, a failed save is reported, and rotating the phone during an import no longer shows old icons.
- A file that hangs, e.g. in the cloud, no longer blocks the icon list or font import, and a failed export no longer deletes a file it couldn't open.
- Font page: the choice no longer changes by itself, an import survives rotating the phone, and a failed save keeps the old font.

### Updating from 1.3.2
Restart the phone after installing. If you imported a font, import it again.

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
