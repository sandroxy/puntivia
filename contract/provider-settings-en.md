# Location provider settings

A new provider applies the selected profile. A subscriber joining an existing watch shares its provider and configuration. Both subscription types require their own positive first-fix deadline in milliseconds. The Android SDK network timeout and the iOS single-fix and reverse-geocoding timeouts apply to separate operations.

The native API offers `initial` (the project’s preferred values) and `vendorDefaults` (SDK initialization), independently of the Inspector editing interface. Set one value with `with`, omit an individual setter with Android `followingSdk` or iOS `followingSDK`, and remove an override with `with(key, null)` or `with(key, nil)`. The request snapshot separates redacted submitted `arguments` from client `values`. Required call arguments, locally handled indoor requests and the iOS heading calibration delegate have no independent SDK getter.

Inspector uses one global draft and applies shared values to both request paths, retaining request-exclusive options in the same catalog. Returning to the standalone map starts a watch. Recenter keeps the current watch. An embedded inspector observes the host by default and requires the host to enable configuration tests.

The standalone inspector uses continuous shared values as its common baseline while retaining single-only arguments. Android derives the SDK one-shot flag from the request type and uses a common initial GNSS notification value. iOS maps one Include address preference to both native request APIs, including SDK-default and explicit settings. Independent profile APIs remain available to other SDK hosts. The configuration page previews intended values; historical submitted arguments and provider readbacks remain tied to the actual request.

Inspector groups location parameters, coordinate preferences, coverage and waiting policies on one searchable page. Groups organize presentation; they are not vendor enums. Search matches names and SDK fields. Independent switches update the page draft. Each parameter sheet owns a copy of the draft at opening; typing and selection do not mutate the page. Confirm validates fields and dependencies, publishes valid edits and dismisses. Invalid input remains in the editor with an explanation. Cancel, backdrop and swipe dismissal discard even valid unconfirmed edits without losing previously confirmed values. Android proxy and automatic-notification editors prompt before gesture dismissal of modified multi-field input. Explicit Cancel discards directly. Dismissal preserves page search and reading position.

One Apply submits confirmed SDK values, first-position deadlines, stale indication, Android retries and host launch preferences. Ordinary parameters serve subsequent new requests; existing subscriber deadlines remain intact. Coordinate and overseas preferences are written only by Apply and never reconfigure the current process. Changed rows carry a marker; the summary below the list compares old and new values. Returning to the original value removes its difference. Saved preferences not yet used by the process appear separately under Saved for next launch, comparing process values with saved values. Starting a new location request is not described as restarting the app. The coordinate card always shows the process's system, with a short indication of an edited or saved future value.

Restore preferred configuration covers the whole page: SDK values, waiting policies and host-provided coordinate and overseas preferences. The standalone acceptance host supplies GCJ-02 and overseas WGS-84 off as its launch baseline. Restore only changes the draft; Apply saves it without changing the process coordinate policy. Embedded hosts can supply their own `preferredSystemBaseline` and `preferredOverseasBaseline`. Omitted baselines leave those launch preferences unchanged; SDK presets never take ownership of them. Editors omit duplicate prior values, generic custom switches, source categories and whole-profile SDK resets. Native setter omission and vendor initialization semantics are unchanged.

Choosing an Android purpose preset replaces earlier overrides of the fields it controls; later individual edits remain possible. Location mode similarly updates GNSS and legacy priority. Explicitly disabling notifications wins over retained intervals. A proxy host requires a valid port and maximum notification interval must exceed minimum before Apply. The iOS accuracy menu offers the seven documented constants in the current SDK; positive-meter API pass-through is not another official level. The automatic-pause control offers on/off. Native `system` still reads a Core Location manager's default Boolean and is not a third Baidu enum.

## Requests and observations

Each admitted location request has a process-local `Subscription.requestId()` on Android or `Subscription.requestID` on iOS. A map may pass `MAP` or `.map` as the origin. Request kind records one-shot or watch independently. Look up the ID in `runtime.requestHistory()` or `runtime.requestHistory` for its start, deadline, end, state, error stage and native code. A preflight error thrown before admission has no request ID.

Requests sharing the same provider have separate IDs and start with zero observations. Their `attempt` identifies the serving provider session. The optional `configuration` captures its actual mode, submitted arguments, readback, readback time, process ID and reported SDK version once available. Decoded observations retain their tagged coordinates. `lastCallback` is the last provider response observed while that request was live. `lastDelivered` is the last position delivered to its listener. Compare attempt and sequence to match them. Completion, failure or cancellation freezes the row. The runtime keeps live requests and up to eight terminal rows in memory. Terminal rows expire after five minutes. Revoking consent clears this history.

