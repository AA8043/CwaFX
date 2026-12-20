# 组件与生命周期

## Bean 扫描

框架启动后扫描启动类所在包。标注 `@Bean` 的类会被注册到 `AppContext`。`@Bean(single = true)`（默认值）在当前上下文中
按类型保持一个实例；设置为 `false` 时，按类型和名称缓存实例，同名查询仍返回原实例，不同名称可创建多个实例。

```java

@Bean(single = false)
public class PanelModel {
}
```

框架预注册了 `CwaFX`、`AppContext`、`WindowCreator`、`EventPublisher`、`KeyMappings`、`FXApp` 和 `Tasks`。这些 Bean 可以直接注入。

使用 `@Service` 标记接口实现类。实现类需要使用 `@Bean` 标记或手动注册。第二初始化阶段会按实际接口类型汇总已注册实例，生成只读列表。实现类加入它直接实现的每个接口的列表。未实现接口的 `@Service` 类会在启动时抛出 `IllegalStateException`。

使用 `context.getServices(GreetingService.class)` 查询，或注入无显式名称的 `List<GreetingService>`。名称唯一时，仍可使用 `接口简单名 + "Services"` 查找或注入同一列表。多个接口的名称相同时，使用接口类型查询或注入。

```java
@Bean
@Service
public class LocalGreetingService implements GreetingService {
}

@Autowired
private List<GreetingService> greetingServices;
```

## 依赖注入

```java

@Autowired
private UserService userService;

@Autowired(name = "secondaryWindow")
private Window window;
```

不填写名称时，框架优先按类型匹配唯一 Bean；存在多个候选时应显式填写 `name`。名称会规范化为 camelCase。依赖稍后创建时，框架会在新
Bean 注册后再次尝试注入。

## 获取与创建 Bean

`context.getBean(MyService.class, "service", constructorArgs...)` 先查询现有实例，未找到时才调用公共构造器。
已扫描的单例 `@Bean` 使用类简单名作为缓存名称，传入其他名称也不会创建第二个单例；其他类按类型和规范化后的名称缓存，
空名称优先查找该类型唯一的实例。只查询、不创建时使用 `findBean`，严格按名称查询时使用 `findBeanExact`；
查找缺失或空名称对应多个候选时返回 `null`。

构造参数只在首次创建时使用，缓存命中时忽略。构造器匹配支持基本类型对应的包装类型，以及引用类型的 `null`
（单个空参数写作 `(Object) null`）；多个最佳匹配构造器会被判为歧义。没有匹配构造器或构造器执行失败时抛出
`IllegalStateException`，构造器抛出的原始异常保留在 cause 中。注入和初始化失败也会向调用者传播，失败实例不会作为
正常结果返回，后续查询不会自动重试创建。并发和启动期间的访问规则见下文“容器的线程与就绪契约”。

## 初始化和销毁

- `@Initialize` 在依赖注入完成后调用一次。方法可以无参，单例 Bean 的方法也可以接收一个 `StartupProgress` 参数。
- `@PreDestroy`：JavaFX 应用停止时调用一次，方法必须无参数。
- `@OnFXThread`：可附加在框架调用的方法上；若当前不在 JavaFX 线程，框架会切换到 JavaFX Application Thread。

未标注 `@OnFXThread` 的回调在触发生命周期的线程执行；标注后同步切换到 FX 线程，调用者等待回调完成，并接收回调抛出的异常。
普通容器 Bean 由上下文持有，`single = false` 的命名实例同样会保留到上下文结束；JavaFX 停止时框架发送 `DestroyEvent`，
调用被扫描 Bean 的 `@PreDestroy`。Bean 应在此处释放自己创建的线程池、订阅、文件等资源，框架不会自动调用任意 Bean 的
`AutoCloseable.close()`。销毁回调失败时仍尝试其余清理，最后汇总抛出异常。

```java

import org.a8043.cwaFX.startup.StartupProgress;

@Bean
public class Session {
    @Initialize
    private void load(StartupProgress progress) {
        progress.setOperation("Loading session");
    }

    @PreDestroy
    private void save() {
    }
}
```

