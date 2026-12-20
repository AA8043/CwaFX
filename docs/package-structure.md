# core 包结构与迁移

`core` 按功能组织包。根包 `org.a8043.cwaFX` 保留应用入口、上下文、启动配置与紧密协作的启动及线程调度代码。

| 包（省略 `org.a8043.cwaFX.`） | 职责 |
| --- | --- |
| `container` | Bean 标识、扫描元数据、字段访问、依赖注入、生命周期回调和服务列表注册 |
| `config` | 配置路径、文件读写、归属冲突检查、配置绑定、序列化支持及配置损坏事件 |
| `state` | 节点状态记录、状态类型扩展和默认实现 |
| `i18n` | 国际化资源加载和消息查询 |
| `startup` | 启动进度回调、阶段及 Bean 权重计算和进度输出 |
| `spi` | 通过 `ServiceLoader` 发现的注解处理扩展契约 |
| `annotationhandlers` | 框架内置注解处理器，将框架事件转交给相应功能 |
| `internal.plugin` | 插件发现、配置和类加载器管理；供框架内部使用 |
| `keymapping` | 快捷键注册、冲突检查和编辑器 |
| `commands`、`navigation`、`tasks`、`tray`、`window` | 对应功能的 API 与实现 |
| `components`、`components.form` | 控件和动态表单 |
| `annotations` 及其子包 | 声明框架行为的注解 |
| `events`、`userEvent` | 框架事件和业务自定义事件，两种分发机制继续独立 |

## 依赖边界

- `AppContext` 使用 `container` 中的能力，不调用内置注解处理器。
- `BeanHandler` 和 `ServiceHandler` 负责将事件转交给 `BeanInjection`、`BeanLifecycle` 和 `ServiceRegistry`；页面控制器与启动进度也复用相同的生命周期实现。
- `CwaFX` 汇总框架保留文件和 `@Settings` 文件的归属声明，交给 `ConfigurationFileOwners` 检查。配置校验实现不依赖窗口、快捷键或节点状态功能。
- `ConfigurationFile`、`ConfigurationIo` 和 `JsonFileStore` 放在同一个包中。底层 I/O 类型和路径访问方法保留包级可见性。
- `AnnotationHandler` 是扩展契约，内置处理器是其实现。新增扩展应面向 `spi.AnnotationHandler`。
- `window` 和 `tray` 的后端实现继续通过包级可见性隐藏。新增功能优先放入所属功能包。
