# NavBridge security and privacy

**Choose offline for local navigation.** It is the default Android Studio flavor. Only the online APK implements providers and Ride mode. Both packages use `com.example.navbridge`, so installing the other flavor with the same signing key replaces the first. Open the app after an upgrade to complete settings cleanup.

## Threat model

NavBridge limits accidental disclosure to other apps, people viewing a locked phone, diagnostic recipients and external providers. It treats Maps notification content and provider responses as untrusted. It assumes a functioning Android sandbox, device credential system, system CA store and Android Keystore. A rooted device, a compromised OS, a malicious keyboard, a debugger attached to a debug build or a malicious band companion can defeat these protections. Use signed release builds for distribution.

Android grants notification listeners broad visibility. The callback reads the package name first. Only an exact match for `com.google.android.apps.maps` reaches the reader. No active-notification scan runs on connection or on cue delivery. After a reconnect the app waits for Maps to post another update. Non-ongoing Maps events can appear in diagnostics. Only ongoing instructions produce navigation cues.

The phone, notification history, other authorized listeners and a band can retain delivered notifications independently. Hiding lock-screen details and locking NavBridge do not revoke those permissions. Turning on app lock protects the UI and leaves background forwarding active. The device credential prompt comes from Android. NavBridge receives a result code and never sees the PIN or password.

## Data inventory and retention

| Data | Processing and lifetime | Verification |
| --- | --- | --- |
| Non-Maps package name | Compared on callback entry and discarded. No other content, timestamps or notification keys are read. | `ListenerTest` and the instrumented throwing notification |
| Maps package, notification key, title, text, subtext, large title and text, category, ongoing flag, post time, layout text, view IDs and layout failures | Used locally to recognize turns and construct the diagnostic entry. Original capture objects are transient. A parsed first step may wait for the remaining ten-second process startup window. | `MapsCaptureTest`, `PrivacyTest`, `MapsNotificationReader.kt` and `NavBridgeService.kt` |
| Current instruction, distance, threshold flags and turn identity | The active engine compares fingerprints and numbers. Its session ends on removal, a non-ongoing update, disconnect or ride end. The shared minimum-gap clock is in memory. Duplicate suppression uses fingerprints of the base title and body and a ten-second window, pruned on subsequent checks. | `CueEngineTest`, `RecentCues.kt` and the desk replay |
| Cue title, distance, street, exit and optional tail | The full cue goes to Android notifications and can be forwarded by an authorized companion. NavBridge replaces the previous turn. It cancels its turn and ping IDs at ride end. | Send a test cue. Inspect the phone, lock screen and band. |
| Diagnostics and previews | A single RAM ring holds up to 50 Maps and cue events. Each representation is capped at 8,192 characters. The safe form retains recognized maneuvers and distances, substitutes X for streets, and masks arbitrary text, times and ETAs. Raw recording starts off and applies only to new events. Pausing the activity or switching raw mode off drops all raw variants. Clear diagnostics, ride end and process death discard the ring. | `PrivacyTest` and the UI checks below |
| Export | The read-only preview uses the safe Maps entry even in raw mode. Only the Share button sends plain text to Android's chooser. No file, storage permission, clipboard write, or automatic recipient. The receiving app controls a shared copy. | Cancel the preview, then review the Android chooser without selecting a recipient. |
| Local status | Notification access, listener connection, notification permission and battery-optimization status are displayed on resume. The temporary set of enabled listener packages is used for a membership check. Dry-run progress, local time and generated Vibe lines stay in memory. | Main screen, `MainActivity.kt` and `DryRun.kt` |
| Saved preferences | App-private `cue_settings` holds thresholds, minimum gap, title style and new-instruction toggle. `privacy` holds lock-screen visibility and app lock. `ride_extras` holds provider choices, online toggle, categories, prefix style, pings and an optional sealed credential. Offline keeps only Vibe in that file. Settings last until changed, cleared or uninstalled. | Review the three preferences classes and the synthetic upgrade check below. |
| TomTom credential | A masked input disables autofill, view-state saving and personalized learning. Legacy plaintext is discarded on initialization. The online app stores a fresh AES-GCM IV and ciphertext with its authentication tag. The AES-256 key stays in Android Keystore. Plaintext is transient during entry and the traffic request. No credential is embedded in the build. | `RoadSecret.kt`, `ExtrasDialog.kt`, the online instrumentation and Delete key check |
| Ride fix, speed, bearing, elapsed time, total distance and milestones | The online service requests a fix every five seconds. The previous fix is replaced after calculating a segment. One rounded Overpass search centre is retained for movement-based refresh. No trail is accumulated. Stop, provider disablement, the online master switch or two minutes without Maps navigation end the ride. | `RideService.kt`, `RideData.kt`, `ProviderDataTest` and the ride checks |
| Cached responses, prepared lines, last request times and errors | RAM only. A provider cache is valid for its refresh interval, with location-based lines limited to a fresh fix. Diagnostics keep the latest request time and a fixed error category per provider. Clearing diagnostics drops those statuses. Ride end revokes sessions and clears caches, status, pending results, rotation history and ride state. Workers finishing cancellation cannot republish to the old session. | `InfoRuntime.kt`, `OnlineInfo.kt`, `InfoTailsTest` and the privacy screen |
| Rotation and request throttling | The last provider, per-provider line and 20 recent line fingerprints stay in memory. Process-only cooldowns and overload backoff contain no location or request body. A process restart resets them. Standalone pings require an opt-in, a fresh speed below 3 km/h and a ten-minute interval. | `InfoTails.kt`, `OnlineInfo.kt` and `RideService.kt` |

