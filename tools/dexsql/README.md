# DexSQL 开发查询

使用现有 [DexSQL](https://github.com/LSPosed/dexsql-release) CLI 或 MCP 做离线开发取证。目录工具使用 DexSQL 0.2.0，依次从 `DEXSQL_EXE`、PATH 和 Codex 的 `mcp_servers.dexsql.command` 查找程序。ROM、DEX、私有索引和 mapping 留在仓库外。

## 多 ROM 索引

在仓库根目录执行。默认使用同级的 `forA13-ROM-ext`，其他位置设置 `A13_ROM_ROOT` 或在子命令前指定 `--root PATH`。每个样本直接包含 `system`、`system_ext`、`product` 等分区目录。先核对各分区构建号，再去掉槽位后缀。目录名不能证明机型或地区。

```sh
python -m tools.rom_index update
python -m tools.rom_index status
python -m tools.rom_index locate --component launcher
python -m tools.rom_index compare class 'Lcom/android/systemui/SystemUIApplication;' 'Lcom/android/systemui/SystemUIService;' --exact --component systemui
python -m tools.rom_index search method 'Launcher;->onCreate' --component home --rom xaga
python -m tools.rom_index search callers 'Lcom/android/systemui/SystemUIApplication;->onCreate()V' --exact --component systemui --strict --fresh
```

- `update` 按 [SCOPES](../rom_catalog.py) 的明确路径找宿主，检查系统版本和分区一致性。只写样本父目录的 `.index`。增量更新复用未变化文件的结果，按 SHA-256 共享官方缓存。替换镜像且保留时间戳、缓存损坏或需重新取证时用 `update --rebuild`。
- 从 0.1.1 升级后运行一次 `update`。新版使用 `cache.dxa3`，缓存查询需同时传入原件。Windows 版 0.2.0 有时成功退出却未写出文件，此时工具校验原件的 DEX 条目后直接查询，`status` 中的 `direct` 单独统计这些输入。已登记的缓存损坏或丢失仍会报错。
- `search` 和 `compare` 共用检索，按内容列出所有匹配来源。用 `--rom` 按目录名子串筛选，`launcher` 同时覆盖小米和 POCO 桌面。只列发现的宿主，先用 `locate` 核对覆盖。不要用一个 ROM 的文件编号关联另一个 ROM。
- 同批可查 1–16 个不同的 `class / method / field / string / callers / callees / accesses` 同类目标。默认字面子串，`--exact` 精确匹配。每个目标在每份内容中默认返回 20 行，最多 100 行，按 `next_offset` 用 `--offset` 续查。字符串展示前 240 个字符与总长度。Windows 命令行过长时按查询拆批，保持顺序。任一批失败都不写入本轮结果。
- `DEX_STATIC` 表示通过 DEX 检查的静态命中。仅 SHA-1 头摘要不一致时标记整个宿主为 `CLUE_ONLY`，列出异常条目。用 `--strict` 排除这些宿主。DEX 头、长度、分卷序号、ZIP 条目 CRC 或 Adler-32 错误不能放行。检查不覆盖 APK 签名、其他资源及动态加载的 DEX。
- 每次查询核对选中来源及共享缓存绑定的原件。结果缓存上限 128 条，每条至多 64 KiB。`--fresh` 跳过结果复用，由官方引擎重新查询。检查 `skipped` 和分页，零行不能证明运行时不存在目标。

## 从解包目录查询

在仓库根目录运行。每次传入一个 ROM 根目录，`--query`、`--definitions`、`--callers`、`--accesses` 和 `--decode` 均可重复。相同输入和查询只处理一次。Windows 在启动 DexSQL 前报告命令行过长时，目录工具按完整 SQL 语句拆成小批，保留全部输入、顺序和行数限制，任一批失败即停止。

```sh
python -m tools.rom_catalog "$ROM" services miui-services settings --query vpn_automation_contract
python -m tools.rom_catalog "$ROM" services --query telephony_contract --query telephony_callers
python -m tools.rom_catalog "$ROM" screenshot --query screenshot_candidates
python -m tools.rom_catalog "$ROM" systemui --query bootstrap_contract --query duo_statusbar_contract
python -m tools.rom_catalog "$ROM" systemui --query systemui_interactions
python -m tools.rom_catalog "$ROM" systemui --query radio_actions --query system_toggles
python -m tools.rom_catalog "$ROM" services --query system_toggles
python -m tools.rom_catalog "$ROM" incallui --query systemui_interactions
python -m tools.rom_catalog "$ROM" systemui services --query alarm_statusbar_contract
python -m tools.rom_catalog "$ROM" systemui services --query notification_click_contract
python -m tools.rom_catalog "$ROM" miui-framework --query notification_click_contract
python -m tools.rom_catalog "$ROM" systemui plugin --query ios_volume_style_contract
python -m tools.rom_catalog "$ROM" home --query launcher_appearance_contract
python -m tools.rom_catalog "$ROM" systemui miui-services --query ui_rendering_contract
python -m tools.rom_catalog "$ROM" systemui --accesses 'Lcom/android/systemui/statusbar/policy/BluetoothControllerImpl;->mIsActive:Z'
python -m tools.rom_catalog "$ROM" services --definitions 'Lcom/android/server/TelephonyRegistry$Record;'
python -m tools.rom_catalog "$ROM" systemui --callers 'Lcom/android/systemui/SystemUIApplication;->onCreate()V'
python -m tools.rom_catalog "$ROM" systemui --decode 'Lcom/miui/clock/MiuiBaseClock;->updateTime()V'
```

`--definitions` 接受完整类、方法或字段描述符。类查询包含该类及其直接声明的成员。`--callers` 追直接调用，`--accesses` 区分读写。结果的 `source_path` 与 `entry_name` 指向声明或访问所在文件。不要把另一个 DEX 的同号索引当成同一个成员。

`--decode` 在单个宿主中按完整方法描述符查 `class_methods`，再带声明所在分卷的 `file_id` 解码。若前一分卷仅有引用，DexSQL 0.2.0 直接按方法名解码可能报未找到。指定范围内无声明时停止，有多份声明时用 `--dex` 指定要核对的分卷。查询的 `--limit` 不截断声明检查。

只传目录和作用域即可检查文件。支持 `framework`、`miui-framework`、`services`、`miui-services`、`systemui`、`plugin`、`screenshot`、`settings`、`home` 和 `security` 等作用域，完整列表见 `--help`。按 system / product 属性核对 SDK 与系统版本，只选明确的分区路径，拒绝重复候选。输出文件 SHA-256，检查主 DEX 与多 DEX 序号连续性，逐个核对 ZIP CRC、SHA-1 头摘要及 Adler-32。默认整包检查中任一失败则本批不执行查询。显式添加 `--clues` 时，单独的 SHA-1 头摘要不一致可作线索，输出标明涉及条目。此检查不覆盖 APK 资源或签名，也不能证明固件来源。需核查剩余独立输入时另起一批。使用 `--limit` 时只取样，不据此统计总量。

## 单个 DEX

部分分卷损坏时，可指定一个宿主的一个条目。工具仅将通过相同校验的该条目交给 DexSQL，输出宿主和条目的 SHA-256，退出后清除临时文件。只认根目录的标准 DEX 名称。查询零行只说明该条目未命中，不能据此判定整个宿主缺少成员。

```sh
python -m tools.rom_catalog "$ROM" systemui --dex classes.dex --query systemui_interactions
python -m tools.rom_catalog "$ROM" services --dex classes2.dex --query maintenance_targets
```

## VPN 与当前网络

`vpn_automation_contract` 先查 `services.jar` 的前台任务和 VPN 会话，以及 `miui-services.jar` 的最近任务清理入口。用 `settings` 核对系统 VPN 配置被修改、删除和重新加载的路径。可单独查询 `home` 或 `poco` 的清理请求。再从同一 ROM 的网络共享和 Wi-Fi APEX 分别提取 `javalib/service-connectivity.jar`、`javalib/service-wifi.jar`，将两个文件放在仓库外。以下 POSIX shell 示例先逐个校验 DEX，再执行查询。

```sh
for jar in "$CONNECTIVITY_JAR" "$WIFI_JAR"; do
    python -c 'import sys; from pathlib import Path; from tools.rom_catalog import dex_entries; print(dex_entries(Path(sys.argv[1])))' "$jar" || exit 1
    dexsql query -i "$jar" < tools/dexsql/vpn_automation_contract.sql || exit 1
done
```

联网服务的两种包路径均在查询范围内。位置相关字段是否可见由系统回调和调用方权限共同决定，结果需结合 [A13 样本](../../docs/rom-intelligence/A13_SAMPLES.md#vpn-自动开关) 和设备上的实际回调判断。

检查 Wi-Fi 时沿 `getWifiEnabledState` 核对状态来源。再从 `getConnectionInfo`、`getScanResults` 和 `startScan` 跟到 `WifiThreadRunner.call`，解码 `runWithScissors` 的同线程分支和 `postAndWait` 的超时处理。参见 [A13 可信网络与设备](../../docs/rom-intelligence/A13_SAMPLES.md#可信网络与设备)。

## 查询清单

| 查询 | 输入与用途 |
| --- | --- |
| `vpn_automation_contract.sql` | services 的自动 VPN 入口、设置中的系统配置读写、联网服务的网络回调和 Wi-Fi 开关状态、当前连接、扫描、等待路径与位置访问检查。 |
| `radio_actions.sql` | 分别查询 SystemUI、services、Wi-Fi APEX 的 `service-wifi.jar`、蓝牙 APEX 的 `service-bluetooth.jar`（如有）、NFC 应用和 TeleService。检查开关请求的应答、异步执行与定位和热点限制。[样本结果](../../docs/rom-intelligence/A13_SAMPLES.md#全局动作) |
| `system_toggles.sql` | 分别查询 services、miui-services、SystemUI 和设置，核对当前用户、自动亮度、旋转锁定、声音模式和颜色反转。解码后确认角度参数和屏幕效果调用顺序。[样本结果](../../docs/rom-intelligence/A13_SAMPLES.md#全局动作) |
| `alarm_statusbar_contract.sql` | services 的闹钟查询用户与 SystemUI 的闹钟、蓝牙、Wi-Fi、移动网络和电量控件。按控制器核对信号图标、左右图标组的挂接、隐藏列表和屏幕开孔布局。双排状态栏另查时钟绑定、通知父容器、系统图标动画、镜像和深色模式监听。 |
| `systemui_interactions.sql` | SystemUI 的定位控制器、磁贴、锁屏提示区、键盘返回图标、通知取色、前台状态、设备读数的工作线程和充电状态。核对网速格式、清空路径和视图样式更新，以及右侧读数的图标槽位、显示状态和深色模式监听。另查同一 ROM 的来电组件与接听入口。 |
| `duo_statusbar_contract.sql` | 按所属类和父类核对 SystemUI 的电量、网络、耳机声明、图标状态和蓝牙字段写入位置。区分蓝牙设备缓存、配对列表和实时连接状态，核对锁屏初始化入口。 |
| `ios_volume_style_contract.sql` | SystemUI 加载器、音量窗口显示与模糊、音量百分比与当前音频流、独立通知列、进度图层、临时列、原生拖动和触摸区域。 |
| `launcher_appearance_contract.sql` | 桌面图标创建、标题显示与存储、Dock 初始化和编辑、最近任务列表过滤、浮动窗口启动与动画、横向最近任务卡片、缩放与触摸入口。 |
| `ui_rendering_contract.sql` | 按宿主分别查 SystemUI 模糊、桌面手势与动画、分屏、截图超时与无障碍延时的初始化。用 `decode` 复核分支、字段流向与异步回调。 |
| `screenshot_candidates.sql` | 分别用 `screenshot` 和 `gallery` 查看截图保存方法及其直接调用方、相册截图目录的声明和读写。按来源、DEX 和方法编号区分候选，用 `decode` 复核位图、流与压缩质量。 |
| `definition_sources.sql` | 宿主、插件 / split、必要 framework 的 DEX 来源。 |
| `bootstrap_contract.sql` | A13 Application.attach、SystemUIApplication.onCreate 和 CentralSurfacesImpl.start 的声明、来源及上下文读取。 |
| `apk_hook_api_definitions.sql` | R8 模块 APK 或 DEX；Hook API 为 compileOnly，结果应为零行。 |
| `apk_settings_api_refs.sql` | Manifest 入口的直接 Hook API 调用 / 类型引用，配合 mapping 与类加载测试。 |
| `hook_api_calls.sql` | 模块对原生 Hook API 102 的调用；核对 setId / getId，replaceHook 应为零。 |
| `native_hook_ids.sql` | 最终 R8 DEX 的两个 A13 基础设施 ID；结合相同产物 mapping 归属安装器，不证明设备回读结果。 |
| `telephony_contract.sql` / `telephony_callers.sql` | 同一 ROM 的 services.jar；API 33 监听记录、分发器及直接调用链。 |
| `notification_channel_contract.sql` | 同一 ROM 的 SystemUI、Settings、boot framework；渠道设置 ABI 与公开入口，配合 Manifest 与 decode。 |
| `notification_click_contract.sql` | SystemUI 的通知点击、代发包名与原生窗口参数，services 的分享入口。按需单独查询 framework 和 miui-framework 的声明。 |
| `maintenance_targets.sql` | 核对 services、miui-services、miui-framework、Home、安全中心和 SystemUI 的声明与实际调用，包括熄屏按键、最近任务启动选项、浮动窗口尺寸、全屏转场和分屏、独立通知音量、手电筒状态、指纹反馈、菜单和强制关闭签名、应用列表排序、详情页传参、菜单点击和应用启用状态检查、侧边栏控件与采样器的调用、电池处理方法读取的弱引用、亮度滑杆的归属、边距、触摸分发、镜像窗口显示顺序和提交。见 [样本结果](../../docs/rom-intelligence/A13_SAMPLES.md)。 |

1. 先查 [A13 样本](../../docs/rom-intelligence/A13_SAMPLES.md) 与 Hook 调用者。输入、范围和结果已确认则直接复用。来源更换或缺失的 DEX 影响结论时，核对 SHA-256、ZIP 条目 CRC 和有关 DEX 的头摘要。输出成功仍可能来自损坏条目。
2. 先找定义，记录宿主、split 和 `dex_files.entry_name`；已知描述符直接筛选。发现候选可搜名称或具体调用者，再按完整成员描述符及 ClassLoader 绑定。依赖关系按 `file_id` 连接。比较不同 ROM 只用完整描述符与输入身份。
3. 同一输入批量查询。CLI 每个 `--sql=` 一条语句，同次调用可多次指定，MCP 复用 `dataset_id` 后关闭。只在调用、字段访问或常量仍不明确时 decode 选中的方法。Manifest 和资源用对应 DexSQL 接口。
4. 只保存复查所需的依据，包含输入、定义 DEX、完整成员、用来确认语义的调用或字段、A13 Hook 和样本覆盖。损坏范围的正命中仅作线索，零结果仍未知。运行时结论依照 [证据等级](../../COMPATIBILITY.md#证据等级)。

资源表、Manifest 和产物类归属需要对应的 APK 或独立输入。裸 R8 DEX 可核对定义与直接引用。
