# Wx-enh UI 与共享生命周期泄漏修复

## 审查范围

本轮实际修改：

- `WeChatLifecycleApi.java`：unsubscribe 清空 token 内的 listener；
- `MiuixSettingsPage.kt`：仅页面 host/show/close、ScheduledTaskFilePickerBridge、ScriptPluginDocumentBridge、ConfigImportExportBridge 精准局部修改；
- 新增 `WxEnhUiOwnerLifecycle.kt`：共享 Activity destroy owner 清理；
- 新增 `PendingUiResult.java` 生命周期工具和隔离测试。

`WeChatCurrentActivityApi.java`、`WeChatChatPageApi.java`、`WxEnhLocalPluginPage.kt` 已读取审查，保持原样。旧未注册、无产品导航入口的定位/铃声/红包/自动回复/音频转换选择器与被排除的 Agent/市场选择器未扩大修改。

其它功能 runtime、入口、玻璃组件、Pages/Sections、FeatureRegistry、构建和 R8 规则未作为本轮内存优化对象。

## 证实的引用链

### 1. 定时任务文件选择器

`ScheduledTaskFilePickerBridge` 原先把 `Activity` 和 `onPicked` 闭包放在静态 object 字段中。页面销毁、用户取消或结果返回到错误 Activity 时，字段仍可保留旧 Activity/Compose 页面；复制到缓存的临时文件在 late/cancel 路径也没有明确所有权清理。

### 2. 插件 ZIP 选择器

`ScriptPluginDocumentBridge` 原先的 `exportCallback`/`importCallback` 是静态 object 字段。虽然 owner 使用 `WeakReference`，回调本身仍可能捕获页面；基类与具体 Activity 的 `onActivityResult` Hook 共享同一静态回调，结果未匹配 owner 时存在消费错误页面请求的风险。

### 3. 配置导入/导出

`ConfigImportExportBridge` 原先使用静态 `currentActivity` 和 `onImported`，页面关闭后仍可被结果回调持有。它与插件文档选择器属于相同的 owner-bound 结果模型，本轮一并改成 ticket。

### 4. 设置页页面 host

`MiuixSettingsPage.show()` 创建 Compose owner、返回键 Hook 和页面闭包。原有 detach 路径已经清理多数资源，但宿主 Activity 销毁或外部移除发生在某些异步窗口时，不能仅依赖 Compose detach。现在注册 Activity 生命周期回调，并在匹配 Activity destroy 时走同一个 `closePage()`；close 是幂等的，注销回调、清理 picker owner、返回键 Hook、Composition、页面 View 和 Compose owner。

### 5. Activity/生命周期 API

`WeChatCurrentActivityApi` 已使用 `WeakReference<Activity>`，没有把当前 Activity 放进静态强引用；它的 onPause/onDestroy 清理语义保留。`WeChatLifecycleApi.Subscription.unsubscribe()` 现在同时移除 listener 并清空 token 内部 listener 引用，避免用户忘记保留的 token 继续反向持有订阅回调。没有依据把普通 app-wide `WeChatChatPageApi` 订阅按 Activity 名称自动删除，因此没有引入猜测式自动解绑，事件顺序和公共 API 保持不变。

## 修复设计

`PendingUiResult<O,V>` 提供四个边界：

- owner 仅以 `WeakReference` 保存；
- `begin` 替换旧请求，旧 ticket 不能消费新请求；
- `claim(owner)` 必须由产生结果的同一 Activity 调用，且只成功一次；
- `cancelOwner`/`cancel` 清空回调；late result 进入 discard 回调，不会交付，也不会清掉新请求。

`ScheduledTaskFilePickerBridge` 传递缓存临时文件的显式 created-file 列表：成功交付后文件所有权交给定时任务编辑器；取消、空结果、Activity 销毁、复制异常和 late result 只删除本次请求生成的文件。

插件 ZIP 与配置导入/导出使用相同 ticket 模式；成功交付时执行原有导入/导出业务，取消和 owner 销毁只清理 pending callback，不改变正常选择流程。

页面 close 使用原有 `disposeComposition`、View remove、Owner destroy 与 Hook unhook 顺序，并增加 Activity 生命周期 unregister；没有通过缩小缓存、禁用文件选择或关闭功能来换取内存下降。

## 离线验证

运行：

```sh
python3 scripts/run_wxenh_lifecycle_tests.py
```

主侧已实际执行 4 项确定性 contract，输出 **`Lifecycle contracts PASS: 4 tests; skipped=0`**。子代理仅完成代码与静态审查；此通过状态来自主侧运行。4 项用例为：

1. 成功交付只发生一次，资源所有权转移；
2. 错 owner 无法消费，取消后结果被丢弃；
3. 新请求替换旧请求，旧 late result 进入 discard，新结果仍可交付；
4. 重复取消幂等，旧结果不能清掉新请求。

测试只编译 Java 生命周期工具和无 Android 依赖的夹具，不运行微信、插件、账号、Activity 或文件数据库。

这份修复提供静态引用链闭合与确定性所有权契约，不宣称真机内存曲线为零泄漏。最终 Android/ART/微信页面回归应在覆盖安装后检查：重复打开/关闭 Wx-enh、Activity 旋转/退出、文件选择取消后重新选择、导入/导出 late result、定时任务文件复制成功后的文件归属。
