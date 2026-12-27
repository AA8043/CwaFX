# CwaBind

CwaBind 提供基于 JavaFX `ObservableValue` 的链式绑定。它可以在 Java 25 和 JavaFX 27.0.1.1 项目中独立使用。

```kotlin
dependencies {
    implementation("io.github.aa8043:cwafx-bind:{版本}")
}
```

## 选择与组合

从可观察的根值开始，用方法引用选择属性。每一级都可以直接读取、监听、用作 JavaFX 绑定的来源，或继续选择下一层。当前对象变化时，链会切换内部订阅。路径上的空值返回 `null`。

```java
import org.a8043.cwaFX.bind.CwaBind;
import org.a8043.cwaFX.bind.SelectionBuilder;

SelectionBuilder<String> city = CwaBind.select(table.getSelectionModel().selectedItemProperty())
        .then(Customer::addressProperty)
        .selectObject(Address::cityProperty);

cityLabel.textProperty().bind(city.defaultIfNull("未选择城市"));
```

`selectObject`、`then` 和 `flatMap` 都能跟踪内部可观察值。`map`、`mapToBoolean`、`mapToInt`、`mapToLong`、`mapToDouble`、`mapToString` 和 `cast` 在输入非空时执行变换。用 `orElse` 或 `defaultIfNull` 提供固定回退值，用 `orElseGet` 按需计算回退值，用 `orElseThrow` 在求得空值时抛出异常。

`filter` 从创建时开始记录最近一次通过谓词的非空值，首次通过前读到 `null`。`filterNotNull()` 记录最近一次非空值。`distinctUntilChanged()` 抑制相等值引起的失效通知。`tap` 和 `peek` 传递原值，在绑定被观察期间对后续非空且不相等的值调用回调。`onChange` 只订阅后续变化，`subscribe(Consumer)` 注册时也会传递当前值。两者都返回可调用 `unsubscribe()` 的 JavaFX `Subscription`。

`CwaBind.constant(value)` 和 `CwaBind.empty()` 提供固定值和空值。`merge` 按输入顺序取第一个非空值。`combine` 支持双输入、三输入、同类型可观察值的列表以及变长参数。双输入也可写为 `zip`，组合函数只在全部输入非空时执行。`CwaBind.when(condition, ifTrue, ifFalse)` 始终观察条件，并跟踪当前分支。条件为 `null` 时使用假分支。链上的 `when(condition, alternate)` 以当前值作为真分支，也可写为 `selectByCondition(condition, alternate)`。

## 列表、集合与归约

`CwaBind.list(list)` 跟踪一个现有列表。`CwaBind.selectList(listProperty)` 跟踪列表引用和内容。链上的 `selectList`、`selectSet`、`selectMap` 可从当前对象继续选择对应的集合属性。

```java
var scores = CwaBind.select(currentTeam)
        .selectList(Team::membersProperty)
        .mapObservableElements(Member::scoreProperty);

var total = scores.filterElements(score -> score != null && score > 0)
        .fold(() -> 0, Integer::sum);
totalLabel.textProperty().bind(total.mapToString());
```

`mapElements`、`mapObservableElements` 和 `filterElements` 产生只读列表快照。`mapObservableElements` 会跟踪当前各元素返回的属性。用普通谓词或映射函数读取元素属性时，可在操作前显式声明依赖，例如 `observeElements(member -> new Observable[]{member.scoreProperty()})`。

`allMatch`、`anyMatch`、`noneMatch`、`reduce` 和 `fold` 返回标量绑定。列表操作把空列表引用视为空列表。空列表的 `allMatch` 和 `noneMatch` 为真，`anyMatch` 为假，`reduce` 返回 `null`，`fold` 返回本次求值的初始值。`fold` 每次重算都会调用初始值工厂。

`size`、`isEmpty`、`contains`、`indexOf`、`first`、`last`、`elementAt` 和 `findFirst` 可用于查询当前列表。`indexOf` 找不到时返回 `-1`，元素查询越界或找不到时返回 `null`。`min`、`max` 使用调用方提供的比较器，空列表返回 `null`。`sum` 对映射后的数值求和，空列表返回 `0.0`。

`sorted`、`sortedBy`、`distinct`、`take`、`skip`、`flatMapElements` 和 `concatMap` 生成只读列表快照。自然排序将空值放在末尾，按键排序将空键放在末尾。`flatMapElements` 和 `concatMap` 将空映射结果视为空序列。`toSet` 和 `toMap` 生成保持首次出现顺序的只读快照。`toMap` 遇到重复键时抛出异常，带第三参数的重载用合并函数处理同一个键的旧值和新值。

## 写回与双向绑定

`selectProperty` 和 `CwaBind.selected(property)` 返回 `SelectedProperty<T>`，它同时是 JavaFX `Property<T>` 和可继续组合的 `SelectionBuilder<T>`。`getBean()` 返回当前内侧属性的 bean，路径缺失或释放后返回 `null`。

```java
var name = CwaBind.select(table.getSelectionModel().selectedItemProperty())
        .selectProperty(String.class, Customer::nameProperty);

name.bindBidirectional(nameField.textProperty());
// 在编辑器卸载时解除双向绑定并释放选择路径。
name.unbindBidirectional(nameField.textProperty());
name.dispose();
```

`setValue` 将值写给当前内侧属性。路径缺失或属性已绑定时抛出 `IllegalStateException`。传入 `Class<T>` 的重载会校验非空写入值，内侧属性按其 JavaFX 约定处理空值和数值转换。

`SelectedProperty.bindBidirectional(peer)` 和 `CwaBind.bindBidirectional(selected, peer)` 提供路径感知的双向绑定。连接建立、内侧切换和路径恢复时，外侧采用当前内侧值。路径缺失期间暂停双向传播。使用 `SelectedProperty.bind(source)` 建立单向绑定时，源的当前值持续写给当前内侧属性。路径恢复时写入源的最新值。一个派生属性可以使用单向绑定，也可以连接多个双向对端。

由 CwaBind 建立的双向链接支持链和环。每次传播按属性身份访问属性。只有一个有效链接时，对端转换后的值会写回源，拒写时尝试恢复原值。存在多个有效链接时，每个分支向下游传播实际读回的值。拒写的分支会尝试恢复失败目标并报告错误，其他分支继续传播。

`selectListProperty` 和 `CwaBind.selectedList(property)` 返回 `SelectedListProperty<E>`。`bindContentBidirectional(peer)` 接受固定的 `ObservableList<E>` 或另一条 `SelectedListProperty<E>`。初次绑定时复制调用方列表的内容。任一选择切换路径或列表引用时，从发生切换的一侧重新同步。双方保留自己的列表引用，缺少列表时暂停同步，共用同一列表时直接使用共享内容。调用 `unbindContentBidirectional(peer)` 或释放任一选择可解除内容绑定。

## 监听生命周期

在属性所属的线程创建和使用绑定。用于控件时在 JavaFX Application Thread 操作。普通绑定在被观察时缓存结果，并在最后一个监听器移除时释放其上游监听。`filter` 和 `filterNotNull` 持续观察数据源以保留历史值，请在使用结束时释放。`close()` 等价于 `dispose()`，也可将绑定放进 try-with-resources。释放绑定会清理它持有的订阅以及单向、双向和内容连接。
