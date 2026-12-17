# Native maps

Android uses the Baidu 9.0.0 map, search and utility components. The standard iOS distribution uses the 8.0.0.1 map, search and utility components. All map services use the process coordinate system and require the host's prior consent and platform key. Displaying a map, searching and managing offline basemaps can each run without a device location subscription.

| Capability | Android | iOS |
| --- | --- | --- |
| Loaded view, blank taps, basemap places and objects | `PuntiviaMap.Listener` | `onReady / onPlace / onObject / onTap` |
| Named drawings | `map.objects` | `putObject / removeObject / objectIdentifiers` |
| Gestures, traffic, buildings, indoor map floors | `map.layers` | `setLayer / layerEnabled / indoorFloor / switchFloor` |
| Advanced provider rendering | `map.rendering / objects.putProviderObject` | `setHeatmap / putProviderOverlay / setDrawFrame` |
| Point clustering | `PointClusters.Index / group` | `PointClusters.Index / group` |
| Places, areas, addresses, routes and share URLs | `PuntiviaSearch.submit(MapQueries.…)` | `PuntiviaSearch.submit(MapQueries.…)` |
| Offline basemap catalog and local packages | `OfflineMaps` | `OfflineMaps` |
| Distance, area, containment, nearest point, favorites and external map handoff | `MapUtilities` | `MapUtilities` |

## Surfaces and layers

Android construction accepts `BaiduMapOptions` and `SurfaceKind.STANDARD / TEXTURE`, each with its native view lifecycle. The initial center and zoom overload also accepts a surface kind and defaults to `STANDARD`. `configureAccessKey` sets a process map key only before the first map or search initialization and never records it in diagnostics. Both platforms support a blank basemap, background color, loading image, urban heat, native traffic colors, the provider location layer and custom particle options. The provider location layer is independent of `setDevicePoint`; its data must follow the process coordinate convention.

On Android, `setDeviceMarkerView` directs the device dot and heading arrow to a dedicated `ImageView`. Use `ScaleType.CENTER` with at least 66 dp on each side to fit the arrow. The host centres the view on `screenPosition` as the fix, camera or layout changes and controls visibility. The map supplies the image and rotation and keeps the accuracy circle in geographic space. Pass `null` to restore the native map marker. Clearing the fix empties the image but keeps the binding for the next fix. Closing the map releases the binding.

`fit` can frame coordinates directly within four edge insets, without reading the camera immediately after a separate fit. iOS `edgePadding` uses UIKit points; the Android `Rect` overload uses native pixels, while the original uniform-padding overload still uses dp. Insets apply to that fit and do not change persistent viewport settings.

Android `layers` exposes logo, compass, zoom/scale positions, native `UiSettings` and POI category switches. iOS provides `setLogoPosition / setCompass / setScale / setGesture / setPoiCategory`. Omitted settings remain unchanged. TextureMapView has no scale visibility getter, so `layers.value(SCALE)` returns null rather than reporting a submitted value as readback. Android positions and viewport insets use native pixels; iOS uses UIKit points. Camera status retains target, zoom, rotation and tilt, with four-edge padding, zoom limits, geographic limits and screen-to-coordinate projection.

Both platforms call actual SDK batch methods: Android `objects.putProviderObjects / removeAll`, and iOS `putProviderAnnotations / putProviderOverlays / removeObjects`. Replacement affects only supplied IDs; unknown removal IDs leave other objects intact. iOS rejects registering one native object under multiple IDs. Its traditional annotation factory accepts pin/drop views, image frame animation views and custom callouts. Use single-object `putProviderOverlay` when explicit overlay order is required.

Android native batch insertion is not transactional. An incomplete returned list is removed while existing named objects remain. If the SDK throws during insertion, it provides no handles for partial rollback. Puntivia closes that map and raises `mapClosedAfterBatchFailure` with the native cause; the host can recreate the surface. Identifier/null-argument validation happens before insertion and leaves the map open.

Android `MapEvents.Listener` retains double-tap coordinates, touch events, camera phases/reasons, render completion, indoor building transitions, dragged markers, multipoint layers and items, RichView children, building animation, heat frames and native location-layer events. Object events carry both named IDs and native objects; IDs can be null for unowned objects. `snapshot` delivers the native Bitmap; closing its handle suppresses delivery. `rendering.bounds` queries overlay bounds before insertion. Draw callbacks can read current-frame matrices and OpenGL positions.

iOS `setEventDelegate` weakly forwards native map events alongside existing Puntivia callbacks. The host retains the delegate. Object factories create annotation and overlay views. Double taps, indoor transitions, camera phases, rendering, selection/deselection, callouts, dragging and force touch follow SDK conditions and callback threads. `setGestureDelegate` provides the separate gesture delegate. Closing the map releases event and rendering entry points.

iOS `cloudStyle` accepts a cloud style ID and local fallback path, and reports native preload/success/failure paths and errors. Its return value is the SDK's submission result. The SDK applies its online/cache/local fallback policy and exposes no download cancellation. Android preserves native `CustomMapStyleCallBack` handling return values. Both suppress style notifications after the map closes.

