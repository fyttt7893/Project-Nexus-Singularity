# Round 2 Agent 8 — DropInDetector 判据升级 (Task R2-8, 来源 R1-9 REQUEST #3)

STATUS: DONE

## 交付
| 文件 | 变更 |
|------|------|
| `src/nexus/scan/DropInDetector.java` | ①`isDropIn` 判据升级：主判据并入 `LegacyRedirectTable.scanBayJar(file).vanillaReplacements`（this_class 级原版替换证据，非空即 drop-in 证据 +1 权重即真）——判读不受安装包内部条目布局影响；既有条目路径前缀计数（patchedVanillaClasses）与默认包类数量 ≥32（V9.4）逐字保持为回退判据（既有语料不回退）。②新增 `replacementEvidence(jar)`：this_class 级（主）+ 条目路径前缀（回退）并集去重（内部名形态），报告单一真值清单。③`sandboxPolicyReport` 证据计数改用该并集——原始安装 zip 不再误报 "0 replacement classes"。元数据门（有真实元数据=非 drop-in）语义不变。未动其他文件（nexus/load、nexus/core 零改动）。 |

## 引用方向核查（任务项 2）
- `nexus.scan.DropInDetector`（内核域）→ `nexus.load.LegacyRedirectTable`（内核域）：均为 `nexus/**`，`split-kernel-api.py` 的 MOVABLE_PREFIXES 不含 nexus 条目 → 两包同留 agent jar，同域安全，第 5 步硬冲突审计不涉及（下沉集只含可动前缀类，本引用为 agent jar 内部边）。
- `LegacyRedirectTable` import 清单实读：`java.*`（JDK）+ `org.objectweb.asm.*`（外部 lib）+ `nexus.core.NexusLogger` + `nexus.translate.TranslationEngine`——**零可动域类引用**（cpw/mods、net/minecraft 等仅以字符串字面量出现，非类引用）。
- 先例：`nexus.load → nexus.scan` 既有边（ClientHarness/EcosystemDetector 调 DropInDetector），本任务新增反向边 `scan → load` 形成包级环——Java 编译/内核域打包均合法，R2-8 任务规格明示同域安全。

## 检出矩阵（真实语料静态验证，不运行游戏；驱动 /home/z/r2a8drv/R2A8Driver.java，13 PASS / 0 FAIL）
| | MITE 1.6.4 R196.zip（原始） | BTWMod4-B0000003.zip（原始） |
|---|---|---|
| scanBayJar classCount / maxMajor | 1186 / 50 | 1923 / 50 |
| **vanillaReplacements（this_class 级）** | **2**：net/minecraft/client/main/Main、net/minecraft/server/MinecraftServer | **1**：net/minecraft/client/Minecraft（R1-9 实证复现，≥1 达标） |
| 旧判据 entry-path 前缀 / 默认包计数 | 0 / 0（缺口实证） | 0 / 0（缺口实证） |
| 升级后 isDropIn（无元数据） | **true**（主判据） | **true**（主判据） |
| 元数据门（source=fabric.mod.json 等） | false | false |
| fetch_round_v8 转换 jar（class/→根、MINECRAFT_SERVER-JAR/→根） | true：patched=2（回退判据 1 保持）+ 默认包 1184 | true：patched=0、默认包 904 ≥32（回退判据 2 保持，零回退） |
| sandboxPolicyReport | "2 vanilla class slots" | "1 vanilla class slots" |
| 负向对照（3 个 obf 类小 jar，无元数据） | — | false（无误报） |

驱动关键输出（全文 /tmp/r2a8/driver_run.out）：
```
MITE raw : classCount=1186 maxMajor=50 vanillaReplacements=[net/minecraft/client/main/Main, net/minecraft/server/MinecraftServer]
BTW  raw : classCount=1923 maxMajor=50 vanillaReplacements=[net/minecraft/client/Minecraft]
MITE raw : patchedVanillaClasses=0 defaultPackageClassCount=0
BTW  raw : patchedVanillaClasses=0 defaultPackageClassCount=0
converted MITE-dropin.jar : classes(root)=1186 patchedVanillaClasses=2 defaultPackageClassCount=1184
converted BTW-dropin.jar  : classes(root)=904 patchedVanillaClasses=0 defaultPackageClassCount=904
negctrl small.jar : defaultPackageClassCount=3 -> NOT drop-in
MITE report=dropin sandbox: 2 vanilla class slots redirected to host
BTW  report=dropin sandbox: 1 vanilla class slots redirected to host
RESULT: PASS=13 FAIL=0
```
注：BTW 原始 zip 全量 this_class 扫描 1923 类（client 1019 + server 904）仅 1 个 net/minecraft 替换槽（客户端引导类），与 R1-9 矩阵一致；原始 zip 判 drop-in 后无需 fetch 转换即可命中。

## 编译验证（禁 build.sh，未运行）
- 任务字面命令：`/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -cp "lib/*" -sourcepath src -d /tmp/r2a8 src/nexus/scan/DropInDetector.java` → **EXIT 0**（仅 MiniJson 既有 unchecked note + mixin 注解处理器提示，非本任务面）
- 消费方兼容编译：NexusKernel + ClientHarness + LegacyRedirectTable + DropInDetector → **EXIT 0**（签名零破坏，调用点零改动）
- AST 空壳扫描 `tools/ast_analyzer.py src/nexus/scan`：5 文件 72 成员 **0 findings**（EMPTY_BODY/LITERAL_BODY/UOE/NOT_IMPL/MARKER/EMPTY_CTOR 全 0）

## REQUESTS
1. 无阻塞项。可选跟进（非本任务面）：若主代理后续做策略中枢化（R1-9 REQUESTS-1c），isDropIn 现已对原始 zip 直判 true，ClientHarness/NexusKernel 调用点无需任何改动即生效。
2. 语料侧备注：fetch_round_v8.py 的 BTW 转换只取 MINECRAFT_SERVER-JAR/（904 类，无 net/minecraft 槽）；若希望转换 jar 也携带客户端替换类证据，可扩 extract_subdir 覆盖 MINECRAFT-JAR/（本升级已使原始 zip 全量可判，转换非必需——仅信息同步）。

## 工作日志
- 读 R1-9 覆盖矩阵 + DropInDetector/LegacyRedirectTable/ModArtifact/NexusKernel/ClientHarness/fetch_round_v8.py/verify_round.py/split-kernel-api.py
- 判据升级实现（isDropIn 主判据 + replacementEvidence 并集 + sandboxPolicyReport 计数）
- 引用方向核查（import 实读 + 域规则核对）
- 真实语料静态验证（自建驱动 13 PASS / 0 FAIL：原始 zip 主判据命中、转换 jar 回退判据零回退、元数据门负向、小 jar 负向）
- 编译验证（任务字面命令 + 消费方 4 文件）+ AST 空壳扫描 0 findings
