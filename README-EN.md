# Puntivia

Puntivia provides foreground location and map coordinates for mobile applications using the Baidu Maps Platform. An application selects one coordinate system for location fixes, map placement and map taps. The default is `gcj02`. Applications can also select `bd09ll`.

[简体中文](README.md)

| Module | Android | iOS |
| --- | --- | --- |
| Single fixes, continuous updates, cancellation, first-fix deadlines and diagnostics | `puntivia-location` | `PuntiviaLocation` |
| Map view, device layer, reference pins and tap coordinates | `puntivia-map` | `PuntiviaMap` |
| Optional map home and location inspector | `puntivia-inspector` | `PuntiviaInspector` |

Local source integration supports Android 7.0 (API 24) or later and iOS 15 or later. The map module uses the location module’s session and coordinate contract. Location-only consumers can link the location module on its own.

## Location settings

Single and continuous requests have independent initial profiles. Android selects high accuracy and accuracy-first acquisition, and enables per-second valid GNSS reports on a watch. Scan interval and Wi-Fi cache duration inherit the linked SDK. iOS watches have no initial displacement threshold. Hosts can explicitly choose a distance and accuracy target. Hosts can change either profile. Inspector can restore the initial profile, choose the linked SDK defaults and read the serving client's effective options. Android includes the indoor engine. iOS hosts can select a separate indoor package. [Provider settings](contract/provider-settings-en.md) · [Native integration](DEVELOPMENT.md)

`openProviderSession` provides a separate native client, settings and lifetime for independent acquisition or raw provider output alongside the shared stream. Maps expose native batches, traditional annotation factories, native events, camera/control configuration and Android Texture surfaces. See [location services](contract/location-services-en.md) and [map contracts](contract/map-en.md) for platform differences, units and closure behavior.

Location supplements, geofences, coordinate conversion and background delivery have dedicated native APIs. [Location service guide](contract/location-services-en.md)

## Map home and inspector

Hosts can open the inspector from settings, a diagnostics panel or any native entry point. On Android, subclass `PuntiviaInspectorActivity` and return the host's runtime from `provideRuntime()`. On iOS, present `PuntiviaInspectorController(runtime: runtime)`. The default entry is Tools; History contains recent requests and diagnostics. Opening it creates no location subscription and requests no permissions. An embedded host can enable explicit test requests by overriding `allowsConfigurationTests()` on Android or passing `allowsConfigurationTests: true` on iOS. The inspector retains its draft while another owner uses the shared provider.

Language and appearance are available in Settings. Standalone choices persist locally. An embedded inspector inherits the host language, appearance and accent and discards temporary overrides when dismissed. Each tab retains its navigation, draft input and scroll position. Switching tabs dismisses the keyboard without submitting drafts and ends foreground test subscriptions owned by the tab being left. Explicit background tasks keep their own lifecycle.

A standalone map host supplies privacy decisions, authorization and next-launch preferences through `standaloneMap()` on Android or `InspectorMapHost` on iOS. The foreground map starts positioning after consent and authorization. Leaving the page releases its subscription.

