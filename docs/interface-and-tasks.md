# 界面与任务

## FXML 视图

`@FxmlView` 会在对应类 Bean 创建时加载 FXML，并将根节点注册为 `Node` Bean。未指定 `fxml` 时，默认查找与类同包、同名的
`.fxml` 文件。

```java

@Bean
@FxmlView(value = "mainView", fxml = "/views/Main.fxml")
public class MainController {
    @FXML
    private Label status;
}
```

框架会把该 Bean 作为 controller。FXML 中的资源由 `I18n` 当前语言包提供。

## MaterialButton 按钮

`MaterialButton` 基于 JavaFX `Labeled`，提供与 Button 对应的文字、图标、字体、对齐、Tooltip、
`onAction`、`fire()`、`arm()`、`disarm()`、默认按钮和取消按钮接口。支持鼠标、键盘、助记键、无障碍激活及 FXML。
组件使用 `button` 和 `material-button` 样式类，默认主题中的按钮和业务样式可直接应用。

按钮默认使用 Filled（蓝色实底）。通过 `variant` 可切换为 Filled tonal（浅调实底）、Elevated（带阴影）、
Outlined（描边）或 Text（文字）。五种样式默认使用 20px 圆角。`variantProperty()` 支持绑定，
`null` 按 Filled 处理。CSS 可通过 `.material-button:filled`、`:filled-tonal`、`:elevated`、`:outlined`
和 `:text` 自定义对应样式。

```java
MaterialButton save = new MaterialButton("保存");
save.setVariant(MaterialButton.Variant.FILLED_TONAL);
save.setDefaultButton(true);
save.setOnAction(event ->saveDocument());
save.loadingProperty().bind(saving);
save.setRippleColor(Color.WHITE);
save.setRippleDuration(Duration.millis(300));
save.setRippleEnabled(true);
```

`loading` 默认为 `false`。加载期间居中显示 `MaterialSpinner`，隐藏文字和图标，并按正常内容计算尺寸。
加载期间设置或绑定的新文字、图标会在加载结束后显示。鼠标、键盘、助记键、无障碍激活及 `fire()`
均受加载状态控制，避免重复触发。调用方通过 `disableProperty()` 管理禁用状态，加载样式使用 `:loading`。
Form 异步提交期间使用该加载状态，取消按钮仍可请求取消任务。

水波纹默认开启，颜色跟随按钮文字，时长为 300ms。可通过属性绑定或 CSS 配置。
时长为零、负数、无限或未知值时跳过水波纹，`null` 时长也跳过动画。

```css
.material-button {
    -fx-ripple-enabled: true;
    -fx-ripple-color: white;
    -fx-ripple-duration: 300ms;
}
```

```xml
<?import org.a8043.cwaFX.components.MaterialButton?>
<MaterialButton text="保存" variant="OUTLINED" defaultButton="true" loading="false" onAction="#save"/>
```

框架中的按钮均使用 `MaterialButton`。`Form.getSubmitButton()` 和 `getCancelButton()` 返回该类型，
接收这些返回值的变量和 FXML 控制器字段应使用 `MaterialButton` 或适用的父类型。

## MaterialComboBox 组合框

`MaterialComboBox<T>` 继承 JavaFX `ComboBox<T>`，默认通过下拉列表选择。设置 `editable=true` 后，
也可以直接输入并在回车或失焦时提交。列表外的输入可成为当前 `value`，选项仍由 `items` 管理。
非字符串类型通过 `converter` 在输入文字和选项类型之间转换。

```java
MaterialComboBox<String> city = new MaterialComboBox<>(
    FXCollections.observableArrayList("北京", "上海"));
city.setPromptText("选择或输入城市");
city.setEditable(true);
```

```xml
<?import org.a8043.cwaFX.components.MaterialComboBox?>
<MaterialComboBox promptText="选择城市" editable="false"/>
```

控件自带描边样式，并支持 CwaFX 浅色和深色主题。可通过 `.material-combo-box` 定制输入区，
通过 `.material-combo-box-popup` 定制菜单。两种模式展开时，列表中的选中行都与组合框对齐，
靠近屏幕边缘时会尽量保持对齐。无选中项时使用普通下拉位置。菜单按高度伸展和收缩，
条目文字保持原尺寸，箭头同步旋转。

