# 客服发送对象测试包：Code51

以正式3.1.1 / Code50（源码`e3fa449b7666db19bab53bde35b3c3fd20cad58c`）为基础，补上微信“客服消息”聚合文件夹里的实际子会话。测试包使用原签名、包名`dev.yoo.wxenh`，构建时覆盖为`3.1.2-kefu-test / Code51`；仓库正式默认版本仍是3.1.1/50，不创建正式版标签或Release。

## 列表接入

- 发送对象共用页的ALL_CHATS模式新增“客服”分类，标题为“客服消息”；“全部”也包含客服会话。现有好友、群聊、公众号和标签筛选保留。
- 仅加载原生`rconversation`中`parentRef='opencustomerservicemsg'`且username以`@kefu.openim`结尾的现有子会话，与78/80原生客服列表一致；首页“客服消息”聚合行本身不能被选成发送目标。
- 昵称、头像优先读取同一主库`OpenIMKefuContact`的nickname、bigHeadImg、smallHeadImg；昵称缺失回退rcontact镜像或真实ID，缺资料的有效会话仍可显示。不会把资料表中已经没有会话的历史记录全部加入。
- 查询前检查实际表列，只读取名单展示字段，不读取会话正文、digest、lvbuff或聊天历史；schema缺失不作跨账号长期缓存。新增来源失败只影响客服候选，不清空原有好友/群聊/公众号。
- 保存的仍是实际子会话ID，沿用现有搜索、初始已选置顶、筛选结果内全选/取消全选和保存流程。六类同时显示时使用现有chip样式的两行布局，原四/五类页面保留原行布局。
- 聊天内共用转发候选也追加客服及独立分类。FRIENDS、BOTH、GROUPS和官方原生好友群发仍保持原范围，客服不会混入好友、公众号或好友标签。原ContactOption/ContactItem/WeChatContact构造未改。

公共入口新增`WeChatApis.contact().contacts().getPickerCustomerServiceContacts()`，返回轻量WeChatContact记录，type=0只作名单模型，不冒充好友类型。原`getPickerContacts()`与`getPickerOfficialAccounts()`排除客服及聚合行。接口细节见[微信API](WECHAT_APIS.md)；原生表和调用链见[客服静态证据](WXENH_CUSTOMER_SERVICE_EVIDENCE.md)。

## 验证范围

新读取器和真实SQLite查询使用合成数据：25条生产Java读取器断言、21条production生成SQL的SQLite检查通过，覆盖聚合行排除、其它文件夹排除、无现有会话资料排除、缺资料ID回退、专表/镜像昵称、头像、去重、排序、缺表/缺列和稍后恢复。

```powershell
python -B -X utf8 scripts/run_customer_service_contact_tests.py
python -B -X utf8 scripts/run_customer_service_picker_tests.py
```

真实SelectedMessageContactRepository、ContactPickerNames、WeChatContact及分类器另执行14组JVM用例和8项UI源合同通过，覆盖全部列表、去重、显示资料、客服来源故障隔离、好友单独加载与从全量缓存派生好友的分类边界。26项既有设置/产品源合同、75项UI源检查及18功能/20组件产品范围检查通过。原签名R8/资源压缩构建、包名/Code51/签名/对齐/API102核验通过，47个脚本接口类和1341个公开成员保留，5个native库字节相同；最终随包验证记录另汇总源码提交与哈希。合成或构建通过不等于手机验收。

## 手机复测

1. 覆盖安装Code51并彻底重启微信，打开原来的“选择发送对象”页。
2. 查看“客服”分类是否列出微信客服消息文件夹里当前已有的会话，核对名称和头像；“全部”也应能搜索到。
3. 勾选一个对象保存，退出再进入，检查仍选中并置顶；好友、公众号、群聊和标签筛选不应混入客服。
4. 先用一条普通文字测试所需功能的发送，再按实际需要测试其它消息类型。测试不会由开发工具自动发送消息或操作用户微信。

本包的明确实现范围是客服名单接入、分类和选择数据保存；原生消息类型支持、客服接待权限/会话状态/服务端时效和实际发送成功不能仅由列表接入保证。若某种消息仍不能发，需要按该类型的真实发送链继续核对，不能把队列提交成功当成服务端收到。

本轮仅静态读取授权78/80 APK，没有读设备数据库、用户聊天、插件或配置，未写输入APK或Own项目，未把截图中的名称、账号或头像加入源码/测试。其它微信版本未在本轮静态覆盖。测试源码使用独立分支同步，不更新正式3.1.1标签及下载附件，不触发Actions、不改可见性或强推。
