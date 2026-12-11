# ColorOS 3 Button Bottom Swipe Navigation

Three navigation marks for the OnePlus 16. In portrait, swipe up from the left mark for **Recents**, from the centre for **Home**, and from the right for **Back**. In landscape, swipe inward from the side. A short tap also works. The active mark follows your swipe, and an optional pulse plays as your finger crosses the swipe threshold.

| Navigation preview and appearance | Colour and vibration controls |
| --- | --- |
| ![Bottom Swipe settings with three navigation marks and appearance sliders](docs/screenshots/appearance.png) | ![Colour controls, haptic feedback switch, and vibration intensity slider](docs/screenshots/feedback.png) |

## Compatibility

Tested on **OnePlus 16 (PYB110)**, **ColorOS 17 / Android 17**, build **A.44** (`PYB110_11.A.44_0440_202610302310`), with LSPosed 2.2.1 (libxposed API 102). The public APK can be installed on Android 11 and newer. The navigation hooks activate only on Android 17 when the expected ColorOS System UI interfaces are available.

Other OnePlus models, other ColorOS builds, and OPPO phones are untested. See the [official OnePlus 16 specifications](https://www.oneplus.com/cn/16/specs) and [OPPO’s ColorOS 17 overview](https://www.oppo.com/en/events/oppo-coloros17/).

## Installation

1. Download and install `Bottom-Swipe-for-OnePlus.apk`. [GitHub Releases](https://github.com/wiredroid/bottom-swipe-oneplus/releases) · [LSPosed repository releases](https://github.com/Xposed-Modules-Repo/io.github.wiredroid.bottomswipenav/releases)
2. In LSPosed, enable **Bottom Swipe for OnePlus**, scope it to **System UI**, and restart System UI or reboot Android.
3. Select **Buttons** in ColorOS System navigation to activate the custom marks. Open **Bottom Swipe for OnePlus** from the launcher or from the module’s settings in LSPosed. Sliders show changes in the preview as you move them and apply to the system bar when released.

The public release uses the application ID `io.github.wiredroid.bottomswipenav`. If you used the development build (`dev.local.bottomswipenav`), disable it in LSPosed before enabling the public build. Disable the old **Compact Three-Button Bar** KernelSU companion if it is installed. The public APK handles the complete navigation bar. The development and public app IDs have separate settings.

## Controls

- **Button order** — place Back on the left or right in portrait, or at the top or bottom in landscape. Home stays in the centre.
- **Home long press** — hold the centre mark, or swipe inward from Home and hold your finger in place. Both invoke the native ColorOS Home hold action while your finger is down. [Circle to Search](https://support.google.com/android/answer/14508957) availability depends on the phone’s firmware and settings. A quick swipe goes Home.
- **Appearance** — opacity, mark length, line thickness, and equal spacing.
- **Colour** — presets, automatic system colour, or a custom hex value. Examples are `#ABC`, `#AABBCC`, and `#AABBCC80`. The final two digits of an eight-digit `#` value set opacity.
- **Swipe feedback** — turn the pulse on or off and adjust its intensity. The pulse fires at the swipe threshold. Navigation completes on release.

The app saves your choices on the device and applies them to System UI when LSPosed connects. Updates to the same app keep existing preferences.

## System navigation and recovery

**Buttons** places the marks along the bottom in portrait. In landscape they stack vertically on the same side as the stock ColorOS buttons and move to the opposite side when you flip the phone. **Gestures** hands navigation back to ColorOS immediately. If the stock ColorOS handle is hidden, check the ColorOS gesture guide setting and any separate System UI module that customises its opacity or visibility.

Buttons mode reports the full 26 dp navigation inset to apps. Apps that draw edge-to-edge without respecting Android’s navigation insets can still place their content behind system controls.

To restore stock navigation, disable the module in LSPosed and restart System UI or reboot Android.

## Build from source

On Windows, install PowerShell 7, JDK 17, Android SDK Platform 36, and Android Build Tools 36.0.0. Set `JAVA_HOME` and `ANDROID_HOME` or pass the paths explicitly. Supply your own PKCS#8 DER signing key and X.509 certificate. Keep the signing key private and reuse it for updates to the same app ID.

```powershell
pwsh -File ./build.ps1 -SigningKey 'C:/keys/release.pk8' -SigningCertificate 'C:/keys/release.pem'
```

The script downloads libxposed 102.0.0 dependencies from Maven Central and writes the APK to `dist/`. For a separate test install, pass a different `-AppId`.

The project source is available under the [MIT License](LICENSE). The packaged libxposed service and interface are distributed under the [Apache License 2.0](third-party/libxposed-LICENSE.txt).

OnePlus and ColorOS marks identify the device and firmware. Bottom Swipe is an independent project. Brand assets are attributed in [Brand assets](branding/SOURCES.md)..
