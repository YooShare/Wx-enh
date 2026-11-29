# Wx-enh：AndroidLiquidGlass 公共设置界面

## 来源与依赖

本次界面按用户指定的 Kyant0/AndroidLiquidGlass 实现，直接使用官方 Backdrop 库，而非给普通卡片叠加透明颜色模拟玻璃。

```text
源码：https://github.com/Kyant0/AndroidLiquidGlass
参考提交：eb4a0ea2e17542ea28c2e71088f7dd9acf77aad5
Maven：io.github.kyant0:backdrop:2.0.1
```

参照官方 catalog 的 `LiquidButton`、`LiquidToggle` 与 Backdrop 低层 API：`rememberLayerBackdrop`、`layerBackdrop`、`rememberCombinedBackdrop`、`drawBackdrop`、`blur`、`lens`、`vibrancy`、`Highlight` 和 `Shadow`。库本身不包含成套高级设置组件，本模块保留业务层 Miuix 组件，重新组合公共表面与控件。

原项目为 Apache-2.0；新增源码含来源、提交及简化改写说明。分发时随包保留官方 LICENSE 和来源记录于 `assets/third_party/`，界面首页不新增致谢或版本区块。

## 本子任务写入范围

- [WxEnhGlass.kt](../app/src/main/java/h/Hchat/ui/miuix/WxEnhGlass.kt)：静态采样背景、真实玻璃表面、可访问开关、底部胶囊按钮。
- [WxEnhGlassScaffold.kt](../app/src/main/java/h/Hchat/ui/miuix/WxEnhGlassScaffold.kt)：采样图、透明 Scaffold、玻璃顶栏与底部覆盖避让。
- [MiuixSettingsPagePages.kt](../app/src/main/java/h/Hchat/ui/miuix/MiuixSettingsPagePages.kt)：仅公共 `PageScaffold`、`SettingsCard`、两个 `SwitchRow`、普通 `InputRow`、`BottomActionBar` 与 `BottomBarButton` 函数的精准局部替换。没有整文件重写，也没有修改同文件的脚本插件管理区域。

首页内容、功能注册表、品牌与版本号、Gradle 依赖由主侧整合。功能 Hook、数据库 API、点歌、提示修复、模块加载及脚本运行时均不在本次公共 UI 修改范围。

## 采样与渲染结构

```text
静态青蓝背景 Canvas
  └─ 官方 LayerBackdrop(background)
       ├─ SettingsCard / InputRow：drawBackdrop(background)
       └─ 与 content LayerBackdrop 合成
             └─ 玻璃顶栏 / 底部动作胶囊

普通列表内容（含卡片）
  └─ 官方 LayerBackdrop(content)
```

卡片只采样独立背景，顶栏与底部控件采样背景加实际滚动内容；控件自身不录入其使用的来源层，避免采样递归。没有图片背景依赖，也没有常驻动画线程。背景由克制的静态渐变和柔和青蓝形状组成，让透镜在边缘能真实折射取样内容。

默认卡片使用 24dp 圆角、10dp 模糊、10dp 折射边缘、20dp 折射量；顶栏/按钮更偏磨砂，使用 18dp 模糊、较低的 14dp 折射量；配合窄高光与轻阴影。未启用色散，避免小字号边缘出现彩色噪声。正文不参与模糊，保持原 Miuix 深浅色文字颜色。

原 Miuix `Backdrop` 类型仍仅用于已有 `PageScaffold.bottomBar` 回调签名。它拥有单独的兼容录制层，真正的新卡片、顶栏、按钮与开关表面使用 `com.kyant.backdrop` 的实现；新旧类型不混传。

## 公共组件和行为

### 页面与顶栏

- `PageScaffold` 现委托给新的玻璃框架，原函数签名、`onBack`、`topBarActions`、`content(PaddingValues)` 与 `bottomBar` 回调保持兼容。
- 保留 Miuix `TopAppBar` 和原 `scrollBehavior`，没有更换滚动状态或复制一套返回栈。
- Miuix `Scaffold.containerColor` 与 `TopAppBar.color` 设为透明；实际背景由独立的官方采样 Canvas 绘制。
- 顶栏外层使用轻量磨砂圆角表面，保留状态栏避让、原生标题和返回操作。
- 返回图标触摸区域为 48dp，并声明按钮角色。

