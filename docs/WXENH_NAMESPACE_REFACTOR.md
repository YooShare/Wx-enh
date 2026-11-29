# Wx-enh / Yoo 产品命名空间迁移与兼容边界

## 目的与范围

本轮把真正的产品功能实现放入 `dev.wxenh.feature`，而非仅添加转发入口或全仓替换 `Hchat` 字样。框架入口、宿主运行协调、功能目录与装配继续由 `dev.wxenh.runtime` / `dev.wxenh.product` 持有。

迁移严格区分三层：

1. **产品实现层**：Wx-enh 的功能运行根、内部辅助与 Provider，可以独立组织和优化。
2. **兼容边界层**：公开 WA/脚本类型、旧入口门面、JNI 绑定与脚本注入名称，保留二进制身份。
3. **持久化数据层**：包名、证书、配置目录、配置名/键、插件目录与备份格式，保持已有读写契约。

迁移脚本默认只展示计划；审阅后由主编辑器执行 `--apply`。它本身既不构建，也不运行测试、Android、插件或网络请求。

## 显式迁移清单

以下为脚本的 17 个生产文件，位于六个独立功能域；与它们对应的 4 个现有单元测试一并迁移包声明和路径。

| 原目录 `h.Hchat.hooks.items` 下 | 新目录 `dev.wxenh.feature` 下 | 移动文件 |
| --- | --- | --- |
| `antirecall` | `antirecall` | `AntiRecallFeature.kt`、`AntiRecallSettingsProvider.kt`、`RecallNoticeDelivery.kt` |
| `musicorder` | `music` | `QQMusicOrderFeature.kt`、`QQMusicOrderRuntime.kt`、`QQMusicClient.kt`、`QQMusicSongMatcher.kt`、`QQMusicOrderSettingsProvider.kt` |
| `quickterminate` | `terminate` | `QuickTerminateFeature.kt`（含 `QuickTerminateRuntime`）、`QuickTerminateSettingsProvider.kt` |
| `swipequote` | `gesture` | `SwipeQuoteFeature.kt`、`SwipeQuoteSettingsProvider.kt`、`SwipeQuoteWorkScope.kt` |
| `fakescancamera` | `scan` | `FakeScanCameraFeature.kt`、`FakeScanCameraSettingsProvider.kt` |
| `inputhint` | `input` | `InputHintFeature.kt`、`InputHintSettingsProvider.kt` |

四个测试是 `RecallNoticeDeliveryTest`、`QQMusicClientTest`、`QQMusicSongMatcherTest`、`SwipeQuoteWorkScopeTest`。隔离 runner 的真实源文件路径、测试入口全名与可选 QQ 客户端 smoke 源码包名同步更新；测试断言和执行数量保持原样。

其余模块通过明确的类型全名更新引用。共享 UI 只更新必要 import/FQN，界面实现由主编辑器单独处理。

## Yoo 二次开发标识

1.3.2 起，Gradle 工程名、内部新建 UI/策略组件包和模块诊断前缀使用 `Yoo`。`YooIdentity` 只规范模块自有日志的前缀并保留原始消息、Throwable cause 和不匹配文本；它不是数据迁移器，也不重写外部插件内容。

以下硬边界继续保留：`h.Hchat.wx8078` applicationId/namespace、`h.Hchat.*` 公共脚本与兼容门面、PREFS/目录/备份格式、`R.id.hchat_*` 内部资源键、JNI 导出名、第三方来源地址与许可。全仓替换这些字符串会破坏覆盖安装、已有插件链接、反射或 native 绑定，因此 Yoo 作为新增内部/可见诊断标识与兼容身份并行。

## 刻意保留的边界

### 安装与数据

