# wx-enh 3.0.7 跨版本加载测试（Code45历史记录）

> 下文记录Code45第一轮的实现与当时边界。Code46已利用真实80/81样本完善Finder CGI、扫码调用边和评论wire语义，当前说明见 [未知版本兼容v2](WXENH_UNKNOWN_COMPAT_V2.md)。下文“未取得新APK”“未知评论关闭”等描述仅保留其当时状态，不再代表当前代码。

## 目标与范围

本次只修改 wx-enh，基线为 `a3c416c589a6da665ef118b0bf2da4d9681b56bf`（3.0.7 / Code44），没有对 Own 执行写入。

目标是把“是否允许模块进入当前入口”和“某项微信内部能力是否已找到”分开：未知微信版本可以进入 wx-enh 现有初始化链，功能逐项依据实际特征与合同决定是否安装。无法唯一定位或结构不满足时，只跳过相应能力并保留有界补定位机会。

这不是“所有未来微信版本全功能可用”的承诺。没有取得本轮新增目标微信 APK，也没有进行 Android 设备安装或真实微信操作。

## 参考依据与没有移植的部分

只读研究参考项目 `Hchat-dev/Hchat-alt-entry` 的 `alt-entry` 固定提交：

```text
b9863a7be030823f1d53ec0f1db69b07c4d74fec
```

参考内容包括其 `h/Hchat/dexkit` 定位器、定位缓存、公共 API 与 Hook 调度/功能安装机制。具体锚点与方法形状记录在：

- `scripts/tests/wxenh_dynamic_feature/README.md`
- `scripts/run_wxenh_local_binding_tests.py` 及对应夹具
- 已有 `docs/WECHAT_8078_NOTICE_FIX.md`、`docs/WECHAT_8080_EVIDENCE.md`

参考项目自身也有缓存身份只比较前七段、部分固定设置 Activity 等限制，没有照搬这些缺陷，也没有把参考设置页描述成已经具备本次新增的动态 Activity 定位能力。

**没有采用参考项目的 `ModuleEntry`、经典 Xposed 加载入口或列表式设置入口。** 仍然使用：

```text
META-INF/xposed/java_init.list
  → dev.yoo.runtime.YooModule（libxposed API102）
  → Application.attach 前置宿主资格检查
  → HostRuntime / 真实 Application.onCreate
  → FeatureManager / 原设置顶栏与各功能
```

保留 `dev.yoo.wxenh` 安装标识、`dev.yoo` namespace、原 JNI/native、配置/插件路径、现有设置 UI 及进程范围。

## 加载资格与已知合同

`HostLoadPolicy` 负责基本加载资格：精确 `com.tencent.mm`、既有主进程和 `:appbrand0..4`、64 位、有效版本元数据。系统进程、其他包和原先排除的进程仍不加载。

`WeChatHostProfile` 仍严格表示已有 APK 证据的精确合同：8.0.78 / 3180 与 8.0.80 / 3220。它不再控制全模块是否启动，而是供已知版本的反射快路与特定协议证据使用。

未知版本会被标为未验证。它不能借用 8.0.80 的混淆名冒充已适配，也不能因进入初始化就被记作全部功能可用。

## 当前顶栏入口的未知版本定位

- 保留 `MainSettingsUI` 已知类快路。
- 快路失配后，从已有证据中的 `BaseSettingPrefUI` 继承结构寻找候选。
- 验证实际 Activity、可执行生命周期方法及当前三参数原生菜单能力，必须唯一匹配。
- 继承锚消失、候选为零或不唯一时，设置入口单项关闭，不改用参考项目的其他入口设计。
- 顶栏和加号菜单分别报告真实安装结果；部分安装失败回滚，只有失败部分通过同一串行门有限补装。

## 公共定位与缓存

### 运行时身份

完整、版本化的 key 包含包名、versionName、versionCode、clientVersion、实际加载的补丁信息、APK 时间戳、稳定 ClassLoader 结构及功能 schema。不会忽略尾段，也不会把磁盘上“最新但尚未加载”的补丁当成当前进程。

稳定结构相同的冷启动可以复用描述符；当前 loader 改变时，成员须重新在当前 loader 中恢复并验证 owner、参数和返回类型。没有用每次启动随机对象地址让持久缓存必然失效。

### 分项缓存与扫描屏障

- `DexMethodCache` 按完整运行时身份和功能名分区；坏项只使当前项 miss，不清空兄弟项或其他运行时缓存。
- 方法列表与类列表按整体恢复，拒绝缺项后返回部分列表或 null 成员。
- `DexFinder` 公共快照按运行时分区，方法描述符包含完整返回类型；一次读取元数据/描述符快照。
- partial snapshot 中的有效成员仍可恢复；全局完成标记不再阻止缺失能力补定位。
- 公共能力分别记录 READY / NO_MATCH / FAILED，并有独立的当代重试预算；成功成员不会因兄弟失败全部重扫。未命中不被永久当作安装成功。
- `isWarmupComplete()` 和 `Events.DexReady` 只表示这一代公共扫描屏障完成，**不表示全部 API 已安装**。调用方仍要检查实际能力。
- 普通功能继续使用既有共享 DexKit 串行门和有界调度；取消异常不转换为安装成功。
- 公共无参定位在非owner线程缺项时只登记既有调度器补定位，不持有finder监视器等待全局门；成功补定位会保存当前项状态与快照。参数化原生场景查询在后台以不持有finder锁的方式串行，UI不扫描，并复用运行时分区缓存。
- 用于延后补定位的自有方法名由既有DexFinder公共脚本ABI keep规则保留，最终R8 APK另逐项检查这些方法的实际DEX定义。

