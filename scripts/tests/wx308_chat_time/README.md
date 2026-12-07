# 会话时间样式离线回归

从仓库根目录运行：

```text
python -B scripts/run_wx308_chat_time_tests.py
python -B scripts/run_wx308_chat_time_tests.py --verify-apks
```

完整编译并执行生产 chattime 设置、定位、视图状态与生命周期代码，同时使用生产 DexMethodCache、DexCacheIdentity、HookRegistry、DexInstallScheduler 和 Xposed 回调参数实现。仅 Android、宿主、Hook 后端及 DexKit 查询结果为合成边界，真实缓存描述符由已缓存 DexKit Java 类解析。另行用真实 DexKit AAR 和已缓存 Android SDK 编译完整生产源码，防止合成边界掩盖 API 错误。

19 组回归覆盖四模式、格式回退、原生间隔、完整/payload 重绑、实时配置及错误类型、结构消息提取、原生 adapter 快照优先于陈旧参数、holder 替换、递归绑定、原生异常保留、缓存无重扫及各运行身份失效、部分 hook 实际失败、直接与反射取消、扫描中销毁、generation 重装、旧异步清理隔离，以及真实调度器有限重试和销毁后停止补装。

可选 APK 核验仅读取本机用户指定的 78/80 APK，通过已有 [DEX 解析器](../../apk_evidence/dex.py) 校验 SHA、concrete 聊天绑定器、完整/payload 调用边、旧 ChattingItem 分发、原生 timeTV 定义、无子类 override 与 getView 空桩。SDK aapt2 仅读取 badging。不会加载或执行 APK 类。

临时源码、class、DexKit Java 接口提取和 APK 证据均放在外层 `.dev-tools/research/wx308/chat-time-*`；不在源码目录创建编译、缓存或 pycache。无 Gradle、下载、微信/插件执行、用户数据、签名或推送。

详细证据与静态验证边界见 [证据文档](../../../docs/WX308_CHAT_TIME_EVIDENCE.md)。
