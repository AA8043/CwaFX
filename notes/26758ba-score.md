# CwaFX 项目评审

**总分 72 / 100，评级 B（良好）**

评审基线为 `26758ba8432679e6846fbba383d0dca815dd9b64`。范围包括 JavaFX 核心库、注解处理器、测试、文档及构建发布配置。项目共有 108 个生产 Java 文件和 39 个名为 `*Test.java` 的测试类。评级采用 A ≥ 85、B ≥ 70、C ≥ 60、D < 60。六个维度均适用，评分沿用原权重。

Windows 上显式指定本机 JDK 25.0.1 后执行 `.\gradlew.bat '-Porg.gradle.java.installations.paths=C:\Program Files\Java\jdk-25.0.1' build --rerun-tasks --console=plain --warning-mode all`，19 个任务实际执行，构建成功。JUnit XML 记录核心库 180 个用例、注解处理器 53 个用例，**233 个全部通过，无跳过**。以下缺陷来自源码审查。验证范围为现有 Windows 构建与测试、静态性能分析及直接运行时依赖公告查询。 [核心库测试报告](E:/CwaFX/core/build/reports/tests/test/index.html) · [注解处理器测试报告](E:/CwaFX/annotation-processor/build/reports/tests/test/index.html)

## 分维度评分

| 维度 | 得分 | 满分 | 一句话评价 |
|------|-----:|-----:|------------|
| 代码规范与可读性 | 16 | 20 | 关键线程契约有说明，部分公共入口和启动阶段难以从代码直接理解。 |
| 架构与设计 | 15 | 20 | 两个模块分工明确，启动、容器和页面注册之间的提交边界偏弱。 |
| 功能正确性与健壮性 | 12 | 20 | 覆盖了多种常规失败，跨线程回调、关闭与恢复路径仍可能损坏状态。 |
| 性能与资源效率 | 11 | 15 | 已将任务移出 FX 线程，任务积压、全量事件扫描和退出写盘仍有成本。 |
| 安全性 | 11 | 15 | 命令输入有结构化校验，配置路径约束和默认日志需要收紧。 |
| 可测试性与可维护性 | 7 | 10 | 测试断言扎实，普通构建依赖发布属性且缺少持续验证。 |
| **合计** | **72** | **100** | |

## 详细评分理由

### 1. 代码规范与可读性（16 / 20）

**做得好的地方**

- `getBean` 的 Javadoc 解释了构造器匹配、失败保留和 FX 线程的等待规则，`await` 在捕获中断后恢复标志并保留原因。调用方可以据此判断何时使用查找接口。 [AppContext.java:170](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/AppContext.java:170) · [AppContext.java:294](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/AppContext.java:294)
- 窗口几何逻辑使用 `MIN_WIDTH`、`TITLE_HEIGHT`、`hasAccessibleTitle` 等名称表达约束。对主屏优先的注释说明了重叠屏幕时如何选取结果。 [WindowPlacement.java:9](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/window/WindowPlacement.java:9) · [WindowPlacement.java:24](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/window/WindowPlacement.java:24) · [WindowPlacement.java:75](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/window/WindowPlacement.java:75)

**存在的问题**

- 【一般】启动函数约 77 行，同时处理配置读取、基础 Bean 注册、JavaFX 启动、类扫描和四个初始化阶段。生产者发出 `new InitEvent(0)` 到 `new InitEvent(3)`，处理器用 `init.getSequence() == 2` 表达回调阶段。阅读或调整顺序时需要逐处核对数字的语义。 [CwaFX.java:112](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/CwaFX.java:112) · [CwaFX.java:165](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/CwaFX.java:165) · [BeanHandler.java:23](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/annotationHandlers/BeanHandler.java:23)
- 【轻微】`AnnotationHandler` 的两个公共方法缺少 Javadoc，扩展作者需要从启动和分发实现推断调用线程、异常传播和顺序。构建也报告了 Javadoc 注释缺失。包名 `annotationHandlers`、`keyMapping` 使用混合大小写，和其他全小写包的风格不统一。已有发布包名涉及源代码兼容性。 [AnnotationHandler.java:1](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/annotationHandlers/AnnotationHandler.java:1) · [AnnotationHandler.java:8](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/annotationHandlers/AnnotationHandler.java:8) · [KeyMappings.java:1](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/keyMapping/KeyMappings.java:1) · [CwaFX.java:190](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/CwaFX.java:190)

