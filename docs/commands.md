# 命令面板与进程内调用

`CommandRegistry` 将应用主动注册的操作暴露为统一命令。菜单、快捷键、命令面板和进程内自动化调用相同的
`execute` 接口，共用参数校验、可用性检查、确认规则和执行结果。框架启动时注册名为 `CommandRegistry` 的单例 Bean。

没有命令会被自动发现或安装，也不会自动占用快捷键。此接口不提供网络端口、跨进程协议或脚本执行环境。

## 注册命令

注册、注销、查询可用性、刷新和取消操作必须在 JavaFX 线程执行。初始化时可使用 `@Initialize` 配合
`@OnFXThread`，通过 `@Autowired(name = "CommandRegistry")` 注入注册表。

下面的方法演示三个操作；`operation` 是应用提供的耗时函数。完整可编译版本见
[`CommandExamples.java`](../core/src/test/java/org/a8043/cwaFX/examples/CommandExamples.java)。

```java
import org.a8043.cwaFX.commands.CommandDefinition;
import org.a8043.cwaFX.commands.CommandParameter;
import org.a8043.cwaFX.commands.CommandRegistry;
import org.a8043.cwaFX.window.WindowCreator;
import java.util.function.Supplier;

public static void register(CommandRegistry commands, WindowCreator windows, Supplier<String> operation) {
    commands.register(CommandDefinition.builder("app.open-page", "打开页面")
        .description("在当前窗口打开已注册页面")
        .keywords("导航", "page")
        .parameters(CommandParameter.required("page", "页面名称", CommandParameter.Type.STRING))
        .availableWhen(context -> context.window() != null)
        .handler((context, args) -> {
            context.window().navigate((String) args.get("page"), null);
            return null;
        }));

    commands.register(CommandDefinition.builder("app.reset-window", "重置窗口位置")
        .availableWhen(context -> context.window() != null)
        .handler((context, args) -> {
            windows.resetWindowPlacement(context.window().getName());
            return null;
        }));

    commands.register(CommandDefinition.builder("app.run-operation", "执行后台操作")
        .background()
        .requiresConfirmation()
        .handler((context, args) -> operation.get()));
}
```

ID 必须非空且唯一，重复注册立即抛出 `IllegalArgumentException`。名称、说明、关键词和参数标签是显示文本，应用可传入
`I18n.get(...)` 的结果。`unregister(id)` 阻止后续执行，不中断已经开始的操作；同一 ID 的执行锁持续到已有调用结束。

可用性判断在 FX 线程执行，应快速返回且不修改应用状态。未指定时默认可用。应用状态改变后调用 `commands.refresh()`，
打开的面板会重新检查；注册、注销和执行状态变化也会刷新。执行入口始终重新检查可用性，不依赖面板的显示状态。

## 参数和返回值

参数名必须唯一。`required` 创建必填项，`optional` 可设置默认值；枚举通过构造器指定选项：

```java
new CommandParameter("mode", "模式", CommandParameter.Type.ENUM,
    true, "fast", java.util.List.of("fast", "complete"));
```

| 类型 | 处理函数收到的类型 | 校验 |
|---|---|---|
| `STRING` | `String` | 必填字符串不能是空白 |
| `INTEGER` | `Long` | 必须是精确整数且位于 long 范围内 |
| `NUMBER` | `Double` | 必须是有限数值 |
| `BOOLEAN` | `Boolean` | 不将字符串自动转换为布尔值 |
| `ENUM` | `String` | 必须精确匹配声明的选项 |

程序调用传入相应类型；面板负责解析文本。缺省参数使用声明的默认值，显式传入 `null` 不使用默认值：必填项报错，
可选项保留 `null`。未知参数会报错。处理函数收到包含全部声明参数的不可修改 Map。
输入 Map 在调用入口复制，并在 FX 线程开始执行时将数值规范化；调用方不应传入可变的自定义 `Number`。

```java
import org.a8043.cwaFX.commands.CommandContext;
import org.a8043.cwaFX.CwaPlatform;
import org.a8043.cwaFX.i18n.I18n;
import java.util.Map;

commands.execute("app.open-page", Map.of("page", "homePage"), new CommandContext(window))
    .thenAccept(result -> CwaPlatform.runOnFxThread(() -> {
        if (!result.succeeded()) {
            window.showTipModal(I18n.get(result.messageKey()));
        }
    }));
```

