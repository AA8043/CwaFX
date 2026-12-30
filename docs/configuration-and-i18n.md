# 配置与国际化

## app.json

文件位置固定为 `src/main/resources/app.json`（打包后是 classpath 根目录）：

| 字段                 | 类型   | 默认值       | 说明                                |
|----------------------|--------|--------------|-------------------------------------|
| `defaultLanguage`    | 字符串 | JVM 默认语言 | 启动时使用的 `Locale`，例如 `zh-CN` |
| `taskThreadPoolSize` | 整数   | `2`          | `Tasks` 固定线程池大小              |
| `taskQueueCapacity`  | 正整数 | `256`        | 后台任务等待队列的容量 |
| `settingsBaseDir`    | 路径   | `~/.cwafx/app-<入口类全名>` | 设置文件的基础目录，支持 `~` |
| `sharedSettingsDirectory` | 布尔值 | `false` | 使用安全目录句柄访问预建的共享配置目录 |
| `cancelTasksOnShutdown` | 布尔值 | `true` | 关闭任务服务时中断线程池并取消跟踪中的任务；`false` 时让已提交任务继续执行 |
| `appPlugin` | 对象 | `{"enabled": false, "dir": "./plugins"}` | 应用插件的启动选项 |

`defaultLanguage` 传给 `Locale.forLanguageTag`，必须使用 BCP 47 标签，如 `zh-CN`、`en-US`。
不要填写 `zh_CN`；下划线格式用于资源文件名，不用于这个配置字段。

### 系统托盘

在 `app.json` 中配置托盘的启动默认值。

```json
{
  "systemTray": {
    "enabled": true,
    "icon": "/icons/tray.png",
    "tooltip": "我的应用"
  }
}
```

- `enabled` 默认为 `false`。设为 `true` 后，框架在 JavaFX 启动时异步尝试注册托盘图标。
- `icon` 从应用 classpath 根目录读取。省略时使用内置图标，资源缺失或无法读取时记录警告并使用内置图标。
- `tooltip` 是提示文字。省略或设置为空字符串时关闭提示。

