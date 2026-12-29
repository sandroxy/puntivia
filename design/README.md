# Puntivia 光学图志

[English](README-EN.md) · [系统与原生版本](system.json) · [逐页资料](pages/README.md) · [许可](assets/README.md)

[打开离线手册](build/index.html)。首次使用请先构建。图册与规范手册共用一个入口，可搜索页面、切换平台、状态、主题、外观、宽度和字号。手机上通过目录和“调整预览”切换。

## 使用

- 从 [地图选点](build/index.html#page/map-selected)、[多边形插入](build/index.html#page/map-draw?state=insert)、[路线规划](build/index.html#page/routes)、[定位记录](build/index.html#page/history-record) 或 [设置](build/index.html#page/settings) 查看页面。
- 从 [规范手册](build/index.html#cover) 查看颜色、排版、组件、工作流、原生对应和校验方法。组件取自页面块，说明入口链接回图册。
- 原生代码决定业务与交互。手册使用中文示意数据、离线矢量底图和浏览器材料预览。长页面完整展开，底栏绘在末端。手册不发起定位、下载、上传或产品操作。

从[后台定位](build/index.html#page/background)展开[第一段后台](build/index.html#page/background-detail?state=period-2)，核对[本段回包](build/index.html#page/background-reports?state=period-2)。[持续性分析](build/index.html#background)说明观察范围、缺失证据和[双任务找回](build/index.html#page/current-tasks)。

从[记录中](build/index.html#page/recording?state=live)切换到[全览](build/index.html#page/recording?state=overview)，再对照[结束摘要](build/index.html#page/recording?state=saved)与[轨迹库](build/index.html#page/recording-library)。[记录与轨迹库](build/index.html#recordings)说明开启、全程和回看三种时长，以及中断与暂停的区别。

从[轨迹回看](build/index.html#page/track-replay)进入[相邻点距](build/index.html#page/track-analysis)或[绘线容差](build/index.html#page/track-process?state=tune)。同一组离线示意观测可核对点号、回包和绘线顶点。手册仅演示代表状态，模拟播放不改变设备位置。

## 构建

在仓库根目录使用 Python 3.10 或更新版本、Node.js 和 npm。首次或依赖改变时准备本地依赖。

```sh
python3 -m venv .build/design-handbook-tools
.build/design-handbook-tools/bin/python -m pip install -r design/handbook/requirements.txt
python3 design/handbook/dependencies.py
```

日常校验与生成使用同一组命令。

```sh
.build/design-handbook-tools/bin/python design/handbook/build.py --check
.build/design-handbook-tools/bin/python design/handbook/build.py
```

打开 `design/build/index.html`。离线转移时连同相邻的 `assets` 目录保留。构建产物被 Git 忽略，固定目录只保留当前输出。Markdown、JSON、渲染代码和必要许可随项目维护。无需保存 PDF、截图集、录屏或逐版本导出包。

## 同步

1. 比较原生实现与 `system.json` 对应的原生基线。按 [更新规则](implementation/validation.md) 复核页面、变体、组件和本地化内容。
2. 同步 [覆盖索引](patterns/coverage.json)、页面数据和 [变量](tokens/optical-atlas.tokens.json)。原生版本指向所核对的代码提交。
3. 原生输入发生变化且复核完毕时，运行 `.build/design-handbook-tools/bin/python design/handbook/build.py --accept-source-review` 更新摘要，然后再校验和构建。
4. 打开页面核对渲染。设备证据单列。移除退役入口、关联样例和无用资源，历史可从 Git 查阅。
