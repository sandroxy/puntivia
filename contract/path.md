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

## 路段与连续进度

将同一方案中每个原始路段的坐标数组按顺序传给 `RoutePath.sections`，缺失路段传空数组。Android 由 `PuntiviaSearch.routeCoordinatesOf(step)` 读取，iOS 使用 `routeCoordinates(of:)`。只合并端点经纬度完全相同的相邻有效段。缺失、单锚点、全重合、首尾不接都切断连续性。每个结果的 `path` 独立计程，`stepIndices[match.segmentIndex]` 可反查原路段。地图预览补画的虚线、不同方案和楼层禁止拼入。Inspector 的地图路线详情分列原始折线测量和 SDK 行程距离。

`RouteProgress` 只跟踪一条连续的 `path`。创建时指定与 `matches` 一致的横向距离与候选容差，再提供有限正数 `maxSpeedMetersPerSecond` 和正整数 `maxGapMs`，非法运动参数报告 `invalidPolicy`。按采样顺序向同一实例的 `observe` 传入 `TrackAnalysis.Sample`。所有几何候选保留在 `candidates`。仅首次候选唯一或相对上次选中里程在速度上限内只有一个候选时返回 `selected`，允许折返。速度只约束投影里程变化，不推断人的速度、真实道路或所在楼层。

多解或都不可达时保留旧锚点，超过距上次选中的时限、缺时间、超出范围或显式起段则不沿用锚点。重复和倒序时间不推进状态。只有显式起段才重置时间顺序。

## 轨迹分析

宿主按采集顺序保存原始观测，按需要创建 `TrackAnalysis.Sample`。从 `LocationFix` 创建时仅取坐标、采样时间和水平精度。也可传入同坐标系的点、可空的非负 Unix 毫秒时间及可空的非负水平精度（米）。暂停后恢复、切换会话或已知中断时，在新段首点标记 `startsSegment`，同时重置时间顺序。原始回包、采集、存储和清理由宿主管理。

