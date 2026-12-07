# 表单组件

`Form` 会根据 `FormItem` 自动创建输入控件。单行文本、密码和数字输入使用
`MaterialTextField`；提交前会执行单字段和表单级校验。同步模式触发 `FormSubmitEvent`，
异步模式由 `Tasks` 执行处理器创建的 JavaFX `Task`。

```java
Form form = new Form();
TextFormItem username = new TextFormItem();
username.setLabelKey("login.username");
username.setRequired(true);
TextLengthRequirement length = new TextLengthRequirement();
length.setMinLength(3);
length.setMaxLength(32);
username.getRequirements().add(length);
form.getItems().add(username);
form.setOnSubmit(event -> {
    String value = (String) event.getValue(0);
});
```

可用的实现类为 `TextFormItem`、`PasswordFormItem`、`TextAreaFormItem`、`ComboBoxFormItem`、
`NumberFormItem`、`CheckBoxFormItem` 和 `DateFormItem`。可选且未填写的文本、下拉和日期值会作为 `null` 提交；数字为
`Double`，复选框为 `Boolean`，日期为 `LocalDate`。

## FXML

`Form` 的默认属性是 `items`，因此可直接嵌套具体的 `FormItem` 实现类。所有框架内置提示使用 i18n key，
应用可在自己的 `languages/messages*.properties` 中覆盖同名 key。

```xml
<?xml version="1.0" encoding="UTF-8"?>
<?import java.lang.String?>
<?import org.a8043.cwaFX.components.form.Form?>
<?import org.a8043.cwaFX.components.form.TextFormItem?>
<?import org.a8043.cwaFX.components.form.ComboBoxFormItem?>
<?import org.a8043.cwaFX.components.form.TextLengthRequirement?>

<Form xmlns:fx="http://javafx.com/fxml/1" onSubmit="#submit">
    <TextFormItem name="username" labelKey="login.username" required="true">
        <requirements>
            <TextLengthRequirement minLength="3" maxLength="32" />
        </requirements>
    </TextFormItem>
    <ComboBoxFormItem labelKey="login.role">
        <options>
            <String fx:value="administrator" />
            <String fx:value="viewer" />
        </options>
    </ComboBoxFormItem>
</Form>
```

控制器方法接收 `FormSubmitEvent`，通过 `getValue(index)` 或 `getValues()` 按条目顺序读取结果。
调用 `form.submit()` 可复用内置提交按钮的校验与事件逻辑。


## 字段名、回填和重置

`FormItem.name` 是可选字段名，非空名称区分大小写；`null` 和空白名称表示未命名。
同一表单内的名称必须唯一，同一条目实例也只能添加一次，并且只能属于一个表单。
重复添加、重命名或批量替换会在修改生效前抛出 `IllegalArgumentException`。

```java
TextFormItem username = new TextFormItem();
username.setName("username");
DateFormItem birthday = new DateFormItem();
birthday.setName("birthday");
form.getItems().addAll(username, birthday);

// 载入记录，同时设置“重置”的目标值。
form.setInitialValues(Map.of("username", "Ada", "birthday", LocalDate.of(2000, 1, 1)));
// 普通回填不改变重置目标；未出现在 Map 中的字段保持现值。
form.setValues(Map.of("username", "Grace"));
form.reset(); // username 恢复为 Ada。

form.setOnSubmit(event -> {
    String name = (String) event.getValue("username");
    Map<String, Object> named = event.getNamedValues();
    Object first = event.getValue(0); // 旧接口继续可用。
});
```

每个条目首次加入时记录其默认输入；`setInitialValues` 只更新指定字段的基线并立即回填。
重命名、重排和控件重建保留基线；条目移除后基线释放，再次加入时重新记录默认输入。
`reset()` 作用于所有当前条目，包括未命名条目。

回填前先检查所有名称及值类型，未知字段或不兼容类型不会让前面的字段被部分写入。
数字接受有限 `Number` 并转换为 `Double`；文本及下拉接受 `String`，复选框接受 `Boolean`，日期接受
`LocalDate`。不进行字符串到日期、数字等隐式转换。要显式清空值，使用允许 `null` 的 Map，
例如 `Collections.singletonMap("birthday", null)`；复选框清空后为 `false`。
自定义条目的 `writeValue` 若自身抛出异常，不保证回滚其副作用。

`form.snapshot()` 返回 `FormSnapshot`，不会提交、运行校验器或改变错误提示。其接口包括：

- `getValue(index/name)`、`getValues()`、`getNamedValues()`：转换后的值。
- `getRawInput(index/name)`：编辑中的原始输入，例如非法数字 `"12x"`。
- `getInputError(index/name)`：转换失败的原因；可选空值则是正常的 `null`，没有转换错误。

快照的集合和数组均采用防御性复制，命名 Map 包含值为 `null` 的已命名字段。
快照可以从后台线程读取；其值不随控件后续修改而变化。`FormSubmitEvent.getSnapshot()`
提供提交时的同一份快照。框架不把快照或密码持久化，也不把输入内容写入日志。

## 跨字段校验

通过 `form.getValidators()` 注册 `FormValidator`。所有字段的转换、必填和 `Requirement`
通过后，才会在 FX 线程上按注册顺序调用这些同步校验器；它们读取同一份快照。

