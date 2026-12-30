# A13 / A14 功能与证据边界

A13 面向 MIUI 14 / Android 13，HyperOS 1 / Android 13 为实验兼容。
Android 14+ 与灵动额头 / Dynamic Island 明确不进入 A13。

已有 A13 功能先核对 MonwF/customiuizer 的用户意图和 A13 历史工作实现，再参考 A14。
全新 A14 功能以其用户可见合约为产品参考，A13 目标仍需独立证明。
FEATURE PARITY != CODE PARITY；禁止整文件盲拷或混用 ROM target。

## 分类与移植记录

- `UPSTREAM_EXACT`：保持 A13 上游原实现语义。
- `UPSTREAM_INTENT_EQUIVALENT`：实现不同，保持上游用户意图。
- `A13_COMPAT_VARIANT`：由 A13 API、ROM ABI 或生命周期差异要求的变体。
- `SEMANTIC_DRIFT`：语义已偏离，应说明或修正。
- `A14_NEW_FEATURE`：新功能，单独证明 A13 可用性。
- `DEAD_UPSTREAM_PATH`：A13 目标中不存在的上游路径。

移植只记录功能、固定 A14 来源 SHA、A13 状态、平台差异与证据。
审查 Android 13 API、MIUI 14 ABI、HyperOS 1 / Android 13 样本、进程 / ClassLoader、
生命周期、资源 / preference 映射、失败语义。缺少 ROM 或设备证据的高风险变更保持 HOLD。

## 已采用的参考

