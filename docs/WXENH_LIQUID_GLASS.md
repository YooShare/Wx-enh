# Wx-enh：纯净玻璃设置界面（1.2.0历史）

> 1.3.0已改为实色分组设置界面；下文保留1.2.0的实现记录。当前设计与性能边界见 `WXENH_130_RELEASE.md`，新UI实现位于 `dev.wxenh.ui`。

## 1.2.0 的视觉收敛

本轮按用户反馈彻底去除上版的彩色背景装饰，而不是仅降低彩色渐变透明度：

- 浅色背景固定为近白冷灰 `#F7F8FA`；深色背景固定为中性石墨 `#17191B`。
- 背景 Canvas 仅绘制一个纯色矩形，已经删除全部 `Brush`、大色团、径向渐变和椭圆。
- 单一低饱和薄荷强调色：浅色 `#3D8B78`，深色 `#74B8A3`；仅用于启用态与主要动作的浅色强调。
- 卡片与顶栏采用白色/中性石墨半透表面、0.5dp 细边与弱高光；卡片取消外阴影，磨砂控件只保留极轻 4dp 阴影。
- 公共表面圆角上限统一为 20dp，兼容调用方仍传入旧半径 token 的情况，避免恢复大气泡造型。
- 折射边缘/强度由上版的 10dp 与 14–20dp 降为 3dp/4dp；保留真实 Backdrop 光学处理，但不追求演示壁纸式的夸张形变。

背景不借助可选壁纸制造明显玻璃效果。纯色场景中的卡片折射会自然更克制，顶栏和底部控件仍实际采样滚动内容；这属于预期设计，不应再为“让玻璃明显”添加彩色装饰。

## 官方来源与研究依据

```text
源码：https://github.com/Kyant0/AndroidLiquidGlass
参考提交：eb4a0ea2e17542ea28c2e71088f7dd9acf77aad5
Maven：io.github.kyant0:backdrop:2.0.1
```

本轮重新阅读官方 catalog 的 LiquidButton、LiquidToggle，以及 Android 端 BackdropDemoScaffold：

- LiquidButton 将传入的 Backdrop 用于真实 `drawBackdrop` 处理，色调与表面色是可选参数，不要求背景必须彩色。
- LiquidToggle 将轨道录入独立图层，再与页面来源合成供滑块采样；其轨道关闭色本身就是中性灰。
- BackdropDemoScaffold 的彩色画面来自可选择的壁纸 Image 与图片选择器，属于 catalog 演示内容，并非库的固定视觉要求。Wx-enh 不复制该壁纸或图片选择器。
- 官方库提供的是低层渲染能力，不包含完整设置页组件。Wx-enh 使用自己的布局和视觉 token，业务层仍保留原有 Miuix 组件及状态管理。

官方 Apache-2.0 LICENSE 与来源记录保留在打包资源的第三方目录中。用户可见品牌、配色和页面内容属于 Wx-enh；底层依赖与来源记录独立保留。

## 文件与本轮范围

本轮仅修改：

- [WxEnhGlass.kt](../app/src/main/java/h/Hchat/ui/miuix/WxEnhGlass.kt)：统一中性 palette、纯色采样背景、轻玻璃表面、开关与动作按钮的视觉参数。
- [WxEnhGlassScaffold.kt](../app/src/main/java/h/Hchat/ui/miuix/WxEnhGlassScaffold.kt)：顶栏圆角及少量外间距；原布局、滚动、返回与避让机制保持。
- 本说明文档。

本轮没有修改共享业务页、主页、插件管理、功能注册表、加载器、运行时或 Gradle。此前公共 SettingsCard/InputRow/SwitchRow/BottomBarButton 对本实现的调用关系继续生效，不需要复制或整页重建。

## 真实采样结构

```text
纯中性背景 Canvas
  └─ 官方 LayerBackdrop(background)
       ├─ SettingsCard / InputRow：drawBackdrop(background)
       └─ 与 content LayerBackdrop 合成
             └─ 顶栏 / 底部动作表面

普通列表内容（含卡片）
  └─ 官方 LayerBackdrop(content)
```

