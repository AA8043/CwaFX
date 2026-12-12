# 窗口标题栏

在 JavaFX 线程通过 `WindowCreator.create(..., WindowOptions)` 为单个窗口选择标题栏模式。
原有四参数调用继续使用系统默认标题栏，无需原生接入或额外启动参数。

| 模式     | 绘制与交互                                                                            | 平台              |
|----------|---------------------------------------------------------------------------------------|-------------------|
| `SYSTEM` | 系统默认标题栏                                                                        | JavaFX 支持的平台 |
| `NATIVE` | 系统绘制，通过 DWM 配置原生外观                                                       | Windows 10/11     |
| `CUSTOM` | JavaFX 绘制自定义内容，Windows 绘制并处理三个窗口按钮，保留拖动、缩放、吸附和系统菜单 | Windows 10/11     |

增强模式必须通过 `window.show()` 显示；不要直接调用 `window.getStage().show()` 或 `showAndWait()`，
它们绕过原生初始化与失败清理。可以继续使用 Stage 的标题、图标、尺寸、最小化、最大化、全屏、`hide()`、`close()`
和关闭事件 API。不要替换框架的 Scene/root、修改 StageStyle、手动设置系统窗口过程，或把同一个标题栏 Node 分配给多个窗口。

## JavaFX 接入

实现针对 JavaFX 21，将内部接口集中在一个桥接类，用于准确关联 Stage 与原生窗口及提前准备窗口句柄。
JavaFX 在 classpath 上运行时不需要额外导出；JavaFX 在 module path 上、CwaFX 在 classpath 上时，添加 JVM 参数：

```text
--add-exports=javafx.graphics/com.sun.javafx.stage=ALL-UNNAMED
--add-exports=javafx.graphics/com.sun.javafx.tk=ALL-UNNAMED
```

`CUSTOM` 还需要以下参数，以便为该窗口选择兼容 DWM 扩展框架的上传合成路径：

```text
--add-opens=javafx.graphics/com.sun.javafx.tk.quantum=ALL-UNNAMED
```

该路径保留 JavaFX 的硬件离屏渲染，通过像素上传呈现，避免 Direct3D 交换链让原生框架遮住自定义组件。
这会增加该窗口每帧的像素传输成本；`SYSTEM` / `NATIVE` 沿用默认呈现路径。
CwaFX 也作为命名模块运行时，将 `ALL-UNNAMED` 替换成 CwaFX 的实际模块名称，而不是业务模块名称。
可通过 `jar --describe-module --file cwafx-<版本>.jar` 确认自动模块名。
JavaFX 升级时应重新执行原生窗口验收，不能假定内部接口始终兼容。

## 原生外观

```java
TitleBarAppearance appearance = new TitleBarAppearance(
    TitleBarAppearance.Theme.DARK,
    Color.web("#20242b"),  // 标题栏背景
    Color.WHITE,           // 标题文字
    null,                  // 系统默认边框色
    TitleBarAppearance.Corners.ROUND
);
Window window = windows.create("main", "window.title", 960, 640,
    WindowOptions.nativeTitleBar(appearance));
window.

show();
```

`TitleBarAppearance.DEFAULT` 遵循系统外观。颜色为不透明 JavaFX `Color`，`null` 恢复系统默认颜色；
`NATIVE` 的 `Theme.SYSTEM` 跟随 Windows 应用明暗偏好并响应系统主题变化。
`CUSTOM` 默认根据 `.window-title-frame` 的 CSS 背景选择按钮明暗外观；`Corners.SYSTEM` 恢复系统圆角偏好。
原生圆角是对系统的偏好请求，最大化等状态下是否显示圆角由 Windows 决定。

本实现仅使用公开的 DWM 外观属性：明暗、背景色、文字色、边框色和圆角偏好要求 Windows 11 build 22000 或更高。
Windows 10 支持基本窗口模式，但不声明这些外观属性可用，不使用未公开的旧版深色模式属性编号。
Windows 11 Snap 布局还受系统设置、窗口大小限制等条件影响。

```java
TitleBarCapabilities capabilities = windows.getTitleBarCapabilities();
boolean canCustomize = capabilities.supports(TitleBarMode.CUSTOM);
boolean canColorCaption = capabilities.supports(TitleBarCapabilities.Feature.CAPTION_COLOR);
```