```java
TrackAnalysis.Sample sample = new TrackAnalysis.Sample(fix, startsSegment);
// samples 按采集顺序排列，空阈值表示关闭对应检查。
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

`samples` 与 `decisions` 逐项对应。`segments` 每段记录原下标。默认关闭以下三个门槛，未显式标记且有序的长时间间隔也会相连。按采集语义选择配置，长轨迹在后台处理。

1. 先检查段内采样时间。重复和倒序点保留原因，不参与连线。没有时间的点单独成段，不以接收时间代替。开启精度限制时，缺失和超限分别记录，两者都中断连线。
2. 开启间隔限制时，间隔严格超过上限才分段。开启速度限制时，使用球面距离除以采样间隔。只有进入、离开同一点都超速且前后点可安全直连时，才将其标为孤立跳点。其余超速连接切段，保留两端。此规则依赖宿主指定的速度假设，也可能影响真实快速折返。
3. `distanceMeters` 和 `durationMs` 只累计段内有效连线，包含静止时间。没有可测连线时两者为空。没有道路匹配、停留推断或缺口补偿。
4. `simplified` 按段用考虑采样顺序的球面 Douglas–Peucker 算法返回绘制下标，保留首尾。候选直连线上的投影进度只能前进，因此同一路段上超出容差的折返也会保留。首尾互为对跖点时保留实际中间样本再分段。容差为零时完全保留。结果仅适合画线，原样本、决策和里程不变。需要时间或事件时读取原下标对应的数据。

只有连续坐标或需要反复调节容差时，可按段创建并复用一个 `TrackSimplifier`。Android 调用 `new TrackSimplifier(points).indices(toleranceMeters)`，iOS 调用 `try TrackSimplifier(points).indices(toleranceMeters: meters)`。输入为同一坐标系、按原顺序排列的 `GeoPoint`，无需时间戳。空数组返回空下标，单点返回下标 0。该接口仅处理一条连续线，返回相对于这条线的零起始下标。宿主负责传入分段，并把局部下标映射回原记录。

在后台串行使用同一实例。算法复用已计算的分割位置，使用的额外空间随顶点数线性增长。Android 查询可通过中断取消并抛出 `CancellationException`，Swift 查询响应任务取消并抛出 `CancellationError`。取消时不返回部分结果，后续查询仍可复用该实例。

间隔和速度必须为正，精度与容差允许为零，浮点参数必须有限。无效样本、参数与累计时长溢出分别报 `invalidSample`、`invalidPolicy` 或 `invalidTolerance`、`durationOverflow`。

## 增量记录与时间回放

`TrackRecorder` 按上述分析规则接收单个 `LocationFix` 或 `TrackAnalysis.Sample`。宿主串行使用一个实例，指定正数容量（包含被排除的输入），自行管理订阅、持久化与清理。每次 `append` 报告原始下标、当前判断和有效边的速度（米/秒）。若紧接着的观测证明上个速度中断是孤立跳点，`isolatedSpikeIndex` 指向被修正的上一个输入。平均速度包含静止时间，排除中断。没有计时边时距离、用时和均速均缺失。

`snapshot()` 生成独立的当前分析结果，宜按需读取。`pause()` 后拒绝追加，`resume()` 后的首个成功输入另起一段。`finish()` 封存结果，不能恢复。无效容量、已满和状态错误分别报告 `invalidCapacity`、`capacityReached` 和 `invalidState`。追加失败不改变原记录，满时由宿主决定何时开启新记录。

`TrackPlayback` 仅回放有时间的连续边，无可回放区间时报告 `missingTimedEdge`。按累计有效毫秒定位，断点直接进入下一段，终点可取。帧包含段号、原始起止下标、坐标、采样时间和是否插值。边内按球面短弧匀速插值，对跖点无法唯一插值时报告 `ambiguousArc`。由宿主提供自上次拖动或切换速率以来扣除暂停的累计时长和有限正倍速，播放到末尾即停。无效时间和倍速分别报告 `invalidProgress` 和 `invalidRate`。回放不启动定位，不写入系统或历史。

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

## 路线范围监测

`RoutePath.offsetMeters` 返回到整条有限折线的最短距离（米），包括端点。无需在自交处先决定用户走到了第几段。若需持续观察，使用 `RouteCorridor`，对一条路线串行传入同一个采集会话的 `TrackAnalysis.Sample`。它不启动定位、地图、后台任务或百度围栏，也不保存轨迹。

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

- 宿主给出有限的进入和离开距离，须满足 `0 ≤ enterMeters ≤ exitMeters`。两者的间隔用于减少边界来回跳变。选择 `coordinateOnly` 时余量为零。选择 `reportedAccuracy` 时使用定位返回的水平精度作为判断余量，缺失则报告 `accuracyUnknown`。余量只是一种策略，无法保证真实位置所在范围。
- 最短距离加余量不大于进入距离时判为范围内，最短距离减余量大于离开距离时判为范围外。其余情况返回 `unresolved`。`evidence` 描述本次样本，`lastConfirmed` 和 `lastConfirmedAtMs` 记录最近一次明确判定和相应的采样时间。只有连续观测期间两次明确判定从一侧转到另一侧，才返回 `crossing`。首次判定没有进出事件。
- 正数 `maxGapMs` 指相对最近一次明确判定的最大间隔，传空关闭此项检查。超过它会清除旧判定并标记 `exceededGap`。不确定的样本不会延长有效期。重复、倒序样本不推进时间，缺少采样时间会清除旧判定并保留时间顺序检查。以上三类均不计算距离。新段标志或 `reset()` 清除全部状态。坐标系错误会在更改状态前抛出。
- 这是样本与已知折线的几何关系。缺少观测时不会自行产生事件，也无法证明走过某条道路、真实穿越时刻或发生偏航。沿线进度需另查 `matches`，断路、异层与不同方案应分开观察。