Deleting the credential removes the saved ciphertext and requests deletion of the Keystore alias. A failure to delete the alias is reported. Switching to the offline APK drops the online preference values at initialization. Use **Delete key** before switching if you also want the online Keystore alias removed. Removing local data does not revoke a credential at TomTom, retract a network request or guarantee physical erasure of old flash blocks. Rotate a previously exposed key with the provider.

## Permissions and components

- Both flavors request `POST_NOTIFICATIONS` and `VIBRATE`. AndroidX also contributes an app-specific signature permission for receiver isolation.
- Only `src/online/AndroidManifest.xml` adds `INTERNET`, `ACCESS_COARSE_LOCATION`, `ACCESS_FINE_LOCATION`, `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_LOCATION`. No Bluetooth, storage or background-location permission is requested.
- Only the launcher and notification listener are exported. Android's `BIND_NOTIFICATION_LISTENER_SERVICE` permission protects the listener. The location service is private, is started from the visible activity and uses explicit immutable pending intents for Open and Stop.
- Backup is disabled. Both backup rule formats exclude every supported file, database, preference, external and device-protected domain from backup and transfer. The app has no analytics or crash-reporting SDK.
- Release builds disable debugging and enable R8 minification, resource shrinking and log stripping. Application code contains no Android log calls. Debug builds allow debugging. Keep debug builds and USB debugging on trusted devices.

## Online requests

Only an active online ride with the master enabled, a fresh fix and the corresponding provider enabled can fetch data. The providers see the source IP, request time and `NavBridge/1.0` user agent. Rounding reduces precision and still reveals an approximate area. Repeated requests could let a provider infer travel. Remote retention is outside NavBridge's control.

| HTTPS host | Information sent | Normal refresh |
| --- | --- | --- |
| `api.open-meteo.com` | Latitude and longitude to two decimal places, forecast fields and time options | 15 minutes |
| `air-quality-api.open-meteo.com` | Latitude and longitude to two decimal places and US AQI field | 30 minutes |
| `overpass-api.de` | One two-kilometre query with a three-decimal centre and selected amenity categories | Ten minutes or over 1 km of movement, with at least 30 seconds between attempts and backoff for HTTP 429 or 504 |
| `api.tomtom.com` | Traffic key in the encrypted HTTPS query, three-decimal bounding box of about 3 km per side, incident fields and present-time filter | Five minutes, with explicit road alert opt-in and a key |

No Maps text, route, device ID, advertising ID or account ID is sent. The OS location provider and companion app can use their own services. NavBridge uses fixed endpoints, HttpsURLConnection, system trust anchors, standard hostname verification and no certificate pins. Cleartext and all redirects are rejected. Eight-second connection and read timeouts are paired with an overall disconnect timer. The reader caps bodies at 1,000,000 bytes, checks nesting, filters fields, removes control characters and limits retained strings to 64 characters. Only local labels and computed values are displayed. Response content never selects a URL, intent target or file path.

## Repeatable checks

Use the JDK and SDK environment in [README.md](README.md). From the project root run the following commands.

