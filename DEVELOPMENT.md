# Native development

## Android

Use JDK 17 or a compatible Android Studio runtime, Android SDK 36 and the checked-in Gradle wrapper. The modules use the full Baidu Location SDK 9.7.0 and the Baidu Map, Search and Utility SDKs 9.0.0 from Maven Central.

For heatmap rendering on AndroidX, enable Jetifier in the consumer with `android.enableJetifier=true`. Baidu Map 9.0.0 references the legacy Support sparse collection at runtime. The map module supplies AndroidX Collection transitively.

The location module supplies OkHttp for Baidu's network location service. A standalone host must receive it transitively even when the host has no HTTP client of its own. [Baidu Location SDK release notes](https://lbs.baidu.com/docs/android?title=android-locsdk%2Ftheupdatelog)

```sh
native/android/gradlew -p native/android testDebugUnitTest assembleDebug lintDebug
```

The host supplies `com.baidu.lbsapi.API_KEY` in its application manifest. Store AKs in the consumer's private build configuration. Foreground coarse and fine location permissions and the non-exported Baidu service are contributed by the library manifest. The host issues the runtime permission prompt. Android 12 and later can grant approximate access even when precise access was requested.

The location service runs in the app-private `:puntivia_location` process. The manifest declares `ACCESS_WIFI_STATE` and `CHANGE_WIFI_STATE` for the Baidu network location provider to read Wi-Fi state and request scans. Both are install-time permissions. The host still grants SDK privacy consent and obtains foreground location permission before starting a location request. [Baidu Android SDK setup](https://lbsyun.baidu.com/docs/android?title=android-locsdk%2Fguide%2Fcreate-project%2Fandroid-studio)

Preserve the Baidu location shared object in the **application** Gradle configuration. The vendor ships a preprocessed library. Stripping it again removed its dynamic section header from the APK in the API 36 consumer check.

```groovy
android {
    packaging.jniLibs.keepDebugSymbols += ["**/liblocSDK8b.so", "**/libindoor.so"]
}
```

```java
PuntiviaLocation runtime = PuntiviaLocation.configure(context, CoordinateSystem.GCJ02);
// Call from the host's confirmed consent flow.
runtime.setConsent(true);
// After foreground permission is available, retain the handle until cancellation.
Subscription handle = runtime.locate(15000, listener);
```

The map wrapper exposes a native view. Forward `onResume` and `onPause`, and call `close` when removing the view. Point placement uses `setPoint(point, center)`.

## iOS

Use Xcode with a Swift 5.9 or later toolchain. Restore the pinned official XCFramework archives before opening the package in Xcode. The script verifies SHA-256 and prepares the frameworks in a local ignored directory. It can reuse previously downloaded archives.

```sh
python3 scripts/prepare-ios-sdk.py
xcodebuild -scheme PuntiviaMap -destination 'generic/platform=iOS' CODE_SIGNING_ALLOWED=NO build
xcodebuild -scheme Puntivia-Package -destination 'platform=iOS Simulator,id=<simulator-udid>' test
```

Add the local package to the host. Link `PuntiviaLocation` and, for maps, `PuntiviaMap`. Set `PuntiviaBaiduAK` and a localized `NSLocationWhenInUseUsageDescription` in the host's Info.plist. Add `-ObjC` to the app linker flags. An app using the map copies `BaiduMapAPI_Map.framework/mapapi.bundle` from the target XCFramework slice into the main application bundle. The device and simulator contain different Metal libraries. The development host prepares a project per selected SDK.

```swift
let runtime = try PuntiviaLocation.configure(.gcj02)
// Call after the host obtains privacy consent and foreground authorization.
runtime.setConsent(true)
let handle = try runtime.watch(firstFixTimeoutMs: 15_000) { result in
    // Handle the fix or inspect the operation, error code and native status.
}
```

Forward the view's visibility through `appear()` and `disappear()`, then call `close()` when discarding it. Permission prompts use the host's Core Location manager. A map-only screen can render an explicit point without starting device location updates.

## Optional walking and cycling navigation

Use the [session contract](contract/navigation-en.md) before starting an engine. Keep the normal map build for applications that only need route queries and previews. Never mix both map distributions in one process. These are source integrations.

On Android add `puntivia-navigation` to the app. It uses `BaiduMapSDK_Map-BWNavi:9.0.2` with the regular search and utility libraries. If another dependency such as the Inspector also brings in the ordinary map, exclude that map from the application and its tests. Keep the scope local to the navigation application.

```groovy
configurations.configureEach {
    exclude group: "com.baidu.lbsyun", module: "BaiduMapSDK_Map"
}
dependencies {
    implementation project(":puntivia-navigation")
}
```

On iOS run `python3 scripts/prepare-ios-sdk.py --navigation`. Resolve all Puntivia products from `.build/navigation-package` and add `PuntiviaNavigation`. For indoor positioning as well, add `--indoor`, use `.build/indoor-navigation-package` and target iOS 15.5 or later. Both packages use Baidu's arm64 device distribution. Use the repository root package on simulators.

The script verifies the Baidu 8.0.0 framework archive, selects its device slices and compiles the navigation library's LLVM bitcode members with the active Xcode toolchain. Changing compilers regenerates the derived archive. Add a host motion usage description and copy both resources below from the selected package's `native/ios/Vendor` directory into the application bundle.

- `BaiduMapAPI_Map.xcframework/ios-arm64/BaiduMapAPI_Map.framework/mapapi.bundle`
- `BaiduMapAPI_WalkNavi.xcframework/ios-arm64/BaiduMapAPI_WalkNavi.framework/navigation.bundle`

Build for a generic iOS device without signing to check linkage. Validate credentials, native UI, consent withdrawal and guidance separately on authorized hardware. Do not use field checks when service cost is unknown.

## Presenting the inspector

Follow the [Inspector setup](README-EN.md) for the local Fluvetro checkout. SwiftPM resolves the sibling package when opening the package graph, including the optional iOS variants. Only the Inspector links it. Keep machine-specific paths and Gradle composite coordinates out of published artifacts.

Verify Android dependency substitution in both the Inspector's `debugRuntimeClasspath` and the standalone application's `debugRuntimeClasspath`. Both must resolve Fluvetro to the included project. A build with an empty `puntiviaFluvetroAndroid` tests the independent opaque implementation. For iOS, check the resolved local package in the host build as well as the package tests.

The activity owns one Fluvetro session across appearance changes. The view hierarchy owns each material. Keep the map backdrop separate from the controls sampling it. On iOS, route native selection events to the existing navigation stacks and keep map buttons as the sole accessibility targets above passive materials. Use the `preview` release policy for the bottom navigation bar and `inside` for single-row selectors within a page. The host updates the page or form only when a selection is committed.

On Android, add `io.github.sandroxy:puntivia-inspector` through the same local Gradle substitution as the map product. Declare a non-exported activity that subclasses `PuntiviaInspectorActivity`. Implement `provideRuntime()` with the application's already configured runtime. The host can open that activity with an explicit intent from its settings screen or another native action.

```java
startActivity(new Intent(this, LocationToolsActivity.class));
```

On iOS, link `PuntiviaInspector` and present its controller from the host. Supply `InspectorDisplayEnvironment(language:appearance:accent:)` to `PuntiviaInspectorController` when the host manages display preferences. Each closure reads the effective host value. Absent values use the system language and appearance and the Inspector’s terracotta accent. The Android equivalents on `PuntiviaInspectorActivity` are `inspectorLanguage()`, `inspectorDarkAppearance()` and `inspectorAccentColor()`. Embedded overrides belong to one presentation.

```swift
import PuntiviaInspector

let inspector = PuntiviaInspectorController(runtime: runtime)
present(inspector, animated: true)
```

These entries open the Tools tab and observe the existing session. Explicit tests own their subscriptions. To offer a permission action inside an embedded inspector, connect the existing host authorization flow. Standalone map hosts supply an explicit policy and persist their consent decision and next-launch coordinate preference. The Android activity and iOS acceptance factory in the integration repository demonstrate that setup.

## Verification

The [integration repository](https://github.com/sandroxy/integrated-plugins) provides the source-development hosts and the device scenarios. Build with an empty local key to check preflight failures. Use a platform-matched test key and signed device build to measure authentication, first-fix latency, map tiles, coordinate alignment, permission changes and foreground transitions. Retain the first failed attempt when comparing a manual retry.

A simulator tests subscription ownership, deadlines, missing credentials and locally available coverage checks. A device run adds actual satellite/network fixes, authentication and renderer behavior. Navigation, geofencing, track matching, clustering and framework adapters have separate capability boundaries in the [architecture](doc/architecture.md).

### Inspector visual parity

For each new or changed control, identify its role on each affected screen. Specify which properties stay fixed and which express a state change. When a shared component changes, review its other uses as well. A change in the importance of an action may change its colors. Preserve its shape, touch area, icon size and alignment unless the interaction explicitly calls for a geometry change.

Compare Android and iOS in the same scene with equivalent data. Include data that changes the presentation even when the operation stays available, such as a track with movement and one with identical coordinates. Exercise both appearances and the applicable states, including initial display, press, selection, disabled, cancellation and return. Check what the user sees during the transition and after release. Verify that the icon, label, feedback and selected state all describe the actual behavior.

Check both rendered controls side by side, including corner shape, spacing, fill, contrast, glyph weight, shadows and clipping. Inspect the touch area separately. Use automated checks for stable properties and reproduce any discovered drift with a regression case. Component reuse or a passing interaction test alone cannot establish visual parity.

Record the scenarios and results per platform. Explain intentional differences in terms of platform capabilities, conventions or the task. Fix unexplained differences before marking the affected states as verified. Report missing samples, device gaps and pending checks explicitly. The integration repository maintains the [device scenarios](https://github.com/sandroxy/integrated-plugins/blob/master/verification/puntivia/README.md).

## Configure a provider

```java
BaiduLocationSettings profile = BaiduLocationSettings.initial()
        .with(BaiduLocationSettings.Option.SCAN_MS, "3000");
runtime.setSettings(false, profile);
Subscription watch = runtime.watch(15000, listener);
ProviderConfiguration serving = watch.configuration();
```

```swift
runtime.watchSettings = try .initial.with(.distanceFilter, "10")
let watch = try runtime.watch(firstFixTimeoutMs: 15000, listener: listener)
// Read watch.configuration after authentication and the provider start.
```

Apply changes before a new provider session. Call `vendorDefaults()` on Android or use `.vendorDefaults` on iOS to start from the linked SDK defaults. The process-wide coordinate settings still apply. Inspector and native request handles expose readback from the serving client. The parameter catalogue lists supported values, units and prerequisites. [Provider settings](contract/provider-settings.md)

Use `openProviderSession` when a new request must use an independent native manager even while a watch is active. Supply its output coordinate type, single/continuous mode, settings and a positive first-outcome timeout in milliseconds. Retain and explicitly close the returned session. It delivers native outcomes, including native errors, without changing the shared stream's current point. BD09MC results use metres and must not be passed to geographic map APIs. The [native location contract](contract/location-services-en.md) describes per-platform payloads and lifetimes.

Android maps accept `BaiduMapOptions` and `PuntiviaMap.SurfaceKind` at construction. Forward the host's `onResume / onPause` and close each surface. iOS retains the native view lifecycle through `appear / disappear / close`. Native object factories and SDK delegates are described in the [map contract](contract/map-en.md). Configure and mutate maps on the main thread; draw callbacks and their frame matrices stay on the SDK's rendering thread.

For indoor positioning on an iOS device, run `python3 scripts/prepare-ios-sdk.py --indoor` and select the local package in `.build/indoor-package` in place of the standard package. The indoor package requires iOS 15.5 or newer. Provide the Bluetooth and motion usage descriptions and acquire Bluetooth authorization in the host. The package bundles the matching indoor device slice and ZipArchive sources from checksummed publisher archives. The standard package and the arm64 simulator continue to use their original SDK inputs.