- 安装包 `h.Hchat.wx8078` 和已有签名证书。
- `Hchat8078/` 配置根目录。
- `Hchat_global_config`、`Hchat_feature_`、`Hchat_miuix_ui`，以及各 `*Settings.PREFS_NAME` 与所有已存 key。
- 十个功能 ID：`anti_recall`、`sns_anti_recall`、`qq_music_order`、`scheduled_task`、`quick_terminate`、`script_plugin`、`swipe_quote`、`remove_moments_ads`、`input_hint`、`fake_scan_camera`。
- 插件目录 `Hchat/脚本插件`，以及插件 ID、`main.java` 和插件自己的配置约定。
- 现有 JSON 配置备份的 `format = HchatConfigBackup` 与版本/类型编码。

本次不移动各功能的 `*Settings` 类。因此新实现显式导入旧设置类；既有常量值、模板变量、默认值和序列化行为保持原样。

### 二进制、脚本与 JNI

- `h.Hchat.ModernEntry`、`ModuleEntry`、`hooks.core.FeatureRegistry` 等已有门面。
- `WeChatApis`、公共模型、`WeChatDatabaseApi`、`DexBridgeHolder`、`DexFinder`、`KavaReflector` 与 `h.Hchat.compat.xposed`。
- `ScriptPluginRuntime`、`ScriptPluginBridge`、`ScriptDexKitBridge`、`ScriptWaBridge`、`ScriptAudioBridge`、消息 Bean、Rust 解释器与脚本注入名称。
- `NativeLibraryLoader` 的公开入口与 `libbsh_rs.so`、`libdexkit.so`、`libsilk_codec.so`、`libhchat_crash.so`。
- `h.Hchat.crash.NativeCrashBridge.nativeInstall` 对应原生导出 `Java_h_Hchat_crash_NativeCrashBridge_nativeInstall`。
- `app/compat/public-api-1.1.0.map` 的已签名基线映射与 ProGuard 规则。

`OutgoingMessageStatsRepository` / `InputHintStats` 是多个功能共享的服务/数据，不在本次包移动中改行为。`scheduledtask` 还与公共 API 和复用发送器共享数据类型；`script` 是公开运行时，因此两者整体留在原位置，避免把类型描述符变化混进产品组织重构。

`dev.wxenh.runtime.WxEnhModule` 是当前元数据指定的真入口；旧入口只保留兼容身份。新增功能实现直接由产品装配引用新包，而不是旧包转发到新壳。

## 可见名称与内部名称的区别

已是 Wx-enh 的可见面包括应用标签、模块描述、微信设置标题、主页标题和矢量图标。进一步清理应分开处理：

- **可直接改显示名**：配置/插件导出的建议文件名、剪贴板标签、可见错误报告标题、菜单的旧品牌后缀、运行线程名、日志 TAG。改显示名不等于改磁盘目录或备份格式。
- **可整理源码身份**：本清单的产品实现文件、新 UI 的实现与布局工具。保留来源说明、第三方声明与历史文档中的上游项目名称。
- **属于兼容身份**：安装包、旧公开类型、JNI 名称、持久化配置与插件路径。用户在高级设置/日志/文件管理器里仍可能看到这些名字；保留属于明确兼容选择。
- **资源标识不等于界面文案**：`R.id.hchat_*` 等是内部资源键，重命名收益有限。需要同步所有引用与动态查找并验证时再迁移，避免为清字样引入回归。

README 中 ARM 32/64 位库目录说明、JDK/AGP 版本与当前 `Hchat8078`/历史 `Hchat` 路径应分清当前产品和上游历史；调整文档时保持历史段落来源准确。

## 体积与性能：与改名分开验收

包名迁移本身不代表运行更快或内存更低。可独立评估的优化点：