`execute(id, args)` 可以从任何线程调用，返回 `CompletionStage<CommandResult>`。没有显式上下文时使用
`CommandContext.EMPTY`，不会推测当前窗口。已释放的目标窗口会使调用不可用。

| `CommandResult.Code` | 含义 |
|---|---|
| `SUCCESS` | `value()` 为处理函数返回值，可以为 null |
| `NOT_FOUND` | 命令未注册或执行前已注销 |
| `INVALID_ARGUMENTS` | 输入无效；`parameterErrors()` 按参数名给出文案 key |
| `UNAVAILABLE` | 可用性判断为 false，或目标窗口已释放 |
| `BUSY` | 同一命令 ID 已有未完成调用，包括来自其他窗口的调用 |
| `CONFIRMATION_REQUIRED` | 需要调用方先确认 |
| `CANCELLED` | 后台任务已取消 |
| `FAILED` | 可用性判断或执行失败；完整异常记录在日志中 |
| `CLOSED` | 注册表关闭或无法调度到 FX 线程 |

操作错误通过上述结果返回。`messageKey()` 对应框架中英文提示，不包含异常消息或堆栈。
返回值保留在内存中，没有隐式序列化、保存历史或持久化工作流。

## 线程、确认和生命周期

默认处理函数在 FX 线程同步执行，只适用于短时间的界面操作。`.background()` 为每次调用创建新的 JavaFX `Task`，
使用现有 `Tasks` 线程池并出现在活动任务列表中；处理函数在后台同步完成后，其返回值才作为命令结果。
不要从后台操作 JavaFX 控件，也不要让处理函数返回一个尚未完成的 Future 来代表完成。

不要在 FX 线程上调用 `join()` 或 `get()` 等待命令。完成回调的线程不作保证；更新界面时使用 `CwaPlatform.runOnFxThread`。

声明 `.requiresConfirmation()` 后，普通调用返回 `CONFIRMATION_REQUIRED`，不会执行处理函数。
面板显示“确认并执行”，确认期间锁定原参数；应用自己的入口应先获得确认，再传入
`new CommandContext(window).withConfirmation()`。确认选项表示调用方已经得到许可，不是身份认证机制。

`commands.cancel(id)` 在 FX 线程请求取消对应的后台任务，返回是否接受取消。取消是协作式的，不撤销已经发生的副作用；
任务必须响应中断。关闭面板不取消操作。应用关闭时注册表结束未完成的调用并拒绝新调用，实际任务的关闭策略沿用
`cancelTasksOnShutdown`；配置为 false 时后台工作可能继续到结束。

## 打开面板与连接菜单、快捷键

在 FX 线程调用 `window.showCommandPalette()`。它返回 `ModalController<CommandPalette>`，同一窗口重复打开会聚焦已有面板。
支持按名称、ID、说明及关键词搜索，上下键选择，Enter 执行，Escape 返回列表或关闭。不可用命令仍可发现。
失败后保留参数；成功后关闭。浅色和深色样式已包含在框架样式表中。

```java
menuItem.setOnAction(event -> window.showCommandPalette());
```

快捷键沿用现有注册机制，以下代码位于具有 `keyMappings` 和 `window` 字段的应用 Bean 中：

```java
keyMappings.add(new org.a8043.cwaFX.keymapping.KeyMapping(
    "app.command-palette",
    new javafx.scene.input.KeyCodeCombination(javafx.scene.input.KeyCode.P,
        javafx.scene.input.KeyCombination.SHORTCUT_DOWN,
        javafx.scene.input.KeyCombination.SHIFT_DOWN),
    null));

@org.a8043.cwaFX.annotations.bean.OnKeyPressed("app.command-palette")
@org.a8043.cwaFX.annotations.bean.OnFXThread
private void showCommands() {
    window.showCommandPalette();
}
```

快捷键和菜单也可直接执行业务命令，例如 `commands.execute("app.reset-window", Map.of(), new CommandContext(window))`。
处理其结果即可复用面板相同的检查。使用已有的快捷键冲突策略，不另外注册默认快捷键。

需要嵌入设置页等自定义容器时，构造 `new CommandPalette(commands, new CommandContext(window))`，
通过 `setOnCloseRequest` 接收成功或关闭请求。宿主负责在移除面板时调用 `close()`，卸载注册表监听器；
使用 `Window.showCommandPalette()` 时由窗口自动管理。
