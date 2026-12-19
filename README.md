# NavBridge

NavBridge reads the ongoing Google Maps navigation notification on your Android phone and posts short turn cues for your Huawei Band 11 Pro. Huawei Health or Gadgetbridge handles the Bluetooth connection. **Offline** is the default build. It includes local Vibe lines and has no internet or location permissions. Only the **online** build includes Ride mode. The app saves settings only. Read [SECURITY.md](SECURITY.md) for data handling, host names, tests and dependency verification.

## Build and install

This checkout uses JDK 25, Android SDK Platform 37, Build Tools 36.0.0 and the Gradle wrapper. NavBridge runs on Android 8.0 (API 26) or later and targets API 37. The commands below use the Android Studio and SDK paths on this machine.

```bash
cd "$HOME/AndroidStudioProjects/NavBridge"
export JAVA_HOME=/snap/android-studio/current/jbr
export ANDROID_HOME="$HOME/Android/Sdk"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
./gradlew assembleOfflineDebug assembleOnlineDebug
./gradlew testOfflineDebugUnitTest testOnlineDebugUnitTest
```

Both APKs use the same package and replace one another. On the phone, enable Developer options and USB debugging, connect the USB cable and accept the authorization prompt. With one Android target connected, install the offline build as follows.

```bash
adb devices -l
adb install -r app/build/outputs/apk/offline/debug/app-offline-debug.apk
adb shell am start -n com.example.navbridge/.MainActivity
```

For Ride mode instead, install with `adb install -r app/build/outputs/apk/online/debug/app-online-debug.apk`. Switching to offline clears online settings, including any saved traffic credential, when the app starts. The first run of either build discards legacy plaintext keys. Enter a fresh key in the online build if you use road alerts.

## Set up the phone and band

1. Open **NavBridge → Notification access**. Select **NavBridge** and enable notification access. Return to the app and check that access is enabled and the listener is connected.
2. Tap **Send test cue**. On Android 13 or later, grant the notification permission when prompted. The test posts a left turn. In **Cue notification settings → Navigation cues**, allow alerting, vibration and pop-up/banner display if your phone offers those controls. Test with the phone unlocked and Do Not Disturb off.
3. In Android's notification access settings, also enable access for the companion app that is already connected to your band. Then follow its forwarding setup below.

