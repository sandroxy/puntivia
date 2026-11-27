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
| Android 09 | 防定位作弊 | `supplement().providerFields` | 读取供应商对 GNSS 的风险枚举，保留未知。业务处置归宿主。 |
| Android 10 | 场景定位 | `Option.PURPOSE` | 预设先于单项覆盖生效，请求快照分别展示显式参数和读回。 |
| Android 11 | 位置提醒 | `operations.remind` | 独立的监听句柄、目标坐标、半径和回报距离，关闭句柄注销监听。 |
| Android 12 | 国内外判断 | `providerFields[regionCode] / operations.covers` | 样本自带的区域码与对输入坐标的查询分别呈现。 |
| Android 13 | 移动热点 | `observeHotspot / requestHotspot` | 记录厂商状态与回包时刻。Wi-Fi 热点和本次取点来源可以不同。 |
| Android 14 | H5 辅助定位 | `operations.bindAssistant` | 可解绑的可信 WebView。宿主负责来源授权和页面导航。 |
| Android 15 | 提升定位精度 | `LocationOperations.wifiSettings()` | 返回系统设置 Intent，宿主选择何时启动并在回到前台时重读状态。 |
| Android 16 | 离线定位 | `operations.requestOffline / readLastPosition` | 立即返回值为请求结果。后续离线回包和历史点读取分开，历史点携带原采样时刻和本次读取时刻。 |
| Android 17 | SDK 运行版本 | `operations.sdkVersion()` | 读取活动客户端的 getVersion()。完整 AAR 为 9.7.0，该包的 getVersion() 返回 9.6.9.1。 |
| iOS 01–02 | 单次、持续定位及附加信息 | `locate / watch / details.supplement` | 结构化地址、兴趣区域和地点来自该次 BMKLocation。扩展字段、系统来源、楼层与网络均按实际回包。 |
| iOS 03 | 后台定位 | `operations.startBackground()` | 需持续请求、宿主 UIBackgroundModes/location 和适用系统授权。关闭句柄恢复此前设置。iOS 17 起同时持有显式后台活动会话，随订阅释放。 |
| iOS 04 | 室内定位 | `indoorAvailability / indoorRequested` | 普通包、室内真机包、蓝牙授权、楼宇覆盖与实测楼层分别检查。 |
| iOS 05 | 地理围栏 | `openGeofences / GeofenceMonitor` | 圆形、多边形。就绪后提交，按供应商分配的 ID 查询、移除。SDK 需要更高权限时报告给宿主。 |
| iOS 06 | 移动热点 | `operations.observeNetwork / singleNetwork` | 读取 BMK 网络枚举。Wi-Fi 详情需宿主签名权益和系统授权。 |
| iOS 07 | 国内外判断 | `operations.covers` | 判断传入坐标是否在供应商大陆和港澳覆盖区域。 |
| iOS 08 | 坐标转换 | `operations.convert / project / unproject` | 度制目标为 BD-09LL，米制使用独立 MercatorPoint；其他方向返回不支持。 |
| iOS 09 | 防作弊 | `supplement.providerFields[mockProbability]` | 保留 BMK 报告的概率枚举。此字段和精度授权分别解释。 |

## 生命周期与坐标

主线程调用原生定位服务。先由宿主同意隐私并授予相应系统权限。Android 的后台通知、热点查询、历史点、离线请求及 H5 助手依附于活动客户端。后台更新须由宿主在前台启用、提供通知、声明平台要求的前台服务权限，并为百度服务声明 `foregroundServiceType="location"`。iOS 宿主提供临时完整精度用途键及用途文案，显式调用 `requestTemporaryPrecision(purposeKey:)` 后读回系统授权。宿主拥有的持续订阅须在后台期间保留。关闭最后一个订阅、撤回同意和销毁调试界面均应释放其拥有的资源。

地理围栏监测有自己的生命周期。打开监测会话不会更改地图参照圈。创建返回的请求 ID 和 SDK 注册成功后的围栏 ID 分别保存，一个 POI 请求可产生多个围栏。原生事件带收到时刻，只有有证据的状态才用于判断进入、离开或停留。状态触发策略省略时使用供应商默认的进入行为。Android 可显式设置停留秒数与触发次数。iOS 的停留条件由 SDK 定义。后台围栏还涉及宿主后台执行与系统授权。[Android 围栏](https://lbsyun.baidu.com/docs/android?title=android-locsdk/guide/addition-func/loc-geofence) · [iOS 围栏](https://lbsyun.baidu.com/docs/ios?title=ios-locsdk/guide/addition-func/geofence)

显式转换保留输入及输出坐标系，宿主自行选择目标。Android 提供 WGS‑84 → GCJ‑02、GCJ‑02 ↔ BD‑09LL，以及百度墨卡托米制的投影与反投影。iOS 以 BD‑09LL 或百度墨卡托为输出。相同坐标系的输入原样返回。地图继续校验宿主配置的坐标系。真实新定位可以带有较大的水平精度值。读取上次位置或独立逆地理编码都不会替换持续定位的当前点。
