# 配色与强调

## 先看相同页面

以工具首页的深色构图为参照，暖金作为全册预览默认值。雾蓝、月银用于比较同一结构中的强调强度。三组仍待评审。图册预览与原生偏好相互独立。

| 观察目标 | 暖金 | 雾蓝 | 月银 |
| --- | --- | --- | --- |
| 提交与草稿 | [定位参数](#page/configuration?accent=gold) | [定位参数](#page/configuration?accent=blue) | [定位参数](#page/configuration?accent=silver) |
| 分段和底栏 | [路线规划](#page/routes?accent=gold) | [路线规划](#page/routes?accent=blue) | [路线规划](#page/routes?accent=silver) |
| 当前选择 | [主题色](#page/preference-accent?accent=gold) | [主题色](#page/preference-accent?accent=blue) | [主题色](#page/preference-accent?accent=silver) |

## 哪些地方改变

- 主要提交使用 action 和 onAction。文字选择用 accentInk，需轮廓时用 accentBorder。平面分段以 accentSoft 和 onAccentSoft 成对出现。
- 玻璃只切换选中前景 glassSelected。底栏活动透镜、边缘折射和透光范围不随主题改变。
- 焦点用 focus，纸面用 focusOnPaper。开关、普通链接、经纬读数、刻度和状态保持外观固定色。工具首页切换主题时，明显变化只应出现在底栏。
- 设置里的来源和即时生效行为仍按平台及宿主约定。旧赤陶、湖蓝、松绿依次对应暖金、雾蓝、月银。独立入口用默认项表示暖金，读取旧偏好不回写。嵌入入口区分跟随宿主与明确选择暖金，关闭后丢弃临时覆盖。

## 色值与检查

下表由主题令牌生成。文字和边界列是声明配对中各自的最低静态对比度。实际半透明背景还需单独检查衬底、透镜和保护色。

<!-- sample: accent-values -->
