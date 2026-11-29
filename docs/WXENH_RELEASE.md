# Wx-enh 1.1.0（微信 8.0.78 / API102）

## 本次范围

在已交付的 1.0.1 撤回提示修复版上继续增量修改，保留聊天防撤回、朋友圈/评论防撤回、用户接口 QQ 点歌及其好友/群聊开关。

新增并复用 Hchat 完整实现：

| 功能 | 保留范围 | 本次裁剪 |
| --- | --- | --- |
| 定时任务 | 好友/群聊/公众号/标签目标；文本、图片、视频、文件、表情、语音、XML、收藏、有序多内容与原聊天快照；模块/微信原生双通道；多个时刻、日期时分秒、单次/每天/每周、错过补发、重启恢复、立即执行与取消删除 | 仅聊天目标；朋友圈任务从 UI、模型保存/导入、运行时三层排除，旧 SNS/未知类型整项跳过而非转换成聊天 |
| 快捷终止 | 微信主页右上角“＋”菜单中的原生菜单项；由功能开关控制，点击终止当前微信进程 | 只接回此菜单动作，不额外恢复全部已读、模块加号入口、Agent 加号入口 |
| 本地插件 | 本地 ZIP 导入/导出、扫描与管理、搜索/置顶/排序/重命名/删除、启停/重载、README、插件自有配置、原脚本解释器、WA API/回调/HTTP、main/appbrand/all 进程声明；补本地 main.java 编辑 | 插件 Agent、在线市场、在线模块更新及其后台/终端/模型请求固定关闭；普通本地脚本自身 HTTP API 保留 |

详见 [聊天定时任务](<WXENH_SCHEDULED_TASKS.md>)、[本地插件](<WXENH_LOCAL_PLUGINS.md>)、[液态玻璃界面](<WXENH_LIQUID_GLASS.md>)。这些功能复用现有 Hchat 模型、发送器、插件运行时与配置界面，而非替换成简化演示。

## 名称与覆盖更新

- 显示名称：**Wx-enh**。
- 模块版本：`1.1.0-wx8078-api102`，`versionCode=3`。
- 包名仍为 `h.Hchat.wx8078`，namespace 保留 `h.Hchat`。
- 沿用 1.0.0/1.0.1 的本地签名证书和 `Hchat8078/` 配置；已有点歌、防撤回设置保持原样。
- 插件的原目录与脚本 API 标识保持兼容，没有因展示名变化移动用户脚本。
- 配置入口：微信 → 我 → 设置 → **Wx-enh**。
- 首页只列六项功能，移除模块版本、点歌用法、致谢区块；插件的自身 README/版本元数据属于插件管理信息，仍保留。
- 为设置项、菜单项和动态代理缓存分配独立 Wx-enh 身份，避免与原 Hchat 同时启用时误处理其菜单。

覆盖安装后强制停止并重新打开微信；新增功能默认关闭。聊天定时任务和插件只在用户启用并配置后运行。本次开发、测试、构建阶段没有为用户新建/执行真实任务、运行用户插件或发送测试聊天。

## 单版本与进程边界

目标仍严格限定 `com.tencent.mm` / `8.0.78` / `versionCode=3180` / 64 位进程。目标 APK SHA-256 为：

```text
41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba
```

主进程通过 FeatureRegistry 安装 8 个内部组件（设置入口、公共 API、6 项用户功能）。为完整保留本地插件的 AppBrand 模式，额外只允许目标 manifest 实际声明的 `:appbrand0` 至 `:appbrand4`：这些进程在真实 Application.onCreate 完成后，仅检查总开关与已启用插件的 process 声明，再进入原本地插件引导，不创建共享 DexKit、不安装定时器、朋友圈或聊天功能。`:push`、`:tools` 及相似前缀进程均排除。

目标 APK 静态声明 WAKE_LOCK、USE_EXACT_ALARM、SCHEDULE_EXACT_ALARM。真实精确闹钟资格仍由宿主运行时检查，模块沿用 WeChatTaskApi 的精确闹钟/Handler 及日志语义。声明存在不代表所有设备上的运行策略均相同。

聊天定时任务依赖的 SelectedMessagesRuntimeCoordinator 已由专属 ScheduledTaskSendSupport 管理，保留原生/模块发送器和聊天多选“定时转发”链；没有注册一个额外的普通群发助手设置功能。

## 指定 AndroidLiquidGlass 集成

直接使用 `io.github.kyant0:backdrop:2.0.1`，参考用户指定 `Kyant0/AndroidLiquidGlass` 项目固定提交：

```text
eb4a0ea2e17542ea28c2e71088f7dd9acf77aad5
```

公共页面、卡片、开关和底部操作胶囊使用真实 Backdrop 图层采样、blur/lens、高光与阴影；背景为静态青蓝向量渐变。卡片采样背景，顶栏/底栏采样背景加滚动内容，避免采样自身递归；正文保持清晰。保留滚动行为、原返回路由与输入法避让，底部按实际操作区高度预留空间。

Android 31 以下采用高不透明度兼容表面，31–32 使用 blur，33 及以上支持 lens。复杂业务弹窗和少量特例控件保持原 Miuix 语义，公共表面统一采用新玻璃组件。本次没有以半透明实色冒充对官方库的接入，也没有将尚未执行的实机截图/深色/键盘回归描述为已通过。

原 Apache-2.0 LICENSE 和来源记录随 APK 放在 `assets/third_party/AndroidLiquidGlass/`，界面不额外恢复致谢区。

## 已执行验证