能力查询不创建窗口、不访问 JavaFX 内部接口；它反映操作系统支持范围。模块权限或原生函数调用仍可能失败。
显式选择不支持的模式或外观属性会抛出 `UnsupportedOperationException`，不会自动回退。
原生调用失败抛出带上下文的 `IllegalStateException`；缺少 JavaFX 导出时，异常会说明启动参数。

## 默认自定义标题栏

```java
Window window = windows.create("main", "window.title", 960, 640,
    WindowOptions.customTitleBar());
WindowTitleBar titleBar = (WindowTitleBar) window.getTitleBarContent();
TextField search = new TextField();
search.

setPromptText("搜索");
titleBar.

getContent().

getChildren().

add(search);
window.

show();
```

默认组件绑定 Stage 的标题、图标及激活状态，内容区可放置搜索框、菜单等 JavaFX 节点。
最小化、最大化/还原和关闭按钮由 Windows 绘制及处理，包括悬停、按下、系统提示和 Windows 11 Snap 布局。
浅色/深色资源包含 `.window-title-frame`（整个标题栏背景）、`.window-title-bar`、`.window-title-content` 和 `.window-title`
样式。

通过 CSS 调整自定义内容的高度和颜色；`CUSTOM` 的背景色及文字色由 CSS 设置，不能使用原生 caption/text 颜色配置。
原生明暗、边框色和圆角仍可通过 `WindowOptions.customTitleBar().withAppearance(...)` 配置。
框架按系统实际按钮区域预留右侧空间并裁剪内容，标题栏最低高度覆盖原生按钮。
原生按钮尺寸和位置遵循 Windows，不能通过 JavaFX CSS 调整；不可缩放窗口的最大化按钮遵循系统禁用行为。
Windows 没有公开接口独立设置三个原生按钮的图标、背景或悬停/按下颜色，因此不提供任意按钮颜色 API。
Windows 11 下，`CUSTOM` 默认会按按钮所在的 `.window-title-frame` 背景亮度选择明暗外观：
浅色背景请求深色按钮图标，深色背景请求浅色图标，切换 CSS 后自动同步。
框架使用透明的 `Scene.fill` 为原生按钮留出绘制区域。设置窗口背景时请使用 `.window-frame` 或 `.window-title-frame` 的 CSS。
Windows 11 使用可解析的 CSS 纯色作为按钮区域的底色，并为按钮请求对比色。
图标的激活、非激活、禁用和悬停效果仍由 Windows 绘制；不修改系统的失焦淡化行为。透明纯色背景会与父背景合成；
图片、渐变等无法可靠判断的背景继续跟随 Windows。Windows 10 不声明原生明暗能力，保持系统行为。
需要手动覆盖时，可通过已有 `Theme.LIGHT` / `Theme.DARK` 选择系统按钮的明暗外观：

```java
WindowOptions options = WindowOptions.customTitleBar().withAppearance(
    new TitleBarAppearance(TitleBarAppearance.Theme.DARK, null, null, null,
        TitleBarAppearance.Corners.SYSTEM));
```

显式指定 `LIGHT` / `DARK` 会覆盖自动选择；设回 `SYSTEM` 恢复自动选择。
这仅选择 Windows 原生明暗外观，按钮的具体颜色由系统决定；JavaFX 内容的明暗需另外设置 CSS。
`captionColor` / `textColor` 是系统标题栏背景和标题文字颜色，并非独立按钮颜色。
窗口全屏时整个标题栏隐藏且不占布局空间，退出全屏后恢复。

## 整体替换与区域角色

```java
HBox bar = new HBox(8);
Label title = new Label("自定义窗口");
TextField search = new TextField();
bar.

getChildren().

addAll(title, search);
bar.

getStyleClass().

add("window-title-bar");
TitleBarRole.

set(bar, TitleBarRole.CAPTION);
TitleBarRole.

set(title, TitleBarRole.CAPTION);

Window window = windows.create("main", "window.title", 960, 640,
    WindowOptions.customTitleBar(bar));
window.

show();
```

| 角色                              | 鼠标行为                                                        |
|-----------------------------------|-----------------------------------------------------------------|
| `CLIENT`                          | 普通 JavaFX 输入                                                |
| `CAPTION`                         | 系统拖动、双击最大化/还原、右键系统菜单                         |
| `SYSTEM_MENU`                     | 系统图标区域，点击打开系统菜单                                  |
| `MINIMIZE` / `MAXIMIZE` / `CLOSE` | 保留的旧枚举值；JavaFX 节点按 `CLIENT` 处理，窗口按钮由系统提供 |

