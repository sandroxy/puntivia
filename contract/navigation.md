# 应用内步行与骑行导航

[English](navigation-en.md)

可选的原生源码模块。只在需要实际前台引导的宿主中引入。普通地图检索、路线预览、调起外部百度地图和[离线几何](path.md)可继续独立使用。引擎自行算路，不接受普通检索的路线对象、离线折线或外部定位流作为导航结果。

## 使用条件

- 先确认当前应用的授权、服务范围和可用配额。初始化可能联网鉴权，算路及引导可能使用在线服务。费用或权益不明确时不要创建会话。编译通过无法证明账号有权使用。
- 宿主负责隐私决策、前台定位授权、当前界面和应用生命周期。使用同一 `PuntiviaLocation` 和它支持的同一坐标系。只使用真实位置。没有内置账号、语音合成服务、后台投屏或驾车导航。
- [依赖及资源](../DEVELOPMENT.md#optional-walking-and-cycling-navigation)必须成套选择。iOS 导航专版仅支持设备 arm64。模拟器可验证回调判断，不能启动该引擎。

## 会话契约

在主线程或主执行器创建和操作 `NavigationSession`，指定 `walking` 或 `cycling`。同一进程只允许一个活动会话，重复创建报 `navigationBusy`。不要同时直接使用供应商的共享导航管理器。保留实例至关闭，监听器避免强引用宿主。一次会话最多算一条选定路线。

1. 调用 `plan`，提供起终点、是否要备选路线和正的 `timeoutMs`。Android 在这里初始化引擎，iOS 在构造期间初始化。初次等待超时不包含用户选择时间。
2. 单路线等到 `planned`。多路线收到 `choosing` 后，Android 读取 `walkingAlternatives()` 或 `cyclingAlternatives()`，iOS 读取 `alternatives()`。宿主展示原生结果，调用 `selectAlternative` 并传入从零开始的下标和独立超时。只有引擎确认算路成功才会发出 `planned`。
3. 在 `planned` 时注册需要的原生诱导回调。启动前再次检查定位授权。只在 `guiding` 后视为引擎接受了启动请求。当前位置、语音、偏航重算、到达仍需分别观察。
4. Android 先 `createView()` 并挂到宿主窗口，按页面生命周期转发 `resume()`、`pause()`。使用 `setWalkingGuidance` 或 `setCyclingGuidance`，调用 `start(player)`。可空的播放器在供应商调用线程返回宿主真实入队结果。主动 `stop()` 依次通知 `EXIT_REQUESTED` 与 `CLOSED`，原生退出通知才产生 `EXITED`。宿主移除自己挂载的视图。
5. iOS 通过 `setGuidance` 注册弱代理，宿主需持有它。`speech` 转交文本和抢播标志，`onLocationError` 保留原生错误码。使用 `start(in:push:)` 或挂载到已显示视图的 `startLight(in:)`。主动 `stop(timeoutMs:)` 等待原生退出通知或超时。

Android 会在所属 Activity 销毁时释放导航会话，已结束或正在关闭的 Activity 会收到 `inactiveHost`。事件监听器抛出异常时先释放占用，再传回原始异常。iOS 在等待定位权限状态前后检查取消、页面窗口和会话阶段。等待期间取消任务将抛出 `CancellationError`，不会启动引导。宿主放弃会话时仍应显式关闭。重试必须由宿主决定，已关闭的会话不可复用。

`close()` 可重复调用。放弃选线、离开页面、宿主销毁或取消时务必调用。撤回同意会关闭会话。手动关闭不等于收到原生退出事件。关闭后的迟到回调不再推动状态。

## 失败与证据

参数和调用顺序错误在调用点报告。异步失败会通知 `failed` 并关闭会话。先保存失败事件，最后的 `closed` 只说明资源释放。Android 事件记录接收时间（Unix 毫秒）、原生枚举名或失败原因及可用的异常。iOS 使用接收时间 `Date`，原生规划、算路和退出码需结合阶段解释。等待超时没有虚构的供应商错误码。没有自动重试。

真机需按模式分别核对单线、多线、启动、原生退出、主动停止、撤权和重新打开，再核对运动中的位置、诱导和资源释放。禁止向真实设备注入位置。未完成这些检查前只视为开发接入。

[百度 Android 骑行导航](https://lbsyun.baidu.com/docs/android?title=androidsdk/guide/navigation/bikenavi) · [iOS 导航环境](https://lbsyun.baidu.com/docs/ios?title=iossdk/guide/navigation/allocation) · [iOS 多路线](https://lbsyun.baidu.com/docs/ios?title=iossdk/guide/navigation/multipleroutes)