### 2. 架构与设计（15 / 20）

**做得好的地方**

- `settings.gradle.kts` 将运行时库与编译期校验拆成两个制品，注解处理器依赖核心模块中的注解。运行时通过 `ServiceLoader` 发现 `AnnotationHandler`，编译期处理器可以用 `Diagnostic.Kind.ERROR` 将签名问题定位到源码元素。 [settings.gradle.kts:3](E:/CwaFX/settings.gradle.kts:3) · [annotation-processor/build.gradle.kts:57](E:/CwaFX/annotation-processor/build.gradle.kts:57) · [CwaFX.java:41](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/CwaFX.java:41) · [OnEventProcessor.java:46](E:/CwaFX/annotation-processor/src/main/java/org/a8043/cwaFX/annotationProcessors/OnEventProcessor.java:46)
- 窗口外观通过 `TitleBarBackend` 接入，`WindowChrome` 提供可注入后端的构造器，`WindowPlacement` 独立计算几何位置。平台相关操作集中，窗口定位可用常规单元测试验证。 [WindowChrome.java:26](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/window/WindowChrome.java:26) · [WindowPlacement.java:18](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/window/WindowPlacement.java:18) · [WindowPlacementTest.java:29](E:/CwaFX/core/src/test/java/org/a8043/cwaFX/window/WindowPlacementTest.java:29)

**存在的问题**

- 【一般】704 行的 `AppContext` 同时负责跨线程生命周期、反射构造、依赖注入状态和窗口表。类级 `@Getter` 还将可变的窗口 `HashMap` 直接提供给调用方，窗口创建器通过 `getWindows().entrySet().removeIf(...)` 改写容器内部状态。窗口状态约束与容器并发约束因此分散。 [AppContext.java:26](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/AppContext.java:26) · [AppContext.java:48](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/AppContext.java:48) · [AppContext.java:586](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/AppContext.java:586) · [WindowCreator.java:186](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/window/WindowCreator.java:186)
- 【一般】FXML 处理器先执行 `registry.registerFactory(...)`，再执行 `context.addBean(...)`。后续注册或订阅回调失败时，Bean 生命周期能将注册标记为失败，页面工厂仍留在 `PageRegistry`，同名注册随后会被拒绝。两个注册表缺少共同的提交或补偿动作。 [FxmlViewHandler.java:38](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/annotationHandlers/FxmlViewHandler.java:38) · [FxmlViewHandler.java:50](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/annotationHandlers/FxmlViewHandler.java:50) · [AppContext.java:134](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/AppContext.java:134) · [PageRegistry.java:26](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/navigation/PageRegistry.java:26)
- 【一般】服务列表用接口的简单类名拼接 `"Services"` 作为键，并以 `List.class` 注册。不同包的同名接口会合并进同一列表，公开注入类型中的泛型参数无法区分这两组实现。未来增加服务时可能改变已有注入的内容。 [ServiceHandler.java:26](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/annotationHandlers/ServiceHandler.java:26) · [BeanHandler.java:94](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/annotationHandlers/BeanHandler.java:94)

### 3. 功能正确性与健壮性（12 / 20）

**做得好的地方**

- Bean 以 `CompletableFuture` 传播构造结果，非 FX 等待方可收到原始失败，FX 线程在必须等待时快速报错。已有用例覆盖并发构造、替换失败保留原注册和中断恢复。 [AppContext.java:62](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/AppContext.java:62) · [AppContext.java:170](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/AppContext.java:170) · [AppContextConcurrencyTest.java:79](E:/CwaFX/core/src/test/java/org/a8043/cwaFX/AppContextConcurrencyTest.java:79) · [AppContextConcurrencyTest.java:278](E:/CwaFX/core/src/test/java/org/a8043/cwaFX/AppContextConcurrencyTest.java:278) · [AppContextConcurrencyTest.java:306](E:/CwaFX/core/src/test/java/org/a8043/cwaFX/AppContextConcurrencyTest.java:306)
- JSON 文件先写到同目录临时文件，通过原子移动替换，文件系统不支持时回退到普通替换，最后清理临时文件。命令参数还对整数进行精确范围转换并拒绝非有限数值。 [JsonFileStore.java:73](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/JsonFileStore.java:73) · [CommandParameter.java:95](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/commands/CommandParameter.java:95)

