# Ignis Smart Launcher V1

A landscape-first Android launcher starter project built with Kotlin and Jetpack Compose.

## Included in V1
- Large live digital clock (12-hour format)
- Bold, large date
- Live weather for Hyderabad using the free Open-Meteo API (no API key)
- Weather refresh every 30 minutes
- Large touch-friendly tiles for Radio, Bluetooth, Wi-Fi, Calls, Music and Maps
- Radio tile tries a few common radio app package names; actual radio integration is head-unit specific
- Bluetooth and Wi-Fi tiles open Android system settings

## Build
1. Open this folder in Android Studio (recent version).
2. Allow Gradle sync and install any requested Android SDK components.
3. Connect the infotainment by USB debugging or build an APK.
4. Select Build > Build Bundle(s) / APK(s) > Build APK(s).
5. APK output: `app/build/outputs/apk/debug/app-debug.apk`.

## Important
- This is source code, not a prebuilt APK.
- Weather currently uses fixed Hyderabad coordinates. GPS-based location can be added after confirming the head unit's location capability.
- Bluetooth/Wi-Fi device names and live call overlays are not yet wired up.
- Radio hardware control requires the infotainment brand/model and MCU information.
- To use it as the home launcher, press Home and choose Ignis Smart Launcher if Android offers a launcher chooser. Some head units lock the default launcher.