任意 Node 可通过 `TitleBarRole.set(node, role)` 标记，传 `null` 清除标记。
自定义标题栏的空白、布局容器和 Label 默认继承 `CAPTION`，支持系统拖动及双击最大化/还原，无需手动标记。
搜索框、按钮、菜单等交互控件默认作为 `CLIENT`，它们的子节点继承客户端角色，不会意外变成拖动区域。
需要保留普通鼠标输入的容器或 Label 可显式标记 `CLIENT`；显式区域角色优先于默认行为。
命中区域按布局后的矩形边界计算，考虑可见性、禁用状态、鼠标透明、矩形裁剪及 viewOrder；不提供任意形状的逐像素命中。
原生边缘缩放优先于标题栏区域，禁止缩放或全屏时停用边缘命中；禁止缩放时由系统禁用原生最大化按钮。

原生按钮操作由系统处理，不触发 JavaFX 按钮动作；系统关闭请求仍经过 Stage 的关闭事件并可被拦截。
原来的 `.window-caption-button`、`.window-minimize`、`.window-maximize`、`.window-close` 节点和按钮专用 CSS 已移除，
也不再向 JavaFX 节点发布 `:native-hover` / `:native-pressed` 状态。自定义内容中的普通 Button 继续使用 `onAction`。
自定义组件的外部绑定、监听器和事件处理由调用方管理；框架只负责释放内置组件及自身安装的监听器。
完整且经过编译检查的三种示例见 `core/src/test/java/org/a8043/cwaFX/examples/TitleBarExamples.java`。

## 更新与生命周期

模式在创建时固定；以下更新均在 FX 线程执行：

```java
window.setTitleBarAppearance(TitleBarAppearance.DEFAULT); // 支持 NATIVE / CUSTOM
window.

setTitleBarContent(otherNode);                     // 仅 CUSTOM
window.

setTitleBarContent(null);                          // 创建新的默认组件
```

内容节点必须未加入其他父节点或 Scene。原生外观更新失败时恢复上一次配置；回滚失败会隐藏窗口，避免继续显示部分生效的框架。
`window.show()` 在显示前准备原生窗口并安装绑定，失败时清理本次绑定、隐藏窗口并向调用方抛错。
失败后可以修正配置并重新显示。窗口隐藏时卸载绑定，再次显示时重新获取句柄。
运行中的原生回调故障会被隔离、记录并在 FX 线程停止窗口显示；不会让 Java 异常穿过 Windows 回调栈。

`getPane()` 仍是页面和弹层的内容容器，导航不会替换标题栏。模态框及通知继续位于内容区域。
关闭请求默认隐藏窗口，可通过 `stage.setOnCloseRequest(event -> event.consume())` 拦截；永久释放仍调用 `window.dispose()`。
释放会清理原生绑定、标题栏监听和默认组件的绑定。窗口位置仍保存普通状态下的外部尺寸，最大化偏好单独保存。

## 验证

自动化测试覆盖版本能力、严格校验、区域命中、DPI 坐标映射、内容替换、关闭拦截、失败重试、多次显示和释放。
通用集成测试使用真实 JavaFX peer 与模拟后端；Windows 条件测试使用实际 Win32/DWM 后端。
Linux 运行桌面回归测试需要虚拟显示器及窗口管理器，单独 Xvfb 无法可靠验证最大化行为。

Windows 发布前手工验收：

- Windows 10 和 Windows 11 分别验证 `NATIVE` / `CUSTOM`，以及不支持属性的报错。
- 拖动、八方向缩放、双击最大化、最大化后拖动还原、四边吸附、Win+方向键、右键和 Alt+Space 系统菜单。
- Windows 11 最大化按钮悬停 Snap 布局、Win+Z、选择布局后的还原。
- 100% / 150% / 200% DPI、混合 DPI 跨屏拖动、主屏切换、负坐标显示器、任务栏换边及自动隐藏。
- 最大化/还原和重启的位置记忆、最小/最大尺寸约束、不可缩放窗口、进入/退出全屏。
- 搜索输入、菜单、Alt+F4 及系统菜单键盘操作、关闭拦截、多窗口隔离、重复隐藏/显示，以及最终 dispose。
