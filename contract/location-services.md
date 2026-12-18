# 原生定位服务

Android 接入百度完整定位包 9.7.0。iOS 默认使用 BMKLocationKit 2.1.4。下表按供应商功能指南排列，共 17 个 Android 入口、9 个 iOS 入口。供应商指南中的多项功能可以共享同一个实际回包。可选字段来自本次回包，未提供的数据保留为空。[Android 定位指南](https://lbsyun.baidu.com/docs/android?title=android-locsdk/index) · [iOS 定位指南](https://lbsyun.baidu.com/docs/ios?title=ios-locsdk/index)

| 指南 | 能力 | 原生入口或条件 | 生效和读数 |
|---|---|---|---|
| Android 01 | 经纬度 | `watch / locate` | 坐标、精度、来源、采样与接收时刻分别读取。160 可携带合法坐标。 |
| Android 02–04 | 结构化地址、描述、周边 POI | `LocationDetails.supplement()` | 地址样本保留城市区划码、街道门牌等。POI 保留供应商的 UID、标签和排名。空结果仍交付有效点。 |
| Android 05 | 室内定位 | `Option.INDOOR / indoorState()` | 完整包内有室内引擎。检查建筑覆盖标识、请求状态与设备实测楼层。 |
| Android 06 | 北斗单模 | `专用包 / specialized component` | 需另开高级权益及供应商配套定位组件。当前分发没有专版。 |
| Android 07 | 智能定位 VDR | `导航专版 / specialized navigation SDK` | 需供应商高级权限、定位专版、配套导航版本和可复验行驶条件。 |
| Android 08 | 地理围栏 | `openGeofences / GeofenceMonitor` | 圆、多边形、关键词城市 POI、周边 POI、行政区。按返回 ID 查询或移除，接收原始状态与错误。 |
| Android 09 | 防定位作弊 | `supplement().providerFields / mockStrategy / realLocation()` | 保留风险枚举、策略、可选对照位置及与其距离。对照位置保留自己的时刻和坐标系，业务处置归宿主。 |
| Android 10 | 场景定位 | `Option.PURPOSE` | 预设先于单项覆盖生效，请求快照分别展示显式参数和读回。 |
| Android 11 | 位置提醒 | `operations.openReminder / remind` | 回调包含原生位置、距离和接收时刻。`Reminder.update` 修改目标并重新启用供应商的有限次数提醒，关闭注销监听。 |
| Android 12 | 国内外判断 | `providerFields[regionCode] / operations.covers` | 样本自带的区域码与对输入坐标的查询分别呈现。 |
| Android 13 | 移动热点 | `observeHotspot / requestHotspot` | 保留 SDK 返回的可选标识、状态和接收时刻。Wi-Fi 热点和本次取点来源可以不同。 |
| Android 14 | H5 辅助定位 | `operations.bindAssistant` | 可解绑的可信 WebView。宿主负责来源授权和页面导航。 |
| Android 15 | 提升定位精度 | `LocationOperations.wifiSettings()` | 返回系统设置 Intent，宿主选择何时启动并在回到前台时重读状态。 |
| Android 16 | 离线定位 | `operations.requestOffline / readLastPosition` | 立即返回值为请求结果。后续离线回包和历史点读取分开，历史点携带原采样时刻和本次读取时刻。 |
| Android 17 | SDK 运行版本 | `operations.sdkVersion()` | 有隐私同意即可查询，无须启动取点。完整 AAR 为 9.7.0，该包的 getVersion() 返回 9.6.9.1。 |
| iOS 01–02 | 单次、持续定位及附加信息 | `locate / watch / details.supplement` | 结构化地址、兴趣区域和地点来自该次 BMKLocation。扩展字段、系统来源、楼层与网络均按实际回包。 |
| iOS 03 | 后台定位 | `operations.startBackground()` | 需持续请求、宿主 UIBackgroundModes/location 和适用系统授权。切换后台设置时短暂停止并恢复原生采集，保留现有请求订阅；关闭句柄恢复此前设置。iOS 17 起同时持有显式后台活动会话，随订阅释放。 |
| iOS 04 | 室内定位 | `indoorAvailability / indoorRequested` | 普通包、室内真机包、蓝牙授权、楼宇覆盖与实测楼层分别检查。 |
| iOS 05 | 地理围栏 | `openGeofences / GeofenceMonitor` | 圆形、多边形。就绪后提交，按供应商分配的 ID 查询、移除。SDK 需要更高权限时报告给宿主。 |
| iOS 06 | 移动热点 | `operations.observeNetwork / singleNetwork` | 读取 BMK 网络枚举。Wi-Fi 详情需宿主签名权益和系统授权。 |
| iOS 07 | 国内外判断 | `operations.covers` | 判断传入坐标是否在供应商大陆和港澳覆盖区域。 |
| iOS 08 | 坐标转换 | `operations.convert / project / unproject` | 度制目标为 BD-09LL，米制使用独立 MercatorPoint；其他方向返回不支持。 |
| iOS 09 | 防作弊 | `supplement.providerFields[mockProbability]` | 保留 BMK 报告的概率枚举。此字段和精度授权分别解释。 |

iOS 在鉴权成功后还需成功创建围栏管理器才发送 `ready`。若 SDK 拒绝创建管理器，会话关闭并向监听器发送 `failed`，错误为 `geofence` 阶段的 `providerFailed`。没有原生错误码时保留为空。

## 生命周期与坐标

`openProviderSession` 创建独立的百度原生客户端或管理器，拥有自己的单次／持续模式、配置、首个回包期限和关闭操作。它可以与共享 `watch / locate` 同时使用，独立单次实际走供应商的单次请求。Android 的 `operations.requestLocation()` 向共享活动客户端立即请求一次，独立会话的同名方法只请求自己的客户端，均原样返回 SDK 的提交码。

独立会话原样交付 SDK 结果，不应用共享定位流的时间顺序或精度采用规则，也不替换共享当前点。Android 回调中的 `BDLocation` 保留定位类型和坐标类型；iOS 的 `Sample` 同时保留 `BMKLocation`、原生错误、接收时刻、管理器坐标设置读回和精度授权。iOS 有效位置可以伴随附加信息错误，宿主应同时检查两者。单次在首个 SDK 结果后关闭，持续会话的期限仅约束首个结果。取消、撤回同意或初始化失败都会释放该会话，关闭后不再交付回调。

原生输出可选 GCJ‑02、BD‑09LL、BD‑09MC，iOS 另支持 WGS‑84。BD‑09MC 国内回包的经纬度槽位实际承载北向／东向米数，不能放入 `GeoPoint`，也不能直接传给地图。Android 结合回包坐标类型解释结果；iOS 管理器设置不替代 SDK 的境外 WGS‑84 输出规则。此选项不改变进程地图坐标设置。

双端附加信息提供 `locationId / locationID` 和保留原始类型的 `nativeExtras`，既有字符串摘要仍可读取。Android 返回的扩展 Bundle 和防作弊对照位置与供应商原对象分离，室内网络状态与覆盖多边形分别保留。iOS 每个有效点的 `providerFields` 包含本次管理器的 `coordinateType` 和 `accuracyAuthorization`，与最初请求配置分开。

Android 网络定位返回的原始时间文本保存在 `providerFields[networkTime]`。它没有时区信息，不转换为毫秒时间戳。会话内按可比较的已采用采样时间判断倒序，接收列表的上一行可能本身就未被采用。

Android 的 `providerFields` 保留 SDK 原始室内状态码。`indoorCoverage` 为 0（不支持，也是 SDK 初值）、1（支持）、2（附近支持）。0 无法证明指定楼宇已完成覆盖判定。`indoorSource` 的 0 表示来源未知。其他代码按原值交付。楼层、室内模式和网络状态分别读取。历史记录缺少字段时保持缺失。GNSS 回包中的卫星数保留 0，缺失或非 GNSS 时为空。

iOS 多边形顶点由注册对象持有，查询和事件各自返回拥有独立顶点存储的快照；取消注册或关闭监测不影响已交付快照。`onLocation` 与 `latestLocation` 提供围栏 SDK 独立定位回包、原生错误和收到时间，`Event.recentLocation` 仅保留事件之前最近收到的回包。SDK 没有声明这些定位的坐标系，也未保证它们与某次状态变化一一对应，不能把它们标作触发位置。

围栏查询和事件保留原生区域对象，包括 SDK 实际提供的几何、触发位置与事件时刻。`clear()` 移除本监测会话的注册和待完成请求，保留会话以便再次添加。iOS 的 `removeRequest` 可以按创建请求移除整组区域，也会取消尚未返回的注册。已取消请求的晚到注册会被清除，不重新交付。Android 围栏状态通过 SDK 的隐式广播接收；接收器使用宿主的 `${applicationId}.permission.PUNTIVIA_FENCE` 签名权限，在兼容 Android 14 广播规则的同时限制发送来源，宿主应保留定位模块合并的权限声明。Android 离线失败码 67 作为暂时无结果处理，保留持续订阅和原始首点期限，后续新点可以继续更新。

主线程调用原生定位服务。先由宿主同意隐私并授予相应系统权限。Android 的后台通知、热点查询、历史点、离线请求及 H5 助手依附于活动客户端。后台更新须由宿主在前台启用、提供通知、声明平台要求的前台服务权限，并为百度服务声明 `foregroundServiceType="location"`。iOS 宿主提供临时完整精度用途键及用途文案，显式调用 `requestTemporaryPrecision(purposeKey:)` 后读回系统授权。宿主拥有的持续订阅须在后台期间保留。关闭最后一个订阅、撤回同意和销毁调试界面均应释放其拥有的资源。

地理围栏监测有自己的生命周期。打开监测会话不会更改地图参照圈。创建返回的请求 ID 和 SDK 注册成功后的围栏 ID 分别保存，一个 POI 请求可产生多个围栏。原生事件带收到时刻，只有有证据的状态才用于判断进入、离开或停留。状态触发策略省略时使用供应商默认的进入行为。Android 可显式设置停留秒数与触发次数。iOS 的停留条件由 SDK 定义。后台围栏还涉及宿主后台执行与系统授权。[Android 围栏](https://lbsyun.baidu.com/docs/android?title=android-locsdk/guide/addition-func/loc-geofence) · [iOS 围栏](https://lbsyun.baidu.com/docs/ios?title=ios-locsdk/guide/addition-func/geofence)

显式转换保留输入及输出坐标系，宿主自行选择目标。Android 提供 WGS‑84 → GCJ‑02、GCJ‑02 ↔ BD‑09LL，以及百度墨卡托米制的投影与反投影。iOS 以 BD‑09LL 或百度墨卡托为输出。相同坐标系的输入原样返回。地图继续校验宿主配置的坐标系。真实新定位可以带有较大的水平精度值。读取上次位置或独立逆地理编码都不会替换持续定位的当前点。

## 独立坐标算法

`CoordinateTransforms.convert(point, to: target, region: .domestic)`（Swift）与 `CoordinateTransforms.convert(point, target, Region.DOMESTIC)`（Java）提供 WGS-84、GCJ-02、BD-09LL 六个方向的本地同步转换。无需 SDK 初始化、AK、网络或系统定位权限；包依赖仍按原生接入文档配置。官方 `operations.convert / project / unproject` 和地图 SDK 的转换入口保持原实现，宿主可明确选择。

宿主必须传入实际转换区域。`domestic / DOMESTIC` 表示应用国内偏移模型；`overseas / OVERSEAS` 不把 WGS-84 伪装成 GCJ-02 或 BD-09LL，不同坐标系的转换返回 `coordinateSystemUnavailable`。相同坐标系保留原输入。算法不使用粗略矩形猜测国家边界。Inspector 沿用现有 `operations.covers` 覆盖判断，所有显式经纬度转换使用算法，不改写定位原始回包、已存历史或进程坐标配置。

反算最多迭代 32 次，以正向残差不超过 `1e-11` 度为收敛条件，失败返回 `conversionDidNotConverge`，不回退成近似结果。中间值保留 Double 精度，反复转换应从原始值派生。数值往返误差不代表与供应商模型或真实地理位置的绝对误差；算法不能改善输入点本身的定位精度。

`BaiduMercator.project / unproject` 单独处理 BD-09LL 与 BD-09MC 米制投影，使用 `BaiduMercator.Point` 的 `easting / northing`，不与 EPSG:3857 混用。投影接受纬度 ±74 度以内的点，超范围明确失败而不静默截断。系数来源和许可见 [第三方声明](../native/THIRD_PARTY_NOTICES.md)。