## MaterialListView 列表

`MaterialListView<T>` 继承 JavaFX `ListView<T>`，可通过 `items` 管理数据并使用自定义单元格。
可见的新增项从左向右错开滑入。竖向滚轮默认平滑滚动，可通过 `smoothScrollEnabled` 切换。
滑至底部时，列表内容会短暂回弹。

```java
MaterialListView<String> names = new MaterialListView<>();
names.getItems().addAll("北京", "上海");
names.setSmoothScrollEnabled(false);
```

```xml
<?import org.a8043.cwaFX.components.MaterialListView?>
<MaterialListView fx:id="names" xmlns:fx="http://javafx.com/fxml/1" smoothScrollEnabled="true"/>
```

设置 `loadMoreHandler` 后，空列表首次显示时开始加载，已有数据的列表在用户滚到底部时加载。
加载时在列表底部显示圆形进度指示器，结果自动追加到可修改的 `items`。如果追加后仍可容纳全部项，
列表继续请求数据，直到内容可滚动或回调返回空集合。替换加载回调或 `items` 会重新开始判断数据是否耗尽。

```java
names.setLoadMoreHandler(view -> source.fetchAsync(view.getEstimatedViewportItemCount()));
names.setOnLoadFailed(error -> showError(error));
```

加载回调在 JavaFX 应用线程调用，应尽快返回 `CompletionStage`。失败时可再次向下滚动以重试。
`loadingProperty()` 和 `estimatedViewportItemCountProperty()` 可绑定到应用界面。
容量由视口尺寸与固定项尺寸或可见项的平均尺寸估算。未布局时为 `0`。两种项尺寸均不可用时按每项 `48px` 估算。

## MaterialProgressBar 进度条

`MaterialProgressBar` 继承 JavaFX `ProgressBar`，保留 `progressProperty()`、`isIndeterminate()`、
`INDETERMINATE_PROGRESS`、Tooltip、尺寸设置、CSS、FXML 和无障碍接口。无参构造默认显示不确定进度；
传入初始进度时直接显示该值。默认轨道高 4px、圆角 2px，首选宽度 200px，可随布局横向伸展，支持 RTL。
组件自带默认样式，无需加载框架主题；框架明暗主题提供对应轨道配色。

```java
MaterialProgressBar progress = new MaterialProgressBar(0);
progress.setMaxWidth(Double.MAX_VALUE);
progress.progressProperty().bind(downloadTask.progressProperty());
progress.setAnimationDuration(Duration.millis(200));
progress.setTooltip(new Tooltip("下载进度"));
```

`getProgress()` 返回最新目标值，显示宽度通过 Material 3 easing tokens 平滑插值，不会改写绑定源。
高频更新在每帧合并读取，最多每 50ms 从当前显示位置重定向一次；始终只维护一段插值，避免动画队列积压。
默认插值时长为 200ms，因此更新停止后约 250ms 加一帧内到达最终值。进度回退同样平滑处理。
`animationDurationProperty()` 支持绑定；零时长立即同步确定进度，`null`、负值、未知或无限时长使用默认值。

负进度进入不确定模式，两段指示条以 1800ms 周期错相追逐：从左侧进入并拉伸，在右侧收缩离开，
完全离开裁剪区域后循环。两种模式之间进行 150ms 淡入淡出，不确定转确定时从零平滑增长到最新目标。
大于 1 的进度绘制为满格，NaN 绘制为零，原始属性值保持原生语义。

`animatedProperty()` 默认为 `true`。设为 `false` 时立即显示目标进度，不确定模式显示静态指示条。
隐藏组件、隐藏祖先、移出场景或关闭窗口会停止计时；隐藏期间确定进度同步最新目标，不确定模式保留相位，
重新显示时恢复。已完成的确定进度不占用动画计时器。

```css
.material-progress-bar {
    -fx-progress-animated: true;
    -fx-progress-animation-duration: 200ms;
    -fx-accent: #4a90d9;
}
.material-progress-bar .track {
    -fx-background-color: #e0e3e7;
}
.material-progress-bar .bar {
    -fx-background-color: #4a90d9;
}
```

保留原生 `progress-bar` 样式类，同时提供 `material-progress-bar`。内部 `.track` 为轨道，所有指示条
共享 `.bar`，可用 `.determinate-bar`、`.primary-bar` 和 `.secondary-bar` 分别定制。

