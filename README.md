# Hermes Desktop (Windows)

Compose Multiplatform desktop client for Hermes. Reuses the `:shared` module from the sibling Android repo
(`../HermesAndroid/shared`) by path include, so controllers, pairing, store logic and strings have one source of truth.

## Layout

- `settings.gradle.kts`: includes `:desktop` and `:shared` (path `../HermesAndroid/shared`).
- `desktop/`: the desktop app
  - `Main.kt`: window, tray, wiring of `ChatController` with the desktop `Platform` and `Store`.
  - `DesktopPlatform.kt`, `DesktopStore.kt`, `DesktopAttachment.kt`, `DesktopUpdater.kt`, `DesktopTray.kt`: platform actuals.
  - `Ui.kt`: theme (system / light / dark / AMOLED), host list, add-host and pairing dialogs.
  - `src/main/strings/`: desktop-only strings. Shared strings are generated from the Android `strings.xml`.

## Build

Requires JDK 21 (set `JAVA_HOME`, or `org.gradle.java.home` in `gradle.properties`).

    ./gradlew :desktop:run
    ./gradlew :desktop:packageMsi

## Notes

- API keys and the host list are encrypted with Windows DPAPI (per Windows user) in `%APPDATA%/HermesDesktop/secrets.dpapi`.
  Settings live in `store.json` in the same folder. No secrets belong in the repo.
- Localisation: English and Simplified Chinese, from `values` and `values-zh-rCN`.
