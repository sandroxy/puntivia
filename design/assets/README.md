# 素材与许可

## 字体

- Instrument Serif Regular / Italic 使用项目已有的 `native/ios/Sources/PuntiviaInspector/Resources/Type/` 源文件。构建时复制字体与 OFL 到离线包，不重复维护同一字体。
- Noto Serif SC 来自 Google Fonts 的 `ofl/notoserifsc`，采用 SIL Open Font License 1.1。原许可保存在 `fonts/NotoSerifSC-OFL.txt`。
- `NotoSerifSC-headings.woff2` 是固定字重 400、覆盖本手册固定文字的标题子集。源文件 SHA-256、来源与字符范围保存在 `fonts/source.json`。正文和用户输入采用系统字体。
- 更新标题出现缺字时，从记录的官方来源取得完整字体，校验来源变化后用 FontTools 4.61.1 固定 400 字重并重新生成覆盖全部固定文案的 WOFF2 子集，连同来源信息提交。原生产品使用前另核对完整 UI 固定标题覆盖；不能把此手册子集用于任意地址或用户名称。

## 图标

`icons/` 保存 lucide-static 1.90.0 的实际使用子集，原始来源为 npm 官方包。许可见 `icons/LICENSE`，依照 ISC 条款分发。示例按 24 网格、1.75 描边显示；不用于替换 SDK 归属标识。

页面效果由 HTML 与共享组件直接呈现，本素材目录不保存截图参考图。贴给用户确认的当轮评审图暂存在 Git 忽略目录，收到明确反馈后在下一轮清理；保留规则见[构图评审](../studies/README.md#评审图的保留)。

## 光学程序

`handbook/glass-optics.js`、`glass-surfaces.js` 与 `glass.js` 的光学、运动部分参考 Fluvetro 的固定版本，源修订见 `tokens/glass-optics.json`。原始算法与原生改写的归属、浏览器适配说明保存在 `optics/NOTICE.txt`，Apache-2.0 全文在 `optics/LICENSE.txt`；构建器将这两项一并带入离线手册。独立样板背景由 Canvas 绘制；图册背景由当前 HTML 在内存中采样，不引入图片素材或逐版本导出物。

## 手册 DOM 采样器

[html2canvas-pro](https://github.com/yorickshan/html2canvas-pro) 2.6.6 采用 MIT 许可。版本与完整性由 `handbook/package.json`、`package-lock.json` 固定；`dependencies.py` 将其安装到忽略的构建目录。构建器内联发布包并复制原始 LICENSE 到当前输出。采样、缓存与资源释放由手册自己管理，不用于采集任意网站或原生地图。
