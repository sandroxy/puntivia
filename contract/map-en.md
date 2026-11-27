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

Omitting the initial camera preserves the provider viewport. Centering an explicit point moves the camera once. Subsequent device positions update independently of camera gestures. The caller supplies any reference radius, target or zoom. Radius, distance to the selected point and estimated horizontal accuracy are separate readings in metres. Readiness comes from the active SDK view. The requested indoor positioning mode, measured device floor and displayed basemap floor have independent sources.

An object ID belongs to one view. Reusing the ID replaces that drawing. Clearing named objects preserves the device and reference layers. Built-in drawings cover markers, lines, polygons, circles, arcs and text. Native provider objects and renderers accept additional styling, model resources and overlays. A basemap tap carries the supplied place name, optional ID and coordinate. Attached location POIs, tapped places, reverse-geocoded places and keyword candidates retain their own provenance.

Clustering groups points in a world-anchored grid at the selected zoom and cell size in logical pixels. Groups retain member IDs, a center and a stable cell ID. Coordinate systems are grouped independently. A group may straddle the date line. Panning preserves membership at the same zoom. The provider schedules frame callbacks. Closing the view releases its renderers, animations and listeners.

Build one immutable `PointClusters.Index` on a worker thread for a fixed dataset. Each zoom can regroup it independently. Rebuild after coordinates or membership change. Dispatch the resulting map updates to the main thread.

On iOS the traffic incident layer has its own switch. `BasemapPlace.trafficEventCode` carries the nonzero incident code from that tap. Android circle, arc, text, prism and ground-overlay taps report the named object ID when the provider accepts the tap. Pass a host-owned bitmap descriptor for the Android loading grid, or null to restore the provider grid.

Call `lookupAddress` on a map to obtain a structured `PlaceAddress` and nearby places. `reverseGeocode` returns the formatted address from the same lookup path. Closing the request cancels its callback. Map disposal releases the lookup service. Places attached to a fix, reverse lookup, basemap taps and keyword search retain their respective sources.

## Search and offline basemaps

Each request owns a native search client, callback and positive timeout in milliseconds. Closing the request cancels it independently. Closing the service or withdrawing consent closes all its requests. A service response can report ambiguous input, no results, network failure or missing service access. Typed native options and results preserve provider-specific fields. A route result retains alternatives, distance, duration, steps and geometry. Preview draws a chosen alternative. Guidance has its own lifecycle.

On Android, a single place UID and a batch both deliver `PoiDetailSearchResult`. The iOS `search.areaOfInterest(at:)` entry point accepts tagged coordinates and encodes the required BD-09LL longitude,latitude pairs. Hosts submitting a raw `BMKAOISearchOption` provide this format themselves. Use the provider's encrypted-boundary rendering for its returned geometry. [Baidu iOS AOI search](https://lbsyun.baidu.com/docs/ios?title=iossdk/guide/search/aoi)

`OfflineMaps.cities / installed` read the service catalog and installed package state. Download, update, pause and removal require an explicit city ID. The immediate return describes acceptance of the command. Read subsequent events and package status to determine progress and completion. Closing the listener preserves downloaded packages. The location module separately owns offline position requests.

The Android 9.0.0 heatmap uses a legacy Android Support collection. AndroidX consumers need `android.useAndroidX=true` and `android.enableJetifier=true`. The map module supplies the collection dependency required by the translated bytecode. The iOS preparation script restores the utility framework from the pinned maps archive.

[Android map guide](https://lbsyun.baidu.com/docs/android?title=androidsdk/index) · [iOS map guide](https://lbsyun.baidu.com/docs/ios?title=iossdk/index)