公共网络队列不再只依赖红包请求类：在请求类型定位后，使用实际已定位的文本、转账、拍一拍、协议基类等独立验证。未知版本要求候选唯一，且发送入口参数确实能接收该请求类型；不能仅凭旧混淆类名或反向子类关系选中普通业务方法。

## 本次独立特征定位

| 能力 | 实际策略与失败边界 |
| --- | --- |
| 聊天完整/payload 绑定、消息读取、引用 | 字符串锚点结合 binder、item、消息字段及调用关系；保持已知合同快路，未知要求完整且唯一 |
| QBar 扫码 | 完整16参数结构与已证实调用边；15参数路径没有充分证据，不安装 |
| 朋友圈旧主页路由 | 真实字符串、实例/单例及方法结构；路由失败不阻断数据库保护 |
| 表情收藏上限 | 业务锚点加 public static `()I` 完整结构，歧义时跳过 |
| Finder 详情 | 保留78 NetScene / 80 CGI合同；未知仅支持有URI、四参构造、NetScene及完整回调依据的旧合同。未知现代CGI参数/default-mask没有证据，不套用80描述符 |
| 数据库 wrapper | 已知精确类快路；动态路径同时要求业务字符串、完整 wrapper 形状和唯一候选 |
| 本地系统提示 | 四个实际系统消息锚点及直接调用边，绑定完整构造、存储、setter、dirty/flag合同；可选 clock/server-ID lookup 独立失败关闭 |

本地消息 API 只消费后台已验证的不可变绑定，回调不临时启动 DexKit。原 status=6、flag 原值 `|8`、单次插入、每次重新获取账号服务/存储及零网络发送语义保留。

已知 profile 快路失配但动态合同成功时，后续可按该运行时的完整动态合同恢复缓存；可用的 known 合同仍优先，不能被另一套动态缓存绕过。

**朋友圈评论子能力另有边界：** 基线的 `h/i/m/r` DTO 语义只在已有精确合同有证据。动态 router 不证明这些字段语义；未知 profile 下评论防撤回子能力关闭，避免盲改协议对象。数据库/路由能力仍独立判断。

收藏路径命中有效缓存且已有路径存在时立即复用，不再无条件扫描。收藏与 SNS interaction 的剩余直接查询已进入共享串行门；主线程 miss 返回未就绪，不同步扫描或新增裸线程。

## 安装与失败隔离

- `FeatureManager` 的开关判断异常只跳过该项，不再默认启用。
- 配置通知的 feature ID/回调异常与其他功能隔离；原生命周期、卸载与 generation 租约保留。
- 公共 API 发布、每项 hook 安装与预热分别隔离；前一个 API 失败不会阻断后续 API。
- API 成功以真实 hook 状态判断；预热不再通过 finally 无条件报告安装成功。
- 扫描后的网络新候选与 Pat 目标保留一次幂等补装；数据库补定位是独立任务。
- `FeatureManager` 的生命周期登记不代表每个底层能力都已就绪；实际可用性由具体 API/定位合同及 hook 结果决定。

## 测试包与验证记录

测试包使用环境变量指定 `3.0.7-compat-test / Code45`，包名仍为 `dev.yoo.wxenh`，由本机原 wx-enh 签名工具构建。源码默认的3.0.7 / Code44不作为正式发版被改写。

本轮保留 Release R8 和资源压缩，不修改签名材料，不创建 tag、提交、推送或 Release，也不触发 Actions。

相关回归入口：

```text
scripts/run_cross_version_startup_tests.py
scripts/run_wxenh_cache_isolation_tests.py
scripts/run_wxenh_dynamic_feature_tests.py
scripts/run_wxenh_local_binding_tests.py
scripts/run_wx8080_binding_tests.py
scripts/run_dex_capability_tests.py
scripts/run_database_wrapper_contract_tests.py
scripts/run_finder_detail_contract_tests.py
scripts/run_notice_fix_tests.py
scripts/run_wx8080_sns_comment_tests.py
scripts/tests/wxenh_dynamic_feature/check_public_locator_lane_contracts.py
scripts/verify_wxenh_source.py
scripts/run_yoo_no_agreement_tests.py
```

合成测试中的 Android、DexKit 查询结果、微信类、网络、数据库或 Hook 分发均按各套件声明使用边界夹具，不能当成 ART 或真实微信多版本验收。APK 构建、签名和结构核验的实际结果随测试产物提供；未通过的步骤不会记成已通过。

本次跳过 `lintVitalAnalyzeRelease` 和 `checkReleaseAarMetadata`，不宣称这两项检查通过。

## 设备验收清单

- 先备份配置，确认测试APK的包名和证书，再覆盖安装、保持原微信作用域并重启微信进程。
- 记录微信完整版本名/Code、APK SHA-256、补丁状态、Android/框架版本、主体或分身及ARM64。
- 验证主进程冷启动、原设置顶栏和加号入口、反复进退设置页、关闭/开启功能与重启后状态。
- 分项测试消息、防撤回、引用、扫码、朋友圈、视频号和本地脚本，区分定位、安装、回调与业务结果。
- 一个能力未匹配时检查其他无关功能仍可工作，不能把单项未适配记作全模块失败。
- 检查缓存命中、微信版本/补丁改变后的首次定位、重复hook、取消/卸载和多模块共存。
- 不同未知版本、热更新、Android ART/Xposed实际行为和用户真实插件均未在本次自动操作中验收。没有对应样本时应持续标为未验证。
