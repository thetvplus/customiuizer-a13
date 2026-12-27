# A13 测试与验证

## 执行分级

根据实际失败影响选择范围。受影响的生产调用、数据和门禁决定验证深度。

| 级别 | 选择与完成条件 |
| --- | --- |
| Quick | 文档检查链接、锚点、编码和消费者。叶子工具运行相关 Python 测试。局部 Android 变更用 `fast --changed` 编译，显式选受影响的 JVM 行为测试。 |
| Standard | 跨模块、持久化、配置、生成或验证入口变化，检查相关调用、旧输入、失败路径及下游消费者。定向证据难以界定影响时扩大到全量 JVM 或 Python。 |
| Deep | Hook 基础设施、ClassLoader、共享状态、ROM ABI、R8、资源打包和重要安全边界，检查实际受影响的时序、回退和释放。公共 Android 边界用 `full`。涉及优化器用既有 R8 门禁，涉及资源保留检查实际资源表。ROM 和设备结论依照 [证据等级](../COMPATIBILITY.md#证据等级)。 |
| Release | 遵循 [A13_RELEASE](A13_RELEASE.md) 的精确 main CI、签名、来源与晋升门禁。 |

```powershell
python tools/verify.py fast --changed --base origin/main
python tools/verify.py fast --tests PowerMenuResourceTest
python -m unittest discover -s tools/tests -p "test_verify.py"
python tools/verify.py full
git diff --check
```

本地 `--changed` 显式基线用于依赖 PR 或任务固定起点，省略时用 `origin/main`。选择器比较基线与 HEAD 的共同祖先，合并已提交、暂存、未暂存和未忽略的新文件。仅全为根目录、`docs/`、`.agents/skills/` 或 `tools/dexsql/` 中的 Markdown 时跳过 Android。无法比较、空差异或其他文件类型保留 Android 检查。显式 `fast --tests` 始终运行选定测试。只改 Python 工具时可直接运行对应 unittest 和消费者。

`fast` 默认执行静态门禁及 Kotlin / Java 编译，指定测试时由 Gradle 测试依赖触发编译。`full` 在一次 Gradle 调用中执行 debug JVM 和 lint，校验 JUnit XML 的套件、用例和计数并汇总 lint 等级。报告缺失或不一致、没有实际执行用例、测试失败或 Lint 出现 Error / Fatal 均会失败。即使 Gradle 返回成功，只要 Lint 日志提示无法读取类文件，验证也会失败。升级 JVM 目标后禁用构建缓存复核 Lint，检查 `androidLintTool` 实际解析的 ASM 及其读取 Java、Kotlin 编译产物的结果。新增或修改 Python 工具时检查对应测试与语法。两个模式都执行编码、架构、兼容、Hook 合同和设置覆盖检查；默认不构建 APK、不签名、不连接设备。

## 测试边界

- `python tools/audit_hook_ownership.py --check` 按源码位置检查 `ModuleHelper` 与 `XposedHelpers` 的方法和构造函数安装调用。统计包含桥接层调用，实际 ROM 命中需另行验证。
- 并发用例用 `runConcurrently` 同步起跑并向 JUnit 回传异常。需要固定先后顺序时，在注册、读取或发布位置控制时序，显式检查超时。验证结束时的有效数据和仍在使用的监听器。
- Hook 回归通过 `FakeChain` 执行实际拦截器，核对目标签名、原方法执行次数、转交参数、返回值和异常。安装失败后检查重试是否只补缺项。Python 合同测试先用原实现通过同一用例，再注入错误确认断言能捕获它。
- 优先断言真实行为、资源输入、回退、取消和所有者释放。静态门禁用于宿主不可直接执行的 ABI、打包输入或热路径约束。删除重复检查前保留其独立断言。测试数量、源码匹配和 Host JVM 耗时各自有适用范围。
- #19 的 Python 检查核对两行信号的等级、样式、颜色资源及 shrinker keep 规则。原生信号还原和最终资源表需补验证。#14 的 `PowerMenuResourceTest` 覆盖短读、资源损坏、安装失败与失效，`AudioVisualizerLifecycleTest` 覆盖显示条件和迟到结果，`SecurityCenterB2BCorrectiveTest` 覆盖目标缺失隔离与普通/致命失败。各自的 ROM 缺口见 [样本记录](rom-intelligence/A13_SAMPLES.md#双排信号与-issue-14)。
- 外部 ROM 的两个集成测试默认跳过。提供已登记的 veux `super.img`、Python 依赖 `liblp` 和 `ext4` 及足够临时空间时，用 `A13_VEUX_SUPER_IMG` 指向样本后定向运行 `test_rom_intelligence.py`。提取测试核对文件字节和临时目录清理。DEX 完整性单独按[分卷范围](../tools/dexsql/README.md#单个-dex)验证。缺少仓库内必需的源码、工具或测试输入应直接失败。

## 关于页面的验收场景

当应用名称、语言选项或关于页面改动时，在 Android 13 的设置页核对以下场景：

1. 分别使用简体中文、繁体中文和英文，打开关于页面，检查应用名称、版本、来源归属和使用说明。系统语言一致时核对桌面标签；仅通过 App 内菜单切换语言时核对 App 内标题。
2. 从横屏进入关于页面，再切换方向。检查图标、文字和列表布局，并在较大字体设置下滚动到最后一条说明。
3. 在关于页检查仓库主页、微信赞赏码和 PayPal。无外部应用处理链接时显示提示，赞赏码可离线打开。回到首页更改界面语言，取消应保留原值，确认保存后重新打开检查语言。
4. 在 MIUI 14 和 HyperOS 1 分别切换横竖屏、深浅色和导航方式。首页、搜索、深层设置和编辑页的标题要避开状态栏与开孔。打开和关闭键盘后，列表底部不应重复留白。只有首页菜单可重启组件。

## 设置端验证

- `python tools/check_settings_coverage.py` 核对路径可达性和历史存储合同。变更搜索、分组、控件或导航时运行 `:app:testDebugUnitTest`。SDK 33 的 Robolectric 测试使用真实资源，首轮执行需要从 Maven Central 获取 Android 测试运行库。
- `SettingsNavigationTest` 检查生成结果对应的页面与键，并在 Compose 中执行搜索、跳转和返回。选择器测试覆盖名称与包名或类名的组合搜索、应用分组、分身旧值、黑白名单、隐私和应用锁参数顺序。真实 ROM 的权限弹窗、系统服务回读、旋转与动画观感需单独验收。
- `OpenNotifyInFloatingWindowHookTest` 覆盖七参点击入口、代发包名、原生参数优先、嵌套点击与异常退出。实机检查快捷回复草稿、锁屏、跨用户、窗口已满和通知菜单。取消或点击非 Activity 通知后，单独从桌面启动同一应用，确认不会沿用上次点击的小窗选择。
- 全部可选功能关闭时验证首页重启，单独启用桌面手势、锁屏双击息屏和指纹亮屏逐一复测。定位开关与原生磁贴应保持一致。分别在 MIUI 14 和 HyperOS 1 验证菜单和强制关闭仅执行一次。切换蓝牙状态时检查设备列表，离开页面后不应继续刷新。
- 优化产物使用 `./gradlew :app:mergeReleaseComposeMapping`。该任务执行压缩并合并 Compose 映射。检查 `mapping.txt`、`configuration.txt` 和 `usage.txt`，不需要签名或组装 APK。

## 证据复用与 CI

复用已核实的同输入、环境和范围结果。通过记录至少能定位输入、命令和结果。提交本身不改变输入。新增差异、失败修复、相关环境变化和已知缺口才补验；正式 CI 仍按精确 main SHA。完整审阅 diff、检查受影响合同和 `git diff --check` 后收口，记录各证据的范围及待验。

- [A13 CI](../.github/workflows/a13-ci.yml) 使用 `fast` 作为主线必需检查。只对目标为 main 的 PR 测试实际合并树，按 base SHA 判断影响。删除分支或标签时跳过构建。纯文档 PR 仅运行 Python 与静态检查。代码 PR、main 推送及手动运行同时验证正式任务图、JVM、Lint、无签名 develop 构建和优化映射。发行标签 `rYYMM.N`、`rYYMM` 另核对版本。非草稿 PR 同时校验标题、上版标签、版本递增和双语历史。
- 首页备份与重置检查取消、覆盖提示、旧键与现有键并存、文件关闭失败、错误值类型和写盘失败回滚。恢复或重置后核对系统应用语言、两个桌面入口与自动旋转磁贴。操作期间旋转设备，确认只执行一次，关闭结果后页面与已保存值一致。
- 在应用选择器进入分身应用的活动列表后重建页面，选定后应返回原编辑页，点确认才写入组件和用户。返回取消后忽略旧页面迟到的结果。快捷方式提供方返回无效数据时保留原草稿。
- `HostAppearanceHookTest` 和 `SystemUIPluginHookTest` 覆盖图标创建、改名、音量窗口与通知列。实机更换壁纸后核对字号和阴影，分别给主应用与分身改名，更新应用后撤销改名并重启桌面。只调展开或收起的模糊，连续按音量键，切换面板后复位，核对遮罩、返回键和触摸。启用独立通知音量后确认只出现一列，铃声和通知可以分别调节。
- 宿主变更先在 API 33 验证设置、绘制或状态归属。MIUI 14 实机再检查 Duo 双卡与断连、音量收起和展开、Dock 拖动与编辑、横向 Deck 的点击、划除、旋转与小窗。在有无开孔、横竖屏和阿拉伯语下检查状态栏时钟居中与居右，重复进入后核对图标间距和通知位置。卡片退场时点按相邻卡片，核对打开的任务。锁屏双击只在锁定时息屏，取消手势后下一次单击不应触发。关闭后验证原生行为及原设置恢复。
- iOS 音量默认选侧边条。切到中央音量框（iOS 12）并重启系统界面，检查半音量显示 8 格、静音与耳机图标、拖动、展开按钮和安全提示。横屏和竖屏分别检查上下偏移极限、触摸范围、展开后恢复原生多列和再次收起。切换样式应保留各自设置。切换媒体、通话和蓝牙输出，确认临时列和常规列互换后只有当前滑杆显示自定义样式。旋转时检查旧面板退出后新面板仍可拖动，展开后恢复最新的透明度、进度图层和尺寸。

主干推送不按路径过滤，确保定版前后文件树相同也重跑 CI。PR 按变更范围执行。相同事件和引用上的后续主线推送或 PR 会替换过时任务。手动和发行 tag 检查独立完成。失败时收集已生成的测试及 lint 报告。

改发行流程先运行 `python -m unittest tools.tests.test_release_metadata tools.tests.test_monthly_release tools.tests.test_signed_release tools.tests.test_release_workflow_contract`。历史测试用临时仓库验证边界 SHA、最终树、租约冲突和回滚。双仓测试模拟 API、附件损坏、清单变化和清理重入。普通验证禁止操作真实发行引用与 Release。部署条件与故障处理见[发行流程](A13_RELEASE.md)。