- 官方 Backdrop 依赖检查通过；公共玻璃组件 Kotlin/Java 整合编译通过。
- 真实 ScheduledTaskSettings/排期策略：**26 项测试通过、跳过 0**，并检查聊天编辑器、双通道、多计划入口保留及 SNS 发布/编辑路径移除。
- 真实本地插件文件编辑与策略：**8 项测试通过、跳过 0**，没有解释器执行；静态检查 Agent/市场共同边界关闭、原脚本 HTTP 保留。
- 真实撤回提示 API 与去重实现：**22 项测试通过、跳过 0**。
- 原 QQ 点歌客户端：**12 项测试通过**。
- API102 桥接：**56 项断言通过**。
- 真实 WxEnhHostScope：**3 项测试通过**，包括精确五个 AppBrand 名称和相似/其它进程排除。
- 目标 APK 再次按指令边界核查官方群发场景、聊天重发完成和加号菜单锚点；证据单独保存。

测试的 Android/微信、反射、存储等边界采用明确的隔离夹具，不接真实账号或用户目录。它们证明被编译真实生产实现的契约，未覆盖手机 ART 挂钩、真实闹钟唤醒、发送成功、实际脚本运行和 GPU/深浅色/键盘布局渲染；这些项目留待覆盖安装后的设备回归。没有把静态 DEX 命中等同于真机行为验证。

## 8.0.78 发送与菜单静态补证

同一 APK、17 个 DEX 指令边界扫描：14 个锚点方法、18 个相关类，错误 0。以下是现有定位规则对应的真实目标，而非运行时测试结果：

| 目标 | DEX 与描述符/字段 |
| --- | --- |
| 重发完成回调 | classes12.dex `MsgRetransmitUI.i7(String):void`，code `0x4fa578`，同时持有 `sendResult` 与 `SendMsgUsernames` |
| 原生群发场景 | classes12.dex `dm3.g0`，构造 `(dm3.y,boolean,int)`，code `0x550588`；`onGYNetEnd(int,int,int,String,y0,byte[]):void`，code `0x550894` |
| 群发载荷 | classes12.dex `dm3.y` 有无参构造，`e:int` 状态字段和 `m:String` 联系人字段，与原实现的 `j/m` 分支匹配 |
| 场景服务 | `dm3.k0.cj():dm3.z`、`dj():dm3.a0`；`dm3.z.Z0(String,String,int,int):dm3.y` 图片构造存在 |
| 精确派发 | classes12.dex `fm3.r.a():void` 内实际调用 `b41.h9.e():r1` 后 `r1.g(m1):boolean`，与原生派发定位形状一致 |
| 加号菜单 | classes11.dex `com.tencent.mm.ui.wg` 持有 SparseArray，`b():BaseAdapter`，code `0x4d04a0`；`onItemClick(AdapterView,View,int,long):void`，code `0x4d0c18` |

原始轻量脚本与 JSON/文本输出随源码归档置于 `evidence/wx8078/`。只分析目标 APK，没有连接真实微信数据库，也没有执行任何发送场景。

## 最终安装包

- 文件：`Wx-enh-1.1.0-wx8078-api102.apk`。
- 大小：5,138,938 字节。
- SHA-256：`0c7d58dd54e720144cd1e859520ee286b0180f27780bd24a42fd1f13f1cfce85`。
- Code 3、标签 Wx-enh、包名 `h.Hchat.wx8078` 均由最终 APK 解析验证。
- v2 签名验证通过，与 1.0.1 的证书逐字节一致；证书 SHA-256 为 `e5de4d79389ff7d27bfad011dfeb3093e3ac1975cdd3b8587cfbbbe4948fde29`。
- Release/R8/资源压缩完成；主 `classes.dex` 有效、6008 个类定义；API102 元数据/作用域、旧 API 引用清除、API compileOnly 边界、ARM64 ABI 和 ZIP CRC 全部通过。
- R8 mapping 中确认真实 Backdrop 库 32 个类，官方 LICENSE 与来源记录存在于最终 APK。
- 共 71 项 JUnit 用例通过，另有 56 项桥接契约断言通过；新增严格测试套件均跳过 0。
- `scripts/verify_wxenh_source.py` 范围检查通过：6 可见功能/8 组件、首页去模块信息、纯本地插件路由、真实玻璃库、包名保留。

## 构建与复核

沿用现有 JDK21、Gradle9.7.1、AGP9.4.1、Kotlin2.4.20、Compose1.12、SDK37 和 ARM64 aapt2。本地签名、SDK 路径和构建缓存仅存在工作环境，不纳入源码归档。Release 保留 R8 与资源压缩。

```sh
export HCAT_APK_NAME=Wx-enh-1.1.0-wx8078-api102.apk
sh ./gradlew :app:assembleRelease \
  --no-daemon --no-watch-fs --max-workers=1 -x lintVitalAnalyzeRelease \
  '-Dorg.gradle.jvmargs=-Xmx3072m -XX:MaxMetaspaceSize=768m -XX:+UseSerialGC -XX:ActiveProcessorCount=2 -Dfile.encoding=UTF-8' \
  -Pandroid.aapt2FromMavenOverride='[ARM64 aapt2路径]'
```

复核与回归使用项目中的 `scripts/run_wxenh_scheduled_tests.py`、`scripts/run_wxenh_local_plugin_tests.py`、`scripts/run_notice_fix_tests.py`、`scripts/run_modern_bridge_tests.py`、`scripts/run_qq_music_tests.py`。模块结构检查使用 `scripts/verify_wx8078_apk.py`，APK 签名与原 1.0.1 证书逐字节比较，版本/标签通过目标 manifest 解析复核；交付报告保存最终哈希、大小与检查结果。
