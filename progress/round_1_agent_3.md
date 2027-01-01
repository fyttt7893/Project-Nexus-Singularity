# Round 1 Agent 3 — Installer 依赖纯净度审计 (R1-3)

STATUS: DONE

任务：version.json 绝对干净（仅 io.github.nexusloader:nexus-loader 单库）防回归审计 + 硬化。
范围：installer/src/**、scripts/test_installer.sh（其余只读；未跑 build.sh、未碰 dist/ 内容、禁 git 遵守）。

## 审计矩阵

| # | 审计点 | 状态 | 证据 |
|---|--------|------|------|
| 1 | versionSpecs 仅含 nexus-loader 单库，无 com.mojang/org.ow2.asm/com.google 外漏 | **PASS** | InstallerMain L175-176 `versionSpecs.add(specs.get(0))`（specs[0] 恒为 io.github.nexusloader:nexus-loader）；sidecar/install_profile 同用 versionSpecs。产物实测 libraries==1（STRUCTURE_OK 1 libs verified） |
| 2 | 内嵌 install_profile.json 仅声明单库 | **PASS（产物）/ FAIL（--emit 入口，已修）** | dist/nexus-installer.jar 实测内嵌 profile libraries=1（io.github.nexusloader:nexus-loader:2.0.0，filePath=maven/… 与 jar 内条目一致，SHA1 对账通过）；但 InstallProfileBuilder --emit 旧实现把内嵌清单 30 项全量写入 versionInfo.libraries（build.sh 未调用它，属休眠回归雷）→ 已修为单库 |
| 3 | universal jar 剔除 net/minecraft 与 com/mojang 桩 | **PASS** | build_fatjar.py --universal `is_excluded` 剔除两前缀；实测 dist/nexus-loader-universal.jar：net/minecraft=0、com/mojang=0、asm/gson/fabric-loader/mixin 全在（fat jar 对照：桩 4782+712，仅自测用） |
| 4 | localLoaderJar 优先级 universal→fat→thin + 内嵌 install_profile filePath 提取 | **PASS** | Deployer L41-89 顺序正确；内嵌提取读 /install_profile.json install.filePath→资源 /maven/<layout>；测试 [8] 单文件场景实测通过。已补 filePath 前导 '/' 归一化 |
| 5 | 安装后硬校验（存在+可读+非桩） | **PARTIAL→已硬化** | 旧：仅存在+SHA1（specs 循环）。「非桩」缺失；且 thin loader 客户端安装会静默生成单库坏实例。新增：①客户端模式前置门（非自包含 loader 拒绝、零写盘）；②loaderHardVerify（存在/可读/内嵌 asm+gson/无 net/minecraft、com/mojang 桩类）落盘后强校验，失败 exit 3 |
| 6 | 单文件安装器自包含提取路径可用 | **PASS** | 测试 [8]（隔离目录，--offline）实测 exit 0 且 libraries 布局落位；embedded universal 探针全过 |

## 测试结果

- `bash scripts/test_installer.sh`（当前 dist 产物 = 旧构建，12 断言中 11 过）：**[8b] 如实暴露旧构建缺前置门**（thin 部分写盘后才失败：拷贝=1 缺失=30）。脚本本身不触发 build.sh（已通读确认），无并行冲突。
- 修复后 classes 重打包到 /tmp（未动 dist/）跑同一脚本：**12/12 全过**，含新增 [8b]「thin 拒绝且零写盘」。
- `--emit` 验证：universal → 单库+真 SHA1+filePath=maven/…；thin → 拒绝（IllegalStateException）。
- 编译：`tools/jdk21/bin/javac -encoding UTF-8 -cp "lib/*" -sourcepath src -d /tmp/r1a3`（installer 全包 10 文件）→ OK。

## 改动清单

1. **installer/src/nexus/installer/InstallerMain.java**
   - 客户端前置门：`!selfContained && INSTALL_CLIENT` → 明确报错 exit 3（写盘前拒绝，杜绝"单库声明 thin loader"坏实例）。
   - 新增 `loaderHardVerify(Path)`（存在/可读/自包含 asm+gson/无 MC 桩类）并在 specs 校验后对落盘 loader 强校验。
   - "跳过 30 项"硬编码改 `graph.size()`；`isSelfContained`/`readLoaderVersion` 改包内可见（供 --emit 复用）。
2. **installer/src/nexus/installer/InstallProfileBuilder.java**
   - `--emit` 重写：只生成自包含单库 profile（sha1/size 取真实 loader jar；dist 探测顺序与 Deployer 一致；thin 拒绝）；filePath 写 `maven/<layout>`（内嵌面契约，Deployer 提取兼容）。
3. **installer/src/nexus/installer/Deployer.java**
   - 内嵌提取 filePath 前导 '/' 归一化（防 "//maven/…" 静默查空）。
4. **scripts/test_installer.sh**
   - JDK 探测链（$JDK → tools/jdk21 → 历史路径，沙箱漂移容错）。
   - [4b] 运行期 + 内嵌 install_profile 均断言 libraries==1 且为 nexus-loader；桩类检查由仅 TitleScreen 扩为任意 net/minecraft、com/mojang 条目。
   - 新增 [8b]：thin loader 客户端安装必须被拒绝且零写盘（version.json 不落、libraries 无部分部署）。

## REQUESTS

1. **主代理请重跑 `scripts/build.sh` 再跑 `scripts/test_installer.sh`**：当前 dist/nexus-installer.jar 为旧构建，官方脚本 11/12（[8b] 失败是预期的旧缺陷暴露信号）；重建后应 12/12（已用 /tmp 重打包验证）。
2. 服务端模式行为硬化说明：`--installServer` + thin loader 现在会被落盘硬校验拒绝（旧版静默产出启动即坏的 server 脚本——内核无运行期依赖发现机制）；如需恢复旧宽容行为请裁决。
3. build.sh 的内嵌 profile 由内联 Python 生成（正确）；建议后续统一改用修复后的 `InstallProfileBuilder --emit` 单一代码路径，消除双实现漂移风险（未动 build.sh——非本任务名下）。
