# 撤回提示修复的离线 JVM 契约测试

入口：`python3 scripts/run_notice_fix_tests.py`。

## 测试真实源码

同一次 Kotlin 编译直接使用以下仓库生产源码，而非复制其实现：

- `WeChatLocalMessageApi.kt`
- `WeChatMessageTypes.kt`
- `RecallNoticeDelivery.kt`

JUnit4 执行 `WeChatLocalMessageApiTest` 的 14 项测试，以及 `RecallNoticeDeliveryTest` 的 8 项测试。前者通过反射访问本目录的宿主控制字段，使测试文件在常规 Android 测试源编译时也能通过；专用宿主夹具未装入 classpath 时以 JUnit assumption 跳过，独立 runner 则装入全部夹具运行真实 API。独立 suite 统计实际 `@Test` 数量，任何 assumption、ignore、运行数量不符均令进程失败，避免夹具缺失被误报为测试成功。

## 夹具边界

- `com.tencent.mm.storage.e9/f9`、`tn3.c4`、`gp0.j1`、`com.tencent.mm.plugin.messenger.foundation.h2`、`b41.aa` 仅提供与已核验调用点同形的 Java 签名和可控制状态。
- `DexFinder.java` 只是字段绑定桩。它没有执行真实定位、DexKit、缓存读取或 partial-cache 修复；本测试通过不构成生产定位能力正确的证据。
- `KavaReflector.java` 用标准反射保留真实方法调用及 InvocationTargetException/cause 链；`HLog.java` 收集 API 实际记录的错误对象。
- 测试证明真实 API 的时间归一化、native setter 调用、status/flag、失败处理、真实 rowId 传播、记录身份校验及逐次服务解析逻辑；不证明 ART、真实存储持久化、微信 UI 通知或 DEX 内容。

## 离线运行

runner 复用本地 Gradle Kotlin compiler/transitive/stdlib 与 JUnit4/Hamcrest jar 缓存，优先 Kotlin 2.4.20；缺少依赖会直接报告，不联网、不执行 Gradle，也不读主构建中的 classes 产物。

本地测试 jar 在其它路径时可指定：

```sh
python3 scripts/run_notice_fix_tests.py \
  --junit-jar /本地/junit-4.13.2.jar \
  --hamcrest-jar /本地/hamcrest-core-1.3.jar
```

也可设置 `JUNIT_JAR`、`HAMCREST_JAR`，或通过 `JAVA`、`JAVAC` 指定已有工具链/包装命令。