```bash
./gradlew assembleOfflineDebug
./gradlew assembleOnlineDebug
./gradlew testOfflineDebugUnitTest
./gradlew testOnlineDebugUnitTest
./gradlew lint
./gradlew lintOfflineDebug lintOnlineDebug lintOfflineRelease lintOnlineRelease
./gradlew assembleRelease
./gradlew app:dependencies
```

- `ManifestTest` inspects each merged debug manifest. Inspect the packaged debug and release permissions with `"$ANDROID_HOME/build-tools/36.0.0/aapt" dump permissions APK_PATH`. Check `app/build/outputs/mapping/<variant>/configuration.txt` for the R8 logging rule and the merged release manifest for debugging and exports.
- `LocalHttpsTest` starts a loopback-only JDK HTTPS server with a disposable certificate. The test JVM uses a temporary trust store and checks the production reader against fixed-size and chunked oversized bodies, malformed and deep JSON, untrusted strings and an HTTP downgrade. It makes no provider requests and deletes the test store. The app contains no test trust override.
- Review `app/build/reports/lint-results-*.xml` for errors and Security findings. Search production source for `activeNotifications`, `getActiveNotifications`, `android.util.Log`, `ClipboardManager` and `setPrimaryClip`. None are used. Check the offline and common source sets for Android location and HTTP client imports.
- SHA-256 verification is enabled through `gradle/verification-metadata.xml`. The initial command was `./gradlew --write-verification-metadata sha256 help`. The build, test, lint and release tasks were also run with that flag to cover detached tools such as AAPT2. Ordinary builds enforce the recorded hashes. A generated hash records the resolved bytes and is not an independent publisher attestation. Review new artifacts against trusted sources before accepting metadata changes. Do not regenerate checksums to bypass a mismatch.

### Run Android tests

Use a disposable emulator. The two installs replace each other. The test runner uses Android's platform instrumentation without an additional test library.

```bash
./gradlew assembleDebug assembleOfflineDebugAndroidTest assembleOnlineDebugAndroidTest
adb devices -l
for flavor in offline online; do
  adb install -r "app/build/outputs/apk/$flavor/debug/app-$flavor-debug.apk"
  adb install -r "app/build/outputs/apk/androidTest/$flavor/debug/app-$flavor-debug-androidTest.apk"
  adb shell am instrument -w com.example.navbridge.test/com.example.navbridge.SecurityInstrumentation
done
```

Expect `NavBridge security checks PASSED` for each flavor. Both tests call the real listener with a foreign notification whose content accessors throw after construction. Offline checks the no-op feature implementation. Online also checks cleartext policy and Keystore round-trip encryption, fresh IVs and deletion with a disposable alias.

### Check the phone and band

1. On a test installation, enable **Show raw debug text** and receive a new Maps event. Pause the app and reopen it. Check that raw mode is off, streets are X and the export contains no ETA, arrival time, coordinates, street or key. **Clear diagnostics** should leave no preview to share.
2. Enable **Hide cue details on lock screen**, send a test cue and lock the device. Check for **NavBridge cue** on the lock screen and verify the **full** cue reaches the band. Android and the companion can apply additional visibility rules.
3. With a device credential configured, enable **App lock**, leave and return. Cancel to check that no diagnostics appear. Reopen and authenticate. The setting defaults off and cannot be enabled without a secure credential.
4. On a disposable upgrade test, save a synthetic marker in an older build's legacy key field. Install either new APK with the same signature and launch it. Check that road alerts need key re-entry. In the online build, keep the master off, save a synthetic key, reopen settings and check the masked replacement prompt. Use **Delete key**, save again and confirm no key remains. Never print real preferences to a terminal or log.
5. During a test ride, check provider request times in **Privacy**, then stop the ride or wait two minutes without Maps updates. Confirm the service notification, ride state and diagnostic entries clear. The combined disable-and-delete action should also disable online providers and remove the stored credential. In-flight network bytes already sent cannot be recalled.

## Changed files

Kotlin paths in the table are relative to `app/src/<source set>/java/com/example/navbridge/`. The turn parser, cue engine, delivery pipeline and replay inputs are unchanged.