| 范围 | 分类与 A13 结论 |
| --- | --- |
| 闹钟与网络图标 | `A13_COMPAT_VARIANT`。参照 [A14 的闹钟用户隔离](https://github.com/thetvplus/customiuizer-a14/blob/9ebc06c85a1916ae05186561c65eda9893714d99/app/src/main/java/tv/withaibuild/customiuizer/mods/Various.kt)与 [Wi-Fi 更新入口](https://github.com/thetvplus/customiuizer-a14/blob/9ebc06c85a1916ae05186561c65eda9893714d99/app/src/main/java/tv/withaibuild/customiuizer/mods/StatusBarWifiHooks.kt)。A13 读取格式化的本地闹钟，保留两侧原生可见性回调，兼容仅在显隐变化时刷新数字的 Wi-Fi 视图。[ROM 证据](rom-intelligence/A13_SAMPLES.md#闹钟和状态栏图标) |
| 可信网络与设备 | `UPSTREAM_INTENT_EQUIVALENT`。参考 [A14 开发分支的权限处理与按地址移除](https://github.com/thetvplus/customiuizer-a14/commit/f04a14471d0f198c3598873a922b2f9894681d96)。A13 有已保存项时直接打开列表，无权限时仅可移除。对照 [A14 开发分支的 Wi-Fi 后台读取](https://github.com/thetvplus/customiuizer-a14/commit/19261a2ce2165fbc98df0d8ab06f111291f68d6c)，A13 在设置页串行读取当前连接和扫描结果，退出页面时取消请求。可信 Wi-Fi 按 BSSID 匹配。蓝牙列表参照 [A14 的后台读取](https://github.com/thetvplus/customiuizer-a14/commit/4380f1ee7bedfa4eb583fa567a3ddbe1280576df)和[按地址筛选](https://github.com/thetvplus/customiuizer-a14/commit/7e645c7692dfa641b38757a6ab4e634641dff43f)。沿用 A13 的广播权限和存储格式，仍要求已选设备配对且已连接。[样本与验证](rom-intelligence/A13_SAMPLES.md#可信网络与设备) |
| 时间和网速单位 | `A13_COMPAT_VARIANT`。对照 [A14 开发分支的单位修正](https://github.com/thetvplus/customiuizer-a14/commit/20d4c192032c3aa0344e3c494a2e5907692a433a)。A13 修正日语毫秒，慢速阈值沿用各语言的数值格式。状态栏按 MIUI 14 的字符串和 HyperOS 1 的双元素数组分别处理。[网速调用链](rom-intelligence/A13_SAMPLES.md#状态栏网速) |
| 状态栏设备读数 | `A13_COMPAT_VARIANT`。对照 [A14 主线的缺失读数处理](https://github.com/thetvplus/customiuizer-a14/blob/ed7642a64db2a2746707c7744b654eba4813d58a/app/src/main/java/tv/withaibuild/customiuizer/mods/utils/DeviceInfoFormatter.kt)。A13 保留原有显示选项，复用固定缓冲区并分别重试电池和温度文件。[采样和充电状态](rom-intelligence/A13_SAMPLES.md#状态栏设备读数) |
| 双排状态栏 | `A13_COMPAT_VARIANT`。参照 [A14 主线的时钟与通知布局](https://github.com/thetvplus/customiuizer-a14/blob/ed7642a64db2a2746707c7744b654eba4813d58a/app/src/main/java/tv/withaibuild/customiuizer/mods/SystemUIStatusBarHooks.kt#L943-L1045)，保留 A13 的跨行时钟、开孔比例和两个通知父容器。HyperOS 1 的系统图标镜像跟随双排容器。[样本差异](rom-intelligence/A13_SAMPLES.md#双排状态栏) |
| 状态栏图标位置 | `A13_COMPAT_VARIANT`。参考 [A14 主线的信号排序](https://github.com/thetvplus/customiuizer-a14/blob/ed7642a64db2a2746707c7744b654eba4813d58a/app/src/main/java/tv/withaibuild/customiuizer/mods/SystemUIStatusBarHooks.kt#L1554-L1585)，按实际传入的槽位交换。A13 按 MIUI 14 左侧控制器的成员和槽位转交选定图标，双排信号沿用普通控制器入口。[样本差异](rom-intelligence/A13_SAMPLES.md#状态栏图标位置) |
| 通知取色 | `A13_COMPAT_VARIANT`。参考 [A14 的通知配色与宿主重置](https://github.com/thetvplus/customiuizer-a14/blob/9ebc06c85a1916ae05186561c65eda9893714d99/app/src/main/java/tv/withaibuild/customiuizer/mods/SystemColorizeNotificationHooks.kt)。A13 用包名、用户编号顺序取图标，保留 List 色阶与三个原生内容入口。[ROM 证据](rom-intelligence/A13_SAMPLES.md#通知取色与复用) |
| 熄屏按键与指纹反馈 | `A13_COMPAT_VARIANT`。参考 [A14 的按键归属与手电筒回收](https://github.com/thetvplus/customiuizer-a14/blob/6cb502c24f56ad1477082be78942df65da5e4508/app/src/main/java/tv/withaibuild/customiuizer/mods/Controls.kt)。A13 按单参数亮屏回调取消长按，指纹反馈按客户端区分，保留人脸的原生行为。[样本和实机复核](rom-intelligence/A13_SAMPLES.md#熄屏按键与指纹反馈) |
| 全局动作 | `A13_COMPAT_VARIANT`。参考 [A14 的定位开关与动作分发](https://github.com/thetvplus/customiuizer-a14/blob/6cb502c24f56ad1477082be78942df65da5e4508/app/src/main/java/tv/withaibuild/customiuizer/mods/GlobalActions.kt)。A13 由系统在分发广播时校验发送权限，定位沿用原生控制器，强制关闭按宿主方法签名选择入口。[宿主证据](rom-intelligence/A13_SAMPLES.md#全局动作) |
| 无线开关 | `A13_COMPAT_VARIANT`。对照 [A14 开发分支的无线请求](https://github.com/thetvplus/customiuizer-a14/commit/98a50f9bccacb8d56054ad6d2fd7f15f76ed53da)和[定位与热点反馈](https://github.com/thetvplus/customiuizer-a14/commit/eb8efb26bedece09bc76e97265ad89ae5e16e709)。A13 保留原广播权限与动作编号。系统服务在后台串行切换 Wi-Fi、蓝牙、NFC 和移动数据。系统界面通过原生方法判断热点是否可切换，并处理定位请求被拒绝的情况。[六套样本](rom-intelligence/A13_SAMPLES.md#全局动作) |
| 显示与声音开关 | `A13_COMPAT_VARIANT`。对照 A14 开发分支的[自动亮度](https://github.com/thetvplus/customiuizer-a14/commit/70b0ecec7348c7a5b3c61d15486a535462c4714a)、[旋转锁定](https://github.com/thetvplus/customiuizer-a14/commit/c5101bb20dedab4d484335d73aae7ab2cc002f36)和[铃声模式](https://github.com/thetvplus/customiuizer-a14/commit/79d35290e5c4ecd12571f4d8982009d5932fb22e)。A13 只有两份 HyperOS 1 样本提供自动亮度控制器。亮度与颜色反转按前台用户读写，旋转锁定交给窗口服务，铃声切换后核对实际模式。[六套样本](rom-intelligence/A13_SAMPLES.md#全局动作) |
| 5G、刷新频率和磁贴振动 | `A13_COMPAT_VARIANT`。参考 [A14 开发分支的磁贴安装与回滚](https://github.com/thetvplus/customiuizer-a14/commit/4e5e1a2a6f3d5d35b5cd95e4265c08cac562ca40)。A13 由原厂工厂负责初始化，按实例管理监听，在公共点击入口处理振动。系统界面与插件各自保留原生磁贴列表。[ROM 证据](rom-intelligence/A13_SAMPLES.md#磁贴与键盘返回图标) |
| 键盘返回图标 | `UPSTREAM_INTENT_EQUIVALENT`。保留 A13 旧设置键，只补国行手势导航提前返回时缺失的图标更新。国际版继续使用宿主逻辑。[ROM 证据](rom-intelligence/A13_SAMPLES.md#磁贴与键盘返回图标) |
| 导航栏附加按键 | `A13_COMPAT_VARIANT`。沿用 A13 的横竖容器和旋转顺序，参考 [A14 的按键变色处理](https://github.com/thetvplus/customiuizer-a14/blob/9ebc06c85a1916ae05186561c65eda9893714d99/app/src/main/java/tv/withaibuild/customiuizer/mods/Controls.kt)，只在跨越深浅阈值时更换图标。[ROM 证据](rom-intelligence/A13_SAMPLES.md#导航栏附加按键) |
| 构建与 API 102 安装 | 工程参考 [A14 工具链](https://github.com/thetvplus/customiuizer-a14/tree/9feacdc6736de98232958ea24b8f722cfb3eff85) 与 [API 102 迁移](https://github.com/thetvplus/customiuizer-a14/tree/cb89042b0ff9e7ce1e9a8efe31ee696fa0694e06)。A13 入口、作用域与回调合同见 [架构](../ARCHITECTURE.md)。 |
| 系统与应用 Hook | 来电过滤、通知渠道、熄屏动画、Toast、焦点及安全中心电池温度为 `A13_COMPAT_VARIANT`。按应用振动、即时音量、Dock 取消及滑杆保持 `UPSTREAM_INTENT_EQUIVALENT`。振幅 / 定时调整为 `DEAD_UPSTREAM_PATH`，限两份 services 样本，旧备份仍兼容。 |
| 安全中心应用排序与详情 | `A13_COMPAT_VARIANT`。对照 A14 主线的[初始排序](https://github.com/thetvplus/customiuizer-a14/blob/ed7642a64db2a2746707c7744b654eba4813d58a/app/src/main/java/tv/withaibuild/customiuizer/mods/Various.kt)和[详情页](https://github.com/thetvplus/customiuizer-a14/blob/ed7642a64db2a2746707c7744b654eba4813d58a/app/src/main/java/tv/withaibuild/customiuizer/mods/AppInformationHooks.kt)，保留 A13 旧版列表入口。页面重建时沿用已保存的排序。仅处理当前页面由模块添加、包名与用户均匹配的操作。应用状态控制直接绑定菜单项，确认时复核 UID 和启用状态，小米与 POCO 桌面均保留系统保护。[ROM 证据](rom-intelligence/A13_SAMPLES.md#安全中心应用排序与详情) |
| 点击通知时以小窗打开 | `A13_COMPAT_VARIANT`。参考 [A14 的点击范围](https://github.com/thetvplus/customiuizer-a14/tree/9ebc06c85a1916ae05186561c65eda9893714d99/app/src/main/java/tv/withaibuild/customiuizer/mods/NotificationClickOptionsHook.kt)。A13 在七参 `startNotificationIntent` 内补充宿主的小窗选项。锁屏、跨用户、全屏和非 Activity 通知沿用系统处理。两份 A13 样本的代发包名由 `ExpandedNotification` 提供。[ROM 证据](rom-intelligence/A13_SAMPLES.md#点击通知时以小窗打开) |
| 状态栏高度 | `A13_COMPAT_VARIANT`。参考 [A14 状态栏高度](https://github.com/thetvplus/customiuizer-a14/tree/06ba61e7040b4f275af9c678c82fa62793acaadf/app/src/main/java/tv/withaibuild/customiuizer/mods/statusbarheight) 对齐可见栏与系统窗口几何的行为。A13 以自己的 DisplayPolicy ABI 更新系统窗口配置，复用原生实时 Insets 链。保留 19 默认值和 20–80 dp，重启设备应用。[ROM 证据](rom-intelligence/A13_SAMPLES.md#状态栏窗口与系统高度) |
| 设置与搜索 | `A13_COMPAT_VARIANT`。参考 [A14 设置生成与 Compose](https://github.com/thetvplus/customiuizer-a14/tree/9ebc06c85a1916ae05186561c65eda9893714d99/app)，偏好定义由 Compose 展示，搜索索引从 XML 与页面路由生成。保留四个首页入口、旧偏好、Fragment 返回栈和 A13 详情控制器。首页管理语言和重启。各级设置共用窗口安全区，详情分组与搜索路径同源。应用分组、选择与编辑页沿用 A13 的用户编号、快捷方式结果与 SystemUI 广播。宿主不加载 Compose。 |
| DexSQL 与发行 | 参考[同版 A14 工具](https://github.com/thetvplus/customiuizer-a14/tree/29b42e6e63a2a53339761a38d7b79efeaedf58fc/tools)的离线查询与发布分工。使用独立的 Android 13 样本、查询、包名、证书与版本序列。 |
| 电源菜单与双排信号 | `A13_COMPAT_VARIANT`。保留 A13 MAML 和目标 SystemUI 视图链。样本与未确认的目标见 [ROM 记录](rom-intelligence/A13_SAMPLES.md)。 |
| 工程治理 | 参考 [A14 当时主线](https://github.com/thetvplus/customiuizer-a14/tree/87118e5d76833ae43a239b5832b0194ec014649f) 的工程判断、只读 Review 和按影响选测。运行时与正式发行边界由 A13 维护。 |

旧的逐阶段论证可追溯至固定提交的 [核心维护](https://github.com/thetvplus/customiuizer-a13/blob/78fe48b3ea1f7fa8637215a26025ff464ad25708/docs/A13_CORE_MAINTENANCE.md) 和 [RC 记录](https://github.com/thetvplus/customiuizer-a13/blob/78fe48b3ea1f7fa8637215a26025ff464ad25708/docs/A13_RC.md)。

## A14 功能的 A13 合同

| 位置 | 分类 | A13 所有者与回退 |
| --- | --- | --- |
| 系统 → 其他 → VPN 自动开关 | A14_NEW_FEATURE | 参考 [A14 网络规则开发分支](https://github.com/thetvplus/customiuizer-a14/tree/60a35464f9d47c4d7443b13703ff931c34d390e5/app/src/main/java/tv/withaibuild/customiuizer/mods/vpn)。A13 在系统 VPN 服务就绪后绑定其原生实例。应用、来源、网络规则与断开延迟由 XML 和 PrefMap 提供。网络类型判断不读取名称，单独选择 Wi-Fi 时按系统回调匹配。名称或所需的接入点地址不可读时等待。仅在设置页主动添加当前网络时申请前台精确位置。首次启用需重启设备。[ROM 检查与待验项](rom-intelligence/A13_SAMPLES.md#vpn-自动开关) |
| 系统 → 状态栏 → 电量图标样式 → Duo | A13_COMPAT_VARIANT | SystemUI 复用电量、网络、耳机状态和原生图标生命周期。MIUI 14 的蓝牙状态从 `updateConnected` 和 `updateActive` 读取，有线独立走 `updateHeadsetPlug`。可选提示不可用时保留电量和网络。 |
| 桌面布局 → iOS Dock | A13_COMPAT_VARIANT | 由 MIUI Home 的 HotSeats 管理图标范围、全宽背景和编辑态。原生模糊不可用时退回半透明面板。 |
| 系统 → 最近任务 → 隐藏最近 | A13_COMPAT_VARIANT | 对照 [A14 主线](https://github.com/thetvplus/customiuizer-a14/blob/ed7642a64db2a2746707c7744b654eba4813d58a/app/src/main/java/tv/withaibuild/customiuizer/mods/Launcher.kt#L254-L267)，A13 保留主任务匹配，顶部活动缺失时使用基础 Intent 的组件。[桌面样本](rom-intelligence/A13_SAMPLES.md#最近任务列表过滤)仅作线索。 |
| 系统 → 最近任务 → iOS Deck | A13_COMPAT_VARIANT | 最近任务须设为横向排列，重启桌面后生效。使用 MIUI 14 的 TaskViewTransform。保留原生滑动和任务操作，纵向布局不变。 |
| 系统 → 截图 → 截图配置 | A13_COMPAT_VARIANT | 对照 [A14 r2612.10](https://github.com/thetvplus/customiuizer-a14/commit/9ebc06c85a1916ae05186561c65eda9893714d99) 的截图格式和质量修复。xaga 的 MIUIScreenshot 10400034 通过 v3 校验，DEX 头摘要不匹配，目录工具仍拒绝输入。单独用 [DexSQL](../tools/dexsql/screenshot_candidates.sql) 定位 `x0.e$a.a`，保存方法同步对传入的位图执行 `compress`。仅在匹配保存方法时成组安装，关闭时沿用系统保存行为。veux 的 10400113 未通过签名校验，不能证明设备兼容。 |
| 系统 → 状态栏 → 手势控制 | A13_COMPAT_VARIANT | 由状态栏和控制中心各自处理手势。亮度预览与松手提交使用同一显示器，取消或回到原值时清除预览。音量和点按不查亮度控制器。 |
| 显示亮度百分比、显示音量百分比 | A13_COMPAT_VARIANT | 参考 [A14 的百分比显示](https://github.com/thetvplus/customiuizer-a14/blob/ed7642a64db2a2746707c7744b654eba4813d58a/app/src/main/java/tv/withaibuild/customiuizer/mods/SystemUIControlCenterHooks.kt)。A13 在通知栏镜像显示后读取原滑杆，控制中心使用起始值。音量面板按当前音频流读取级别，拖动期间优先显示所调滑杆。[样本与待验项](rom-intelligence/A13_SAMPLES.md#亮度和音量百分比) |
| 系统 → 声音 → iOS 音量 | A13_COMPAT_VARIANT | 默认沿用侧边条。中央音量框（iOS 12）参考 [A14 的定位与原生交互](https://github.com/thetvplus/customiuizer-a14/tree/9ebc06c85a1916ae05186561c65eda9893714d99/app/src/main/java/tv/withaibuild/customiuizer/mods/volume)。MIUI 14 直接使用原生音量列和滑杆，缺少独立进度视图时也可工作。多个可见音量列、展开或宿主结构不匹配时保留原生面板。 |

这些功能独立关闭。[A13 宿主证据](rom-intelligence/A13_SAMPLES.md#外观与截图的宿主入口)记录方法声明、写入和重载路径。xaga、fuxi 两个 MIUI 14 样本的 SystemUI、桌面与控制中心插件已核对实际类和方法。静态结果不替代设备上的触摸、动画与生命周期验收。

xaga 与 fuxi 的 SystemUI、MIUI Home、MIUISystemUIPlugin、MIUIScreenshot 以及 fuxi 的安全中心均通过 APK v3 签名验证，证书 SHA-256 为 `c9009d01ebf9f5d0302bc71b2fe9aa9a47a432bba17308a3111b75d7b2149025`。两台设备的桌面、插件、截图及 fuxi 的安全中心 DEX 头摘要不匹配，单独检查签名覆盖的类定义与调用。原始 DexSQL 目录检查仍拒绝摘要不符的输入。veux 样本三包未通过相同签名校验，不能据此推断 HyperOS 1 的运行行为。

A14 主线至 `9ebc06c8` 的截图保存、音乐频谱停帧、阿拉伯语数字、亮度延迟读取、备份覆盖、提示归属与自动化修复适用于本项目。A14 桌面分支至 `9a5fff6f` 的方向切换和小窗经验用于检查 MIUI 14 自有的布局与触摸路径。宿主差异使新版控制中心、NFC 和更新服务的行为不能直接类推。