History loads 50 records per page and recycles or lazily creates visible rows. Standalone position history survives launches; embedded history stays in memory for that presentation. Record details include sample and receipt timestamps, accuracy authorization, rejection reasons and the serving configuration. A record can be shown on the main map with its own timestamps, processing outcome and accuracy. Stored coordinates remain unchanged; display conversion is explicit and provider-backed, and unsupported conversions report their reason. See [provider observations and inspector history](contract/provider-settings-en.md#individual-observations-and-inspector-history) for retention limits and the SDK observation API.

List accessories describe the action: right chevrons enter the next level; choice rows show the current value and a down chevron; switches act in place; inline disclosures change direction with their state. Commands use accent action rows or buttons, action menus use a More icon, and read-only facts have no action arrow. List-row separators align with the content edges without adding another inset when the container already provides padding. Content spacing is unchanged; page and module boundaries retain their structural alignment. Primary actions use a solid accent surface. Secondary actions retain accent labels and icons on a neutral surface with a subtle boundary; destructive actions use a separate danger color. Standalone buttons use a soft downward shadow that moves closer when pressed and disappears when disabled. Navigation actions use a lighter, shorter shadow; floating map controls retain clear elevation, and grouped action rows remain flat.

Centered dialogs share a title, a message or input area, and an action area. iOS uses native alerts; Android uses one dialog surface with independently scrolling content and persistent actions. Two actions normally share a row at equal widths; long labels or larger text stack them vertically. Cancel actions use neutral text and surfaces, and dialog buttons have no floating shadow. Backdrop taps do not submit or discard input; tapping blank space outside a field dismisses the keyboard.

Search, routes, drawings and layers share the full-screen home map. Tools retain inputs, results and object lists. Selecting a place or route displays it on the main map; switching to Tools resumes the task. Drawings are edited on the main map, with Save and Cancel at the top and vertex controls below. Drafts survive tab changes; cancellation restores the saved object. Clearing drawings leaves route overlays intact. Remove a route from its map card, detail page or Map objects; its result remains available to display again. Example overlays have a separate removal action. Routes use a travel-mode sheet and a top Plan action. The origin starts with the current position and the destination with an existing selected point; unavailable endpoints remain blank. Endpoints accept manual coordinates or a newly captured current or selected point. Captured points preserve their coordinate system and do not change with later fixes.

The map card prioritizes the address or selected task, position status and accuracy. Expanded details directly show coordinates, timestamps, available observations and actions, with headings for short technical information. Its height follows the content, and a fixed divider sits above the scrolling facts. Complete configuration and raw fields in historical records retain grouped disclosures. Live positioning does not replace a selected place, route or historical record. Search and routes distinguish idle, loading, empty and failed states; Technical details retain native operation names and response codes.

The bottom bar contains Map, Tools, History and Settings. Tools groups configuration, map tasks, ongoing tasks and resources, and advanced tools. Live location settings and Recenter settings retain separate drafts for the map watch and recenter request, without everyday mode or start/stop controls. Their parameter pages also own timing and coordinate preferences; map display owns the basemap, layers, viewport and reference area. Map objects manages drawings and provides route and example removal actions; SDK examples and geometry live in advanced tools. History groups position records by accepted, discarded and failed outcomes; a secondary entry opens current-process requests, configuration snapshots and diagnostic timelines. Settings owns display preferences, access and the host environment. The bottom bar remains available on ordinary child pages: switch to Map and return to the original tab to continue editing. The standalone map has no ordinary location start/stop page. An explicit background task prepares and releases its own subscription, survives tab switches, and ends when its task page is left. Advanced operations prepare an active location session when needed; leaving the page or foreground releases foreground resources.

Save, Confirm and Apply appear at the top right. Submission stays visible alongside one secondary action; two or more secondary actions move into More. Without submission, up to two page actions remain visible; three or more all move into More. Disabled actions retain their position. Save an individual parameter into the draft, then apply the profile. Applying stays on the configuration page; a new location session uses that profile.

Location configuration distinguishes unsubmitted drafts, applied profiles and actual readbacks with their session timestamps. Applied profiles serve the next new location session in this process. An SDK accuracy target cannot change the system’s precise or approximate authorization. Timing applies to new map watches, recenter requests and inspector requests during this presentation; existing subscribers keep their timers. Disabling stale detection also disables age-based expiry in the map card. Coordinate and overseas preferences belong to the host’s next launch and do not reconfigure the current process.

Binary options use switches. Parameters that can inherit an SDK default separately retain the choice to override it; inheritance does not mean Off. Enumerated parameters, filters, coordinate settings and display preferences share a choice sheet. Each entry shows its current value; options sit directly on the sheet surface and retain selected and unavailable states. Task actions remain distinct buttons. Short sheets fit their content; overflowing content can expand and scroll. Dragging down or tapping the backdrop dismisses the sheet without changing the value. Display choices take effect immediately, parameter edits must be saved and applied, and coordinate preferences distinguish the current process from the next launch.

Normal map entries show the current position or look up the current point’s address. Place searches without a city use the current or selected position. Drawing, clustering, heatmap and trace examples use that position too; without one, they ask for a location or map selection. Fixed coordinates remain only in advanced-query samples and explicit overseas-mode checks.

The first fresh fix, each selection and a fresh recenter result place the device dot’s center or the pin’s tip halfway between the toolbar and the settled sheet. Initial automatic centering and manual recentering use zoom level 19; selecting a point preserves the current zoom. Browsing before the first fix preserves the viewport. Expanding or scrolling the sheet, receiving an address and subsequent fixes leave the viewport and zoom in place. The scale sits below the tab bar on the left and map attribution on the right, independently of card height.

Recenter releases the map's own watch, requests one location and resumes continuous acquisition after either a result or an error. With no other subscribers, this uses the single-fix configuration. An existing host or explicit background subscriber retains the SDK's shared-session behavior; History shows the configuration actually used. Leaving Map, entering the background or losing authorization cancels this page's requests. Late callbacks cannot resume an abandoned page.

One point owns the summary, address and copy action. Selecting a point keeps the device layer updating. Back to device clears the pin and requests a fresh fix. With an unavailable or stale fix, End selection clears the pin in place. Tap the compass to restore north. Details show available device bearing, course, environment and satellite observations. History reports the first-fix timing recorded for the corresponding request.

Hosts can independently read or observe system service and precision authorization, choose a silence threshold for a watch, and read available altitude (metres), speed (m/s) and course (degrees). With the explicit `allowsOverseas` option, overseas fixes and map selections use WGS-84. The default keeps the domestic profile.

Hosts can control the camera and zoom, switch basemaps, observe readiness and long presses, and supply external device positions, accuracy radii and target circles. GeoPoint measures surface distance between points in the same system. PuntiviaGeocoder resolves a supplied coordinate into an address, administrative components and nearby places without a map view or location permission. Consent and a valid key are required.

## Integration

1. Configure a Baidu AK for each platform. The Android key must match the installed package name and signing certificate. The iOS key must match the bundle identifier.
2. Configure the session on the main thread. Call `setConsent` after the user grants privacy consent. Request system foreground location authorization when an operation needs the device position.
3. Call `locate` for one fix or `watch` for continuous callbacks. Specify the first-fix deadline. Results include the coordinate system, sample and receipt timestamps, and horizontal accuracy when available.
4. Pass the resulting `GeoPoint` directly to the map. Map taps return coordinates of the same type. Close location subscriptions when leaving the foreground and close maps when their views are discarded.

In the default domestic mode, the first fix must match the selected coordinate system. If the network supplies an overseas WGS-84 point first, the request keeps waiting until its original deadline. It reports `coordinateSystemUnavailable` if every sample was outside coverage. A Baidu authentication failure returns its native status immediately. Network, SIM and device language do not select the coordinate system.

Android applications must preserve the packaged bytes of `liblocSDK8b.so` and `libindoor.so`. iOS consumers restore the verified Baidu binaries, and map hosts bundle the resources for their selected platform slice. See the [development guide](DEVELOPMENT.md).

See the [location contract](contract/location.md), [architecture](doc/architecture.md) and [native consumer hosts](https://github.com/sandroxy/integrated-plugins).

Each location subscription exposes its own request ID, received samples, delivered position and serving configuration. [Provider settings and request history](contract/provider-settings-en.md)

Place details, coordinate-aware AOI search, drawing, reusable point clustering, route preview and offline basemaps are described in [Native maps](contract/map-en.md).