Omitting the initial camera preserves the provider viewport. Both platforms accept optional `initialCenter` and `initialZoom` before view attachment. The typed Android overload builds native camera status after the map engine adopts the process coordinate system. Callers supplying SDK `BaiduMapOptions` directly remain responsible for the SDK coordinate convention used while constructing those options. Initial coordinates must match the runtime coordinate system and coverage; zoom must be valid for the platform. `positionControls` / `positionControlsAbove` adjusts placement and insets without changing scale visibility. Centering an explicit point moves the camera once. Subsequent device positions update independently of camera gestures. The caller supplies any reference radius, target or zoom. Radius, distance to the selected point and estimated horizontal accuracy are separate readings in metres. Readiness comes from the active SDK view. The requested indoor positioning mode, measured device floor and displayed basemap floor have independent sources.

An object ID belongs to one view. Reusing the ID replaces that drawing. Clearing named objects preserves the device and reference layers. Built-in drawings cover markers, lines, polygons, circles, arcs and text. Native provider objects and renderers accept additional styling, model resources and overlays. A basemap tap carries the supplied place name, optional ID and coordinate. Attached location POIs, tapped places, reverse-geocoded places and keyword candidates retain their own provenance.

Clustering groups points in a world-anchored grid at the selected zoom and cell size in logical pixels. Groups retain member IDs, a center and a stable cell ID. Coordinate systems are grouped independently. A group may straddle the date line. Panning preserves membership at the same zoom. The provider schedules frame callbacks. Closing the view releases its renderers, animations and listeners.

Build one immutable `PointClusters.Index` on a worker thread for a fixed dataset. Each zoom can regroup it independently. Rebuild after coordinates or membership change. Dispatch the resulting map updates to the main thread.

On iOS the traffic incident layer has its own switch. `BasemapPlace.trafficEventCode` carries the nonzero incident code from that tap. Android circle, arc, text, prism and ground-overlay taps report the named object ID when the provider accepts the tap. Pass a host-owned bitmap descriptor for the Android loading grid, or null to restore the provider grid.

Call `lookupAddress` on a map to obtain a structured `PlaceAddress` and nearby places. `reverseGeocode` returns the formatted address from the same lookup path. Closing the request cancels its callback. Map disposal releases the lookup service. Places attached to a fix, reverse lookup, basemap taps and keyword search retain their respective sources.

## Search and offline basemaps

`OfflineMaps.hotCities` reads popular cities; `cityState` queries one city's local state and returns no value when absent. Spatial utilities include circle containment and, on Android, rectangle area from two opposite corners. iOS `MapUtilities.convert` uses the map utility SDK for GCJ‑02 ↔ BD‑09LL and WGS‑84 → BD‑09LL; it does not change the location SDK's conversion restrictions. `clearFavorites` explicitly clears persistent provider favorites.

External `MapUtilities` operations hand off to the Baidu Maps application without starting embedded navigation. Both platforms expose panorama handoff. Android has no panorama result callback; iOS reports its asynchronous native status. iOS also exposes electric-car/truck routes and electric-car/truck/motorcycle/AR-walking guidance. Android Web fallback switches are process-wide; omitted switches stay unchanged. Direct Web guidance is separate. Android shares the vendor handoff connection using the application Context and calls native `finish` when its last user releases `finishHandoffs / close`. Cancelling an iOS panorama subscription only suppresses the reply and cannot recall an issued launch. The host supplies native coordinate parameters, return schemes and platform app-query declarations.

Each request owns a native search client, callback and positive timeout in milliseconds. Closing the request cancels it independently. Closing the service or withdrawing consent closes all its requests. A service response can report ambiguous input, no results, network failure or missing service access. Typed native options and results preserve provider-specific fields. A route result retains alternatives, distance, duration, steps and geometry. Preview draws a chosen alternative. Guidance has its own lifecycle.

`PuntiviaSearch.routeCoordinatesOf(step)` on Android and `routeCoordinates(of:)` on iOS read geometry from steps returned by `MapQueries`. Points carry the active map coordinate system; native SDK results remain unchanged. Missing geometry returns an empty array. The iOS `BMKDrivingRouteSearch` API projects its GCJ-02 path with an extra coordinate shift during decoding. This reader recovers the path coordinates without changing the already correct endpoint nodes. Inspector uses the reader for the entire route instead of compensating only its markers.

On Android, a single place UID and a batch both deliver `PoiDetailSearchResult`. The iOS `search.areaOfInterest(at:)` entry point accepts tagged coordinates and encodes the required BD-09LL longitude,latitude pairs. Hosts submitting a raw `BMKAOISearchOption` provide this format themselves. Use the provider's encrypted-boundary rendering for its returned geometry. [Baidu iOS AOI search](https://lbsyun.baidu.com/docs/ios?title=iossdk/guide/search/aoi)

`OfflineMaps.cities / installed` read the service catalog and installed package state. Download, update, pause and removal require an explicit city ID. The immediate return describes acceptance of the command. Read subsequent events and package status to determine progress and completion. Closing the listener preserves downloaded packages. The location module separately owns offline position requests.

The Android 9.0.0 heatmap uses a legacy Android Support collection. AndroidX consumers need `android.useAndroidX=true` and `android.enableJetifier=true`. The map module supplies the collection dependency required by the translated bytecode. The iOS preparation script restores the utility framework from the pinned maps archive.

[Android map guide](https://lbsyun.baidu.com/docs/android?title=androidsdk/index) · [iOS map guide](https://lbsyun.baidu.com/docs/ios?title=iossdk/index)