```xml
<?import org.a8043.cwaFX.components.MaterialProgressBar?>
<MaterialProgressBar progress="0.35" animated="true" prefWidth="240"/>
```

`TasksView` 已使用此组件展示任务进度，继续直接绑定 Task 的进度属性。

## BusyPane 忙碌容器

`BusyPane` 包装一个 `content` 节点，默认不忙碌。设置 `busy=true` 后，内容上方立即显示不透明度为 60%
的白色遮罩，顶部显示横向铺满、默认高 4px 的不确定 `MaterialProgressBar`。切换状态不改变内容位置或容器首选尺寸，
不忙碌、隐藏或移出场景时进度动画停止。无需加载框架主题即可使用。

```java
BusyPane pane = new BusyPane(content);
pane.setBusy(true);
pane.setBusy(false);

// 随后台任务的运行状态显示忙碌效果。
pane.busyProperty().bind(task.runningProperty());
```

忙碌时阻止内容的鼠标、键盘、滚动及触摸操作，内容不能获得焦点；容器外的控件仍可操作。
内部父容器负责禁用内容，不会修改内容自身的 `disable` 属性或绑定；退出忙碌后仍保留原有禁用状态。
`contentProperty()` 支持绑定、替换内容及设置为 `null`，可伸缩内容在自身尺寸约束内填充可用区域，其他内容居中。
构造组件、设置属性及操作内容均应在 JavaFX 应用线程进行。

FXML 可直接嵌套一个内容节点：

```xml
<?import org.a8043.cwaFX.components.BusyPane?>
<?import javafx.scene.layout.VBox?>
<?import javafx.scene.control.Label?>
<BusyPane xmlns:fx="http://javafx.com/fxml/1" fx:id="busyPane" busy="false">
    <VBox><Label text="内容"/></VBox>
</BusyPane>
```

样式入口为 `.busy-pane`、`.busy-pane:busy`、`.busy-pane-overlay` 和 `.busy-pane-progress-bar`。
例如调整遮罩颜色：

```css
.busy-pane > .busy-pane-overlay {
    -fx-background-color: rgba(255, 255, 255, 0.6);
}
```

## Wizard 向导

`Wizard` 由应用通过 `nextPageProvider` 提供下一页，返回时复用原有页面节点。应用可以将
`finishModeProperty()` 绑定到末页判断，让同一个按钮在末页显示「完成」，返回上一页后恢复「下一步」。

```java
Wizard wizard = new Wizard(detailsPage);
wizard.setNextPageProvider(page -> CompletableFuture.completedFuture(confirmationPage));
wizard.finishModeProperty().bind(Bindings.createBooleanBinding(
    () -> wizard.getCurrentPage() == confirmationPage, wizard.currentPageProperty()));

wizard.setFinishAction(page -> {
    var data = readFormData();
    return CompletableFuture.runAsync(() -> save(data), saveExecutor);
});
wizard.setOnFinished(stage::close);
```

创建 Wizard 时，按钮文案通过 `I18n` 读取 `wizard.previous`、`wizard.next` 和 `wizard.finish`。框架内置英文和简体中文，
应用可在 `languages/messages*.properties` 中覆盖这些键，或直接设置、绑定 `previousTextProperty()`、`nextTextProperty()`
和 `finishTextProperty()`。CwaFX 启动时读取 `app.json` 中的 `defaultLanguage`。独立使用 Wizard 时默认采用 JVM 语言。

`setFinishAction` 注册的回调在 JavaFX 应用线程读取当前页，并返回 `CompletionStage<Void>`。示例在回调中读取表单，
再把保存交给应用的执行器。提交期间向导显示忙碌遮罩并禁用两个导航按钮。成功时保留当前页和历史，等忙碌状态解除后
在 JavaFX 应用线程调用 `onFinished`。应用可在这里关闭窗口或切换视图。

提交失败时可通过 `lastErrorProperty()` 展示错误，用户可以重试。`nextAllowedProperty()` 可绑定到表单校验结果，
同时控制「下一步」和「完成」。对应模式的回调未配置时，按钮处于禁用状态。

## MaterialSwitch 开关

