# 微信 8.0.81 / 3240 本地消息离线回归

运行 `python scripts/run_wx8081_binding_tests.py`。需要本机已有 JDK 和 `.dev-tools/gradle-user-home` 中已有 Kotlin 编译器；不会运行 Gradle、执行 APK、访问网络或签名。

入口复用 `run_wxenh_local_binding_tests.py` 的 Android/DexKit/KavaReflector/缓存计数边界，编译实际 `WeChatHostProfile`、`DatabaseWrapperContract`、`LocalMessageBinding`、`WxEnhLocalMessageLocator`，并编译实际 `WeChatLocalMessageApi.kt` 和消息类型常量。

固定合成宿主对应 3240 的反射合同：`storage.i9 → oz0.q3 → tm.d8`、`storage.j9.Dc`、`foundation.h2.hk`、`jr0.i1.v`、`o61.ba.p`、服务器 ID 查询 `S3`、同签名序号查询干扰项 `R3`、flag setter `d1` 与保留同形干扰项 `f1`。这些合成函数只用于验证模块行为，不能替代 APK 的调用、字段及编码证据。

回归覆盖：精确版本名/版本码和旧 8.0.81/3220 拒绝；81 已知定位零 DexKit 查询且零宿主静态初始化/构造/业务执行；缓存命中、旧 flag 缓存修复、补丁和 ClassLoader 分区、当前 ClassLoader 描述符恢复；缺失 d1 或插入返回值变形时失败；可选 clock 缺失时仍保留精确插入；DB wrapper owner 和形状；实际 Kotlin API 通过 d1 写入 flag|8、dirty 标记、status/content 覆盖、精确/普通时间语义、按次获取账号服务、服务器 ID 身份复核与失败不重试。

生成源码和 class 保留在本目录 `build/run-*` 下，由仓库已有 `build/` 忽略规则排除。该入口不改旧 78/80 测试，不清理或移动任何目录。
