# Puntivia 视觉设计系统

**光学图志 · Optical Atlas · 1.0.0**

一台有地图册气质的光学测绘仪。地图册提供阅读节奏，仪器提供精确的信息关系，玉色玻璃与香槟色光提供空间和触感。

本手册是视觉重构的设计依据。光学图志的总体方向已确认；本版扩展的组件、浅色外观和页面范式为完整设计提案，等待视觉评审。原生应用尚未按本系统迁移，本文不表示已完成设备验收。

## 阅读入口

- 先读 [设计原则](foundations/intent.md)，理解自由度与必须保留的功能事实。
- 查精确值： [设计变量](tokens/optical-atlas.tokens.json)。查所有页面： [覆盖索引](patterns/coverage.json)。
- 查实现与验收： [平台映射](implementation/platforms.md)、[验收与维护](implementation/validation.md)。
- 查看效果：生成后打开仓库根目录下 `.build/design-handbook/index.html`，无需服务器或网络。
- 方向参考保存在 [references](references/README.md)。地图背景仅为概念环境，不规定 SDK 底图的颜色与绘制方式。

## 生成与检查

需要 Python 3.10 或更高版本。构建器只读取本目录及已有的字体资源，不修改应用代码。

```sh
python3 -m venv .build/design-handbook-tools
.build/design-handbook-tools/bin/python -m pip install -r design/handbook/requirements.txt
.build/design-handbook-tools/bin/python design/handbook/build.py --check
.build/design-handbook-tools/bin/python design/handbook/build.py
```

HTML、设计变量 CSS、离线包输出到 `.build/design-handbook/`。PDF 可从手册的打印入口保存；支持通过 `--pdf` 调用本机 Chrome/Chromium 输出同内容的 PDF。打印前会固定静态样例，浏览版继续保留状态切换。

```sh
.build/design-handbook-tools/bin/python design/handbook/build.py --pdf
```

## 维护边界

| 内容 | 权威来源 | 使用方式 |
| --- | --- | --- |
| 原则、使用条件、语义、构图和验收要求 | 本目录 Markdown | 按职责修改对应章节 |
| 可度量的颜色、尺寸、时间与材料参数 | `tokens/optical-atlas.tokens.json` | 使用语义名称，避免页面私有数值 |
| 页面映射与完整性 | `patterns/coverage.json` | 每个原生页面枚举都有明确归属，另列地图上下文 |
| 视觉呈现 | `handbook/`、`assets/` | 示例读取同一套变量，展示本规范的组合方式 |
| 方向参照与后续确认基准 | `references/` | 保留来源、确认范围与版本，明确尚未验收的部分 |
| HTML、PDF、ZIP | `.build/design-handbook/` | 可重复生成的交付文件，不加入 Git |

MD 规定意图和使用条件，JSON 规定数值。若示例与二者不一致，应修复示例或显式修订规范，不能以截图覆盖功能语义。素材许可见 [素材说明](assets/README.md)。

## 使用到原生项目

每个待重构场景先匹配页面范式，再选择组件和材料，最后映射到两端实现。业务与权限生命周期沿用现有契约。超出当前布局的构图变化可以提出，但必须说明阅读焦点、空间关系或审美上的目的；实质流程变化要单独评审。

本目录是产品规范，不保存调查记录、聊天记录、机器路径、凭据或临时测试输出。
