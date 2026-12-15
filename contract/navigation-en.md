# In-app walking and cycling navigation

[简体中文](navigation.md)

This optional source module runs foreground guidance. Map search, route previews, external Baidu Maps handoff and [local geometry](path-en.md) remain independent. The engine plans its own route. It does not import search results, offline polylines or injected location streams.

## Prerequisites

- Check application entitlements, permitted use and available quota before opening a session. Initialization may authenticate online. Planning and guidance can use online services. Keep the module inactive if cost or authorization is unclear. A successful build cannot verify account access.
- The host owns privacy decisions, foreground location permission, presentation and lifecycle. Use the same `PuntiviaLocation` and one supported coordinate system throughout. Use real device positions. No accounts, speech synthesis service, background projection or driving navigation are bundled.
- Select a complete [dependency and resource set](../DEVELOPMENT.md#optional-walking-and-cycling-navigation). The iOS navigation distribution requires arm64 hardware. Simulator tests can check callback handling without running the engine.

## Session contract

Create and operate one `NavigationSession` on the main thread or main actor. Choose walking or cycling. A concurrent session fails with `navigationBusy`. Do not independently control the shared Baidu managers during a session. Keep the instance until closure and avoid retaining the host in callbacks. Each session handles a single route selection.

1. Call `plan` with origin, destination, the alternatives flag and a positive `timeoutMs`. Android initializes the engine during this call. iOS initializes during construction. The initial deadline excludes time spent choosing.
2. For one route, wait for `planned`. For alternatives, wait for `choosing`, then read `walkingAlternatives()` or `cyclingAlternatives()` on Android, or `alternatives()` on iOS. Present the native results. Pass a zero-based index and a separate timeout to `selectAlternative`. Only confirmed engine calculation reaches `planned`.
3. Register native guidance callbacks at `planned`. Starting checks location access again. The `guiding` event means the engine accepted the start request. Location updates, speech, rerouting and arrival each need independent observation.
4. On Android, attach the result of `createView()` to the host window. Forward `resume()` and `pause()`. Register `setWalkingGuidance` or `setCyclingGuidance` and call `start(player)`. An optional player returns its actual queue result on the provider thread. Calling `stop()` emits `EXIT_REQUESTED` then `CLOSED`. Only a native exit notification emits `EXITED`. The host removes the attached view.
5. On iOS keep a strong reference to the weak delegate supplied to `setGuidance`. The `speech` callback forwards text and interruption priority. `onLocationError` carries native location codes. Call `start(in:push:)` or `startLight(in:)` with a visible parent. Calling `stop(timeoutMs:)` waits for the native exit notification or a timeout.

Android releases the session when its owning activity is destroyed. A finishing or destroyed host reports `inactiveHost`. Exceptions from an event listener trigger teardown and propagate to the caller. On iOS the task, window and session stage are checked again after awaiting location access. Cancellation during that wait throws `CancellationError` before guidance starts. Close explicitly on abandonment. Retries are host decisions and require a new session after closure.

Always call the idempotent `close()` on abandonment, cancellation or host teardown. Consent withdrawal closes the session. Explicit cleanup does not imply a native exit event. Late callbacks cannot revive a closed session.

## Errors and verification

Argument and state errors surface at the call site. Asynchronous failures emit `failed` followed by cleanup. Retain the failure event as `closed` only describes resource release. Android events carry receipt time in Unix milliseconds, a native enum name or failure reason, and any underlying exception. iOS uses a receipt `Date` and stage-specific provider codes for planning, calculation and exit. Deadline errors have no synthetic provider code. There is no automatic retry.

Verify single and multiple routes, start, UI exit, explicit stop, withdrawal and reopening for each mode on hardware. Check motion, guidance and resource release separately. Never inject positions on physical devices. Treat this as a development integration until those checks pass.

[Baidu Android cycling](https://lbsyun.baidu.com/docs/android?title=androidsdk/guide/navigation/bikenavi) · [iOS setup](https://lbsyun.baidu.com/docs/ios?title=iossdk/guide/navigation/allocation) · [iOS route alternatives](https://lbsyun.baidu.com/docs/ios?title=iossdk/guide/navigation/multipleroutes)