`runtime.observeRequests` registers on the main thread and asynchronously delivers immutable request transitions in order, including timeout, failure and cancellation without a callback. Registration neither starts positioning nor replays requests; read `requestHistory` for existing snapshots. Closing the subscription or revoking consent suppresses queued deliveries. The SDK does not persist observations; storage and its lifetime belong to the host.

iOS observations record the accuracy authorization at receipt and the software simulation and accessory flags supplied with that location. Missing source information stays unknown. Compare these fields with the same request’s `desiredAccuracy` readback, sample timestamp and reported horizontal accuracy.

## Individual observations and inspector history

Register `runtime.observeProviderObservations` on the main thread and retain its independent `Subscription`. Each delivery contains one processed provider callback and its captured optional `ProviderConfiguration`, including samples discarded by ordering rules. Delivery is asynchronous on the main thread and does not coalesce adjacent callbacks. Registration neither starts positioning nor replays previous data. Closing the observer or withdrawing consent suppresses queued deliveries. Polling `lastCallback` or diagnostics invalidation cannot reliably reconstruct individual records because adjacent callbacks may replace the latest snapshot.

`ProviderObservation.details` contains public measurements from that callback; unavailable fields stay absent. `requestIDs` captures the requests actually bound when the callback was processed, independently of later runtime state.

The SDK owns no persistent store. The standalone Inspector records through this stream; an embedded Inspector uses an in-memory database for that presentation only. History separates accepted, discarded and failed outcomes. Details retain available coordinates, sample and receipt times, accuracy, authorization at receipt, native reason codes, submitted parameters and actual configuration readback. New records also capture the address, altitude, speed, course and public address, region and nearby-place fields. Missing older fields are explicitly unrecorded, never filled from a current query. The sample-to-receipt interval may include caching and clock differences and is not network latency. Missing values stay absent and measured zero stays zero. Private configuration values retain their redaction; AKs and arbitrary native private dictionaries are excluded.

Standalone history uses the app's no-backup directory and a serial worker. Retention is seven days, at most 10,000 records and 32 MiB of record payload; the oldest entries expire when any limit is reached. The SQLite file is separately capped at 96 MiB, excluding temporary transaction journals. Each page reads 50 records. Category/time queries use indexes, each write batch shares a transaction, and connection-local summaries update incrementally. Android recycles visible rows and iOS creates rows lazily; pending writes also retain at most the newest 2,000 samples. Withdrawing consent stops new recording and hides saved locations without silently deleting records. Clear history requires explicit confirmation. Storage failures are shown on the history page instead of appearing as an empty result. The Inspector separately retains at most 1,000 request summaries or 8 MiB and 2,000 key events or 4 MiB, both for up to seven days. High-frequency callbacks are not duplicated in the event table; request IDs link their observations. Unfinished requests from an earlier process retain an unknown end time. Native private extras are available temporarily for only the latest eight callbacks in this process and are labeled as unsaved. Android SDK diagnostic messages retain at most eight entries in memory, matched to the original event; these messages are not persisted. Clearing history removes observations (including those from background sessions), request summaries and key events. It preserves background session summaries, archived items, starred objects and location settings. Active tasks continue to run. Each reader owns its filters and page. A frozen upper boundary keeps new callbacks out of older pages until the reader explicitly refreshes.

### Record archive

**History → Archive** sorts items newest first by their original time. Recordings and requests use their start time. Individual reports use receipt time. Names can repeat. The save time appears separately. Recordings keep their identity and subscription spans. Archiving history starts no location work and does not change the totals in History.

A pin refers to one saved item. Pinning is off by default when saving. If you turn it on, the save and the pin succeed or roll back together. Saving identical content reuses the existing item and preserves any pin. A new snapshot of the same request needs its own pin.

History shows the first pin when the list is collapsed. When expanded, that item stays visible on every page alongside up to two other pins. New pins go to the top. **Move to top** puts an existing pin there and preserves the relative order of the others. Opening, renaming or pinning the same item again leaves the order unchanged. History filters and reading modes do not affect pins. Changing pin order leaves the archive list unchanged.

Unpinning removes only the shortcut. In **Manage pins**, you can briefly undo the last removal to put the item back in its original position. Undo expires after a short time or when you change another pin or leave the panel. You can still pin the item again from the archive. Deleting an archived item removes its shortcut as well. The standalone app keeps pins on the device. An embedded Inspector keeps them for the current session only.

