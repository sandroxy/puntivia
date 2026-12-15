# Native modules and capability boundaries

## Location

One main-thread runtime owns the coordinate profile and privacy state of the application process. Configuration can precede consent. The host owns consent persistence, system permission prompts, foreground lifecycle and test credentials. Starting a request checks the prerequisites before the vendor starts producing locations.

One provider serves the active foreground requests. Each request owns its cancellation and first-fix deadline. Ending the final request releases the provider. A later retry owns a new attempt. An iOS attempt checks location services, awaits the Baidu authentication delegate and then starts streaming. Android configures the provider before starting it and receives location status codes on its listener. A returned native code has meaning within its operation and platform.

Subscription ownership follows a pattern used in mature location libraries. Expo Location assigns an identity to each watch and removes the native subscription when the caller unsubscribes. Geolocator tracks pending Android current-position requests by request ID. Puntivia uses an independent handle and deadline per caller while sharing the underlying foreground provider. [Expo Location subscriber implementation](https://github.com/expo/expo/blob/172a69f5f70c1d0e043e1532f924de97210cabc3/packages/expo-location/src/LocationSubscribers.ts) · [Geolocator Android request handling](https://github.com/Baseflow/flutter-geolocator/blob/main/geolocator_android/android/src/main/java/com/baseflow/geolocator/MethodCallHandlerImpl.java)

## Map

The optional map module owns engine setup, view lifecycle, selection and rendering. It passes the process coordinate profile to Baidu before creating a view. A map can open without a system location grant. Showing an explicitly supplied point and moving the camera are distinct actions. Tapping the map yields a coordinate in the same profile. Closing a view releases its callbacks. Consent withdrawal closes all open maps.

Map rendering currently shares the location runtime and the vendor coverage check. A host can consume a fix without adding a map. Host-facing coordinate types have named latitude, longitude and coordinate system. The vendor’s internal tile projection stays inside its SDK.

## Inspector

The optional inspector links the location and map products. A host presents it from any native entry point and supplies its existing runtime. Tools is the default tab. Opening it adds an independent diagnostics observer. Each explicit single or continuous request owns a cancellable subscription. Leaving the request screen, removing the inspector, or backgrounding the app closes only the subscriptions that screen owns.

A standalone map host adds a policy for consent, permission requests and next-launch preferences. The map uses separate overlays for a device fix, its accuracy radius, and a selected or reference point. The first fresh fix centers the map once, unless the user has already moved the camera or picked a point. Later fixes update only the location layer. Each recenter action temporarily releases the map watch, requests one fresh location, then resumes the watch. Both paths derive shared parameters from the same inspector configuration; request-only arguments follow their native lifecycle. Only the standalone host can schedule a one-time cold launch into Tools. System appearance and localization are inherited from the presenting host.

The sheet retains its detent when a point is selected. Its visible object owns the summary, address and copy action. Geocoding is cancellable. The device section reuses a result within 50 metres and starts at most one automatic lookup every 30 seconds. Selecting another point or leaving the page supersedes pending lookups. A failed address can be retried from its row.

Camera actions use the map’s local coordinates. The anchor is midway across the safe width and vertically between the toolbar bottom and the final sheet top. Selection uses the pin tip and device centering uses the dot center. The settled sheet height is measured even during a transition. Scrolling the card, receiving an address or changing detents issues no camera command. Returning to a fresh device position clears the selection and centers once. A stale or missing fix clears the selection in place.

## Navigation and spatial operations

[Local route geometry and track analysis](../contract/path-en.md) operate on caller-owned observations. They require no road network. [Optional foreground guidance](../contract/navigation-en.md) uses the provider’s own route calculation, positioning and lifecycle. It requires separate device acceptance. The following boundaries distinguish these integrations from potential extensions.

| Capability | Inputs and outputs | Host decisions |
| --- | --- | --- |
| Route planning and navigation | Map search returns alternatives for preview. A separate walking or cycling engine plans and selects its own route and delivers native guidance callbacks. | Route selection, presentation, audio and accessibility preferences |
| Route corridor monitoring | A path and ordered samples yield side observations and changes between confirmed sides. Missing accuracy and interrupted sessions stay explicit. | Path, entry and exit distances, accuracy policy, time gaps and response to events |
| Track matching and correction | Timestamped source fixes and a road network yield matched positions, confidence and unmatched segments. Source fixes retain their identity. | Retention, quality thresholds and visualization |
| Point clustering | Identified coordinates, zoom and viewport yield deterministic groups and membership. | Styling, selection and expansion |

A framework adapter can later map native configuration, subscriptions, errors, events and view lifecycle into its framework. Both native implementations must first agree on observable behavior. Business-specific attendance rules, spoken phrases and reporting destinations belong to the host.
