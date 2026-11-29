# 微信 8.0.78 专版的 libxposed API102 入口

## 范围与生命周期

- 1.4.1 唯一注册的 Java 框架入口为 `dev.yoo.runtime.YooModule extends XposedModule`；注册文件为 `app/src/main/resources/META-INF/xposed/java_init.list`，ProGuard keep与实际类型同步。`dev.yoo.ModernEntry` 是继承该类的已有集成别名，不单独注册；普通启动协调器是 `dev.yoo.runtime.HostRuntime`，`dev.yoo.ModuleEntry` 仅代理调用。1.2.0–1.4.0的 `dev.wxenh.runtime.WxEnhModule` 是历史名字；新包不再定义旧包壳，但源码插件有token级迁名兼容。版本、进程和实际 Application.onCreate 时序保持不变。
- `onModuleLoaded` 只接受 64 位 `com.tencent.mm` 主进程，以及目标 APK manifest 实际声明的 `com.tencent.mm:appbrand0` 至 `:appbrand4`。`YooHostScope` 使用精确名称而非前缀匹配；`:push`、`:tools`、其它包和相似前缀进程均跳过。`onPackageReady` 仍校验包名、首包及 ApplicationInfo 包/默认进程身份。AppBrand 分支只加载用户已启用且声明适用进程的本地插件，不安装其它增强功能或创建共享 DexKit。
- `PackageReady` 发生在 Application 实例创建前。入口先安装一次性 `Application.attach(Context)` 校验器，在基础 Context 可用且 Tinker attach 尚未执行时查询 PackageManager；仅 `versionName == 8.0.78` 且 `versionCode == 3180` 才调用普通初始化协调器 `ModuleEntry`。查询失败按未通过处理，不安装功能 Hook。版本门完成后卸载自身。
- `HostPackage` 是自有不可变宿主数据，不继承框架旧回调参数。`ModuleEntry` 不再实现任何旧入口接口。
- 1.4.4按用户要求移除首次使用协议、倒计时和TermsGate，功能仍按原配置开关启用。初始化保留宿主Application.onCreate、可选崩溃报告、Native库、受串行门管理的DexKit、运行时ClassLoader、配置、FeatureContext与FeatureManager基础流程，包名/版本/64位和精确进程门不变。onCreate 目标从 `ApplicationInfo.className` 经 KavaReflector 解析，Hook 实际 override 或其继承实现，确保 after 在整个宿主/Tinker onCreate 完成后启动后台初始化；仅宿主未声明 Application 类型时使用系统 Application。模块自身 Context 使用 `BuildConfig.APPLICATION_ID`，与 namespace 解耦。
- 主进程 `FeatureRegistry` 安装设置入口、公共 API，以及聊天防撤回、QQ点歌、朋友圈防撤回、聊天定时任务、快捷终止、本地插件，并在 1.2.0 继续装配滑动手势、朋友圈去广告、输入框提示、模拟相机扫码，共 12 个内部组件、10 个可见功能。定时发送器由 ScheduledTaskSendSupport 管理，无独立普通群发助手注册。Agent、在线市场/模块更新和网页/终端服务固定关闭；保留原有WA脚本API与通用HTTP。原入口绕开注册表的底栏、平板、悬浮菜单、标签栏等其它特性不恢复。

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

## 验证入口

仓库提供独立回归脚本，不调用 Gradle、不生成 APK：

```sh
python3 scripts/run_modern_bridge_tests.py --api-jar /实际路径/api102/classes.jar
```

- 使用真实 API102 `classes.jar` 编译桥的公开 API 接触点；Android 数据类、日志及 KavaRef 环境由临时最小桩代替，不替换 libxposed 接口。
- 覆盖优先级及逆序 after、参数/结果改写、跨组 extras、early return、原异常恢复、主动异常传播、回调失败回滚、replacement、递归、调用原实现、快照和幂等 unhook。
- 可用 `JAVA`、`JAVAC` 环境变量指定宿主可执行的 Java 工具链或包装命令。
- 主代理已使用实际 `io.github.libxposed:api:102.0.0` 的 classes.jar 运行：`Modern bridge contract PASS: 56 assertions`。首次 Java21 运行暴露测试桩反射 Object.finalize 的模块访问限制，显式 `JAVA='java --add-opens=java.base/java.lang=ALL-UNNAMED'` 后通过；测试桩现改为 `trySetAccessible()`，避免依赖该额外 JVM 开放参数。
- 该回归只验证 JVM 契约，ART Hook 安装、Tinker/微信初始化时序及完整功能仍需主代理整合构建与设备运行验证。

## 官方依据

- API102 总览与模块资源：https://libxposed.github.io/api/io/github/libxposed/api/package-summary.html
- 入口生命周期：https://libxposed.github.io/api/io/github/libxposed/api/XposedModuleInterface.html
- 现代 Chain：https://libxposed.github.io/api/io/github/libxposed/api/XposedInterface.Chain.html
- HookBuilder/优先级/异常模式：https://libxposed.github.io/api/io/github/libxposed/api/XposedInterface.HookBuilder.html
- 原实现 Invoker：https://libxposed.github.io/api/io/github/libxposed/api/XposedInterface.Invoker.html
