# Puntivia 视觉设计系统

**光学图志 · Optical Atlas**

一台有地图册气质的光学测绘仪。版本与评审进度见 `system.json`。以工具首页为构图参照，整册明暗外观、强调色与页面组合进入评审。双端原生已接入四个页签、宿主入口与子任务的视觉规则。图册按页区分专用构图、共享面板和宿主状态。各状态的实机效果仍待核对。

## 当前交付

正式手册的可视化入口是 `.build/design-handbook/index.html`，可直接在浏览器离线打开。规则、组件与逐页面效果在同一入口查看；示例内容不代表真实设备读数。

打开后从工具首页出发。建议依次查看定位参数的待应用与下次启动、行程详情中的供应商里程与原始折线、请求详情中的轨迹回看与采样不足、历史与无坐标记录、地图等待与选点、离线下载、权限撤回。切换明暗和平台时可保留页面，比较相同任务的不同表达。

当前图册包括 **144 个页面及子状态、346 个状态视图**，覆盖 Android 49 个与 iOS 44 个原生页面枚举，以及地图上下文、抽屉和确认框。切换平台、状态、宽度、文字大小、明暗和主题色可核对构图理由、必须保持的关系和允许变化的范围。示例数据用于视觉核对，功能与设备验收仍以实际产品为准。详见[逐页维护](pages/README.md)。

同一 HTML 的“玻璃样板”入口（`#glass`）提供参考 Fluvetro 的深浅底栏、实时背景折射、按压与拖动透镜、三种受控背景和实底对照。逐页图册已将同一配方用于底栏、地图浮动控件、搜索入口与重要任务切换；读数、表单、列表和长抽屉使用稳定衬底。Android 可选用 Fluvetro 为普通页面和地图底栏取景。默认构建及取景不可用时使用实底。iOS 按系统版本与透明度偏好选用材质。其余位置以[平台映射](implementation/platforms.md)为准。采用范围与理由见[液态玻璃的使用边界](components/glass-placement.md)，配方与来源见 [glass-optics.json](tokens/glass-optics.json)。

- [设计原则](foundations/intent.md)：视觉语言与功能边界。
- [配色与强调](foundations/accents.md)：工具首页与定位参数的完整深浅页面、配方与评审范围。
- [设计变量](tokens/optical-atlas.tokens.json)：颜色、尺寸、时间和材料参数。
- [页面覆盖](patterns/coverage.json)：原生枚举与地图上下文的对应关系。
- [逐页面源与维护方式](pages/README.md)：完整页面、状态、代码依据与退役规则。
- [平台映射](implementation/platforms.md)、[验收与维护](implementation/validation.md)：原生实现与视觉差异的处理。

## 生成与检查

需要 Python 3.10 或更高版本，以及 Node.js 24 或更高版本与 npm。构建器读取设计源和原生页面定义，不修改应用实现。

```sh
python3 -m venv .build/design-handbook-tools
.build/design-handbook-tools/bin/python -m pip install -r design/handbook/requirements.txt
python3 design/handbook/dependencies.py
.build/design-handbook-tools/bin/python design/handbook/build.py --check
.build/design-handbook-tools/bin/python design/handbook/build.py
```

浏览器依赖通过锁文件安装在 `.build/design-handbook-webdeps/`，仅用于手册构建。html2canvas-pro 在内存中采样当前手册内容；不会生成或保存页面截图。生成的 HTML 内置采样器与光学程序，离线浏览不需要网络。

## 一套持续维护的依据

| 内容 | 权威来源 |
| --- | --- |
| 意图、组件语义、适配条件 | 本目录 Markdown |
| 可度量的设计值 | `tokens/optical-atlas.tokens.json` |
| 逐页面内容、状态、设计关系与来源 | `pages/` |
| 渲染与共享组件 | `handbook/` |
| 实际使用的字体与图标 | `assets/`，许可见 [素材说明](assets/README.md) |
| 当前可浏览结果 | `.build/design-handbook/`，可重建，不加入 Git |

采纳新的设计细节时，同步修改规范、变量或页面源。运行数据、文案长度、SDK 地图与平台字体差异按页面的适配条件处理。实现偏差不自动升级为规范。

版本号说明当前依据，不创建旧版本副本。持续维护当前 HTML 及必需资源，不维护 PDF、截图或 ZIP 图册。**已贴给用户确认的当轮评审图保留到用户查看并明确反馈，在处理下一轮时清理并按需替换；未交付的测试图用后即删。** 具体保留位置与状态见[评审图的保留](implementation/validation.md)。文本历史由 Git 管理，不将可再生的大文件加入历史。

源目录不保存调查记录、聊天记录、机器路径、凭据或临时测试输出。
