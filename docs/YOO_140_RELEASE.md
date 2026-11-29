# Wx-enh / Yoo 1.4.0：六项修复与新包身份

## 版本与安装

- 版本：`1.4.0-yoo-wx8078-api102`，Code 8。
- 新applicationId：`dev.yoo.wx8078`；Android namespace：`dev.yoo`。应用标签仍为 **Wx-enh**。
- 目标仍为微信 `8.0.78（3180）`、ARM64、libxposed API102，十项功能和功能ID保持。
- 证书与1.3.x相同，但applicationId不同，**不是覆盖安装**。请先保留旧版及备份，停用旧模块，再安装并在框架中启用新包、选择微信作用域，重启微信；不要新旧同时启用。

## 六项调整

1. **单击提示位置统一**：共享 `SelectRow` / `ActionRow` 的提示移入标题行，不再放整行末端。本地插件管理、允许他人点歌的聊天等使用同一行组件；标题保留可收缩宽度，提示紧邻标题，摘要在下一行。首页七项详情仍统一“单击”，三个直接开关无进入标记。
2. **插件默认目录改Yoo**：通常为 `Android/media/com.tencent.mm/Yoo/脚本插件/`，以微信宿主Context实际媒体根为准。初始化且解释器尚未加载时，旧 `Hchat/脚本插件` 可访问则只复制缺失文件；新同名内容优先，保留旧源、插件ID、源码、配置及资源字节。
3. **修复点歌AppID、新增任务及公共页面滚动**：固定顶栏页面仍挂接Miuix折叠顶栏连接，库默认折叠高度范围会预先消费上滑；将固定顶栏的heightOffsetLimit/offset归零，不再让列表滑动被折叠行为持续拦截。公共Scaffold将标题、导航安全区与右下动作区域从实际内容视口中扣除，不再只传padding让字段误判为可见。动作列限制可用高度并独立滚动；通用输入框在聚焦/IME高度变化后请求整行bringIntoView。宿主页临时采用ADJUST_RESIZE，退出仅在当前值仍由模块持有时恢复原窗口模式。QQ singer/AppID与定时任务末项、原保存回调保持。
4. **缩小全选/反选视觉**：插件管理使用12sp、最小28dp高的紧凑胶囊，外层保留最小48dp触控区域。全选/取消全选、反选、disabled和原选择回调不变。
5. **自有源码/API迁名**：公开导入如 `import dev.yoo.hooks.api.model.WeChatMessage;`。自有package/import、类名、资源ID、线程/日志、配置前缀及跨组件引用同步迁移，不创建旧包转发壳。产品中已有无Hchat的 `dev.wxenh.*` 保持。真实第三方类型、服务URL、来源许可不伪造改名。
6. **应用包名移除hchat**：最终APK为 `dev.yoo.wx8078`，无旧 `h.Hchat` 定义或类型描述符，ZIP成员路径无hchat。崩溃捕获库真实重编为 `libyoo_crash.so`，SONAME/加载器/Java包/JNI导出一致；旧libhchat_crash.so不再出货。

## 配置与旧插件边界

- 新配置根为 `Yoo8078`，新basename为Yoo前缀；同一微信dataDir内旧配置可读时，逐个受支持类型导入缺失键，不生搬单个FastKV二进制文件。保留新值、旧源和用户文本；提交失败撤除内存完成标记并记录原因。Android新旧独立应用私有目录不宣称可跨沙箱自动读取。
- 配置备份新导出为 `YooConfigBackup`，导入接受旧格式并映射basename。插件ZIP新导出Yoo manifest/format，导入兼容旧格式。
- 源码插件的旧import/FQN token在统一解释/校验预处理入口转换，不改写磁盘文件。字符串、字符、注释不替换，因此字符串反射旧类名需要插件作者改新名；旧DEX和加密AST应更新源码后重编译。本版不是旧二进制ABI兼容包。
- legacy名称仅保留在迁移读取、旧样本回归、历史签名证据和真实上游来源中；不以破坏旧数据读取来追求源码全文零字符串命中。

## 实际验证

- **正式Release构建成功**：Kotlin、Java、R8与资源压缩，最终重建2分30秒；v2签名及同证书检查通过。
- **236项离线JUnit通过**：既有功能144、交互/视口32、源码命名预处理14、存储承接12、名称/插件目录迁移34。另4项生命周期、56项API102桥接、14项身份及32项日志断言通过。
- **公共接口审计**：45个公共类、1,207个非R8包装成员迁名后全部匹配，无真实声明成员缺失。严格原始库存为旧1,322/新1,325；其中92个旧成员名发生差异，均经对应mapping的精确owner/签名、`$r8$lambda`合成记录和实际DEX的ACC_SYNTHETIC/非bridge标志共同证明为优化器包装方法重排。严格差异保留，不伪称1,322个二进制成员逐一保持。
- **JNI**：Rust、DexKit、Silk三个核心库逐字节一致；Yoo crash库为Android API27/ELF64/AArch64，唯一JNI导出 `Java_dev_yoo_crash_NativeCrashBridge_nativeInstall`，SONAME正确，仅依赖libc、BIND_NOW、无RPATH/RUNPATH。
- 源码范围、27项聚焦静态UI检查、十功能注册、七详情/三开关、公共导航退栈检查及Git差异检查通过。历史1.1.0签名映射字节保持，当前使用独立Yoo映射。

## 最终安装包

- 文件：`Yoo-1.4.0-wx8078-api102.apk`
- 大小：**4,273,276字节**。
- SHA-256：`362f440bd95e844621a703af47e67299a8d9b6d3f7b931b3a478d6e18e25fd9e`
- 证书SHA-256：`e5de4d79389ff7d27bfad011dfeb3093e3ac1975cdd3b8587cfbbbe4948fde29`

## 尚待设备验收

本轮完成代码修复、离线契约、正式编译和最终APK静态验证；未安装操作真实微信、未执行用户任务/插件、未读真实聊天库，未做ART/GPU/heap实测。请重点验证自定义singer展开后的AppID、长定时表单末项、键盘出现/收起、右下保存按钮、顶部/手势退栈及旧插件目录承接。
