# A13 签名、发布与恢复

## 范围与基线

日常发行按版本保留主干提交和两仓 Release。月度定版由获当次授权的维护者显式触发，收敛范围止于当月首个日常版的父提交。每次签名和发布都核对最终 `main`、完整 CI、版本递增和原始产物。月度历史操作、签名、发布共用 `a13-release-publish` 并发组，不取消运行中的操作。
用户安装与签名迁移见 [兼容说明](../COMPATIBILITY.md#签名与升级)。

当前正式版通过 [源码 Releases](https://github.com/thetvplus/customiuizer-a13/releases/latest) 与 [Xposed Releases](https://github.com/Xposed-Modules-Repo/tv.withaibuild.customiuizer.r13/releases/latest) 发布。发布页与 `build-metadata.json` 记录实际构建来源。定版保留早期标签指向的源码，已有 APK 的来源身份保持不变。

r13.14.1 的封版与单次授权属于 [历史交接](https://github.com/thetvplus/customiuizer-a13/blob/78fe48b3ea1f7fa8637215a26025ff464ad25708/docs/A13_RC.md)。
现行发行规则以三个受保护工作流、`tools/release-policy.json` 和实际回执为准。

2026-10-24 已分别下载两仓的正式 r13.13.0 APK：文件均为 2,726,322 字节，SHA-256 均为
`b064712965098b9013a27dc448478afdf208c150aea00654960834b87a5dc47c`；Android apksigner
验证 v2 签名、单签名者及证书 SHA-256：

`c0eff2dc4e662717195490da78b12a984c6f2e6bd38acf4edad14d53e3d22e70`

公开指纹及基线固定在 `tools/release-policy.json`。不生成替代私钥，不更改包名或 SDK 绕过校验。
升级 Build Tools 时，用上一版正式 APK 复查 `verify_apk`。36 的 `Signer #1` 和 37 的 `V2 Signer:` 都必须对应唯一签名者、同一证书和有效 v2 签名。

## 版本号

| 场景 | 版本与提交 | 处理范围 |
| --- | --- | --- |
| 日常发行 | `rYYMM.N`，如 `r2612.1`、`r2612.2` | 按源码首次公开的 UTC 月份从 1 递增。一版一次 Squash PR，主干增加一条提交，两仓追加 Release。 |
| 月度定版 | `rYYMM`，如 `r2612` | 只关闭最新日常版本所属月。当月所有日常提交和定版准备提交由一条 `Release r2612` 替换。 |
| 下月 | `r2701.1`、`r2701.2` → `r2701` | 以原 `r2612` 为父提交，保留其 SHA 和全部祖先。 |

`versionCode` 每次发行都严格增加，定版也要增加。已定版的月份不得再发日常版。没有定时任务，跨月不会自动定版。新月份日常版发布前可以关闭上一开放月，发布后不追溯改写更早的日常系列。旧 `r13.x.y` 仍可核验。

运行 `python tools/check_release_metadata.py --next` 预览日常版，`--monthly` 预览可关闭的月份。开发阶段用草稿 PR 收集变更。获得发行授权后同步 Gradle 和双语 CHANGELOG，运行 `python tools/check_release_metadata.py`。日常版仅在两份日志顶部各增加同版本的一节。将 PR 标题改为 `Release <versionName>` 再转为待审，合入时保留该标题。上版尚未发布或上次定版双仓清理未完成时，下一发行 PR 无法通过检查。跨月尚未公开的日常候选须重新核对月份。

## 月度定版

1. 确认上一日常版在两仓均发布成功，复审本月 PR、实际差异和 Actions。定版准备分支同时纳入最后修正，在「未发布」和「Unreleased」记录新增内容。运行 `python tools/monthly_notes.py rYYMM` 预览，明确授权后加 `--write` 更新版本与双语草稿。工具按新到旧合并同名分类和重复条目，保留此前月份的原文。逐项核对已撤回、被替代和仍有效的变化，归并相近分类，精简中英文并校准两边事实、适用条件和升级提示。Release Notes 取自最终两节并附精确源码和构建链接。
2. 定版 PR 走同样的 `fast` 和 Squash 审查。准备提交仍直接接在最后一个日常版后面，CI 通过也只会提示等待，禁止在此 SHA 上签名。暂停其他合入，核对部署前提和准确的准备 SHA。
3. 从原仓库 `main` 手动运行 [A13 Monthly Release](../.github/workflows/a13-monthly.yml)，填写 `finalize rYYMM from <准备提交的 40 位 SHA>`，经独立环境审批。核对上版两仓 Latest、Tag、当月连续序号、单父提交、版本号、双语历史和边界。陌生提交、合并、缺号、重复月份、错误 Tag、浅克隆均停止。
4. [历史校验](../tools/release_history.py)复用准备提交的完整树、作者及提交时间，只连接当月之前的原提交。首月唯一例外是既有根 `3e457309af0233c009fdeb23b288d710f912f595` 与旧 `r2612.2` 标签源码 `f26f97f57c08fb6e6296aed98b8abd0ee2ac8651`。首月从双语日志汇总 `r2612.1` 起的记录，允许本次月度提交无父节点。绝不移动旧标签。
5. 工作流用精确旧 SHA 租约，原子建立 `recovery/rYYMM/<最终 SHA>` 指向准备提交并更新 `main`。任何引用冲突都停止。读回两端后等待最终 SHA 重新通过完整 CI。签名与发布重新从恢复分支推导同一提交，核验文件树和父节点。仅签发最终 SHA，月度发布限定 `both`。
6. 双仓公开后重读两边 Latest、Tag、源码、双语说明、APK 和元数据并重新下载核对字节。逐页检查此前的 Release 清单，按原 ID 删除两仓全部较早 Release，最终各保留本次定版。逐项核对主干、两仓 Latest 和旧记录。未知版本、草稿、不可变记录或并发变化均停止。保留所有 Git 标签、恢复分支、历月提交、构建证据和两仓各自的默认分支职责。

## Environment 与权限

三个 Environment 均禁止管理员绕过，仅允许类型为 branch 的精确 `main`，不允许 tag 或通配分支。签名和发布环境不配置 required reviewers，历史操作环境必须配置审批人。脚本在操作前读回规则。
Secrets 仅检查名称和所在范围，不读取、打印或导出明文。

| Environment | Secrets | 使用范围 |
| --- | --- | --- |
| `release-signing` | `A13_KEYSTORE_BASE64`、`A13_STORE_PASSWORD`、`A13_KEY_ALIAS`、`A13_KEY_PASSWORD` | Signed Build 的单个 build 步骤 |
| `release-publishing` | `A13_XPOSED_RELEASE_TOKEN` | Stable Release 的单个 publish 步骤 |
| `release-history` | `A13_HISTORY_DEPLOY_KEY` | Monthly Release 的单个 history 步骤 |

跨仓 token 需要 Xposed A13 仓库 Contents write；向其推送包含工作流的源码提交时还需要 Workflows write，
以及组织要求的授权。源码仓库使用该 job 的 GitHub token；跨仓 token 不进入签名 job。
保留已有普通仓库 Secrets 时须自行核对用途；独立发布流程不引用旧的通用签名 Secret。

## 操作顺序

1. PR 通过 `fast` 后，在获得当前合并授权并完成检查的前提下 Squash merge。普通 CI 始终无签名。
2. 等待最终 main 的 A13 CI 成功。主干推送不按文件路径过滤，定版前后即使文件树相同也重新运行。
   签名脚本独立核对仓库 ID、workflow ID/path、原生 main、完整 SHA、当前 attempt、job 及必要步骤，
   不接受 PR Merge SHA、历史 SHA、Fork、取消、失败或 skipped job。
3. 默认由 **A13 CI** 在 main 成功后通过 `workflow_run` 自动触发 **A13 Signed Build**。无密钥 validate 校验事件源、原生 main/CI、版本及环境；只有新版本才进入签名。可选从 main 手动运行 Signed Build，提供最终 main 的完整 SHA。
   `release-signing` 不再需要逐次人工审批；签名前重新检查 main、CI、Environment 和发布版本。
4. 先在临时 Gradle home/project cache 运行无密钥 `:app:help -PofficialRelease=false`，
   公开其下载/配置诊断；子进程不继承签名 Secret、GitHub Token 或签名配置路径，预检失败不加载密钥。
   之后才将 Base64 严格还原到临时 `release.p12`，用 PKCS12 导出公开证书并核验指纹，
   生成正确 Java Properties 转义的临时配置。密码不进入命令行；Gradle 子进程不继承四个 Secret，
   禁用构建/配置缓存、后台 daemon 和 scan，复用同一次预检的临时 Gradle 目录，退出时全部清理。
   构建输出被捕获，失败只显示操作失败，避免诊断泄露签名值。
5. 只执行一次正式 `assembleRelease` 与 `lintVitalRelease`。finally 和 always 清理临时材料。
   runner 被强制终止时依赖 GitHub 托管临时 runner 的销毁，不使用自托管 runner。
6. 校验正式标志、applicationId、版本、SDK、arm64-v8a、zipalign、v2 签名、证书、libxposed 入口、
   R8 输出，以及 APK 内完整 `sourceCommit`。APK 和元数据共同生成并验证 GitHub SLSA 来源证明。
7. Artifact 名为 `a13-signed-<run_id>-<attempt>`，工作流请求保留 14 天，受仓库上限约束。实际到期时间见 Artifact 的 `expires_at`。严格保留以下五个文件：

   - `CustoMIUIzer-A13-<versionName>.apk`
   - `SHA256SUMS`
   - `build-metadata.json`
   - `release-notes.md`（双语、摘要和来源）
   - `attestation.sigstore.json`

   构建元数据使用 schema 2，仍绑定完整 source SHA、原始 Run ID/attempt、APK 大小、hash、证书
   以及双语说明 hash。改名不放宽来源校验；旧 schema / SHA 后缀文件名会被拒绝。

8. 自动签名构建成功后，`workflow_run` 自动启动 **A13 Stable Release**，绑定触发它的原始 `build_run_id`，验证 Artifact、来源证明、SHA、证书及两仓发布权限，然后自动选择 `both`。
   `release-publishing` 不再需要逐次人工审批。保留手动恢复模式：默认 `actions-only` 只验证；选择 `source` 或 `both` 时仍须填写 `publish <versionName> from <build_run_id>`。

发布 job 在验证后重新获取原始 Artifact，比较前后 source SHA、APK hash、run attempt、Artifact ID。
下载还核对 Artifact ZIP digest、APK、元数据、完整来源证明（包括仓库 ID、workflow、ref、SHA、run、attempt）
和精确源码的版本、双语日志。文件集合为严格白名单，不接受被替换或损坏的产物。

## 幂等与失败恢复

- 源码 tag 用 `<versionName>`，Xposed tag 用 `<versionCode>-<versionName>`，均指向相同 source SHA。
- `both` 始终先发布源码仓库，再同步 Xposed；两仓上传原始 Artifact 的完全相同字节。
- 新 Release 标题使用核验过的版本名。先创建 draft，严格上传并下载核验 APK 和 `build-metadata.json`
  两个附件，最后发布为 `draft=false`、`prerelease=false`、Latest。完整 SHA256SUMS、双语说明文件及
  attestation 保留于原始 Actions Artifact；发布前仍必须验证全部五个文件和来源证明。
  双仓使用相同标题、双语正文和完全相同的 APK/元数据；恢复时也只接受这个精确附件集合。
- 已存在的 tag 指向不同 SHA，或同名资源内容不同，立即终止。禁止移动标签或覆盖资源。只有双仓完成月度复验才进入历史 Release 清理。
- 已有完整正式源码 Release 时跳过签名与晋升。只有 tag 或存在 draft 时，停止签名并使用原始候选产物恢复。
- 相同 SHA 已有成功签名的候选产物时，重复触发跳过签名与晋升。恢复时使用原成功 Signed Build 的 Run ID，不重跑该构建。
- 已有完全一致的正式 Release 只读验证；已有一致的 draft 仅补上传缺失文件，下载全部核验后发布。
- 源码成功、Xposed 失败会明确报告部分成功，保留已成功的 Release。重新运行 Promote Release，
  仍选择**原始成功 Signed Build**；不重新构建、不重新签名。日常源码版已发布且完全一致时允许 main 前进后恢复同步。月度恢复要求 main 仍在定版 SHA。
- 旧 Artifact 已过期、缺失，或重跑 Signed Build 导致 attempt 改变时，自动恢复失败，不能以重建冒充原始产物。
  应在原始 Artifact 到期前恢复，并保存原始公开产物。现有流程不从未知本地 APK 恢复。
- 新发布不能回退到已有更高版本；versionCode 必须高于现行正式版本。只支持正式发行状态，
  不自动改变现有 draft/prerelease 以绕过冲突。

### 月度故障处理

- 原子推送报错时先读回 `main` 和恢复分支。若仍是准备 SHA，修复前置条件后重新确认。若已变成预期最终 SHA，核对恢复分支并沿该 SHA 接续。若出现其他 SHA，停止处理，禁止重试覆盖。
- 准备和最终 CI 或签名前置失败可在同一 SHA 重跑验证。需撤回且两仓都没有本次 Tag 和 Release 时，在同一审批入口填写 `rollback rYYMM from <当前 main 的 40 位 SHA>`。准备阶段取消时先在同一次原子更新中保存准备提交。租约只允许从已核实的准备或最终 SHA 回到最后的日常版，准备树仍可从恢复分支取回。撤回后旧候选失效。
- 任何一仓出现本版 Tag、草稿或公开记录，禁止历史回滚。使用原始 Signed Build 和 `both` 恢复。双仓复验前不删除旧 Release。删除操作跨仓无法原子回滚，若中断则保留成功项，排除故障后从原始候选重验两仓并清理剩余项，完成前不要合入下一版。旧标签可以追溯源码，不能恢复已删除的二进制附件，需留存的产物应在定版前归档。

## English operations

Daily releases (`rYYMM.N`) accumulate one main commit and one Release per repository. A reviewed monthly preparation (`rYYMM`) waits for explicit A13 Monthly Release dispatch. The final commit retains the reviewed tree and the previous boundary SHA. Only this new SHA enters signing. Both public copies must pass verification before earlier Releases are removed. Git tags stay in place. Recovery before tagging uses the exact final SHA. After tagging, retry only the original signed candidate.

By default, a successful native A13 CI on the latest main triggers A13 Signed Build via workflow_run; a successful signed build triggers A13 Stable Release, which promotes the original verified artifact to both source and Xposed repositories. No per-release human Environment reviewers or authorization phrase are required for this trusted chain. Manual dispatch remains for recovery and still requires explicit source SHA or original signed build ID, and manual publication authorization.

The history credential is confined to the separately reviewed release-history Environment. Before enabling unattended releases, remove Required reviewers in GitHub Settings → Environments for release-signing and release-publishing, while retaining exact main-only deployment branch policies, disabled admin bypass, scoped secrets, and all provenance and certificate verification. Reviewers are mandatory for history operations and disabled for the two automatic environments.

A13 CI produces an unsigned inspection APK. The signed artifact uses one exact source SHA, native CI proof, a fixed Android signing certificate, GitHub provenance, strict five-file allowlist, and immutable attempt/artifact checks. Both repositories receive exactly the same verified bytes. A partial Xposed failure must be recovered from the original artifact, without rebuild or re-sign.


## main Ruleset

[主线规则](a13-main-ruleset.json)对应 `A13 main safety`（ID `25766547`）。禁止删除和强推，保持线性历史，须经 PR 并使用 Squash。无绕过者。要求 GitHub Actions（15368）的 `fast` 成功，分支跟上最新 main，审阅意见完成处理。
这是默认保护基线。月度操作单独授权，仅在审批窗口为源码仓配置一次性可写部署密钥，私钥只放在受审批的 `release-history`。GitHub 的 DeployKey 规则例外覆盖本仓全部部署密钥，启用前及审批前必须确认没有其他可写部署密钥。保存原规则并检查差异，除 DeployKey 例外外保持主干规则不变。内置 `GITHUB_TOKEN` 只读。操作后无论成败均立即撤销部署密钥、环境密钥和临时例外，核对恢复的保护规则。保护 `recovery/**` 和发行标签，禁止改写和删除。不得关闭主线保护或授予普通维护者通用绕过权限。工作流不修改保护设置。

规则只匹配 `refs/heads/main`。发行 tag 和签名／发布 Environment 分别由发行流程管理。Actions 历史整理须保留正式发行与恢复依赖的原始 run，见 [Git 与 Actions 维护](DEVELOPMENT.md#git-与-actions-维护)。

## 正式构建图回归

A13 CI 在代码变更时运行 `python tools/check_release_build_graph.py`，配置真实正式任务图，
使用占位配置和强制 `--dry-run`，不读取真实密钥、不执行打包；断言来源生成先于 assets 合并与 APK 打包，
并包含 lint。签名预检还必须读回这一步 success。来源生成任务另在本地实际执行，核对完整 SHA、
versionName/code、包名和 release 标志；该测试同样不使用真实私钥或生成 APK。
