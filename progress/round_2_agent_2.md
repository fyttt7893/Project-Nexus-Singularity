# Round 2 — SA-2.2 安装器"含桩 jar 拒绝"回归测试扩展

## STATUS
DONE — 回归用例已补齐并全绿；附带修复 1 个门健壮性缺陷（畸形 loader 崩溃退出 2）。
- `bash scripts/test_installer.sh`：**34 passed / 0 failed**（原 21 + 新 13）
- 编译：`javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa2_2_classes $(find installer/src -name '*.java')` → OK（15 classes）
- 未做 git 操作；未启动游戏；未修改非拥有文件（dist/ 产物未动）

## CHANGES
### scripts/test_installer.sh（仅此脚本 + 下述 1 处源码微调）
1. 新夹具 `make_min_jar`：从零构造最小 jar —— `META-INF/MANIFEST.MF` + 真实编译的
   `net/minecraft/placeholder.class` + `nexus/loader/Placeholder.class`（可选追加 asm/gson 条目名
   以构造"自包含 + 桩"的 fat 形态）。与 Round 1 的 `make_stub_loader`（真实 universal + 桩名条目）互补。
2. 新判定 `dir_empty`：目标目录**零条目**（零文件 + 零子目录），强于旧用例的"缺少某几个路径"。
   新用例的目标目录均为全空临时目录、日志写在目录之外，故可做最强零写盘断言。
3. 新增前置：`FAT_SRC=dist/nexus-loader-fat.jar`（历史缺陷件负例来源）；cleanup 覆盖全部新临时目录。
4. 头部注释补充 SA-2.2 变更说明。

### installer/src/nexus/installer/InstallerMain.java（微调）
- `readLoaderVersion`：`getManifest()==null` 时返回缺省版本（`"2.0.0"`），不再 NPE。
  此前无 MANIFEST.MF 的 zip 会走 `[安装器错误] NullPointerException` **崩溃退出 2**，
  而不是干净的写盘前拒绝退出 3（新用例 [13] 在修复前稳定复现 RC=2）。

## TEST
`bash scripts/test_installer.sh` → **34 passed / 0 failed**（原 21 全部保持通过）

### 新用例清单（13 条断言）
| 编号 | 用例 | 断言 |
|---|---|---|
| [9] | 最小含桩 jar（MANIFEST + net/minecraft/placeholder.class + nexus 类）`--installClient` | 退出 3、目标目录零条目 |
| [9] | 同上 `--installServer` | 退出 3、目标目录零条目（无 nexus-loader.jar / 启动脚本） |
| [10] | 自包含无桩 jar `--installClient`（正例基线） | 退出 0；libraries/ 仅 1 个 jar 且为 nexus-loader-*、与源 universal 字节一致、零桩；version.json 在位 |
| [10] | 自包含无桩 jar `--installServer`（正例基线） | 退出 0；nexus-loader.jar 字节一致、零桩、nexus-server.sh/.bat 在位 |
| [11] | `--jar` 最小含桩 fat jar（asm/gson 探针齐备，唯一缺陷=桩） | 退出 3、原因=含宿主桩类、目标目录零条目 |
| [11] | `--jar` 真实历史缺陷件 `dist/nexus-loader-fat.jar`（5495 桩条目） | 退出 3、原因=含宿主桩类、目标目录零条目 |
| [11] | 同目录候选 `nexus-loader-fat.jar`（无 --jar，Deployer 候选优先级） | 确实选中 fat 候选、仍退出 3、零写盘（无 versions/、无 libraries/） |
| [12a] | `InstallProfileBuilder --emit` 内嵌清单生成门 + 含桩 loader | 非零退出、零产出文件、原因含"桩" |
| [12b] | `InstallProfileBuilder --emit` + 干净 universal（正例） | 退出 0、单库声明、sha1 与 universal 一致、filePath 为 maven/ 内嵌布局 |
| [12c] | 安装器**内嵌 universal 被替换为含桩 jar**后 `--installClient`（HMCL"从本地文件安装"形态） | 退出 3、目标目录零条目、原因=含宿主桩类 |
| [12c] | 同上路径证据 | 拒绝对象为 `nexus-loader-universal-*` 内嵌提取件（Deployer 内嵌回退路径同过 loaderHardVerify） |
| [13] | 无 MANIFEST.MF 的含桩 zip | 干净拒绝退出 3（非 NPE 崩溃退出 2）、零写盘 |
| [13] | `--jar` 指向非 zip 文件 | 退出 3、原因=jar 不可解析、零写盘 |

### 有效性验证（变异测试）
- 临时把写盘前门置空（`sourceDefect = null`，模拟 Round 1"先落盘再拒绝"缺陷）后重跑：
  **13 条断言失败**（5 条旧 + 8 条新零写盘断言；落盘复核仍返回 3 但已发生部分写盘，正是零写盘断言抓到的缺陷形态）。
  已还原源码（`cmp` 字节一致）并复跑 34/34。

## REQUESTS
1. **dist/nexus-installer.jar 需重新构建**：预构建产物早于本次 `readLoaderVersion` 修复，
   `INSTALLER_JAR=dist/nexus-installer.jar bash scripts/test_installer.sh` 为 33/34（仅 [13] 无 manifest
   用例以 RC=2 崩溃失败）。请构建负责人跑 build.sh 重打产物（我未修改 dist/）。
2. 建议 build.sh 在打包安装器前显式调用 `InstallProfileBuilder --emit ... --loader-jar <universal>`
   并对失败 fail-fast（当前 [12a] 已证明该门有效，但构建脚本不在我的所有权内）。
3. 信息：当前 `dist/nexus-loader-fat.jar` 含 **5495** 个 net/minecraft + com/mojang 桩条目
   （Round 1 记录的 4783 为此前构建的计数），已作为真实负例固化进 [11]。