| Companion | Forward NavBridge cues |
| --- | --- |
| Huawei Health | Open **Devices → your band → Notifications**. Enable notifications or **Sync notifications from phone to watch**, then enable **NavBridge** in the app list. For a test with the phone screen on, turn off **Mute notifications when using phone** if available. [Huawei band notification settings](https://consumer.huawei.com/uk/support/content/en-gb15948469/) |
| Gadgetbridge | Open **Settings → Notifications → Applications list → NavBridge** and allow forwarding. Allow delivery while the phone screen is on for the desk test. Keep its minimum forwarding interval below five seconds. Gadgetbridge lists Band 11 Pro support as experimental. [Notification settings](https://gadgetbridge.org/basics/features/notifications/) · [Band 11 Pro support](https://gadgetbridge.org/gadgets/wearables/huawei-honor/#huawei-band-11-pro) |

## Desk test

1. Tap **Send test cue** with the default style. Look for **← Left** with body **Test cue** on the phone and band. The app's **Last cue sent** should say **manual test**. Tap again within ten seconds to check duplicate suppression. After a process restart, the first cue can wait up to ten seconds while the previous process's duplicate window expires.
2. Tap **Dry-run replay** and keep the phone awake. The replay runs without Maps or listener access. It uses the default cue settings for a repeatable test and leaves your saved settings intact. The 14 synthetic updates run five seconds apart. The last cue arrives about 65 seconds after the first. Tap **Stop replay** to end early.
3. Compare the notifications with the sequence below. The first three show **1200 m · Oak Road**, **200 m · Oak Road**, then **50 m · Oak Road**. The first reason is **new instruction** and the next two are **threshold 200 m** and **threshold 50 m**. The roundabout body includes **Exit 2**. The final status should read **Replay complete · 14 cues sent.**

| Replay samples | Expected titles in order |
| --- | --- |
| 1–3 | ← Left, ← Left, ← Left |
| 4–7 | ↗ Slight right, ↖ Keep left, ⟳ Roundabout, ↶ U-turn |
| 8–11 | ↑ Straight, ↖ Slight left, ↗ Keep right, ↰ Sharp left |
| 12–14 | ↱ Sharp right, → Right, ⚑ Arrive |

If a cue appears on the phone but the band stays quiet, check whether the companion forwards **NavBridge**, and whether the band is in Do Not Disturb or Sleep mode. Android's notification cooldown can also suppress banners during a burst or just after boot. [Huawei notification troubleshooting](https://consumer.huawei.com/en/support/content/en-us15945721/)

## Test a Maps cycling route and export a capture

1. While stationary, start **Cycling** navigation in Google Maps. Confirm that Maps shows an ongoing navigation notification, then return to NavBridge. The listener filters by package `com.google.android.apps.maps`. It captures Maps notifications for diagnostics and processes instructions only from ongoing ones. Travel mode is selected in Maps.
2. Wait for a Maps update. The listener processes new events only. **Last Maps notification** shows recognized turns and distances, with street names replaced by X and other private fields masked. Layout names and indexes help identify missing fields.
3. For a temporary local inspection, turn on **Show raw debug text** before a new Maps update. Its contents are discarded when you switch it off or leave the app. **Clear diagnostics** empties the buffer.
4. Tap **Export and redact** to review the latest redacted Maps event. Tap **Share** to choose a recipient through Android, or cancel. The app writes no export file or clipboard entry.
5. Open **Privacy** to review permissions, enable device credential protection or hide notification details on the lock screen. Both protections start off. After changing lock-screen visibility, test that the band still receives the full cue.

## Cue settings

Open **Cue settings**, edit the values and tap **Save**. The listener reads them on each ongoing Maps update. The defaults are **200,50** metres, a **4** second minimum gap, **Arrow plus word** and **Cue on each new instruction** enabled. The other styles are **Word only** and **Arrow only**.

Changed instruction text or a distance increase of more than 30 metres since the previous update can trigger a new-instruction cue. ETA changes alone do not trigger one. For the same instruction, a distance at or below a configured threshold can trigger one more cue for that threshold. If an update skips several thresholds, the nearest reached threshold produces one cue. A cue blocked by the minimum gap is reconsidered on the next eligible Maps update. The ten-second duplicate check compares the final title and body across navigation, replay and manual tests.

The English maneuver table is in `NavigationParser.kt`. Distances support m, km, ft, mi and yd with a decimal point or comma. Durations such as `5 min` do not count as distances. Conflicting maneuver fields produce no cue. Titles fit within 16 characters and bodies within 40, including a trailing ellipsis when text is shortened.

## Info tails and Ride mode

A turn keeps its original title and distance/street line. When a fresh line is available, NavBridge appends it to the same notification body. Expand the notification on the phone to see both body lines. Band and companion software determine how many lines they display. Vibe can supply a local line even with online extras off.

The following steps require the online APK.

1. Open **Info tail settings**. Choose providers, nearby place categories, and emoji or text prefixes. The online master, standalone pings and road alerts start off. Road alerts also need your own TomTom Traffic Incident Details key.
2. Enable **Online extras and Ride location**, then tap **Start Ride mode** from the visible app. Allow notifications and location when asked. Precise location enables GPS measurements. With approximate access, Ride mode can use the system network location provider. Speed and bearing depend on the fix.
3. Start Google Maps navigation within two minutes. Ride mode requests a fix every five seconds and ends after two minutes without a Maps navigation update. End it sooner with **Stop** in the ongoing notification or **Stop Ride mode** on the main screen. Turning off the online master also ends the ride.
4. Tap **Send test cue** or use Maps normally. The optional third line is capped at 28 characters. Providers rotate, and the previous 20 posted cues are checked for repeated lines. Vibe includes ride time, pace, distance and 5 km milestones. Optional standalone pings use a separate notification and require a fresh measured speed below 3 km/h and a ten-minute interval.

| Source | Data sent during a ride | Refresh policy |
| --- | --- | --- |
| Open-Meteo weather | Latitude and longitude rounded to two decimals | At most every 15 minutes. Rain is the forecast hourly probability. Sunset countdown uses the forecast sunset time. [Forecast API](https://open-meteo.com/en/docs) |
| Open-Meteo air quality | Latitude and longitude rounded to two decimals | At most every 30 minutes. A line appears for US AQI of 151 or higher. [Air quality API](https://open-meteo.com/en/docs/air-quality-api) |
| OpenStreetMap / Overpass | Search centre rounded to three decimals and selected amenity categories | One combined 2 km query after ten minutes or movement over 1 km. Overload responses trigger backoff, including any Retry-After delay. Directions are relative to the current GPS bearing above 5 km/h. [Overpass fair use](https://dev.overpass-api.de/overpass-doc/en/preface/commons.html) |
| TomTom | API key and an approximately 3 km × 3 km bounding box rounded to three decimals | At most every five minutes. Only recognized, present incidents with usable geometry produce a line. [Incident Details](https://developer.tomtom.com/traffic-api/documentation/traffic-incidents/incident-details) |

The diagnostics screen shows each provider’s latest request time in UTC and any error from that request during the current ride. Errors use fixed descriptions or HTTP status codes so private request details stay out of diagnostics. Exports mask secrets and coordinates. The API key field, rate limits and rotation fingerprints are excluded from Android backup and device transfer.

Changing emoji prefixes or standalone pings keeps fresh data for the current ride. Changing place categories or the traffic key invalidates only the corresponding provider. Turning the master off stops location updates, cancels online work and clears the location-specific caches. Request cooldowns last for the current process. Ending a ride clears its diagnostics and rotation history. **Privacy → Turn off online features and delete key** ends the ride and removes the stored key.

To check that a provider outage cannot delay turns, leave Vibe enabled and run **Dry-run replay** with the phone offline. Expect **Replay complete · 14 cues sent.** To test a turn without any tail, turn off both Vibe and online extras and tap **Send test cue**. Wait ten seconds between identical test cues.

Ride mode declares the location foreground-service type and its permissions. The activity requests coarse and fine location together and starts the service while visible. [Android foreground-service types](https://developer.android.com/develop/background-work/services/fgs/service-types#location) · [Android runtime location permissions](https://developer.android.com/develop/sensors-and-location/location/permissions/runtime)

## Verify the merged manifest

The local manifest tests check each flavor’s permission and component declarations after merging. Neither flavor asks for Bluetooth or background location.

```bash
./gradlew assembleOfflineDebug assembleOnlineDebug
./gradlew testOfflineDebugUnitTest testOnlineDebugUnitTest
```

## Original implementation tasks

The list below records the original implementation. Ride and provider files now live in the online source set. See [the hardening changes](SECURITY.md#changed-files) for current paths.

| Task | Changed files | Command |
| --- | --- | --- |
| 1. Baseline build | Root and app `build.gradle.kts`, `gradle/libs.versions.toml`, `app/src/main/AndroidManifest.xml`, `MainActivity.kt`, `NavBridgeService.kt`, `CueNotifier.kt`, `app/src/main/res/drawable/ic_cue.xml`. Removed generated `ui/theme/Color.kt`, `Theme.kt`, `Type.kt` and the Android test `ExampleInstrumentedTest.kt`. | `./gradlew assembleDebug` |
| 2. Diagnostics and redacted export | `MainActivity.kt`, `DebugState.kt`, `NavBridgeService.kt`, `CueNotifier.kt` | `./gradlew assembleDebug` |
| 3. Parsing and thresholds | `MapsNotificationReader.kt`, `NavigationParser.kt`, `CueEngine.kt`, `NavBridgeService.kt` | `./gradlew assembleDebug` |
| 4. Listener recovery | `NavBridgeService.kt`, `DebugState.kt`, `MainActivity.kt` | `./gradlew assembleDebug` |
| 5. Settings | `CueSettings.kt`, `CueSettingsDialog.kt`, `CueEngine.kt`, `NavBridgeService.kt`, `MainActivity.kt` | `./gradlew assembleDebug` |
| 6. Small-screen formatting | `Cue.kt`, `CueEngine.kt`, `CueNotifier.kt`, `NavBridgeService.kt`, `MainActivity.kt` | `./gradlew assembleDebug` |
| 7. Duplicate suppression | `RecentCues.kt`, `CueNotifier.kt`, `NavBridgeService.kt`, `MainActivity.kt` | `./gradlew assembleDebug` |
| 8. Replay and tests | `DryRun.kt`, `CuePipeline.kt`, `MainActivity.kt`, `NavBridgeService.kt`, tests `NavigationParserTest.kt` and `CueEngineTest.kt`. Removed `ExampleUnitTest.kt`. Final checks also refined redaction in `DebugState.kt` and `NavigationParser.kt`, shared pacing in `CueEngine.kt`, and forwarding keys in `CueNotifier.kt`. | `./gradlew assembleDebug testOfflineDebugUnitTest testOnlineDebugUnitTest` |
| 9. Setup and verification | `README.md` | `./gradlew assembleDebug testOfflineDebugUnitTest testOnlineDebugUnitTest` |
| 10. Rotating info tails and Ride mode | `Cue.kt`, `CueNotifier.kt`, `DebugState.kt`, `ExtrasDialog.kt`, `InfoRuntime.kt`, `InfoSettings.kt`, `InfoTails.kt`, `MainActivity.kt`, `NavBridgeService.kt`, `OnlineInfo.kt`, `Privacy.kt`, `ProviderData.kt`, `RideData.kt`, `RideService.kt`, `Vibe.kt` | `./gradlew assembleDebug` |
| 10. Permissions, privacy, tests and setup | `app/src/main/AndroidManifest.xml`, `app/src/main/res/xml/backup_rules.xml`, `app/src/main/res/xml/data_extraction_rules.xml`, `app/build.gradle.kts`, tests `InfoTailsTest.kt`, `ManifestTest.kt`, `ProviderDataTest.kt`, and `README.md` | `./gradlew testOfflineDebugUnitTest testOnlineDebugUnitTest` |