| Area | Files |
| --- | --- |
| Project and build | `.gitignore`, `README.md`, `SECURITY.md`, `app/build.gradle.kts`, `app/proguard-rules.pro`, `gradle/verification-metadata.xml` |
| Common manifest and backup | `app/src/main/AndroidManifest.xml`, `app/src/main/res/xml/backup_rules.xml`, `app/src/main/res/xml/data_extraction_rules.xml` |
| Common Kotlin | `AppFeatures.kt`, `CueNotifier.kt`, `CueSettingsDialog.kt`, `DebugState.kt`, `InfoTails.kt`, `MainActivity.kt`, `MapsNotificationReader.kt`, `NavBridgeService.kt`, `Privacy.kt`, `PrivacyScreen.kt`, `RecentCues.kt`, `Vibe.kt` |
| Offline | `InfoRuntime.kt` supplies the offline implementation |
| Online manifest and policy | `app/src/online/AndroidManifest.xml`, `app/src/online/res/xml/network_security_config.xml` |
| Moved from main to online | `ExtrasDialog.kt`, `InfoRuntime.kt`, `InfoSettings.kt`, `OnlineInfo.kt`, `ProviderData.kt`, `RideData.kt`, `RideService.kt` |
| New online files | `ResponseJson.kt`, `RideControls.kt`, `RoadSecret.kt` |
| Shared tests | `test` contains changes to `InfoTailsTest.kt`, `ListenerTest.kt`, `ManifestTest.kt` and `PrivacyTest.kt` |
| Online unit tests | `testOnline` adds `LocalHttpsTest.kt` and moves `ProviderDataTest.kt` from `test` |
| Instrumentation | `androidTest/SecurityInstrumentation.kt`, `androidTestOffline/FlavorChecks.kt`, `androidTestOnline/FlavorChecks.kt` using the Kotlin package path above |

## Resolved dependencies

Generated from the final `./gradlew app:dependencies` report on 19 December 2026. Lists use selected versions, remove duplicate edges, and include transitive modules. The two flavors have identical application runtime graphs. No new dependencies were added. AndroidX Core KTX is the declared runtime library. The Android Gradle plugin supplies the Kotlin runtime.

### Application runtime

```text
androidx.annotation:annotation-experimental:1.3.0
androidx.annotation:annotation-jvm:1.6.0
androidx.annotation:annotation:1.6.0
androidx.arch.core:core-common:2.1.0
androidx.arch.core:core-runtime:2.1.0
androidx.collection:collection:1.0.0
androidx.concurrent:concurrent-futures:1.0.0
androidx.core:core-ktx:1.10.1
androidx.core:core:1.10.1
androidx.interpolator:interpolator:1.0.0
androidx.lifecycle:lifecycle-common:2.3.1
androidx.lifecycle:lifecycle-runtime:2.3.1
androidx.versionedparcelable:versionedparcelable:1.1.1
com.google.guava:listenablefuture:1.0
org.jetbrains.kotlin:kotlin-stdlib:2.2.10
org.jetbrains:annotations:13.0
```

### Additional JVM test modules

JUnit and its Hamcrest dependency run both suites. The existing JSON fixture library is restricted to the online JVM suite. On Android the platform supplies JSON and instrumentation.

```text
junit:junit:4.13.2
org.hamcrest:hamcrest-core:1.3
org.json:json:20240303
```

### Other resolved tool and test configurations

The remaining entries cover lint, Kotlin compilation, build tools, platform constraints and Android test infrastructure. Android tooling includes analytics-related packages on its build classpath. They are absent from the application runtime graphs above.

<details>
<summary>Show the additional resolved modules and versions</summary>