启用启动进度报告后，`setOperation` 会用当前进度立即输出一行。
报告关闭时、框架创建独立 FXML 页面控制器时，以及对应回调返回后，调用 `setOperation` 不会产生输出。

方法查找基于当前类声明的方法，建议不要依赖继承的注解方法。

## 容器的线程与就绪契约

`AppContext.getBean` 按解析后的 BeanKey 协调创建，同一个单例的并发请求只执行一次构造和初始化。
Bean 构造、注入以及同步生命周期回调完成后，才会向普通调用方发布。`findBean`、`findBeanExact`、
按类型查询和注册表快照同样遵守就绪规则；查找不存在或名称不明确的 Bean 仍返回 `null`。

后台线程读取正在创建的 Bean 时会等待。等待被中断时抛出 `IllegalStateException`，并保留线程的中断标志，
不会取消其他线程正在执行的创建。JavaFX Application Thread 不等待其他生命周期流程：遇到未就绪 Bean，
或者需要等待其他流程才能注册新 Bean 时立即抛出 `IllegalStateException`；已就绪 Bean 可正常读取。

同一上下文的生命周期修改串行执行。框架处理器和同步生命周期回调可以重入访问本流程中已经构造的实例，
以支持字段注入与 `NewBeanEvent` 扩展。框架通过 `@OnFXThread` 或同步 FX 桥接执行回调时保留此权限；
自行启动的线程或异步任务不继承它。构造器递归获取尚未构造完成的 Bean 会明确报错。
生命周期回调应避免启动另一个线程并同步等待其访问当前上下文，否则会形成应用代码自身的循环等待。

应用进入停止阶段时会拒绝新的普通生命周期操作，取消未提交的事务，并唤醒等待该事务的调用方。
销毁回调在 FX 线程执行，可以访问已注册的 Bean。涉及应用资源的后台回调应在收到停止异常后结束。

应用启动前，创建上下文的启动线程可获取尚待初始化的 Bean，以设置构造参数；其他线程必须等到启动初始化
成功完成。构造、注入或初始化失败会传播原始异常原因，唤醒等待者，并阻止后续查询返回失败实例；框架不自动
重试构造器。需要显式恢复时可以通过 `addBean` 注册替代实例，替换失败则保留之前的注册项。

`getBeans()`、`getInjectionFailures()` 和 `getInitializedBeans()` 返回只读快照。注册和替换 Bean 应使用
`addBean`，不能直接修改这些集合。此线程契约保护容器生命周期，不保证 Bean 自身的业务方法或字段线程安全。
注册实例必须与键声明的类型兼容，支持接口、父类和基本类型对应的包装对象。类型不匹配会在分发注册事件前抛出异常。

## 用户事件

继承 `org.a8043.cwaFX.userEvent.Event` 定义事件，通过预注册的 `EventPublisher` 发布：

```java
public final class UserLoggedIn extends Event {
    private final String userId;

    public UserLoggedIn(String userId) {
        this.userId = userId;
    }

    public String getUserId() {
        return userId;
    }
}

@OnEvent(UserLoggedIn.class)
private void onLogin(UserLoggedIn event) {
}
```

```java

@Autowired(name = "EventPublisher")
private EventPublisher events;

private void publish() {
    events.publish(new UserLoggedIn("u-1001"));
}
```

事件处理方法应只有一个与事件类型匹配的参数；按事件的具体类匹配，不会自动分发给父类事件的处理方法。
`EventPublisher.publish` 同步分发，默认在发布线程调用处理方法，所有回调完成后才返回；`@OnFXThread` 的处理方法会同步切换到
FX 线程。因此不要在 FX 线程的事件处理方法中执行耗时工作。处理方法的运行时异常和 `Error` 会向发布者传播，受检异常包装为
`IllegalStateException`；一次处理失败会中止本次剩余分发，不保证处理顺序。

通过 `CwaFX.publishUserEvent` 发布的事件会在启动期间按入队顺序分发，队列排空后改为同步分发。
