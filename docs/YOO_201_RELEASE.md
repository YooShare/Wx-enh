# Wx-enh 2.0.1：日志对应问题修复

- 版本：**2.0.1 / Code 19**，包名仍为 **`dev.yoo.wxenh`**。
- 沿用2.0.0的RSA-3072签名，证书SHA-256为 `88ea4817e18f2af6d7a2eec70b1614c1939b627dd3cc1a8b2013242dc71bad81`；本轮不生成或覆盖密钥。
- 继承2.0.0的精确版本门，未知或交叉错配版本拒绝；当前适配范围见[README](../README.md#当前适配范围)。
- 不新增视频号设置项/下载菜单，不减少原十项功能；**保留脚本 `downloadFinderMedia`、共享详情解析与原调度**。不以移除解析、放宽ready或仅隐藏异常作为修复。

## 本次输入与原因

依据用户2026-11-29 19:57提供的LSPosed详细日志及两只已核验APK。当前日志包含模块Context查包失败、视频号详情请求零候选与重试耗尽，以及启动阶段数据库监听`databaseHooks=31 wrapperHooks=0 wrapperInserts=0`和输入框统计未就绪。旧进程/更早tombstone不当作本版故障的证据。

数据库两条未就绪消息只出现在启动早期，正常安装成功日志又被既有过滤器排除，因此**日志不足以证明预热后一直失败**。本次修正的是源码可确定的缺项快照永久短路和统计后续补装缺口，而不是宣称已复现旧缓存污染。

## 定点修复

### 模块资源Context

`NativeLibraryLoader`公开只读getter，返回API102入口已登记且当前可读的模块APK路径。`ModuleResources`优先挂载该APK，验证`addAssetPath`正cookie和完整的 `${APPLICATION_ID}:string/app_name`资源名称；成功不再依赖宿主PackageManager能否看见模块包。失败保留原始异常并按来源限频，资源为空不永久置loaded，允许迟到注册后恢复。

`HostRuntime`通过独立工厂取得纯模块resources/assets、宿主base的wrapper，不再要求`CONTEXT_INCLUDE_CODE`。宿主的包名、ClassLoader、theme、文件、偏好与application身份不被伪装或迁移。既有UI的host-first混合资源工厂保持分离；失败结果不永久缓存。原native加载/提取算法未重写。

### 视频号详情解析

8.0.80中没有旧`(long,String,int,int)` NetScene；原筛选即使找到同一CGI URI，也会因构造形状不同得到零候选。真实APK显示：

- 8.0.78保留`js3.m`四参数构造、`onGYNetEnd(int,int,int,String,network.y0,byte[])`以及网络队列发送。
- 8.0.80使用`th2.g4`的完整34参数构造与`k():f06.g`发送，回调为`A(int,int,String,protobuf.f,modelbase.n1):void`。
- 新版参数来自该APK自身`xa1.r7.am(long,String,int)`：feedId、nonce、commentScene、getIdScene=2、空字符串、true、空上下文、默认位图-8256和空marker；不是把旧的identityHashCode塞入新版scene参数。

新增纯Java `FinderDetailContract`集中校验两个目标的完整owner、构造/回调/返回类型与static/abstract约束。`FinderFeedDetailResolver`按实际host profile选择，缓存槽升级v3并逐次验证；未知profile失败关闭，不试另一版名字。旧版仍走原队列，新版走实际CGI入口。pending先登记再发送，回调按对应索引读取错误码与响应，保留feedId身份核验、不触无关请求；回调异常也释放等待，无Hook句柄不得缓存成安装成功。构造异常通过集中反射工具保留原始cause。

用户提供的主页菜单参考涉及菜单注入，不直接解决本次请求构造差异，因此未移植菜单。PB媒体URL/密链及既有解密下载分支保留，没有因修复扩大外部请求或新增功能入口。接口保留和离线通过不等于真实服务器、加密视频下载或用户脚本已经验收。

### 数据库wrapper和输入框统计

两个真实APK的wrapper仍有可执行的三参long插入与四参int更新方法：78为`kh5.b0`，80为`ai5.d0`。新增`DatabaseWrapperContract`校验精确owner和方法形状，以小范围反射补绑定，不触发共享DexKit查询。

首次监听安装前先补wrapper；全局snapshot命中和`resolveDatabaseApi`短路之前也校验/修复局部wrapper能力，成功更新该描述符，已就绪不重复加载或保存。没有将“31个底层hook”当作wrapper已ready，也没有删除必需wrapper insert hook。

输入框统计改用既有WARMUP调度器有限补装：只有真实订阅成功才记录installed，失败可在数据库后续ready时重试，不新增私有重试线程。既有统计计算和消息派发语义不改。

## 已执行的验证

- 真实`ModuleResources`、`ModuleResourceContext`及原混合资源类：10个隔离JVM场景通过。
- 真实Java契约及完整Kotlin视频号resolver：230项断言通过，含两版独立ClassLoader、34槽参数/默认位图、同步/异步模拟回调、缓存投毒修复、错误响应/身份/异常和无hook句柄拒绝。
- 真实DB契约、实际wrapper修复方法和完整数据库listener：92项检查通过，含空快照局部修复、负向形状、31个底层hook仍not-ready、两版wrapper及嵌套仅派发一次。
- 既有消息API两版各22项、绑定器228项、统计24项、本地插件8项、作用域及源码边界检查通过。

上述Android/反射/缓存/Xposed为临时边界；未在真实微信、Android16 hidden API、LSPosed、网络服务或用户插件执行。最终Release/R8/Manifest/证书/哈希与出货文件状态单独写入交付验证记录，不以旧版成功替代本版构建。

## 最终产物核验

本地离线 Release/R8 构建成功，开启资源压缩。最终包名 `dev.yoo.wxenh`、版本2.0.1/Code19、ARM64/API102、现代入口和单微信作用域、ZIP/DEX完整性及V2签名校验通过；证书与已交付2.0.0相同。787份冻结构建输入回读一致，五个出货native与2.0.0字节相同；未打入本机配置或签名材料。

- APK：`Wx-enh-2.0.1.apk`，4,353,705字节。
- APK SHA-256：`99fdb86e7abe6b885eff5587f3a0270f173841ed331914724fb4c23c87bac35e`。
- 选定1.1.0历史基线1207/1207非R8包装声明成员保留，无未分类的缺失声明；严格原始比较器仍因包装名称、新增接口及解释器演进报告FAIL，原报告保留，不宣称任意旧二进制ABI兼容。

以上不是设备验收；尤其新版CGI真实服务器响应、下载/解密结果、Android16资源挂载和具体用户插件仍需安装后回归。

## 安装与交付约定

本APK应使用同包同签名覆盖2.0.0，保留配置与插件；不自动清理用户目录或旧cache。若仍安装旧`dev.yoo.wx8078`身份，应先停用旧模块，勿新旧同时挂钩。升级后彻底停止并重开微信，再导出本轮新日志验收。

先交付APK；没有本次另行明确同意，不启动GitHub授权、上传源码/文档、创建标签或Release、触发Actions。工作区原有大量dirty成果保留，不reset/clean。
