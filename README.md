# HypeWake

**Wake Up. Get HYPED. Make It Count.**

An offline-first Android alarm app built with Kotlin, Jetpack Compose, Material 3 and Room.

## Current features

- Home shows the next enabled alarm, its 12-hour time and date, enabled alarm count and today's goal check-ins.
- Alarms support create, edit, delete, enable/disable and repeat days, with clear AM/PM display.
- Goals can be created, checked off for each date and deleted; data is stored in Room on-device.
- Progress is calculated from saved alarm dismissals and goal check-ins, with week/month activity and recent alarm history. A dismissal does not prove that someone physically woke up.
- Settings save the default ringtone toggle and snooze duration locally and link to alarm permission controls.
- Android alarm scheduling, ringing, snoozing, dismissal, reboot/time-change recovery and permission fallbacks remain implemented in the alarm engine.
- Five-screen navigation and the black, purple and orange HypeWake branding are retained.
- The app has no account, ads, analytics, outbound calls or network permission. Alarm sound uses the device's default alarm ringtone; no music or voice assets are bundled.

The alarm engine and device-specific delivery still require Android build and physical-device testing, especially exact-alarm access, lock-screen behavior and OEM battery restrictions.

## Build locally

Install a JDK 17 and Android SDK platform/build tools 36, then run:

```sh
./gradlew testDebugUnitTest
./gradlew assembleDebug bundleRelease
```

## Free CI build

The GitHub Actions workflow runs unit tests, creates a debug APK and unsigned release AAB, then retains them as a downloadable workflow artifact for 14 days. A GitHub repository and enabled Actions are needed to run it. No signing credentials are configured; the AAB is not Play Store ready.
