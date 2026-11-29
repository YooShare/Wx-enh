# Wx-enh 1.2.0：四项功能、纯净界面与兼容优先重构

## 范围与覆盖更新

目标保持为微信 `com.tencent.mm` / `8.0.78 (3180)` / ARM64，真实 libxposed API102。
模块版本 `1.2.0-wx8078-api102`，Code4；安装包名仍为 `h.Hchat.wx8078`，沿用 1.1.0 证书、`Hchat8078/` 配置与本地插件目录，支持覆盖更新。

原有聊天防撤回（含 1.0.1 提示修复）、朋友圈/评论防撤回、用户接口点歌、完整聊天定时任务、快捷终止、本地插件均继续保留。排除朋友圈定时、Agent、在线市场和终端的产品范围保持不变。

新增：

| 功能 | 实现与范围 |
| --- | --- |
| 滑动手势 | 复用聊天左滑引用、右滑复读、长按 +1；适配 8.0.78 的真实 adapter 和原生引用接口，保留原手势阈值、媒体/语音重复与选择配置 |
| 去除朋友圈广告 | 复用上游对 `com.tencent.mm.plugin.sns.storage.ADInfo(String)` 的构造拦截，由设置实时控制；不将它描述成新增了列表广告 ID 去重/服务端过滤 |
| 输入框提示 | 保留自定义模板、七个变量、自然日本地发送统计与原有开关；按消费者生命周期管理观察与后台刷新 |
| 模拟相机扫码 | 复用相册/长按识别转相机来源的行为；只接受目标版本确认的 16 参入口，仅修改 source 与 getA8KeyScene，不改变 scanUIScene、二维码正文或其余参数 |

所有新增开关默认关闭。配置入口继续为微信 → 我 → 设置 → **Wx-enh**；首页按聊天、朋友圈、扩展分组列出十项功能。

## 纯净玻璃视觉

重新阅读指定 `Kyant0/AndroidLiquidGlass` 固定提交与 catalog 的 Button/Toggle/Scaffold 实现。官方演示中的彩色背景是可选壁纸，并非库的必要条件。

- 去掉所有大色团、椭圆和背景渐变。浅色为 `#F7F8FA`，深色为 `#17191B`。
- 强调色统一为低饱和薄荷 `#3D8B78` / `#74B8A3`，保留清晰正文对比。
- 公共卡片最大圆角 20dp，普通/frosted blur 为 6/12dp，lens 为 3/4dp；减弱高光、边框和外阴影。
- 仍使用真实 Backdrop 采样。顶栏/底栏继续采样滚动内容，正文不模糊，保留输入法、滚动、返回路由及实测底部避让。
- 新增轻量矢量 W+ 图标，避免沿用原项目位图标识。
- 旧系统继续使用已有兼容表面，不关闭设置和功能来节省资源。

细节见 [液态玻璃说明](<WXENH_LIQUID_GLASS.md>)。APK 中保留官方库的原 LICENSE/SOURCE 记录，界面不恢复致谢区块。

## 产品代码重构

重构限于产品自身的组织与导航边界，避免批量改名破坏脚本、反射或 JNI：

- `dev.wxenh.runtime.WxEnhModule`：真正的框架入口，位于 `META-INF/xposed/java_init.list`。
- `dev.wxenh.runtime.HostRuntime`：保留原包/版本/进程门与实际 Application.onCreate 后的初始化顺序。
- `dev.wxenh.product.FeatureCatalog`：唯一不可变的十功能目录，保留原配置 ID。
- `dev.wxenh.product.FeatureAssembly`：装配 12 个内部组件（2 个支撑 + 10 个用户功能）。
- `dev.wxenh.ui.FeatureScreens` / `WxEnhTheme`：只暴露实际出货页面的导航与统一中性主题。
- `dev.wxenh.scan.ScanSourcePolicy`：提取实际扫码参数变换为可单测的产品契约。

`h.Hchat.ModernEntry` / `ModuleEntry` 保留薄二进制兼容门面；公开 WA/脚本 API、模型、配置名与 JNI 名称继续保留。没有把全仓改包名或删除旧配置当成重构。原功能实现的来源和第三方声明仍留在源码文档中。

## 生命周期与内存

按实际引用链修复，而非降低功能、盲目缩小历史缓存或宣称进程零泄漏：

- 文件选择请求的 owner、回调与取消/销毁生命周期绑定，避免静态桥长期持有 Activity 和编辑页。
- 错误 owner 的结果不能清掉另一个有效请求；取消后的晚到结果需要正确回收临时资源，成功交付的资源不误删。
- 页面关闭和 Activity 销毁清理本页 pending；解绑后的订阅 token 释放 listener 引用。
- 手势 runtime 的语音准备任务、延迟回调和消息行引用纳入销毁流程；后台语音准备与主线程提交前复查作用域和账号，延迟键盘请求只弱持有 footer。
- 输入框提示使用自己的 Handler 和弱目标回调，销毁时清队列、阻止晚到绑定并在原提示仍归本功能所有时恢复；统计订阅 token 解绑后清空 action。
- 共享统计仓库的原自然日/Unicode/刷新逻辑、全局监听和共享 worker 保持原行为，没有在本次最小修复中做消费者计数式大重构。不能把输入框关闭描述为已关闭整个共享统计仓库。

