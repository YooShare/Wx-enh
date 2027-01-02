# 精简源码合同检查

本组检查以当前生产源码为输入，不运行 Gradle、网络、Android、用户脚本或真实微信。

```sh
python scripts/verify_wxenh_source.py
python scripts/verify_yoo_modern_settings_entry.py --self-test
python scripts/verify_wxenh_pruned_source.py --self-test
```

`verify_wxenh_source.py` 保留 17 项首页功能、19 个装配组件、三 ID 详情派发、UI 与导航、点歌、调度发送、公共消息发送和宿主加载等现有实质断言。已删除的 Agent/在线市场路由改为禁止类型残留；首页直控功能的不可达旧详情页改为禁止残留。当前源码候选身份为 4.0.8 / Code70；最后正式发布基线为 4.0.7 / Code69，候选源码尚未发布。

`verify_yoo_modern_settings_entry.py` 输出带输入 SHA-256 的 JSON，固定执行 10 组合同。检查原生顶栏三参菜单 API、限定实例的生命周期后置 Hook、成功结果与失败回滚、顶栏和加号菜单独立补装、结构唯一性与实时 runtimeKey 缓存、动态加号菜单形状，以及快捷重启沿用的旧菜单 ID `0x57584551`。旧常量和旧列表/代理入口必须物理消失。注释不会满足 token 合同；重复的异常处理头按明确的末次安装分支定位，避免误读回调内部异常分支。

其 `--self-test` 在内存中注入原生生命周期回滚缺失、失败生命周期保护缺失、加号独立安装缺失、顶栏形状校验缺失、缓存 runtime 身份校验缺失、加号候选歧义放行、加号回滚缺失、旧已读菜单身份恢复共 8 类错误；每类必须由对应合同拒绝。

`verify_wxenh_pruned_source.py` 固定执行 8 组合同：

1. 可见功能 ID 和装配顺序保持，生产源码只保留相同的 19 个具体 Feature 实现。
2. Agent、在线市场、终端、快捷已读功能、聚合扩展实现与专属资源消失；仅测试源码可保留测试夹具。
3. 专用消息时间/详情及转发记录 Hook 的安装、销毁生命周期保持。
4. `ScriptReadState.bind` 仅赋值，启动路径不调用已读操作，不登记已读重试；公开 `clearUnread` / `clearAllUnread` 仅在调用时通过串行门定位原生入口。
5. 公共微信静态入口、脚本桥接类、公开文档和映射保留。
6. 脚本、JNI、反射、数据模型与元入口关键 ProGuard 规则保留。
7. 定时发送、共享媒体、解析和资源支持保留；兼容类不重新成为 Feature。
8. Agent/终端独占构建依赖移除，本地插件 DEX 兼容和 HTTP 依赖保留。

精简检查器的 `--self-test` 先要求当前源码全部通过，再在内存中注入 8 类错误：删除装配组件、绑定即执行已读、登记已读重试、删公开已读入口、删公共数据库入口、删关键 ProGuard 规则、恢复 jadx 依赖、恢复 Agent 目录。每类必须出现预期合同失败，并输出 `REJECTED`。两项自检均不改写生产文件，也不创建临时源码副本。

目录删除合同检查实际文件，忽略 Git 不记录的空目录；公开脚本 API 文档允许继续留在源码及被排除的文档 asset 中。

静态合同通过只证明列明的源码边界。完整 Java/Kotlin 编译、最终 APK 的 ABI/DEX/native、R8 和设备 UI/ART/服务端行为仍分别验证，不由本组结果替代。
