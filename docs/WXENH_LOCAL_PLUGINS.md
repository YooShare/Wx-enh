# Wx-enh 本地插件恢复与在线能力关闭

当前修复版 **2.0.1 / Code 19** 沿用下述身份与目录；保留 `downloadFinderMedia` 及共享解析调度，并为8.0.80使用实证新版CGI契约。没有通过删除解析或新增视频号菜单解决日志错误。模块资源优先从框架登记APK读取，失败可重试。见[2.0.1修复与验证边界](YOO_201_RELEASE.md)。

## 2.0.0 当前源码与安装身份

当前源码配置为 **2.0.0（Code 18）**，同一个安装身份 `dev.yoo.wxenh` 同时适配微信 **8.0.78（3180）与8.0.80（3220）** / ARM64 / libxposed API102，不拆分版本专用安装包。只接受这两组版本名/版本Code精确配对，不放宽到任意微信版本或交叉错配。namespace、公开 API、JNI 命名和本地插件接口不因 applicationId 或宿主版本变化而迁名。配置继续使用宿主 Context 下的 `Yoo8078/`，插件目录仍为宿主媒体根的 `Yoo/脚本插件`，不删除、重建或改写用户插件来切换安装身份。

新 applicationId **不是对 `dev.yoo.wx8078` 的覆盖安装**。应先保留备份并在框架停用旧包，再安装并启用新包、选择微信作用域，彻底重启微信；勿同时启用新旧模块。宿主 Context 可继续承接同一微信目录内已有数据，但同签名不保证能读取另一 applicationId 的私有目录。当前2.0.0 APK已构建并完成签名/结构检查，**设备和具体用户插件回归仍待完成**；历史测试记录不是本版通过证明，见[2.0.0 说明](YOO_200_RELEASE.md)。

## 1.3.2 界面更新（历史）

本地插件总开关和每插件开关统一为灰色、无矩形按压覆盖的控件；设置与管理使用文字按钮，导入和源码保存位于右下角竖排浮动操作。移除模块内README弹窗及标题说明入口，用户插件目录中的README文件和ZIP导入导出仍保持原样；`openSettings()`、管理、源码编辑、重载与运行时接口保留。旧版恢复记录中关于README查看器和图标的描述仅表示历史实现，本版不再从模块界面打开它。

## 1. 范围与实现原则

本地插件恢复最初基于微信 `8.0.78（3180）` / API102 分支，沿用当时的桥接与防撤回提示实现；这是历史恢复基线，不表示当前仍只支持该版本，也不是2.0.0双版本已回归通过的结论。2.0.0 保留 Yoo 本地插件运行时、解释器、文件事务和配置界面，并非替换成文件列表。

保留本地插件的执行能力；排除的是模块内置的插件 Agent、在线插件市场及在线模块/Agent环境更新，而非用户本地插件自己的通用网络 API。

## 2. 保留的本地能力

### 运行时与生命周期

- `ScriptPluginFeature` 原有注册与初始化；`ScriptPluginRuntime.install` 的 Bridge 初始化、目录创建、导入/删除事务恢复和文件观察器。
- BeanShell-Rust 解释器和原 WA 风格 Java/Kotlin 桥接、原回调检测与动态载入后的回调刷新，不另造解释器或回退引擎。
- 总开关、每插件开关、启动时加载已启用插件、显式手动重载、文件修改后的防抖热重载，以及关闭/重载时的 `onUnload` 与资源清理。
- 自动加载仍等待公共 Dex 阶段和联系人数据库就绪；手动启用/重载在依赖未就绪时返回真实错误，不伪报为加载成功。
- `onLoad`、`onUnload`、`openSettings`、`onHandleMsg`、发送键单击/长按、好友申请、成员变化、Protobuf 包和图片/视频/视频号下载等源码已有回调；原菜单分发、回调别名、模块设置对话框与插件配置 API 保留。
- 原 `eval/loadJava/loadDex/loadSo/compileSnapshot/evalSnapshot` 等已公开能力继续由真实运行时处理；本轮编辑/导入操作本身不调用这些执行入口。
- `ScriptWaBridge` 原 `get/post/download` 和原 HTTP 客户端语义保持原样；不会因为排除插件市场而统一关闭所有脚本网络。

### 插件与配置目录

2.0.0 保留1.4.0以来的 `Yoo8078/` 配置根和宿主媒体根下的 `Yoo/脚本插件/<插件ID>/`，不会因安装身份改为 `dev.yoo.wxenh` 或微信在两组受支持版本间切换而另建版本目录。微信宿主下常见路径是 `Android/media/com.tencent.mm/Yoo/脚本插件/`，实际以系统返回的媒体目录为准。更早的 `Hchat/脚本插件` 可访问时，在解释器加载前只复制缺失文件；同名新内容优先，旧源保持，不删除用户目录。每个插件仍以 `main.java` 为入口，`info.prop`、`README.md`、`config.prop` 和资源字节保持原样。旧源码、AST、受控反射和预编译DEX仅按已有兼容边界处理，不能保证任意第三方二进制或JNI插件兼容，详见[命名空间迁移说明](WXENH_NAMESPACE_REFACTOR.md)。