`MaterialSwitch` 与 `MaterialSpinner` 一样直接继承 `Region`，无需额外样式表即可使用。
开关本体默认尺寸为 52 × 32，可用 `new MaterialSwitch(40)` 指定高度并保持宽高比例，或通过布局尺寸缩放。
`defaultStyles/light.css` 和 `defaultStyles/dark.css` 已包含浅色、深色配色，以及文字、焦点和禁用样式。

```java
MaterialSwitch toggle = new MaterialSwitch("启用通知");
toggle.setText("自动保存"); // 显示在开关旁的说明文字，支持 textProperty() 绑定
toggle.setTooltip(new Tooltip("启用后自动保存修改")); // 鼠标悬停提示
toggle.setSelected(true);
toggle.selectedProperty().addListener((observable, oldValue, selected) -> {
    // 响应选中状态变化，也可以使用 bindBidirectional 与业务属性同步
});
toggle.setOnAction(event -> {
    // 响应用户操作或 fire()；setSelected() 不触发 ActionEvent
});
```

支持鼠标左键、空格键、回车键和辅助技术激活；禁用时不响应操作。
`selectedProperty()` 单向绑定时通过绑定源控制状态，双向绑定时可直接操作开关。
切换动画默认开启，可用 `setAnimated(false)` 关闭；隐藏、移出场景或禁用时立即收束到当前状态。

颜色可以通过对应的 `Paint` 属性或 CSS 配置：

```css
.material-switch {
    -fx-switch-color: #0071ff;                  /* 选中轨道 */
    -fx-switch-track-color: #e0e3e7;            /* 未选中轨道 */
    -fx-switch-thumb-color: white;             /* 选中滑块 */
    -fx-switch-unselected-thumb-color: #74777f; /* 未选中滑块与边框 */
}
```

说明文字会计入首选尺寸，点击文字同样可以切换状态；空文字不占用额外宽度。
`tooltipProperty()` 支持绑定，替换或清空 Tooltip 会自动卸载旧提示。

FXML 中可直接声明文字与悬停提示：

```xml
<?import org.a8043.cwaFX.components.MaterialSwitch?>
<?import javafx.scene.control.Tooltip?>
<MaterialSwitch text="自动保存" selected="true" animated="false">
    <tooltip>
        <Tooltip text="启用后自动保存修改"/>
    </tooltip>
</MaterialSwitch>
```

## 窗口、模态框和通知

```java
Window window = windowCreator.create("main", "window.title", 960, 640);
window.navigate("mainView", null);
window.show();

ModalController<Node> modal = window.showModal("详情", detailNode);
modal.setOnClose(() ->refresh());

NotificationController notice = window.showNotification("success", "操作完成", "数据已保存");
```

`showModal` 返回的 controller 可调用 `close()`；通知默认显示 3000 毫秒，可通过 `WindowCreator.setNotificationTime`
修改，设为小于等于 0 时不自动关闭。通知位置默认是右下角，可设置为 `NotificationLocation` 枚举值。

窗口、模态框和通知的操作应在 JavaFX 线程执行。`window.getStage().hide()` 或 `close()` 仅隐藏窗口，保留页面和
Bean 注册，之后可再次 `window.show()`。不再使用窗口时，在 JavaFX 线程调用 `window.dispose()` 永久释放；应用退出
时框架也会统一调用它。释放会停止动画和通知计时器、卸载监听器、清理导航与内容，并移除窗口及 Bean 注册，保留已记录的
窗口尺寸以供下次创建恢复。已注入其他对象的窗口引用不会自动清空，调用方应停止持有不再使用的窗口。

`dispose()` 可重复调用；释放后的窗口不能再次显示、导航或新增弹层，需要通过 `WindowCreator.create` 创建新窗口。
模态框正常关闭时在关闭动画结束并完成清理后调用 `onClose`；窗口释放时立即清理弹层并调用关闭回调。
每个关闭回调最多执行一次，某个回调失败不会阻止其他资源释放，异常在清理后汇总抛出。

### 窗口位置恢复与重置

`create` 会按当前显示器的可用区域（排除任务栏等占用空间）校正保存的位置与尺寸，使用 JavaFX 逻辑坐标，
无需自行按 DPI 换算。首次创建的窗口按默认尺寸在主屏居中；默认宽高必须为正数。

