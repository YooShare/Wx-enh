# Wx-enh 2.0.4

版本：**2.0.4 / Code 22**，包名 `dev.yoo.wxenh`，沿用2.0.3签名。适配范围见[README](../README.md#当前适配范围)。

## 本版模块兼容修复

本版不修改用户插件源码。针对原插件在WA环境正常、Wx-enh环境报错的差异，修复模块BeanShell-Rust/JNI兼容层：

- primitive数组TypeRef（尤其 `boolean[]`）现在使用真实primitive名称生成Java数组。此前数组类型名为空，导致 `Class.forName("")`，在 `AlertDialog.Builder.setMultiChoiceItems(items, boolArr, listener)` 处报 `ClassNotFoundException: Invalid name:`。
- 修复顶层显式同名导入的短名缓存：原插件先导入 `org.json.JSONObject`，再导入 `com.alibaba.fastjson2.JSONObject`。此前namespace虽更新，解释器缓存仍first-wins，`JSONObject.parseObject`会错调org.json并被插件空catch吞掉，表现为勾选不落盘／重开默认关闭。本版让源码import与host importClass共同更新显式短名及对应缓存；普通全限定名查找不抢占已有显式短名，变量绑定不改。
- 原插件的 `putInt` / `getInt` 算法、路径和源码保持原样。补测实际磁盘JSON由独立host parser读取、关闭重开、新解释器及独立新JVM进程读取均保留0/1状态。没有把保存问题转嫁给插件或把失败默认为成功。局部块内import的一般词法解析不在此次顶层修复范围。
- 既有StringBuilder/JNI UTF-16、旧data路径、配置持久化、视频号、资源Context、数据库wrapper和输入框统计修复保留。

## 离线验证

- 直接从原始归档逐字提取设置／存储方法，保留原 `new boolean[GroupNumber]` 声明及两种JSONObject的原始导入顺序。在同时存在两种JSON库的临时合成Android/对话框/群组边界中，旧模块库复现数组报错；仅修数组时仍在同名导入检查失败。两处均修复后，原代码25项检查通过，独立新JVM进程3项重读检查通过。先前使用修改过数组副本的22项检查已弃用，不能当作本次原插件验收证据。
- 新增通用primitive/import回归44项断言，覆盖8种primitive数组、boolean精确重载、源码/API显式import往返、FQN不抢短名、变量不覆盖及双JSON真实解析。
- Rust库单测：bsh-jvm 3项、bsh-rs 12项、bsh-runtime 10项通过。
- 既有插件运行时、回调、Adapter回归通过。
- 原插件归档SHA-256仍为`63581fbea4ccfc8e2d4d1393d5bc83ef4c0fca0a59d525f2ee340a1d24ada9cd`；源码未修改、不随APK打包。
- 模块已有dirty成果保留，构建输入及签名配置按原项目规则核对。

## 边界

没有运行完整用户插件、没有访问微信真实群组、没有发送消息、没有调用网络或用户API。对话框、群组和存储均为临时夹具，不是Android ART/微信真机验收。安装后请彻底停止并重开微信，再打开“群监听设置”，勾选一个群、退出弹窗、重新打开确认状态是否保留。

本次未上传GitHub、未创建Release/标签、未触发Actions。