**存在的问题**

- 【严重】`publishUserEvent` 在持有应用对象监视器时调用同步 `notifyEvent`，`dispatchPendingUserEvents` 也在同一监视器内分发。后台线程发布事件时，若 `@OnFXThread` 回调再次调用 `publishUserEvent`，FX 线程等待监视器，后台线程等待 FX 回调结束，双方均无法推进。 [CwaFX.java:282](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/CwaFX.java:282) · [CwaFX.java:294](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/CwaFX.java:294) · [Util.java:41](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/Util.java:41) · [CwaPlatform.java:91](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/CwaPlatform.java:91)
- 【严重】`FXApp.stop()` 在 FX 线程上通过普通生命周期入口发送 `DestroyEvent`。此时若后台调用仍占用 `activeLifecycle`，`await` 会在 FX 线程立即抛异常，销毁事件处理器和监听器均无法运行。设置与窗口状态可能未保存，已启动的任务线程可能阻止 JVM 退出。 [FXApp.java:42](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/FXApp.java:42) · [CwaFX.java:198](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/CwaFX.java:198) · [AppContext.java:112](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/AppContext.java:112) · [AppContext.java:170](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/AppContext.java:170) · [SettingsHandler.java:38](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/annotationHandlers/SettingsHandler.java:38) · [WindowCreator.java:53](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/window/WindowCreator.java:53) · [Tasks.java:35](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/tasks/Tasks.java:35)
- 【严重】设置回滚用 `original.put(field, field.get(bean))` 保存字段引用。如果自定义反序列化器原地修改现有集合或嵌套对象后抛出异常，`field.set(bean, value)` 会写回同一个已修改的实例，随后正常关机仍会序列化该半更新状态。启用损坏备份可以保留原文件副本。 [SettingsHandler.java:38](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/annotationHandlers/SettingsHandler.java:38) · [SettingsHandler.java:84](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/annotationHandlers/SettingsHandler.java:84) · [SettingsHandler.java:125](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/annotationHandlers/SettingsHandler.java:125)
- 【严重】导航在提交 `current` 和历史栈之前调用 `Page.onNavigate`。若该回调成功发起另一次导航，外层调用还会继续提交过期的 `previous`，覆盖内层的当前页，内层页面可能既不在当前页中也不在历史栈中，无法随窗口释放。FX 线程串行执行仍允许这种同步重入。 [Window.java:216](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/window/Window.java:216) · [WindowNavigation.java:29](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/navigation/WindowNavigation.java:29) · [WindowNavigation.java:86](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/navigation/WindowNavigation.java:86) · [WindowNavigation.java:99](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/navigation/WindowNavigation.java:99)
- 【严重】`addBean(BeanKey, Object)` 仅检查非空，随即发布实例。若实例与键声明的类型不兼容，错误在之后的查找或字段注入才表现为类型转换或反射赋值异常，原有合法注册也可能已被替换。 [AppContext.java:249](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/AppContext.java:249) · [AppContext.java:326](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/AppContext.java:326) · [AppContext.java:408](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/AppContext.java:408) · [BeanKey.java:27](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/BeanKey.java:27) · [FieldAccessor.java:30](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/FieldAccessor.java:30)
- 【一般】`FieldAccessor` 的 `equals` 与 `hashCode` 都采用反射字段和目标对象的身份，二者匹配。但是反复调用 `getDeclaredFields()` 得到的同一声明可由不同 `Field` 对象表示。延期注入表可能为同一字段和目标留下多条记录，持有新访问器的成功路径也可能清不掉旧记录。 [FieldAccessor.java:36](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/FieldAccessor.java:36) · [Classes.java:61](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/Classes.java:61) · [BeanHandler.java:94](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/annotationHandlers/BeanHandler.java:94) · [AppContext.java:549](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/AppContext.java:549)

### 4. 性能与资源效率（11 / 15）

**做得好的地方**

- 后台命令由 `Task.call()` 执行，跟踪列表在 FX 线程更新。窗口维护属性监听器的清理操作，释放时统一执行，原生标题栏也在隐藏或释放时解绑会话。 [CommandRegistry.java:180](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/commands/CommandRegistry.java:180) · [Tasks.java:60](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/tasks/Tasks.java:60) · [Window.java:259](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/window/Window.java:259) · [Window.java:279](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/window/Window.java:279) · [WindowChrome.java:106](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/window/WindowChrome.java:106)

