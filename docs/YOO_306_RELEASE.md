# Wx-enh 3.0.6 / Code43

日期：2026-12-05。正式版以用户已确认目标场景可用的 **Code42** 为唯一功能基线；源码基准为 `7f4efaf6ba1c87b24ebb14260391687cc5d20709`（Code42 功能加验收文档）。不重新选择旧测试版，不重写已有发布标签。

支持范围不变：微信 **8.0.78 / 3180、8.0.80 / 3220** 精确配对，ARM64 微信进程、libxposed API102，包名 `dev.yoo.wxenh`。原证书、R8、资源压缩与五个 native 库保持；源码默认版本更新为 `3.0.6 / 43`。

## 更新内容

- [修复] 左滑引用后输入框未自动获得焦点的问题，增加真实编辑器定位、输入就绪等待和过期请求取消。
- [修复] 正式纳入自己发送 @成员后取头像作图的已验收修复，不影响原入站与 Bot 路径。
- [修复] 正式纳入预设 UTF-8 读写、增删改后重开和引用图片、消息来源解析兼容更新。
- [优化] 复用脚本 Java 方法与构造器候选，减少预设列表批量构建时的重复反射枚举。
- [优化] 清除生产源码中的测试阶段、状态与性能诊断输出，保留正常错误反馈和公开插件日志接口。
- [优化] 正式源码与共用 Git 统一存放，归档独有改动后退役旧工作树，避免按版本重复保存整套缓存。

## Code42 已验收内容的继承

预设完整字段读写、引用 XML 直接子节点解析、WA 四参历史查询、来源前缀只读恢复、回调方法库存与异常报告均沿用现有实现。详见 [此前兼容修复说明](WXENH_306_TEST40_COMPAT.md) 和 [出站 @来源与用户验收](WXENH_AT80_OUTGOING_SOURCE.md)。

用户确认的成功范围是微信 8.0.80 中，自己通过成员选择器发送 `/gpt 描述 @成员` 后使用该成员头像作图。此反馈不是助手独立观察，也不代表新正式包、其它版本、双 @或引用图加 @均已新增设备验收。

出站来源缺名单标记时的一次目标 1500ms 软等待、一次强身份补读、有界队列和取消逻辑不变；1500ms 不是墙钟最大延迟。保留全体/公告、显式空声明和正常完整来源的立即路径，不增加查询轮询或回调重放。账号 API 的既有缓存边界仍存在。

## 左滑引用焦点

