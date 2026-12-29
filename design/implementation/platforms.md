# 原生映射

图册从两端 Inspector 的页面枚举、组件、资源和工作流建立参考。每页的“查看真实代码与设计源”列出直接依据，共享控制和字形由构建器统一追踪。

## 对照入口

| 责任 | Android | iOS |
| --- | --- | --- |
| 页面、入口与返回 | InspectorTools、InspectorToolLayout、InspectorToolbarActions | InspectorToolsScreen、InspectorToolsPage、InspectorNavigationBar |
| 配色、操作与标题 | InspectorDisplay、InspectorActionButton、InspectorOptics | InspectorDisplay、InspectorStyle、InspectorPalette、InspectorActionButton |
| 底栏和横向选择 | InspectorDock、对应构建目录的 InspectorGlassOwner | InspectorDock、Fluvetro 的 GlassOptions |
| 地图覆盖层 | InspectorMapActions、InspectorMapReadings、InspectorMapContext | InspectorMapScreen、InspectorMapSheet、InspectorMapReadings |
| 地址与坐标 | InspectorAddressLines、InspectorAddressHeading | InspectorAddress、InspectorAddressHeading、InspectorAddressView |
| 成对输入 | InspectorExchange | InspectorExchange |
| 历史与证据 | InspectorHistoryDetail、历史筛选和记录列表 | InspectorHistoryPage、InspectorHistoryDetail |
| 后台定位与时间读数 | InspectorBackgroundPage、InspectorBackgroundStrip、InspectorBackgroundTimeline | InspectorBackgroundPage、InspectorBackgroundStrip、InspectorBackgroundTimeline |
| 任务与记录时段 | InspectorBackgroundDetail、InspectorBackgroundSnapshot、InspectorBackgroundDistribution、InspectorReportSheet | InspectorBackgroundDetail、InspectorBackgroundSnapshot、InspectorBackgroundDistribution、InspectorReportSheet |
| 当前任务 | InspectorTaskChooser、InspectorTaskMenu | InspectorTaskChooser、InspectorTaskMenu |
| 记录与找回 | InspectorRecordingScreen、InspectorRecordingReturn、InspectorReceiptScale | InspectorRecordingScreen、InspectorRecordingReturn、InspectorReceiptScale |
| 轨迹库与时间分布 | InspectorRecordingLibrary、InspectorRecordingMarks、InspectorRecordingPreview | InspectorRecordingLibrary、InspectorRecordingMarks、InspectorRecordingPreview |
| 文案、图形与字体 | res/values、res/values-zh、res/drawable | Resources 下的本地化资源与 Type 目录 |

## 共同要求

底栏和页内条使用不同的松手策略。切换外观、主题和页面后重新核对选中项和颜色。按钮圆角、作用范围、页面标题、数据身份和不可用原因跨端一致。Android 普通回退路径保留原有功能和布局。

平台差异按条件体现。定位参数、室内能力、样例、权限与系统弹窗遵从实际代码。原生符号字重、字体回退、系统开关、输入框、弹层边缘、键盘避让和安全区允许保留平台特征。

## HTML 的边界

图册显示简体中文，示意值只用于排版。平台选择控制字段和状态范围。结构线、叠层、控件分工、地点与坐标关系可以直接比较。长内容在浏览器中完整铺开。SDK 底图、原生光学、传感器、连续定位、权限、持久化、下载、导航和系统返回需要在运行宿主中核验。