1. 新导航只引用实际十项页面，让已排除 Agent/市场/终端界面失去根引用；结合 Release 的 R8 usage/mapping 和 APK ZIP 分项核验收益。
2. 终端两个 AAR 仍为编译依赖，但其 native 文件已排除且类允许裁剪。只有证实实际出货路径全部无引用后再删依赖；核心脚本、图形、音频库和公开 keep 边界独立保留。
3. 共享发送统计目前在安装时订阅数据库并刷新全天记录，最后 UI listener 退出后仍保持监听。若引入消费者租约，需同时覆盖 InputHint 与 MessageAffix，最后消费者退出时解除数据库订阅、失效在途代次并释放页面回调；重新订阅全量刷新自然日。保留 Unicode 字数、删除/更新、账号和跨日语义。
4. Native 加载已有每 ClassLoader 的成功缓存、CRC 命名、进程文件锁、原子提取和损坏重试；避免为微小目录 I/O 收益破坏这些保证。失败重试和跨进程边界先行验证。
5. 设置备份当前遍历包括已排除功能在内的长配置列表，并会打开相应 FastKV 文件。可把当前产品白名单与历史导入兼容清单分离；避免在 UI 主线程导出/导入或重构时丢失旧配置可恢复性。

以上优化另行实现和验证；本迁移不宣称测得 APK、CPU、GPU 或内存的下降数值。

## 脚本安全与回读

脚本 `scripts/refactor_product_namespace.py`：

- 默认 dry-run；`--apply` 才移动与写引用，`--check` 只读校验已迁移状态。
- 使用显式文件和类型映射；不存在全仓 `Hchat` 字符串替换。
- 先检查源文件、包声明、目标碰撞、API owner mapping、强 keep 根与兼容契约。
- 写入前再次核对源文件字节，检测并发编辑；共享 UI 计划限制为 import/FQN 更新。
- 在工作区相邻的 `toolchain/wxenh-130-refactor-backup/<UTC时间-随机后缀>/` 保存所有受影响文件的当时原字节、移动表与前后 SHA-256 清单。
- 先准备新文件，再删除明确映射的旧文件。异常后保留备份和 `inspection_required` 标记，供人工检查；避免盲目重放覆盖新编辑。
- 对安装/配置、JNI、资源、脚本运行时、各设置类和公共映射做字节级保护检查。

## 验证清单

- 1.3.2 首页的 `remove_moments_ads`、`quick_terminate`、`fake_scan_camera` 为三个直接开关，无详情提示。其它七项详情入口统一标“单击”；包含多个独立子开关的 `swipe_quote` 与 `sns_anti_recall` 仍在详情分别配置，不把一个子开关冒充整项功能总开关。

### 源码级

- dry-run 计划为 17 个生产文件、4 个测试文件、六个域；目标路径无碰撞。
- 主编辑器完成 UI 改动后执行迁移；回读新包声明与保留设置 import。
- 运行 `--check` 检查新文件、旧路径移除、旧类型引用清零、FeatureAssembly 直接使用新实现、六个稳定 ID。
- 审阅 diff：业务代码、Hook 目标、参数、默认值、缓存 key、配置格式、线程/任务生命周期保持原样。
- `git diff --check`、`git diff --stat`、`git status --short`；迁移备份留在仓库外。

### 构建与设备级（单独安排）

- 对真实生产源码运行防撤回、QQ 点歌、手势工作 Scope、输入模板、调度、本地插件、API102 桥接及生命周期隔离回归，保持原断言与数量。
- 允许构建时，核验最终 DEX 公共 ABI 与基线：原脚本类、方法/字段签名和 static/instance 身份；核对四个核心 JNI SHA-256。
- 元数据真入口、API102、ARM64、目标微信版本/进程门、最终 applicationId 和同证书覆盖安装。
- 保留旧配置覆盖安装、旧备份导入、已有插件目录、默认关闭、十项页面、返回/输入法/深色模式和文件选择器生命周期。
- 性能收益以相同设备/配置下测量为准；单独记录启动、空闲 CPU、统计后台任务数、页面关闭后的引用与内存曲线。

本文是迁移方案与契约清单，实际执行与测试结果由主编辑器回读后记录。
