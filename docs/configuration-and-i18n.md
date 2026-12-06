# 配置与国际化

## app.json

文件位置固定为 `src/main/resources/app.json`（打包后是 classpath 根目录）：

| 字段                 | 类型   | 默认值       | 说明                                |
|----------------------|--------|--------------|-------------------------------------|
| `defaultLanguage`    | 字符串 | JVM 默认语言 | 启动时使用的 `Locale`，例如 `zh-CN` |
| `taskThreadPoolSize` | 整数   | `2`          | `Tasks` 固定线程池大小              |
| `settingsBaseDir`    | 路径   | `.`          | 设置文件的基础目录，支持 `~`        |
| `cancelTasksOnShutdown` | 布尔值 | `true` | 关闭任务服务时中断线程池并取消跟踪中的任务；`false` 时让已提交任务继续执行 |

`defaultLanguage` 传给 `Locale.forLanguageTag`，必须使用 BCP 47 标签，如 `zh-CN`、`en-US`。
不要填写 `zh_CN`；下划线格式用于资源文件名，不用于这个配置字段。

## 语言资源

在 `src/main/resources/languages/` 创建 `messages.properties`（英文）和区域文件，例如 `messages_zh_CN.properties`：

```properties
window.title=示例应用
window.ready=窗口已准备就绪
modal.info=提示
modal.ok=确定
```

在代码中使用 `I18n.get("window.title")`。

## 设置持久化

`@Settings` 类必须是单例 Bean。启动第二阶段会从 JSON 文件填充对象，应用停止时将对象写回同一路径：

```java

@Bean
@Settings("settings.json")
public class UserSettings {
    private boolean darkMode;
    private int pageSize = 20;
}
```

实际文件位于 `settingsBaseDir/settings.json`。首次运行且文件不存在时使用字段默认值。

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
