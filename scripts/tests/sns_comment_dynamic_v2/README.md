# SNS 评论动态布局离线回归

执行[新 runner](../../run_sns_comment_dynamic_v2_tests.py)或保留兼容入口的[旧 runner](../../run_wx8080_sns_comment_tests.py)。两者运行同一合同测试，当前 164 项断言、skipped=0。

直接编译生产 [SnsCommentLayout](../../../app/src/main/java/dev/yoo/compat/SnsCommentLayout.java)、[SnsCommentLayoutResolver](../../../app/src/main/java/dev/yoo/dexkit/SnsCommentLayoutResolver.kt) 和 [DexCacheIdentity](../../../app/src/main/java/dev/yoo/dexkit/DexCacheIdentity.kt)，另从[当前评论功能](../../../app/src/main/java/dev/yoo/hooks/items/moments/SnsAntiRecallFeature.kt)逐字抽取 key、mark、merge、markText 方法；不复制这些实现。

[Suite.kt](Suite.kt) 验证字段重命名、严格装箱类型和误匹配/正假 ID、零/重复 wire 匹配、serializer 失败与取消、冷启缓存不构造/不重序列化、完整 runtime 变化/回到旧 runtime/探针期间变更、关闭、缺失泛型的首次未保护，以及原评论内容/标记/身份去重/伪评论语义。[Scheduler.kt](Scheduler.kt) 是手动推进的合成后台队列，记录实际任务结果并最多推进六次既有任务尝试；验证仅发布 ready 后返回 true、语义不匹配始终 false 且不重复探针、首轮 serializer 异常和 300ms 合成停顿触发预算检查后第二次既有调度重试可恢复。[support_sources.py](support_sources.py) 提供合成 protobuf DTO、内存偏好、反射边界和可故障注入 serializer；异常装箱值仅通过合成反射边界返回，真实 primitive 字段不可能储存 String/Double。

每次实际探针最多一个全新空 DTO 的一次 serializer 调用；明确语义不匹配不再探针，抛异常/预算失败只允许现有调度器有限重试。缓存恢复和所有 key/mark/fake/merge 节点处理断言无额外 DTO serialization。merge 最终容器输出在测试中使用合成边界，不宣称验证真实 protobuf SnsObject 组装。

测试不读取 APK、不执行任何实际微信类，不运行 Gradle、签名、网络、数据库、ART/Xposed，不读取凭据、聊天或插件。仅使用已有本地 Kotlin/JVM 依赖。临时 Java/Kotlin/classes 统一存于外层 `.dev-tools/research/unknown-v2/sns-v2-tests-*`，完成自动清除，不在源码树生成 bytecode。

真实 APK 静态取证、wire 双向表、业务指令窗口与设备验证边界见[证据文档](../../../docs/SNS_COMMENT_DYNAMIC_V2_EVIDENCE.md)。