托盘是否可用取决于 JDK 和当前桌面环境。应用可通过 `TrayService` 查询注册状态，并在运行时更新图标、提示和菜单。 [系统托盘接入示例](interface-and-tasks.md#系统托盘)

## 应用插件

在 `app.json` 中启用插件。省略 `dir` 时使用应用工作目录下的 `./plugins`。

```json
{
  "appPlugin": {
    "enabled": true,
    "dir": "./plugins"
  }
}
```

把插件 JAR 直接放在该目录中。每个 JAR 根目录都须包含 UTF-8 编码的 `plugin.json`，内容须为一个 JSON 对象。插件类和应用类一起参与 Bean 创建、依赖注入和生命周期回调。各 JAR 使用独立的类加载器，共用宿主提供的 API 和依赖。把私有依赖打包进插件 JAR。

启用后，应用入口包或其子包必须声明且只声明一个 `@AppPluginConfig` 类，插件目录为空时同样适用。该类需要公开无参构造器和 `@Bean(single = false)`。框架以 JAR 文件名（含 `.jar`）为 Bean 名创建一个实例，把整个 `plugin.json` 对象绑定到该实例。字段由宿主定义，例如下列配置类可读取 `{"displayName": "导出工具"}`。

```java
import org.a8043.cwaFX.annotations.AppPluginConfig;
import org.a8043.cwaFX.annotations.AppPluginConfigChecker;
import org.a8043.cwaFX.annotations.bean.Bean;

@AppPluginConfig
@Bean(single = false)
public class PluginConfig {
    public String displayName;

    @AppPluginConfigChecker
    private void checkDisplayName() throws Exception {
        if (displayName == null || displayName.isBlank()) {
            throw new Exception("displayName 必填");
        }
    }
}
```

配置字段使用与 `@Settings` 相同的转换、setter、`@Ignore` 和可选的 `@Deserializer`。Bean 注入和绑定完成后，框架在 `@Initialize` 之前按方法名运行配置类直接声明的所有 `@AppPluginConfigChecker` 无参 `void` 实例方法。校验异常会终止启动。框架只在启动时读取 `plugin.json`。

启动后可通过 `context.findBeanExact(PluginConfig.class, "export.jar")` 查找配置。JAR 文件名也用于加载和配置错误的诊断。

## 启动进度

在 `app.json` 中设置 `startup-progress-report.enabled` 为 `true` 后，CwaFX 会直接向 STDOUT 输出启动进度。默认关闭。

```json
{
  "startup-progress-report": {
    "enabled": true,
    "weights": {
      "bean-initialization": 60
    },
    "bean-weights": {
      "com.example.Session": 3
    }
  }
}
```

每条进度记录占一行，例如 `[STARTUP-PROGRESS]0.52,Loading session`。进度使用小数点，最多保留六位小数，从 `0` 开始并单调递增或持平。
操作文本中的换行会替换为空格。启动步骤和排队的用户事件全部处理成功后才输出 `[STARTUP-PROGRESS]1,Startup complete`。

| `weights` 中的键 | 默认权重 | 启动步骤 |
|---|---:|---|
| `javafx` | 10 | 启动 JavaFX |
| `class-scan` | 10 | 扫描类 |
| `bean-creation` | 10 | 注册和创建单例 Bean |
| `dependency-injection` | 15 | 注入依赖和加载设置 |
| `bean-initialization` | 50 | 调用 Bean 初始化回调 |
| `finalization` | 5 | 派发最后一轮初始化事件和排队的用户事件 |

`bean-weights` 按 `Class.getName()` 指定权重，嵌套类名称包含 `$`。进入 Bean 初始化阶段时，对已注册、尚未初始化且声明了
`@Initialize` 的单例实例分配权重，每个默认值为 `1`。该实例的所有回调成功后，其权重才计入进度。这个阶段的剩余权重在阶段完成时计入。

两组权重分别按各自的总权重归一化。权重接受非负 JSON 数字。缺失或无效的值使用默认值，未知键会被忽略。
一组参与计算的权重全部为零时，该组恢复默认权重。

## 日志

CwaFX 默认在运行时提供 Log4j2。随库提供的 `log4j2.xml` 仅将 `INFO` 及以上级别的消息写入控制台，并省略异常详情。

应用可复制默认文件，修改根日志级别和 appender，再用 JVM 参数 `-Dlog4j2.configurationFile=/path/to/my-log4j2.xml` 指定应用配置文件。通过 `File` 或 `RollingFile` appender 的 `fileName` 可选择写入目录。需要记录完整异常时，在所选 appender 的 `PatternLayout` 中显式添加 `%ex{full}`；异常消息可能包含宿主应用的输入。显式指定配置文件可避免多个 JAR 含有同名配置时受 classpath 顺序影响。

更换后端时，从 CwaFX 依赖中排除 `org.apache.logging.log4j` 下的 `log4j-core` 和 `log4j-slf4j2-impl`，再添加应用使用的 SLF4J 2 provider。Gradle Kotlin DSL 示例使用 Logback。

```kotlin
dependencies {
    implementation("io.github.aa8043:cwafx:{版本}") {
        exclude(group = "org.apache.logging.log4j", module = "log4j-core")
        exclude(group = "org.apache.logging.log4j", module = "log4j-slf4j2-impl")
    }
    runtimeOnly("ch.qos.logback:logback-classic:{版本}")
}
```

Maven 应用可在 CwaFX 的 `<dependency>` 中为这两个制品添加 `<exclusions>`，并把选定的 provider 加为运行时依赖。

## 语言资源

在 `src/main/resources/languages/` 创建 `messages.properties`（英文）和区域文件，例如 `messages_zh_CN.properties`：

```properties
window.title=示例应用
window.ready=窗口已准备就绪
modal.info=提示
modal.ok=确定
```

在代码中使用 `I18n.get("window.title")` 读取当前译文。需要让界面随语言切换更新时，绑定 `I18n.getProperty(key, args...)` 返回的只读属性。

```java
label.textProperty().bind(I18n.getProperty("window.ready"));
```

FXML 可以通过静态属性 `I18n.i18nKey` 绑定文本，属性值直接填写资源键。

```xml
<?import javafx.scene.control.Label?>
<?import org.a8043.cwaFX.i18n.I18n?>

<Label I18n.i18nKey="window.ready" />
```

`I18n.i18nKey` 支持 `Labeled`（包括 `Label`、`Button` 和 `MaterialButton`）、`Text`、`MenuItem`、`Tooltip`、`Tab` 和 `MaterialSwitch`。
在 Java 中也可用 `I18n.setI18nKey(label, "window.ready")` 建立或替换文本绑定。

在 JavaFX Application Thread 上调用 `I18n.load(Main.class, Locale.forLanguageTag("zh-CN"))` 即可切换语言。传入应用入口类以定位应用资源包，已绑定的文本会自动更新。

## 设置持久化

`@Settings` 类必须是单例 Bean。启动第二阶段会从 JSON 文件填充对象，应用停止时将对象写回同一路径：

```java

@Bean
@Settings("settings.json")
public class UserSettings {
    public boolean darkMode;
    public int pageSize = 20;
}
```

实际文件位于 `settingsBaseDir/settings.json`。首次运行且文件不存在时使用字段默认值。

`@Settings` 接受相对于 `settingsBaseDir` 的文件路径，可包含普通子目录。目录内的符号链接和 Windows 目录联接会被拒绝。已有的目录内文件继续沿用原路径。升级前如有文件保存在目录外，请先将文件移入 `settingsBaseDir`，再将注解改为相对路径。

每个 `@Settings` 类必须使用独立的配置文件。配置根目录下的 `keyMappings.json`、`windowStatus.json` 和 `nodesState.json` 由框架保留。多个来源指向同一目标时，启动会在读取这些文件之前失败，错误会列出来源及其路径。

从旧版本升级且原先省略了 `settingsBaseDir` 时，请在启动前将工作目录中的 `@Settings` 文件、`keyMappings.json` 和 `windowStatus.json` 复制到 `~/.cwafx/app-<入口类全名>`，并保留相对路径。也可以显式将 `settingsBaseDir` 指向原目录。嵌套入口类使用 JVM 类名，例如 `com.example.Outer$App`。

普通模式要求宿主确保配置目录及其上级路径只能由可信主体修改。在 POSIX 上，配置目录及其子目录须归应用用户所有，且只允许所有者写入。框架新建的目录及文件分别使用 `0700` 和 `0600`。Windows 上使用宿主目录继承的 ACL，宿主应选择仅受信任用户可修改的目录。

共享部署可显式启用 `sharedSettingsDirectory`。请提前创建配置根目录和所需子目录，使用无符号链接的实际路径。框架通过打开的目录句柄读写文件，文件系统须支持 `SecureDirectoryStream` 及同目录原子替换。读写路径不满足这些条件时应用会报告错误。共享目录中的文件内容仍应由可信写入方管理。新建文件在 POSIX 上归应用账户所有，权限为 `0600`。

应用停止时，框架在 JavaFX 线程采集设置、快捷键和窗口配置。JavaFX 退出后，启动线程写入这些快照，并在所有写入尝试结束后报告失败。

自动映射只处理实际存在的实例字段。加载时通过无参构造器创建独立的设置草稿，优先调用对应的 setter，也可直接写入公开字段。构造器应为草稿创建独立的可变数据。
解析和校验成功后，框架将 JSON 中对应的可写字段提交到原 Bean。保存时优先调用对应的 getter，也可直接读取公开字段。加载和保存都跳过 `@Autowired`、`transient` 和 `org.a8043.cwaFX.annotations.settings.Ignore` 标记的字段，普通类的 `final` 字段只在保存时读取。
嵌套字段支持无参 JavaBean、record 及其数组、集合和 Map。record 通过规范构造器加载，缺失、为 `null` 或标记 `@Ignore` 的组件使用 Java 类型默认值。`@Ignore` 也可标记 getter 或 setter，跳过对应的保存或加载操作。`File` 字段接受路径字符串，支持展开开头的 `~`。
依赖构造参数、跨字段赋值或已有 Bean 状态的设置类可以使用自定义事务。

自定义 `@Deserializer` 需要从原来的 `void deserialize(JSONObject)` 迁移到静态方法。解析和校验在该方法中完成，
返回的 `SettingsUpdate<T>` 在 JavaFX 线程以一次状态赋值提交。序列化仍可通过 `@Serializer` 使用已有的 JSON 格式。

```java
import cn.hutool.json.JSONObject;
import org.a8043.cwaFX.annotations.Settings;
import org.a8043.cwaFX.annotations.bean.Bean;
import org.a8043.cwaFX.annotations.settings.Deserializer;
import org.a8043.cwaFX.config.SettingsUpdate;

@Bean
@Settings("settings.json")
public class NavigationSettings {
    private String home = "dashboard";

    public String getHome() {
        return home;
    }

    @Deserializer
    private static SettingsUpdate<NavigationSettings> deserialize(JSONObject json) {
        String home = json.getStr("home", "dashboard");
        if (home.isBlank()) throw new IllegalArgumentException("home must not be blank");
        return bean -> bean.home = home;
    }
}
```

读取、解析或校验失败时，Bean 保留加载前的值。应用完成初始化后，退出时保存 Bean 的当前状态。

## 快捷键

通过 `KeyMappings` 注册快捷键，并在 Bean 方法上使用 `@OnKeyPressed`：

```java

@Autowired(name = "KeyMappings")
private KeyMappings keyMappings;

@Initialize
private void registerKeys() {
    keyMappings.add(new KeyMapping(
        "save", KeyCombination.keyCombination("Ctrl+S"), null));
}

@OnKeyPressed("save")
private void save() {
}
```

窗口的 `Scene` 在处理按键时查询当前映射，因此 `add` 和 `setKey` 的修改对已创建的窗口也生效。
这些方法先更新内存中的映射，收到应用销毁事件（`DestroyEvent`）时才保存到
`settingsBaseDir/keyMappings.json`；只有 `settingsBaseDir` 为默认值 `.` 时，文件才位于工作目录。
下次创建 `KeyMappings` 时读取该文件，注册同名快捷键时优先使用已保存的组合键。

### 默认值、冲突与编辑器

注册时可用第四个参数提供动作说明的国际化 key；原三参数构造方法仍可用，编辑器会直接显示动作名：

```java
keyMappings.add(new KeyMapping("save",
    new KeyCodeCombination(KeyCode.S, KeyCombination.SHORTCUT_DOWN),
    null, "shortcut.save"));
```

在应用语言资源中添加 `shortcut.save=保存文件`。注册动作名称必须唯一。
`onlyIn` 保持精确焦点匹配：只在焦点恰好位于指定 Node 时启用，不包含其子节点。

同一次按键最多分发一个 `KeyPressEvent`：精确焦点动作优先于全局动作，同级按注册顺序选择第一个。
改键和恢复默认不改变注册顺序；被控件或录入编辑器消费的事件不会再分发。
该规则管理 CwaFX 动作，不管理应用自行设置的 Scene accelerators 或操作系统快捷键。

```java
keyMappings.setKey("save", KeyCombination.valueOf("Ctrl+Shift+S"));
boolean customized = keyMappings.isOverridden("save");
keyMappings.resetToDefault("save"); // 删除用户覆盖，采用本次注册的默认组合键
keyMappings.resetAllToDefaults();   // 清除所有覆盖，包括当前未注册的动作

// FX 线程：只读、可观察的当前映射列表，元素包含 defaultKey、descriptionKey、overridden。
ObservableList<KeyMapping> mappings = keyMappings.getMappings();
List<KeyMappingConflict> conflicts = keyMappings.getConflicts();
List<KeyMappingConflict> preview = keyMappings.getConflicts(
    "save", KeyCombination.valueOf("Ctrl+P")); // 预览，不修改配置
```

冲突检测覆盖全局与全局、全局与精确焦点、相同精确焦点之间的组合键重叠；不同焦点 Node 不互相冲突。
检测使用 JavaFX 的实际匹配规则，处理 `ANY` 修饰键和当前平台 `Shortcut` 别名。
标准 `KeyCodeCombination`、`KeyCharacterCombination` 按当前键盘布局检测；`NO_MATCH` 表示未分配。
自定义 `KeyCombination` 仍参与运行时分发，但静态冲突报告不穷尽其自定义匹配逻辑。

`getKeyMappings()` 返回不可修改的快照；需要刷新界面时使用 `getMappings()`。
注册、改键支持启动线程调用，运行时建议在 FX 线程操作；可观察列表的通知在 FX 已启动后切换到 FX 线程。
对未知动作调用改键或单项恢复默认会抛出 `IllegalArgumentException`。

在 FX 线程创建编辑器，并放入设置页面：

```java
KeyMappingsEditor editor = new KeyMappingsEditor(keyMappings);
settingsPane.getChildren().add(editor);
// 设置页永久释放时执行；临时切页或脱离 Scene 会自动停止录入。
editor.close();
```

编辑器显示说明、当前键、默认键、作用域和覆盖状态。选择动作，点击“录入快捷键”，
按下并释放组合键后点击“使用此快捷键”。冲突时展示涉及动作，必须勾选确认才可应用。
录入期间拦截所在 Scene 的按键；Escape 或“取消录入”取消，单独的修饰键不作为组合键。
录入按下的 Ctrl/Meta 等物理修饰键；应用可在注册默认值时使用跨平台 `SHORTCUT_DOWN`。
系统保留键和输入法拦截的组合键可能无法录入，Escape 保留用于取消录入。

修改立即生效，退出时通过现有 JSON 存储保存；不是点击后立即写磁盘。
旧文件中的动作映射作为用户覆盖继续读取。恢复默认后不持久化默认组合键，之后升级应用可采用新的默认值。
已被旧版本保存的默认值无法与用户主动修改区分，因此同样视为覆盖，可在编辑器中恢复默认。