### 卡片、输入和底部操作

- `SettingsCard` 改为官方玻璃 Modifier 承载的 Column，保留原 `modifier` 和 `content` 调用方式，内部业务行与分隔线不重排。
- 普通 `InputRow` 的编辑区使用玻璃表面；文本值、`onValueChange`、最小行数和焦点能力保持原语义。
- `BottomActionBar` 保留原按钮次序、返回处理与所有回调，仅去掉原实心整条背景；每个动作按钮改为磨砂胶囊。
- 底部动作容器实时测量实际高度，并将占用空间计入列表 contentPadding，保留原导航栏/额外 gap 避让。原业务页自行设置的额外滚动留白继续保留，因此部分页面尾部留白比旧版更宽裕。
- 页面根使用 IME inset padding，让键盘打开时底部控件与内容随可用空间调整。具体微信宿主窗口、三键导航、大字体与输入法交互仍需设备视觉回归。

### 开关

- SharedPreferences 版本继续按原 key/defaultValue 初始化，并在回调中使用原 `edit().putBoolean(...).apply()` 持久化。
- 状态回调版本继续由调用者持有 checked 与 onCheckedChange；disabled 时阻断切换，并降低整体透明度。
- 参考官方 LiquidToggle，将实际轨道录入独立 LayerBackdrop，再与页面背景合成供玻璃滑块采样。滑块有真实 blur/lens/highlight、弹簧位移动画和 RTL 方向适配。
- 使用整行 `toggleable`、`Role.Switch` 与开关状态说明，覆盖键盘/读屏访问；滑块仅是视觉子项，不额外注册第二个点击目标，避免点击一次触发两次状态变化。
- 本实现采用简洁的点按切换，没有复制官方 catalog 的复杂拖拽/阻尼手势引擎。

## 深浅色与系统能力

- 青蓝背景与玻璃叠色跟随系统深浅色；文字继续使用现有 Miuix Theme 的语义颜色。
- 官方 `blur` 在 Android 12 / API31 起使用 RenderEffect；更早系统由库跳过该效果。
- 官方 `lens` 在 Android 13 / API33 起使用 RuntimeShader；API31–32 保留真实背景采样与模糊，不声明具有折射。
- API31 以下采用更实的浅色或深色玻璃兼容表面与窄边框，继续保证文字对比；没有将缺少 shader 的兼容模式称为完整折射玻璃。
- 独立于 PageScaffold 展示、因而没有采样上下文的 SettingsCard 使用明确的兼容表面，而不是采样未知宿主层。

## 保留的组件边界

此次覆盖公共页面、卡片、普通输入、开关和底部动作表面；好友/群聊选择器凡经这些公共组件渲染的部分自动统一。业务专属 `WindowDropdownMenu`、颜色选择、复杂弹窗和少数直接使用 Miuix `Switch`/其它控件的特殊行仍保留原语义和原组件，并未声称全部改写。首页是否显示版本、用法、致谢以及脚本插件入口由主侧单独处理，本子任务没有新增这些区块。

## 整合验证

本 UI 子任务只使用读取和精准写入工具，未执行 Gradle、联网安装或手机操作。主侧需执行：

1. 包含官方 Backdrop 2.0.1 依赖的 Kotlin/Java 编译，随后执行 Release/R8 构建。
2. `git status --short`、`git diff --check`、`git diff --stat`，确认共享页面的插件管理区域未被本子任务覆盖。
3. 设备浅色/深色、API33+ 实际取样与折射、API31–32 模糊回退及更早版本兼容表面检查。
4. 首页/详情/好友群聊多选器滚动、原返回栈、开关持久化、disabled、读屏、RTL、大字体、三键导航与键盘场景。
5. 检查顶栏/底部胶囊没有自采样黑块，字体没有被模糊，列表尾项与输入框保持可见。

以上设备项目是待主侧执行的视觉和交互判据，不是本子任务已完成的运行断言。