**存在的问题**

- 【一般】`dispatchEvent` 每次遍历全部已扫描注解并匹配全部处理器，基础开销随注解数与处理器数的乘积增长。处理快捷键和用户事件时，`BeanHandler` 还重复获取声明方法，`getBeans(clazz)` 会复制并扫描注册表。热键由 FX 线程分发，这些开销会随应用组件数量增长。 [CwaFX.java:210](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/CwaFX.java:210) · [BeanHandler.java:50](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/annotationHandlers/BeanHandler.java:50) · [AppContext.java:201](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/AppContext.java:201) · [AppContext.java:378](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/AppContext.java:378) · [Window.java:123](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/window/Window.java:123)
- 【一般】固定线程数搭配无界 `LinkedBlockingQueue`，每次提交还先把任务加到可观察列表。生产者长期快于执行器时，任务、关联对象及 UI 列表会一起增长。取消排队任务后也没有显式从队列移除。 [Tasks.java:35](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/tasks/Tasks.java:35) · [Tasks.java:60](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/tasks/Tasks.java:60) · [CommandRegistry.java:206](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/commands/CommandRegistry.java:206)
- 【一般】退出时设置序列化、快捷键保存、窗口状态保存与磁盘替换均在销毁回调内同步执行。多个设置对象或慢磁盘会延长 FX 停止阶段，当前评审没有采集延迟数值。 [FXApp.java:42](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/FXApp.java:42) · [SettingsHandler.java:38](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/annotationHandlers/SettingsHandler.java:38) · [KeyMappings.java:38](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/keyMapping/KeyMappings.java:38) · [WindowCreator.java:53](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/window/WindowCreator.java:53) · [JsonFileStore.java:73](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/JsonFileStore.java:73)

### 5. 安全性（11 / 15）

**做得好的地方**

- 命令执行收集未声明参数、约束类型、检查可用性并校验需要确认的操作。交给处理器的是校验后的只读参数映射。确认标记属于进程内工作流约定，调用方的授权仍由宿主应用控制。 [CommandRegistry.java:139](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/commands/CommandRegistry.java:139) · [CommandRegistry.java:158](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/commands/CommandRegistry.java:158) · [CommandRegistry.java:180](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/commands/CommandRegistry.java:180)
- 发布令牌和签名材料经 GitHub Actions secrets 注入。FXML 加载与反射绑定由宿主类及其注解或打包资源驱动，评审代码中的信任边界为同进程应用与类路径。 [.github/workflows/publish-to-central.yml:23](E:/CwaFX/.github/workflows/publish-to-central.yml:23) · [FxmlViewHandler.java:25](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/annotationHandlers/FxmlViewHandler.java:25) · [FxmlViewHandler.java:77](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/annotationHandlers/FxmlViewHandler.java:77)

**存在的问题**

- 【一般】默认 Log4j 配置以 `debug` 同时写控制台和用户目录文件。分发前记录整个事件，`NewBeanEvent` 的 Lombok `@Value` 默认把 `object` 放进字符串表示。宿主 Bean 的 `toString()` 若包含设置值或个人数据，可能被默认日志记录。 [core/src/main/resources/log4j2.xml:4](E:/CwaFX/core/src/main/resources/log4j2.xml:4) · [core/src/main/resources/log4j2.xml:13](E:/CwaFX/core/src/main/resources/log4j2.xml:13) · [CwaFX.java:210](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/CwaFX.java:210) · [NewBeanEvent.java:7](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/events/NewBeanEvent.java:7)
- 【一般】设置处理器把注解中的文件名直接交给 `new File(settingsBaseDir, annotation.value())`，处理器只校验空白值。路径可以偏离文档描述的配置目录，运行时也未约束目录链接的解析结果。输入来自应用代码，当前风险是配置写入范围靠宿主和部署环境约束。 [SettingsHandler.java:29](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/annotationHandlers/SettingsHandler.java:29) · [SettingsProcessor.java:32](E:/CwaFX/annotation-processor/src/main/java/org/a8043/cwaFX/annotationProcessors/SettingsProcessor.java:32) · [docs/configuration-and-i18n.md:44](E:/CwaFX/docs/configuration-and-i18n.md:44)
- 【轻微】Gradle Wrapper 固定了下载地址与版本，属性文件缺少发行包的 `distributionSha256Sum` 固定值。添加校验可让工程自行验证用于执行构建的分发产物。 [gradle/wrapper/gradle-wrapper.properties:1](E:/CwaFX/gradle/wrapper/gradle-wrapper.properties:1)