`info.prop` 的 `process=main/appbrand/all` 解析保留。小程序进程入口只接受目标版本和已声明的精确进程；总开关开启且存在已启用并声明适用 appbrand 的插件时，才安装轻量本地运行时，不初始化全功能注册表或共享 DexKit。历史首次使用协议流程已移除，不应把它列为当前加载条件。修改小程序插件代码、启用状态或 process 后仍需重新打开对应小程序进程。

### 本地管理与交互

- 首页复用原插件总开关及每插件独立开关；`openSettings()` 由文字“设置”入口调用。模块内README查看器已移除，插件目录文件及导入导出格式保留。
- “本地插件管理”复用原 `ScriptPluginManagerPage`：搜索、置顶、重命名显示名、分组内排序、全选/反选、单个及批量导出/删除。
- ZIP 导入继续由 Android 系统文件选择器执行；保留冲突检查、逐项跳过/覆盖、导入后关闭、路径与符号链接检查、重复路径和条目/大小限制。
- 新导出使用 `yoo-plugin-manifest.json` / `yoo-script-plugins`；导入兼容旧manifest和format，保留插件稳定ID、展示排序与置顶状态。删除和覆盖继续先停插件并通过既有事务锁/日志恢复。
- 1.4.0全选/取消全选与反选改为紧凑胶囊视觉，外层保持48dp触控目标；原选择回调和禁用条件保持。
- 插件配置面板继续执行原 `openSettings()` 回调，未替换成占位页面；旧“单击标题查看README”路由已从模块移除。

## 3. 新增本地源码编辑与显式重载

本地插件行的管理菜单新增“编辑源码”和“重新加载”。

### 编辑

`YooLocalPluginFiles` 对 `main.java` 执行纯文件读写：

1. 使用既有 `ScriptPluginTransactionCoordinator` 与插件管理操作协调。
2. 检查稳定插件 ID、真实父目录、目录/主文件符号链接、文件存在性和 UTF-8 解码；内置编辑器以 2 MiB 为上限，较大的源码仍可通过本地文件编辑器管理。
3. 打开时记录真实路径和 SHA-256；保存前和停止插件后再次核对，外部发生变化时保留现有文件并报告冲突。
4. 保存前调用真实 `setPluginEnabled(..., false)` 停止插件；原子重命名落盘后保持关闭，不自动启用新代码。
5. 使用同目录临时文件、`fd.sync()` 与 `Os.rename` 写回；退出未保存编辑时有放弃确认，保存失败显示错误并保留当前编辑内容。
6. 源码编辑回归应始终把插件文本作为数据处理，不运行用户插件。

源码编辑只处理 `main.java`；附属文件继续通过原目录/本地 ZIP 管理。保存后的新源码由用户之后显式启用。已声明小程序作用域的插件还需重启对应小程序进程以应用新代码。

### 重载

“重新加载”先检查总开关与插件开关，再调用真实 `ScriptPluginRuntime.reloadPlugin`。插件关闭时显示先开启提示，不把原运行时“关闭状态无需操作”的成功返回伪装成已经运行重载。失败继续走 HLog 和原页面错误提示。

## 4. UI 挂载

新增独立 Compose 入口：

```kotlin
@Composable
internal fun YooLocalPluginPage(
    context: Context,
    provider: FeatureSettingsProvider,
    onBack: () -> Unit
)
```

文件位于 `ui/miuix/YooLocalPluginPage.kt`。功能详情按 `ScriptPluginFeature.ID` 调用该入口。当前内部复用原首页和本地管理页，包含本地源码编辑路由；1.3.2 已移除模块内 README 弹窗路由。子页切换使用已有 `SettingsRouteTransition`，顶部返回和系统退栈可回到本地页；管理导入与源码保存使用右下角竖排浮动操作。

`ScriptPluginSettingsProvider` 展示名改为“本地插件”。`ScriptPluginSettingsContent` 为兼容旧调用保留 `onOpenMarket/onOpenAgent` 参数，但既不显示对应按钮，也不调用这两个回调；新增可选 `onEditSource` 参数。原 `ScriptPluginActionDialog` 只添加带默认值的本地编辑/重载回调，其它原调用保持兼容。

历史本地插件恢复子任务当时仅定点修改 `MiuixSettingsPagePages.kt` 的插件内容块与本地插件管理菜单；这是当时的协作范围，不是2.0.0本轮源码改动清单。

