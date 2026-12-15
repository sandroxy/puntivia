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
