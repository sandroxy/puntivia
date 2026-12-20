# 色彩与外观

浅色画布从偏暖的上缘过渡到灰绿色，再在底部略偏冷。深色从低亮度蓝绿过渡到深墨色。两种外观都让正文、工作面和浮动控件保持层次。

## 读色卡的方法

| 角色 | 作用 |
| --- | --- |
| `environmentTop / canvas / environmentBottom` | 页面环境的上、中、下三段。长列表靠自身分节，不逐行重复打光 |
| `faceStart / face / faceEnd` | 地图信息、绘制面和少数输入组合使用的稳定工作面 |
| `surface / raised / line` | 弹层、嵌入区与结构线。分隔线本身不表示可点击 |
| `ink / secondary / muted` | 主读数、辅助说明、缺失或减弱的信息 |
| `action / onAction` | 当前主题的主要操作及其前景。原生宿主自定义色按实际亮度选前景 |
| `secondaryFill / onFaceFill` | 常规底上的次操作、带色工作面上的次操作 |
| `danger / destructiveFill` | 错误信息、破坏性操作。文字要写出受影响的对象 |
| `disabledInk / disabledFill` | 当前不可用。没有响应和按压动效 |
| `switchOn / onSwitch` | 开关的轨道和滑块。状态还由位置表达 |
| `glassInk / glassSelected / glassSolid` | 玻璃上的未选、选中和实底回退 |

<!-- sample: palette -->

## 明暗对照

同一页面切换外观，背景、顶栏、卡片、底栏、选项和正在显示的弹层应同时更新。对照[浅色绘制](#page/map-draw?appearance=light)和[深色绘制](#page/map-draw?appearance=dark)，注意次按钮是否能从面上读出、不可用的撤销是否仍像在等待点按。

色卡下表计算固定前景和固定背景在 sRGB 下的相对亮度比。受光、动态采样、图片与第三方地图需要另看实际合成。禁用态不用于承载唯一的错误原因。

<!-- sample: contrast -->
