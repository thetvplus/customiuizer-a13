# A13 开发与构建

| 工具 | 当前配置 |
| --- | --- |
| Gradle / AGP | 9.9.4 / 9.5.3 |
| CI JDK / Java target | Temurin 27.0.1.1+4 / 27 |
| Kotlin compiler / language / API / JVM target | 2.5.0 / 2.5 / 2.5 / 27 |
| Android compile / min / target SDK | 37.2 / 33 / 34 |
| SDK Build Tools | 37.0.0 |
| Lint 专用 ASM | 9.11.1 |
| libxposed API / service | 102.0.0 / 102.0.0 |

AGP 使用内置 Kotlin。根构建脚本指定编译器版本。Java 和 Kotlin 统一生成 JVM 27 字节码，D8 / R8 转换为 Android 13 可用的 DEX。应用模块无需 `org.jetbrains.kotlin.android`，不使用 `android.builtInKotlin=false` 或
`android.newDsl=false`。Kotlin runtime 仍由版本目录与 BOM 管理。

CI 通过 [Android CLI](../tools/ci_install_android_sdk.sh) 安装固定平台与构建工具。ASM 约束仅作用于 `androidLintTool`，确保 Lint 能读取 JVM 27 的类文件，不改变 APK 依赖。

设置端使用 AndroidX Core KTX 1.20.0、Lifecycle Runtime Compose 2.11.1 和 Compose BOM 2026.12.00，Compose 编译器与 Kotlin 同版。AndroidX Annotation 和 RecyclerView 在[版本目录](../gradle/libs.versions.toml)中直接声明。设置页用 RecyclerView 的 AdapterDataObserver 监听 PreferenceGroupAdapter，界面仍由 Compose 绘制。

CI 使用 [.python-version](../.python-version) 指定的 Python 3.15.3。本地构建支持 Python 3.12 及以上，默认执行 `python`，可通过 `PYTHON` 指定可执行文件。Gradle 的 `:app:generateSettings` 自动调用 [tools.generate_settings](../tools/generate_settings.py)，生成目录位于 `app/build/generated/source/settings`。只修改 XML 和路由源文件即可。

本地使用仓库 Gradle Wrapper 与 JDK 27.0.1.1，将 `ANDROID_HOME` 指向含所需 SDK 的目录。
构建配置、版本目录和 [CI 安装脚本](../tools/ci_install_android_sdk.sh) 是版本与 SDK 包标识的依据。
检查选择、定向命令和复用条件见 [TESTING](TESTING.md)。

Hook API 为 `compileOnly`，Service 为设置端运行依赖。产品支持范围见 [COMPATIBILITY](../COMPATIBILITY.md)。
`compileSdk` 决定编译可见的 API。`minSdk=33` 保留 Android 13 安装能力，`targetSdk=34` 与发行元数据及兼容合同一同维护。

构建脚本的 classpath 和 `androidLintTool` 分别约束宿主依赖版本。应用依赖由版本目录和应用构建脚本管理。
升级依赖后为实际解析的构件更新 `gradle/verification-metadata.xml`，包含 Windows 与 Linux 使用的 AAPT2。
正常门禁使用严格校验，Wrapper 使用官方分发与固定 SHA-256。
配置缓存与构建缓存保持启用，不要求反复 clean。

普通 CI 用 `:app:assembleDevelop :app:lintVitalDevelop` 检查无签名的 `-develop.apk` 与 R8 映射。该产物只供检查。正式流程及恢复见 [A13_RELEASE](A13_RELEASE.md)。

版本说明见 [AGP 9.5](https://developer.android.com/build/releases/agp-9-5-0-release-notes)、
[内置 Kotlin](https://developer.android.com/build/migrate-to-built-in-kotlin)、
[Gradle 9.9.4](https://docs.gradle.org/9.9.4/release-notes.html) 和
[Temurin 27](https://adoptium.net/temurin/releases/?package=jdk&version=27)。

## Kotlin 与 Java 边界

生产代码使用 Kotlin。仅保留三个 Java 入口或工具类。`MainModule` 负责 libxposed 入口，`XposedHelpers` 和 `MemberUtilsX` 保留反射与重载解析行为。测试宿主和框架桩按目标 JVM 签名选择语言。

Hook 回调只读参数用 `getArg(index)`，数量用 `getArgsCount()`。写入参数才访问 `args`，避免只读调用复制数组和重新传参。变更后按[测试说明](TESTING.md)验证原调用次数、异常传播和回调释放。

## Git 与 Actions 维护

主线只合入发行 PR。日常开发用草稿 PR，版本准备完成再转为待审。一次 Squash 生成一条 `Release <versionName>` 主干提交。日常版逐版保留，只有[月度定版](A13_RELEASE.md#月度定版)和受保护的发布前回滚可以按精确 SHA 租约改写当月历史。Actions 默认只读，引用完整提交 SHA。允许 GitHub 自有 Actions 和已核对的 Android SDK、Gradle 配置与依赖提交 Actions。升级前核对实际工作流和仓库白名单。

`main` 是唯一长期稳定线。续作沿用现有分支。新任务从已核对的完整 SHA 创建 `codex/a13-*` 分支，后缀简述改动。推送后读回远端 SHA，向主线提交 PR。合并按 [AGENTS](../AGENTS.md) 核对授权。GitHub 在合并后自动删除同仓 PR 的头分支。

`recovery/**` 属于月度恢复证据，不纳入分支清理。发行标签和已定版提交永久保留。手工清理前列出本地工作树、远端分支的完整 SHA、开放 PR 和保护规则。已合并的分支可退役；Squash 合并以已合并 PR 的头、合并 SHA 和后续主线实现为证据。旧分支有未整合成果、被使用或归属不明时保留。退役分支有主线无法直接到达的历史时，先记录 ref / SHA，并在仓库外创建和验证可恢复的备份。删除前核对 ref 仍指向已审定的 SHA；读回远端和本地状态。工作树有未知修改或仍在使用时退出清理。

整理 Actions 只删除已完成且有替代证据的记录，例如已合并任务的迭代 CI、同 SHA 重复定时检查、已被成功发布取代的跳过记录。留存：

- 当前 `main` 的 A13 CI，以及具备发行或恢复用途的精确 SHA 的构建、测试和 R8 证据；
- 月度定版、恢复操作及其准备和最终 SHA 的 CI 记录。清理历史 Release 不改变原构建证据的保留范围。
- 发布页和元数据引用的 Signed Build、原始 attempt、未过期签名 Artifact、对应 A13 CI 和 Stable Release；
- 最近一次主线验证、仍在运行的任务、开放 PR 检查和未处置故障的代表性记录。

先按 Run ID 盘点，与发布记录、Artifact 及任务引用对照，再复核要删除的项。GitHub 删除运行时也删除其日志和 Artifact；元数据清单仅用于追溯。清理后读回保留项和删除结果。签名与恢复参见 [A13_RELEASE](A13_RELEASE.md#幂等与失败恢复)。