```java
form.getValidators().add(values -> {
    if (!Objects.equals(values.getValue("password"), values.getValue("confirm"))) {
        return FormValidationResult.fieldError("confirm", "account.password.mismatch");
    }
    return FormValidationResult.success();
});

form.getValidators().add(values -> {
    LocalDate start = (LocalDate) values.getValue("start");
    LocalDate end = (LocalDate) values.getValue("end");
    return start != null && end != null && end.isBefore(start)
        ? FormValidationResult.fieldError("end", "dates.invalid")
        : FormValidationResult.success();
});
```

`FormValidationResult` 还可通过构造器接收字段错误 Map 和表单错误 List，
或通过 `formError(key, arguments...)` 返回表单级错误。
字段错误显示在字段旁，表单级错误显示在提交按钮上方；多个规则的错误合并，同一字段采用首个错误。
所有错误使用 `ValidationResult` 的语言 key 和格式参数，由应用提供语言资源。
校验器必须返回非空结果；引用未知字段或抛出异常会终止本次提交，显示通用失败提示。
不要在校验器中修改字段或执行网络请求。

## 异步提交

通过 `setAsyncSubmitHandler` 注册 `FormSubmitHandler`。处理器在 FX 线程创建一个全新的、未提交的
`Task<FormSubmitResult>`；框架负责调用 `Tasks.executeTask`。不要自己执行、复用 Task，
也不要在处理器返回前进行耗时操作。

```java
form.setTasks(tasks); // 可选；缺省使用 CwaFX 应用中注册的 Tasks 服务。
form.setAsyncSubmitHandler(values -> new Task<FormSubmitResult>() {
    @Override
    protected FormSubmitResult call() throws Exception {
        updateTitle("保存账户");
        String username = (String) values.getValue("username");
        // 数据库、网络或文件操作放在这里；不要读取或修改 JavaFX 控件。
        boolean saved = accountService.save(username);
        return saved ? FormSubmitResult.success()
            : FormSubmitResult.invalid(FormValidationResult.fieldError("username", "account.name.taken"));
    }
});
```

`onSubmit` 和 `asyncSubmitHandler` 互斥。同时配置会立即抛出 `IllegalArgumentException`，
已生效的处理器保持不变。FXML 中的同步 `onSubmit="#submit"` 仍可用；采用异步模式时移除该属性，
在控制器初始化阶段调用 `setAsyncSubmitHandler`。异步模式不会额外触发 `FormSubmitEvent`，
可以观察 `lastResultProperty()` 获取最终结果。

`submit()` 返回 `true` 表示已接受提交，**不表示异步操作已经成功**；忙碌、校验失败或无法启动时返回
`false`。`submittingProperty()` 保持为 `true`，直到当前任务成功、业务失败、异常失败或取消。
期间输入和提交按钮禁用，并显示等待动画及取消按钮；重入提交返回 `false`。
`setValues`、`setInitialValues`、`reset`、切换处理器或 `Tasks` 服务在此期间抛出 `IllegalStateException`。

`getLastResult()` / `lastResultProperty()` 的状态为 `SUCCESS`、`INVALID`、`FAILED` 或 `CANCELLED`；
新提交或回填/重置时清除上次结果。异常失败显示通用提示，异常详情记录到日志；业务错误只使用处理器
明确返回的本地化文案。成功、失败和取消均不自动清空输入。

取消按钮和 `cancelSubmit()` 请求 Task 协作式取消；也可在 `TasksView` 中取消。
取消不代表远端事务已撤销。`Task` 的原有成功、失败和取消处理器会保留。

页面离开、表单脱离 Scene、窗口关闭都不会自动取消任务。结果保存在原表单，隐藏期间不弹窗，
返回后可以查看。任务期间若应用修改了字段结构或触发控件重建，旧结果仍可读取，但不将其错误映射到
新的控件。不要在任务期间直接操作输入控件绕过禁用状态；需要更改记录时先取消提交。
应用退出时继续遵循 `Tasks` 的 `cancelTasksOnShutdown` 配置；JavaFX 已退出后不保证界面回调运行。

所有表单操作、条目修改和处理器配置应在 FX 线程完成，后台线程只使用快照。
字段名不支持属性绑定，使用 `setName` 或 `nameProperty().set` 来保证同步拒绝重复名称。
提交处理器支持属性绑定；绑定来源若产生非法配置，表单保留最后一个合法值、解除该绑定并报告错误。
此功能不增加每次按键触发的远程校验，也不自动保存草稿。

## 自定义条目

现有 `createControl`、`readInput`、`captureInput`、`writeValue` 和错误展示契约继续可用。
`normalizeValue(Object)` 在批量写入前检查值类型，默认要求与 `getValueType()` 一致。
对自定义可变值或原始输入类型，需要重写 `copyValue(Object)`，返回独立副本；默认支持框架使用的
不可变标量，对未知类型报错，避免快照意外共享可变对象。

复制方法同时用于快照读取和初始值基线，可能在后台线程调用，必须是纯函数、线程安全且不访问控件。
快照保存该复制方法直到快照释放，因此长时间保存快照也会延长条目对象的存活时间；业务完成后及时释放，
尤其不要长期缓存包含密码的快照。需要控制控件内部状态时，仍由自定义条目实现自身的读写逻辑。
