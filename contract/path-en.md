# Local route geometry

[简体中文](path.md)

`RoutePath` works on a continuous directed polyline in the location module. It needs no map, network, permissions or active provider. Build and query large paths off the UI thread. Separate alternatives, disconnected legs and different floors. Do not join the ends of a gap.

```java
RoutePath route = new RoutePath(vertices);
List<RoutePath.Match> candidates = route.matches(sample, corridorMeters, ambiguityMeters);
GeoPoint halfway = route.pointAt(route.lengthMeters / 2);
```

```swift
let route = try RoutePath(vertices)
let candidates = try route.matches(sample, maxOffsetMeters: corridorMeters, ambiguityMeters: ambiguityMeters)
let halfway = try route.point(at: route.lengthMeters / 2)
```

- Vertices and samples must share a coordinate system. Length in metres follows the shorter arcs on the same sphere as `GeoPoint`. Duplicate vertices are allowed. At least one edge must have positive length. Insert an intermediate vertex between antipodes. Interpolation requires a finite distance from zero through total length.
- Supply finite nonnegative values for both tolerances. `maxOffsetMeters` caps lateral distance and must be below a quarter circumference. `ambiguityMeters` limits excess distance over the nearest candidate.
- Results list local minima within both limits in travel order. Each includes the projection, offset, progress, remaining distance and zero-based segment start index in the original input. A shared vertex appears once on the incoming segment. Repeated visits can have different progress at identical coordinates.
- An empty array means no candidate within the corridor. Use prior progress, direction or later observations to resolve ambiguity. Even a single geometric match establishes neither the actual road or floor nor deviation or arrival. Keep surface distances separate from provider mileage and ETA.

Errors include `invalidPath`, `ambiguousArc`, `coordinateSystemMismatch`, `invalidTolerance` and `invalidProgress`.

## Sections and continuous progress

Pass one coordinate array per original step to `RoutePath.sections`, in order, preserving missing steps as empty arrays. Read them with `PuntiviaSearch.routeCoordinatesOf(step)` on Android or `routeCoordinates(of:)` on iOS. Only consecutive measurable steps with exactly shared endpoints are joined. Missing steps, isolated anchors, collapsed geometry and gaps break continuity. Each section has its own `path` and maps a projection to its original step via `stepIndices[match.segmentIndex]`. Keep display connectors, other alternatives and different floors separate. Inspector's map route details distinguish measured geometry from the provider's journey distance.

Create `RouteProgress` for a single continuous path with the same lateral and ambiguity tolerances as `matches`, a finite positive `maxSpeedMetersPerSecond` and a positive `maxGapMs` (`invalidPolicy` for invalid motion parameters). Feed ordered `TrackAnalysis.Sample` values to the same instance's `observe`. All geometric alternatives remain in `candidates`. Only a unique initial candidate or a single reachable projection relative to the last selection yields a `selected` match. The speed bound applies in both directions to projected distance. It cannot establish user speed, road identity or floor.

Ambiguous or unreachable results retain the anchor until it expires. Expiry is measured from the last selection. Untimed samples, leaving the corridor or an explicit new segment discard the anchor. Equal or older timestamps do not advance state. Only a new segment resets timestamp ordering.

## Track analysis

Keep observations in acquisition order. A `TrackAnalysis.Sample` constructed from a `LocationFix` retains its coordinate, sampling time and horizontal accuracy. Alternatively supply a point, optional nonnegative Unix milliseconds and optional nonnegative horizontal accuracy in metres. All points must use the same coordinate system. Mark the first point after a pause, session change or known outage with `startsSegment`. This also resets the time order. The host owns collection, storage, raw provider data and deletion.

```java
TrackAnalysis.Sample sample = new TrackAnalysis.Sample(fix, startsSegment);
TrackAnalysis.Policy policy = new TrackAnalysis.Policy(maxGapMs, maxAccuracyMeters, maxSpeedMetersPerSecond);
TrackAnalysis track = new TrackAnalysis(samples, policy);
List<List<Integer>> display = track.simplified(toleranceMeters);
```

```swift
let sample = try TrackAnalysis.Sample(fix, startsSegment: startsSegment)
let policy = try TrackAnalysis.Policy(maxGapMs: maxGapMs, maxAccuracyMeters: maxAccuracyMeters,
                                      maxSpeedMetersPerSecond: maxSpeedMetersPerSecond)
let track = try TrackAnalysis(samples, policy: policy)
let display = try track.simplified(toleranceMeters: toleranceMeters)
```

`decisions` corresponds one to one with `samples`. Each entry in `segments` contains original indices. The three limits default to disabled, so ordered observations can span long intervals unless marked. Choose limits for the acquisition context and process long tracks off the UI thread.

1. Repeated or regressing sample times are flagged and excluded from edges. Untimed points stand alone. Receipt time never substitutes for sample time. With the accuracy limit enabled, unknown and excessive radii have separate exclusions and both break continuity.
2. Gaps strictly beyond the configured limit start a new segment. The optional speed check divides surface distance by elapsed sampling time. An isolated spike requires both incident speeds to exceed the limit and a valid replacement edge. Other jumps start new segments and preserve both endpoints. A real rapid reversal can resemble a spike if the selected speed limit is too low.
3. `distanceMeters` and `durationMs` include only edges within segments, including stationary time. Both are absent without a timed edge. Analysis performs no road matching, stop inference or gap filling.
4. `simplified` returns display indices for each segment using an order-aware spherical Douglas–Peucker algorithm. Endpoints are retained. Progress along each proposed shortcut must be nondecreasing, so a return along the same line survives when it exceeds the tolerance. Antipodal endpoints cause a split at a measured intermediate sample. Zero tolerance disables reduction. Source samples, decisions and totals are unchanged. Resolve times and events against the original indices.