When you review a request from history, **Save & mark** uses the entire set of reports and service activity retained when you opened the review. Inspector verifies the original range and endpoint IDs on confirmation. If a report or linked event has expired, the save fails and Inspector asks you to reopen the request. New reports do not extend the saved range. An exact match reuses the existing snapshot. Creating a snapshot and writing its first mark share one transaction.

Each replayable request snapshot or recording can have multiple review marks. Marks belong to that item alone, even when two snapshots contain the same reports.

A pin can link to one explicitly selected mark. A single report supports only the pin itself. Pinning an archive and linking a mark together is atomic. Changing the shortcut preserves the pin order. Moving a pin keeps its shortcut. Deleting the selected mark clears the shortcut and leaves the pin in place. Unpinning clears the shortcut but preserves the marks. Undo restores the shortcut only if the same mark still exists. Pinning the item again leaves the choice open. Deleting the archive removes the pin, its marks and the shortcut.

History loads the selected mark and a small display summary. Opening a shortcut verifies the original archive, mark, scope and report identities. Playback and analysis open paused at the marked position. An interval opens its details. A trial opens its saved comparison and requires an explicit action to recalculate. If the position is unavailable, Inspector never substitutes a different mark, a nearby report or the start of playback.

Inspector matches reports by both ID and position in the original sequence to restore a playback point or analysis reading. The distribution follows report order, so skipped reports can appear between adjacent playback points. For an estimated position, Inspector stores references to the two endpoints and the playback offset without creating an observation. If the endpoints no longer match, Inspector reports that the original reports are unavailable. Opening a mark leaves playback paused. Opening **Track review** directly still starts at the beginning.

A trial mark stores the report range, selected observation, effective settings, counts and a summary of local changes. A simplified line can start from the original track or the result of applying rules. Only the latter keeps those rules. The local sketch references the archived observations. It may sample a dense edge for display, but recalculation uses the full input within the saved scope. Saving a mark leaves the track and location settings unchanged.

Expanding a mark reads the saved summary. Recalculation runs only on request, using the original track or interval and respecting segment boundaries. If the decision, counts or local summary change, Inspector flags the difference and keeps the saved mark. A nearby point cannot replace a missing observation.

An interval mark identifies the original recording, the foreground or background state, the time boundaries and the range of reports. Playback and analysis marks made inside that interval retain its scope. The overview shows receipt times with the interval in brackets. Expand a reading to see the reports in local arrival order and the corresponding report numbers in the full recording. Pauses, unknown states and unverifiable intervals cannot be marked as foreground or background. A separate background task keeps its own identity even when its timestamps overlap a recording.

Switching to the full recording pauses playback and checks that the reports and reading match. An estimated frame also requires matching endpoint times and the same time basis. If the match fails, Inspector explains the mismatch and keeps the interval open. Returning restores the position you left, even if you moved elsewhere in the full recording. Changing scope leaves marks and pin order untouched.

Search reads archive summaries only. It matches names, default titles, original dates and times, sources, reasons for skipped reports and error codes. A request’s source describes its last accepted report in the summary. Renaming changes only the display name. Clear the name to restore the default title.

The detail view reads the related service runs alongside the request. Reports and events received after that read stay outside the snapshot. Each comparison page shows up to four snapshots of the same request on a shared receipt-time axis. A snapshot with no retained reports has no marker. Matching names or start times cannot link two different requests.

A request snapshot keeps the displayed state, settings, counts and ordered reports still available, including skipped reports and failures. It retains diagnostic events from related service runs without copying other requests that shared the service. The inspector distinguishes a known zero from expired reports and an unknown original count. If the source expires or a displayed report disappears before confirmation, reopen the details to check the scope. An individual report keeps its public fields and settings without copying the rest of the request. Both options exclude transient native fields and in-memory SDK diagnostics.

Saving identical content from the same source keeps the original item and name. Snapshots taken at different stages can coexist. Items survive ordinary history eviction and clearing. Deleting an item leaves the source history and other items intact. The standalone inspector stores saved requests and individual reports in a separate SQLite file excluded from backup. The limit is 64 MiB excluding temporary transaction journals. The inspector warns at 90% usage and never evicts older items on write failure. Embedded inspectors use memory for the current presentation only.

### Track recording

