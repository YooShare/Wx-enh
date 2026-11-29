# Wx-enh / Yoo 1.4.5：异步对话框回调与名单加载

版本配置：`1.4.5-yoo-wx8078-api102` / Code15，`dev.yoo.wx8078`，显示名Wx-enh；目标微信8.0.78（3180）ARM64/API102。

## 报障与静态观察

用户在Bot权限管理的群聊开关、好友开关、长期记忆群聊/好友白名单上，遇到 `Script callback onShow() timed out (the interpreter never pumped its queue)`，同时名单加载慢。

本轮只读检查用户给出的main.java，不运行整个Bot，不使用附件里的账号名单、模型配置或日志。四个按钮使用相同的加载对话框/列表对话框链路，两种对话框都注册了onShow；仅凭错误不能区分具体哪次回调。onShow本身用于外观和按钮初始化，不执行名单SQL。

加载任务使用后台Thread，然后把名单构建回投主Looper。Bot自定义的三参数getInt不是模块二参数配置API：它在列表构建路径逐项读文件并解析JSON，热缓存名单也会重复该工作。原附件不改，此插件自身成本不能通过通用模块缓存或忽略读取安全地消除。

## 模块已确认缺口

Code14解释器在全局引擎表互斥锁竞争时将回调入队，waiter仅等待结果，不在owner释放后重新争取执行权；没有后续pump就会超时。全局锁还使忙碌的插件B阻塞空闲插件A。无差别的合作pump会把主Looper来源回调放到后台执行，不能仅加一个“session结束后pump”作为完整修复。

群列表的旧公共链路还存在N+1：两个脚本出口各扫描群联系人一次，getChatrooms再扫描一次；每群读取chatroom行，有行时再查nickname，查询数量为 `2+G+H`（H≤G）。好友列表路径是单次批读取，没有同样的逐群SQL问题。

## 修复约束

- 回调按所属引擎独立串行访问，注册表只做短锁查找；不得将Interpreter/Rc图无锁借给其它线程。
- UI来源依据真实Android公共Looper API辨认，不依据onShow函数名或线程名猜测；UI回调留在原调用线程，忙碌时待owner释放后重试。
- 排队请求必须有一次执行认领和过期取消；超时后不能在下一次pump偷偷产生副作用。worker Runnable的原有join/sleep合作语义需保留，close/reset不得复活旧实例。
- 群联系人只取同次快照，chatroom按最多200个唯一群ID绑定参数分批查询，只使用已存在的chatroomname/memberlist/displayname/roomowner字段。按原联系人顺序返回，名称、备注、群主、成员及失败回退语义保留，不维护长期真实名单缓存。

新增公共重载 `WeChatChatroomApi.getChatrooms(List<WeChatContact>)` 接收调用方群快照；无参方法仍可用并内部读取一次群快照。普通单群和群成员接口不改。

## 验证方法与尚未验证事项

独立真实Rust/JNI回归覆盖idle/busy onShow、原UI线程、跨插件隔离、并发返回值、超时后不重放、Runnable join、跨引擎嵌套所有权、关闭和reset。Java Looper及阻塞host仅为明确fixture，不启动Android对话框或真实微信。另fresh编译真实群API/DTO/模型及生产桥接片段，以合成1000群验证1次联系人扫描+5次分批查询，非设备耗时测量。

原附件/真实数据不改、不执行。333项既有JUnit加10项新回调JUnit，共343个不同测试全部通过、无跳过；另11组群列表合同、两种性能退化注入（应失败且被识别）、25项Rust库/JNI测试、11组点歌Runtime及4组协议移除检查通过。ARM64库已重建，旧JNI导出完整保留、无新增系统导入，LOAD段16KB对齐。正式Release/R8、原证书v2签名和最终DEX核验已通过。实际DEX按R8映射追踪两个WA出口经rawGroupList调用批量方法，分别只取一次群联系人；无参getChatrooms被R8内联，批量方法返回被收窄为ArrayList，这些事实不被伪装成未混淆二进制ABI。原45类1207个选定API声明保留，raw差异检查的预期FAIL原样记录并按确切新增与包装器分类。752份冻结输入、39份1.4.1朋友圈源、Code14顶栏/点歌/Adapter及协议移除保留，19份许可证/NOTICE未变。

## 本版交付标识

- APK：1.4.5-yoo-wx8078-api102 / Code15，4,351,421 bytes。
- APK SHA-256：`0baedb3c6a10ae86251a31cb69a80cbf93ae588b133bb581776bc1191012cc22`。
- 证书SHA-256：`e5de4d79389ff7d27bfad011dfeb3093e3ac1975cdd3b8587cfbbbe4948fde29`，与Code14相同。
- ARM64解释器SHA-256：`b3a298e58f07beb69a26ed095f2d2ff4a78de18be297355716a47a2a52455d54`。

## 设备验收边界

不保证任意耗时Java宿主调用都不会阻塞同步UI回调：同一个引擎正在不可中断宿主调用中，不能安全强抢执行权。第三方服务、插件自己逐项磁盘I/O、未公开JNI/旧解释器内部依赖及实际ART/View行为仍须具体设备验收。
