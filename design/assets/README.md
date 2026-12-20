# 资源与许可

标题字体直接从项目的 `native/ios/Sources/PuntiviaInspector/Resources/Type` 读取。构建时复制 Instrument Serif Regular、Italic、PuntiviaDisplaySC-Regular 与对应的 OFL 许可。正文使用系统字体，读数优先等宽数字。

应用图标从 Android `res/drawable/pv_*.xml` 读取向量路径。少量状态栏符号和通用符号使用 [Lucide](https://lucide.dev/) 的本地 SVG，见 [图标许可](icons/LICENSE)。地图、刻度、工作面和工具页装饰由 HTML、CSS 和 SVG 构成，无地图瓦片或截图。

`handbook/glass-optics.js` 和 `glass-surfaces.js` 使用手册的浏览器光学适配，原始算法及来源保留在 [NOTICE](optics/NOTICE.txt) 与 [Apache-2.0](optics/LICENSE.txt)。`tokens/glass-optics.json` 的修订标识仅记录浏览器移植来源。原生依赖以项目配置为准。

[html2canvas-pro](https://github.com/yorickshan/html2canvas-pro) 的版本和校验值见 `handbook/package.json`、`package-lock.json`。构建器内联脚本并保留 MIT 许可。仅在内存中采样手册页面，不保存图像或读取原生地图。
