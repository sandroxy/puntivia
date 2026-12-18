# 原生地图

Android 的地图、检索和工具组件为 9.0.0，iOS 基础地图、检索和工具组件为 8.0.0.1。地图使用当前进程选定的坐标系。组件初始化前须已有宿主隐私同意和本平台 AK。显示地图、独立检索与管理离线底图可以单独使用，无须开设备定位。

| 能力 | Android | iOS |
| --- | --- | --- |
| 底图就绪、空白点击、地点、对象 | `PuntiviaMap.Listener` | `onReady / onPlace / onObject / onTap` |
| 命名对象增改删 | `map.objects` | `putObject / removeObject / objectIdentifiers` |
| 手势、路况、建筑与室内地图 | `map.layers` | `setLayer / layerEnabled / indoorFloor / switchFloor` |
| 原生高级绘制 | `map.rendering / objects.putProviderObject` | `setHeatmap / putProviderOverlay / setDrawFrame` |
| 点聚合 | `PointClusters.Index / group` | `PointClusters.Index / group` |
| 地点、区域、地址、路线、短链 | `PuntiviaSearch.submit(MapQueries.…)` | `PuntiviaSearch.submit(MapQueries.…)` |
| 离线底图目录与本地包 | `OfflineMaps` | `OfflineMaps` |
| 距离、面积、包含、最近点、收藏、外部地图 | `MapUtilities` | `MapUtilities` |

## 地图与图层

Android 可在构造时传 `BaiduMapOptions` 并选择 `SurfaceKind.STANDARD / TEXTURE`。传入启动中心、缩放的构造方法也可同时指定容器，省略时沿用 `STANDARD`。每个容器沿用自己的原生生命周期。`configureAccessKey` 只允许在首次地图或检索初始化前设置进程级地图 AK，不写入诊断。两端支持 `Basemap.BLANK / .blank`，并分别提供背景色、加载图片、城市热力、原生路况颜色、原生定位层和自定义粒子参数。供应商定位层与 `setDevicePoint` 的自绘设备点分别控制，输入数据必须符合进程坐标约定。

Android 可用 `setDeviceMarkerView` 把设备点和方向箭头交给专用的 `ImageView` 显示。建议使用居中原尺寸布局，为箭头留出至少 66 dp 的正方形区域。宿主在位置、视野或布局变化时用 `screenPosition` 对准图标中心并控制可见性。地图负责图片和旋转，精度圈仍按地理半径绘制。传入 `null` 恢复地图原生标记。清除定位会清空图标，下次更新位置时复用绑定。关闭地图会释放绑定。

`fit` 可直接按四边留白适配坐标范围，无需先缩放再读回相机计算。iOS 的 `edgePadding` 使用 UIKit 点；Android 的 `Rect` 重载使用原生像素，原有统一边距重载仍使用 dp。留白只用于本次适配，不改写常驻视口设置。

Android 的 `layers` 提供 Logo、指南针、缩放／比例尺控件位置、原生 `UiSettings` 与 POI 类别开关；iOS 提供 `setLogoPosition / setCompass / setScale / setGesture / setPoiCategory`。未指定的配置保持不变。TextureMapView 没有比例尺显隐 getter，`layers.value(SCALE)` 返回空值，不能把写入值当作实读值。Android 位置和视口边距使用原生像素，iOS 使用 UIKit 点。相机状态接口保留目标、缩放、旋转和俯视角，可设置四边留白、缩放范围及地理范围限制。双端都提供屏幕点反查坐标。

双端支持真正的 SDK 批量增删。Android 为 `objects.putProviderObjects / removeAll`；iOS 为 `putProviderAnnotations / putProviderOverlays / removeObjects`。批量替换只影响传入的 ID，未知删除 ID 不改变其他对象。iOS 拒绝把同一原生对象登记给多个 ID，传统标注工厂可返回 `BMKPinAnnotationView`、图片帧动画视图和自定义气泡。显式覆盖物排序继续使用单对象 `putProviderOverlay`。

Android SDK 的批量添加不保证事务性。返回的列表不完整时，Puntivia 移除本批已返回的对象，保留原有命名对象。SDK 若在添加途中抛异常，则没有公开接口取回部分对象句柄，Puntivia 关闭该地图并抛出 `mapClosedAfterBatchFailure`，保留原生异常原因，宿主可重新创建地图。标识或空参数检查失败发生在添加之前，不关闭地图。

