# Native location services

Android links the full Baidu 9.7.0 location artifact. iOS uses BMKLocationKit 2.1.4 in the standard distribution. The table follows 17 Android and nine iOS guide entries. Several features read distinct data from one callback. Missing optional values remain absent. [Android location guide](https://lbsyun.baidu.com/docs/android?title=android-locsdk/index) · [iOS location guide](https://lbsyun.baidu.com/docs/ios?title=ios-locsdk/index)

| Guide | Capability | Native entry or prerequisite | Behavior |
|---|---|---|---|
| Android 01 | Coordinates | `watch / locate` | Read coordinates, accuracy, source and the two clocks separately. Type 160 can carry a valid fix. |
| Android 02–04 | Address, description, nearby POIs | `LocationDetails.supplement()` | Read address codes and street components, POI identity, tags and vendor rank. Empty supplements preserve the fix. |
| Android 05 | Indoor positioning | `Option.INDOOR / indoorState()` | The full artifact includes the engine. Check building coverage, the mode request and the measured floor separately. |
| Android 06 | BeiDou-only positioning | `专用包 / specialized component` | Requires the specialized location component and advanced vendor entitlement. Unavailable in the distributed build. |
| Android 07 | Vehicle dead reckoning | `导航专版 / specialized navigation SDK` | Requires the advanced entitlement, special location and matching navigation SDKs and a suitable drive. |
| Android 08 | Geofences | `openGeofences / GeofenceMonitor` | Circle, polygon, city keyword, nearby POI and district. Query and remove returned IDs and observe raw statuses and errors. |
| Android 09 | Provider spoofing observations | `supplement().providerFields` | Read the provider GNSS risk classification when present. The host owns any response. |
| Android 10 | Scene presets | `Option.PURPOSE` | Presets precede individual overrides. The request snapshot distinguishes supplied arguments and getter values. |
| Android 11 | Proximity reminder | `operations.remind` | A separate handle owns the target, radius and reported distance. Close it to unregister. |
| Android 12 | Regional coverage | `providerFields[regionCode] / operations.covers` | The region reported for a fix and a coverage query for an input coordinate have independent provenance. |
| Android 13 | Mobile hotspot | `observeHotspot / requestHotspot` | Read the network classification and receipt time. Position source belongs to the fix. |
| Android 14 | WebView geolocation | `operations.bindAssistant` | A cancellable binding to a trusted WebView. The host controls origin permissions and navigation. |
| Android 15 | Wi-Fi system settings | `LocationOperations.wifiSettings()` | Returns a settings intent. The host decides when to open it and refreshes access on return. |
| Android 16 | Offline positioning | `operations.requestOffline / readLastPosition` | An immediate request code precedes any offline callback. A stored position retains its original sample time separately from read time. |
| Android 17 | SDK runtime version | `operations.sdkVersion()` | Reads getVersion() on the active client. The resolved 9.7.0 full AAR returns 9.6.9.1 from this getter. |
| iOS 01–02 | One-shot and continuous positioning | `locate / watch / details.supplement` | Structured address, POI region and places belong to this BMKLocation. Extras, system source, network and floor are reported only when available. |
| iOS 03 | Background positioning | `operations.startBackground()` | Requires an active watch, host location background mode and appropriate authorization. On iOS 17 and later an explicit Core Location background activity session accompanies the watch. Closing releases the session and restores the previous manager setting. |
| iOS 04 | Indoor positioning | `indoorAvailability / indoorRequested` | Check the standard or indoor device package, Bluetooth permission, coverage and the floor in the fix. |
| iOS 05 | Geofences | `openGeofences / GeofenceMonitor` | Submit circles or polygons after the ready event. Query and remove vendor IDs. Additional authorization is reported to the host. |
| iOS 06 | Mobile hotspot | `operations.observeNetwork / singleNetwork` | Reads the BMK network enumeration. Detailed Wi-Fi information depends on host entitlement and system access. |
| iOS 07 | Regional coverage | `operations.covers` | Checks the given coordinate against provider coverage in mainland China, Hong Kong and Macao. |
| iOS 08 | Coordinate conversion | `operations.convert / project / unproject` | BD-09LL is the degree output. Mercator uses a separate metre-based value. Unsupported directions return an error. |
| iOS 09 | Provider spoofing observations | `supplement.providerFields[mockProbability]` | Preserves the BMK probability enumeration independently of accuracy authorization. |

## Lifecycle and coordinates

Call the native services on the main thread after the host has obtained consent and the required system permissions. Android background delivery, hotspot, last position, explicit offline requests and the H5 assistant use the active client. The host enables background delivery from the foreground, supplies a notification, declares the applicable foreground-service permissions and sets the vendor service type to `location`. On iOS the host supplies its registered temporary-accuracy purpose key and calls `requestTemporaryPrecision(purposeKey:)` to read the resulting system authorization. Keep the owning watch alive through background delivery. Closing a watch, withdrawing consent or dismissing the Inspector releases the resources owned by that session.

A geofence monitor has an independent lifecycle. Registration returns a request ID. Each successful native registration provides a fence ID, including multiple results for one POI query. Events carry receipt time. The default activation policy follows the SDK's enter behavior. Android supports stay duration and trigger counts. iOS defines its own stay condition. Background region delivery depends on the host's background execution and authorization. [Android geofences](https://lbsyun.baidu.com/docs/android?title=android-locsdk/guide/addition-func/loc-geofence) · [iOS geofences](https://lbsyun.baidu.com/docs/ios?title=ios-locsdk/guide/addition-func/geofence)

Convert coordinates explicitly and retain both coordinate systems. Android supports WGS‑84 to GCJ‑02, GCJ‑02 to and from BD‑09LL, and metre-based Baidu Mercator projection. iOS has BD‑09LL and Baidu Mercator outputs. Identity conversions preserve the input. The map still verifies the selected public coordinate system. A fresh fix may have a large horizontal accuracy radius. Last-position reads and separate reverse geocoding leave the active position stream intact.
