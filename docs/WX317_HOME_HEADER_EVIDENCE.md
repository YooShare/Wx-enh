# 3.1.7 首页顶部模块名称移除与验证边界

源码基线为3.1.6 / Code56，提交`1a3d8334e5a7e57c87053b9a3ece74cf04bcd48f`。用户要求移除截图中搜索框上方的“Wx-enh”模块名称，并更新版本、打包上传GitHub。简洁条目见[3.1.7更新说明](YOO_317_RELEASE.md)。

## 首页布局

[首页](../app/src/main/java/dev/yoo/ui/SettingsHome.kt)将`PageScaffold`的标题置空。[产品布局框架](../app/src/main/java/dev/yoo/ui/SettingsScaffold.kt)直接依据现有`title.isNotEmpty()`决定是否创建标题区和保留64dp最小标题高度；不新增参数，原函数签名、两层Miuix适配及全部其它调用保持。

关闭标题栏时不创建标题、顶栏返回控件和顶栏动作行，也不施加原64dp最小高度。顶部容器继续使用原`statusBarsPadding()`和实测高度回调，只为状态栏留出空间；正文仍由`PageViewportPolicy`按实际顶部和底部障碍约束，搜索框随释放的标题空间上移。未给搜索框增加替代标题或固定空白。其它页面继续使用原有标题和返回交互，系统返回注册不变。

首页搜索、账号信息卡、功能分组与条目、底栏和输入法避让沿用原实现。消息时间字号、四向间距、2dp背景圆角、首次测量底部占位及保存/恢复默认相关文件均不改；用户现有配置不迁移、不重置。微信设置页的模块入口名称及应用身份保持。

## 发布接口名称稳定

首轮R8包的签名、版本、对齐和native字节检查通过，但逐字公开ABI检查发现两个合成helper参数的内部类名漂移：`ScriptPluginRuntime.x`的`ay2`变为`zx2`，`ScriptWaBridge.e`的`j03`变为`i03`。新旧DEX中两helper均为`public static synthetic`，分别继续调用原诊断和视频回调lambda；参数类均为`public final synthetic`，接口、字段、构造与方法形状一致。对应生产脚本源码未改。

最终实现将生产UI差异收窄为首页与共享布局框架两处，沿用原标题参数而不新增Boolean捕获。原兼容映射和R8优化规则保持；没有为差异增加ABI过滤或豁免。最终APK仍须满足与3.1.6的47类1341项接口清单逐字相等，及5个native库字节相等。早期失败与最终核验分开保留，随包报告以实际最终产物为准。

## 验证与边界

按本次范围复用已有产品/消息UI合同、集成UI源检查及消息时间生产helper与真实Android/DexKit接口编译，调整旧产品源检查中必须显示首页模块名称的断言；正式Android构建覆盖现有Compose调用点。实际通过结果、任务参数和证据哈希以随包验证附件为准。

发布构建沿用包名`dev.yoo.wxenh`、原证书、ARM64、libxposed API102、SDK27–37、R8与资源压缩。保留既有构建排除项`lintVitalAnalyzeRelease`和`checkReleaseAarMetadata`，不触发GitHub Actions。最终签名、16KB对齐、公开接口逐项比较、native字节比较、精确Git源码归档及公开下载回读另有发布记录。

未新增设备安装、微信操作、截图采集或真实聊天读取。源码和构建检查不等于实机像素验收：首页实际显示、状态栏/刘海屏与横屏、键盘开合、搜索及进入详情再返回仍需设备复测。3.1.5用户反馈当前场景无遮挡的范围不扩大为全设备保证。
