# 米客 A13 架构

## 入口与进程

```text
LSPosed / libxposed
  → MainModule → PreferenceBootstrap → ProcessScopes
  → 目标进程 Installer → Catalog Contract / Resolver 或 Legacy Hook
  → 有所有者的 Receiver / Observer / Controller
```

`MainModule` 只接受 Android 13。`onPackageReady` 先检查首包与可安装 scope，
再读取目标偏好；`system_server` 通过独立的 `onSystemServerStarting` 入口安装。
NetworkStack、SystemUI 插件进程、Settings / SecurityCenter 的非主进程不进入安装路径。

两个入口分别在偏好就绪后原子占用一次，覆盖 Catalog 与 Legacy Direct Hook。已开始的安装不会因偏好变更、重复回调或部分失败重新开始。桌面和普通应用的 `Application.attach`、系统界面的 `onCreate` 只在原调用成功且宿主有效时占用。
关闭功能不创建业务 Hook、Receiver、Observer 或任务；开启需重启的功能仍遵循原有重启语义。

Installer 按进程分工：SystemServer、SystemUi、Launcher、AndroidPackage、GenericApp、
InputMethod、Settings、SecurityCenter、PowerKeeper、Wallpaper、Media、Phone、PackageInstallerRouter。
入口只做分发；ROM 行为留在现有 Hook 与合同中，不为了统一外观迁移所有 Legacy Hook。

系统界面在 `CentralSurfacesImpl.start` 成功后注册首页重启接收器。仅启用桌面手势时无需安装 `SystemUIApplication.onCreate` 或替换资源。重启、活动预览和蓝牙查询要求模块签名权限，宿主动作与蓝牙查询结果要求 `android.permission.STATUS_BAR`。媒体应用仅能通过独立入口通知暂停时间。接收器由 `ModuleHelper` 按进程内的键管理，替换失败时保留原实例。

## 功能身份与安装

开启系统界面功能时，先检查上次启动时间。10 秒内异常重启只保留首页重启接收器，不写回时间。首页主动重启会清除标记。未来时间和空值均不触发保护。控制中心、音量及手势共用 `PluginInstance$Factory.getClassLoader(ApplicationInfo, ClassLoader)`，仅处理 `miui.systemui.plugin`，按返回的加载器实例去重。MIUI 14 的网格复用宿主分页与磁贴，先准备缺页，再调整布局。

Catalog 路径为 `FeatureDispatcher → FeatureInstallRegistry → FeatureSpec`。
稳定身份为 canonical feature id；别名只用于查找。安装键为进程身份、canonical id 与
ClassLoader 的对象身份，不能跨 ClassLoader 共用安装状态。

Registry 先核对进程与阶段，再检查既有状态和条件。通过后原子占用 `INSTALLING`，兼容探测与安装完成前不释放占用。
条件未启用、进程不匹配或阶段错误不安装；兼容探测失败可重试；已经产生 Hook 的部分失败、
无法证明无副作用的 installer 异常进入终端失败。明确无 Hook 副作用的失败仍可返回
`FailedTransient`。成功与部分失败的 Hook 计数由同一转换函数解释。

`HookTargetResolver` 属于各 `FeatureRuntime` 的 ClassLoader；按需、安全发布，
冷路径缓存访问串行化且有界。方法与构造器按参数类型的 Class 实例区分重载。`HookInstaller.withSession` 在当前线程内绑定选中的
variant，`finally` 清除会话，避免 probe 与实际 installer 选择不同目标。

## 设置界面

设置进程用 Fragment 返回栈承载 Compose。各页的 ComposeView 随 viewLifecycleOwner 销毁，返回时重新绑定当前偏好。顶栏、目录、详情、选择器、排序和编辑界面共用主题。宿主 Hook 不持有设置对象，也不加载 Compose。

