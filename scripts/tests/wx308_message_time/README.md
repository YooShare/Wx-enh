# 消息显示时间离线验证

从仓库根目录执行：

```powershell
python scripts/run_wx308_message_time_tests.py --project-abi
```

不调用 Gradle、不构建 APK、不访问网络、不运行微信。需要已有 JDK 21、缓存的 Kotlin compiler/stdlib、kxml2 和 Android API jar。`--project-abi` 额外使用已有项目 dependency classes 与真实 bundled DexKit AAR，完整编译本次 hooker/独立 Feature 和当前公共定位/调度源码。已有项目 dependency classes 缺失时明确报错，不启动构建或下载。

生产逻辑是从源码直接编译，未把状态/模板/定位器复制到 fixture：

- MessageDetailsState：full/payload/item 嵌套只在最外层返回；当前适配器消息优先；权威空消息不能回填旧 wrapper；复用清空旧消息、旧 token 失效；disabled 行保留弱状态；destroy 后拒绝晚到工作。
- MessageDetailsTemplate/YooExtraSettings：两种模板语法、未知 token、含美元/反斜杠值、固定时区格式、格式错误回退、空时间戳、相对时间、消息专用旧配置迁移。
- MessageDetailsLocator：全部并行候选、full/payload/recycle 目标、timeTV 字段证据门、暖缓存、runtime/ClassLoader 隔离、损坏缓存、直接及反射包装取消。
- MessageDetailsPreDrawQueue：沿用已有 14 项回归，并加入 detach 清理/捕获快照取消/缓存重附着校验。
- MessageTypeLabels/MessageDetailsVisibility：沿用 96 项真实 XML parser 断言，保留 appmsg/raw/record 类型空间区分与普通/系统/通话可见性边界。

这些执行的是合成 JVM 环境中的实际生产状态/模板/队列/定位逻辑；不执行 Android UI 或 ART hook。Android View observer、preferences、缓存、反射与 DexKit metadata 是明确的测试边界，不等同微信真实业务实例。完整 hooker 的额外检查是 ABI 编译，不宣称其真实 Android 布局已测试。

只读 APK 检查单独显式运行：

```powershell
python scripts/tests/wx308_message_time/apk_evidence.py --apk-dir 'E:\deepseek\Own\WX' --output 'E:\deepseek\Wx-enh\.dev-tools\research\wx308\message-time-final'
```

该命令只读给定的 78/80 APK，通过仓库 `scripts/apk_evidence/dex.py` 检查 APK SHA-256、完整/payload→业务分发、getItem bridge、消息包装、timeTV 字段的全 APK 引用、原生消息继承字段以及聊天适配器 getView 空桩。只写出不含用户数据的代码证据；输出必须放外层 `.dev-tools/research/wx308/message-time-*`。
