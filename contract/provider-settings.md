# 定位配置与回包

Android 取值以线上 9.6.6.1 和当前 `BaiduMapSDK_Location_All:9.7.0` 的公开类、构造器和 setter 为依据。iOS 取值以 BMKLocationKit 2.1.4 的公开头文件、实际管理器回读，以及线上锁定的 Expo Location 19.0.8 实现为依据。相同单位可以比较，精度目标、定位来源、采样间隔和首点策略分别解释。[百度 Android 定位](https://lbsyun.baidu.com/docs/android?title=android-locsdk/guide/get-location/latlng) · [百度 iOS 单次定位](https://lbsyun.baidu.com/docs/ios?title=ios-locsdk/guide/get-location/once) · [Expo 19.0.8 原始发布包](https://registry.npmjs.org/expo-location/-/expo-location-19.0.8.tgz)

## 配置如何生效

- `BaiduLocationSettings.initial` 提供项目选定的偏好值，不是 SDK 的官方默认方案。`vendorDefaults` 新建供应商选项或管理器，从该版本默认值开始。两种起点都保留进程级坐标约定。默认 GCJ‑02，宿主可在下次进程初始化时选择 BD‑09LL。境外 WGS‑84 由进程的境外策略决定。BD‑09MC 是投影米坐标，定位与地图公共接口只接收带坐标系的经纬度。
- 单次和持续各持一份不可变配置。宿主可在主线程替换下一会话的配置。新建客户端时应用，入组单次沿用正在服务的客户端。单次客户端中途加入持续订阅时，运行时切换到持续配置并保留已有请求的超时、取消和采样顺序。旧客户端的回包通过代次隔离。Inspector 使用一份全局草稿；应用时同时更新单次与持续配置的共用项，专属项按请求类型生效。独立宿主切回地图时新建持续请求，回中沿用当前订阅。嵌入入口默认观察宿主，宿主也可显式开放配置测试。其他订阅仍在使用定位时，Inspector 保留草稿，待其自然结束后再新开请求。
- Android 通过订阅 `configuration()`、iOS 通过 `subscription.configuration` 读取实际服务本次请求的客户端。iOS 在鉴权和启动完成后有回读。两端留存最近八次已启动客户端的配置。快照显示应用或读取的参数。硬件、系统策略、网络和建筑覆盖决定实际结果。
- 每个订阅的首点期限从订阅开始计算。SDK 网络或逆地理超时只约束相应原生操作。任何水平精度的有效新定位都能更新。系统权限、隐私同意、AK 始终由宿主提供。
- 代理地址、用户名、密码和 iOS 用户标识只用于内存中的选项，回读会脱敏。运行时的回包对照只保存最近收到与最近采用两条观测，自身不落盘。停止后五分钟清理，撤回同意立即清理原始诊断。每个回包保留自身采样时间与接收时间。缺采样时间时仅报告接收年龄。

独立 Inspector 以持续配置的共用值为统一起点，并保留单次专属参数。Android 的 SDK 单次标志由单次请求或持续订阅决定，不再作为独立编辑项；初始有效 GNSS 每秒回报使用同一值。iOS 的单次和持续地址请求合并为“返回地址”，SDK 默认、显式设置和继承均映射到两个原生入口。SDK 面向其他宿主的独立配置 API 保持不变。配置页显示的是准备采用的参数；历史中的下发与实际回读继续保留对应请求的真实记录。

Inspector 在一个页面按用途组织定位参数、坐标约定、覆盖范围及等待与更新，分类属于展示组织，不是供应商枚举。搜索支持名称和 SDK 字段。独立开关直接修改草稿；参数抽屉持有打开时的独立副本，输入和选择不改变页面草稿。“确定”校验单项及关联约束，通过后更新草稿并收起；非法输入留在抽屉内说明原因。“取消”、蒙层与下滑放弃本次编辑，即使输入有效也不保存；此前已确认的草稿不受影响。Android 代理和自动通知等多字段编辑在有修改时提供手势退出确认，显式取消直接放弃。收起后保留页面的搜索与阅读位置。

右上角“应用”统一提交已确认的参数、首点等待、位置过期提醒、Android 重试策略及宿主坐标和境外偏好。普通参数用于后续新请求，已有订阅的时限不被重置。宿主启动偏好只在应用时写入，当前进程不热切换。未应用的改动在列表行标记，改前与改后集中列在列表下方；修改回原值便移除差异。已经保存但本进程尚未采用的偏好单列为“下次启动生效”，比较当前进程值与已保存值，不将下一次定位请求混称为应用重启。坐标卡片始终显示当前进程坐标系，并简要注明准备提交或下次启动采用的坐标系。

恢复偏好配置覆盖整页：SDK 参数、等待策略及宿主提供的坐标和境外偏好。独立验收宿主的启动偏好基线是 GCJ‑02、境外 WGS‑84 关闭。恢复只修改草稿，“应用”后才保存；当前进程的坐标策略不变。嵌入宿主可通过 `preferredSystemBaseline`、`preferredOverseasBaseline` 提供各自基线；未提供的启动偏好保持不变，不由 SDK 参数预设接管。参数编辑不重复显示旧值，不提供来源分类、额外的自定义开关或整套 SDK 默认重置；原生 API 的省略 setter 与供应商初始化语义保持不变。

Android 在编辑场景预设时清除其涉及字段的旧覆盖，使 SDK 场景值成为当前值；之后仍可直接调整单项，待应用区显示各项最终变化。定位模式同样同步 GNSS 与旧优先级。自动通知明确关闭时优先于保留的间隔值；代理主机须有有效端口，通知最长间隔须大于最短间隔，才能应用。iOS 普通精度选单只提供当前 SDK 对应的七个官方精度常量；原生 API 的正数米透传不是额外的官方等级。自动暂停在界面中只选择开或关，原生 `system` 扩展仍表示读取 Core Location 管理器的默认布尔值，不能当作百度第三个枚举。

## 请求与回包

`Subscription.requestId()`（Android）和 `Subscription.requestID`（iOS）给每个已登记的定位请求分配进程内编号。地图可将来源传为 `MAP / .map`。单次或持续由请求自身记录。从 `runtime.requestHistory() / runtime.requestHistory` 取同一编号，可读首点期限、开始与结束时刻、当前状态、失败阶段与原生码。前置检查直接抛出错误时尚未登记请求。

共享同一个定位客户端的请求有不同编号。加入时回包数从零开始。请求快照中的 `attempt` 指向实际服务它的百度会话，`configuration` 记录该客户端的请求形态、下发项、读回、读回时刻、进程号和供应商报告的版本；尚未启动时配置可为空。收到有效解码的坐标时保留其坐标系。`lastCallback` 记录该请求存续时观察到的最近回包，`lastDelivered` 记录实际交付给它的最近位置。比较两者的会话号和序号可判断是否同一条。请求完成、失败或取消后封存。运行时仅在内存中保留活动请求和最多八笔已结束请求，已结束记录保留五分钟，撤回同意清空。

`runtime.observeRequests` 在主线程注册，异步按顺序交付不可变的请求状态快照，包括没有回包的超时、失败和主动停止。注册不启动定位、不回放旧请求；可先读取 `requestHistory` 取得现有快照。关闭订阅或撤回同意会抑制排队中的旧交付。SDK 不为观察者保存历史，存储生命周期由宿主管理。

iOS 的原始回包保留接收时的精确／大致位置授权，以及 Core Location 随本条位置给出的软件模拟和外部配件标志。来源信息缺失时为未知。可将这些值与同请求的 `desiredAccuracy` 实际读回、采样时间和返回的水平精度估计一起核对。

## 逐条观察与巡检历史

`runtime.observeProviderObservations` 在主线程注册并返回独立的 `Subscription`。观察者依次收到每个已处理的供应商回包及当时捕获的可选 `ProviderConfiguration`，包括被采样顺序规则丢弃的点。投递在主线程异步执行，不合并相邻回包。注册不启动定位，不回放旧数据；关闭观察或撤回隐私同意后，排队中的旧回包不会交付。不要通过轮询 `lastCallback` 或诊断失效通知来构建逐条记录，连续回包可能覆盖最近快照。

`ProviderObservation.details` 保留该回包的公开观测值，未提供的字段保持缺失；`requestIDs` 在处理回包时捕获实际关联的请求编号，不根据稍后的活动状态猜测。

SDK 不管理持久存储。独立 Inspector 应用通过该观察通道记录，嵌入 Inspector 仅使用本次展示的内存数据库。记录区分采用、丢弃和失败；详情保留可用坐标、采样与接收时间、精度、接收时授权和原生原因码，以及该回包对应的参数下发与实际回读。新记录还保存当时的地址、海拔、速度、方向及公开的地址／区域／周边地点字段；旧记录没有的字段明确视为未记录，不追查当前地址补齐。采样至接收的间隔可能包含缓存和设备时钟差异，不能解释为纯网络耗时。未提供的数值保持缺失，实测零保留为零；配置中的私有值沿用脱敏结果，不存 AK 或原始附加私有字典。

独立历史位于应用自己的无备份目录，由串行工作队列写入。保留最近 7 天，最多 10,000 条，记录载荷合计最多 32 MiB；达到任一上限即淘汰最旧记录。SQLite 数据文件另限 96 MiB（临时事务日志不计入载荷），页面每次加载 50 条。分类与时间排序使用索引，写入批次共用事务；汇总在连接内增量维护，Android 列表复用可见行，iOS 列表按需创建行。等待写入的样本也限制为最近 2,000 条。撤回同意会停止新记录并遮蔽已存位置，不静默删除既有记录；「清空记录」需明确确认。写入失败在历史页报告，不伪装为空记录。Inspector 另外保存至多 1,000 条／8 MiB 请求摘要和 2,000 条／4 MiB 关键事件，同样保留至多 7 天。高频回包不再复制到事件表；请求通过实际关联编号查看定位记录。进程意外结束的未完成请求保留未知结束状态，不补造终点。原生附加私有字段仅为最近 8 条回包提供本次进程内的临时查看，详情明确标注未持久化。Android 的 SDK 原始诊断说明最多在内存中保留 8 条，按事件标识匹配，不写入持久历史。清空普通历史会删除定位回包（含后台定位）、请求摘要与关键事件。后台任务摘要、记录存档、星标和定位配置独立保留。清空不会停止正在运行的任务。筛选和页码由每个阅读入口独立持有；固定读入边界避免新回包打乱旧页，只有显式更新才刷新边界。

### 记录存档

「历史 → 存档」按原始时刻倒序列出资料。主动记录和定位请求按开始时间归档，单条回包按接收时间归档。名称允许重复。保存时刻另列。主动记录保留自己的记录编号和订阅区段。保存普通历史不会发起定位，也不会在历史总览中新增回包。

保存请求会保留详情所见的状态、参数、累计数量和仍可查的有序回包，包含未采用和未能定位的回包。关联运行只保留可持久化的事件依据，共享运行不会带入其他请求的内容。真实零回包、明细部分或全部过期、原始数量未知分别显示。确认时若原记录已过期或所见回包已不完整，需重新打开详情核对。单条存档只保留该回包及其公开字段和配置，不复制整次请求。两种存档都不写入进程内临时原生字段和 SDK 诊断说明。

目录搜索只读取摘要。名称、自动标题、原始日期与时刻、摘要记录的定位来源、处理原因和错误码都可以命中。请求的来源只代表摘要中最后一条已采用回包的来源。更名只改变显示名称，清空名称可恢复自动标题。

打开请求详情时一并读取关联运行。确认前又收到的回包和事件不纳入当时的快照。对照同一请求时，每页最多四份快照按接收时间共用刻度。没有回包明细时不绘制光点。不同请求即使同名、同一时刻开始，也不会合并。

同一来源、内容相同的存档沿用原件和原名。不同进度的快照可以并存。普通历史淘汰或清空后仍可打开存档。删除一份存档不联动删除原历史、主动记录或其他存档。独立应用将事后保存的请求和回包写入无备份目录中的独立 SQLite 文件，上限为 64 MiB，不含临时事务日志。达到九成时提示，写入失败不会自动删除旧资料。嵌入模式只在本次展示期间使用内存。

### 主动轨迹记录

独立 Inspector 将主动记录写入应用无备份目录中的独立 SQLite 文件。单条记录最多接收 10,000 条回包。整个轨迹数据文件上限为 128 MiB，不含临时事务日志。使用量达到九成时提示空间将满。空间不足或写入失败会停止采集，保留成功写入的内容和当前会话中待重试的批次，不会为新记录自动删除旧轨迹。

轨迹记录与「后台定位」各自持有定位订阅，按各自请求标识接收回包。两者都需要后台定位时，Inspector 共用一次原生后台启用，最后一个使用者退出时释放。单独开启后台定位不改变轨迹的记录范围，也不创建轨迹。Android 需要宿主提供前台服务通知，iOS 需要宿主启用定位后台模式。启用失败会中断本次尝试并保留原因。

记录按自身标识关联订阅，每次继续都会开启新区段。进入后台或返回前台不拆分订阅。按请求标识关联区段，确认回包已收录还须在该区段的存档顺序内核对回包标识和所属请求。时刻和坐标均不能用来推断归属。保存订阅起点、请求策略、已知配置及读回值、回包证据、暂停和结束原因。相邻回包的相同配置只存一份，读取时还原。进程内临时附加字段不写入轨迹。普通历史到期或清空不影响轨迹。撤回同意会停止订阅并隐藏记录，重新同意后才可查看。嵌入模式不创建持久轨迹文件。

每段订阅保存开始时选择的记录范围。允许后台继续时，另存应用进入后台和返回前台的时刻。按回包的接收时间划分区间，包含进入时刻，不含返回时刻。切换前后台本身不增加暂停次数，也不会切断轨迹。缺少回包时不补点，不推断设备是否锁屏。旧记录的退后台暂停仍按暂停读取。

记录时段直接读取这条轨迹的存档。暂停、中断与重新订阅按记录内的事件顺序分段，即使发生在同一毫秒也各有归属。最长接收间隔只比较同一订阅内的相邻回包。局部回看不向时段外借点，回包详情沿用原记录中的身份和配置。旧记录缺少前后台信息、结束边界不明或接收时间倒退时，后台总时长显示为未知。

中断记录保留请求停止时刻、可用的错误标识、原生错误码、错误域和阶段。没有原因时明确标为未记录。重试沿用同一条记录的标识并开启新订阅。中断本身不增加异常回包数或手动暂停次数。跨订阅的间隙保留在完整接收时间轴中，不计入回看、插值或累计距离。开启时长按订阅开启区间累计，包含等首点。

主动记录按开始时的本地日期查找，包含起止两天。存档用量按数据库页计算，扣除可复用的空闲页。容量提醒与位置的新鲜度独立。写入和删除提交后才更新相应用量状态。

## 参数表的范围

Android 接入 40 项参数，其中 39 项可编辑，SDK 单次标志由操作生命周期决定。iOS 接入 16 项参数，两种地址请求合用一个控件，共 15 项可编辑。代理和自动通知分组编辑时仍保留各子字段。坐标类型另属进程设置。境外接纳、首点期限、过期提醒和 Android 恢复策略由 Puntivia 管理，不计入 SDK 参数。

## Android 9.7.0

表中初始值的两个数依次对应单次与持续，“继承”表示保留新建选项的值。所有下列参数在新建客户端时设置，`INDOOR` 的引擎动作另需建筑回包。Inspector 中的时间以秒编辑，Android API 收整毫秒。枚举保留供应商公开值。

| 参数与公开 API | 可设值及单位 | 当前 SDK 默认 | 初始值（单次 / 持续） | 适用条件 |
| --- | --- | --- | --- | --- |
| 场景预设 · `setLocationPurpose` | `SignIn` / `Sport` / `Transport` | 未设 | 继承 | 场景组合先应用，随后应用单项覆盖。 |
| 定位模式 · `setLocationMode` | `Hight_Accuracy` / `Battery_Saving` / `Device_Sensors` / `Fuzzy_Locating` | 未设 | Hight_Accuracy | 同时设置 GNSS 和优先级，请查看客户端回读。 |
| 首次返回策略 · `setFirstLocType` | `SPEED_IN_FIRST_LOC` / `ACCURACY_IN_FIRST_LOC` | SPEED_IN_FIRST_LOC | ACCURACY_IN_FIRST_LOC | 只影响首点，与定位模式独立。 |
| SDK 单次定位 · `setOnceLocation` | 开 / 关 | false | true / false | 供应商单次开关。宿主订阅独立决定交付和取消。 |
| 扫描间隔 · `setScanSpan` | 0–2147483647 ms | 1000 | 继承 | 9.7.0 将小于 1000 毫秒的值修正至 1000。单次仍在一次有效定位后结束。 |
| 启用 GNSS · `setOpenGnss / setOpenGps` | 开 / 关 | false | true | 依赖权限、硬件和现场信号。 |
| 有效 GNSS 每秒回报 · `setLocationNotify` | 开 / 关 | false | 继承 / true | 仅启用 GNSS 且取得有效卫星定位时生效。 |
| SDK 网络超时 · `setTimeOut` | 1–2147483647 ms | 12000 | 继承 | 供应商网络超时。订阅的首点期限独立计时。 |
| Wi-Fi 缓存有效期 · `setWifiCacheTimeOut` | 10000–2147483647 ms | 2147483647 | 继承 | 网络定位使用，setter 忽略小于 10000 毫秒的值。 |
| 返回地址 · `setIsNeedAddress / setAddrType` | 开 / 关 | false | 继承 | 回包地址取决于供应商结果和网络服务。 |
| 位置描述 · `setIsNeedLocationDescribe / setSema` | 开 / 关 | false | 继承 | 百度回包有语义描述时返回。 |
| 附近兴趣点 · `setIsNeedLocationPoiList` | 开 / 关 | false | 继承 | 百度回包有附近兴趣点时返回。 |
| 兴趣点区域 · `setSema / isNeedPoiRegion` | 开 / 关 | false | 继承 | setSema 的三个独立参数之一。 |
| 常规语义信息 · `setSema / isNeedRegular` | 开 / 关 | false | 继承 | 语义标志。SDK 没有公开独立的结果读取接口。 |
| 新版逆地理数据 · `setNeedNewVersionRgc` | 开 / 关 | true | 继承 | 适用于需要返回地址的请求。 |
| 设备方向信息 · `setNeedDeviceDirect` | 开 / 关 | false | 继承 | 供应商方向数据取决于传感器及模式。 |
| 附加海拔 · `setIsNeedAltitude` | 开 / 关 | false | 继承 | 请求附加海拔。有实际观测时返回。 |
| 北斗模式 · `setIsEnableBeidouMode` | 开 / 关 | false | 继承 | 依赖支持北斗的接收机及可见卫星。 |
| 仅北斗 · `setOnlyBeidou` | 开 / 关 | false | 继承 | 与北斗模式独立，依赖硬件支持。 |
| 旧版定位优先级 · `setPriority` | `1` / `3` | 1 | 模式联动 (1) | 旧 setter 接受 1 或 3。纯卫星的 2 与模糊模式的 4 通过定位模式产生。 |
| 自动通知模式 · `setOpenAutoNotifyMode` | 开 / 关 | false | 继承 | 开启 SDK 自动通知，初始最长间隔 180000 毫秒、灵敏度高。 |
| 自动通知最短间隔 · `autoNotifyMinTimeInterval` | 0–2147482647 ms | 0 | 继承 | 仅用于自动通知，最长间隔应大于最短间隔。 |
| 自动通知最短距离 · `autoNotifyMinDistance` | 0–2147483647 m | 0 | 继承 | 仅用于自动通知。 |
| 自动通知灵敏度 · `autoNotifyLocSensitivity` | `0.5` / `0.3` / `0.1` | 0.5 | 继承 | 仅用于自动通知，高 0.5、中 0.3、低 0.1。 |
| 自动通知最长间隔 · `autoNotifyMaxInterval` | 10000–2147483647 ms | 0 | 继承 | 未显式关闭时，正数可开启自动通知；显式关闭优先于保留的间隔值。 |
| 允许 SDK 缓存 · `setEnableCache` | 开 / 关 | true | 继承 | 与旧定位缓存字段独立，线上旧包无此开关。 |
| 禁用旧版定位缓存 · `disableCache` | 开 / 关 | true | 继承 | 旧 disableCache 标志，新版同时公开独立的 enableCache。 |
| 系统网络定位回退 · `setEnableSystemNetworkFallback` | 开 / 关 | true | 继承 | 系统网络定位回退。旧包没有同名开关。 |
| 允许模拟 GNSS · `setEnableSimulateGnss / setEnableSimulateGps` | 开 / 关 | false | false | 仅在有可用模拟 GNSS 输入时影响取点。 |
| 忽略缓存异常 · `SetIgnoreCacheException` | 开 / 关 | true | 继承 | 供应商异常处理。 |
| 忽略服务进程退出 · `setIgnoreKillProcess` | 开 / 关 | true | 继承 | 作用于停止服务时的百度独立进程。 |
| SDK 定位状态标志 · `setLocStatus / locLegalStatus` | 开 / 关 | true | 继承 | setter 将开编码为 1、关编码为 −2。宿主隐私同意另行管理。 |
| 使用全球服务地址 · `setForceGlobalUrl` | 开 / 关 | false | 继承 | 影响 SDK 网络服务地址，宿主坐标约定独立。 |
| 产品标识 · `setProdName` | 非空文本，最多 64 个 UTF-16 单元 | SDK6.0 | 继承 | SDK 请求的 `prod` 产品标识，不是应用显示名称。 |
| 服务名称（旧接口） · `setServiceName` | 非空文本 | com.baidu.location.service_v2.9 | 继承 | 官方已废弃；9.7.0 仍可设置和读回，当前运行链路的实际作用未验证。 |
| HTTP 代理主机 · `setProxy / mProxyHost` | 可选私密文本 | 未设 | 继承 | 需要可达的代理及端口。输入脱敏。 |
| HTTP 代理端口 · `setProxy / mProxyPort` | 1–65535 port | -1 | 继承 | 需要同时配置 HTTP 代理主机。 |
| 代理用户名 · `setHttpProxyUsernameAndPassword / mUsername` | 可选私密文本 | 未设 | 继承 | 仅认证代理需要。输入脱敏。 |
| 代理密码 · `setHttpProxyUsernameAndPassword / mPassword` | 可选私密文本 | 未设 | 继承 | 仅认证代理需要。输入脱敏。 |
| 尝试高精度室内定位 · `startIndoorMode / stopIndoorMode` | 开 / 关 | false | 继承 | Location_All 9.7.0。发起室内请求后，需结合建筑与楼层回包判断覆盖。 |
| 坐标系 · `setCoorType` | GCJ‑02 / BD‑09LL。境外见进程策略 | gcj02 | gcj02 | 宿主进程级，一处选定，同时约束地图与定位。 |

9.6.6.1 的扫描间隔构造值为 0，调用 `setScanSpan(0)` 也保留 0。9.7.0 的构造值为 1000，setter 把 0 修正为 1000。初始单次仍向 SDK 设置单次标志，首个有效回包后关闭订阅。定位模式构造器未写入枚举名，底层字段为 priority=1、openGnss=false。显式设置高精度会同步改写这两个字段。选项中的场景预设先于单项覆盖，进程坐标系最后统一。setSema 同时设置位置描述、POI 区域和常规语义开关，Puntivia 保留该次未修改的其余位。当前版的全球服务地址、仅北斗、enableCache 和系统网络回退在旧包中缺少对应 setter。两版余下共有构造字段的默认值一致。

`LocationClient` 还公开前台通知服务、WebView 辅助定位、主动离线取点、热点查询、VDR、外部点输入、距离提醒和坐标工具。这些是单独的操作与生命周期。普通定位配置不隐式发通知、绑定 WebView 或注入设备点。`setAgreePrivacy` 和凭据随宿主时序提供。

## iOS 2.1.4

持续定位不写入位移阈值，BMKLocationKit 2.1.4 管理器默认读回 −1。宿主可在持续配置显式传 5 米，移除覆盖后下一管理器回到 SDK 默认。独立单次没有位移入参。加入持续请求的单次沿用正在工作的管理器配置。系统可以合并静置时的更新。 [Core Location 距离过滤](https://developer.apple.com/documentation/corelocation/cllocationmanager/distancefilter)

| 参数与公开 API | 可设值及单位 | SDK 默认 | 初始值（单次 / 持续） | 适用条件 |
| --- | --- | --- | --- | --- |
| 目标水平精度 · `desiredAccuracy` | `navigation` / `best` / `10` / `100` / `1000` / `3000` / `reduced` | best | 继承 | 界面对应七个官方常量；原生 API 另兼容正数米透传，不构成额外官方枚举。 |
| 最小位移 · `distanceFilter` | -1–2147483647 m | -1 | 不适用 / 继承 | 最小位移米数，−1 表示不按距离过滤。系统可能合并更新。 |
| 朝向变化阈值 · `headingFilter` | -1–360 ° | 1 | 继承 | 角度，−1 返回所有方向变化。需方向订阅及支持的硬件。 |
| 活动类型 · `activityType` | `other` / `automotive` / `fitness` / `otherNavigation` / `airborne` | automotive | CLActivityTypeOther | 影响系统对运动和能耗的判断。 |
| 允许自动暂停 · `pausesLocationUpdatesAutomatically` | 开 / 关 | false | 继承 | 官方属性为 BOOL。原生 API 的 `system` 兼容值读取 Core Location 默认布尔值，不是第三个 SDK 选项。 |
| 允许后台更新 · `allowsBackgroundLocationUpdates` | 开 / 关 | false | 继承 | 需宿主声明后台定位模式、授权并管理相应生命周期。 |
| 后台定位指示器 · `showsBackgroundLocationIndicator` | 开 / 关 | false | 继承 | 需后台更新及始终授权。 |
| SDK 单次定位超时 · `locationTimeout` | 2–2147483647 s | 10 | 继承 / 不适用 | 仅单次，最短 2 秒。从定位授权已明确后开始。 |
| SDK 单次逆地理超时 · `reGeocodeTimeout` | 2–2147483647 s | 10 | 继承 / 不适用 | 仅单次请求地址时适用，最短 2 秒。 |
| 持续定位返回地址 · `locatingWithReGeocode` | 开 / 关 | true | 不适用 / false | 仅持续定位。地址依赖网络结果。 |
| 新版逆地理数据 · `isNeedNewVersionReGeocode` | 开 / 关 | true | 继承 | 适用于请求逆地理数据时。 |
| 单次定位请求地址 · `requestLocationWithReGeocode` | 开 / 关 | 调用必填 | 调用入参 false / 不适用 | 单次调用必填参数。未显式配置时由 Puntivia 传关。 |
| 单次定位请求网络状态 · `withNetworkState` | 开 / 关 | 调用必填 | 调用入参 false / 不适用 | 单次参数。返回的网络状态与位置来源分别记录。 |
| 供应商用户标识 · `userID` | 可选私密文本 | 未公开 | 继承 | 可选，回读脱敏。供应商未发布默认值。 |
| 尝试高精度室内定位 · `tryIndoorLocation / stopIndoorLocation` | 开 / 关 | false | 继承 | 需要真机室内包、蓝牙授权及供应商已采集的建筑。 |
| 方向校准界面 · `BMKLocationManagerShouldDisplayHeadingCalibration` | 开 / 关 | 未公开 | 继承 | 设定后在系统需要方向校准时由代理返回。 |
| 坐标系 · `coordinateType` | GCJ‑02 / BD‑09LL。境外见进程策略 | GCJ‑02 | GCJ‑02 | 下次进程初始化。地理坐标与地图共用。 |

单次用 `requestLocationWithReGeocode:withNetworkState:completionBlock:`，持续用 `startUpdatingLocation`。单次两个布尔参数必须显式传入，选择 SDK 默认时由适配器传 false。只有回包实际携带时才有地址、楼层、建筑或网络状态。网络接入状态与定位来源分别读取。iOS 当前 SDK 只标识系统或其他提供方，未给出 Wi‑Fi / 蜂窝 / GNSS 细分和卫星数。磁航向校准、系统精确授权与展示后台指示器分别处理。定位代理由运行时管理，临时精确授权与始终授权由宿主按用途决定。[百度 iOS 持续定位](https://lbsyun.baidu.com/docs/ios?title=ios-locsdk/guide/get-location/always)

## 现场解释与恢复

Android 的 `onLocDiagnosticMessage` 保留自身接收时刻、定位类型、诊断类型和原文。Inspector 可对照原始码、采样与接收时刻、水平精度、供应商延迟与处理原因。160 是该版本公开的模糊定位成功类型，161 是网络定位成功类型。解码后保留原始码。来源另取实际回包字段，水平精度另读半径，系统精确或大致授权也单独记录。`getNetworkLocationType()` 的 `wf`、`cl`、`ll` 分别按供应商标为 Wi-Fi、基站和 GNSS。码 160 的子来源与精度也照实展示，设备实际使用的传感器链路及真实误差需单独验证。SDK 无新回包时计数保持。重发旧点只增加收到计数。新粗定位可以增加采用计数。iOS 回包未提供对应的 SDK 延迟字段。[百度回包字段](https://mapopen-pub-androidsdk.cdn.bcebos.com/location/doc/v9.4.0/com/baidu/location/BDLocation.html) · [百度 Android 失败诊断](https://lbsyun.baidu.com/docs/android?title=android-locsdk/guide/addition-func/error-code)

Puntivia 初始恢复策略是被动观察。选择 Android `REQUEST_AND_RESTART` 后，持续请求每 5 秒检查一次。连续 15 秒没有采用新点时主动请求一次，此后每个检查周期可再次请求。达到 45 秒时重建供应商客户端并沿用订阅期限，时间线标记 `recoveryRequest` 和 `recoveryRestart`。首点超时、单个 watch 的 stale/recovered 通知和此策略相互独立。室内信号弱、系统休眠和移动网络延迟都可能造成沉默，自动重建会重置供应商采集过程，所以仅在宿主明确启用时执行。

Android 完整包提供 libindoor 与 `startIndoorMode`。打开选项后先等有效回包提供楼层，再请求高精度室内模式并记录 SDK 是否接收。iOS 标准 SDK 继续支持 iOS 15。真机室内变体使用官方 2.1.4 室内二进制、CoreBluetooth、CoreMotion、AdSupport 及 ZipArchive 2.6.0，最低 iOS 15.5。Apple Silicon 模拟器使用标准 SDK。宿主须提供蓝牙用途并授权，再显式请求室内定位。iOS 接口仅确认已发起调用。记录建筑和楼层的现场观测后，仍需已知参考点才能判断实际定位误差。选择室内变体也会替换普通定位所用的设备二进制，需在同一宿主回归日常取点。标准包和室内包应分别验证实际移动。两种包的楼层观测均不能单独证明高精度模式生效。[Android 室内定位](https://lbsyun.baidu.com/docs/android?title=android-locsdk/guide/get-location/indoors) · [iOS 室内定位](https://lbsyun.baidu.com/docs/ios?title=ios-locsdk/guide/get-location/indoors) · [ZipArchive 2.6.0](https://github.com/ZipArchive/ZipArchive/tree/2.6.0)

境外 WGS‑84 通过覆盖范围校验后，以原值交给百度地图的标记、相机及参考范围，不套用国内偏移转换。国内的外部 WGS‑84 输入仍需显式转换到当前国内坐标系。区域与坐标标记不符时拒绝使用，不伪装成另一种坐标系。[Android 坐标规则](https://lbsyun.baidu.com/docs/android?title=androidsdk/guide/tool/coordinate) · [iOS 坐标规则](https://lbs.baidu.com/docs/ios?title=iossdk/guide/tool/coordinate)
