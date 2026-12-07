# wx-enh 未知版本兼容逻辑 v2

本轮目标是完善未知版本的特征定位、语义验证和缓存逻辑，**不是新增8.0.81全局白名单**。8.0.80与用户提供的8.0.81仅作为两个真实对照样本。

原API102入口、现有wx-enh设置入口、`dev.yoo.wxenh`身份、原签名和未知版本加载资格均保持。当前源码正式基线仍为3.0.7 / Code44，研发测试包使用 `3.0.7-compat-v2-test / Code46` 环境覆盖，不创建正式发行版。

## 实际静态样本

| 项目 | 8.0.80 | 8.0.81 |
| --- | --- | --- |
| 包名 | com.tencent.mm | com.tencent.mm |
| versionCode | 3220 | 3220 |
| ABI | arm64-v8a | arm64-v8a |
| 文件字节数 | 286,320,088 | 296,164,820 |
| SHA-256 | `024c53bfc192c463d56b66a676d9133f6d5b1cdcd435601d02d4f6632a333152` | `4b79d12f6ef12b396d3ba766553563f5010d8886057f37de01abc615f6a36b7a` |

两版Code相同，进一步说明不能只按versionCode选缓存或认定内部结构相同。8.0.80既有只读证据检查168项通过；新增功能分别记录调用、字段、寄存器和序列化语义，详见下方专属文档。

本次没有可调用的DexClub连接，因此使用项目已有只读DEX解析器、本机工具和新增生产读取器进行小范围取证。没有在电脑上执行微信类、真实请求、评论或插件，也没有改写输入APK或Own项目。

## 一、Finder详情：通用CGI语义合同

### 两版共同证据

两版详情构造都使用URI `/cgi-bin/micromsg-bin/findergetcommentdetail`。80构造位于`th2.g4`，81位于`tk2.h4`，相关引用类型也重新混淆；本次没有把这些类名写成81运行时白名单。

真实原生调用者分别是80的`xa1.r7.am(J,String,int)`和81的`com.tencent.mm.plugin.a8.Bm(J,String,int)`。它们的构造参数语义一致：

- feedId、nonce、commentScene直接来自原生三参调用者；
- getIdScene=2、feedUsername为空字符串、needUpdate=true；
- context槽13显式null，默认位图槽32为`-8256`，marker为null；
- 其余可选槽位使用原生默认参数。

### 未知版本如何判断

动态定位结合URI、业务字符串、完整参数角色、继承、原生调用者、callback路由和dispatch。只读`FinderCgiDexEvidenceReader`从实际ClassLoader代码容器中验证目标caller的直线调用前缀、36个参数word和同对象dispatch，拒绝错误mask、角色调换和receiver。

80 dispatch为`k()`、81为`l()`；callback和返回引用类型也变化。新合同捕获实际反射成员，不依赖这些混淆名。80直接路由与81多一层boolean桥的路径均有证据和测试。

DEX `class_defs`在实际样本中并非全局按owner排序，读取器没有沿用错误排序假设。坏、重复或缺方法的patch定义不会被后续base正证据覆盖。

原78/80精确快路和未知旧四参NetScene路径保留。现代动态分支现正确传递dispatch，并用独立v2 schema缓存构造、callback、dispatch、native caller和route；完整运行时身份不变时不重复扫描证书。

详细证据：[FINDER_DYNAMIC_V2_EVIDENCE.md](FINDER_DYNAMIC_V2_EVIDENCE.md)。

## 二、扫码：纠正15参数假设

**Code45动态定位要求15参数wrapper的假设不准确。** 两个真实样本的主处理方法都为16参数，同owner直接wrapper实际上都是12参数：

```text
Activity, String, int, String, int, int,
callback, scannerView, Bundle, boolean, int, boolean
```

本次通过真实字节码逐寄存器确认，主处理方法参数下标2/3/4分别为scanUIScene、source、getA8KeyScene。wrapper的来源转换方法两版指令相同，映射为`1→34、0→4、3→42、其他→30`。

未知版本匹配现要求：精确业务双锚点、共同角色日志、完整16参数结构、12参数强类型调用边，以及同owner的`(int)->int`来源转换调用关系。它不再因为错误的15参数caller假设拒绝实际可用的80/81同构入口。

