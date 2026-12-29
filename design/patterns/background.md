# 后台定位与持续性分析

从[空间工具](#page/tools)进入[后台定位](#page/background)。用户开始一次独立任务后，先看是否仍在运行、最近一次回包何时到达，再看应用切到后台以后发生了什么。若要命名、保存一段行程，请从[主动轨迹记录](#page/recording)开始。

## 同一张读数面，两种时间范围

<!-- sample: background-live -->

大字显示最近接收时刻，毫秒贴着秒数并降低字重。刻线只显示最近 60 秒。蓝带标出应用在后台的时间，即使这段没有回包也照画。采用向上、未采用向下、失败用叉号，累计值覆盖整次任务。密集时只合并同列同类刻线，保持数字独立。

- [尚未开启](#page/background?state=idle)、[等待首包](#page/background?state=waiting)和[定位失败](#page/background?state=failure)分别表达。停止后时间尺固定在最后的观察窗口。
- [系统定位关闭](#page/background?state=services-off)和[撤回隐私同意](#page/background?state=consent-ended)单独标明。只能确认[访问中断](#page/background?state=access)时，不推测具体原因。恢复访问后需手动重新开始。
- [进程中断](#page/background?state=interrupted)只读上次保存的统计。可能还留有更新的回包，停止时间未知，不在新进程里继续绘制旧任务的实时分布。重开应用不会自行恢复定位。
- 入口正文打开[这次任务的定位记录](#page/background-records)。历史任务右侧的波形打开[时段详情](#page/background-detail?state=past)。两条路径均保留原任务范围，独立于全局历史的筛选和页码。

## 从全程展开一个区间

<!-- sample: background-detail -->

[全程](#page/background-detail)保留完整时间轴。示例从 14:20:00 到 14:20:35，后台两段合计 14 秒，共收到 9 条，全程 19 条。点选时间尺或下方同一时段，保留全程作为位置参照，用收放的色带把原区间左右边缘引至局部刻线。详情按打开或刷新时的快照阅读。

[第一段后台](#page/background-detail?state=period-2)持续 10 秒，收到 7 条，其中 5 条采用、2 条未采用。下方统计、[回包追溯](#page/background-reports?state=period-2)和局部回看跟随同一范围。点「全程」清除选择。区间归属使用接收时刻，回看仍按可连接的位置与采样时间播放。停在原地也可以有时间跨度。

| 读数 | 解释 |
| --- | --- |
| 首包前、末包后等待 | 从区间边界量到最近的接收时刻，单独列出 |
| 最长接收间隔 | 用相邻接收时刻计算，跳过手动暂停和明确中断，不推断网络耗时 |
| [没有回包](#page/background-detail?state=silent) | 观察完整才能确认零条，不推断定位失败、断网或处在锁屏状态 |
| [留存不全](#page/background-detail?state=partial) | 用斜纹提示证据不全。全程计数和当前留存分列，不把缺失当静默 |
| [缺少前后台边界](#page/background-detail?state=unknown) | 不猜区间，不拿零填未知时长 |
| [密集切换](#page/background-detail?state=dense) | 色带和刻线压缩显示，窄区间仍可从时段行进入 |

## 同时运行时，各自找回

<!-- sample: background-tasks -->

只有一项时，从[主地图](#page/map?state=watch)或[工具标题](#page/tools?state=watch)直达。两项同时运行时，[两行微型刻线](#page/tools?state=paired)打开[当前任务](#page/current-tasks)，各自标出状态、最近一分钟、最近接收和累计值。每个入口回到原任务，停止其中一个不结束另一个。相同的回调可以出现在两个视图里，两边计数不能相加。

## 主动记录如何使用后台能力

[开始前选择](#page/recording-scope)仅影响本次记录。默认离开应用就暂停，收起页面不暂停。选择[后台继续](#page/recording?state=allowed)后，点击开始才请求相应能力。若启用失败，明确给出[重试或仅在前台继续](#page/recording-retry)的选择。系统可能限制后台更新。

[实时记录](#page/recording?state=continuing)用蓝色标出后台区间。[记录摘要](#page/recording?state=background-saved)把最近一分钟展开成完整时间分布，点蓝带可直接读[对应时段](#page/recording-intervals?state=period-2)。[手动暂停](#page/recording-intervals?state=paused)和后台继续语义不同。前者不计入开启时长，后者仍在记录。存档从自己的回包恢复，不依赖通用历史仍然保留。

图册使用同一组固定示例呈现时间、层级、状态和入口。应用生命周期、系统权限、定位、磁盘写入和动态回放由原生宿主验收。
