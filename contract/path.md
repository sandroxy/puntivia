# 本地路线几何

[English](path-en.md)

`RoutePath` 在定位模块内计算一条有方向的连续折线。可以使用宿主已有的顶点，无需初始化地图、联网、申请权限或启动定位。复杂路线可在后台计算。候选路线、断开的路段和不同楼层应分别构造。禁止把轨迹中断两侧直接连成一条路线。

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

- 顶点和查询位置必须使用同一坐标系。按输入顺序在与 `GeoPoint` 相同的球面上沿短弧累计距离，单位为米。允许重复顶点，至少要有一段有效长度。两个对跖点之间需要中间顶点。里程插值只接受从零到总长的有限数值。
- `maxOffsetMeters` 为允许的最大横向距离，范围为零至四分之一球周长（不含上限）。`ambiguityMeters` 为相对最小横向距离允许的非负差额。两者均需由宿主指定有限值。
- 结果按行进顺序保留满足这两个条件的局部最近位置。每项含投影位置、横向距离、已行距离、剩余距离和输入起点下标（从零计）。公共顶点只出现一次，使用进入该点的线段。重复经过同一位置仍保留不同里程。
- 空数组表示范围内无候选。多项时可借助先前进度、方向或后续观测消歧。单项也只表示几何关系，无法确认真实道路、楼层、偏航或到达。这里的距离不含地形起伏，与供应商道路里程及预计时间分别展示。

错误码包括 `invalidPath`、`ambiguousArc`、`coordinateSystemMismatch`、`invalidTolerance` 和 `invalidProgress`。
