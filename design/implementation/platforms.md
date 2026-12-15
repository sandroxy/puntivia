# Android 与 iOS 的实现映射

双端工具首页保留六组十三个入口。坐标系面板、历史记录行、请求详情中的轨迹回看、地图定位刻度环和底栏可独立核对。逐页图册标明当前实现范围，未覆盖的页面仍需逐项迁移。

| 规范对象 | Android 入口 | iOS 入口 | 映射要求 |
| --- | --- | --- | --- |
| 色彩与外观 | InspectorPalette、InspectorDisplay、InspectorViews | InspectorPalette、InspectorDisplay、InspectorStyle | 使用语义角色，保留宿主与用户覆盖 |
| 操作按钮 | InspectorActionButton、InspectorToolbarActions | InspectorActionButton、InspectorNavigationBar | 同一动作层级、状态与触达 |
| 输入与选择 | InspectorInputField、InspectorChoiceField、InspectorParameterEditor | InspectorInputField、InspectorChoiceField、InspectorParameterSheet | 保留草稿确认与字段校验 |
| 面板与导航 | InspectorToolSurface、InspectorSheet、InspectorDialog | InspectorReadingView、InspectorMapSheet、InspectorNavigationBar | 表面分层与行为分别验证 |
| 工具目录 | InspectorTaskMenu、InspectorOptics | InspectorTaskMenu、InspectorOptics | 保留独立和嵌入两种导航语义 |
| 坐标系面板 | InspectorTools | InspectorCoordinateFace | 区分当前坐标、草稿与启动偏好 |
| 历史与回看 | InspectorLogEntry、InspectorTrackPlayer | InspectorLogEntry、InspectorTrackPlayer | 保持时间线连续，区分原始采样与回放插值 |
| 设备位置 | InspectorReticle、PuntiviaInspectorActivity | InspectorReticle、InspectorMapScreen | 在地图上按投影定位，不截获手势 |
| 图标与字体 | inspector 资源与 assets/type | InspectorAssets 与 Resources/Type | 相同语义、完整字形与许可 |

以上名称是当前源代码的对照入口，实际模块边界可按责任调整；不得为了复用视觉组件把业务任务所有权移动到视图中。

## 单位、字体与材料

JSON 的 dimension 使用 px 作为跨工具逻辑设计单位。原生布局映射为 dp/pt，字体映射为 sp/pt，不把屏幕物理像素直接当作逻辑尺寸。细线按设备像素栅格校准。

字体要检查中文覆盖、基线、数字宽度和缩放。实际中文标题字体与手册不同必须说明。材料按最终视觉效果校准；模糊半径、阴影参数与颜色插值不可机械复制 CSS 后宣称两端一致。

系统权限、系统警告框、导航手势和安全区尊重平台能力。应用自有层使用共同视觉语言。Android 地图渲染层与 iOS 地图容器是否支持正确的背景采样须在实际宿主验证，失败时采用规定的实底方案。

## 重构实施顺序

先建立语义变量与基础材料，再实现动作、输入、面板、导航和读数；随后以参数页、历史详情与地图浮层验证组合，最后覆盖其余页面。每个迁移单元同时核对能力、状态、外观和双端行为。

独立布局测试可验证尺寸和入口。真机需另查手势、地图投影和遮挡、系统材质、环境光下的读数与连续滚动。分别报告构建、模拟器与设备证据。

## 液态操作层

Android 底栏目前使用不透明渐变与反光边缘，不对 SDK 地图取样。Fluvetro 用于校准折射和触感。iOS 26 及以上使用 UIGlassEffect，低版本使用系统材质，降低透明度时使用实底。HTML 的 WebGL 与 DOM 采样器仅用于手册。

Fluvetro 的普通 View 采样不能自动证明 `SurfaceView`、`TextureView`、`WebView` 或 SDK 地图可用。先确认真实承载和合法采样途径，再验证控件范围、归属、可读性与性能；不支持时采用显式实底。关键读数、表单和长详情始终使用不透明材料。

颜色按角色映射：主操作填色与前景、开关、普通操作文字、选择轻衬底与边界、焦点、玻璃选中前景分别取值。主题最终覆盖范围以完整页面评审为准；不能把一个宿主色直接用于所有位置。原生迁移同时处理旧存量偏好与宿主默认来源，规则见配色与强调章节。
