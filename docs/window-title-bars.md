# 窗口标题栏

## JavaFX 自定义标题栏

原先使用 `WindowOptions.customTitleBar(...)` 的应用可以通过 JavaFX 的
`StageStyle.EXTENDED` 和 `javafx.scene.layout.HeaderBar` 配置标题栏。
在首次显示前设置 Stage 样式，并将框架的内容容器放在布局的中央。

```java
Window window = windows.create("main", "window.title", 960, 640);
Stage stage = window.getStage();
if (Platform.isSupported(ConditionalFeature.EXTENDED_WINDOW)) {
    stage.initStyle(StageStyle.EXTENDED);
    Label title = new Label();
    title.textProperty().bind(stage.titleProperty());
    HeaderBar header = new HeaderBar(title, null, null);

    BorderPane root = new BorderPane();
    stage.getScene().setRoot(root);
    root.setCenter(window.getPane());
    root.setTop(header);
}
window.show();
```

## Windows 原生标题栏换肤

在 JavaFX 线程调用 `WindowCreator.create(..., WindowOptions.nativeTitleBar(appearance))`，
可为系统绘制的标题栏配置 Windows DWM 外观。四参数调用使用平台默认样式。

```java
TitleBarAppearance appearance = new TitleBarAppearance(
    TitleBarAppearance.Theme.DARK,
    Color.web("#20242b"),
    Color.WHITE,
    null,
    TitleBarAppearance.Corners.ROUND
);
Window window = windows.create("main", "window.title", 960, 640,
    WindowOptions.nativeTitleBar(appearance));
window.show();
```

`TitleBarAppearance.DEFAULT` 使用系统外观。`Theme.SYSTEM` 随 Windows 应用明暗偏好变化，
`Corners.SYSTEM` 使用系统圆角偏好。颜色须为不透明的 JavaFX `Color`，传入 `null` 使用默认颜色。
通过 `window.setTitleBarAppearance(appearance)` 可在 JavaFX 线程更新外观。

`NATIVE` 模式支持 Windows 10/11。明暗、背景色、文字色、边框色和圆角偏好要求 Windows 11 build 22000 或更高版本。
可通过 `windows.getTitleBarCapabilities()` 查询模式和外观属性支持情况，显式请求不受支持的属性会抛出
`UnsupportedOperationException`。

通过 `window.show()` 显示 `NATIVE` 窗口，使框架在每次显示时安装外观设置。
JavaFX 在 module path 上且 CwaFX 在 classpath 上时，需要以下 JVM 参数：

```text
--add-exports=javafx.graphics/com.sun.javafx.stage=ALL-UNNAMED
--add-exports=javafx.graphics/com.sun.javafx.tk=ALL-UNNAMED
```

CwaFX 作为命名模块运行时，将 `ALL-UNNAMED` 改为 CwaFX 的模块名。
