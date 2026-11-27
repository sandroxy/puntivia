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

无参数打开保留供应商的初始视野。传入明确坐标即可一次回中，之后更新设备点与拖动地图各自独立。相机目标、可选缩放和参考圈都由调用者选择。参考半径、设备与选点距离、设备点的估计水平精度分别以米表达。就绪事件来自当前原生视图。切换高精度室内定位、收到设备楼层、选择室内地图展示楼层是三个独立操作。

一个对象 ID 属于一个地图视图。再次提交同一 ID 可更新图形，清除命名对象保留设备点和参考图层。绘制支持标记、线、多边形、圆、弧和文字；更细的样式、3D 模型、原生渲染器可携供应商对象和资源传入。点选底图地点会保留 SDK 给出的名称、可选 ID 和坐标。定位附加 POI、手选地点、逆查附近地点、关键词候选各自保留来源。

聚合按缩放级别和宿主提供的逻辑像素尺寸，在与世界坐标对齐的网格内分组。成员 ID、中心和组 ID 可用于增量绘制。混合坐标系分别分组。跨日期线的点可在同一组，中心在日期线附近。平移不更改分组。绘图线程的回调由供应商调度。关闭地图会释放属于该实例的覆盖物、动画和监听。

点集固定时可在工作线程创建一次 `PointClusters.Index`，缩放变化时重新调用 `group`。索引保存点的投影与稳定排序，重新分组不修改索引。成员或坐标变化时重建索引。地图对象的增删仍在主线程完成。

iOS 路况事件层可单独开关。点中底图时，`BasemapPlace.trafficEventCode` 保留本次点击的非零原生事件码。Android 的圆、弧、文字、棱柱及地面覆盖物按各自的原生点击事件回传对象 ID。Android 的加载网格可传入宿主的图片描述符，传空值恢复默认。

地图上的 `lookupAddress` 异步返回 `PlaceAddress`，保留供应商返回的地址分项和附近地点。`reverseGeocode` 返回同次逆查的地址文本。关闭请求可以取消回调，关闭地图会释放其检索服务。附带地点、按坐标逆查、底图点击和关键词检索各有独立来源。

## 检索与离线底图

每个检索请求单独持有百度客户实例、回调和首个结果期限。传入正的毫秒数；关闭请求仅取消该请求，关闭检索服务或撤回同意会关闭其余请求。请求成功送出后仍可能收到无结果、地址歧义、网络错误或没有服务权限等原生状态。宿主可读完整的本端请求选项和原始结果。导航规划候选保留距离、时长、分段和路线几何。预览某候选只改变当前地图，没有启动引导会话。

Android 的单个地点 UID 和多个 UID 都交付 `PoiDetailSearchResult`。iOS 的 `search.areaOfInterest(at:)` 接收带坐标系的点，按该服务固定的 BD‑09LL 和经度在前的顺序编码。直接提交 `BMKAOISearchOption` 的宿主自行按此格式设置。接口返回的加密边界交给供应商支持的覆盖物绘制。[百度 iOS AOI 检索](https://lbsyun.baidu.com/docs/ios?title=iossdk/guide/search/aoi)

`OfflineMaps.cities / installed` 分别读取供应商城市目录和本地状态。下载、更新、暂停、移除均需提供城市 ID。动作返回值表示 SDK 是否接收，下载进度和完成状态来自后续事件与查询。关闭监听不会删除现有底图。离线定位通过定位模块单独发起。

Android 9.0.0 的热力图引用旧 Android Support 集合。AndroidX 宿主需启用 `android.useAndroidX=true` 和 `android.enableJetifier=true`。地图模块显式提供转换后的集合依赖。iOS 工具库随校验过的基础地图压缩包恢复。

[百度 Android 地图指南](https://lbsyun.baidu.com/docs/android?title=androidsdk/index) · [百度 iOS 地图指南](https://lbsyun.baidu.com/docs/ios?title=iossdk/index)