参考用户指定分支的固定快照 [94fd69cb](https://github.com/lucky-cry/Hchat-alt-entry/commit/94fd69cb855ed5fd2cb4e069bd1920ad8ce91088) 中的 [SwipeQuoteAdapter](https://raw.githubusercontent.com/lucky-cry/Hchat-alt-entry/94fd69cb855ed5fd2cb4e069bd1920ad8ce91088/app/src/main/java/h/Hchat/hooks/items/swipequote/SwipeQuoteAdapter.kt)。该快照的焦点延时算法与本地旧算法基本相同，不能把它称为本次上游焦点修复提交。

- 保留本地精确 profile、原生引用入口、引用栏刷新、触摸阈值与右滑/长按复读，不移植目标版本无证据支持的旧 `U0/m.j()` 路径。
- Footer 必须属于被滑消息所在的可见窗口/根视图，不再从其它 Activity 的 decor 或任意已挂载缓存中选取。
- 优先复核 `getToSendEt()` 和共享定位器返回的真实 View，再在该 Footer 内寻找唯一可见、可编辑的输入控件；不把普通 TextView 或其它 Footer 的编辑器当目标，不改共享发送 Hook。
- 只保留最新引用请求；采用弱引用、有限就绪重试和独立主线程回调。输入缺失、布局或窗口未就绪时不会立即放弃；会话/开关变化、detach、销毁和旧请求交付均有取消检查。
- 在真实编辑器和窗口获得焦点、输入连接就绪后只请求一次 `SHOW_IMPLICIT`，不使用 `SHOW_FORCED`。不调用 `performClick`，不改文本、selection、composing span 或 @span；不靠 `hasFocus()` 或 `showSoftInput()` 返回值宣称键盘已显示。

实现见 [SwipeQuoteInputFocus](../app/src/main/java/dev/yoo/feature/gesture/SwipeQuoteInputFocus.kt) 与 [原生手势接线](../app/src/main/java/dev/yoo/feature/gesture/SwipeQuoteFeature.kt)。Android 对窗口焦点和输入连接的要求参考 [官方输入法可见性说明](https://developer.android.com/develop/ui/views/touch-and-input/keyboard-input/visibility#ShowReliably)。

## 预设列表开销与最小优化

只读审阅已脱敏的点击链确认：打开预设列表时只读/解析一次 JSON，但在弹窗显示前同步创建全部条目和监听器；不是每条重复读文件，也没有证据证明打开链联网。条目数和总描述字节数都可能影响耗时，尚未唯一确定设备上的主要瓶颈。

本次仅在 [Bridge](../app/src/main/java/bshrs/Bridge.java) 增加每引擎、按真实 `Class` 身份区分的 **64 类 LRU** 候选元数据缓存：

- 保留公开方法后接各级 declared 方法的原顺序与重复项，构造器独立懒枚举。
- 每次仍按实际实参执行原重载评分、static/varargs 过滤、兼容参数转换及异常传播，不缓存最终重载、返回值、receiver、参数、预设 JSON 或 UI。
- 添加新的 ClassLoader 和关闭引擎时清空；不同引擎、同名不同 ClassLoader 不串用。没有生产 hit/miss 统计、测速日志或测试开关。
- Rust/JNI 协议与 native 库不变，未改用户脚本、预设数量/顺序/内容、配置文件或生图请求流程。

### 82 项合成 A/B 实测

使用相同既有 Linux HOST native 库、真实生产解释器/JNI 与固定中文/emoji 的 82 项合成 JSON；两份独立 JVM 分别编译冻结 Code42 桥和当前桥。冷指新引擎，不是冷 JVM。每项名称、描述、顺序及第 0/41/81 项监听器完整校验，检查更新内容和关闭重开。

| 阶段 | 样本 | Code42 中位数 / p95 | 当前中位数 / p95 |
| --- | ---: | ---: | ---: |
| 新引擎首次构建列表 | 5 | 95.20 / 146.03 ms | 61.43 / 95.84 ms |
| 同引擎预热后构建列表 | 20（先预热5次） | 66.76 / 75.65 ms | 54.07 / 70.43 ms |

此样本中位数约减少 35% / 19%，只是 JSON 解析加合成控件批量构造绑定；**不含真实文件 byte[] 往返、Android View 布局/首帧或真实插件界面，不能当成真机弹窗提速承诺**。不设置未校准的绝对耗时通过门槛。若真机仍慢，需区分整文件跨 JNI 成本与完整 UI 构造，不用减少预设或复用过时 JSON 来掩盖。

复现入口：[反射候选 A/B 回归](../scripts/run_reflection_candidate_cache_tests.py)，`--baseline-bridge` 指向从基准提交提取的桥源码，`--native-library` 指向既有 Linux HOST 库；禁止将 HOST 库装入 APK。

## 测试日志边界

清理仅针对纯测试诊断路径；保留真实 ID/状态校验、原生刷新、业务 guard、异常处理、事务恢复、公开插件 `log`、用户日志功能和崩溃记录。测试输出仅在外部 runner/fixture，不打入生产诊断开关。实际清理范围与源码检查结果记录在随包验证文件。

## 项目整理与交付约束

唯一正式本地项目是 `/root/workspace/Hchat-alt-entry`，共用 Git 原本就在其中。迁移前对两份旧 dirty 工作树的独有文件和二进制 diff 归档并逐项校验，使用保护引用和 Git bundle 保留历史；随后确认正式 1508 个跟踪文件与基准逐字节相同，再退役三个旧工作树。未使用 `git clean -fdx` 或 `git reset --hard`，没有删除签名、离线依赖或用户插件配置。

正式发布使用新标签 `v3.0.6` 指向实际构建提交；仅快进同步正式源码，不改旧标签/Release、不触发 Actions、不改变仓库可见性。APK、精确提交源码 ZIP、验证 TXT/JSON、SHA-256 同次生成，远端上传后回读核验。构建、包装、DEX、签名、下载资产和清理的实际结果以随包验证附件及本地维护记录为准，不把计划当成已完成。

## 设备仍需确认

安装正式包并彻底重启微信后，确认左滑引用时输入光标与输入法、冷进/切会话、连续引用、键盘已开/收起和现有草稿；再观察预设列表实际打开速度。无需重新转换预设或替换脚本。设备操作、安装、发送和线上图像服务未由助手自动执行；已正常的 Bot、8.0.78 @、引用图及预设内容不做额外改写。
