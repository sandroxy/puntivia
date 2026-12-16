# Android 与 iOS 的实现映射

四个页签、独立入口与嵌入入口共用视觉规则。工具首页保留六组十三个入口。页面可通过专用构图、共享组件或现有页面内的状态呈现。逐页图册中的“待真机评审”保留到对应场景完成设备核对。

| 规范对象 | Android 入口 | iOS 入口 | 映射要求 |
| --- | --- | --- | --- |
| 色彩与外观 | InspectorPalette、InspectorDisplay、InspectorViews | InspectorPalette、InspectorDisplay、InspectorStyle | 使用语义角色，保留宿主与用户覆盖 |
| 操作按钮 | InspectorActionButton、InspectorToolbarActions | InspectorActionButton、InspectorNavigationBar | 同一动作层级、状态与触达 |
| 输入与选择 | InspectorInputField、InspectorChoiceField、InspectorParameterEditor | InspectorInputField、InspectorChoiceField、InspectorParameterSheet | 保留草稿确认与字段校验 |
| 面板与导航 | InspectorToolSurface、InspectorSheet、InspectorDialog | InspectorReadingView、InspectorMapSheet、InspectorNavigationBar | 表面分层与行为分别验证 |
| 工具目录 | InspectorTaskMenu、InspectorOptics | InspectorTaskMenu、InspectorOptics | 保留独立和嵌入两种导航语义 |
| 底栏 | InspectorDock、InspectorDockOwner | InspectorDock | 从当前项拖动预览，在栏内释放才提交，取消时回到原项 |
| 配置与差异 | InspectorSettings、InspectorMapSettings | InspectorConfigurationPage、InspectorMapSettingsPage | 按字段对齐生效值、草稿和下次启动值，保留敏感字段遮罩 |
| 地点与路线 | InspectorPlaceTools、InspectorMapLab、InspectorRouteCards | InspectorPlaceSearch、InspectorMapLabPage、InspectorRouteViews | 保留候选顺序、起终点与路段关系，选择与预览分别反馈 |
| 绘制和星标 | InspectorDrawing、InspectorOptics | InspectorDrawingList、InspectorStarsPage、InspectorOptics | 形状刻印只表示对象种类，坐标与量测仍从真实对象读取 |
| 监测和资源 | InspectorGeofencePage、InspectorBackgroundPage、InspectorOfflinePage | InspectorGeofencePage、InspectorBackgroundPage、InspectorOfflinePage | 任务摘要、事件和下载状态各自表达 |
| 设置、样例和宿主 | InspectorTools、InspectorCapabilitySamples | InspectorToolsPage、InspectorCapabilitySamples | 偏好先行，授权与实际状态分离，样例保留原生错误 |
| 地图操作 | InspectorMapActions | InspectorMapActions | 检索与地图配置留在地图导航栈，缩放让位给编辑和可用视野 |
| 坐标系面板 | InspectorTools | InspectorCoordinateFace | 区分当前坐标、草稿与启动偏好 |
| 历史与回看 | InspectorLogEntry、InspectorTrackPlayer | InspectorLogEntry、InspectorTrackPlayer | 保持时间线连续，区分原始采样与回放插值 |
| 设备位置 | InspectorReticle、PuntiviaInspectorActivity | InspectorReticle、InspectorMapScreen | 在地图上按投影定位，不截获手势 |
| 图标与字体 | inspector 资源与 assets/type | InspectorAssets 与 Resources/Type | 相同语义、完整字形与许可 |

以上名称是当前源代码的对照入口，实际模块边界可按责任调整；不得为了复用视觉组件把业务任务所有权移动到视图中。

## 单位、字体与材料

JSON 的 dimension 使用 px 作为跨工具逻辑设计单位。原生布局映射为 dp/pt，字体映射为 sp/pt，不把屏幕物理像素直接当作逻辑尺寸。细线按设备像素栅格校准。

字体要检查中文覆盖、基线、数字宽度和缩放。实际中文标题字体与手册不同必须说明。材料按最终视觉效果校准；模糊半径、阴影参数与颜色插值不可机械复制 CSS 后宣称两端一致。

系统权限、系统警告框、导航手势和安全区尊重平台能力。应用自有层使用共同视觉语言。Android 地图渲染层与 iOS 地图容器是否支持正确的背景采样须在实际宿主验证，失败时采用规定的实底方案。

## 跨页面核对

从工具目录进入定位参数，检查读数、输入和差异。切到历史或围栏记录，检查多行描述的相邻时间线在同一轴上连接，首尾止于节点。普通进度事件使用中性色，错误使用错误色，末项只代表顺序。

在工具页从当前选中项横拖到设置，移到底栏上方松手，确认仍停留在工具。趁镜片回弹立即从工具再次拖动，在设置项内松手，应只切换一次。反向拖回工具，检查滚动位置与草稿。Android 普通底栏与玻璃底栏共用释放范围，边缘保留系统触摸容差。

从地图打开检索或配置后原路返回，确认工具页签的草稿和层级未变。检查绘制、紧凑窗口和抽屉展开时的控件让位。手势、真实投影、归属标识、环境光下的读数与连续滚动在设备上单独核对。

## 液态操作层

Android 默认底栏使用不透明渐变与反光边缘。开发构建可按[原生接入指南](../../README.md)启用 Fluvetro，普通页面和地图共用底栏。Android 13 及以上的非受保护窗口可使用百度 TextureMapView 的现有硬件纹理，取景限于同一窗口内底栏下方的可见场景，不取景底栏自身。受保护窗口、运行环境不支持或取景失败时，实底仍须可读可操作。

iOS 26 及以上的底栏、选择透镜和地图浮动控件使用 UIGlassEffect，单行任务切换复用与底栏相同的 UIKit 镜片与手势，开关保留系统动画。玻璃上不叠实色衬底。低版本使用系统材质，降低透明度时使用实底。HTML 的 WebGL 与 DOM 取景只用作光学参考。

Fluvetro 的普通 View 采样不能自动证明 `SurfaceView`、`TextureView`、`WebView` 或 SDK 地图可用。先确认真实承载和合法采样途径，再验证控件范围、归属、可读性与性能；不支持时采用显式实底。关键读数、表单和长详情始终使用不透明材料。

颜色按角色映射：主操作填色与前景、开关、普通操作文字、选择轻衬底与边界、焦点、玻璃选中前景分别取值。主题最终覆盖范围以完整页面评审为准；不能把一个宿主色直接用于所有位置。原生迁移同时处理旧存量偏好与宿主默认来源，规则见配色与强调章节。