恢复时，非有限或非正的尺寸使用默认值；尺寸最小为 160 × 100，最大为目标屏幕的可用尺寸。
屏幕小于最小尺寸时以屏幕为准。合法负坐标会保留；窗口顶部至少有 64 × 32 的区域可见时保留跨屏或部分出屏位置。
否则将窗口完整移入距原左上角最近的屏幕，同距时优先主屏；坐标非有限时在主屏居中。
保存的几何值表示普通窗口尺寸和位置，最大化、最小化或全屏期间不会覆盖它；最大化偏好另行保存。

在 JavaFX 线程可显式重置指定窗口：

```java
windowCreator.resetWindowPlacement("main");
```

已创建的同名窗口会立即退出最大化、最小化和全屏，按各自 `create` 时的默认尺寸在主屏居中。
尚未创建（或已释放）的窗口仅清除保存记录，下次创建使用默认位置。可重复调用；不影响其他名称的窗口。
重置结果沿用应用退出时保存到 `windowStatus.json` 的机制，不会立即写盘。
自动校正发生在创建窗口时，不会在运行中因显示器插拔主动移动现有窗口，可通过上述 API 手动恢复。

`WindowCreator` 默认加载 `defaultStyles/light.css`。可用 `setStyles`、`addStyle` 和 `removeStyle` 更新所有已创建窗口的样式；深色主题资源为
`WindowCreator.DARK_STYLE`。

Windows 原生换肤和 JavaFX 自定义标题栏的用法见[窗口标题栏](window-title-bars.md)。

## 系统托盘

框架注册了 `org.a8043.cwaFX.tray.TrayService` Bean，可使用 `@Autowired(name = "TrayService")` 注入。应用在 JavaFX 线程设置图标点击回调和菜单，回调也在 JavaFX 线程执行。下面的单窗口示例使用应用自己的按钮隐藏窗口，并在窗口隐藏期间保持 JavaFX 运行。

```java
Runnable showWindow = () -> {
    window.show();
    window.getStage().setIconified(false);
    window.getStage().toFront();
    window.getStage().requestFocus();
    Platform.setImplicitExit(true);
};

tray.setOnClick(showWindow);
tray.setMenuItems(List.of(
    new TrayMenuItem("显示窗口", showWindow),
    new TrayMenuItem("退出", CwaPlatform::exit)
));
hideButton.setOnAction(event -> {
    if (tray.isActive()) {
        Platform.setImplicitExit(false);
        window.getStage().hide();
    }
});
tray.activeProperty().addListener((observable, wasActive, active) -> {
    if (!active && !window.isDisposed() && !Platform.isImplicitExit()) showWindow.run();
});
```

可在 `app.json` 启用托盘，也可在 JavaFX 线程调用 `tray.enable()`。注册结果异步返回，`false` 表示托盘不可用、注册失败或被取消。显示菜单的手势由桌面环境决定。