- 设置窗口由 [MainActivity](app/src/main/java/tv/withaibuild/customiuizer/MainActivity.kt) 的 Fragment 容器统一处理系统栏和屏幕开孔，按四边最大占用量留白。页面仅接收剩余的输入法区域，切页时新旧视图共用同一安全区。首页管理语言、重启与备份，子页保留返回或编辑确认。
- 首页通过系统文档选择器读写备份。文件操作归属当前首页的 ViewModel，使用应用上下文在后台执行。恢复先限长读取并关闭文件，再解码、迁移旧键、校验 XML 定义的存储类型和清理失效应用选择。恢复与重置在同一次提交中写入语言同步标记，写入失败时回滚。提交成功后同步两个桌面入口和自动旋转磁贴，部分失败时提示检查。确认结果后按系统语言服务的实际变化刷新页面。
- 应用选择器用 FragmentManager 在参数中保存调用页身份，重建后仍向原页面回传应用和用户。活动选择器经应用选择页返回编辑页。外部快捷方式由 Activity Result API 接收，编辑页只在确认时保存草稿。
- [页面路由](app/src/main/java/tv/withaibuild/customiuizer/SettingsPages.kt)定义系统、桌面、控制、杂项四个入口和详情工厂。目录只增加一层用途分组，单独的控制项紧邻所属功能。没有可见内容的组不显示标题。独立小标题管到下一个分组，带子项的分组止于最后一个子项。组内说明紧跟所属选项，不单独分卡。页面拆分需有独立设置任务或已有控制器支撑。
- XML 声明键、类型、默认值、依赖和层次。AndroidX Preference 处理持久化、变更回调和可见性，Compose 根据可见行绘制，不创建第二套偏好存储。列表观察者跟随组合释放。滑杆预览在取消时恢复，确认后写入。
- [索引生成器](tools/generate_settings.py)从同一批 XML 和详情入口生成资源引用。首次展开搜索按当前语言解析显示文本，标题、路径和别名共同匹配全部关键词，完整标题优先。列表显式指定 `searchKeywords` 时，索引同时收录 `arrays.xml` 里引用的本地化选项名，排除存储值。搜索结果与目录共用页面工厂，进入后按键定位。增加设置需同步检查入口、可见性、旧值及搜索跳转。
- 应用清单按来源加载，沿用包名、组件和用户编号区分分身。只在初次展示时将已选项提前，用户修改选择时保留滚动位置。网络接收器在页面暂停时注销，选择器后台任务随视图取消。

## 偏好与所有权

`PreferenceBootstrap` 先注册监听器，再读取一次完整快照。监听器注册失败会尝试撤销，读取失败则复用已注册的监听器。入口在首次失败时立即重试一次，每个进程最多尝试三次。监听就绪后的空快照有效。未就绪时不占用安装机会。

`PrefMap` 发布时去掉存储前缀并冻结字符串集合。按键读取接受短键和存储键，`asMap()` 返回不可变的短键快照。单键同值写入或删除不存在的键时复用当前快照。全量通知仅派发新增、修改和删除的键。观察者继续收到带 `pref_key_` 前缀的存储键。偏好变化不重置安装状态。

`ModuleHelper` 的 Receiver 注册在框架注册成功后替换旧所有者；注册后抛错会回滚新注册，
保留旧注册。释放失败进入现有有界 stale 队列。owned Receiver 不允许注册结果落到已移除的桶。
Observer、View 和短生命周期 controller 保持原有 owner / 弱引用 / 释放规则。

普通异常局部隔离；`RuntimeFatality.throwIfFatal` 传播致命错误及其包装原因。
不静态强持有 Activity、View 或短生命周期 controller。

设置端 `XposedServiceManager` 由 Application 初始化一次，统一持有 Service 和本地偏好监听。
同步在单个串行 worker 上合并请求，空闲线程自动退出；不随 Activity 重建注册或释放。
连接按对象身份交接，旧连接死亡不清除新连接；失败提交的写入和删除保留待确认状态，
不把 SDK 内存缓存等同于框架持久化，也不循环重试。动态应用沿用 `PreferenceLoadRegistry`
的四组开关与选择键，仅对已启用、未授权的包发起 API 102 作用域请求。

## API 102 原生安装

`XposedHelpers` 的同一原生安装函数处理方法和构造器，统一 priority、`PASSTHROUGH`、handle
及 unhook。`HookerClassHelper` 的 before 和 after 共享一次调用的状态，按需复制可写参数。保留提前返回、异常恢复和致命异常传播。固定 ID 只用于 `application.attach` 与 `systemui.application.create`；
对应 API 33 签名已由 xaga framework / SystemUI 验证。ID 赋值失败不安装，安装绝不重试；
回读失败仅影响诊断，保留 handle。ID 不取代入口原子占用，也不扩展到无交接设计的业务 Hook。

不启用热重载、显式 `replaceHook` 或 detach。Service SDK 随 APK 打包，Hook API 保持
`compileOnly`；R8 验证两者的设置进程类加载边界。

## 运行时成本

依赖就绪后在所属 ClassLoader 准备稳定成员，避免预加载阻塞首帧。按需求激活，停用与替换时由所有者停止工作。相关输入变化时增量更新，保留业务事件、原调用次数、回调时序和参数改写。

热路径只读预计算的不可变或原子状态。反射、DexKit、磁盘 I/O、同步 Binder 与兼容探测留在冷路径。避免重复解析、临时集合链和日志洪泛。缓存有界并按 ClassLoader 隔离。同一进程内的系统界面和插件可能使用相同的数值 ID。`ResourceHooks` 按资源实例复核缓存，弱引用不延长实例寿命。磁贴列表从本次资源读取的原值追加，保留各自顺序。设备性能判断需要对应场景的测量。

平台与证据见 [COMPATIBILITY](COMPATIBILITY.md)，工具链见 [开发与构建](docs/DEVELOPMENT.md)。
