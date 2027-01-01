# A13 ROM 样本与兼容结论

原始 ROM 留在仓库外。以下结果限对应输入与成员，证据等级见 [COMPATIBILITY](../../COMPATIBILITY.md#证据等级)。

## 当前六套样本

均为 SDK 33，system、system_ext 和 product 构建号一致。每套检查十个核心宿主。SystemUI、Settings、services、miui-services 的主 DEX 与分卷全部通过。[索引工具](../../tools/dexsql/README.md#多-rom-索引) 的 `--strict` 可复查完整通过的范围。

| 样本 | 构建号 | 另外通过的宿主 | 通过的 DEX / 总数 |
| --- | --- | --- | --- |
| fuxi 国行 MIUI 14 | `V14.0.31.0.TMCCNXM` | 无 | 14 / 29 |
| xaga 国行 MIUI 14 | `V14.0.7.0.TLOCNXM` | 安全中心 | 17 / 29 |
| xaga 印度 MIUI 14 | `V14.0.10.0.TLOINXM` | 安全中心 | 18 / 30 |
| zeus 国行 MIUI 14 | `V14.0.18.0.TLBCNXM` | 安全中心 | 17 / 29 |
| veux 印尼 HyperOS 1 | `V816.0.10.0.TKCIDXM` | 截图、安全中心 | 20 / 31 |
| viva 印尼 HyperOS 1 | `V816.0.2.0.TGDIDXM` | 截图、安全中心 | 20 / 30 |

60 个原包的 ZIP CRC 全部通过。剩余 72 个 DEX 的文件长度和 Adler-32 一致，SHA-1 头摘要不匹配。涉及 framework、miui-framework、桌面、插件、四套 MIUI 14 的截图和 fuxi 的安全中心。该现象本身无法判定解包损坏或签名有效。

六套 SystemUI 均声明 `SystemUIApplication.onCreate()V`、`KeyguardPINView.onFinishInflate()V` 和 `View[][]` 类型的 `mViews`。实际主题布局仍须在运行时核对。

### 安全中心应用排序与详情

[维护查询](../../tools/dexsql/maintenance_targets.sql)中，两套 xaga、zeus、veux 和 viva 的安全中心通过 DEX 校验。fuxi 仅作线索。五套已校验样本的调用关系一致。

- `AppManagerMainActivity` 同时持有 `ManageFragment` 和 `AppFragment`。前者在 `onSaveInstanceState` 保存 `current_sory_type`，在 `onActivityCreated(Bundle)` 读取该键。初始排序只应用于尚未保存选择的列表。
- `AMAppInfomationActivity` 把 `am_app_pkgname` 和 `am_app_uid` 写入片段参数。`AMAppInformationFragment.onCreatePreferences` 从参数取得包名和用户，再查询 `PackageInfo`。添加信息行的方法名称随版本变化，均可定位到唯一的三个字符串参数、无返回值的实例方法。
- `ApplicationsDetailsActivity` 按 `package_name` 和 `miui.intent.extra.USER_ID` 读取应用，`initView` 填入 `PackageInfo`，`onResume` 更新 `ApplicationInfo`。两者各有一个实例字段。菜单项 2 的初始标题是 `app_manager_unstall_application`。通过 DexSQL 和 AAPT2 核对，宿主可将它改为启用、禁用、恢复出厂版本或清除即时应用数据。已有可用的同名开关时复用原生操作，保留其他菜单项。MIUIX 的 `MenuBuilder.performItemAction` 调用 `MenuItemImpl.invoke()`，先执行该项的点击监听，未消费时才分发至页面。

六套通过 DEX 校验的 services 与 miui-services 中，`PackageManagerService.setEnabledSettings` 把包名和目标启用状态传给 `canBeDisabled(String,int)`。`PackageManagerServiceImpl` 的 `MIUI_CORE_APPS` 包含小米桌面。A13 为小米和 POCO 桌面保留系统判断，应用状态控制只对当前用户、包名和 UID 一致的应用提供菜单项。

SDK 33 主机测试覆盖排序恢复、页面替换、同名原生条目、跨用户启动和禁用确认期间的状态变化。实机仍需核对应用列表旋转、详情页返回、分身应用启动和菜单刷新。

### 桌面、模糊与截图

[界面调用链查询](../../tools/dexsql/ui_rendering_contract.sql) 逐包核对上述六套 ROM 的 SystemUI、miui-services、桌面和截图，另查 veux 的 POCO 桌面。七个桌面包和六个截图包均通过 Android SDK 的 APK v3 校验。DEX 头摘要不符的结果仍标为 `CLUE_ONLY`，另用 `decode` 核对原包的调用顺序和分支。

| 路径 | 样本中的行为 |
| --- | --- |
| 通知栏与控制中心 | fuxi 的帧回调调用 `BlurUtils.applyBlur(ViewRootImpl, int, boolean)`。两套 xaga 和 zeus 调用 `BlurUtilsExt.applyBlurByRadius(View, int)`，两套 HyperOS 1 多一个布尔参数。控制中心分别落到 `applyBlurRatio` 或 `applyBlur`，面板切换和监听器仍使用原始进度。 |
| 返回手势 | 七个桌面包都在创建和配置变更时调用无参 `initScreenSizeAndDensity`。旋转时 `setSize` 复用默认宽度。竖屏分屏可能已占满整条边，底部窗口不参与侧边高度计算。 |
| 桌面动画与最近任务 | `getSpringForce(FFF)` 的第三参是刚度，`RectFSpringAnim.initAllAnimations` 另读六个字段。最近任务进入与手势复位有提前返回路径，完整模糊会异步提交进度。壁纸动画由 `animateWallpaperZoom` 更新状态并按需调用 `animateZoomOutTo`。 |
| 多窗口 | 六份 miui-services 均声明 `inResizeBlackList(String)`。桌面菜单先检查任务组合、跨设备流转和投屏，再调用包级浮窗判断。按住任务时需复测菜单状态与无障碍提示。 |
| 截图预览 | 显示、触摸和拖放共用超时，长截图引导独立计时。HyperOS 1 为每个预览初始化实例字段 `i.R`。四份 MIUI 14 样本仅提供线索，构造时会读回静态字段 `h0.G0`，可能沿用上次的 12 秒无障碍延时。 |

SDK 33 主机测试复现了截图预览共用静态时长时，关闭无障碍后仍沿用 12 秒的问题。只有静态时长为 12 秒、用户选择更短时长且确认无障碍已关闭时，才缩短这项延时。实机仍需复查同一进程内切换无障碍、连续截图和拖放后的超时重置。

六套相册共 19 个 DEX 通过校验。[相册目录查询](../../tools/dexsql/screenshot_candidates.sql)均在 `classes2.dex` 定位到静态字符串 `MIUIStorageConstants.DIRECTORY_SCREENSHOT_PATH`。默认值为 `DCIM/Screenshots`，`AlbumDataHelper` 直接读取，`GalleryContract$Album` 在类初始化时保存到数组。相册选项只接受 Pictures 和 DCIM，旧备份中的其他值保留原目录。实际写入时机和相册扫描仍待实机验证。

六套 SystemUI 均命中 `MiuiCollapsedStatusBarFragment.initMiuiViewsOnViewCreated(View)`、`NavigationBar.onInit()`、`NavigationBar.getView()` 和 `PipTaskOrganizer.onTaskAppeared(RunningTaskInfo, SurfaceControl)`。画中画均存在 `mLeash`、`mPipTransitionState` 以及事务工厂。六份 MIUIScreenshot 清单均声明 `READ_FRAME_BUFFER`。运行时仍需验证实际发送权限、连续截图、旋转重建、隐藏状态和画中画任务切换。

以上为静态取证。设备上还需核对手势热区、动画时长、模糊随进度变化及退出后恢复。

### 最近任务列表过滤

七份桌面包的 DEX 头摘要不符，以下[列表过滤调用链](../../tools/dexsql/launcher_appearance_contract.sql)仅作线索。`getRecentTasksForceIncludingTaskIdIfValid` 根据 `needRemoveTask` 的结果调用列表迭代器的 `remove`。单任务过滤先读 `topActivity`，缺失时再读 `baseIntent` 的组件。模块按主任务匹配应用，保留原生已过滤的结果与异常。SDK 33 主机测试覆盖了这两种组件来源和名单更新，设备上还需确认返回桌面、任务恢复和分屏组合。

### 浮动窗口记住状态

- 六套 [services](../../tools/dexsql/maintenance_targets.sql) 都声明了四参数的 `ActivityTaskSupervisor.startActivityFromRecents`，返回整数。模块在系统锁内用 `anyTaskForId(taskId, 1)` 查询应用。模式 2 可能提前恢复任务或改变父任务。`SafeActivityOptions.getOptions` 会检查权限并设置远程动画调用方信息，留给系统执行。两方分别提供启动参数时沿用系统合并结果。框架包的 DEX 头摘要不符，`ActivityManager.isStartResultSuccessful` 的 0 至 99 范围另用 Robolectric 的 SDK 33 框架字节码核对。此入口仅在系统返回成功时记录新的窗口状态或发送关闭最近任务的广播。
- 六套 services 的 `ActivityTaskManagerService.resizeTask` 先检查权限和任务能否调整尺寸，再调用 `Task.resize`。后者可在 `setBounds` 之后因 Activity 需要重建而返回 false。原调用正常返回后，模块核对当前浮窗模式和任务实际收到的边界，尺寸或缩放改变才保存。
- 六套 miui-services 的自动全屏请求可在启动动画前返回，也可通过 Handler 延后执行。`MiuiFreeFormGesturePointerEventListener` 从普通或迷你小窗进入全屏时，按实际传给 `startGestureAnimation` 或 `startContentAnimation` 的窗口栈保留记录。手动全屏和进入分屏共用完成回调。分屏路径 `resetStateBeforEnterSplit` 传入 true，保留记录。手动全屏经两参重载传入 false，清除对应应用的记录。
- 「记住状态」只恢复模块自己的记录，不注册额外的全屏广播接收器。六套 miui-framework 的 `getFreeformBlackList` 和云端读取方法都引用 `FREEFORM_BLACK_LIST`，因 DEX 头摘要不符仅作线索。黑名单由「禁用黑名单」单独控制。
- [七份桌面包](../../tools/dexsql/launcher_appearance_contract.sql)的相关解码仅作线索。`PerformLaunchAction.run` 同步进入桌面启动和转场逻辑。`TaskView.getActivityOptions(Launcher, boolean, boolean)` 分别选用桌面转场、任务卡片转场或自定义动画。仅对完整包名匹配的桌面转场切换到卡片分支。接收广播的容器在脱离窗口时释放，替换前的回调不再操作界面。
- 主机测试还覆盖记录损坏、同名前缀、嵌套启动、容器重新挂载、大小调整失败、分屏和两窗口交错转场。实机待验包括小窗启动、尺寸恢复、分屏和全屏切回、最近任务关闭时机和广播送达。POCO 仅作对照，保留小米桌面的安装范围。

### 停用通知中心亮度滑块

- 六套 SystemUI 的[调用链](../../tools/dexsql/maintenance_targets.sql)显示，通知中心、独立亮度对话框和镜像窗口共用滑块工厂。`BrightnessSliderView.dispatchTouchEvent` 先向镜像转发，再向子控件分发。仅拦截子控件触摸会漏掉镜像，按滑块类型全局拦截则会影响对话框。
- AAPT2 核对六套 `qs_content.xml`，滑块位于 `QSContent` 内的 `LinearLayout` 下，由 `MiuiQSContainer.addQSContent` 绑定。另一条路径由 `QSPanel` 直接添加滑块，并在添加和刷新资源时重写上下边距。隐藏模式在宿主完成这些操作后将高度和下边距归零，保留 2 dp 上边距。
- SDK 33 主机测试覆盖两种布局、独立对话框和内容重建。实机仍需核对旋转后间距、镜像触摸和对话框调节。

### 亮度和音量百分比

- 六套 SystemUI 的[亮度回调](../../tools/dexsql/maintenance_targets.sql)均显示，`BrightnessSliderController$2` 和 `MiuiBrightnessSlider$2` 在 `onStartTrackingTouch` 中先通知亮度变化，随后调用 `showMirror`。前者传三个参数，后者传五个。首次显示和后续更新读取对应滑杆的进度与上限。控制中心使用 `MiuiBrightnessController.onStart(I)`、`onChanged` 和 `onStop(I)`，首次拖动再读取 `GAMMA_SPACE_MAX`。
- 六套 SystemUI 均声明 `StreamState.level`、`levelMin` 和 `levelMax`。六份[音量插件](../../tools/dexsql/ios_volume_style_contract.sql)的 DEX 头摘要不一致，以下仅为线索。`showVolumeDialogH` 和 `onStateChangedH` 使用当前音频流，`dismissH` 可以提前返回，实际关闭由 `dismissDialog` 改写 `mShowing`。
- SDK 33 主机测试覆盖首次显示、音频流切换、拖动与动画交错、原生方法失败和旧窗口迟到回调。实机仍需验证两种通知栏滑杆、控制中心、展开音量面板、蓝牙切换及旋转重建。

## 历史取证范围

下文中的“四套”与未标地区的 xaga 指早期复核，xaga 为国行 `TLOCNXM`，veux 为印尼 `V816.0.9.0.TKCIDXM`。旧的分卷缺口只描述当时输入，不能套用到新解包。旧样本未覆盖 zeus、印度 xaga 或新版 veux 的运行时行为。

六套 miui-services 均引用 MiuiMultiWindowAdapter.getFreeformBlackList()、setFreeformBlackList(List) 和 MiuiMultiWindowUtils.isForceResizeable()。miui-framework 的云端方法签名仅作线索。运行时按完整签名解析小窗专用入口，跳过不匹配的重载，不拦截通用的 getListFromCloudData(List)。

## VPN 自动开关

[自动 VPN 查询](../../tools/dexsql/vpn_automation_contract.sql)分别核对[六套 SDK 33 样本](#当前六套样本)。`services.jar` 均有以下 `DEX_STATIC` 命中。应用和任务来自 `com.android.server.wm`，VPN 服务为 `com.android.server.VpnManagerService`，单用户连接由 `com.android.server.connectivity.Vpn` 持有。

- `SystemServer` 调用 `VpnManagerService.systemReady()`。服务持有 `mContext`、`mHandler`、`mVpns`、`mLockdownEnabled` 和 `mVpnProfileStore`。
- `ActivityRecord.setState(ActivityRecord.State, String)`、`RESUMED`、`getTask()`、`mState`、`packageName`、两侧的 `mUserId` 和任务的 `mTaskId` 均可定位。`ActivityTaskSupervisor.onRecentTaskRemoved` 调用 `Task.removedFromRecents()`。
- `Vpn.updateState(NetworkInfo.DetailedState, String)` 提供重查时机。可见 `mConnection`、`mVpnRunner`、`mPackage`、`mConfig`、`mNetworkInfo`、`mAlwaysOn`、`mLockdown` 和 `mUserId`。服务调用 `startLegacyVpn(VpnProfile, Network, LinkProperties)` 和 `prepare(String, String, int)`。六套样本中，`startLegacyVpnPrivileged` 都将类型 6 至 9 的系统配置交给 `startVpnProfilePrivileged`。在 `[Legacy VPN]` 分支，系统把配置键写入 `VpnConfig.user`，保存 `mVpnRunner` 后再启动它。

六套 `Settings.apk` 和 `services.jar` 均可静态确认系统配置的读写路径。`MiuiVpnSettings.onFragmentResult` 可调用 `LegacyVpnProfileStore.put/remove`，随后与 `onResume` 一样经 `initVpnPreferenceList` 重新加载列表。`VpnSettings.loadVpnProfiles` 按 `VPN_` 前缀列举和读取配置，再调用 `VpnProfile.decode`。服务端 `VpnProfileStore.list/get` 调用同一存储接口。模块返回设置页时重新查询，失败或超时停用旧选项，保留已保存的选择。

六套 `miui-services.jar` 的 `WindowProcessUtils.removeTaskLocked` 均向 `ActivityTaskSupervisor.removeTask` 传入移除最近任务的标志。`cleanUpRemovedTaskLocked` 根据该标志调用 `RecentTasks.remove`。该列表实际移除后经 `notifyTaskRemoved` 交给任务管理器。桌面和 POCO 桌面中的 `ProcessManagerWrapper.doSwapUPClean` 仅作线索，DEX 头摘要不一致。自动断开按系统侧的任务移除回调计时，不依赖桌面动画。

六套网络共享和 Wi-Fi APEX 中的 `service-connectivity.jar`、`service-wifi.jar` 均通过 DEX 检查。

- fuxi、xaga 国行和 zeus 使用 `com.android.server.ConnectivityService`，xaga 印度版、veux 和 viva 的类名前多一段 `android.net.connectivity.`。两种实现的 `callCallbackForRequest` 均调用 `createWithLocationInfoSanitizedIfNecessaryWhenParceled`，再由 `retrieveRequiredRedactions` 判断需隐藏的字段。仅按网络类型匹配时，模块不请求位置相关信息。
- 设置页添加当前网络走 `WifiServiceImpl.getConnectionInfo`。六套均可见 `enforceCanAccessScanResults` 和 `makeCopy` 调用。应用读取当前网络和系统服务接收网络回调是两条独立路径，不能用其中一条的返回值证明另一条也能获取名称。

`framework.jar` 中的用户查询和配置解码仅有头摘要不一致的线索。SDK 33 的 Robolectric 可验证网络类型、已提供或已隐藏的 SSID、同名接入点、切网和迟到回调。实机仍需核对首次重启、位置关闭时回调提供的字段、客户端后台启动、系统配置连接和手动接管。

## 全局动作

[无线开关查询](../../tools/dexsql/radio_actions.sql)覆盖[六套 Android 13 样本](#当前六套样本)。以下为通过 DEX 校验的静态证据。

- 六份 services 都声明了 `AccessibilityManagerService(Context)`。[系统界面查询](../../tools/dexsql/systemui_interactions.sql)在六份样本中都能定位 `CentralSurfacesImpl.start()`、`Dependency.get(Class)` 和定位磁贴调用的 `isLocationEnabled`、`setLocationEnabled`。
- 六份系统界面的 `classes2.dex` 均有定位和热点控制器的实现。定位控制器检查当前用户的限制，受限时返回 `false`。热点控制器的 `isHotspotReady` 只接受已关闭、已开启或失败状态。`isHotspotTransient` 还检查请求是否仍在等待。请求尚未结束时，再次调用 `setHotspotEnabled` 会直接返回。
- 六份 Wi-Fi 服务的 `setWifiEnabled` 都有拒绝分支。内部方法会调用 `handleWifiToggled`，并可向工作线程投递任务。蓝牙管理服务通过消息控制开关，fuxi、veux、zeus 的实现在 services，viva 和两份 xaga 的实现在蓝牙 APEX 的 `service-bluetooth.jar`。六份 NFC 应用的 `classes3.dex` 都通过 `EnableDisableTask.execute` 发起切换，系统界面的 `MiuiNfcTile.isNfcReady` 调用 `NfcAdapter.getAdapterState` 排除两个过渡状态。请求返回值不能证明开关已生效。
- 六份系统界面的 `DataUsageController` 按订阅创建 `TelephonyManager`。六份 TeleService 的 `ITelephony.Stub` 实现都有按订阅和原因读写移动数据的方法，viva 的类名已混淆。框架中默认订阅与数据订阅的取值差异因 DEX 头摘要不符仅作线索。米客 A13 在请求入队前记录默认数据卡，读取用户开关前和写入前分别核对，发现换卡就取消。
- 主机测试覆盖系统拒绝、缺少适配器、切换中重复操作、默认数据卡变动和接收器替换。实机仍需核对双卡切换、系统授权弹窗、飞行模式和热点限制，以及操作后的实际状态。

[显示与声音开关查询](../../tools/dexsql/system_toggles.sql)覆盖六套样本中通过 DEX 校验的 services、miui-services、系统界面和设置。

- 四份 MIUI 14 的 `AutoBrightnessTile` 按 `mCurrentUserId` 读写。两份 HyperOS 1 将操作交给 `AutoBrightnessController`。六份 `DisplayPowerControllerImpl` 都按当前用户读取自动亮度和颜色反转。六份设置的颜色反转页在存在效果冲突时，开启前设置屏幕效果 15，关闭后再解除。
- 六份 `MiuiRotationLockTile` 都向 `setRotationLockedAtAngle` 传入角度 `-1`。窗口服务检查权限后交给默认显示器，`DisplayRotation.freezeRotation(-1)` 使用当前角度。锁定状态来自当前用户的设置。
- 六份 `AudioService` 都检查勿扰权限。固定音量或单一音量设备可能忽略请求，无振动器时振动模式会转成静音。米客在这类设备上从静音直接切回响铃。
- 主机测试覆盖执行期间切换用户、拒绝写入、读回不符和颜色反转失败后的效果恢复。仍需实机核对多用户、旋转角度、屏幕效果和勿扰策略下的声音反馈。

窗口策略和发送权限也核对了上述六套样本。

- [窗口策略查询](../../tools/dexsql/maintenance_targets.sql)覆盖六份 `miui-services.jar`。`BaseMiuiPhoneWindowManager.initInternal` 首参均为 `Context`，`markShortcutTriggered()V` 和 `injectEvent(I)V` 一致。fuxi、zeus 和两份 xaga 为 `closeApp(Z)Z`，传入 `false`。veux、viva 为 `closeApp()Z`。只调用匹配的签名一次。
- 使用 AAPT2 核对六份系统界面、六份小米桌面和一份 POCO 桌面的 Manifest，均声明 `android.permission.STATUS_BAR`。静态声明不证明实机授权。验收时分别确认桌面和系统界面发送的动作可到达，并核对用户切换、蓝牙刷新和首页重启。

## 熄屏按键与指纹反馈

用 `maintenance_targets.sql` 分别检查窗口策略、系统服务和系统界面，再反汇编对应调用。

- xaga、fuxi、veux、viva 的 `MiuiPhoneWindowManager.interceptKeyBeforeQueueing(KeyEvent,int)` 从 `0x20000000` 读取可交互状态。基类使用 `startedWakingUp(I)V`、`postKeyLongPress(IZ)V` 和 `removeKeyLongPress(I)V`，菜单键 82 与最近任务键 187 共用长按分支。
- 手电筒控制器在 MIUI 14 的 `statusbar.policy` 和 HyperOS 1 的 `controlcenter.policy`。两者都读取 `miui.intent.extra.IS_ENABLE`，通过 `Settings.Global.torch_state` 回报灯态。抬起监听器传入 `com.android.systemui:PICK_UP`，系统服务保留来源包名和详情。未从框架分卷确认唤醒原因码，仅对已确认亮灯、来源和详情匹配且原因码为 0 的请求生效。
- 四套窗口策略的 `processBackFingerprintDpcenterEvent` 在电源键集成指纹时自行处理未录入和暂时锁定，保留原生亮屏提示。其他机型只在熄屏按下且宿主 `hasEnrolledFingerpirntForAuthentication()I` 明确返回未录入时拦截。该方法调用 `BiometricManager.canAuthenticate()`，不能单独区分只录入人脸的情况。
- xaga、fuxi、veux 的人脸和指纹客户端都调用 `AuthenticationClient.onAuthenticated(Identifier,boolean,ArrayList)`，错误振动共用 `AcquisitionClient.vibrateError()`。仅对指纹 AIDL 和 HIDL 客户端处理反馈。viva 的 `services.jar` 仅核对 `classes2.dex`，未覆盖这组声明。veux、viva 的系统界面仅核对 `classes.dex`。

实机复核短按、连按、组合键和亮屏取消，确认相机占用、手动开灯和抬起唤醒互不干扰。分别验证指纹成功与失败的振动、失败亮屏和人脸识别的原生反馈。

## viva 印尼 HyperOS 1

系统与 product 标识为 `V816.0.2.0.TGDIDXM`，mi_ext 对应 `OS1.0.2.0.TGDIDXM`。以下为静态证据。复查使用 [maintenance_targets.sql](../../tools/dexsql/maintenance_targets.sql)，先单独查询 `miui-services`。

- viva、veux 的 `MiuiFreeFormGestureController` 使用 `notifyFullScreenWindowModeStart`，fuxi、xaga 使用 `notifyFullScreenWidnowModeStart`。两参方法均转调三参实现。小窗「记住状态」接受任一名称，三参调用成功后才清除对应记录。
- 两份 HyperOS 的 `BaseMiuiPhoneWindowManager.interceptKeyBeforeQueueingInternal` 调用 `isEnableVolumeDownKeyLaunchCamera()Z`，MIUI 14 使用 `getVolumeKeyLaunchCamera()Z`。音量减双击经四参 `triggerFunction` 分发。保留整数相机模式和长按共用的动作查询。
- 截图命中 `n5.d$a.e` 的八参编码方法，安全中心命中 `BatteryFragment$d.handleMessage` 对弱引用 `a` 的读取。仅独立核验通过的 `services.jar!classes2.dex` 和 `MiuiSystemUI.apk!classes.dex` 分别确认显示策略与导航栏旋转入口。其他条目不推断缺失。
- 十个输入中，仅 `miui-services.jar` 通过整包 ZIP CRC 和 DEX 校验。六个 APK 均未通过 v3 完整性校验。桌面、插件、截图、安全中心共十个 DEX 与 veux 对应条目的 SHA-256 一致。桌面和插件的 DEX 头摘要仍不匹配。Settings 和两个 framework 没有可确认的 DEX。实机须复查两种双击手势、手动全屏及重开应用。

## fuxi 国行 MIUI 14

`V14.0.31.0.TMCCNXM` 的十个输入均通过 ZIP CRC。framework 的四个 DEX、miui-framework、桌面、插件、截图与安全中心的所有 DEX 均为 SHA-1 头摘要不匹配，Adler-32 通过。单 ROM 默认校验会拒绝这些输入。以下四个受影响的 APK 单独核对了 [v3 签名与证书](../A13_PARITY.md#a14-功能的-a13-合同) 后按原文件查询。两个 framework 的声明保持未知。

| 宿主 | DexSQL 静态核对 |
| --- | --- |
| SystemUI 202207140 | `classes.dex` 有 `SystemUIApplication.onCreate()V`，`classes2.dex` 有 `CentralSurfacesImpl.start()V`。解码 `PhoneStatusBarView.updateLayoutForCutout()V` 确认每次调用 `updateSafeInsets()V`，后者用绝对左右边距写入 `setPadding(IIII)V`，保留上下边距。Duo 从 `NetworkControllerImpl.mMobileSignalControllers` 读取卡槽，排除 `MiuiFiveGServiceClient` 的同名字段。网络状态字段由 `SignalIcon$State` 声明。 |
| 音量插件 131022900 | 插件的 `MiuiVolumeDialogImpl.updateColumnH(VolumeColumn)V` 和 `updateTempColumnH(ZZ)V` 在 `classes2.dex`。合成调用者的编号和 xaga 不同。Hook 按插件 ClassLoader 和目标签名安装。前者调用 `updateIconRes` 和 `updateColumnsSizeH`，切换音源后需重新读取宿主视图。 |
| MIUI Home 439076042 | `classes2.dex` 中 `HotSeats.updateContent()V` 和 `TaskViewTransform.applyToTaskView(TaskView, ArrayList, AnimationProps, boolean)V` 与 xaga 一致。解码 `TaskStackViewTouchHandler.findViewAtPoint(FF)` 确认调用 `getStackTasks`、`getChildViewForTask`、`getVisibility` 和 `isTouchPointInView`。 |
| 截图 10400033 | `classes.dex` 的 `com.miui.screenshot.x0.e$a.a` 包含与 xaga 相同的七参数保存重载，直接调用 `Bitmap.compress(CompressFormat, int, OutputStream)`。 |
| services、miui-services、Settings 33、安全中心 40000754 | 与 xaga 按完整描述符核对电话注册表、通知点击、渠道和维护查询，已查的声明与调用一致。通知渠道核对限 SystemUI 和 Settings，未补推 boot framework。 |

上述结果仅覆盖[查询清单](../../tools/dexsql/README.md#查询清单)中的相关入口。桌面布局、触摸、面板切换、蓝牙及双卡状态仍需设备验证。

## 外观与截图的宿主入口

以下为 xaga `V14.0.7.0.TLOCNXM` 的静态结果。SystemUI 的三个 DEX 通过目录校验。另用 Android SDK `apksigner verify --verbose --print-certs` 逐包核对四个 APK 的 v3 签名和同一[签名证书](../A13_PARITY.md#a14-功能的-a13-合同)，再直接查询已签名文件。Home、音量插件和截图的 DEX 头异常仍由目录工具拒绝。不能据此推断其他版本行为。

| 宿主与查询 | 核对位置及结果 |
| --- | --- |
| [SystemUI](../../tools/dexsql/duo_statusbar_contract.sql) | `classes2.dex` 中 `BluetoothControllerImpl.onActiveDeviceChanged(CachedBluetoothDevice, int)` 调用 `updateActive()` 写入 `mIsActive`。`updateConnected()` 写入连接状态并调用 `updateAudioProfile()`。有线耳机由 `MiuiPhoneStatusBarPolicy.updateHeadsetPlug(Intent)` 独立更新。 |
| [状态栏手势](../../tools/dexsql/maintenance_targets.sql) | `CentralSurfacesImpl.onTouchEvent` 和插件 `handleMotionEvent` 分别管理触摸。`ToggleSeekBar.onTouchEvent` 会自行启用滑杆，禁止触摸时需拦截输入。`classes.dex` 中 `MiuiBrightnessController.setBrightness(F)` 只预览，`lambda$onChanged$0` 从同一 `mDisplayId` 读取亮度，松手时调用 `DisplayManager.setBrightness(IF)` 或传 `NaN` 清除预览。[上游手势](https://github.com/MonwF/customiuizer/blob/421c16a0a6f2df759fb8078cfcb1dee456cbbe46/app/src/main/java/name/monwf/customiuizer/mods/SystemUI.java#L2914-L2949)同样在松手时提交。 |
| [音量插件](../../tools/dexsql/ios_volume_style_contract.sql) | `PluginManagerImpl.onReceive` 调用 `PluginInstance.clearClassLoader(String)`。`Factory.getClassLoader(ApplicationInfo, ClassLoader)` 返回的插件加载器可替换。`MiuiVolumeDialogImpl.updateColumnH(VolumeColumn)` 更新滑杆和展开态。 |
| [MIUI Home](../../tools/dexsql/launcher_appearance_contract.sql) | `classes2.dex` 的 `HotSeats.initContent` 和 `updateContentItemInfo` 都调用 `updateContent()`。`TaskViewTransform.applyToTaskView` 接收宿主的动画列表。`findViewAtPoint` 遍历 `getStackTasks()`，`getChildViewForTask` 按对象身份查找 `getTaskViews()` 中的卡片。`isIgnoredTask` 与原生命中判断使用同一忽略集合。`setTouchEnabled(false)` 移除点击监听。纵向算法把 `translationZ` 置零，拖动时按两端的变换插值。Dock 和横向 Deck 仅挂接目标类自身重写的布局方法。 |
| [截图](../../tools/dexsql/screenshot_candidates.sql) | `10400034` 的 `classes.dex` 内两个调用方指向同一 `x0.e$a.a` 保存方法。该方法以质量 100 调用 `Bitmap.compress`。JPEG 写入前包装输出流，其他格式使用传入的流或按 URI 打开。质量覆盖限定在同次保存的位图与格式，WebP 传入流时还要匹配流对象。 |

## 状态栏时钟位置

[时钟查询](../../tools/dexsql/maintenance_targets.sql)核对 xaga 的 5 个方法和 8 处字段访问。`PhoneStatusBarView.onFinishInflate` 把 `R.id.clock` 绑定到 `mClock`，子类额外保存 `mMiuiClock`。`updateLayoutForCutout` 调用 `updateSafeInsets` 后才有本次布局的水平边距。居中时把起止边距交给两侧容器，保留根视图的上下边距。

veux 的 `classes2.dex` 只能作线索。局部解码可见基类时钟，子类初始化未见 `mMiuiClock` 和左侧独立图标区的赋值。两份 `res/layout/status_bar.xml` 都能看到左侧容器、开孔占位和系统图标区的相邻关系。移动前核对父子关系，不匹配或已移动时保留原布局。

## 修复依据

- **来电不中断应用**：两份 services 都有 `TelephonyRegistry$Record.matchTelephonyCallbackEvent(I)Z`、
  `callingPackage:String`、`eventList:Set`，没有旧 `events:int`。两条通知路径都经此匹配器分发
  事件 6 / 36。按应用过滤这两个事件，不修改订阅集合；取消勾选或关闭功能后恢复原分发。
  安装两条 Hook 前核对 `callingPackage` 为 `String`、匹配器返回 `boolean`，ABI 不一致时保留原生来电行为。
  DexSQL 在两份 `services.jar` 的 `classes.dex` 均查到同一条 `AudioService.requestAudioFocus` 定义，
  客户端 ID 和调用包名分别位于从零开始的参数位置 4 和 5。这里只验证成员声明，音频焦点和来电的实机行为仍待验。
- **通知渠道设置**：xaga 的 `NotificationUtil.isHybrid(ExpandedNotification)Z` 位于
  `com.android.systemui.statusbar.notification`；旧的 `.miui.statusbar.notification` 路径不存在。
  `onClickInfoItem(Context, MenuItem)` 保留原回调时序。Settings Manifest 的公开 action
  `android.settings.CHANNEL_NOTIFICATION_SETTINGS` 指向导出的 `ChannelPanelActivity`，
  由 Settings 自己选完整渠道页面；`UserHandle.getUserHandleForUid` 从通知 UID 选择用户。
  小程序、默认渠道、无效身份和启动失败保留系统行为；启动成功后折叠失败不会重复打开。
- 老的 `VibratorService.doVibratorOn` 在两份 services 中均不存在。振幅调整已在集中维护中退役，
  移除唯一消费者和入口、保留历史偏好与备份，不用未经设备验证的新路径替代它；
  其他按应用振动功能继续保留。分类见 [A13_PARITY](../A13_PARITY.md)。

分类均为 `A13_COMPAT_VARIANT`，保留旧 preference key 和已有功能意图。
HyperOS 通知设置仍缺完整样本证据。历史维护与构建记录由 [A13_PARITY](../A13_PARITY.md) 链接到 Git。

## 双排信号与 Issue 14

**双排信号（#19）**。历史发布 APK 中，r13.12.2 有 96 个双排信号 drawable，r13.13.0 与 r13.14.1 为零。源码中 `DualRowSignalHook` 在精确成员和资源就绪后才合并。xaga `MiuiSystemUI.apk!classes2.dex` 中定义了以下成员。

```text
Lcom/android/systemui/statusbar/phone/StatusBarIconControllerImpl;->setMobileIcons(Ljava/lang/String;Ljava/util/List;)V
Lcom/android/systemui/statusbar/phone/MiuiDripLeftStatusBarIconControllerImpl;->setMobileIcons(Ljava/lang/String;Ljava/util/List;)V
Lcom/android/systemui/statusbar/StatusBarMobileView;->initViewState(Lcom/android/systemui/statusbar/phone/StatusBarSignalPolicy$MobileIconState;)V
Lcom/android/systemui/statusbar/StatusBarMobileView;->updateState(Lcom/android/systemui/statusbar/phone/StatusBarSignalPolicy$MobileIconState;)Z
Lcom/android/systemui/statusbar/StatusBarMobileView;->applyMobileState(Lcom/android/systemui/statusbar/phone/StatusBarSignalPolicy$MobileIconState;)V
Lcom/android/systemui/statusbar/StatusBarMobileView;->updateImageDrawable()V
Lcom/android/systemui/statusbar/StatusBarMobileView;->applyDarknessInternal()V
Lcom/android/systemui/statusbar/MiuiStatusBarIconViewHelper;->transformResId(IZZ)I
```

`initViewState` 和 `updateState` 把原生 `strengthId` 用作 drawable ID。两个控制器都反转输入列表，再由 holder 和 `StatusBarIconController$IconManager` 将状态交给 `applyMobileState`。该入口内部复制状态，且原生状态相等时可跳过更新。`onDarkChanged` 在颜色变化时调用 `updateImageDrawable` 重画原生图标。

A13 在控制器处复制两个状态，使用私有的可变列表。双排等级与原生资源 ID 分开，视图更新完成后绘制第二排。原生状态更新前恢复视图的 drawable 和可见性，以支持单卡、隐藏、飞行模式和漫游回退。本次复核的 veux SystemUI 三个 DEX 均通过完整性校验，已确认普通控制器和视图入口。实机图标绑定和双卡切换仍待验证。见[状态栏图标位置](#状态栏图标位置)。

**扩展电源菜单（#14）**。r13.14.1 资源表缺少过去存在的 `raw/extended_power_menu`。报告日志出现资源 ID 0 和原生电源菜单。xaga `MiuiSystemUI.apk!classes.dex` 的 `MiuiGlobalActions` 构造函数调用 `Lcom/miui/maml/util/ZipResourceLoader;-><init>(Ljava/lang/String;)V`，后者定义在 `classes2.dex`。`Lcom/android/systemui/plugins/PluginEnablerImpl;->isEnabled(Landroid/content/ComponentName;)Z` 定义在 `classes.dex`。veux 的有效 `classes.dex` 可确认这两个入口声明，调用和 ClassLoader 待验证。`ExtendedPowerMenuHook` 使用直接资源引用和完整文件检查，SystemUI 重建后的原生菜单交接仍待确认。

**安全中心（#14）**。两份样本的 `classes2.dex` 均定义 `Lcom/miui/appmanager/ApplicationsDetailsActivity;->initView()V`、`Lcom/miui/appmanager/ApplicationsDetailsActivity;->onClick(Landroid/view/View;)V`，供默认打开方式 Hook 绑定。应用状态控制见[安全中心应用排序与详情](#安全中心应用排序与详情)。`Lcom/miui/powercenter/BatteryFragment$d;->handleMessage(Landroid/os/Message;)V` 定义在 xaga `classes2.dex`、veux `classes3.dex`，调用原生 `Landroid/os/Handler;->handleMessage(Landroid/os/Message;)V`，xaga 的处理方法读取同类的 `a:WeakReference`。温度 Hook 只认本类声明的 `handleMessage(Message)` 和唯一弱引用，回调再次核对片段类型，缺少数字控件时保留原位置显示。报告的 11.1.6 的成员、类加载及菜单行为待对应 APK 或日志验证。

应用信息页在 xaga 8.0.4、veux 8.9.4 的 `classes2.dex` 中都由
`Lcom/miui/appmanager/fragment/AMAppInformationFragment;->onCreatePreferences(Landroid/os/Bundle;Ljava/lang/String;)V`
初始化本 Fragment 的偏好和 `PackageInfo`。同类的 `onPreferenceTreeClick(Landroidx/preference/Preference;)Z` 处理点击。
xaga 的 `c0()V` 调用 `b0(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V` 添加行，veux 用相同签名的 `h0()` → `g0(...)`。
A13 绑定实际 Fragment 的生命周期、唯一签名和当前 Activity，不按混淆名猜测。11.1.6 未出现在本地两份样本中。

**锁屏可视化（#14）**。xaga 有 CentralSurfaces、KeyguardStateController 和 NotificationMediaManager 对应入口。源码复用当前面板视图，替换面板时移除旧视图。仅允许控制器模式下，无活动会话则跳过音频服务查询。报告设备的失效点仍待定位。

历史日志仅覆盖报告中的发布版本。候选版的宿主回调、显示与生命周期保持待验。

## 通知计时校准

浮动通知不自动隐藏属于 `A13_COMPAT_VARIANT`。MonwF 当前上游已无该入口，A13 初始源码通过旧的 `HeadsUpManager` 私有入口阻止计时关闭，本地主线仍沿用该目标，A14 当前实现已移除该设置。保留 A13 设置的原意和 preference key。

xaga `MiuiSystemUI.apk!classes2.dex` 的 `HeadsUpManagerPhone$HeadsUpEntryPhone.updateEntry(Z)V` 同步调用 `AlertingNotificationManager$AlertEntry.updateEntry(Z)V`。父类先更新最早移除时间和状态，再为非 sticky 条目提交自动关闭回调。显式移除可单独经 `removeAsSoonAsPossible()V` 调度。

A13 在手机浮动条目的更新成功后复用 `removeAutoRemovalCallbacks()V`，仅取消已绑定、非 Doze 条目的自动关闭回调。原生显式移除、通知更新和 Doze 计时照常执行。安装前解析所需 Field 和 Method，视图或成员缺失时保持原生行为。核对查询见 [maintenance_targets.sql](../../tools/dexsql/maintenance_targets.sql)。veux 对应 DEX 校验失败，实际行为待日志或设备验证。

## 前台状态与来电界面

[交互查询](../../tools/dexsql/systemui_interactions.sql)在六套 SystemUI 中均命中 `NetworkSpeedController.mBgHandler`、`MiuiActivityUtil.mTopActivity` 和 `StatusBarStateControllerImpl.mIsFullscreen`。前台包名在 `updateTopActivity` 后更新，全屏状态在 `setSystemBarAttributes` 后写入。首次非全屏状态也要覆盖前一进程留下的值。

除 xaga 印度版外，五套样本有目录工具能定位的 InCallUI。`InCallPresenter.answerIncomingCall(Context, int)` 调用四参数重载，末位布尔值决定是否进入显示分支。`startUi(InCallState)` 返回布尔值。仅在原生返回成功且状态是 `INCOMING` 时按配置补充显示。两处桌面判断沿用小米与 POCO 桌面的包名。不同桌面、横屏游戏和来电浮窗的实际表现仍待验证。

## 独立通知音量

[音频服务查询](../../tools/dexsql/maintenance_targets.sql)在六套 SDK 33 的 `services.jar` 上均命中 `updateStreamVolumeAlias(boolean, String)` 和 `shouldZenMuteStream(int)`。前者会重新选择静态音量映射表。veux 与 viva 的 `cacheParameters` 在处理独立通知音量时比较当前表和 `STREAM_VOLUME_ALIAS_VOICE` 的对象身份。模块只在更新成功且下标有效时就地调整系统音和通知音。

`muteRingerModeStreams` 调用 `shouldZenMuteStream`，后者读取通知管理器的勿扰模式和优先通知策略。模块仅对原生返回未静音的通知流补查优先模式。宿主抛出的异常保留原样。独立音量、来电与勿扰切换仍需实机验证。

## 桌面标题和音量窗口

以下为 fuxi、xaga 已签名 APK 的静态结果。veux 的 MiLauncherGlobal 和音量插件均未通过 v3 完整性校验，同名签名只作线索。

- [桌面标题](../../tools/dexsql/launcher_appearance_contract.sql)的三参 `ShortcutIcon.fromXml` 转调四参实现，后者返回实际使用的图标。`ItemIcon.mTitle` 的类型 `TitleTextView` 继承 `TextView`。阴影入口为 `WallpaperUtils.getIconTitleShadowColor()I`。
- `ShortcutInfo` 填充图标时调用 `getTitle(Context)`，构造唯一标识时传入空上下文。`onAddToDatabase` 读取 `mLabel` 写入 `label` 列。改名只替换应用的显示结果，按组件与用户匹配，刷新复用 `updateBuddyIconView(Launcher)`。
- [音量插件](../../tools/dexsql/ios_volume_style_contract.sql)的 `showH(I)` 可提前返回或延迟显示。`showVolumeDialogH(I)` 负责显示，`updateDialogWindowH(Z)` 负责遮罩和焦点。后者在展开且参数为假时读取展开配置。恢复默认值时只处理此前接管的窗口。
- xaga 的窗口构造器调用 `Util.isNotificationSingle(Context, int)`，动效与计时布局直接读取 `sIsNotificationSingle`。fuxi 没有这对成员，`initDialog` 通过四参 `addColumn` 添加闹钟列，再由四参方法调用五参实现。补入通知列只挂四参入口。

## 插件加载和音量计时

xaga 宿主 `MiuiSystemUI.apk!classes.dex` 中，`PluginInstance$Factory.create` 调用 `getClassLoader(ApplicationInfo, ClassLoader):ClassLoader`。该入口可返回 null，也可从按包名的缓存返回 loader。模块在成功返回后绑定 `miui.systemui.plugin` 的实际 loader，空结果和异常可等待下一次宿主加载。各消费者保留进程内一次安装语义。

xaga 的音量列由 `VolumeBlurFrameLayout` 承载。原生滑杆和图标是直接子视图。两种样式都检查常规列和临时列的父容器，只有单列可见时才接管。`updateColumnH` 重新设置滑杆背景，`updateTempColumnH` 切换临时列容器。显示、更新音量列、切换临时列和展开分别走 `showVolumeDialogH(I)V`、`updateColumnH(VolumeColumn)V`、`updateTempColumnH(ZZ)V` 和 `updateExpandedH(ZZZ)V`。收起时 `MiuiVolumeDialogView.onComputeInternalInsets` 在部分方向用未平移的左、上坐标设置可触摸区域。中央音量框据此同步窗口坐标，展开时交还宿主。veux 的局部解码还可见独立的 `progressViewBg`，该包未通过完整性和签名核验，只作兼容线索。复查用[音量查询](../../tools/dexsql/ios_volume_style_contract.sql)，触摸与动画仍需实机验收。

两个样本的 `product/app/MIUISystemUIPlugin/MIUISystemUIPlugin.apk!classes.dex` 都显示 `MiuiVolumeDialogImpl.rescheduleTimeoutH()V` 调用 `computeTimeoutH()I`。原生折叠 2000ms、展开 5000ms、鼠标悬停 16000ms 都使用无障碍 controls 标志，安全音量提示的 5000ms 使用 controls 和 text。自定义时长依旧以原有偏好值为毫秒数，优先使用原生无障碍推荐值。未配置、悬停或必要成员缺失时交给插件原方法。

这两处属于 `A13_COMPAT_VARIANT`。时长语义参考 MonwF 当前主线、A13 初始时长设置及 A14 当前实现，实际入口与分支依据 A13 插件 Smali。xaga 和 veux 插件各 DEX 的 ZIP CRC 与 Adler-32 通过，头部 SHA-1 不匹配。结论覆盖所核对的成员和控制流。veux 宿主的同名入口来自 CRC 失败的 `classes2.dex`，其宿主加载链保持待验。复查 SQL 见 [maintenance_targets.sql](../../tools/dexsql/maintenance_targets.sql)。

## 桌面与应用详情入口

输入为 xaga 的 `product/priv-app/MiuiHomeT/MiuiHomeT.apk`，以及 veux 同路径 Home 和 `product/priv-app/MiLauncherGlobal/MiLauncherGlobal.apk`。三份 APK 的两个 DEX 均通过 ZIP CRC 与 Adler-32，头部 SHA-1 不匹配。Manifest 标明 Home 和 Global Launcher 分别是 `com.miui.home` 和 `com.mi.android.globallauncher`。

- 三份样本的 `classes2.dex` 均定义 `ShortcutMenuManager.startAppDetailsActivity(ShortcutMenuItem, View):void`，由长按菜单点击调用，参数提供组件名和所属用户。当前 MonwF 的入口与该目标一致，A13 初始实现按包名区分旧国际版，A14 当前实现也使用长按菜单目标。A13 优先挂载确认的完整签名，兼容保留缺少该入口的旧国际版。
- 三份样本的 `classes.dex` 均定义 `Folder.updateViewsLayout():void`，绑定数据或屏幕尺寸变化时原生重写内容宽度。模块只在原生成功更新后复用文件夹宽度设置。保留 `resetViewsLayoutParams()` 作为旧 ABI 的可选回退。
- Dock 的 `calcHotSeatsHeight(Context, boolean)`、上下间距方法、桌面滑动和最近任务过滤均保留对应宿主。两份安全中心的应用详情和菜单声明与当前绑定匹配，应用信息页仍使用原有 Fragment 所有权。

两项入口调整属于 `A13_COMPAT_VARIANT`。设备上的长按菜单跳转、多用户、文件夹旋转和折叠切换仍待验证。复查查询见 [maintenance_targets.sql](../../tools/dexsql/maintenance_targets.sql)。

## 系统服务旋转与充电唤醒

- **旋转动画**。xaga、veux 的 `system_ext/framework/miui-services.jar!classes.dex` 由 `ScreenRotationAnimationImpl.loadEnterAnimation` 和 `loadExitAnimation` 调用四参 `createRotationEnterAnimation(IIII)` 和 `createRotationExitAnimation(IIII)`。`loadRotation180Enter` 和 `loadRotation180Exit` 调用各自无参工厂。四个工厂均返回 `Animation`。进场 loader 还执行 Surface 隐藏。旧门禁查询的 `AppTransitionInjector.createAnimation` 在两个扩展输入中无定义，其 `QUART_EASE_OUT_INTERPOLATOR` 字段仍存在。原生工厂完成后才调整成功结果，保留空结果和异常。关闭动画仍设为 0ms，淡入淡出保留 300ms 和原有插值器。
- **充电唤醒**。两份 `services.jar!classes2.dex` 都定义 `PowerManagerService.wakePowerGroupLocked(PowerGroup, long, int, String, int, String, int):void`。`updateIsPoweredLocked(int)` 调用它并传入 `android.server.power:PLUGGED:` 前缀。模块检查唯一声明的全部参数及返回类型，保留 A13 两种充电选项原有的原因范围。仅在匹配时跳过原生唤醒并返回 null。其它唤醒仍调用原方法。

两项均属于 `A13_COMPAT_VARIANT`。旋转设置保留 A13 初始功能的模式，充电时使用与 MonwF 当前实现相同的 void 跳过值，并保留 A13 自有的选项 3 语义。A14 的选项 3 使用不同产品语义。复用已核实的两个 services 和 MIUI 扩展输入，结论限上述调用。查询见 [maintenance_targets.sql](../../tools/dexsql/maintenance_targets.sql)。

## 状态栏窗口与系统高度

- **系统窗口配置**。xaga、veux 的 `services.jar!classes2.dex` 中，`DisplayPolicy.onConfigurationChanged()` 调用 `getStatusBarHeightForRotation(int):int` 写入 `mStatusBarHeightForRotation`。原生 `getConfigDisplayHeight` 和 `convertNonDecorInsetsToStableInsets` 消费该缓存。系统 Hook 使用同一 policy 的 `mUiContext` 密度和 `DisplayContent.calculateDisplayCutoutForRotation(int)` 返回的 `WmDisplayCutout`。xaga framework 以 `max(安全顶部, 基础高度 + 瀑布屏顶部)` 计算高度。A13 模块沿用该公式和既有 SystemUI dp 转换。
- **实时窗口 Insets**。xaga SystemUI 的 `StatusBarWindowController.getBarLayoutParamsForRotation` 和 `applyHeight` 通过 `SystemBarUtils` 读取 `android:dimen/status_bar_height_default`。两份 services 都由 `DisplayPolicy.addWindowLw` 的 Insets 提供方读取 `getStatusBarHeight(DisplayFrames)`，使用该方向的 `WindowState` 属性和安全挖孔顶部。原生提供方还处理挖孔触摸区最小高度。

MonwF 当前实现与 A13 初始实现都从状态栏尺寸资源入手。第 5 轮以 A14 的系统窗口几何为语义参考，A13 系统接入口、资源及调用链按以上样本独立确认。veux SystemUI 对应 DEX 尚缺完整输入。复查查询见 [maintenance_targets.sql](../../tools/dexsql/maintenance_targets.sql)。

## 浮动通知时长与溢出提示

- **自动隐藏时长**。xaga 的 `HeadsUpEntry.calculateFinishTime()J` 从 `AlertingNotificationManager.mAutoDismissNotificationDecay` 取基础值，经 `getRecommendedHeadsUpTimeoutMs(I)I` 加到 post time。该方法优先读取条目的 MIUI float time，未提供时用 `AccessibilityManagerWrapper.getRecommendedTimeoutMillis(II)I` 和 flags `7`。手机条目另在父类结果上叠加原生扩展时长。旧实现写入的 `mHeadsUpNotificationDecay` 缺失。模块在取得实际 manager 和无障碍 wrapper 后才应用自定义基础时长，保留默认路径和原生扩展。分类为 `A13_COMPAT_VARIANT`。
- **溢出提示**。xaga 的 `NotificationIconAreaController.onNotificationIconChanged(Z)V` 调用状态栏容器的 `miuiShowNotificationIcons(Z)V`。`NotificationIconContainer.calculateIconXTranslations()V` 用 `MAX_DOTS` 写溢出条目的可见状态。通知搁板也使用同类，并调用 `hasMaxNumDot()`。旧的 `setIconsVisibility()`、`mMoreIcon` 和 `mForceHideMoreIcon` 在样本中未声明，校准须限定状态栏宿主。

第 7 轮另外核对 `NotificationIconAreaController.initializeNotificationAreaViews(Context)` 先用 `notificationIcons` 视图 ID 绑定 `mNotificationIcons`，随后构造函数注册到 `NotificationIconObserver.addCallback`。注册与后续可见性变更都走 `onNotificationIconChanged(boolean)`。xaga 原生 `miuiShowNotificationIcons(boolean)` 同时设置点数、日常图标和锁屏图标上限，再调用 `updateState()`。模块只修正状态栏容器的 `MAX_DOTS`，并在需要时调用一次 `updateState()`。原有图标上限功能的设置结果由原生回调与其现有 Hook 先完成。该入口调整属于 `A13_COMPAT_VARIANT`。

证据来自 xaga `MiuiSystemUI.apk!classes2.dex`，veux 对应条目待完整输入。查询见 [maintenance_targets.sql](../../tools/dexsql/maintenance_targets.sql)。

## 静音与全屏通知判定

- xaga `MiuiSystemUI.apk!classes2.dex` 的 `MiuiNotificationInterruptStateProviderImpl.shouldHeadsUp(NotificationEntry)` 先运行父类判断，再经单参 `shouldPeek` 调用实际的双参 `shouldPeek(NotificationEntry, ExpandedNotification):boolean`。父类 `shouldLaunchFullScreenIntentWhenAdded(NotificationEntry)` 会读取同一结果。带全屏 Intent 的通知在原生预期不浮动时可进入 `shouldSend`，所以静音过滤只作用于普通浮动通知。
- `MiuiPhoneStatusBarPolicy.miuiInit()` 会调用 `updateVolumeZen():void`。原生读取 `RingerModeTracker.getRingerModeInternal()`，将静音和振动记入继承的 `mMuteVisible:boolean`。勿扰状态单独计算。模块在原生更新成功后读取此字段，浮动回调直接读取进程内的状态。

初始 A13 和本轮基线都按双参数量筛选原生结果。当前 MonwF 和 A14 使用其它版本的通知判断点，本轮保留 A13 的双参专用入口并限定对全屏候选的影响。分类为 `A13_COMPAT_VARIANT`。查询见 [maintenance_targets.sql](../../tools/dexsql/maintenance_targets.sql)。

## 展开通知与原生计时

- xaga `MiuiSystemUI.apk!classes2.dex` 的 `StatusBarNotificationPresenter.onExpandClicked(NotificationEntry, View, boolean)` 经 `HeadsUpManager.setExpanded(NotificationEntry, boolean)` 调用手机条目的 `setExpanded(boolean)`。它先写入状态，展开时取消计时，收起时调用 `updateEntry(false)`。旧 A13 Hook 跳过原生展开并固定提交 5000ms 回调。
- 原生 `AlertingNotificationManager$AlertEntry.updateEntry(boolean)` 先取消旧回调，根据 `isSticky()`、完成时刻和最短显示窗口安排同一个移除回调。手机条目的常驻条件是固定且展开、远程输入、全屏 Intent 或 `mMenuShownPinned`。远程输入和菜单退出都能经原生 `updateEntry(false)` 恢复计时。锁屏状态切换和通知生命周期也会读取常驻结果。

第 9 轮用对应 A13 签名恢复原生计时，保持其它常驻查询的可见结果。当前 MonwF 使用另一套带取消原因的入口。A14 参考使用原生计时但菜单字段不同。A13 属于 `A13_COMPAT_VARIANT`，证据限上述 xaga 路径。查询见 [maintenance_targets.sql](../../tools/dexsql/maintenance_targets.sql)。

## 锁屏点击和侧边栏

- xaga 和 fuxi 的 SystemUI 中，`MiuiNotificationPanelViewController$createTouchHandler$1` 通过拦截和触摸两条路径把同一类事件交给 `KeyguardPanelViewInjector`。两者的第一个参数都是 `MotionEvent`。只有同一可见提示区域内的一次完整点击才调用系统的 `showGenericBouncer(boolean)`，系统负责身份验证。
- [侧边栏采样查询](../../tools/dexsql/maintenance_targets.sql)在国行 xaga 和 zeus 中定位到 `j6.g` 持有的 `RegionSamplingHelper`。`j6.g.c()` 调用 `j(Rect)` 开始采样。fuxi 安全中心的 DEX 头摘要不一致，仅作线索。
- 印度版 xaga 的 `v5.f` 持有 `m1.b`，印尼版 veux、viva 的 `x5.f` 持有 `l1.b`。这三套的侧边栏控件都直接继承 `ImageView`，采样器同时监听视图挂载和布局变化。控件构造时将自身传入采样器，随后调用 `j(Rect)`。同名短类在其他构建中可能用于不同功能。
- 找不到完整类名时，只接受唯一匹配的控件及监听器，核对采样器持有的视图和采样方法。仅暂停当前侧边栏的采样，旧实例退出不注销新实例的广播。实机待核对锁屏点击、侧边栏重建、保留侧滑和手势展开。

## 可信网络与设备

[蓝牙缓存查询](../../tools/dexsql/duo_statusbar_contract.sql)与 DexSQL 0.2.0 解码覆盖 fuxi、两份 xaga、zeus、veux、viva 的 Android 13 SystemUI。六份各三个 DEX 都通过校验。

- 六份 `BluetoothControllerImpl.getDevices()` 都从设备管理器获取缓存副本。没有 `mLocalBluetoothManager` 时返回空引用。`updateConnected()` 另行检查 `CachedBluetoothDevice.isConnected()`，后者读取配置文件连接状态。缓存中出现的设备不能据此认定已连接。
- 六份 `BluetoothEventManager.readPairedDevices` 均通过 `LocalBluetoothAdapter` 从 `BluetoothAdapter.getBondedDevices` 读取配对列表，查找设备并补入缓存。设置页单独在后台读取配对列表和设备名称，按地址与系统界面返回的缓存合并。缓存未返回时已配对项也可选。锁屏判断先匹配已选地址，再核对配对和实时连接。
- 同一批 ROM 的 Wi-Fi APEX 中，六份 `service-wifi.jar` 的 DEX 均通过校验。[Wi-Fi 服务查询](../../tools/dexsql/vpn_automation_contract.sql)显示，`startScan`、`getScanResults` 和 `getConnectionInfo` 都有调用 `enforceCanAccessScanResults` 的路径。该方法检查定位开关和调用方权限。仅管理已保存项时无需扫描。自动 VPN 只判断网络类型时也不调用这些方法。
- 六份 `WifiServiceImpl.getWifiEnabledState` 经 `ActiveModeWarden.getWifiState` 读取 `AtomicInteger`。`getConnectionInfo`、`getScanResults` 和 `startScan` 经 `WifiThreadRunner.call` 向 `runWithScissors` 传入 4000 毫秒。同一 Looper 或调度线程直接执行，其他线程通过 `BlockingRunnable.postAndWait` 等待。此值是服务内部的等待参数，实际响应时间仍需设备测量。
- 米客 A13 的设置页按地址合并重复项，保留原有名称与地址写法。移除时忽略地址大小写，删除所有匹配项。已保存项来自本地设置，撤销信任不依赖定位或附近设备权限。
- Robolectric 覆盖设置与搜索入口、权限回调、旋转、返回、撤销权限后点击旧列表、Wi-Fi 读取期间撤权和切换定位、扫描结果早于请求返回、VPN 手动编辑期间收到旧结果、蓝牙名称读取期间暂停或撤权、配对变化和接收器替换。实机仍需检查各 ROM 的权限页面、蓝牙缓存刷新、Wi-Fi 扫描限制、锁屏状态通知和自动化插件回调。

## 状态栏图标位置

[图标位置查询](../../tools/dexsql/alarm_statusbar_contract.sql)与 DexSQL 0.2.0 解码覆盖六份 Android 13 SystemUI，每份三个 DEX 均通过校验。AAPT2 核对了 `config_statusBarIcons` 和 `status_bar.xml`。

| 样本 | 控制器与布局 |
| --- | --- |
| MIUI 14 的 fuxi、两份 xaga、zeus | 普通控制器和 `MiuiDripLeftStatusBarIconControllerImpl` 分别传入不同的数组。左侧有 7 个原生槽位。右侧 fuxi 有 33 个，缺少 `hd`，其余三份有 34 个。左侧图标组由折叠状态栏在视图初始化时添加，销毁时移除。 |
| HyperOS 1 的 veux、viva | 右侧有 41 个槽位，缺少 `slave_wifi`。未见左侧控制器和对应布局。状态栏把 `RIGHT_BLOCK_LIST` 交给 `setIgnoredSlots`，锁屏和控制中心还使用 `setBlockList`。 |

两类控制器的 `setMobileIcons` 均会反转列表。模块在普通入口处理双排信号，再按槽位转交更新和移除请求。`StatusBarSignalPolicy` 同时更新 VPN 和以太网，因此保留原控制器。交换顺序只采用传入数组中已有的信号槽位。

MIUI 14 的非开孔布局中，zeus 向 `setBlockList` 传入 `Collections.EMPTY_LIST`，另外三份传入 `SIMPLIFY_BLOCK_LIST`。fuxi 直接刷新子视图，xaga 和 zeus 由绑定的控制器刷新。模块只更新当前左侧容器对应的图标组。左右位置同时勾选时优先固定在右侧。启用双排状态栏且指定网速在第二行时，网速优先使用第二行。

实机待验包括开孔与横屏切换、状态栏重建、双卡变更、飞行模式、热点与副 Wi-Fi、网速位置、闹钟与勿扰，以及 VPN 和以太网图标独立更新。

## 状态栏网速

[交互查询](../../tools/dexsql/systemui_interactions.sql)与 DexSQL 0.2.0 解码覆盖 fuxi、两份 xaga、zeus、veux 和 viva 的 Android 13 SystemUI。每份三个 DEX 均通过校验。

- 六份的工作线程都调用 `NetworkSpeedController.updateNetworkSpeed()`，汇总系统收发字节并发消息到主线程。常规刷新延迟为 4000 毫秒，立即刷新传入 0。主线程先调用 `formatSpeed(Context, long)`，再把结果传给 `updateText`。隐藏时，`clearNetworkSpeed` 直接向后者传入空值。
- MIUI 14 的四份样本用 `network_speed_suffix` 合成一个字符串。HyperOS 1 的两份样本返回数字和单位组成的字符串数组，清空时复用两个元素均为空串的数组。AAPT2 核对到的单位包括 `K/s`、`KB/秒` 和 `КБ/с`。
- 六份 `NetworkSpeedView.applyNetworkSpeedState` 都先调用 `setNetworkSpeed`，再设置可见性。HyperOS 1 在 `onFinishInflate` 绑定数字和单位视图。两种布局都会在 `onDensityOrFontScaleChanged` 重设文字样式。
- 米客 A13 保留宿主的清空操作。切换网络、网卡集合或统计来源时重新取样。实机待验包括网卡计数接口权限、VPN 与热点的实际流量口径、断网重连、语言切换、固定宽度及两行文字是否裁切。

## 状态栏设备读数

[工作线程和充电状态查询](../../tools/dexsql/systemui_interactions.sql)与 DexSQL 0.2.0 解码覆盖 fuxi、两份 xaga、zeus、veux、viva 的 Android 13 SystemUI。每份三个 DEX 均通过校验。

- 六份 `NetworkSpeedController_Factory.get()` 均从 `bgLooperProvider` 获取构造器的第二个参数。`NetworkSpeedController` 将这个 Looper 传给 `WorkHandler`，把工作线程的处理器保存在 `mBgHandler`，另用主线程的 Looper 创建 `mHandler`。MIUI 14 的构造器有六个参数，HyperOS 1 增加了 `MinimalismModeController`。
- `ChargeUtils` 的类初始化没有写入 `sBatteryStatus`。六份样本里，写入路径均为 `MiuiChargeController.checkBatteryStatus` 调用 `ChargeUtils.setBatteryStatus`。`MiuiBatteryStatus.isCharging()` 同时检查 `isPluggedIn()` 和 `isChargingOrFull()`。首次采样时可能还没有充电状态。
- 米客 A13 在工作线程读取电池和温度，分别重试暂时不可用的文件。开启「仅在充电时显示」后，无法判断充电状态时隐藏电池详情，独立的温度显示仍可刷新。JVM 与 Robolectric 回归覆盖缺字段、零值、部分恢复、熄屏取消、亮屏补发和控制器替换。
- 六份构造器的第三个参数均为 `StatusBarIconController`。右侧控制器的 `setNetworkSpeedIcon` 在空槽位创建类型为 3 的原生图标，保存传入的 `NetworkSpeedState`。左侧控制器同名方法不执行操作。`IconManager.addHolder` 只处理 0 至 3，未知类型返回空值。深色模式监听的注册和移除依赖对应位置的子视图。
- 六份 `addNetworkSpeedIcon` 先调用 `setBlocked`，按索引添加视图，再调用 `applyNetworkSpeedState`。米客只为单排右侧未占用的槽位创建初始隐藏的状态，按状态对象识别读数。刷新时用 `setVisibilityByController` 保留宿主的屏蔽状态。实机待核对图标组重建、深浅色切换、系统隐藏图标和 HyperOS 1 双行文字的实际高度。
- DEX 无法确认内核节点的权限、单位和传感器归属。实机待核对 `battery/uevent` 和 `thermal_zone0/temp` 的可用性、首次充电状态、插拔电源及熄屏后唤醒。

## 双排状态栏

[布局与调用链查询](../../tools/dexsql/alarm_statusbar_contract.sql)覆盖上述六份 SystemUI。DexSQL 0.2.0 解码和同包 AAPT2 布局提供静态证据。

- 六份 `PhoneStatusBarView.onFinishInflate` 都用 `id/clock` 初始化 `mClock`。仅四份 MIUI 14 另有 `mMiuiClock`。两份 HyperOS 1 的 `MiuiStatusBarClock` 构造时调用 `MiuiClock` 的构造方法。跨行与样式使用同一个时钟视图。
- `status_bar.xml` 中，左右容器分列开孔两侧。`updateCutoutLocation` 在 MIUI 14 接收 `Pair`，在 HyperOS 1 无参数。通知内容会在两种布局的通知区之间移动，因此第二行保留两个原生父容器。
- `CollapsedStatusBarFragment` 通过 `id/system_icons` 控制系统图标动画。双排布局让两行系统图标共用此入口，隐私指示器留在外侧。两份 HyperOS 1 在挂接时还将原容器传给 `FakeStatusBarViewControllerImpl.setStatusBarStatusIcons`。模块在此处传入现有双排容器，由宿主管理尺寸监听。
- `DarkIconManager` 管理图标组内的深色模式监听。直接添加的电池和温度读数跟随视图挂接与脱离注册和移除监听，重新挂接时读取已有采样。

实机仍需检查横竖屏和开孔切换、通知换行、时钟跨行、隐私指示器、锁屏过渡和明暗主题切换。

## 闹钟和状态栏图标

[闹钟与状态栏查询](../../tools/dexsql/alarm_statusbar_contract.sql)覆盖六套 SDK 33 样本。以下锁屏时钟结论来自 DexSQL 0.2.0 的分卷解码和布局复核。

- 四套 MIUI 14 的 `MiuiKeyguardCenterVerticalClock` 和 `MiuiKeyguardLeftTopLargeClock` 先调用 `MiuiKeyguardSingleClock.updateTime()`，再分别刷新 `mMiuiCenterHorizontalClock` 和 `mMiuiNoticationStateClock`。两种样式在外层调用返回后一起处理两个日期，其他单时钟保留基类入口。
- veux 和 viva 的 HyperOS 1 由 `KeyguardClockContainer` 把自身交给 `MiuiClockController`。`addClockView` 将标准布局根视图直接加到这个容器。仅处理该容器下的居中横排、左上、左上大时钟、竖排和双时钟。双时钟只改本地日期。预览、息屏和第三方主题需在设备上复核。

早期闹钟服务和图标策略的解码范围为 xaga、fuxi 和 veux 的 services，以及 xaga、fuxi 的 SystemUI。

- 三份 services 的 `AlarmManagerService$5.getNextAlarmClock(int)` 先调用 `handleIncomingUser`，再将用户编号交给 `getNextAlarmClockImpl(int)`。兼容逻辑仅在主用户应用查询主用户时使用系统服务上下文的时钟设置。缺失、解析失败或宿主抛错时保留原结果。
- 两套 MIUI 14 的 `MiuiNextAlarmControllerImpl` 按当前用户检查 `next_alarm_clock_formatted`。策略回调先更新 `mHasAlarm`，再由 `onMiuiAlarmChanged()` 同步两侧图标。基类 `updateAlarm()` 是空方法，不能用它代替可见性回调。
- `StatusBarWifiView.applyWifiState` 先比较状态，再把副本交给 `initViewState` 或 `updateState`。两套 xaga 和 zeus 只在显示标志改变时刷新标准数字。fuxi、veux 和 viva 的初始化与后续更新会把 802.11be 的编号 8 显示为 7，更新时还检查标准编号及计量标志。仅当原生显示标志与选择不同时向宿主传副本。漫游时，如果系统没有更新数字，模块会按相同规则刷新，并保留隐藏状态和自定义文字。六套均有流量箭头字段 `mWifiActivityView`，安装时检查该字段。蓝牙由 `updateBluetooth()` 写入 `mSlotBluetooth`。电量数字、百分号和充电图标在 `updateChargeAndText()` 分别处理。
- 设备验证仍需覆盖跨用户闹钟显示、时区与语言切换、Wi-Fi 漫游、蓝牙连接和主题电池布局。

## 通知取色与复用

xaga 与 fuxi 的 [SystemUI 查询](../../tools/dexsql/systemui_interactions.sql)和解码确认，`handle3thThemeColor(Context, Builder)` 以 Context 为首参。`AppIconsManager.getAppIconBitmap(String)` 传入 SystemUI 自身的用户编号，双参版按包名、用户编号取图标。A13 的 `ColorScheme` 直接提供 List 色阶。

`ActivatableNotificationView.setBackgroundTintColor(int)` 写入实际色值。恢复默认色时转为 `NotificationBackgroundView.setTint(0)` 清除滤镜。保留该路径及摘要背景判断，比较带透明度的最终颜色。实机复核分身、分组折叠、主题切换和通知更新。

当前六套 SystemUI 全部分卷通过校验。DexSQL 0.2.0 在 `classes2.dex` 中确认 `NotificationContentInflaterInjector.createMiuiRemoteViews` 调用收起模板时，四套 MIUI 14 传入 `(builder, compact, host)`，veux 和 viva 传入 `(builder, compact, host, app)`。第四参对应 `InflationProgress.packageContext`。展开和公开模板使用 `(builder, host)`。文字颜色只写入宿主创建的 `BuilderRemoteViews`，保留应用自带布局和焦点通知。六套的紧凑通知入口均为 `NotificationViewWrapper.wrap(Context, View, ExpandableNotificationRow)`。

## 磁贴与键盘返回图标

[交互查询](../../tools/dexsql/systemui_interactions.sql)与方法解码覆盖 xaga、fuxi 的 SystemUI 和 veux、viva 独立通过 ZIP CRC、DEX 头摘要与校验和的 `classes.dex`。两份 HyperOS 的 `classes2.dex` 均未通过 CRC，不据此判定其他入口缺失。

- xaga、fuxi 的 SystemUI 与插件分别通过 APK v3 校验。资源表显示两边的磁贴顺序不同，xaga 的系统列表还多出 `pcmode`、`circulateworld`、`powermode`、`screenbutton`、`drivemode` 和 `extremebatterysaver`。基于各自的原字符串追加已开启且缺少的磁贴。veux、viva 的 APK 签名校验未通过，不据此推断其资源列表。
- xaga 插件的 `miui_volume_content_width_expanded` 与系统界面的 `conversation_single_line_face_pile_avatar_size` 共用数值 `0x7f0701e5`。fuxi 的插件宽度与系统的 `controls_task_view_width_percentage` 共用 `0x7f0701dd`。复用替换前须确认资源实例一致。
- 四套样本的 `KeyguardPanelViewInjector` 均有触摸与拦截方法、底部视图和面板控制器引用。xaga、fuxi 的 `classes2.dex` 还能确认 `mIndicationArea`、`statusBarKeyguardViewManager` 和 `showGenericBouncer(Z)V`。两份 HyperOS 的后半段调用链待验。
- `MiuiQSFactory.createTile(String, boolean)` 经单参重载调用 `createTileInternal(String)`。保留宿主的 `initialize` 和 `postStale`。仅为已开启的两个标识取用 `nfcTileProvider` 提供的新实例。原生 `handleSecondaryClick(View)` 转入 `handleClick(View)`，可改变 NFC 开关。自定义实例须先截断原动作。HyperOS 的 `handleShowStateMessage` 也需隔离。veux 的 `handleLongClick` 在 Intent 为空时返回。其 TeleService 清单声明了可导出的 `MiuiFiveGNetworkSetting`。
- `QSTileImpl.handleDestroy()` 对监听中的磁贴调用 `handleSetListening(false)`。5G 观察者和刷新频率服务随实例释放。振动使用公共 `QSTileImpl.click(View)` 和 `mState.state`。
- `NavigationBar.setImeWindowStatus(int, IBinder, int, int, boolean)` 的第二参是令牌。国行手势导航会提前返回。只在本显示屏复用 `isImeShown` 与 `calculateBackDispositionHints` 更新返回图标位，保留输入法切换等其他标志。实机仍须确认手势模式下的图标可见性、磁贴点击、振动和实际开关状态。

## 导航栏附加按键

xaga 的 SystemUI 中，`NavigationBarView.onFinishInflate()` 调用 `updateOrientationViews()` 准备横竖容器。`updateCurrentView()` 按宿主的垂直布局标志选择容器。`updateCurrentRotation()` 从窗口配置更新 `mCurrentRotation`，90° 时反转竖排顺序。附加按键分别在两个容器定位，初次绑定时无需从 Context 获取显示屏。`NavigationBarTransitions.applyDarkIntensity(float)` 通过 `mView` 对应当前导航栏。veux 同形解码只作线索。查询见 [maintenance_targets.sql](../../tools/dexsql/maintenance_targets.sql)。

## 点击通知时以小窗打开

- xaga 的 SystemUI 中，`NotificationEntry.mSbn` 为 `ExpandedNotification`。其 `getPackageName()` 返回 `mPkgName`，`isSubstituteNotification()` 比较此值与 `getOpPkg()`。旧实现将这两个小米成员作为系统基类的安装前提。现在沿用宿主取值，代发通知按实际应用过滤，普通通知按 PendingIntent 创建者过滤。
- `MiuiStatusBarNotificationActivityStarter.startNotificationIntent(PendingIntent, Intent, NotificationEntry, ExpandableNotificationRow, boolean, boolean, boolean):void` 的末三项为动画、Activity 意图和悬浮通知状态。锁屏判断取自启动器的 Keyguard 控制器与跨锁屏标记。该方法同步调用 `MiuiMultiWindowUtils.getActivityOptions(Context, String)`，保留系统现有选项、快捷回复草稿、窗口限制和原有发送流程。菜单和下滑另走 `AppMiniWindowManager`。
- 两份 services 均声明 `ActivityStarter.executeRequest(ActivityStarter$Request):int`。仅分享小窗需要该入口。移除通知点击与后续应用启动之间按包名匹配的广播和挂起状态。

以上结论来自 [通知点击查询](../../tools/dexsql/notification_click_contract.sql) 与方法解码。xaga 的 SystemUI 和两份 services 通过目录校验。veux 的 SystemUI 缺少可信的完整输入，两份 framework 和 miui-framework 均未通过目录校验。对应解码只作线索，窗口策略与实际打开效果待设备验证。

## 浮动通知下滑与小窗资格

- xaga `MiuiSystemUI.apk!classes2.dex` 的 `MiuiExpandableNotificationRow.updateMiniWindowBar()` 把 `AppMiniWindowManager.canNotificationSlide(String, PendingIntent)` 的结果写入行状态。该方法调用 `NotificationSettingsManager.canSlide(String)` 读取原生名单，随后校验 Activity 型 PendingIntent、分屏应用和固定模式，再交给 `MiniWindowPolicy.canSlidePackage(...)` 处理窗口冲突。A13 按包调整名单结果，移除原先对整个窗口冲突方法的统一放行。
- 小窗手势通过 `AppMiniWindowRowTouchHelper` 调用原生 `launchMiniWindowActivity(String, PendingIntent)`。该方法生成小窗 ActivityOptions，设置原生 Intent 参数并发送已有 PendingIntent。单独允许下滑小窗时沿用此路径。
- `MiuiHeadsUpTouchHelper` 根据小窗手势是否接管，决定是否继续到父类 `HeadsUpTouchHelper`。父类下滑分支调用 `PanelViewController.startExpandMotion`。启用设置中的下滑手势后，小窗分支让出触摸处理，交给原生通知抽屉路径。

两项均保持 A13 偏好契约。MonwF 与 A14 当前名单调整在行更新时进行，本轮使用 A13 静态确认的直接名单入口。分类为 `A13_COMPAT_VARIANT`。查询见 [maintenance_targets.sql](../../tools/dexsql/maintenance_targets.sql)。

## 浮动通知位置与展开入口

- xaga 的 `HeadsUpManagerInjector.miuiHeadsUpInset(Context):int` 由通知面板、浮动条目管理器、通知栈及布局算法在加载尺寸时调用。原生横屏返回 `heads_up_status_bar_padding`，竖屏加实际状态栏高度。样本资源表含 `heads_up_status_bar_padding` 和 `notification_max_heads_up_height`，默认值分别约 7.27dp 和 136dp。第 11 轮保留初始 A13 的居中公式，每次从本次调用的资源取像素值，并按原生顶部偏移和可用空间夹定。该修正属于 `A13_COMPAT_VARIANT`。
- xaga 的 `AlertingNotificationManager.addAlertEntry(NotificationEntry):void` 先写入活动条目表，再调用 `HeadsUpManager.onAlertEntryAdded(AlertEntry):void`。该回调先设置浮动态，再确定固定状态并通知监听器。通知层级刷新也会调用 `ExpandableNotificationRow.setHeadsUp(boolean)`。第 12 轮改在管理器入队回调后调度展开，属于 `A13_COMPAT_VARIANT`。
- xaga 的 `HeadsUpEntryPhone.setEntry(NotificationEntry):void` 为每次入队新建原生移除任务，`AlertEntry.reset():void` 清除它，管理器移除条目时先从活动表取出条目，再回收对象。延迟展开执行时通过 `getHeadsUpEntry(String):HeadsUpEntry` 取当前条目并核对移除任务的身份。原生 `expandNotification():void` 经点击监听器切换组状态、`mExpandedWhenPinned` 或普通展开状态。目标及上述方法体位于 `classes2.dex`。
- veux 的对应入队、活动项查找、移除任务重建及点击分支可局部解码，和 xaga 结果一致。样本 `classes2.dex` 存在完整性缺口，本轮把这些结果保留为兼容线索。

证据来自 xaga `MiuiSystemUI.apk!classes2.dex` 及其资源表，veux 相应条目待完整输入。查询见 [maintenance_targets.sql](../../tools/dexsql/maintenance_targets.sql)。

## 通知抽屉展开状态

- xaga `MiuiSystemUI.apk!classes2.dex` 的 `NotificationViewHierarchyManager.updateRowStatesInternal():void` 在非锁屏分支为每个通知行调用 `ExpandableNotificationRow.setSystemExpanded(boolean):void`，随后调用 `setFeedbackIcon(FeedbackIcon):void`。该展开方法在样本中的直接调用者只有行状态更新。原生传入 false 且应用符合展开规则时，旧 Hook 会经反馈图标再次改变同一轮布局写入的状态。
- 原生 setter 仅在布尔值改变时更新高度、通知展开变化和组溢出状态。`isExpanded(boolean):boolean` 在用户已手动改变展开时优先读取用户状态。第 13 轮让已有名单规则调整原生 setter 的入参，保留这些副作用和手动操作。MonwF 当前上游、A13 初始实现和 A14 参考均通过反馈图标应用系统展开状态，A13 入口校准属于 `A13_COMPAT_VARIANT`。
- veux 的 `classes2.dex` 中局部解码显示相同的非锁屏 setter 与反馈图标顺序，展开布尔值由该 ROM 自己的布局策略决定。样本完整性缺口仍在。复查查询见 [maintenance_targets.sql](../../tools/dexsql/maintenance_targets.sql)。

## 解锁后锁屏通知保留

- xaga `MiuiSystemUI.apk!classes2.dex` 的 `NotificationFilterController.shouldShowOnKeyguard(NotificationEntry):boolean` 只在 `NotificationSettingsHelper.alwaysShowKeyguardNotifications():boolean` 为 false 时按已显示标记隐藏普通通知。继续显示的通知仍由 `ExpandedNotification.canShowOnKeyguard()` 判断资格。解锁状态监听经 `NotificationAlertController.markVisibleNotificationsShown()` 和 `setHasShownAfterUnlock(boolean)` 写入标记。第 14 轮采用系统已有的保留策略，旧版保留精确的标记读取回退。
- `StatusBarKeyguardViewManager.hide(long, long)` 调用 `KeyguardNotificationController.clear()`。控制器在清理后按 `needReadd(NotificationEntry)` 回填仍可见且原先已在锁屏列表中的条目。把 `isKeptOnKeyguard(Notification)` 一律改为 true 会使普通可清除条目跳过回填，第 14 轮保留原生回填条件。
- MonwF 当前实现与 A14 参考同样处理解锁后已显示的标记。A13 在独立核实的原生策略入口生效，属于 `A13_COMPAT_VARIANT`。veux 的相关过滤与清理分支可局部解码，样本完整性有缺口。[MonwF 源码](https://github.com/MonwF/customiuizer/blob/421c16a0a6f2df759fb8078cfcb1dee456cbbe46/app/src/main/java/name/monwf/customiuizer/mods/System.java#L1465-L1473) · [复查 SQL](../../tools/dexsql/maintenance_targets.sql)

## 单应用通知数量与清理

- xaga `MiuiSystemUI.apk!classes2.dex` 的 `NotificationEntryManager` 在通知视图绑定后加入活动集合，再回调 `NotificationCountLimitPolicy$1.onNotificationAdded(NotificationEntry)`。这会传入通知包名并调用 `checkNotificationCountLimit(String):void`。原生从 `getAllNotifs()` 筛选同一包名，超过阈值才清理。旧 A13 在达到 24 条时恢复原生清理，会提前移除第 24 条到达时的一条通知。
- 原生 `shouldRemove(NotificationEntry, NotificationEntry)` 优先选普通行、其次选折叠通知、再按 `Notification.when` 选较早条目。xaga 通过 `performRemoveNotification` 移除。第 15 轮只延后进入清理，继续沿用原生处理。
- veux 局部方法体显示同一检查额外通过 `lambda$checkNotificationCountLimit$1(NotificationEntry)` 排除主要通话与闹钟候选，超限后通过 `NotificationSettingsHelper.cancelNotification` 取消。A13 在同包数量已超过 24 条且该精确成员存在时复用其筛选。veux 样本完整性有缺口，结论限兼容线索。
- A13 初始实现和设置文案的上限均为 24。当前 MonwF 与 A14 处理新版管线的上限移除，A13 修正属于 `A13_COMPAT_VARIANT`。[MonwF 源码](https://github.com/MonwF/customiuizer/blob/421c16a0a6f2df759fb8078cfcb1dee456cbbe46/app/src/main/java/name/monwf/customiuizer/mods/SystemUI.java#L4045-L4047) · [复查 SQL](../../tools/dexsql/maintenance_targets.sql)

## 状态栏图标上限与可见性

- xaga `MiuiSystemUI.apk!classes2.dex` 的 `NotificationIconAreaController.onNotificationIconChanged(boolean):void` 对状态栏容器调用 `miuiShowNotificationIcons(boolean):void`。可见时把三项上限设为 3，隐藏时设为 0，然后调用原生 `updateState():void`。veux 对应方法体可局部解码，可见时日常图标上限为 1。这就是默认值回退要使用原生可见性回调的原因。
- `calculateIconXTranslations():void` 在普通静态布局读取 `MAX_STATIC_ICONS`，锁屏分支使用固定值 3。`calculateWidthFor(float):float` 读取 `MAX_ICONS_ON_LOCKSCREEN` 计算宽度。第 16 轮保持 A13 自定义值的原有字段映射和系统定位规则，属于 `A13_COMPAT_VARIANT`。veux 样本完整性有缺口，结论限兼容线索。[复查 SQL](../../tools/dexsql/maintenance_targets.sql)

## 低优先级通知绑定

- xaga `MiuiSystemUI.apk!classes2.dex` 中，初次绑定的 `NotificationRowBinderImpl.inflateContentViews` 和行状态变化时的 `LowPriorityInflationHelper.recheckLowPriorityViewAndInflate` 都读取 `shouldUseLowPriorityView(NotificationEntry):boolean`。原生判断要求 `NotificationEntry.isAmbient()` 为 true 且条目不在组内。样本的 `isAmbient()` 固定返回 false，条目的 `getImportance()` 则读取当前 Ranking。
- 原生绑定把判断结果写入 `RowContentBindParams.setUseLowPriority(boolean)` 后发起绑定。`NotificationContentInflater.createContentView` 在对应分支调用 `Notification.Builder.makeLowPriorityContentView(boolean)`。第 17 轮在原生成功返回 false 时，仅为最低重要性且符合分组条件的条目启用这个分支。
- A13 初始版本与 MonwF 当前实现使用旧 `StatusBar.updateNotification` 路径。xaga 未找到对应入口。本轮采用 A13 已核实的绑定链，属于 `A13_COMPAT_VARIANT`。veux 局部解码显示相同的低优先级判断与模板分支，样本完整性有缺口。[MonwF 源码](https://github.com/MonwF/customiuizer/blob/421c16a0a6f2df759fb8078cfcb1dee456cbbe46/app/src/main/java/name/monwf/customiuizer/mods/System.java#L3372-L3388) · [复查 SQL](../../tools/dexsql/maintenance_targets.sql)

## 输入身份（SHA-256）

路径相对于各自 ROM 根目录。后续更换输入时重新取证，不复用局部 method_idx。

| 样本 / 文件 | SHA-256 |
| --- | --- |
| xaga `system/system/framework/services.jar` | `66cceb59614c69f87ad8cb10ac7c357c8f27875aa75eb6118457807e075d7a7f` |
| viva `system_ext/framework/miui-services.jar` | `e8e65b91fec49bbba6921ae4f6e81353473592ff46b143788ebcaef1dc4a60f3` |
| viva `services.jar!classes2.dex`（单条目） | `b7888e5bb2bd398d6a27f05af49119454f4c8455c0c1083f58127ed8509d8b60` |
| viva `MiuiSystemUI.apk!classes.dex`（单条目） | `59a77b06d5431eea5b18564370bcb7b3513828450e594b64dd2369816799265f` |
| veux `system/system/framework/services.jar` | `4cc071acdf3bb53747b4ddbd1d1c699d6f84fd88f7588b0221c3e93cc36f3fb0` |
| xaga `system_ext/priv-app/MiuiSystemUI/MiuiSystemUI.apk` | `c0d9bf1d5b985ca84846cd9e597b2ed694289890c227d8c15100b6168d4eed98` |
| veux `system_ext/priv-app/MiuiSystemUI/MiuiSystemUI.apk`（仅 `classes.dex` 有效） | `f0b15216121a8ba92b28043313e90ee96fa640724d190748a28dea95882c0768` |
| xaga `product/priv-app/MIUISecurityCenter/MIUISecurityCenter.apk` | `00d0ae515d36c7b152914d5e8a8e16ef02e116a542c241eafb8e418d7dc381a2` |
| veux `product/priv-app/MIUISecurityCenterGlobal/MIUISecurityCenterGlobal.apk` | `351b9bd398b0b8686cb589222de674a354041f94e6b068eec55355e32edcbc3c` |
| xaga Home（历史核心维护输入） | `4a777f4e6bad31f892a45c6565f04159db503a1177e8930591d7c1223d52eed8` |
| xaga `system_ext/priv-app/Settings/Settings.apk` | `c676552ec539e492c47b25294e05085176f75ce0c8eb829fab040fdb2d96e435` |
| xaga `system/system/framework/framework.jar` | `093f53a068eaaabef145e7580825cac1c6dc681e835cd865e078b4a77c327b7a` |

定向复查方法与输入变更条件见 [DexSQL](../../tools/dexsql/README.md)。