The standalone inspector writes recordings to a separate SQLite file excluded from backup. A recording holds up to 10,000 reports. The file is capped at 128 MiB, excluding temporary transaction journals. The inspector warns at 90% usage. If a write fails, collection stops. Earlier commits remain intact and the pending batch stays in memory for retry during the session. New recordings never evict old ones.

Track recording and Background location own separate subscriptions. Each receives reports associated with its own request ID. When both need background delivery, the inspector enables it once and releases it when the last user stops. Starting Background location alone leaves a recording's scope unchanged and creates no track. The Android host must provide a foreground service notification. The iOS host must enable the location background mode. An activation failure interrupts the attempt and retains the reason.

Each recording has its own identifier and starts a new subscription span on resume. Foreground and background transitions leave the span intact. The request ID links a span to its request. Confirming a saved report also requires matching its ID and request membership within that span’s journal entries. Neither timestamps nor coordinates establish ownership. The journal retains subscription starts, request policies, available configuration and readback, reports, pauses and termination reasons. Identical settings on adjacent reports are stored once and restored on read. Process-only extras stay out of the archive. History expiration and clearing do not affect recordings. Withdrawing consent stops collection and hides the archive until consent is restored. An embedded inspector creates no persistent track file.

Each subscription span stores the selected recording scope. When background delivery is allowed, the journal also stores when the app left and reentered the foreground. A report belongs to a background interval if it arrived at or after the start and before the end. These transitions keep the subscription open and leave the pause count unchanged. A gap remains empty and gives no evidence of a screen lock. Older automatic pauses on leaving the app still count as pauses.

The timeline reads from the recording archive. Journal order separates pauses, interruptions and subsequent subscriptions even when events share a millisecond. The longest gap compares consecutive reports within a single subscription. Replay uses only fixes in the selected interval. Report details retain their original identity and settings. Total background time is unknown if the recording lacks visibility information, has no confirmed end or contains receipt times that run backwards.

An interruption retains its timestamp and the available error identifier, native code, domain and stage. A missing reason is explicitly marked as unrecorded. Retrying keeps the recording ID and starts a new subscription. An interruption alone increments neither the error report count nor the manual pause count. Gaps between subscriptions remain on the receipt timeline and contribute no playback time, interpolation or distance. Active time sums the open intervals, including the wait for a fix.

Recording filters include both local start dates. The archive measures usage in database pages, excluding reusable free pages. A capacity warning is independent of fix freshness. Usage changes take effect only after the write or deletion commits.

## Scope of the parameter tables

Android exposes 40 options. The request lifecycle determines the one-shot flag, leaving 39 editable fields. On iOS, two address options share a single control, leaving 15 editable fields for 16 options. The proxy and notification groups retain their individual fields. Coordinate type is a separate process setting. The SDK totals exclude Puntivia policies for accepting overseas fixes, first-fix deadlines, stale readings and Android recovery.

## Android 9.7.0

