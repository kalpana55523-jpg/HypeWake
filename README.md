# HypeWake

**Wake Up. Get HYPED. Make It Count.**

An offline-first Android alarm app foundation built with Kotlin, Jetpack Compose and Material 3.

## Phase 1

- Dark futuristic home screen with black, purple and orange colors.
- Bottom navigation for Home, Alarms, HYPE Zone, Progress and Profile.
- Responsive content width for phone and larger Android screens.
- No network permissions, account, advertisements, analytics, background service or real alarm scheduling.
- No audio assets are bundled in this foundation.

Feature areas beyond the home foundation are navigation placeholders. Alarm behavior, local persistence, audio, reboot recovery and settings will be implemented and tested in later small phases.

## Build locally

Install a JDK 17 and Android SDK platform/build tools 36, then run:

```sh
./gradlew testDebugUnitTest
./gradlew assembleDebug bundleRelease
```

## Free CI build

The GitHub Actions workflow runs unit tests, creates a debug APK and unsigned release AAB, then retains them as a downloadable workflow artifact for 14 days. A GitHub repository and enabled Actions are needed to run it. No signing credentials are configured; the AAB is not Play Store ready.