```text
com.android.tools.analytics-library:protos:32.5.3
com.android.tools.analytics-library:shared:32.5.3
com.android.tools.analytics-library:tracker:32.5.3
com.android.tools.androidtest:android-test-engine-result-listener:1.0.8
com.android.tools.androidtest:android-test-engine:1.0.8
com.android.tools.androidtest:test-result-event-proto:1.0.8
com.android.tools.androidtest:test-result-proto:1.0.8
com.android.tools.build:aapt2-proto:9.5.3-16666295
com.android.tools.build:builder-model:9.5.3
com.android.tools.build:manifest-merger:32.5.3
com.android.tools.external.com-intellij:intellij-core:32.5.3
com.android.tools.external.com-intellij:kotlin-compiler:32.5.3
com.android.tools.external.org-jetbrains:uast:32.5.3
com.android.tools.layoutlib:layoutlib-api:32.5.3
com.android.tools.lint:lint-api:32.5.3
com.android.tools.lint:lint-checks:32.5.3
com.android.tools.lint:lint-gradle:32.5.3
com.android.tools.lint:lint-model:32.5.3
com.android.tools.lint:lint-typedef-remover:32.5.3
com.android.tools.lint:lint:32.5.3
com.android.tools.utp:gradle-work-action:32.5.3
com.android.tools:annotations:32.5.3
com.android.tools:common:32.5.3
com.android.tools:dvlib:32.5.3
com.android.tools:play-sdk-proto:32.5.3
com.android.tools:repository:32.5.3
com.android.tools:sdk-common:32.5.3
com.android.tools:sdklib:32.5.3
com.google.code.findbugs:jsr305:3.0.2
com.google.code.gson:gson:2.11.0
com.google.errorprone:error_prone_annotations:2.36.0
com.google.guava:failureaccess:1.0.2
com.google.guava:guava:33.4.0-jre
com.google.guava:listenablefuture:9999.0-empty-to-avoid-conflict-with-guava
com.google.j2objc:j2objc-annotations:3.0.0
com.google.jimfs:jimfs:1.1
com.google.protobuf:protobuf-java:3.25.5
com.sun.istack:istack-commons-runtime:3.0.8
com.sun.xml.fastinfoset:FastInfoset:1.2.16
commons-codec:commons-codec:1.17.1
commons-io:commons-io:2.16.1
commons-logging:commons-logging:1.2
jakarta.activation:jakarta.activation-api:1.2.1
jakarta.xml.bind:jakarta.xml.bind-api:2.3.2
javax.inject:javax.inject:1
net.java.dev.jna:jna-platform:5.6.0
net.java.dev.jna:jna:5.6.0
net.sf.kxml:kxml2:2.3.0
org.apache.commons:commons-compress:1.27.1
org.apache.commons:commons-lang3:3.16.0
org.apache.groovy:groovy-bom:4.0.29
org.apache.groovy:groovy:4.0.29
org.apache.httpcomponents:httpclient:4.5.6
org.apache.httpcomponents:httpcore:4.4.16
org.apache.httpcomponents:httpmime:4.5.6
org.bouncycastle:bcpkix-jdk18on:1.80.2
org.bouncycastle:bcprov-jdk18on:1.80.2
org.bouncycastle:bcutil-jdk18on:1.80.2
org.checkerframework:checker-qual:3.43.0
org.glassfish.jaxb:jaxb-runtime:2.3.2
org.glassfish.jaxb:txw2:2.3.2
org.jetbrains.kotlin:kotlin-build-tools-api:2.2.10
org.jetbrains.kotlin:kotlin-build-tools-impl:2.2.10
org.jetbrains.kotlin:kotlin-compiler-embeddable:2.2.10
org.jetbrains.kotlin:kotlin-compiler-runner:2.2.10
org.jetbrains.kotlin:kotlin-daemon-client:2.2.10
org.jetbrains.kotlin:kotlin-daemon-embeddable:2.2.10
org.jetbrains.kotlin:kotlin-reflect:1.6.10
org.jetbrains.kotlin:kotlin-reflect:2.2.10
org.jetbrains.kotlin:kotlin-script-runtime:2.2.10
org.jetbrains.kotlin:kotlin-scripting-common:2.2.10
org.jetbrains.kotlin:kotlin-scripting-compiler-embeddable:2.2.10
org.jetbrains.kotlin:kotlin-scripting-compiler-impl-embeddable:2.2.10
org.jetbrains.kotlin:kotlin-scripting-jvm:2.2.10
org.jetbrains.kotlin:kotlin-stdlib-jdk7:2.2.10
org.jetbrains.kotlin:kotlin-stdlib-jdk8:2.2.10
org.jetbrains.kotlinx:kotlinx-coroutines-bom:1.9.0
org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.8.0
org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.9.0
org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0
org.jetbrains:annotations:23.0.0
org.junit.platform:junit-platform-commons:1.13.3
org.junit.platform:junit-platform-engine:1.13.3
org.junit.platform:junit-platform-launcher:1.13.3
org.junit:junit-bom:5.13.3
org.jvnet.staxex:stax-ex:1.8.1
org.opentest4j:opentest4j:1.3.0
org.ow2.asm:asm-analysis:9.9
org.ow2.asm:asm-commons:9.9
org.ow2.asm:asm-tree:9.9
org.ow2.asm:asm:9.9
```

</details>
