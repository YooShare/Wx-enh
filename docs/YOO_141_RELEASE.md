# Wx-enh / Yoo 1.4.1：自有命名统一与现代设置入口

## 版本与安装

- 版本：`1.4.1-yoo-wx8078-api102`，Code 9。
- applicationId：`dev.yoo.wx8078`；Android namespace：`dev.yoo`；显示名仍为 **Wx-enh**。
- 目标仍严格为微信 `8.0.78（3180）`、ARM64、libxposed API102；没有放宽到更高微信版本。
- 与1.4.0使用同一 applicationId 和签名，可覆盖更新1.4.0。与1.3.x及更早版本 applicationId 不同，不能覆盖安装；旧模块应停用，勿新旧同时挂钩。

## 本轮改动

1. **自有包与类名统一到 dev.yoo/Yoo**：`dev.wxenh` 生产包迁入 `dev.yoo`，入口、运行时、产品装配、功能实现、UI、统计与扫码策略的引用同步；明确的 `WxEnh*` 自有类/函数迁为 `Yoo*`。稳定功能ID、配置键、插件目录、显示文案和第三方类型不改。
2. **框架入口统一**：`META-INF/xposed/java_init.list` 唯一注册 `dev.yoo.runtime.YooModule`，直接继承 API102 `XposedModule`；`dev.yoo.ModernEntry` 保留为别名但不单独注册。版本门、进程门、初始化时序不变。
3. **微信8.0.78现代设置入口**：只保留已由目标 APK 静态证据确认的 `SettingItem` / `MainSettingsUI` 动态定位、`SettingLocation` 排序链、provider注入与点击代理；移除目标APK未定义的旧 `SettingsUI` / Preference 定位、注入和缓存字段。入口标题仍为 Wx-enh，点击仍调用 `SettingsUI.show(context)`，页面与布局不变。
4. **缓存边界**：设置定位完成标记更新为 `modern-settings-v2`；旧 boolean/旧 schema 缓存只清理一次，当前 runtime key、core/plus 分段和有效缓存命中路径保留。
5. **源码插件兼容**：源码预处理器增加 `dev.wxenh.*` 到 `dev.yoo.*` 的精确包边界和已迁移自有符号映射；跳过字符串、字符、注释并不改磁盘插件文件。旧反射字符串、预编译 DEX 和加密 AST 仍需更新后重编译。
6. **DexKit桥接标识**：本地回收线程名从 `Hchat-DexIdle` 改为 `Yoo-DexIdle`，真实重编桥接 AAR；公开 `DexKitBridge` API、native 库和其它 AAR 部分保持一致。

## 验证

- Release/R8/资源压缩构建成功；APK v2 签名有效，与1.4.0同证书。
- 245项离线 JUnit 全部通过：home16、notice22、music20、scheduled26、local_plugin8、product13、gestures_hints15、stats24、ui32、namespace23、storage12、migration34；另4生命周期、56 API102桥接、14身份、32日志断言通过。
- 27项静态 UI 合同和10项现代设置入口合同通过。
- 与1.4.0源码逐项对照：688个生产源码按精确迁名/允许诊断变更匹配，54个UI源码实现保持；现代设置和加号菜单关键方法体逐项保持。
- 公共声明 API：45个公共类、1207个非R8包装成员全部匹配；严格原始库存差异保留，并由精确 mapping 与实际 DEX synthetic/non-bridge 证据分类，不宣称旧二进制 ABI 完全兼容。
- APK静态检查通过：入口、scope、API102、ARM64、无旧自有类型命名空间；全部 native 文件与1.4.0逐字节一致。

## 交付边界

- 本轮未安装操作真实微信，未做 ART、屏幕、IME、手势、GPU 或 heap 实测，未读取真实聊天数据库，未执行用户插件或定时任务。
- 目标设备仍需验收：微信设置中入口首次展示、排序与其它模块共存、点击/重进无重复、页面滚动与键盘、返回手势及快捷终止。
- 历史 DexKit idle/JNI runner 文件在当前工作树缺失；本轮完成 AAR 公开 API、native SHA-256、AAR 内容和线程字符串核验，不将其称为 JNI 运行回归。

## 交付文件

- APK：`Yoo-1.4.1-wx8078-api102.apk`
- applicationId：`dev.yoo.wx8078`
- 证书与1.4.0一致；具体 SHA-256、源码归档和验证清单见 `toolchain/yoo-141-final-report.json` 与 `toolchain/yoo-141-deliveries.json`。