Android `MapEvents.Listener` 保留双击坐标、触摸、相机阶段和原因、渲染完成、室内楼宇变化、拖动中的 Marker、MultiPoint 及其点击项、RichView 子控件、建筑动画和热力帧、原生定位层事件。对象事件同时携带命名 ID 与原生对象，没有归属的对象 ID 可以为空。`snapshot` 交付 SDK 的 Bitmap，关闭句柄仅停止回调。`rendering.bounds` 在添加前读取覆盖物边界；绘图回调中可读取当前帧矩阵和地理点的 OpenGL 坐标。

iOS `setEventDelegate` 以弱引用转发原生地图事件，宿主须保留代理。它与既有 Puntivia 事件共存，传统标注和覆盖物视图分别由对象工厂创建。双击、室内切换、相机开始／变化／结束、渲染、标注选中与取消、气泡点击、拖动与 force touch 均遵循 SDK 条件和线程。`setGestureDelegate` 接收独立的手势代理事件。关闭地图后释放代理与渲染入口。

iOS `cloudStyle` 接收在线样式 ID 和本地备用路径，并交付预加载、成功、失败阶段的原生路径和错误。返回值表示 SDK 是否接受调用。SDK 自行执行在线／缓存／本地备用策略，没有下载取消接口。Android 保留原生 `CustomMapStyleCallBack` 的处理返回值。两端均抑制关闭地图后的样式通知。

Android 的 `moveCamera` 关闭动画或 `cameraStatus` 指定零毫秒时，镜头直接就位。若前一次手势引起的地图移动仍在进行，回中、缩放、适配范围和恢复正北等相机操作通过 SDK 的零时长过渡接手，保持下一次双指缩放可用。手势开关和显式指定的动画时长保持不变。

无参数打开保留供应商的初始视野。双端构造器接受可选 `initialCenter` 和 `initialZoom`，在视图挂载前设置。Android 的类型化相机重载在地图引擎采用进程坐标系后才构建原生相机状态；直接传入 SDK `BaiduMapOptions` 时，仍由调用方保证其构造时使用正确的 SDK 坐标约定。启动坐标必须匹配运行时坐标系及覆盖范围，缩放值采用对应平台的有效范围。`positionControls` / `positionControlsAbove` 只调整位置与留白，不改变比例尺开关。传入明确坐标即可一次回中，之后更新设备点与拖动地图各自独立。相机目标、可选缩放和参考圈都由调用者选择。参考半径、设备与选点距离、设备点的估计水平精度分别以米表达。就绪事件来自当前原生视图。切换高精度室内定位、收到设备楼层、选择室内地图展示楼层是三个独立操作。

一个对象 ID 属于一个地图视图。再次提交同一 ID 可更新图形，清除命名对象保留设备点和参考图层。绘制支持标记、线、多边形、圆、弧和文字；更细的样式、3D 模型、原生渲染器可携供应商对象和资源传入。点选底图地点会保留 SDK 给出的名称、可选 ID 和坐标。定位附加 POI、手选地点、逆查附近地点、关键词候选各自保留来源。

聚合按缩放级别和宿主提供的逻辑像素尺寸，在与世界坐标对齐的网格内分组。成员 ID、中心和组 ID 可用于增量绘制。混合坐标系分别分组。跨日期线的点可在同一组，中心在日期线附近。平移不更改分组。绘图线程的回调由供应商调度。关闭地图会释放属于该实例的覆盖物、动画和监听。

点集固定时可在工作线程创建一次 `PointClusters.Index`，缩放变化时重新调用 `group`。索引保存点的投影与稳定排序，重新分组不修改索引。成员或坐标变化时重建索引。地图对象的增删仍在主线程完成。

iOS 路况事件层可单独开关。点中底图时，`BasemapPlace.trafficEventCode` 保留本次点击的非零原生事件码。Android 的圆、弧、文字、棱柱及地面覆盖物按各自的原生点击事件回传对象 ID。Android 的加载网格可传入宿主的图片描述符，传空值恢复默认。