For an ordered coordinate sequence or interactive changes to tolerance, reuse one `TrackSimplifier` per continuous segment. Call `new TrackSimplifier(points).indices(toleranceMeters)` on Android or `try TrackSimplifier(points).indices(toleranceMeters: meters)` on iOS. Supply ordered `GeoPoint` values in one coordinate system. No timestamps are required. Empty input produces an empty list and a single point yields index 0. Indices are zero-based and local to this segment. The caller owns segment boundaries and the mapping back to original records.

Use each instance serially off the UI thread. Completed splits are reusable and storage grows linearly with the vertex count. An interrupted Android query throws `CancellationException`. Swift task cancellation throws `CancellationError`. Cancellation never returns a partial result. The instance can serve a subsequent query.

Gap and speed limits must be positive. Accuracy and tolerance may be zero. Floating-point inputs must be finite. Errors include `invalidSample`, `invalidPolicy`, `invalidTolerance` and `durationOverflow`.

## Incremental recording and playback

Feed a single `TrackRecorder` serially with fixes or samples. The host owns subscriptions and storage. Set a positive capacity including excluded inputs. Each `append` returns the input index, decision and speed in metres per second for a measured edge. When the next sample identifies an isolated spike, `isolatedSpikeIndex` names the preceding input whose decision changed. Average speed includes stationary time and excludes interruptions. Distance, duration and average speed are absent until a timed edge exists.

Use `snapshot()` on demand for an immutable analysis. After `pause()`, call `resume()` to begin a new segment on the next successful append. `finish()` seals the recording permanently. Invalid capacity, a full recorder and invalid transitions report `invalidCapacity`, `capacityReached` and `invalidState`. Failed appends leave the recording unchanged. Start a separate recording explicitly when full.

`TrackPlayback` requires at least one timed edge (`missingTimedEdge`). Seek in accumulated measured milliseconds. A cut belongs to the next segment and the final endpoint is inclusive. Frames include the segment, source indices, coordinate, sample time and an interpolation flag. Interpolation follows the minor arc at constant speed and fails with `ambiguousArc` for antipodes. Supply cumulative elapsed time since the last seek or rate change, excluding pauses, and a finite positive rate. Playback clamps at the end. Invalid time or rate reports `invalidProgress` or `invalidRate`. No location, device or history side effects.

```java
TrackRecorder recorder = new TrackRecorder(policy, capacity);
for (LocationFix fix : fixes) recorder.append(fix);
TrackPlayback replay = new TrackPlayback(recorder.finish());
TrackPlayback.Frame frame = replay.advance(0, elapsedMs, 2);
```

```swift
var recorder = try TrackRecorder(policy: policy, capacity: capacity)
for fix in fixes { try recorder.append(fix) }
let replay = try TrackPlayback(recorder.finish())
let frame = try replay.advance(fromMs: 0, elapsedMs: elapsedMs, rate: 2)
```

## Route corridor monitoring

`RoutePath.offsetMeters` measures the shortest distance in metres to the finite path, including endpoints. Even a crossing with several progress candidates has one minimum distance. For continuous observation, feed `TrackAnalysis.Sample` values from a single acquisition stream serially to a `RouteCorridor`. The monitor retains no track and starts no location subscription, map, background job or provider fence.

```java
RouteCorridor corridor = new RouteCorridor(route, enterMeters, exitMeters,
    RouteCorridor.Margin.REPORTED_ACCURACY, maxGapMs);
// Reuse this instance for the stream.
RouteCorridor.Update update = corridor.observe(new TrackAnalysis.Sample(fix, startsSegment));
```

```swift
var corridor = try RouteCorridor(path: route, enterMeters: enterMeters, exitMeters: exitMeters,
                                 margin: .reportedAccuracy, maxGapMs: maxGapMs)
// Mutate the same value for each fix.
let update = try corridor.observe(TrackAnalysis.Sample(fix, startsSegment: startsSegment))
```

- Choose finite distances satisfying `0 ≤ enterMeters ≤ exitMeters`. A gap between the distances provides hysteresis. Choose `coordinateOnly` for a zero margin or `reportedAccuracy` to use horizontal accuracy as a margin. The latter reports `accuracyUnknown` when missing. A margin is a policy input and cannot guarantee the true position.
- An observation is inside if distance plus margin is at most the entry distance, and outside if distance minus margin exceeds the exit distance. Other observations are `unresolved`. Read `evidence` for this sample and `lastConfirmed` and `lastConfirmedAtMs` for the latest decisive side and its sample time. A `crossing` requires a change between two confirmed sides within a continuous stream. Initial observations never produce an entry or exit.
- The optional positive `maxGapMs` is measured from the last decisive observation. A longer gap clears that side and sets `exceededGap`. Unresolved samples never refresh the confirmation. Repeated and out-of-order samples do not advance time. Untimed samples clear the previous side but preserve the ordering check. These three cases produce no distance. Mark a new segment or call `reset()` to clear all state. Coordinate mismatches throw before changing state.
- Results describe sample geometry. The monitor cannot emit events without observations or establish the road travelled, an exact crossing time or a deviation. Use `matches` separately for progress. Keep disconnected paths, floors and alternatives separate.