详细问题证据与实际改动见 [生命周期修复](<WXENH_LIFECYCLE.md>) 与 [手势/输入提示](<WXENH_GESTURES_HINTS.md>)。隔离生命周期契约可验证引用/任务释放路径，不能代替手机内存剖析；本轮没有编造实机内存下降百分比。

## 功能完整前提下的包体优化

1. 产品导航只有实际十个页面作为根。原已排除功能的界面不再从总 dispatcher 可达，允许 R8 去掉相关无用代码，而不是只藏首页按钮。
2. 保留脚本解释器、DexKit、Silk、崩溃和图形依赖；只排除产品早已关闭的 Agent/Ubuntu 终端专用 `proot/loader/link2symlink/termux` native 文件。
3. 终端类的强制 keep 改为允许裁剪但保留命名规则；公开脚本与 JNI 必需 keep 继续存在。
4. 从 1.1.0 的公共接口依赖提取小型兼容映射，防止 R8 重新分配公共方法描述符中的类型名；不把 101 MB 全应用混淆映射打进 APK。
5. 用最终 DEX 对比保留的公共脚本类/成员，用 SHA-256 对比 Rust/DexKit/Silk/崩溃库。体积对比以同证书 1.1.0 的真实 5,138,938 字节基线进行。

最终同证书产物为 **4,363,990 字节**，比 1.1.0 的 **5,138,938 字节**减少 **774,948 字节（15.08%）**；新增四项功能后仍实现缩小。公共兼容比较通过：**45 类、1,322 个成员**；仅明确排除基线中三个 R8 自动注入且源码未声明的 synthetic outline/lambda 助手，真实 bridge、Kotlin default/accessor 与其它公共成员仍逐项比较。四个核心 JNI 库逐字节一致。

## 最终安装包与回归结果

- APK：`Wx-enh-1.2.0-wx8078-api102.apk`。
- 大小：4,363,990 字节。
- SHA-256：`32050928abb8b784910eeeae63fb6988fa3955cceab5bf6c6e88bc145b9ba20b`。
- 标签 Wx-enh、Code4、包名 `h.Hchat.wx8078` 已从最终 manifest 解析核验。
- v2 签名通过，证书与 1.1.0 逐字节一致；证书 SHA-256 为 `e5de4d79389ff7d27bfad011dfeb3093e3ac1975cdd3b8587cfbbbe4948fde29`。
- Release/R8/资源压缩完成；主 DEX 有效，共 5,295 个类；真实新入口、API102 元数据、微信作用域、compileOnly 边界、ARM64 和 ZIP CRC 通过。
- 96 项 JUnit 用例通过（撤回22、点歌12、调度26、本地插件8、产品/扫码/进程13、手势工作scope/输入模板15），另有 4 项生命周期所有权契约与 56 项 API102 桥接断言通过。严格计数套件跳过 0。
- 输入框最小 Handler/弱目标修复和页面宿主挂接由源码及整合编译核对；隔离测试不替代 Android Handler/View/Composition 或真实统计数据库运行验证。
- 已执行 `git status --short`、`git diff --check`、`git diff --stat`，差异检查通过。

覆盖安装后强制停止并重新打开微信，在设置 → Wx-enh 按需打开新增四项。原配置和已有功能保留。真机广告、扫码、手势、输入框渲染以及实际内存曲线仍需设备回归，本报告不将静态证据或隔离夹具通过等同于实机结果。

## 验证方法

- 目标 APK 17 个 DEX 哈希与原基线一致，按指令边界核对四项定位/调用/字段；详细证据在 `WXENH_120_EVIDENCE.md`。
- `scripts/run_product_contract_tests.py` 执行真实 FeatureCatalog、ScanSourcePolicy 和精确主/AppBrand 进程范围，既有 15 参/未知类型不误变换。
- `scripts/verify_public_compatibility.py` 对比最终 APK 的保留公共类、方法/字段描述符与核心 JNI 字节。
- 原撤回提示、QQ 点歌、聊天定时、本地插件、API102 桥接回归继续执行；新增生命周期和手势/统计套件单独记录严格执行数量。
- Release 保留 R8 与资源压缩；核验主 DEX、真实新入口、API102 作用域/compileOnly、ARM64、标签/Code4、ZIP CRC、v2 签名及同证书覆盖。

测试仅访问 APK、项目与临时夹具，不读取真实聊天库、不创建或执行用户任务、不运行用户插件或代发聊天。真实 ART 挂钩、扫码业务、广告展示、手势交互、闹钟/消息发送及 GPU/键盘渲染效果需要覆盖安装后的设备回归。
