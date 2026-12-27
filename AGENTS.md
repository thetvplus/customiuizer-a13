# AGENTS.md · 米客 A13

**先解决正确的问题。** 明确触发、预期和完成条件，沿调用链检查输入、所有者、失败和释放。先做能区分根因的检查，有证据缺口再扩大范围。同一根因的回归一并修复。

## 工程判断

- 当前用户要求优先。续作沿用已核实的工作树、分支、授权和证据。规则和输入未变时直接复用。已知路径直接查源码，历史记录供追溯。
- 名称直述用途。界面优先使用系统已有叫法，说明只补适用条件、操作或后果。代码按职责和生命周期命名，避免重复上下文、历史代号和空泛分层。
- 先取消无效工作。能直调就直调，状态能推导就不保存。复用宿主对象和生命周期。相同输入避免重做布局、重启计时器或唤醒线程。新监听器要有明确的安装和释放时机。优化须保留功能、手势、兼容性和用户控制。
- 移除废弃项前核对调用方、反射字符串、Manifest、XML、生成代码、JNI、R8 和旧备份。同步删除失去对象的测试、数据和说明。生产源码不为测试保留替身、采样或过时实现。
- 保留 PrefMap、ResourceHooks、ProcessRouter、PreferenceBootstrap 职责。生产代码用 Kotlin，[三个 Java 边界](docs/DEVELOPMENT.md#kotlin-与-java-边界)保持原签名。设置按[架构](ARCHITECTURE.md#设置界面)使用 Compose。复用 AndroidX Preference 的存储、依赖和 XML 定义，页面分组与搜索从同一来源推导。宿主进程保持原生 View / Canvas。

## 产品和兼容性

- 支持 Android 13，主目标 MIUI 14，HyperOS 1 为实验兼容。包名 `tv.withaibuild.customiuizer.r13`，ABI `arm64-v8a`。生产入口要求 libxposed API 102；最低及目标值以 [模块元数据](app/src/main/resources/META-INF/xposed/module.prop) 和 [兼容说明](COMPATIBILITY.md) 为准。A14 的生产分支、APK、签名和运行库独立，Android 14+ 与灵动额头不进入 A13。
- 运行时保持原调用、异常与所有权合同。功能按所属进程和 ClassLoader 安装，关闭时不启动业务工作。冷路径准备稳定成员，热路径读取已准备的有界状态。详见 [架构](ARCHITECTURE.md)。
- 以 A13 当前源码和宿主行为为准。对齐 A14 时区分主线和开放分支，核对相同触发、版本和回退。移植按 [A13_PARITY](docs/A13_PARITY.md) 分类，语义有疑问再查 MonwF 和 A13 历史。ROM 取证按需使用 [DexSQL](tools/dexsql/README.md)。
- 按 [TESTING](docs/TESTING.md) 从 Quick 选到 Standard / Deep，保留有效断言和独立门禁。分别报告静态与构建结果，ROM、日志和设备结论遵循 [证据等级](COMPATIBILITY.md#证据等级)。

## 协作和发行

- 新任务先核对 Git 根目录、工作树、远端及完整基线，按[分支约定](docs/DEVELOPMENT.md#git-与-actions-维护)协作。保护未知修改和已有工作树，禁止破坏性 reset、无差别 clean 和常规强推。仅[月度定版](docs/A13_RELEASE.md#月度定版)或其发布前回滚经当次明确授权及审批，才允许专用工作流按精确 SHA 租约改写当月主线，永久保留此前月度提交和原始标签。完整审阅 diff 并验证后，按授权提交、推送、核对远端和跟进 PR 检查。只读或本地停止点优先。合并 `main` 须用户要求。交付注明基线、最终 SHA、提交及待验范围。
- 仅在当前发行授权下变更正式版本、签名、打 tag 或发布，遵循 [A13_RELEASE](docs/A13_RELEASE.md)。日常版 `rYYMM.N` 按 UTC 月份逐版累计，每版只合入一条主干提交。定版 `rYYMM` 先汇总双语日志，再收敛当月，双仓验证成功后才删除旧 Release。两类版本的 versionCode 都严格递增。APK、签名材料、ROM、DEX、日志、trace 和 mapping 留在仓库外。公开内容只写必要结论，隐去本机路径、账号、凭据和设备标识。

仓库清理按 [Git 与 Actions 维护](docs/DEVELOPMENT.md#git-与-actions-维护) 执行。编写或更新文档从 [文档规范](docs/DOCS_STYLE.md) 进入；实施与只读审查按 [项目 Skills](.agents/skills/README.md) 分流。
