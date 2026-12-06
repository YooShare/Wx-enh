# Wx-enh 运行时部分兼容（未发布源码）

## 目标与发布状态

用户要求：**复用上游跨版本逻辑，设置入口不变**。目标是合法未知微信不再因版本号被整个模块拒绝，能定位且满足调用合同的能力继续尝试，失配仅停用对应能力；不要求所有功能在未来版本均可用。

本次基于正式3.0.7 / Code44的 `a3c416c589a6da665ef118b0bf2da4d9681b56bf` 修改，未提升版本号、构建或发布APK，未改变既有标签和Release。已安装3.0.7不会因源码提交自行获得本改造。下文是实现边界，不是未来微信设备验收声明。

参考上游固定提交 [`b9863a7be030823f1d53ec0f1db69b07c4d74fec`](https://github.com/Hchat-dev/Hchat-alt-entry/commit/b9863a7be030823f1d53ec0f1db69b07c4d74fec)：复用不做精确版全局封锁、当前宿主定位、描述符缓存和逐功能安装的策略；不是将上游完整模块覆盖本地。原许可证、来源声明和现有第三方组件保留。

## 1. 加载资格与精确Profile分离

- `WeChatHostCompatibility.canAttempt(versionName, versionCode)`只验证版本名非空、Code为正；包名、首包、ApplicationInfo、精确进程与64位检查仍由API102入口执行。ARM64打包及native策略不变，不扩大进程白名单。
- `YooModule.isSupportedHostVersion`与`HostRuntime`共享该加载策略，不再要求精确78/80才进入初始化。
- `WeChatHostProfile.forVersion`仍只接受8.0.78/3180、8.0.80/3220；未知版或name/code交叉错配不会得到任何精确Profile，不会假装成80。
- 当前DEX的结构/字符串规则如果不再成立，该能力返回未就绪；允许初始化不是已证明全能力可用。
- Application.onCreate、当前Context/Tinker ClassLoader选择、共享managed DexKit与统一串行门保持。使用当前loader并不保证sourceDir分析包含所有热补丁代码。

## 2. 设置入口和界面严格不变

设置仍位于**微信【我→设置】右上角原生 Wx-enh 文字入口**，仍调用原有`SettingsUI.show`与Miuix页面。主设置类、原生菜单ID、生命周期Hook、入口定位器、页面、功能目录、开关和配置键均不因本次兼容改造改变。

不恢复上游的旧Preference、SettingItem插入、Launcher Intent、加号配置入口或长按配置入口；共享加号菜单原有快捷终止行为保留。Agent、市场、协议门和未注册旧功能不恢复。

本次只隔离初始化时非必需的Mars媒体Hook、可选Silk加载和异常记录器失败，避免它们抛错时直接阻断后续设置及其它功能；DexKit本体、基础Context、设置入口本身的宿主类/原生方法仍是共享条件。**本次没有实现“无DexKit也一定能打开设置”的新引导架构，也不能保证未来微信彻底改版后入口仍存在。**

## 3. 本次动态能力

### 聊天行绑定、手势与复读

已验证78/80保留原精确full-bind、payload-bind、item、quote映射和手势业务。

未知Profile时，在统一安装线程组合以下证据，不从触摸回调查询DexKit：

1. ChattingDataAdapterV3 / `_onBindViewHolder[` / `msgInfo`锚点，具体非static/nonabstract的`void(holder,int)`，并检查WxRecyclerAdapter继承关系。
2. `holder` / `payloads` / `itemView`对应的`void(holder,int,List)`，与完整绑定使用同一holder且owner在同一继承链。
3. 稳定`getItem(int):Object`桥接方法调用的唯一typed消息访问器；消息类型须具已知的msgId/talker/content/type字段，完整绑定与getter均涉及该消息类型字段。
4. holder根View选择拒绝歧义；四个依赖描述符作为整组缓存，部分恢复不当作完整成功。

左滑引用另需ChatFooter、`invalid quote msg id`和`void(String,long,引用类型)`；由于现有调用传第三参null，未知版还要求可读的已知Nullable参数注解。仅有引用类型不等于允许null。宿主通常可能只保留BINARY注解，无法读取时**仅左滑引用关闭**，不吞掉左滑原事件；右滑复读/菜单在自身绑定与发送完成入口就绪时仍可独立工作。复读继续复用当前原生消息与既有重发链，不造未知MsgInfo或dummy参数。

### 模拟相机扫码

精确78/80的完整16参合同不变。未知Profile使用上游QBar双精确日志锚点，结合完整16参类型、callback形状、结果对象序列化结构，以及已知scanUIScene/source/getA8KeyScene角色日志和callback调用边；只接受唯一候选。

不再拼接runtimeKey末段作为schema。Hook保存实际句柄，失败返回false有限补装，销毁后旧回调失效。改写仍只调用原`ScanSourcePolicy`，不改二维码内容、相机识别或参数含义。

既有资料虽列出15参历史形态及source位置，但没有完整尾部合同，本次不猜；未知15参单项不启用。

### 朋友圈

- router按`enableFlutterSNSPage`与SnsRouter双精确锚点、具体非static的`boolean()`唯一定位，未知版不依赖旧混淆类名。
- 数据库Hook与router使用两个独立Boolean任务，互不将对方的成功当作自己的安装成功；安装失败可有限补装，持有句柄并在销毁时清理。
- 保留初始化时不扫描DEX的数据库Hook提前尝试，WARMUP任务再补齐wrapper，避免将提前尝试误标为全终态。
- 未知版没有h/i/m/r评论字段语义证据，评论恢复关闭；也不按固定protobuf field 5重写或追加内容标记，保留未知`content`/`field_content`二进制缓冲区。原来按明确表名/列名处理的sourceType保护和contentDesc文本标记仍保留；两版精确Profile路径不变。

### 数据库wrapper

已验证两版仍使用既有精确owner与反射快速绑定。未知版只在公共API背景预热/补装路径查询`MicroMsg.SqliteDB`和`sql is null `候选；要求完整Cursor(String,String[])查询、实例long插入及int更新合同，按实际Class类型验证，多个合格owner或不同名称查询歧义拒绝。

动态发现版本标记与描述符一同缓存；恢复需标记和完整形状均有效。缺wrapper不会把整个全局快照当成完全不可用，也不会因全局解析已结束就跳过该能力修复。早期数据库观察器的反射修复不会查询共享DEX。

## 4. 保持单项关闭的未知语义

- **本地系统提示插入与原消息排序时间读取**仍需要已验证Profile。getter/setter、serverId与msgSeq差异、dirty标记没有动态语义证据时，不按同形状猜测，不直接SQL写入。聊天撤回保护与提示插入结果仍按原有独立语义处理。
- **视频号主动详情请求**仍只接受已验证NetScene/CGI参数合同；URI或34参形状不足以推导Kotlin默认mask和请求字段。未知Profile仅停用这项主动查询、限一次明确诊断，不发送探测请求，不套80参数。
- Finder已验证合同新增constructor/callback/dispatch必须属于同一实际Class owner的组合校验，防止缓存将同名异loader成员混搭；现有78/80请求实参保持。
- 原文本、输入上报、媒体等已有动态定位路径继续沿用；本轮不声称重写、证明或统一加固了每一个保留的公共API。某能力找到方法仍不等于调用阶段的账号、数据或服务已就绪。

## 5. 缓存与局部失败

- `DexMethodCache.ensureSchema`增加独立`cache.schema`，schema变化同步清旧描述符；不能将schema拼在runtimeKey最后一段，因为当前同运行时比较有意忽略loader后缀。
- 宿主包体/版本/补丁身份变化清库时保留schema，所有load/save/constructor/list/clear路径共用相同对象锁。描述符仍以当前ClassLoader重新解析；不是每次启动无条件重新扫描。
- 列表任一描述符无法解析时整组未命中，避免只恢复部分成员却当作完整能力。跨进程读取只读共享缓存。
- `FeatureManager`已有逐功能onInit/install异常隔离；本次将isEnabled抛错改为跳过本功能，不再默认启用。不会静默改用户保存的开关。
- `DexInstallScheduler`既有Boolean有限补装、串行门和卸载代次保留；其“installed”只代表对应安装任务约定完成，不是功能在未来宿主上的端到端验收。

## 6. 验证与未覆盖项

使用已有离线JVM/Kotlin依赖运行实际生产策略、缓存、FeatureManager、精确绑定及合同检查；最小Android prefs、DexMethod查找、Hook/回调边界与真实ART分别标明。设置与UI做字节零改动及源码契约检查，不将其写成设备渲染验证。

基线两份APK的精确映射与部分业务字符串/调用边/字段证据来自既有8.0.78、8.0.80静态报告；本次重新只读核验同两份APK的SHA-256、15个原生方法及选定语义边，每版56项检查通过。不代表将真实生产resolver放入ART执行。本次无其它8.0.49/58/66/68/72/74/76/77样本的新增验证，也没有尚未发布的未来APK可验收。

本轮实际通过结果：

| 范围 | 结果 | 不能替代的验证 |
| --- | --- | --- |
| 生产加载策略、缓存与Feature/Manager | 14组、256断言 | DexKit/ART解析、Android磁盘或跨进程并发 |
| 两版精确绑定与加载策略分离 | 242断言 | 真实框架初始化时序 |
| 6个主validator及动态helpers、SNS buffer守卫 | 20个原样提取方法体、1191断言 | 真实DEX搜索/调用边、完整能力安装和序列化 |
| 数据库合同与生产listener边界 | 146检查 | 当前DEX候选定位、真实写库 |
| Finder合同与完整生产resolver | 319断言 | 真实网络/回包或服务端行为 |
| 既有手势工作域/提示/总开关；本地提示API | 分别27、22测试 | 触摸、IME、数据库持久化 |
| 现代API102桥、文本请求/缓存及源码范围 | 56桥断言，其余脚本通过 | ART Hook/真实发送 |
| 设置/UI/native/版本/元数据保护 | 64文件与3.0.7逐字节一致，设置/UI静态脚本通过 | 实机布局与入口效果 |
| 完整修改源码离线类型检查 | 真实SDK37.1、API102、DexKit依赖下Java/Kotlin通过 | 全量干净构建、Gradle、R8、APK或实机 |

最后一项复用现有3.0.7未改动类作为项目依赖，新编译只写临时目录；不是使用测试桩通过编译，也不是全应用重新构建。独立审查发现的未知SNS raw protobuf改写已在`markContentBytes`入口拦截，并以null/78/80和两字段/missing-key边界重新回归；27项新增守卫断言包含在1191内。

回归入口（均不运行Gradle或真实微信）：

```sh
python3 scripts/run_future_host_compat_tests.py
python3 scripts/run_wx8080_binding_tests.py
python3 scripts/run_wxenh_binding_validator_tests.py
python3 scripts/run_database_wrapper_contract_tests.py
python3 scripts/run_finder_detail_contract_tests.py
python3 scripts/run_yoo_no_agreement_tests.py
python3 scripts/verify_wxenh_source.py
python3 scripts/verify_yoo_modern_settings_entry.py
python3 scripts/verify_yoo_ui_source.py
node scripts/run_send_text_request_compat_tests.cjs
```

新future-host测试直接编译实际策略、缓存和Feature/Manager，DexMethod与内存prefs只是显式边界，不证明真实DexKit解析、磁盘提交或跨进程并发。validator测试原样提取生产校验函数及动态结构helpers，不证明整条真实DEX搜索或调用语义；其它回归各自保留类似边界。

完整本轮结果、源哈希和命令日志随交付记录保存。**未执行Gradle、R8、APK打包、安装、微信/框架实机操作、真实发送/写库、用户插件或配置迁移；没有承诺所有未来版本零维护。**
