<p align="center">
  <img src="docs/icon.svg" width="64" height="64" alt="icon">
</p>

<h1 align="center">CwaFX</h1>

CwaFX 是一个面向 JavaFX 27.0.1.1 的轻量级应用框架，提供组件扫描与依赖注入、FXML 视图、窗口辅助类、国际化、设置持久化、任务管理和快捷键事件等基础能力。项目使用
Java 25。

## 特性

- 基于 `@Bean` 和 `@Autowired` 的组件管理与依赖注入
- `@Initialize`、`@PreDestroy`、`@OnEvent`、`@OnKeyPressed` 生命周期和事件回调
- `@FxmlView` 自动加载 FXML 并注册为 `Node` Bean
- 窗口级页面导航，支持页面参数、替换、返回栈和返回结果
- 显式命令注册、可搜索命令面板和统一进程内调用，支持参数校验与后台执行
- `WindowCreator`/`Window` 提供窗口、模态框、通知和默认样式支持
- 系统托盘支持启动配置、运行时图标与提示更新、点击回调和自定义菜单
- Windows 原生标题栏换肤，支持明暗、颜色与圆角偏好
- 动态表单支持命名字段、批量回填与重置、跨字段校验及异步提交
- `Tasks` 统一管理 JavaFX `Task`，提供可绑定的任务列表视图
- `@Settings` 从 JSON 文件加载并在退出时保存设置
- 基于 `ResourceBundle` 的国际化和可配置的默认语言
- 快捷键冲突检测、默认值恢复和可嵌入的可视化编辑器，按焦点及注册顺序分发单个动作

## 环境要求

- JDK 25 或更高版本
- JavaFX 27.0.1.1（`controls`、`fxml` 模块）

## 安装

发布坐标为 Maven Central：

```kotlin
repositories {
    mavenCentral()
}

dependencies {
    implementation("io.github.aa8043:cwafx:{版本}")
    annotationProcessor("io.github.aa8043:cwafx-annotation-processor:{版本}")
}
```

使用 Maven 时：

```xml

<dependency>
    <groupId>io.github.aa8043</groupId>
    <artifactId>cwafx</artifactId>
    <version>{版本}</version>
</dependency>
<dependency>
    <groupId>io.github.aa8043</groupId>
    <artifactId>cwafx-annotation-processor</artifactId>
    <version>{版本}</version>
    <scope>provided</scope>
</dependency>
```

## 最小示例

在 `src/main/resources/app.json` 放置启动配置（该文件是必需的）：

```json
{
    "defaultLanguage": "zh-CN",
    "taskThreadPoolSize": 2,
    "settingsBaseDir": "~/.my-javafx-app"
}
```

`defaultLanguage` 使用 BCP 47 语言标签（如 `zh-CN`、`en-US`）；语言资源文件仍使用下划线命名（如
`messages_zh_CN.properties`）。省略该字段时使用 JVM 默认语言。

省略 `settingsBaseDir` 时，设置保存到 `~/.cwafx/app-<入口类全名>`。从旧版本升级时，请在启动前迁移工作目录中的设置、`keyMappings.json` 和 `windowStatus.json`，或在 `app.json` 中显式指定原来的私有目录。详见[设置持久化](docs/configuration-and-i18n.md#设置持久化)。

准备一个位于业务包根部的启动类：

```java
package com.example.app;

import org.a8043.cwaFX.CwaFX;

public final class MyApp {
    public static void main(String[] args) {
        CwaFX.start(MyApp.class, args);
    }
}
```

框架会扫描 `MyApp` 所在包及其子包。一个可注入的组件示例：

```java
package com.example.app;

import org.a8043.cwaFX.annotations.bean.Autowired;
import org.a8043.cwaFX.annotations.bean.Bean;
import org.a8043.cwaFX.annotations.bean.Initialize;

@Bean
public class GreetingService {
    @Autowired(name = "windowCreator")
    private org.a8043.cwaFX.window.WindowCreator windowCreator;

    @Initialize
    private void initialize() {
        // 依赖注入完成后执行
    }
}
```

完整接入说明请参阅 [`docs/quick-start.md`](docs/quick-start.md)。

## 静态工具

`kit` 模块可独立使用，依赖坐标为 `io.github.aa8043:cwafx-kit:{版本}`。在 FXML 中导入 `LayoutUtil` 后，可用静态属性指定子节点的宽度和高度百分比。

```xml
<?import javafx.scene.control.Button?>
<?import javafx.scene.layout.StackPane?>
<?import org.a8043.cwaFX.kit.LayoutUtil?>

<StackPane xmlns:fx="http://javafx.com/fxml/1">
    <Button text="确定" LayoutUtil.percentSize="50%, 25%" />
</StackPane>
```

在 Java 中可以调用 `LayoutUtil.setPercentSize(button, "50%, 25%")`。两个百分比分别表示宽和高，范围为 `0%` 到 `100%`，支持小数。尺寸基于直接父容器 `Region` 的内容区，扣除内边距和边框。容器尺寸或边距变化、节点换到另一个父容器时，尺寸会自动更新。父容器需要由外层布局或程序分配尺寸。

可调整大小的 `Region` 会用百分比尺寸约束布局。`Rectangle`、`ImageView` 等节点通过缩放改变视觉尺寸，定位仍使用缩放前的布局边界。节点暂时没有 `Region` 父容器时，分别使用自动计算尺寸或倍率 `1`。再次调用可替换百分比设置。

## 文档

- [`docs/quick-start.md`](docs/quick-start.md)：从依赖、资源到第一个窗口
- [`docs/components-and-lifecycle.md`](docs/components-and-lifecycle.md)：Bean、注入、生命周期和事件注解
- [`docs/forms.md`](docs/forms.md)：动态表单、校验、提交事件和 FXML 声明
- [`docs/cwa-bind.md`](docs/cwa-bind.md)：CwaBind 链式绑定、集合归约和属性写回
- [`docs/commands.md`](docs/commands.md)：命令注册、搜索面板、菜单/快捷键接入和进程内自动化
- [`docs/window-title-bars.md`](docs/window-title-bars.md)：Windows 原生标题栏换肤与 JavaFX 自定义标题栏迁移
- [`docs/interface-and-tasks.md`](docs/interface-and-tasks.md)：窗口、FXML、模态框、通知和后台任务
- [`docs/configuration-and-i18n.md`](docs/configuration-and-i18n.md)：`app.json`、设置文件、语言资源和快捷键
- [`docs/package-structure.md`](docs/package-structure.md)：包职责、依赖边界与包路径迁移说明

## 构建和测试

普通构建无需 Maven Central 凭据或开发者元数据。PR 会运行 Windows JDK 25 构建检查。

```bash
./gradlew build
```

Windows 可执行：

```powershell
.\gradlew.bat build
```

核心库通过 SLF4J 记录日志，默认使用
Log4j2。宿主应用可自定义配置或更换后端。 [日志配置](docs/configuration-and-i18n.md#日志)

## 许可证

本项目采用 [GNU GPL v3.0](LICENSE) 许可证。
