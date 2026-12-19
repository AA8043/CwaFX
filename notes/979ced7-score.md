# CwaFX Java 项目评审

## 总分与评级

**73 / 100，C 级。** 评级采用 A（90–100）、B（80–89）、C（70–79）、D（60–69）、E（0–59）。

| 维度               |   得分 |    满分 | 一句话评价                                                               |
|--------------------|-------:|--------:|--------------------------------------------------------------------------|
| 代码规范与可读性   |     16 |      20 | 核心 API 的线程契约较清楚，启动阶段与扩展接口仍需补足说明。              |
| 架构与设计         |     14 |      20 | 编译期与运行时分层明确，容器职责、全局门面和 API 升级兼容仍有成本。      |
| 功能正确性与健壮性 |     11 |      20 | 容器回滚和配置原子替换有支撑，配置保存、任务回收和控件状态仍有实测缺陷。 |
| 性能与资源效率     |     11 |      15 | 队列与事件查找有明确的成本控制，表单整树重建和标签监听器积累值得优化。   |
| 安全性             |     13 |      15 | 配置目录和发行凭据有明确保护，本地配置读取缺少大小上限。                 |
| 可测试性与可维护性 |      8 |      10 | 有并发、进程和编译测试，发布流程与测试门禁仍可衔接。                     |
| **合计**           | **73** | **100** |                                                                          |

## 基线与验证

- 基线为 `979ced743ef7bf62db2ae88b2af07d5f9e55043a`，项目版本 `1.9.0`。范围包括 `core`、`annotation-processor`
  、配套测试、Gradle、CI 和用户文档。源码引用固定到评审提交。 [build.gradle.kts L7–8][src-1]。
- 按 JavaFX 桌面框架评估，六个维度均适用并保留原权重。安全检查侧重本地文件、反射、参数、日志及依赖。SQL、外部命令执行、Java
  原生反序列化和业务加密在评审范围内未见生产入口。
- Windows 11 x64、JDK 25.0.1、Gradle 9.6.0 上执行 `gradlew.bat clean test --console=plain`。核心模块 241 项，239 项通过、2
  项跳过。注解处理器 60 项全部通过。失败和错误均为 0。两项跳过分别因为环境缺少创建符号链接的权限，以及文件系统提供程序返回空的
  `fileKey()`。 [核心测试报告](core/build/reports/tests/test/index.html)、[注解处理器测试报告](annotation-processor/build/reports/tests/test/index.html)、[ConfigurationFileTest.java L70–85][src-2]、[ConfigurationOwnershipTest.java L134–145][src-3]。
- `build` 通过并生成两模块的 JAR、源码包和 Javadoc 包。干净编译报告 4 条 AutoService 泛型警告和未检查操作提示。Javadoc
  在核心模块达到默认报告上限 100 条，注解处理器模块报告 24 条。Linux 和 macOS
  未在本次环境中执行。性能影响按代码路径和对象持有关系判断，未进行压测、堆分析或覆盖率测量。
