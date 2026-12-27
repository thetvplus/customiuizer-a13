# DexSQL 开发查询

使用现有 [DexSQL](https://github.com/LSPosed/dexsql-release) CLI 或 MCP 做离线开发取证。查询已在 0.1.1 的表结构上使用，先以已安装版本的 `tables` 或 MCP `describe_table` 确认。ROM、DEX、私有索引和 mapping 留在仓库外。

## 从解包目录查询

在仓库根目录运行。将 DexSQL 放入 PATH 或设置 `DEXSQL_EXE`。每次传入一个 ROM 根目录，`--query`、`--definitions`、`--callers` 和 `--accesses` 均可重复。相同输入和查询只处理一次。Windows 在启动 DexSQL 前报告命令行过长时，目录工具按完整 SQL 语句拆成小批，保留全部输入、顺序和行数限制，任一批失败即停止。

```sh
python -m tools.rom_catalog "$ROM" services --query telephony_contract --query telephony_callers
python -m tools.rom_catalog "$ROM" screenshot --query screenshot_candidates
python -m tools.rom_catalog "$ROM" systemui --query bootstrap_contract --query duo_statusbar_contract
python -m tools.rom_catalog "$ROM" systemui --query systemui_interactions
python -m tools.rom_catalog "$ROM" systemui services --query alarm_statusbar_contract
python -m tools.rom_catalog "$ROM" systemui services --query notification_click_contract
python -m tools.rom_catalog "$ROM" miui-framework --query notification_click_contract
python -m tools.rom_catalog "$ROM" systemui plugin --query ios_volume_style_contract
python -m tools.rom_catalog "$ROM" home --query launcher_appearance_contract
python -m tools.rom_catalog "$ROM" systemui --accesses 'Lcom/android/systemui/statusbar/policy/BluetoothControllerImpl;->mIsActive:Z'
python -m tools.rom_catalog "$ROM" services --definitions 'Lcom/android/server/TelephonyRegistry$Record;'
python -m tools.rom_catalog "$ROM" systemui --callers 'Lcom/android/systemui/SystemUIApplication;->onCreate()V'
```

`--definitions` 接受完整类、方法或字段描述符。类查询包含该类及其直接声明的成员。`--callers` 追直接调用，`--accesses` 区分读写。结果的 `source_path` 与 `entry_name` 指向声明或访问所在文件。不要把另一个 DEX 的同号索引当成同一个成员。

只传目录和作用域即可检查文件。支持 `framework`、`miui-framework`、`services`、`miui-services`、`systemui`、`plugin`、`screenshot`、`settings`、`home` 和 `security`。按 system / product 属性核对 SDK 与系统版本，只选明确的分区路径，拒绝重复候选。输出文件 SHA-256，检查主 DEX 与多 DEX 序号连续性，逐个核对 ZIP CRC、SHA-1 头摘要及 Adler-32。默认整包检查中任一失败则本批不执行查询。此检查不覆盖 APK 资源或签名，也不能证明固件来源。需核查剩余独立输入时另起一批。使用 `--limit` 时只取样，不据此统计总量。

## 单个 DEX

部分分卷损坏时，可指定一个宿主的一个条目。工具仅将通过相同校验的该条目交给 DexSQL，输出宿主和条目的 SHA-256，退出后清除临时文件。只认根目录的标准 DEX 名称。查询零行只说明该条目未命中，不能据此判定整个宿主缺少成员。

```sh
python -m tools.rom_catalog "$ROM" systemui --dex classes.dex --query systemui_interactions
python -m tools.rom_catalog "$ROM" services --dex classes2.dex --query maintenance_targets
```

## 查询清单

| 查询 | 输入与用途 |
| --- | --- |
| `alarm_statusbar_contract.sql` | services 的闹钟查询用户与 SystemUI 的闹钟、蓝牙、Wi-Fi、移动网络和电量控件。 |
| `systemui_interactions.sql` | SystemUI 的定位控制器、磁贴、锁屏提示区、键盘返回图标和通知取色。 |
| `duo_statusbar_contract.sql` | 按所属类和父类核对 SystemUI 的电量、网络、耳机声明、图标状态和蓝牙字段写入位置。 |
| `ios_volume_style_contract.sql` | SystemUI 加载器、音量窗口显示与模糊、独立通知列、进度图层、临时列、原生拖动和触摸区域。 |
| `launcher_appearance_contract.sql` | 桌面图标创建、标题显示与存储、Dock 初始化和编辑、横向最近任务卡片、缩放与触摸入口。 |
| `screenshot_candidates.sql` | 截图保存方法及其直接调用方。按来源、DEX 和方法编号区分候选，用 `decode` 复核位图、流与压缩质量。 |
| `definition_sources.sql` | 宿主、插件 / split、必要 framework 的 DEX 来源。 |
| `bootstrap_contract.sql` | A13 Application.attach、SystemUIApplication.onCreate 和 CentralSurfacesImpl.start 的声明、来源及上下文读取。 |
| `apk_hook_api_definitions.sql` | R8 模块 APK 或 DEX；Hook API 为 compileOnly，结果应为零行。 |
| `apk_settings_api_refs.sql` | Manifest 入口的直接 Hook API 调用 / 类型引用，配合 mapping 与类加载测试。 |
| `hook_api_calls.sql` | 模块对原生 Hook API 102 的调用；核对 setId / getId，replaceHook 应为零。 |
| `native_hook_ids.sql` | 最终 R8 DEX 的两个 A13 基础设施 ID；结合相同产物 mapping 归属安装器，不证明设备回读结果。 |
| `telephony_contract.sql` / `telephony_callers.sql` | 同一 ROM 的 services.jar；API 33 监听记录、分发器及直接调用链。 |
| `notification_channel_contract.sql` | 同一 ROM 的 SystemUI、Settings、boot framework；渠道设置 ABI 与公开入口，配合 Manifest 与 decode。 |
| `notification_click_contract.sql` | SystemUI 的通知点击、代发包名与原生窗口参数，services 的分享入口。按需单独查询 framework 和 miui-framework 的声明。 |
| `maintenance_targets.sql` | 核对 services、Home、安全中心和 SystemUI 的声明与实际调用，包括熄屏按键、手电筒状态、指纹反馈、菜单和强制关闭签名、电池处理方法读取的弱引用、亮度滑杆的触摸和提交。见 [样本结果](../../docs/rom-intelligence/A13_SAMPLES.md)。 |

1. 先查 [A13 样本](../../docs/rom-intelligence/A13_SAMPLES.md) 与 Hook 调用者。输入、范围和结果已确认则直接复用。来源更换或缺失的 DEX 影响结论时，核对 SHA-256、ZIP 条目 CRC 和有关 DEX 的头摘要。输出成功仍可能来自损坏条目。
2. 先找定义，记录宿主、split 和 `dex_files.entry_name`；已知描述符直接筛选。发现候选可搜名称或具体调用者，再按完整成员描述符及 ClassLoader 绑定。依赖关系按 `file_id` 连接。比较不同 ROM 只用完整描述符与输入身份。
3. 同一输入批量查询。CLI 每个 `--sql=` 一条语句，同次调用可多次指定，MCP 复用 `dataset_id` 后关闭。只在调用、字段访问或常量仍不明确时 decode 选中的方法。Manifest 和资源用对应 DexSQL 接口。
4. 只保存复查所需的依据，包含输入、定义 DEX、完整成员、用来确认语义的调用或字段、A13 Hook 和样本覆盖。损坏范围的正命中仅作线索，零结果仍未知。运行时结论依照 [证据等级](../../COMPATIBILITY.md#证据等级)。

资源表、Manifest 和产物类归属需要对应的 APK 或独立输入。裸 R8 DEX 可核对定义与直接引用。