| Option | Accepted value and unit | SDK default | Initial single / watch | Applies when |
| --- | --- | --- | --- | --- |
| Location purpose · `PURPOSE` | SignIn / Sport / Transport | unset / undocumented | inherit | Compound preset. Applied before individual overrides. |
| Location mode · `MODE` | Hight_Accuracy / Battery_Saving / Device_Sensors / Fuzzy_Locating | unset / undocumented | Hight_Accuracy | Changes GNSS and priority together. Inspect the resulting client. |
| First fix strategy · `FIRST_FIX` | SPEED_IN_FIRST_LOC / ACCURACY_IN_FIRST_LOC | SPEED_IN_FIRST_LOC | ACCURACY_IN_FIRST_LOC | First callback only. Independent of acquisition mode. |
| SDK one-shot · `ONCE` | true / false | false | true / false | Provider one-shot flag. The host handle still owns delivery and cancellation. |
| Scan interval · `SCAN_MS` | 0…2147483647 ms | 1000 | inherit | 9.7.0 clamps values below 1000 ms to 1000. A one-shot still ends after one fix. |
| Enable GNSS · `GNSS` | true / false | false | inherit | Requires location access and hardware. Signal acquisition varies. The initial high-accuracy mode sets this field. |
| Report valid GNSS every second · `GNSS_NOTIFY` | true / false | false | inherit / true | Only while GNSS is enabled and delivering valid data. |
| SDK network timeout · `TIMEOUT_MS` | 1…2147483647 ms | 12000 | inherit | Vendor network timeout. Each subscription has an independent first-fix deadline. |
| Wi-Fi cache timeout · `WIFI_CACHE_MS` | 10000…2147483647 ms | 2147483647 | inherit | Network fixes. The setter ignores values below 10000 ms. |
| Include address · `ADDRESS` | true / false | false | inherit | Address fields depend on a provider result and network service. |
| Location description · `DESCRIPTION` | true / false | false | inherit | Semantic description when available from Baidu. |
| Nearby POIs · `POIS` | true / false | false | inherit | Nearby POIs when present in the provider result. |
| POI region · `REGION` | true / false | false | inherit | One of three independent setSema flags. |
| Regular semantic details · `REGULAR` | true / false | false | inherit | Vendor semantic flag. The SDK has no dedicated result getter. |
| Updated reverse geocoding · `NEW_RGC` | true / false | true | inherit | Relevant to reverse-geocoded results. |
| Device direction · `DIRECTION` | true / false | false | inherit | Provider direction data depends on sensors and mode. |
| Include altitude · `ALTITUDE` | true / false | false | inherit | Requests extra altitude. The fix reports observed altitude if available. |
| BeiDou mode · `BEIDOU_MODE` | true / false | false | inherit | Supported receivers and satellite visibility required. |
| BeiDou only · `ONLY_BEIDOU` | true / false | false | inherit | Independent of BeiDou mode, receiver support required. |
| Legacy provider priority · `PRIORITY` | 1 / 3 | 1 | inherit | Legacy setter accepts 1 or 3. GNSS-only (2) and fuzzy (4) are set by mode. The initial high-accuracy mode sets this field. |
| Automatic notification mode · `AUTO_NOTIFY` | true / false | false | inherit | Enables SDK automatic reporting. Defaults are 180000 ms maximum and high sensitivity. |
| Minimum notification interval · `AUTO_MIN_MS` | 0…2147482647 ms | 0 | inherit | Only with automatic notifications. Configure maximum above minimum. |
| Minimum notification distance · `AUTO_DISTANCE_M` | 0…2147483647 m | 0 | inherit | Only with automatic notifications. |
| Notification sensitivity · `AUTO_SENSITIVITY` | 0.5 / 0.3 / 0.1 | 0.5 | inherit | Only with automatic notifications. High 0.5, medium 0.3, low 0.1. |
| Maximum notification interval · `AUTO_MAX_MS` | 10000…2147483647 ms | 0 | inherit | A positive maximum enables notifications unless explicitly disabled. Explicit off wins over retained intervals. |
| Enable SDK cache · `SDK_CACHE` | true / false | true | inherit | Independent from the legacy disable-location-cache field. Added since the online SDK. |
| Disable legacy location cache · `DISABLE_LOC_CACHE` | true / false | true | inherit | Legacy disableCache flag. The current SDK also exposes enableCache. |
| System network fallback · `SYSTEM_FALLBACK` | true / false | true | inherit | Network fallback. Old SDK has no equivalent switch. |
| Allow simulated GNSS · `SIMULATED_GNSS` | true / false | false | inherit | Applies to GNSS input when simulation is available. |
| Ignore cache exceptions · `IGNORE_CACHE_EXCEPTION` | true / false | true | inherit | Vendor exception handling. |
| Ignore service process termination · `IGNORE_KILL_PROCESS` | true / false | true | inherit | Applies to the dedicated Baidu service process on shutdown. |
| SDK location status flag · `LOC_STATUS` | true / false | true | inherit | Setter encodes true as 1 and false as −2. Provider legal status is not host consent. |
| Force global service URL · `GLOBAL_URL` | true / false | false | inherit | Changes the SDK network endpoint. Independent from the coordinate contract. |
| Product identifier · `PRODUCT` | nonempty text, up to 64 UTF-16 code units | SDK6.0 | inherit | The `prod` identifier sent in SDK requests, not the app display name. |
| Service name (legacy) · `SERVICE` | nonempty text | com.baidu.location.service_v2.9 | inherit | Officially deprecated. 9.7.0 still supports setting and reading it; its effect in the current runtime path is unverified. |
| HTTP proxy host · `PROXY_HOST` | nonempty private text | unset / undocumented | inherit | Requires a reachable proxy and a valid port. Input is masked. |
| HTTP proxy port · `PROXY_PORT` | 1…65535 port | -1 | inherit | Requires an HTTP proxy host. |
| Proxy username · `PROXY_USER` | nonempty private text | unset / undocumented | inherit | Requires a proxy with authentication. Input is masked. |
| Proxy password · `PROXY_PASSWORD` | nonempty private text | unset / undocumented | inherit | Requires a proxy with authentication. Input is masked. |
| Try high-accuracy indoor positioning · `INDOOR` | true / false | false | inherit | Location_All 9.7.0. Starting the API does not confirm coverage. Inspect building and floor observations. |

