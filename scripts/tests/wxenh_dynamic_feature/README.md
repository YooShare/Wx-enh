# Wx-enh 分项动态定位依据与离线回归

本目录对应五个受限功能的定位改动。正式实现仍使用 Wx-enh 当前 runtime/Module/UI 入口；未移植参考项目 ModuleEntry、UI 入口、共享缓存或调度器。本分项没有运行 Gradle、下载依赖、读取签名凭据或修改 Own。

目标工作树开始时 HEAD 为 `a3c416c589a6da665ef118b0bf2da4d9681b56bf`；只读参考工作树 HEAD 已实际回读为 `b9863a7be030823f1d53ec0f1db69b07c4d74fec`。两者不是同一份源码。没有本次新增目标微信 APK，DexClub 不可用这一条件由任务提供；本记录只主张实际读到的参考/基线证据及合成回归结果。

## 可核验依据

| 能力 | 实际读取的来源 | 本次采用的约束与边界 |
| --- | --- | --- |
| 聊天完整行绑定 | [参考 SwipeQuoteFeature](../../../../.dev-tools/cross-version-reference/app/src/main/java/h/Hchat/hooks/items/swipequote/SwipeQuoteFeature.kt#L965)、[当前 8.0.80 证据](../../../docs/WECHAT_8080_EVIDENCE.md#L73)、[8.0.76 完整/payload 调用依据](../../../docs/MESSAGE_CARD_LABEL_FIX_EVIDENCE.md#L25) | `MicroMsg.ChattingDataAdapterV3`、`_onBindViewHolder[`、`msgInfo` 同方法；可执行实例 `(holder,int):void`；holder 继承 RecyclerView.ViewHolder 或具有 itemView:View；owner 继承 WxRecyclerAdapter；完整 binder 调用同 holder 的基类完整 binder。payload 是该基类唯一同 holder `(holder,int,List):void`。 |
| 原生消息读取 | [8.0.80 getItem 委托依据](../../../docs/WECHAT_8080_EVIDENCE.md#L77)、[8.0.78 读取依据](../../../docs/WXENH_120_EVIDENCE.md#L225)、[参考消息拆包/字段用法](../../../../.dev-tools/cross-version-reference/app/src/main/java/h/Hchat/hooks/items/swipequote/SwipeQuoteFeature.kt#L1043) | 动态路径要求该 binder owner 的 getItem(int):Object 确实调用唯一实例 `(int):nativeMessage` getter；返回类型必须具有 `field_msgId:long`、`field_talker:String`、`field_content:String`、`field_type:int` 实例字段，允许来自父类。不会把 void/int getter 或任意 storage 包对象当消息。 |
| 原生引用 | [参考 quote 锚点](../../../../.dev-tools/cross-version-reference/app/src/main/java/h/Hchat/hooks/items/swipequote/SwipeQuoteFeature.kt#L1406)、[当前 8.0.80/null 实参依据](../../../docs/WECHAT_8080_EVIDENCE.md#L79) | `invalid quote msg id` + ChatFooter 的可执行实例 `(String,long,宿主引用类型):void` 唯一候选；触摸回调只消费预先安装的 Method。78/80 保留各自已验方法和额外参数类型；动态发现不填入任一版本混淆名。 |
| 模拟相机扫码 | [参考 QBar 查询](../../../../.dev-tools/cross-version-reference/app/src/main/java/h/Hchat/hooks/items/fakescancamera/FakeScanCameraFeature.kt#L110)、[8.0.78 完整 ABI、来源索引及 wrapper 调用边](../../../docs/WXENH_120_EVIDENCE.md#L158)、[8.0.80 完整 ABI](../../../docs/WECHAT_8080_EVIDENCE.md#L89) | 两个精确锚点 `MicroMsg.QBarStringHandler`、`key_offline_scan_show_tips`；完整 16 槽原始类型布局；Activity、Bundle、ScanIdentifyReportInfo 等稳定类型；callback/result 为宿主引用类型，不套用 80 名称；scanner view 类型限制在已证业务包；动态候选还要求同 owner 15 参 wrapper 的直接 caller 边。只处理已证 source=3、scene=4 的 16 槽合同。 |
| SNS 旧主页 gate | [参考双锚点](../../../../.dev-tools/cross-version-reference/app/src/main/java/h/Hchat/hooks/items/moments/SnsAntiRecallFeature.kt#L208)、[78 三个同锚点 boolean 的消歧证据](../../../docs/WECHAT_8078_EVIDENCE.md#L277)、[80 精确快路](../../../docs/WECHAT_8080_EVIDENCE.md#L96) | 精确双锚点；public final 可执行零参 boolean 实例方法；owner 具有 public static final 同类型 singleton 字段；排除已证 `enableLikeCommentCount`、`enableNewAlbumAndNewPreview`、`ImproveSnsConfig` 内联噪声；最后必须唯一。路由独立调度，不以数据库 Hook 成功冒充路由已安装。 |
| 表情收藏上限 | [参考真实实现](../../../../.dev-tools/cross-version-reference/app/src/main/java/h/Hchat/hooks/items/emojilimit/EmojiCollectionLimitFeature.kt#L27)、[功能基线说明](../../../docs/EMOJI_COLLECTION_LIMIT.md) | 参考本身仍是 80 的 `tr.a0.a`，没有额外已证调用边/字段锚点。本次保留该快路；动态只接受 `CustomEmojiMaxSize` 精确锚点且完整 public static、非 abstract/native `():int` 唯一候选，不编造 caller 或其它配置结构。 |
| 视频号详情 | [参考 URI/四参/六参回调实现](../../../../.dev-tools/cross-version-reference/app/src/main/java/h/Hchat/hooks/items/shortvideo/FinderFeedDetailResolver.kt#L141)、[78/80 原生参数与默认位图基线](../../../docs/YOO_201_RELEASE.md#L22) | 已验 78 四参 NetScene 和 80 完整 34 槽 CGI 合同保留。动态只接受 URI 同体构造 `(long,String,int,int)`、继承已有公共能力定位的 NetScene base，并有唯一完整六参响应回调。没有证据证明其它新版 34 槽实参/默认位图，故未知新版不使用 80 mask 或 dispatch descriptor；仅详情补全项不支持。 |

参考中的 firstOrNull/firstNotNull 选择未移植为动态候选决策。动态候选收集完再唯一化；零/多个完整候选返回 null，各功能返回 false，由现有调度器处理。各定位器使用独立偏好名、实时 `DexMethodCache.runtimeKey` 加功能 schema，缓存恢复后重新检查结构；命中缓存不会再次查询 DexKit。所有新增 DexKit 查询都位于现有 `DexInstallScheduler.runDexKitTask`；没有私有重试、sleep 或裸线程。

## 回归入口与结果

运行 [run_wxenh_dynamic_feature_tests.py](../../run_wxenh_dynamic_feature_tests.py)。它只读复用 [现有 Finder 测试](../../run_finder_detail_contract_tests.py) 的边界替身，不编辑该文件，并禁止 Python 生成其旁的 bytecode 缓存。所有合成类、classes、抽出的 DexKit classes.jar 均在系统临时目录，结束自动清理。默认使用外层已有 JDK 21 和 Gradle 发行目录内已有 Kotlin compiler jars；没有执行 Gradle 或联网。

当前执行结果：**73 项断言通过**；完整生产的两项定位器和 Finder resolver 另外直接对随仓真实 DexKit AAR **独立编译通过**。覆盖：

- 78/80 已验完整合同优先使用反射快路，全部快路可用时零 DexKit 查询；已知快路失配后按实际锚点走动态路径。
- 方法/owner/参数引用类型改名后仍有效；同锚点错误签名、static 方法、错误返回类型、已证 SNS 内联噪声被拒绝。
- 零候选和多个完整候选仅当前项失败，不取第一项；上限候选冲突不阻断 QBar、SNS、聊天绑定、引用、详情兄弟能力。
- 消息字段、holder 继承、完整/payload 配对、getItem 调用边、基类 binder 边、QBar wrapper 边和 NetScene 继承缺失时拒绝。
- 描述符缓存复用不重扫，缓存类型失配重新定位，runtime 身份变化重建；取消与包装的 CancellationException 传播，未写成功 descriptor。
- 运行完整 Finder resolver 的已验 78/80 和未知旧合同路径，模拟原生回调取得匹配对象；动态旧合同只走原有网络队列；未知非旧合同不套用 CGI mask；无 Hook 句柄不报告安装成功且可补装。callback 安装状态按 HookRegistry generation 区分。

上述测试的 DexKit 查询结果、缓存、ClassLoader/Android/Xposed/网络均有合成边界；真实 DexKit 的独立编译只验证 API 可编译，不代表实际 DEX 候选能命中。四个其它功能安装器由主代理实际 Android 编译检查，本分项没有执行 Gradle。

## 未验证范围

没有对任何新增目标 APK 或真实设备执行本次功能。未知微信版本只在运行时确实发现上述完整唯一合同后才安装；不能宣称任意未知版本兼容。未确认 15 参扫码、未知新版 Finder CGI 默认参数/调用语义、实际 ART/Tinker、真实相册扫码来源、触摸/输入法、SNS 跳转/评论/数据库呈现、云端表情上限或实际视频下载效果。SNS 本次动态化范围仅路由 gate；评论 `h/i/m/r`、正文 protobuf 与数据库处理沿用基线，本测试没有证明其未知版本语义。

## 追加授权：两处公共定位安全修复

主代理随后明确追加独占授权，只扩展到 [FavoriteVoiceResolver](../../../app/src/main/java/dev/yoo/hooks/api/media/FavoriteVoiceResolver.kt) 和 [SnsInteractionLocator](../../../app/src/main/java/dev/yoo/hooks/api/sns/SnsInteractionLocator.kt)。没有扩展其它生产文件：

- 收藏媒体路径的内存/持久方法通过原签名检查、原评分有效且实际路径已存在时，在候选定位前立即返回；保留原排序/评分/路径物化与下载调用。
- 收藏下载/路径两个直接方法查询、SNS 三个直接类查询都通过现有统一串行门；主线程缓存缺失返回未就绪，不同步进入 DexKit，不新增线程或重试系统。
- 收藏内存 Method 以实时 runtimeKey 与 Class 共同索引；SNS 四项内存缓存携带 runtimeKey 并逐次校验。SNS 不再持有实例 monitor 等待共享 lane，避免与既有 warmup 形成锁序反转，定位仍由共享 lane 序列化。
- 保留所有原业务锚点、原 first 候选策略、动作签名、评分和消息/朋友圈调用语义；查询及 Method 恢复过程的取消继续传播。

[最小源合同检查](check_public_locator_lane_contracts.py) 已通过 **53 项断言**，检查早返回、缓存身份、全部直接查询受共享门控制、UI miss、取消、无私有重试，并逐字比对原评分函数、动作 ABI、下载调用和业务锚点。源合同不是 Android/native 执行测试。上述离线编译入口同时加入这两个完整生产 Kotlin 文件，对随仓真实 DexKit AAR 编译；不运行 Gradle。最终 Android 编译/R8 和设备行为由主代理独立确认。