依赖公告查询覆盖 11 个直接运行时坐标的精确版本，包括 Log4j 2.26.1、Hutool 5.8.40、JNA 5.14.0、JavaFX controls / fxml 27.0.1.1、SLF4J 2.0.18 与 AnimateFX 1.3.0。OSV 返回零条匹配，传递依赖和构建插件需另行核查。SQL、命令执行和框架自有加密协议在生产代码扫描中均无适用入口，安全维度保留原权重。 [core/build.gradle.kts:8](E:/CwaFX/core/build.gradle.kts:8) · [core/build.gradle.kts:68](E:/CwaFX/core/build.gradle.kts:68) · [OSV API](https://osv.dev/docs/)

### 6. 可测试性与可维护性（7 / 10）

**做得好的地方**

- 注解处理器测试用真实 `JavaCompiler` 编译源码片段，校验成功状态、诊断级别、消息和行号，也支持通过服务发现验证处理器注册。核心库包含并发门闩用例、基于临时目录的设置往返用例及 Windows 原生窗口颜色验证。 [annotation-processor/src/test/java/org/a8043/cwaFX/annotationProcessors/ProcessorTestSupport.java:20](E:/CwaFX/annotation-processor/src/test/java/org/a8043/cwaFX/annotationProcessors/ProcessorTestSupport.java:20) · [AppContextConcurrencyTest.java:39](E:/CwaFX/core/src/test/java/org/a8043/cwaFX/AppContextConcurrencyTest.java:39) · [SettingsHandlerTest.java:26](E:/CwaFX/core/src/test/java/org/a8043/cwaFX/SettingsHandlerTest.java:26) · [WindowsTitleBarNativeTest.java:41](E:/CwaFX/core/src/test/java/org/a8043/cwaFX/window/WindowsTitleBarNativeTest.java:41)
- Gradle Wrapper、Java 25 工具链及 JUnit BOM 固定了主要构建与测试条件。设置类将线程池大小、关闭时取消策略和损坏文件备份开关集中在启动配置。 [gradle/wrapper/gradle-wrapper.properties:3](E:/CwaFX/gradle/wrapper/gradle-wrapper.properties:3) · [build.gradle.kts:20](E:/CwaFX/build.gradle.kts:20) · [build.gradle.kts:38](E:/CwaFX/build.gradle.kts:38) · [AppConfig.java:18](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/AppConfig.java:18)

**存在的问题**

- 【一般】根脚本及两个模块在配置阶段执行 `project.findProperty(...) as String` 读取发布账号和开发者元数据。对应属性缺失时，普通 `build` 或 `test` 也会在 Gradle 配置阶段失败。现有 GitHub 工作流由 release 事件触发，直接调用发布任务，缺少独立的提交或 PR 构建验证。 [build.gradle.kts:8](E:/CwaFX/build.gradle.kts:8) · [core/build.gradle.kts:39](E:/CwaFX/core/build.gradle.kts:39) · [annotation-processor/build.gradle.kts:28](E:/CwaFX/annotation-processor/build.gradle.kts:28) · [.github/workflows/publish-to-central.yml:3](E:/CwaFX/.github/workflows/publish-to-central.yml:3) · [README.md:120](E:/CwaFX/README.md:120)
- 【一般】FXML 处理器自行实现 `Platform.runLater`、`result.get()` 和异常解包。现有 `CwaPlatform` 同步桥接还监听 FX 停止信号，两份实现的语义已分化。JSON 和导航测试覆盖常规失败分支，高风险组合仍缺少定向断言。 [FxmlViewHandler.java:53](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/annotationHandlers/FxmlViewHandler.java:53) · [CwaPlatform.java:91](E:/CwaFX/core/src/main/java/org/a8043/cwaFX/CwaPlatform.java:91) · [SettingsHandlerTest.java:53](E:/CwaFX/core/src/test/java/org/a8043/cwaFX/SettingsHandlerTest.java:53) · [WindowNavigationTest.java:126](E:/CwaFX/core/src/test/java/org/a8043/cwaFX/navigation/WindowNavigationTest.java:126)
- 【轻微】核心库以 `api` 导出 `log4j-core` 和 `log4j-slf4j2-impl`，将日志实现随库传递给下游。如果宿主应用已有 SLF4J provider，运行时可能报告多个 provider 并选择意外的实现。 [core/build.gradle.kts:74](E:/CwaFX/core/build.gradle.kts:74) · [core/src/main/resources/log4j2.xml:13](E:/CwaFX/core/src/main/resources/log4j2.xml:13)

## 问题清单与修改建议

### P0（必须修复）

| 问题 | 修改建议与验收条件 |
|------|--------------------|
| 【严重】同步事件重入死锁 | 在同步范围内只维护去重、队列和启动状态，释放锁后再分发。测试后台线程发起事件、FX 回调再次发布，以及启动队列转入正常分发时的顺序。 |
| 【严重】活动生命周期使应用跳过销毁 | 设计独立的关闭协调，进入停止态后拒绝新事务，让已在途事务有明确的完成或取消结果，保证清理在 FX 可用期间执行。测试后台生命周期未结束时触发退出，断言任务、窗口、设置三路均完成处理。 |
| 【严重】无效设置导致部分状态被写回 | 先反序列化到独立设置对象并校验，成功后提交，或为自定义反序列化器提供明确的事务接口。用修改嵌套集合后失败的场景验证内存状态和随后写回内容。 |
| 【严重】导航回调重入破坏页面所有权 | 为导航与激活设置一致的重入语义，在当前转换完成后调度嵌套请求，或在进入转换前明确拒绝重入。对导航、替换和返回验证页面显示、历史及释放次数。 |
| 【严重】Bean 注册接受错误类型 | 在更新注册表和发送事件前验证声明类型与实例的兼容性。测试无效替换保留已有实例，覆盖接口与父类注册，并明确原始类型键是否支持对应包装对象。 |

### P1（强烈建议）

| 问题 | 修改建议与验收条件 |
|------|--------------------|
| 【一般】容器及服务键的所有权分散 | 用专用窗口 API 代替可变表访问。将 FXML 两种注册放入同一提交范围，失败时补偿。在服务注册层按接口全限定类型区分并为原名称保留过渡方式。 |
| 【一般】延期注入依赖字段对象身份 | 使用 `Field.equals/hashCode` 表达字段声明，目标实例继续按身份比较。增加同一字段多次扫描及再次注入的用例。 |
| 【一般】事件扫描、队列积压及退出 I/O | 对事件类型建立处理器和方法索引，为任务队列设可配置容量并明确拒绝与取消行为，在 FX 采集必要状态并协调后台写盘。测量热键分发延迟、队列峰值和退出耗时。 |
| 【一般】配置目录与日志边界 | 约束设置路径落在约定目录并定义链接处理与已有配置迁移规则。库日志默认只记录事件类型和少量标识，由宿主控制日志目录、级别与后端。 |
| 【一般】测试与发布配置耦合 | 将必需发布属性校验延迟到发布任务，新增 JDK 25 的 PR 构建门禁。合并同步 FX 桥接逻辑，并为 P0 场景加入回归用例。 |

### P2（建议优化）

- 【一般】用具名阶段替代启动数字，并按配置读取、JavaFX 启动、扫描和初始化拆开 `startApplication`。若已有扩展消费 `InitEvent` 序号，可保留兼容映射。
- 【轻微】补齐 `AnnotationHandler` 等公共接口的 Javadoc，注明线程、顺序、失败传播与版本兼容约定。包名大小写在新增包中按 Java 惯例统一，已有包名随兼容计划处理。
- 【轻微】固定 Gradle 分发包的官方 SHA-256，定期核查已解析的依赖图和构建插件，逐步处理编译和 Javadoc 告警。

## 总结

CwaFX 的模块划分和公共 API 已能支撑多个 JavaFX 应用场景，现有测试覆盖了容器、控件、原生窗口和编译期校验。最优先的是确定事件分发、页面切换和应用关闭的生命周期边界，修复同步重入与停止竞态。其次应保证配置恢复与注册的原子性，防止失败后保存部分更新或留下不完整的注册。将普通构建与发布凭据解耦，并把这些组合场景纳入持续集成，可以为后续版本提供稳定的回归验证。