用 `setIcon(Image)` 和 `setTooltip(String)` 更新当前配置，传入 `null` 恢复启动默认值。`setMenuItems(List.of())` 移除菜单，`setOnClick(null)` 清除点击回调，`disable()` 移除图标。窗口的显示、隐藏、最小化和退出由应用负责。 [启动配置](configuration-and-i18n.md#系统托盘)

## 页面导航

标注 `@FxmlView` 的控制器可以作为页面，通过注解名称在窗口内切换。控制器实现 `Page<T>` 后，会在页面每次变为可见前收到进入参数：

```java
@Bean
@FxmlView("detailPage")
public class DetailController implements Page<Long> {
    @Override
    public void onNavigate(Long userId) {
        // 根据 userId 刷新页面
    }
}
```

导航默认把当前页压入当前窗口的返回栈；首次导航会创建根页：

```java
window.navigate("homePage", null);
window.navigate("detailPage", 1001L, result -> refresh(result));
window.back("saved");
```

`replace` 会替换当前页但保留更早的历史：

```java
window.replace("editPage", 1001L);
```

可通过 `canGoBack()` 控制返回操作；根页调用 `back()` 会抛出 `IllegalStateException`。导航方法应在 JavaFX Application Thread 调用。
同一窗口在页面创建、激活、显示或释放期间再次调用导航或 `dispose()` 时会抛出 `IllegalStateException`。
返回结果回调在历史栈提交后执行，可以发起下一次导航。

## 后台任务

需要将后台操作同时提供给菜单、快捷键和搜索入口时，可使用[命令注册表与命令面板](commands.md)。
声明为后台执行的命令会为每次调用创建新 Task，使用这里的任务池和活动任务列表。

通过 `Tasks` 执行 JavaFX `Task`。`taskThreadPoolSize` 控制工作线程数，`taskQueueCapacity` 控制等待队列容量，默认允许 256 个排队任务。

```java

@Autowired(name = "Tasks")
private Tasks tasks;

Task<String> task = new Task<>() {
    @Override
    protected String call() throws Exception {
        updateTitle("导入数据");
        updateProgress(1, 2);
        return "完成";
    }
};
tasks.executeTask(task);
```

`executeTask` 可在 FX 线程或后台线程调用，需要 JavaFX 已启动。从后台调用时，方法会同步等待 FX 线程提交并跟踪任务。
`Task.call()` 在线程池中执行，UI 更新应通过 `updateTitle`、`updateProgress`
或 FX 线程回调进行。同一个 `Task` 只提交一次。

任务成功、失败或取消后会在 FX 线程从 `tasks` 列表移除。已有的 `setOnSucceeded`、`setOnFailed`、`setOnCancelled`
处理方法会保留。任务执行失败由 `Task` 的失败状态、`getException()` 和失败事件报告，并由任务服务记录日志。
服务已关闭或容量已满时，`executeTask` 抛出 `RejectedExecutionException`。被拒绝的任务可以稍后重试。取消排队任务会在 FX 线程处理取消事件时释放容量。
JavaFX 不可用或调用线程等待 FX 时被中断，也会向调用者抛出异常，中断标志保留。

需要展示任务列表时，在 FX 线程调用 `tasks.createView()`，返回可直接放入布局的 `TasksView`。
`getTasks()` 返回实际的可观察列表，供读取、监听和绑定使用；应用不要直接修改它，读取和监听应在 FX 线程进行。

框架创建的 `Tasks` 由应用持有，收到 `DestroyEvent` 时自动调用 `close()`；手动创建的服务由调用者负责关闭。
`close()` 可重复调用，关闭后不再接受提交并清空任务列表。默认 `cancelTasksOnShutdown = true`，关闭时中断线程池并取消
跟踪中的任务；任务需要响应中断或检查 `isCancelled()` 才能及时停止。设为 `false` 时，已提交的任务继续执行，
线程池完成后退出。`close()` 不等待线程池终止，继续运行的任务仍可能延迟 JVM 退出。

`tasks.asEventStream(taskFactory)` 为每次订阅和重试创建一个新 Task，沿用任务池、队列容量和活动任务列表。任务移出列表后，成功结果通过事件流交付，任务失败交给订阅的错误回调。关闭订阅会取消尚未完成的 Task。服务关闭时，独立订阅静默结束，已提交任务按 `cancelTasksOnShutdown` 处理。[事件流操作符](components-and-lifecycle.md#用户事件)

### 窗口任务栏进度

在 JavaFX Application Thread 上设置某个 `Window` 的任务栏进度。
确定进度使用从 `0.0` 到 `1.0` 的有限值。不确定进度和清除各有独立方法。

```java
window.setTaskbarProgressIndeterminate();
window.setTaskbarProgress(0.45);
window.clearTaskbarProgress();
```

也可以绑定单个 JavaFX `Task`。任务处于 `SCHEDULED` 或 `RUNNING` 时显示进度，未知进度显示为不确定状态。
任务成功、取消或失败时自动清除并解绑。手动设置或绑定另一个任务也会解除原绑定。

```java
window.bindTaskbarProgress(task);
tasks.executeTask(task);
```

窗口隐藏时保留最新进度，再次显示时恢复。销毁窗口时释放绑定。
目前由 Windows 在具有任务栏按钮的窗口上显示进度，其他平台可调用相同 API。
JavaFX 在 module path 上且 CwaFX 在 classpath 上时，Windows 后端需要以下 JVM 参数。

```text
--add-exports=javafx.graphics/com.sun.javafx.stage=ALL-UNNAMED
--add-exports=javafx.graphics/com.sun.javafx.tk=ALL-UNNAMED
```

CwaFX 作为命名模块运行时，将 `ALL-UNNAMED` 改为 CwaFX 的模块名。