## 5. Agent、市场及后台服务真实闭合

`YooLocalPluginPolicy` 为构建固定策略，不取决于导入偏好或遗留开关：

- `LOCAL_PLUGINS_ENABLED = true`
- `AGENT_ENABLED = false`
- `ONLINE_PLUGINS_ENABLED = false`
- `MODULE_UPDATES_ENABLED = false`

关闭点：

| 组件 | 关闭位置与效果 |
| --- | --- |
| 插件市场 / 模块更新 | `PluginMarketClient.request` 在 URL、安装标识和真实 HTTP 请求创建前检查策略；`v1/module/*` 也关闭。 |
| 远程插件安装 | `PluginMarketInstaller.install` 在校验/写入远程插件包前检查策略；本地 ZIP 管理器独立保留。 |
| Agent 生成 / 模型 / 测试 / 压缩 | `ScriptPluginAgentClient` 的公开工作入口与共享 `modelHttpClient` 均检查策略；生成在创建或恢复工作区前结束。 |
| Agent 工作区 / 写入 | `ScriptPluginAgentWorkspaceTools.open/restore` 与 `ScriptPluginAgentWriter.save/delete` 检查策略；原本地管理器借用的纯文件权限 helper `ensureLegacyWriteAccess` 保留，不触发 Agent 请求。 |
| MCP | Agent MCP 客户端共用 `post` 在建立请求前检查策略。 |
| Agent 搜索 / 页面 / DoH | `fetchText` 和 `resolvePublicAddresses` 在请求或 DNS-over-HTTPS 前检查策略。 |
| Codex 网页守卫 | `isEnabled` 永远为关闭；`enable/restore` 停止 timer 并返回，不排队服务拉起或保活。 |
| Codex 网页服务 | `start` 检查策略；`isRunning` 直接返回关闭状态，不探测本地端口。 |
| Codex / 网页更新器 | `check/update` 检查策略，`start` 在分配后台工作前返回；不下载清单或安装包。 |
| Agent Proot 终端 | `install`、`interactiveShell`、`startBackground`、`exec` 检查/短路，不安装环境或启动命令。 |
| 终端模型 / 字体 | Codex 模型列表和测试连接、终端字体下载均在请求/后台工作前检查策略。 |

主代理同时关闭了总 UI 的 Agent/市场详情路由、`showScriptPluginAgent` 和 Agent 悬浮打开入口。因此排除并非只隐藏主页两个按钮。保留这些类的源码是为了共享纯本地 helper 和现有编译引用；它们的排除能力有实际代码门。

## 6. Native 与注册整合

`RustScriptLibrary.prepare(context)` 只向 `BshEngine` 注册一个惰性库加载函数，实际解释器首次需要时才调用 `NativeLibraryLoader.loadRustBsh(owner,moduleClassLoader)`。API102 入口已登记真实模块 APK `sourceDir`，库加载器可以从本模块提取 ARM64 Rust 库。本轮保持该惰性机制；没有插件启用时不为插件功能提前加载 Rust native。

历史恢复阶段由主整合负责 `ScriptPluginFeature` 的注册、总 UI/provider 路由、小程序进程入口及 JNI/反射/R8 规则；不将该阶段的职责划分当作2.0.0本轮未改动这些文件或已完成构建的证明。

## 7. 验证入口与边界

2.0.0单一 APK 已本地构建。插件路径/模块资源与本地插件合同已审查并做离线回归，但没有在微信设备执行用户的具体插件；本节只记录验证入口和应覆盖的边界，不把历史本地插件测试结果写成本轮通过结论；实际结果以[2.0.0说明](YOO_200_RELEASE.md)为准。

离线入口为 `scripts/run_wxenh_local_plugin_tests.py`，使用已有的本地 JUnit/Hamcrest 依赖，不以联网下载替代缺失前提。测试编译真实 `YooLocalPluginPolicy`、`YooLocalPluginFiles` 与 `ScriptPluginSettings`；宿主 Context、Os.rename、日志、偏好、运行时与事务边界使用临时 JVM 夹具，没有解释器。

回归应覆盖固定能力策略、准确 UTF-8 读取、保存只关闭不执行、外部修改冲突、停止失败、越界/符号链接、大小限制与显式重载开关条件；静态检查还需覆盖被关闭组件的代码门、本地 UI 去入口和脚本 HTTP 保留。夹具只在自建临时目录中处理文本，不应安装新插件、执行用户插件、读取真实聊天数据或发送消息。

即使这些离线检查通过，也不能证明微信 ART、JNI Rust 解释器、真实插件回调、ZIP 导入事务、跨进程热重载或界面效果已经实机运行。最终编译、R8、签名、安装身份、框架作用域和用户显式启用后的设备回归仍须分别记录。
