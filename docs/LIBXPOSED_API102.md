# Wx-enh 的 libxposed API102 入口

最近正式版为3.0.7（Code44），未发布源码新增[运行时部分兼容](WXENH_RUNTIME_COMPATIBILITY.md)，保留安装身份、API102入口与APK-backed资源Context；设置入口和UI不变。加载资格由WeChatHostCompatibility判断，已证绑定仍由WeChatHostProfile严格配对，不把未知版冒充80。模块资源优先使用API102登记的APK路径；未生成新APK。历史资源实现见[2.0.1修复记录](YOO_201_RELEASE.md)。

## 2.0.0 安装身份基线

2.0.0（Code 18）建立安装身份 `dev.yoo.wxenh`。当前适配范围见[README](../README.md#当前适配范围)；宿主按精确版本名和Code配对选择已证绑定。Android namespace、公开 API 与 JNI 命名保持 `dev.yoo.*`。2.0.0 Release APK 已完成构建及包/签名检查，**仍待两版设备回归**；不沿用旧版测试结果作为本版通过证明，详见[2.0.0历史说明](YOO_200_RELEASE.md)。

## 范围与生命周期

- 当前唯一注册的 Java 框架入口仍为 `dev.yoo.runtime.YooModule extends XposedModule`；注册文件为 `app/src/main/resources/META-INF/xposed/java_init.list`，ProGuard keep与实际类型同步。`dev.yoo.ModernEntry` 是继承该类的已有集成别名，不单独注册；普通启动协调器是 `dev.yoo.runtime.HostRuntime`，`dev.yoo.ModuleEntry` 仅代理调用。1.2.0–1.4.0的 `dev.wxenh.runtime.WxEnhModule` 是历史名字；当前源码不恢复旧包壳，保留已有源码插件token级迁名兼容。宿主加载准入与已验证绑定分离：合法未知版本可尝试初始化，精确Profile仍只接受 `8.0.78（3180）` 与 `8.0.80（3220）`，未命中Profile时只能使用定位合同通过的能力；不以8.0.80替代其它版本。进程范围和实际 Application.onCreate 初始化时序沿用既有实现。
- `onModuleLoaded` 只接受 64 位 `com.tencent.mm` 主进程，以及目标 APK manifest 实际声明的 `com.tencent.mm:appbrand0` 至 `:appbrand4`。`YooHostScope` 使用精确名称而非前缀匹配；`:push`、`:tools`、其它包和相似前缀进程均跳过。`onPackageReady` 仍校验包名、首包及 ApplicationInfo 包/默认进程身份。AppBrand 分支只加载用户已启用且声明适用进程的本地插件，不安装其它增强功能或创建共享 DexKit。
- `PackageReady` 发生在 Application 实例创建前。入口先安装一次性 `Application.attach(Context)` 校验器，在基础 Context 可用且 Tinker attach 尚未执行时查询 PackageManager；包名一致、版本名非空且versionCode为正时，交给 `HostRuntime`，后者继续检查同一加载策略、包名、精确进程和64位身份。未知或name/code交叉错配可尝试动态能力，但不能得到任一精确Profile，也不会套另一版绑定。查询失败或元数据无效仍拒绝，校验器完成后卸载自身。
- `HostPackage` 是自有不可变宿主数据，不继承框架旧回调参数。`ModuleEntry` 不再实现任何旧入口接口。
- 历史1.4.4已移除首次使用协议、倒计时和TermsGate；2.0.0不恢复该流程，功能仍按原配置开关启用。初始化保留宿主Application.onCreate、可选崩溃报告、Native库、受串行门管理的DexKit、运行时ClassLoader、配置、FeatureContext与FeatureManager基础流程；包名、64位和精确进程门保留，版本元数据只决定能否尝试加载，能力支持仍独立。onCreate 目标从 `ApplicationInfo.className` 经 KavaReflector 解析，Hook 实际 override 或其继承实现，after 在整个宿主/Tinker onCreate 完成后启动后台初始化；仅宿主未声明 Application 类型时使用系统 Application。模块自身 Context 使用 `BuildConfig.APPLICATION_ID` 创建，与 namespace 解耦；本次 applicationId 改为 `dev.yoo.wxenh`，不要求改 Java 入口或 JNI 命名。
- 主进程 `FeatureRegistry` 通过现有 `FeatureAssembly` 安装设置入口、公共API及14项可见功能，共16个组件；本次注册顺序和产品范围不变。定时发送器由 ScheduledTaskSendSupport 管理，无独立普通群发助手注册。Agent、在线市场/模块更新和网页/终端服务固定关闭；保留原有WA脚本API与通用HTTP。原入口绕开注册表的底栏、平板、悬浮菜单、标签栏等其它特性不恢复。

## 自有兼容层

自有兼容层使用 `dev.yoo.compat.xposed`，运行时不链接或调用旧框架 API。历史 `h.Hchat.compat.xposed` 仅在旧插件源码token兼容与来源记录中保留。类名相近仅用于降低既有功能迁移成本，底层全部由现代 `XposedInterface` 完成。

- `XposedBridge.initialize` 仅从现代入口的 `onModuleLoaded` 绑定当前模块实例。
- 每个 executable/priority 对应一个现代 interceptor，调用 `hook(...).setPriority(...).setExceptionMode(PASSTHROUGH).intercept(...)`。因此不同 priority 仍能与其它现代模块按框架优先级交错，同优先级的本模块回调按创建顺序执行 before、逆序执行 after。
- Chain 的不可变参数列表复制为可改写 `Object[]`；静态方法走 `proceed(args)`，实例方法和构造器走 `proceedWith(receiver, args)`。只有调用过 before 的回调执行 after；early return 跳过尚未进入的低优先级回调与原方法。
- 本次调用的 before/after 和各 priority 组共享 MethodHookParam 及 extras；递归调用使用独立线程帧，结束后释放 ThreadLocal。结果、异常、提前返回及参数修改均保留；`setResult` 清除异常，`setThrowable` 清除结果。
- before 自身抛出异常时记录 HLog 并撤销其未完成的结果/异常/提前返回状态；after 自身抛出异常时记录 HLog 并恢复原结果/异常。原方法异常和回调主动设置的异常向宿主调用方传播，不被现代框架保护模式吞掉。
- `XC_MethodReplacement` 使用 early return 真正替换调用，也传播 replacement 抛出的异常。
- `invokeOriginalMethod` 通过 `getInvoker(...).setType(Invoker.Type.ORIGIN)` 跳过全部 Hook；实例原实现使用 `invokeSpecial`，避免虚派发到子类或再次进入 Hook，静态方法使用 `invoke(null, ...)`。构造器原实现作用于传入的已有 receiver。
- Unhook 去除指定回调，最后一个回调移除时卸载真正的现代 HookHandle。重复卸载幂等，进行中的快照继续执行；HookRegistry 的安装代次与防御性清理行为保持不变。
- XposedHelpers 的类/方法/构造/字段定位统一复用 KavaReflector；普通反射调用保留异常，而不是用空值掩盖失败。

## 模块资源

`META-INF/xposed/module.prop` 指定 `minApiVersion=102`、`targetApiVersion=102`、`staticScope=true`；`scope.list` 只包含 `com.tencent.mm`。自动热重载保持默认关闭，避免在未完成 Native/线程/宿主回调清理时退休模块代次。

`dev.yoo.wxenh` 与旧 `dev.yoo.wx8078` 是不同安装身份，不能覆盖安装。请先停用旧模块，再安装并启用新包、选择微信作用域，彻底重启微信；不要新旧同时启用。宿主 Context 下的 `Yoo8078/` 配置和 `Yoo/脚本插件` 目录保持，勿删除用户数据来切换身份；即使签名相同，也不保证可读取旧包独立私有目录。

## 验证入口

仓库提供独立回归脚本，不调用 Gradle、不生成 APK：

```sh
python3 scripts/run_modern_bridge_tests.py --api-jar /实际路径/api102/classes.jar
```

- 使用真实 API102 `classes.jar` 编译桥的公开 API 接触点；Android 数据类、日志及 KavaRef 环境由临时最小桩代替，不替换 libxposed 接口。
- 覆盖优先级及逆序 after、参数/结果改写、跨组 extras、early return、原异常恢复、主动异常传播、回调失败回滚、replacement、递归、调用原实现、快照和幂等 unhook。
- 可用 `JAVA`、`JAVAC` 环境变量指定宿主可执行的 Java 工具链或包装命令。
- 历史桥接回归使用真实 `io.github.libxposed:api:102.0.0` 的 classes.jar；测试桩针对 Java21 反射访问限制使用 `trySetAccessible()`。这只是既有验证方法和沿革，不是2.0.0本轮已执行或通过的记录。
- 该回归只验证 JVM 契约，不能证明 ART Hook 安装、Tinker/微信初始化时序或完整功能。2.0.0 APK 已构建，但设备回归仍待执行；实际新结果应单独记录在本版说明中。

## 官方依据

- API102 总览与模块资源：https://libxposed.github.io/api/io/github/libxposed/api/package-summary.html
- 入口生命周期：https://libxposed.github.io/api/io/github/libxposed/api/XposedModuleInterface.html
- 现代 Chain：https://libxposed.github.io/api/io/github/libxposed/api/XposedInterface.Chain.html
- HookBuilder/优先级/异常模式：https://libxposed.github.io/api/io/github/libxposed/api/XposedInterface.HookBuilder.html
- 原实现 Invoker：https://libxposed.github.io/api/io/github/libxposed/api/XposedInterface.Invoker.html
