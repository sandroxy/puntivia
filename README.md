# Puntivia

Puntivia 基于百度地图开放平台，为移动应用提供统一的前台定位与地图坐标接口。宿主选定一次坐标系，即可用同一种坐标取点、落图和读取地图选点。默认使用 `gcj02`，也支持 `bd09ll`。

[English](README-EN.md)

| 模块 | Android | iOS |
| --- | --- | --- |
| 单次定位、连续定位、取消、首点超时与诊断 | `puntivia-location` | `PuntiviaLocation` |
| 地图视图、定位图层、参考点与地图选点 | `puntivia-map` | `PuntiviaMap` |
| 可选的地图首页与定位调试工具 | `puntivia-inspector` | `PuntiviaInspector` |

目前可通过本地源码接入 Android 7.0（API 24）及以上和 iOS 15 及以上的原生应用。地图模块依赖定位模块的会话与坐标契约。单独使用定位时只需链接定位模块。

## 地图首页与调试入口

宿主可以从设置页、调试面板或任意原生入口打开专项工具。Android 继承 `PuntiviaInspectorActivity` 并从 `provideRuntime()` 返回宿主的定位会话。iOS 展示 `PuntiviaInspectorController(runtime: runtime)`。默认进入工具页，读取当前会话的近期诊断。打开工具不会申请权限或创建定位订阅。

独立地图宿主可在 Android 显式启用 `standaloneMap()`，在 iOS 传入 `InspectorMapHost`。宿主负责隐私决定、系统授权入口和下次启动配置。地图页在同意并取得前台权限后订阅位置；离开地图或切到后台会结束页面自己的订阅。首个新鲜位置会让地图居中一次。之后只更新定位点和精度圈，拖图可自由浏览，点击回中只调整本次视野。点选地图会将所选位置居中一次。展开卡片可分别查看当前位置与所选位置的坐标、地址，复制对应坐标或清除选点。指南针指向地理北方，点按可恢复正北。定位详情按设备实际提供的数据展示来源、室内外状态和卫星信息。

宿主可以直接控制视野、缩放、普通或卫星底图，监听就绪和长按事件；也可以传入外部设备点、精度和目标范围圆。GeoPoint 提供同坐标系间的地表距离。PuntiviaGeocoder 可在没有地图视图和系统定位授权时独立查询地址、行政区划和附近地点，仍须宿主同意和有效 AK。

## 接入顺序

1. 为宿主配置平台对应的百度 AK。Android AK 与安装包名和签名匹配，iOS AK 与 Bundle ID 匹配。
2. 在主线程配置会话。宿主收到用户隐私同意后调用 `setConsent`，需要取设备位置时再申请系统前台定位权限。
3. 用 `locate` 获取单个结果，或用 `watch` 连续接收回调。为请求指定首点等待上限。位置结果包含坐标系、采样时间、接收时间和可用的水平精度。
4. 把结果中的 `GeoPoint` 直接传入地图。地图选点也返回同类型的坐标。离开前台时关闭定位订阅，宿主销毁视图时关闭地图。

宿主可独立读取或订阅系统定位开关与授权精度。连续请求可指定首点后的无样本时限，接收过期与恢复通知。有效的速度（米／秒）、海拔（米）和行进方向（度）随位置返回。

默认仅接受宿主所选的国内坐标系。配置时显式启用 `allowsOverseas` 后，海外定位和地图选点标为 WGS-84。若网络先返回境外 WGS-84 点，插件会在同一请求的期限内继续等候可用位置。到期仍只有境外点时，返回 `coordinateSystemUnavailable`。百度鉴权失败会立即返回原始错误码。网络、SIM 和系统语言不参与坐标系选择。

Android 应用需在最终打包时原样保留 `liblocSDK8b.so`。iOS 消费者需恢复校验过的百度二进制依赖，地图宿主还需打包对应架构的资源。具体配置见[开发指南](DEVELOPMENT.md)。

接口契约见[前台定位与地图坐标](contract/location.md)，模块边界见[架构设计](doc/architecture.md)。双端验收宿主位于 [integrated-plugins](https://github.com/sandroxy/integrated-plugins)。
