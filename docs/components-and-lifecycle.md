# 组件与生命周期

## Bean 扫描

框架启动后扫描启动类所在包。标注 `@Bean` 的类会被注册到 `AppContext`。`@Bean(single = true)`（默认值）按类型保持一个实例；设置为
`false` 时，可使用不同名称创建多个实例。

```java

@Bean(single = false)
public class PanelModel {
}
```

框架预注册了 `CwaFX`、`AppContext`、`WindowCreator`、`EventPublisher`、`KeyMappings`、`FXApp` 和 `Tasks`。这些 Bean 可以直接注入。

使用 `@Service` 标记某个接口的实现类。`@Service` 不创建实例，因此实现类仍需使用 `@Bean` 标记或手动注册。第二初始化阶段会将该实现类已注册的 Bean 汇总为接口列表 Bean；列表名称为 `接口简单名 + "Services"`。一个服务实现多个接口时，会加入每个接口对应的列表。未实现任何接口的 `@Service` 类会在启动时抛出 `IllegalStateException`。

```java
@Bean
@Service
public class LocalGreetingService implements GreetingService {
}

@Autowired(name = "GreetingServiceServices")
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

## 初始化和销毁

- `@Initialize`：依赖注入完成后调用一次，方法必须无参数。
- `@PreDestroy`：JavaFX 应用停止时调用一次，方法必须无参数。
- `@OnFXThread`：可附加在框架调用的方法上；若当前不在 JavaFX 线程，框架会切换到 JavaFX Application Thread。

```java

@Bean
public class Session {
    @Initialize
    private void load() {
    }

    @PreDestroy
    private void save() {
    }
}
```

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

应用启动前，创建上下文的启动线程可获取尚待初始化的 Bean，以设置构造参数；其他线程必须等到启动初始化
成功完成。构造、注入或初始化失败会传播原始异常原因，唤醒等待者，并阻止后续查询返回失败实例；框架不自动
重试构造器。需要显式恢复时可以通过 `addBean` 注册替代实例，替换失败则保留之前的注册项。

`getBeans()`、`getInjectionFailures()` 和 `getInitializedBeans()` 返回只读快照。注册和替换 Bean 应使用
`addBean`，不能直接修改这些集合。此线程契约保护容器生命周期，不保证 Bean 自身的业务方法或字段线程安全。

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

事件处理方法应只有一个与事件类型匹配的参数。