来源改写保持原产品策略，只修改source和getA8KeyScene两个值；不改scanUIScene或其余参数。原`(4,37)→(0,4)`策略保留，但它不是本次从wrapper转换中新验证的组合。

两样本均未观察到15参数主体或同owner的15参数wrapper，因此没有为了旧表述虚构该入口。只要将来仍满足已证实的结构和语义关系，可按新合同定位；未知15布局继续拒绝按参数数量猜位置。微信原生扫码不被禁用。

详细证据：[SCAN_DYNAMIC_V2_EVIDENCE.md](SCAN_DYNAMIC_V2_EVIDENCE.md)。

## 三、评论：从固定字段名改为wire语义

已移除评论防撤回的`hostProfile != null`硬门及`h/i/m/r`固定猜测数组。

80的DTO为`gd5.mg6`，81为`ci5.dk6`；两者均在`SnsObject.CommentUserList`保留具体泛型。真实`op`双向序列化/解析和原生业务读取共同确认：

| wire | 语义 | 两样本实际字段 |
| ---: | --- | --- |
| 1 | 用户标识 | d |
| 4 | 评论类型 | 相应int字段 |
| 5 | 评论内容String | h |
| 6 | 创建时间int | i |
| 7 | CommentId int | m |
| 12 | CommentId2 long | r |

`q`虽然同为long，但属于wire11，不能按“第一个long”当作评论ID。原生`getCommentId`分支读取r/m，内容和时间还分别有`comment_content`、`getAdCreateTimeByComments`业务来源证据。

### 运行时验证与缓存

后台从实际泛型确认DTO类型，对受限protobuf类的**全新空实例**设置有界哨兵，调用一次真实`toByteArray`，通过wire号和严格类型确认字段语义；字段改名不影响匹配。对字段数、候选数、输出长度和执行前后时间预算进行限制。

真实评论节点不被拿来做探针或重复序列化。恢复完成后的最终`SnsObject`输出序列化仍按原流程保留，因为需要生成写回的attrBuf。

缓存只保存字段描述符，按完整实时runtimeKey、实际loader、功能schema隔离；冷启缓存命中不构造DTO或重复探针。泛型被剥离时，只从实际CommentUserList观察Class后排队，不捕获用户节点；首次未就绪操作明确跳过，不能记为已保护。

只有ready快照发布成功，调度任务才返回成功。确定的零/多匹配不重复执行探针；序列化异常或预算失败使用现有调度器有限重试；取消继续传播，关闭后不发布。原评论标记、server优先local的身份、严格Int/Long、去重和伪评论排除语义保留。

详细证据：[SNS_COMMENT_DYNAMIC_V2_EVIDENCE.md](SNS_COMMENT_DYNAMIC_V2_EVIDENCE.md)。

## 验证与边界

新增独立回归：

```text
scripts/run_finder_dynamic_v2_tests.py --verify-apks
scripts/run_scan_dynamic_v2_tests.py
scripts/run_sns_comment_dynamic_v2_tests.py
```

Finder实际APK证书检查先在本机设置`WECHAT_APK_8080`、`WECHAT_APK_8081`，不把本机样本路径写成运行时分派条件。三个新入口与既有13组相关回归统一运行，结果随Code46验证记录提供。

- 本次真实APK结果属于**静态定义、调用、寄存器及wire语义证据**，不是Android ART、Xposed或服务器端验收。
- 合成fixture故意改变类名、字段名、mask和调用关系，验证未知版本家族判定、拒绝噪声、缓存与失败处理；不把fixture当成真实微信运行。
- 8.0.78保留原基线快路和回归；本轮新增静态样本只有提供的80/81。
- 未来若业务协议、默认参数布局、调用图或可读取代码来源超出已证实家族，相应能力仍应返回不可用。没有保证所有未来微信版本全功能自动适配。
- 尚未在手机上安装或进行81及其它未知微信版本的实机操作，UI、实际详情下载、扫码及评论防撤回须逐项测试。
- 测试包保留原证书、R8和资源压缩；未推送、创建tag、正式发版或自动操作用户数据。
