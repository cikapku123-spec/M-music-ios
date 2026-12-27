# M-Music for iOS (Kotlin Multiplatform)

The iOS shell lives here. Shared Kotlin code lives in `../shared`
(module `:shared`, targets Android + iOS arm64/simulator).

## Status

- `:shared` commonMain contains the platform-independent models (songs,
  artists, playlists, lyrics models, EQ presets) and compiles for Android
  today. **The Android app is unchanged** — it just consumes `:shared` now.
- The SwiftUI app in `iosApp/` is a placeholder shell proving the pipeline.
  The Compose UI is not migrated yet, so there is no `MainViewController`
  bridge yet.

## Building the .ipa (on GitHub, because iOS needs macOS)

`.github/workflows/ios-build.yml` runs on a macOS runner:

1. Builds `:shared` for iOS (`linkReleaseFrameworkIosArm64`).
2. Generates the Xcode project from `project.yml` with XcodeGen.
3. Builds the app **unsigned** and packages `MMusic-unsigned.ipa`.

Run it from the repo's **Actions** tab → "Build unsigned IPA" → Run workflow,
or push changes under `shared/`, `iosApp/`, or the workflow itself.

### About signing

The artifact is unsigned. To install it on a real iPhone you must sign it:

- Free: AltStore / SideStore with a free Apple ID (7-day re-sign), or
- TrollStore on compatible devices, or
- A paid Apple Developer account (sign in CI with certificate/profile
  secrets for a permanent signed .ipa).

## Building locally on a Mac

```bash
../gradlew :shared:linkDebugFrameworkIosSimulatorArm64
brew install xcodegen
xcodegen generate
open MMusic.xcodeproj
```

## Migration order

1. Shared models (done — Android UI/behaviour unchanged).
2. Compose Multiplatform UI in commonMain + `MainViewController` bridge.
3. Repository/network + playback engine ports for iOS (the biggest piece:
   InnerTubeX/Media3 have no iOS equivalents yet).