- 使用仓库的依赖审计任务生成两个模块的解析锁文件，2026 年 12 月 19 日将其中 37 个不同 Maven 坐标提交给 OSV
  API，返回零条匹配公告。查询覆盖锁文件中的编译、运行时、测试和注解处理配置。Gradle
  插件的完整传递图与打包内嵌代码未纳入查询。 [OSV API](https://google.github.io/osv.dev/api/)、[resolve-audit-dependencies.gradle L1–16][src-4]。
- 用 Git 忽略的 `build/review-979ced7/` 中的临时夹具验证 I6–I10。I5 通过对照标签源码与当前产物的 `javap -s` 输出验证。

## 详细评分理由

### 1. 代码规范与可读性（16 / 20）

**做得好的地方**

- `getBean` 的 Javadoc 交代构造器匹配、中断及 FX 线程限制，`getBeans` 说明注册快照的可见性规则。`cancelPress`、
  `clearRipples`、`unobserveTree`
  等方法名直接表达控件的生命周期动作。多数方法使用统一的四空格缩进。 [AppContext.java L338–347][src-5]、[AppContext.java L427–474][src-6]、[MaterialButtonSkin.java L180–255][src-7]。
- `Tasks.executeTask` 的文档说明提交线程、等待行为和返回值，并指出执行失败时应通过 `Task.getException()`
  和状态事件查询。 [Tasks.java L59–83][src-8]。

**存在的问题**

- **I1【一般】启动阶段的契约分散。** `startApplication` 从读取资源一直执行到交付用户事件，用 `new InitEvent(0)` 至
  `new InitEvent(3)` 编排阶段。设置处理器再用 `getSequence() == 1` 解释数字。阶段顺序变更时要同时核对生产者和消费者，日志中的
  “second time” 也难以定位具体阶段。扣 2 分。 [CwaFX.java L139–225][src-9]、[SettingsHandler.java L23–43][src-10]。
- **I2【轻微】文档与局部格式质量不均。** `AnnotationHandler` 的核心回调和类型参数缺少 Javadoc，`Form.Submission`
  把两个字段赋值放在构造器声明同一行。配置指南也同时写了默认目录为 `~/.cwafx/app-<入口类全名>` 和默认值为 `.`
  ，应用升级时容易沿用错误的快捷键迁移路径。扣 2
  分。 [AnnotationHandler.java L9–18][src-11]、[Form.java L404–424][src-12]、[configuration-and-i18n.md L124–132][src-13]、[configuration-and-i18n.md L190–194][src-14]。

### 2. 架构与设计（14 / 20）

**做得好的地方**

- 运行时库与编译期诊断分开，注解处理器单向依赖核心模块。框架以 `ServiceLoader` 装配 `AnnotationHandler`
  ，用泛型约束注解类型，旧扩展可以继续使用 `getEventTypes()`
  的默认实现。 [settings.gradle.kts L1–4][src-15]、[annotation-processor/build.gradle.kts L57–64][src-16]、[CwaFX.java L42–47][src-17]、[AnnotationHandler.java L9–18][src-11]。
- `TrayBackend` 和 `TitleBarBackend` 封装平台交互，`WindowChrome` 允许注入窗口 peer。托盘后端限制在 AWT 事件线程，应用回调经所属上下文进入
  JavaFX，可分别测试平台适配和应用行为。 [TrayBackend.java L8–20][src-18]、[TrayService.java L164–184][src-19]、[TitleBarBackend.java L7–23][src-20]、[WindowChrome.java L26–49][src-21]。

**存在的问题**

- **I3【一般】容器与窗口职责集中。** 超过千行的 `AppContext` 覆盖生命周期事务、依赖注入、构造器匹配和 FXML 注册。
  `registerFxmlPage` 还把通用容器与页面注册器及 JavaFX 节点绑在一起。约 700 行的 `Window`
  同时管理导航、监听器、模态框和通知动画，子系统修改需要理解更广的对象状态。扣 2
  分。 [AppContext.java L153–240][src-22]、[AppContext.java L620–649][src-23]、[AppContext.java L961–1039][src-24]、[Window.java L292–369][src-25]、[Window.java L372–489][src-26]、[Window.java L557–614][src-27]。
- **I4【一般】公开构造器会改变进程级活动应用。** `new CwaFX(...)` 调用 `CwaPlatform.setCwa(this)`，替换门面的应用引用并清除
  `fxAvailable`，而 `CwaFX.instance` 由 `start` 赋值。已有实例运行时，新建一个未启动实例就能改变静态 Bean 查找目标及 FX
  调度可用性。扣 2
  分。 [CwaFX.java L49–65][src-28]、[CwaFX.java L113–125][src-29]、[CwaPlatform.java L13–27][src-30]、[CwaPlatform.java L85–96][src-31]。
- **I5【严重】直接替换 1.8.0 的 JAR 会产生二进制兼容问题。** 对照标签源码与当前 `javap -s` 输出，`Tasks.executeTask(Task)` 的
  JVM 返回类型由 `void` 变为 `Task`。已编译调用方所用的旧方法描述符无法解析，会遇到 `NoSuchMethodError`。公开的
  `PendingDependency` 也从 record 组件访问器改为 Lombok 的 `getName()`、`isExplicitName()`、`isTypeFallback()`。扣 2
  分。 [Tasks.java（1.8.0） L54–65][src-32]、[Tasks.java L75–83][src-33]、[AppContext.java（1.8.0） L681–682][src-34]、[AppContext.java L1051–1058][src-35]。

### 3. 功能正确性与健壮性（11 / 20）

**做得好的地方**

- 容器通过就绪状态约束并发读取，等待被中断时恢复标志，回滚向等待方传播失败。`FieldAccessor` 的 `equals` 与 `hashCode`
  一致地采用目标对象身份，业务对象自身的可变相等性不会破坏待注入索引。 [AppContext.java L153–240][src-22]、[AppContext.java L293–324][src-36]、[FieldAccessor.java L42–50][src-37]。
- 配置写入使用同目录临时文件并优先原子替换，失败通过 `AutoCloseable` 清理。FXML
  页面初始化失败时仍尝试销毁控制器，并把清理异常附加到原始异常。 [ConfigurationIo.java L66–76][src-38]、[ConfigurationIo.java L253–263][src-39]、[FxmlViewHandler.java L33–58][src-40]。

**存在的问题**

- **I6【严重】配置目标同时被声明为文件和父目录时，启动检查放行，退出只保存部分数据。** `ConfigurationFileOwners`
  按完整路径及含全部剩余路径段的 `AliasKey` 分组，未检查一个文件目标是否是另一目标的父路径。隔离进程中用
  `review-settings.json` 和 `review-settings.json/child.json` 分别声明两个设置 Bean，首次启动成功，退出仅生成前者。写入异常出现在启动器线程，进程退出码仍为
  0。扣 3
  分。 [ConfigurationFileOwners.java L25–55][src-41]、[ConfigurationFileOwners.java L97–112][src-42]、[ConfigurationIo.java L166–185][src-43]、[CwaFX.java L232–250][src-44]。
- **I7【严重】整数配置会静默截断，随后可能以错误值写回。** `convertValue` 使用 `Convert.convert(type, raw)`
  转换普通数值，赋值前缺少范围检查。在当前依赖下，把 `4294967297` 分别作为设置 Bean 的 `int pageSize` 与启动配置
  `taskThreadPoolSize` 输入，实际结果均为 `1`。退出保存可能用截断值覆盖原设置。扣 2
  分。 [ConfigurationFieldInjector.java L45–80][src-45]、[ConfigurationFieldInjector.java L129–176][src-46]、[AppConfig.java L59–65][src-47]、[SettingsHandler.java L23–43][src-10]。
- **I8【严重】任务正常结束后仍可能占用跟踪容量。** `Tasks` 只在三个 Worker 终态事件的普通 handler 中移除跟踪记录，并以
  `tracked.size()` 判断容量。宿主的成功事件过滤器消费事件时，实测任务返回 `42`，但活动列表仍包含它。持续使用同一模式会积累记录，最终错误拒绝新提交。扣
  2 分。 [Tasks.java L85–103][src-48]、[Tasks.java L114–147][src-49]。
- **I9【一般】场景移除默认按钮后，另一个有效的默认按钮不会接管 Enter。** 两个按钮经 `Scene.getAccelerators().put`
  注册同一键，后注册者覆盖前者。实测移除后注册按钮，第一按钮仍标记为默认，Enter 的条目却消失。Escape 走同一个注册方法。扣 1
  分。 [MaterialButtonSkin.java L258–289][src-50]。
- **I10【一般】公开属性可绕开标签归属校验。** `selectTab` 拒绝列表外的标签，但 `selectedTabProperty()`
  返回内部可写属性。实测直接赋值可选中未加入当前面板的标签，监听器会采用该标签的内容，页头与内容可以失去对应关系。扣 1
  分。 [MaterialTabPane.java L110–127][src-51]、[MaterialTabPane.java L201–257][src-52]。

### 4. 性能与资源效率（11 / 15）

**做得好的地方**

-
任务池使用有界队列，提交拒绝时拆除刚安装的事件处理器。框架按事件类型与扫描版本缓存回调，快捷键读取复用不可变快照，命令面板仅在描述快照变化时重建搜索索引。 [Tasks.java L43–51][src-53]、[Tasks.java L85–103][src-48]、[CwaFX.java L291–316][src-54]、[KeyMappings.java L47–66][src-55]、[CommandPalette.java L116–153][src-56]。
- MaterialButton skin
  在窗口不可见时停止动画，销毁时解除窗口、场景和祖先监听，限制隐藏控件的动画与外部引用。 [MaterialButtonSkin.java L221–255][src-57]、[MaterialButtonSkin.java L303–329][src-58]。

**存在的问题**

- **I11【一般】移除标签时没有注销内容监听器。** 添加时安装的匿名监听器捕获面板和标签，移除只删除按钮并更新选择。宿主若继续持有移除的标签，该标签会保留旧面板。反复移除、重新添加还会累积监听器。扣
  2 分，依据注册和移除路径静态确认。 [MaterialTabPane.java L80–108][src-59]。
- **I12【一般】修改单项配置会在 FX 线程重建整张表单。** `rebuild()` 扫描所有现有控件以捕获状态，再为所有项新建控件、行和容器并恢复输入状态。大表单的单字段配置更新至少需要
  O(n) 次控件构建，连续更新还会重复分配和布局。扣 2
  分，依据调用路径与循环范围判断。 [Form.java L81–114][src-60]、[Form.java L527–582][src-61]。

### 5. 安全性（13 / 15）

**做得好的地方**

- 设置路径集中校验相对路径语法，内部 I/O 使用 `NOFOLLOW_LINKS` 并检查文件类型。共享目录依赖安全目录句柄。POSIX
  私有目录检查所有者及写权限，Windows 由宿主负责选择具有适当继承 ACL
  的目录。 [ConfigurationFile.java L22–49][src-62]、[ConfigurationIo.java L32–56][src-63]、[ConfigurationIo.java L122–163][src-64]、[ConfigurationIo.java L188–199][src-65]、[configuration-and-i18n.md L124–132][src-13]。
- 发布账户及签名材料由 GitHub Secrets 提供，默认 Log4j2 配置关闭隐式异常堆栈输出。CI 校验 Wrapper
  并定期扫描已解析依赖。命令注册器按参数定义转换输入并拒绝未知参数。 [publish-to-central.yml L3–30][src-66]、[log4j2.xml L2–13][src-67]、[gradle-wrapper.properties L1–8][src-68]、[build.yml L53–72][src-69]、[CommandRegistry.java L148–179][src-70]。

**存在的问题**

- **I13【一般】读取配置文档缺少大小上限。** 代码检查普通文件后调用 `readAllBytes()`，随后整体解码 UTF-8 并构建 JSON
  对象。偏大的本地设置或误放文件会同时占用多份内存并可能耗尽堆。该项按本地配置可用性扣 2
  分，依据代码路径静态判断。 [ConfigurationIo.java L50–56][src-71]、[JsonFileStore.java L25–38][src-72]。

### 6. 可测试性与可维护性（8 / 10）

**做得好的地方**

-
容器并发用例对就绪和单实例行为采用显式同步，归属测试以子进程检查诊断、退出和真实写盘。注解处理器测试以编译失败样例校验诊断信息。 [AppContextConcurrencyTest.java L139–196][src-73]、[ConfigurationOwnershipTest.java L37–90][src-74]、[AutowiredProcessorTest.java L42–70][src-75]。
- Gradle 集中声明 Java 工具链和 JUnit BOM，普通构建与发布元数据校验分开。CI 定义 Windows 构建，以及带窗口管理器的 Linux
  构建。设置、日志和任务容量有宿主配置入口。 [build.gradle.kts L44–69][src-76]、[build.gradle.kts L77–89][src-77]、[build.yml L19–51][src-78]、[AppConfig.java L17–65][src-79]、[configuration-and-i18n.md L75–94][src-80]。

**存在的问题**

- **I14【一般】发布任务没有验证待发布提交已经通过测试。** 构建工作流由 PR 与定期任务触发，构建矩阵跳过定期事件。发布工作流在
  `release.created` 上直接调用发布与关闭暂存仓库。仓库中的发布流程既未依赖同一提交的构建结果，也未随发布执行测试。扣 1
  分。 [build.yml L1–26][src-81]、[publish-to-central.yml L3–30][src-66]。
- **I15【一般】现有回归测试未覆盖已实测的组合场景。**
  归属测试覆盖同目标与合法共存，队列测试覆盖溢出与取消后容量复用，按钮测试覆盖单按钮拆卸。文件与父目录冲突、被消费的任务终态事件和两个默认按钮之间的交接仍有缺口。扣
  1
  分。 [ConfigurationOwnershipTest.java L37–90][src-74]、[TaskQueueTest.java L30–56][src-82]、[MaterialButtonTest.java L417–473][src-83]。

## 问题清单与修改建议

| 优先级 | 编号       | 修改建议与验收                                                                                                                                                     |
|--------|------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| P0     | I6         | 在配置归属校验阶段拒绝文件与父目录冲突，沿用现有别名判断的文件系统语义。进程级测试断言启动失败、诊断列出双方、配置目录未写入。使宿主可明确获知退出时的持久化失败。 |
| P0     | I7         | 对整数做精确转换和范围校验。拒绝越界及无法精确转换的值，按字段报告，验证失败时保留原 Bean 值。覆盖启动配置和嵌套字段。                                             |
| P0     | I8         | 观察 `Task.stateProperty()` 的终态并统一清理与解绑。测试宿主消费终态事件后记录仍被释放，其他任务可继续提交。                                                       |
| P0     | I5         | 发布前确定兼容策略。若需兼容旧二进制，保留原方法描述符和访问器，新行为增加独立入口。若选择破坏性升级，在发布说明列出重新编译与源码迁移要求。                       |
| P0     | I9、I10    | 定义默认和取消按钮的场景级候选及交接次序，覆盖隐藏、禁用和移除场景。让标签属性的赋值遵循与 `selectTab` 一致的归属约束。                                            |
| P1     | I11、I12   | 按标签保存并解绑内容监听器。复用未受变更影响的表单控件或合并更新，以大表单测量构建与布局成本。                                                                     |
| P1     | I13        | 在已打开的文件通道上实施有界读取。向宿主报告路径及超限类别，保留原文件。                                                                                           |
| P1     | I4         | 在应用实际启动时绑定静态门面，由同一状态所有者管理应用引用和调度可用性。覆盖运行中构造另一个上下文的场景。                                                         |
| P1     | I14、I15   | 将同一提交的验证结果接入发布流程，补齐上述组合场景的回归，并在满足文件系统前提的环境中执行相关用例。                                                               |
| P2     | I1、I2、I3 | 为启动阶段赋予具名契约，补齐 SPI 文档与配置迁移说明，再逐步拆分容器注册事务、构造器匹配、模态和通知实现。                                                          |

## 总结

CwaFX 已形成覆盖依赖注入、窗口、配置和后台任务的 JavaFX
框架，平台适配边界与现有测试能支撑后续演进。配置方面优先修复目标冲突与精确数值转换，避免首次退出才发现设置无法完整保存。运行时应保证任务的终态回收和多控件场景下的状态一致。发布前应把二进制兼容检查和跨平台回归接入验证流程。

[src-1]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/build.gradle.kts#L7-L8
[src-2]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/test/java/org/a8043/cwaFX/ConfigurationFileTest.java#L70-L85
[src-3]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/test/java/org/a8043/cwaFX/ConfigurationOwnershipTest.java#L134-L145
[src-4]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/.github/resolve-audit-dependencies.gradle#L1-L16
[src-5]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/AppContext.java#L338-L347
[src-6]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/AppContext.java#L427-L474
[src-7]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/components/MaterialButtonSkin.java#L180-L255
[src-8]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/tasks/Tasks.java#L59-L83
[src-9]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/CwaFX.java#L139-L225
[src-10]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/annotationHandlers/SettingsHandler.java#L23-L43
[src-11]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/annotationHandlers/AnnotationHandler.java#L9-L18
[src-12]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/components/form/Form.java#L404-L424
[src-13]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/docs/configuration-and-i18n.md#L124-L132
[src-14]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/docs/configuration-and-i18n.md#L190-L194
[src-15]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/settings.gradle.kts#L1-L4
[src-16]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/annotation-processor/build.gradle.kts#L57-L64
[src-17]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/CwaFX.java#L42-L47
[src-18]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/tray/TrayBackend.java#L8-L20
[src-19]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/tray/TrayService.java#L164-L184
[src-20]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/window/TitleBarBackend.java#L7-L23
[src-21]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/window/WindowChrome.java#L26-L49
[src-22]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/AppContext.java#L153-L240
[src-23]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/AppContext.java#L620-L649
[src-24]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/AppContext.java#L961-L1039
[src-25]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/window/Window.java#L292-L369
[src-26]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/window/Window.java#L372-L489
[src-27]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/window/Window.java#L557-L614
[src-28]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/CwaFX.java#L49-L65
[src-29]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/CwaFX.java#L113-L125
[src-30]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/CwaPlatform.java#L13-L27
[src-31]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/CwaPlatform.java#L85-L96
[src-32]: https://github.com/AA8043/CwaFX/blob/1.8.0/core/src/main/java/org/a8043/cwaFX/tasks/Tasks.java#L54-L65
[src-33]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/tasks/Tasks.java#L75-L83
[src-34]: https://github.com/AA8043/CwaFX/blob/1.8.0/core/src/main/java/org/a8043/cwaFX/AppContext.java#L681-L682
[src-35]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/AppContext.java#L1051-L1058
[src-36]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/AppContext.java#L293-L324
[src-37]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/FieldAccessor.java#L42-L50
[src-38]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/ConfigurationIo.java#L66-L76
[src-39]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/ConfigurationIo.java#L253-L263
[src-40]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/annotationHandlers/FxmlViewHandler.java#L33-L58
[src-41]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/ConfigurationFileOwners.java#L25-L55
[src-42]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/ConfigurationFileOwners.java#L97-L112
[src-43]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/ConfigurationIo.java#L166-L185
[src-44]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/CwaFX.java#L232-L250
[src-45]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/internal/ConfigurationFieldInjector.java#L45-L80
[src-46]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/internal/ConfigurationFieldInjector.java#L129-L176
[src-47]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/AppConfig.java#L59-L65
[src-48]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/tasks/Tasks.java#L85-L103
[src-49]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/tasks/Tasks.java#L114-L147
[src-50]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/components/MaterialButtonSkin.java#L258-L289
[src-51]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/components/MaterialTabPane.java#L110-L127
[src-52]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/components/MaterialTabPane.java#L201-L257
[src-53]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/tasks/Tasks.java#L43-L51
[src-54]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/CwaFX.java#L291-L316
[src-55]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/keyMapping/KeyMappings.java#L47-L66
[src-56]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/commands/CommandPalette.java#L116-L153
[src-57]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/components/MaterialButtonSkin.java#L221-L255
[src-58]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/components/MaterialButtonSkin.java#L303-L329
[src-59]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/components/MaterialTabPane.java#L80-L108
[src-60]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/components/form/Form.java#L81-L114
[src-61]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/components/form/Form.java#L527-L582
[src-62]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/ConfigurationFile.java#L22-L49
[src-63]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/ConfigurationIo.java#L32-L56
[src-64]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/ConfigurationIo.java#L122-L163
[src-65]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/ConfigurationIo.java#L188-L199
[src-66]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/.github/workflows/publish-to-central.yml#L3-L30
[src-67]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/resources/log4j2.xml#L2-L13
[src-68]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/gradle/wrapper/gradle-wrapper.properties#L1-L8
[src-69]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/.github/workflows/build.yml#L53-L72
[src-70]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/commands/CommandRegistry.java#L148-L179
[src-71]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/ConfigurationIo.java#L50-L56
[src-72]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/JsonFileStore.java#L25-L38
[src-73]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/test/java/org/a8043/cwaFX/AppContextConcurrencyTest.java#L139-L196
[src-74]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/test/java/org/a8043/cwaFX/ConfigurationOwnershipTest.java#L37-L90
[src-75]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/annotation-processor/src/test/java/org/a8043/cwaFX/annotationProcessors/AutowiredProcessorTest.java#L42-L70
[src-76]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/build.gradle.kts#L44-L69
[src-77]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/build.gradle.kts#L77-L89
[src-78]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/.github/workflows/build.yml#L19-L51
[src-79]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/main/java/org/a8043/cwaFX/AppConfig.java#L17-L65
[src-80]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/docs/configuration-and-i18n.md#L75-L94
[src-81]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/.github/workflows/build.yml#L1-L26
[src-82]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/test/java/org/a8043/cwaFX/TaskQueueTest.java#L30-L56
[src-83]: https://github.com/AA8043/CwaFX/blob/979ced743ef7bf62db2ae88b2af07d5f9e55043a/core/src/test/java/org/a8043/cwaFX/components/MaterialButtonTest.java#L417-L473