地图上的 `lookupAddress` 异步返回 `PlaceAddress`，保留供应商返回的地址分项和附近地点。`reverseGeocode` 返回同次逆查的地址文本。关闭请求可以取消回调，关闭地图会释放其检索服务。附带地点、按坐标逆查、底图点击和关键词检索各有独立来源。

## 检索与离线底图

`OfflineMaps.hotCities` 读取热门城市，`cityState` 直接查询一个城市的本地状态，没有记录时为空。空间工具增加圆形包含判断；Android 另提供两角点矩形面积。iOS `MapUtilities.convert` 使用地图工具库，支持 GCJ‑02 ↔ BD‑09LL 和 WGS‑84 → BD‑09LL，不改变定位 SDK 转换接口的方向限制。`clearFavorites` 清空供应商收藏，属于显式持久化数据操作。

`MapUtilities` 的外部地图操作调起百度地图客户端，不启动插件内导航。两端提供全景调起；Android 无全景结果回调，iOS 通过异步原生状态报告。iOS 补充新能源和货车路线，以及新能源、货车、摩托车和 AR 步行引导。Android 的 Web 备用开关是进程级设置，省略的开关不改写，另可显式启动 Web 导航。Android 使用应用 Context 共享供应商的调起服务，`finishHandoffs / close` 在最后一个使用者释放时调用原生 `finish`。iOS 取消全景订阅只停止回调，不能撤回已发出的外部调起。宿主须自行提供原生参数要求的坐标、应用返回 Scheme 和平台应用查询声明。

每个检索请求单独持有百度客户实例、回调和首个结果期限。传入正的毫秒数；关闭请求仅取消该请求，关闭检索服务或撤回同意会关闭其余请求。请求成功送出后仍可能收到无结果、地址歧义、网络错误或没有服务权限等原生状态。宿主可读完整的本端请求选项和原始结果。导航规划候选保留距离、时长、分段和路线几何。预览某候选只改变当前地图，没有启动引导会话。

`PuntiviaSearch.routeCoordinatesOf(step)`（Android）和 `routeCoordinates(of:)`（iOS）读取 `MapQueries` 返回路段的几何，结果带当前地图坐标系，不修改 SDK 原始结果。无几何返回空数组。iOS 的 `BMKDrivingRouteSearch` 在 GCJ-02 下的投影路径需要恢复一次被重复转换的坐标偏移；此读取接口处理该差异，起终点节点原本正确的经纬度保持原样。Inspector 使用这套读取方式绘制整条路线，而不是单独移动标记补偿。

Android 的单个地点 UID 和多个 UID 都交付 `PoiDetailSearchResult`。iOS 的 `search.areaOfInterest(at:)` 接收带坐标系的点，按该服务固定的 BD‑09LL 和经度在前的顺序编码。直接提交 `BMKAOISearchOption` 的宿主自行按此格式设置。接口返回的加密边界交给供应商支持的覆盖物绘制。[百度 iOS AOI 检索](https://lbsyun.baidu.com/docs/ios?title=iossdk/guide/search/aoi)

`OfflineMaps.cities / installed` 分别读取供应商城市目录和本地状态。下载、更新、暂停、移除均需提供城市 ID。动作返回值表示 SDK 是否接收，下载进度和完成状态来自后续事件与查询。关闭监听不会删除现有底图。离线定位通过定位模块单独发起。

Android 的 `OfflineMaps` 句柄在主线程创建和关闭。首次打开目录后，同进程的 Puntivia 地图与目录句柄共享底层离线客户端。关闭单个句柄立即解除它的监听，其他句柄仍可读取。新句柄不会收到注册前已经排队的回调。最后一张地图和最后一个目录句柄都关闭后释放底层客户端，撤回隐私同意时同步清理。需要暂停下载请显式调用 `apply(Action.PAUSE, cityId)`。

Android 9.0.0 的热力图引用旧 Android Support 集合。AndroidX 宿主需启用 `android.useAndroidX=true` 和 `android.enableJetifier=true`。地图模块显式提供转换后的集合依赖。iOS 工具库随校验过的基础地图压缩包恢复。

[百度 Android 地图指南](https://lbsyun.baidu.com/docs/android?title=androidsdk/index) · [百度 iOS 地图指南](https://lbsyun.baidu.com/docs/ios?title=iossdk/index)
