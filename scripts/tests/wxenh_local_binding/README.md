# 本地消息动态绑定合成测试

测试直接编译生产 `LocalMessageBinding`、`DatabaseWrapperContract` 和 `WxEnhLocalMessageLocator`。DexKit 的查询结果/调用边/字段访问、Android 偏好与统一串行 lane 由内存边界提供；不执行微信代码，不访问 APK、聊天数据或签名，不发送消息。

真实定位依据来自只读参考 `b9863a7be030823f1d53ec0f1db69b07c4d74fec` 的 `DexFinder.resolveLocalSystemMessageMethod` 四个系统消息字符串，以及本仓库已存在的 `WECHAT_8078_NOTICE_FIX.md` / `WECHAT_8080_EVIDENCE.md`：系统消息根调用无参消息构造、完整原生 setter、service→storage→单消息 long 插入。未知版本不复用任何已知版本混淆名。

运行：`python scripts/run_wxenh_local_binding_tests.py`。合成 DexKit 边界不代表 APK、ART、Tinker 或持久化/通知经过真机验证。
