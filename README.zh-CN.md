# CallFlow · Java 调用链分析

[English](README.md) · 0.5.0 · IntelliJ IDEA 2026.3 · [MIT 许可](LICENSE)

从一个 Java 方法出发，逐层展开它调用的方法，也可以反向查找谁调用了它。CallFlow 使用 IDEA 的 Java PSI 和项目索引在本地分析，无需额外服务或 API 密钥。

![结账示例中有两种支付实现，右侧显示从控制器到订单保存方法的路径](docs/checkout.png)

## 试一遍结账示例

把 [CheckoutController.java](examples/demo/CheckoutController.java) 放到 Java 源码目录的 `demo` 包中。等索引完成后，在 `checkout(int)` 方法内右击，选择「查看业务调用链 (CallFlow)」。

- `OrderService` 只有一个项目实现，树中直接展示 `OrderServiceImpl.submit()`。
- 展开 1.3 的 `Payment.charge()`，可以看到银行卡和钱包两个候选实现。
- 选择 1.4 的 `OrderRepository.save()`，右侧显示 `checkout → submit → save`。按回车打开方法声明，用「定位调用处」回到提交订单时调用它的那一行。

图中是无界面 IDEA 实例渲染的插件面板。示例特意保留了库存不足时的提前返回，这条分支不会执行支付或保存。

## 使用

1. 在 Java 方法声明或方法体内右击，选择「查看业务调用链 (CallFlow)」。也可以在 Find Action 搜索 CallFlow。
2. 在底部 CallFlow 窗口用向下、向上箭头切换调用方向。下拉框默认选「精简」，隐藏常见属性访问、Builder、日志、库调用和部分对象转换。「标准」恢复对象转换和参数。「全部」展示已解析的库调用等细节，外部库为叶节点。切到上游时下拉框禁用，切回下游保留原选择。
3. 展开箭头继续分析。仅有一个项目实现的抽象方法直接显示实现，多个实现时展开看候选。双击或回车打开声明。「定位调用处」打开当前边对应的源码。「以此为起点」在独立标签页中查看选中的方法。
4. 下拉框右侧的图标依次为「刷新」「以此为起点」「定位调用处」。将鼠标停在图标上可查看提示。上游包含引用及通过父接口发起的可能调用。

每个起点对应一个可关闭的标签页，重复打开同一方法会切回已有页。标签按类名和方法名显示，重载方法附带参数类型。每页独立保留调用方向、显示范围、展开状态和选中路径。源码变动后点击「刷新」重新分析当前页。

左侧按真实层级缩进。同一个方法直接调用的节点对齐，编号 1.9.1 表示 1.9 下的第一个可见子项。首层只有一个实现节点时，自动预览它下方第一个有实现的 Service 分支。点击任一节点，右侧显示从起点到该节点的路径、接口来源和方法签名。可拖动中间分隔条调整两侧宽度。

CallFlow 跟随 IDEA 界面主题。切换主题时，调用树、右侧路径、选中行和工具栏随之更新，保留当前选中节点和已展开的分支。单独切换编辑器代码配色不会改变工具窗口。

层级标签按类名后缀推断。API、Service、Repository 和 Internal 使用当前主题的链接、成功、警告和紫色标签配色。主题缺少对应颜色时沿用平台默认值。识别分层时可直接看标签文字。

静态结果包含分支、lambda 和方法引用，不代表运行时一定会执行。不解析反射、跨服务请求和动态代理。排查遗漏时先看「全部」，再看未解析数、项目依赖和索引状态。过滤按方法及类型特征判断，项目内自定义映射方法也可能被隐藏。

## 构建、安装和验证

已在 macOS、JDK 21 和 IntelliJ IDEA 2026.3.2 上验证。脚本使用 IDEA 自带的 Kotlin 编译器和 JetBrains Runtime，插件支持 263.* 构建。

```bash
# 如果安装路径不同，将 IDEA_HOME 改为对应的 Contents 目录
export IDEA_HOME="/Applications/IntelliJ IDEA.app/Contents"
./build.sh
./build.sh test
```

在 IDEA 的 Settings → Plugins → 齿轮 → Install Plugin from Disk 中选择 `dist/callflow-idea-0.5.0.zip`，按提示重启。请确保 Java 插件已启用。

测试使用独立的无界面 IDEA 实例，项目和索引均保存在 `build/` 中。控制台最后显示 `CALLFLOW PASS` 表示测试通过。分发包仅含插件本体。