## iOS 2.1.4

| Option | Accepted value and unit | SDK default | Initial single / watch | Applies when |
| --- | --- | --- | --- | --- |
| Desired horizontal accuracy · `desiredAccuracy` | navigation / best / 10 / 100 / 1000 / 3000 / reduced | best | inherit | The UI uses seven official constants. The native API also accepts positive-meter pass-through; it is not another official enum value. |
| Distance filter · `distanceFilter` | -1…2147483647 m | -1 | n/a / inherit | Minimum movement in meters, −1 requests no filtering. System may coalesce updates. |
| Display heading calibration · `headingCalibration` | true / false | undocumented | inherit | Only consulted when the handset needs heading calibration. |
| Heading filter · `headingFilter` | -1…360 ° | 1 | inherit | Degrees, −1 for all headings. Requires a heading observer and supported hardware. |
| Activity type · `activityType` | other / automotive / fitness / otherNavigation / airborne | automotive | other | Guides system power and motion decisions. |
| Allow automatic pauses · `pausesAutomatically` | true / false | false | inherit | The SDK property is Boolean. The native compatibility value `system` reads a Core Location default Boolean, not a third SDK option. |
| Allow background updates · `backgroundUpdates` | true / false | false | inherit | Requires host UIBackgroundModes location, authorization and an appropriate lifecycle. |
| Background indicator · `backgroundIndicator` | true / false | false | inherit | Only meaningful with background updates and Always authorization. |
| SDK single location timeout · `locationTimeout` | 2…2147483647 s | 10 | inherit / n/a | Single only, minimum 2 seconds. Starts after authorization is known. |
| SDK single address timeout · `reGeocodeTimeout` | 2…2147483647 s | 10 | inherit / n/a | Single with reverse geocoding, minimum 2 seconds. |
| Continuous reverse geocoding · `continuousAddress` | true / false | true | n/a / false | Continuous only. Returned address depends on the network result. |
| Updated reverse geocoding · `newReGeocode` | true / false | true | inherit | Only when reverse geocoding was requested. |
| Single request address · `singleAddress` | true / false | argument | false / n/a | Required argument to the single request call. Puntivia supplies false when unspecified. |
| Single request network state · `singleNetwork` | true / false | argument | false / n/a | Single-call argument. Reports network state separately from the location source. |
| Provider user ID · `userID` | nonempty private text | undocumented | inherit | Optional, masked in readback. The vendor does not publish a default value. |
| Try high-accuracy indoor positioning · `indoor` | true / false | false | inherit | Requires the device indoor package, Bluetooth authorization and a surveyed building. |

Both platforms use the host-selected domestic coordinate system for the process (initially GCJ-02); optional overseas output is tagged WGS-84. Map camera center and zoom have no application-level fallback. The Inspector begins with no reference area or radius. Supply a positive radius to draw one. The same accepted point can drive the device marker and a single camera request. Further updates leave the viewport in place.

Android 9.6.6.1 accepts an explicit `setScanSpan(0)` as zero. The linked 9.7.0 returns 1000 ms both on construction and after a zero setter. Inspect the arguments to distinguish the two. Android watch recovery defaults to observation. With `REQUEST_AND_RESTART` a 5-second check requests a fix after 15 seconds of silence and rebuilds the client at 45 seconds. Active subscriber deadlines survive the rebuild. New coarse positions remain eligible regardless of their estimated horizontal accuracy.

[Android location options](https://lbsyun.baidu.com/docs/android?title=android-locsdk/guide/get-location/latlng) · [iOS continuous location](https://lbsyun.baidu.com/docs/ios?title=ios-locsdk/guide/get-location/always)

Overseas WGS-84 is passed unchanged to the Baidu map marker, camera and reference area after coverage validation; it must not be converted with a domestic offset. A domestic WGS-84 input still requires explicit conversion to the process domestic system. Region/tag mismatches are rejected instead of relabeled. [Android coordinate rules](https://lbsyun.baidu.com/docs/android?title=androidsdk/guide/tool/coordinate) · [iOS coordinate rules](https://lbs.baidu.com/docs/ios?title=iossdk/guide/tool/coordinate)
