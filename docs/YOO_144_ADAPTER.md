# Wx-enh / Yoo 1.4.4：Adapter公共解释器修复

版本配置：`1.4.4-yoo-wx8078-api102` / Code14；应用ID `dev.yoo.wx8078`，显示名Wx-enh。目标仍为微信8.0.78（3180）ARM64/API102。

## 用户报错与复现

用户在Bot的 `showMultiSelectDialog` 中执行 `lv.setAdapter(adapter)`，宿主调用生成子类的 `android.widget.Adapter.getCount()` 时抛出 `AbstractMethodError`。

本轮未读取/执行用户Bot。以真实生产Bridge、Rust JNI及合成Java继承图复现：`BaseAdapter implements ListAdapter, SpinnerAdapter`，两个接口继承Adapter，四个必需方法仅声明在Adapter。Hchat显式类型和常见WA无类型写法在Code13生成器下均得到与用户相同的getCount错误。已对本地SDK公开API执行javap，确认Android真实BaseAdapter并未重新声明getCount/getItem/getItemId/getView；该问题不依赖微信混淆类。

## 公共修复

- 枚举整个父类链及递归接口闭包，按完整JVM方法描述符去重，不再只按名字/参数个数去重。
- 脚本实际实现的方法才生成dispatch：有类型方法匹配具体参数，无类型方法可承接相应同参数个数的host重载；保留协变返回和擦除后的描述符。
- 抽象方法只生成脚本分发，不为其制造非法super forwarder，不用0/null伪装实现。具体父类方法和可用default单独识别。
- 最近父类final覆盖规则、类声明优先和最具体接口abstract/default重声明处理单独保留，避免错误复活祖先方法。
- 覆盖匿名类、具名类、旧AST、外部Runnable回调、参数重载、数组返回、协变返回、菱形继承以及super调用；不只修一个Bot适配器。

## 删除使用协议与免责声明

按用户要求移除：首次协议弹窗、免责声明正文、30秒倒计时、输入“我同意”及其设置页状态、安装期TermsGate和同意键读写。废弃同意键不再读取，不删除用户真实配置。保留包名/版本/64位/精确进程校验、各功能原开关、其它危险操作确认、崩溃捕获原配置开关和第三方许可证/来源声明。

## 范围和验证

朋友圈39份生产源仍保持用户实测正常的1.4.1；设置顶栏、点歌、Code13目录/类名/DEX兼容层不改。旧APK、源码与签名材料保留，不操作真实微信、数据库或用户插件任务。

独立Adapter专项使用真实Rust解释器及宿主Java虚方法分发；Android界面由相同公开继承合同的fixture表示，不能替代ART/View实际运行。专项12项和原有321项JUnit合计333个不同测试已全部通过、无跳过；另22项Rust库单元/JNI测试、11组点歌Runtime、4组协议移除静态检查和既有生命周期/桥接/UI合同通过，分别统计。ARM64解释器已重建，全部旧JNI/动态导出保留、未新增外部符号、LOAD对齐16KB。正式Release/R8、原证书v2签名、原API45类1207声明保留及新增兼容入口精确分类通过。最终DEX已核对递归接口生成链存在，协议弹窗/TermsGate/同意键不存在；752份冻结构建输入未漂移，19份许可证/NOTICE文件保留。未将不可变raw API检查的预期FAIL覆盖为无条件ABI稳定。

## 最终交付标识

- 版本：1.4.4-yoo-wx8078-api102 / Code14。
- APK大小：4,354,301 bytes。
- APK SHA-256：`2292e640de356ded779cec77232a66794a448fbd611c181c9ded13a7d15ec72c`。
- 证书SHA-256：`e5de4d79389ff7d27bfad011dfeb3093e3ac1975cdd3b8587cfbbbe4948fde29`，与Code13相同。
- native SHA-256：`e6d28c14c4962dc42cf4ade1cb20964d5e664449d3ef8d1f8a18c8501314bcf7`。

## 设备验收边界

重新安装并彻底重启微信后，验证Bot多选弹窗创建、列表条数/内容/选择/滚动、取消关闭，再验证其它Hchat/WA插件。不同历史BeanShell内部类型、私有JNI、自校验、外部服务或未提供API仍需具体插件验收；本轮不承诺所有历史插件已全体真机通过。
