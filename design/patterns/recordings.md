# 主动轨迹记录与轨迹库

在[空间工具](#page/tools)的定位与监测组点[轨迹记录](#page/recording)。手指点下「开始记录」才开启订阅。上方看地图，下方读位置与回包。进入和收起沿用同一张地图，退出后恢复原视野和选中对象。

## 一条记录，三种时间

<!-- sample: recording-live -->

示例从 14:20:00 开始，14:20:35 结束。共采用 17 个位置，另有 2 个回包的采样早于上一条采用的位置。每条刻线按接收时刻落位，不能按采样重新排序。放大和缩小时，三类标记的方向不变。

| 时间 | 在哪里看 | 怎么读 |
| --- | --- | --- |
| 开启时长 | 左侧大数字 | 包含等首点，扣除暂停。示例 35 秒 |
| 起止跨度 | 结束时全程刻线下方 | 包含暂停与中断。另一个[有暂停的例子](#page/recording?state=with-pause)开启 35 秒，跨度 50 秒 |
| 可回看时长 | [回看进度条](#page/track-replay) | 只有可连接的时间区间。示例首末采用点相隔 32 秒 |

[等首点](#page/recording?state=waiting)留空读数。已采用画在上方，未采用向下，异常用叉号。超过可分辨密度时按列合并，计数仍覆盖全部回包。过期提示和[存储预警](#page/recording?state=near-limit)分开。定位请求中断单独进[记录提示](#page/recording-notices)，不能再增加一次异常回包。[存储提醒与定位中断同时发生](#page/recording?state=combined)时，各占一行，共用一个详情入口。

## 看地图，也能离开地图

- 记录线沿用轨迹的连续性判断。起点是空心环，正在采样时用暖橙设备点和可信方向。过期不让旧位置冒充当前。覆盖层、动作和刻线分别使用自己的颜色职责。
- [横屏](#page/recording?state=landscape)将读数面移到右侧。全览避开按钮和面板，拖图或点[全览](#page/recording?state=overview)解除跟随。点跟随按钮重新追踪最新点。
- 收起后从[主地图](#page/map?state=recording-live)、[工具标题](#page/tools?state=active)或[轨迹库](#page/recording-library?state=active)进入同一条任务。微型刻线与原面板共用最近 60 秒，展开时先对齐刻线，再显出读数和按钮。窄处优先留下状态与时长。绘制时让出地图。
- 默认仅前台。[手动暂停](#page/recording?state=paused)和[离开应用后自动暂停](#page/recording?state=background)分别标明原因。回到前台不会自动继续。请求失败重试、暂停后继续均另起一段，不跨越空白画线或计距。

对照[手动暂停后结束](#page/recording?state=with-pause)与[定位中断重试后结束](#page/recording?state=retried)。两者的地图、刻线分布与时长都相同。前者摘要多一次暂停，后者多一条可点开的中断提示。回看到第二段时分别给出恢复原因，原因过长先收去时长，保留进度条两端的时间。

开始前可为本条记录选择[后台继续](#page/recording-scope?state=allowed)。[允许后台](#page/recording?state=continuing)只说明本次记录获准在后台工作。看[含后台的摘要](#page/recording?state=background-saved)时，点蓝带展开对应时段，点全程读数查看全部。结合[后台定位与持续性分析](#background)核对共用的时间轴和双任务入口。

## 从全程回到某一刻

<!-- sample: recording-archive -->

[刚结束的摘要](#page/recording?state=saved)提供新建，回包收在记录管理内。[从轨迹库进入](#page/recording?state=archive)回看和查看回包并列，收起回到原筛选位置。点名称可直接改名。只有库内管理才提供[删除确认](#page/recording-delete)。选择另一条记录不应替换前台任务。

结束时全程刻线展开，真实暂停保留底纹。进入回看时首个可播放点对应的接收刻线交给读针。回看开始后进度按可回看的有效时间走。减少动态效果时直接落到目标状态。图册呈现关键构图，交接时序以双端实际操作为准。

- [同址连续观测](#page/recording?state=stationary)有时间区间，零米也能回看。[孤立点](#page/recording?state=single)不补段，距离未知。只有异常回包可以查证，未收到回包则只保留完成路径。
- [轨迹库](#page/recording-library)左侧用实测坐标缩绘，右侧用名称、时段与开启时长识别。下面的时间刻线保留停顿。列表不启动新地图。记录以标识区分，不能按名字或时段猜测归属。
- [轨迹存储](#page/recording-storage)和普通位置历史独立。保存失败提供重试，意外退出仅展示已写入的部分，嵌入模式明确仅本次会话。在[设置的能力样例](#page/sample-trace)中，SDK 动态轨迹演示合成路径，与主动记录分开。
