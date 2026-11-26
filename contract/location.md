# Foreground location and map coordinates

The application configures one coordinate system per process. The default is `gcj02`. The other supported domestic profile is `bd09ll`. Points carry named latitude and longitude in degrees and their system. A view accepts only its configured system. A result known to be outside the supported coverage fails with `coordinateSystemUnavailable`. Device locale, SIM and network country do not select the coordinate system.

Configuration does not initialize Baidu. The application supplies its current consent after each launch and owns system permission prompts. Consent, system location authorization and provider authentication are independent. Revocation terminates active requests and closes open maps. Call public operations and close handles on the main thread.

A one-shot request finishes after one provider fix or one error. A watch shares the active foreground provider with other requests and remains live until cancellation or failure. The deadline applies to the first fix, including initialization. A new request waits for a provider callback. Provider samples may be cached. Consumers can determine freshness from the original sampling time when available. Reception time is tracked separately. Unknown accuracy or sampling time is absent. Closing the last request stops the provider. A callback from a stopped provider cannot complete a later request.

Android compares provider sample times within each active positioning session. Baidu network subtypes may replay older fixes between current ones. When the provider supplies only its network clock to the nearest second, the first valid fix for that second wins. A later millisecond timestamp can distinguish fixes when both have one. Diagnostics retain the raw callback and report `sampleOutOfOrder` or `sampleTimeRepeated` for a skipped fix. Subscribers keep their original deadline. Network time strings have no declared time zone and serve only to order network fixes. The public sampling time stays absent when the provider supplies no epoch timestamp.

Per-fix details describe the source and environment reported by the provider. Android distinguishes GNSS, Wi-Fi, cellular, other network, cached and offline fixes. A GNSS fix can also report a positive satellite count and the provider's quality rating. iOS identifies its system positioning source and can report indoor building or floor evidence. An unspecified environment stays unknown. Device connectivity and horizontal accuracy do not establish the signal source or indoor status.

Terminal failures, including an authentication error, end the affected attempt. Errors retain their operation and vendor code when one exists. A manual retry starts another attempt. A read-only snapshot and independently removable observers are available through `recentDiagnostics` and `observeDiagnostics`. The in-memory journal keeps 32 recent stages plus the original failure, latest failure, latest 505 and first accepted fix of the latest successful attempt. Entries contain wall time and elapsed time. Map authentication uses attempt zero. Observing neither starts positioning nor changes another listener. The optional diagnostics callback reports stages and monotonic elapsed milliseconds without coordinates or API keys.

The first fix must use the requested coordinate system. A network or cached sample can fall outside its coverage while a satellite sample is still pending. Diagnostics report `coordinateRejected` for that sample and `providerUnavailable` for a temporary lack of positioning signals or a network response (Android 62/63 and the iOS provider's temporary location errors). Each waiting request keeps its own deadline. At expiry it receives the last rejection, including its native status when available, or `timeout` if it observed none. A watch that already delivered a fix stays active through temporary provider errors and reports a subsequent coverage loss immediately. Map operations on a supplied point check coverage immediately.

The host closes subscriptions on leaving the foreground. A disabled location service and a missing OS permission have separate error codes. A map requires consent and an AK and can display a supplied point without location permission. Changing the configured CRS requires a new process. The SDK’s domestic coordinate profiles follow the provider’s coverage on each platform. [Baidu map coordinate behavior](https://lbsyun.baidu.com/docs/android?title=androidsdk%2Fguide%2Ftool%2Fcoordinate)

The map exposes its center in the session coordinate system within supported coverage. Selecting a point and clearing it act on the selection layer. Resetting north preserves the camera target and zoom. `reverseGeocode` accepts a point from the same coordinate system, returns its address asynchronously and supports cancellation. Closing the map cancels all its outstanding lookups. Address searches have a 15-second deadline and report `addressUnavailable` independently of positioning.

## Outcomes

| Code | Meaning |
| --- | --- |
| `consentRequired`, `missingKey` | The host must supply privacy consent or a platform credential. |
| `permissionDenied`, `servicesDisabled` | Foreground authorization or system location services are unavailable. |
| `invalidTimeout`, `timeout` | The first-fix deadline was invalid or expired. |
| `authenticationFailed`, `providerFailed`, `nativeDependencyUnavailable` | A platform provider failed. Inspect its operation and native status when present. The last code is an Android library-loading failure. |
| `invalidFix`, `coordinateSystemUnavailable`, `coordinateSystemMismatch` | The sample is invalid, the requested profile is unavailable, or the supplied point carries another profile. |
| `configurationConflict`, `mapClosed` | The process configuration conflicts or the operation addressed a closed map. |

Preflight errors can be thrown when opening a map or starting a location request. After registration, terminal errors are delivered to the request's listener. Closing a request is silent. Diagnostics report provider stages independently of completion and may arrive on the following turn of the main loop. Android's sample time is the timestamp recorded by the vendor client for the point. Each platform reports Unix epoch milliseconds for sample and receipt times, and monotonic milliseconds for diagnostic elapsed time.