卡片只读取独立背景，顶栏与底部控件读取背景加实际滚动内容。控件没有录入自身使用的来源图层，避免采样递归。现有旧 Miuix Backdrop 参数只服务于公共回调 ABI，拥有独立兼容录制层；真实玻璃处理使用 `com.kyant.backdrop`，两种类型不混传。

实际渲染继续调用官方 `layerBackdrop`、`rememberCombinedBackdrop`、`drawBackdrop`、`blur`、`lens`、`vibrancy`、`Highlight` 和 `Shadow`，不是将普通卡片改成透明色后宣称完整玻璃。

### 当前视觉参数

| 元素 | 参数 |
| --- | --- |
| 背景 | 浅 `#F7F8FA` / 深 `#17191B`，纯色 |
| 普通卡片 | 白色/`#24272A` 86% 表面，6dp 模糊，圆角最多20dp，无外阴影 |
| 磨砂顶栏/按钮 | 中性表面78%，12dp 模糊，圆角20dp，4dp极轻阴影 |
| 通用折射 | 边缘3dp，强度4dp，关闭色散 |
| 表面边线 | 0.5dp 低透明度中性边线 |
| 表面高光 | 0.5dp，浅色alpha0.36 / 深色alpha0.22 |
| 主动作强调 | 薄荷色9.5% / 深色16%叠色，不使用整片饱和色背景 |
| 开关轨道 | 关闭时中性灰，启用时单一薄荷色 |
| 开关滑块 | 保留轨道+背景真实采样；2dp模糊、2dp/4dp折射、较实白色表面及弱高光 |

## 保持的交互与系统兼容

- 页面函数签名、返回栈、`onBack`、标题、`topBarActions`、`bottomBar` 回调保持。
- 保留 Miuix TopAppBar 和原 `scrollBehavior`，没有替换滚动状态。
- Scaffold 与顶栏自身颜色透明，由独立背景和玻璃表面提供实际颜色。
- 状态栏、原三键导航栏 inset/gap、底部动作实际高度测量与列表 contentPadding 保持；根 IME padding 保持。
- SharedPreferences 初始化及 `apply()` 持久化、外部 checked/onCheckedChange、disabled 阻断不变。
- 开关整行 `toggleable`、`Role.Switch`、状态说明、视觉滑块去重复语义、RTL 位移与弹簧动画保持。
- 正文仍使用现有主题语义文字色，不参与模糊。主要动作的文字使用相应深浅色薄荷系高对比文字。
- Android API33+ 使用 RuntimeShader 折射；API31–32 真实采样与 RenderEffect 模糊；API31 以下保留较实的中性兼容表面，官方效果按系统能力跳过。
- 无采样上下文的独立表面采用97%不透明度的明确兼容表面；不猜测宿主背景。

复杂下拉菜单、颜色选择器、专用弹窗以及少数直接使用原组件的业务特例保持原行为；此次公共层调整不意味着所有业务组件都被重写。

## 交付前验证

本轮子任务只使用读取与精准编辑工具，未运行 Gradle、命令、手机操作或网络安装。主侧负责：

1. 真实 Backdrop 依赖下的 Kotlin/Java 编译与 Release/R8 构建。
2. `git status --short`、`git diff --check`、`git diff --stat`，确认写入范围。
3. 浅色/深色的真实截图与文字对比检查，确认没有残留青蓝大色块或椭圆。
4. 顶栏/底部对实际滚动内容的取样，排除自采样黑块或文字模糊。
5. 私聊/群聊选择器、返回、开关持久化、disabled、读屏、RTL、大字体、三键导航与输入法场景。

上一轮已由主侧完成真实依赖编译；本轮视觉参数和纯色背景需要重新编译，并以设备回归确认外观。本说明不把代码检查、模拟效果或编译结果表述为截图已验证，也不声称未经测量的内存收益。
