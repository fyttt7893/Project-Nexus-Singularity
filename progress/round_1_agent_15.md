# SA-1.15 审查门禁 8/8 升级（ASM 手写注入检测 + GUI 证据链静态检查）—— Round 1 进度

- 代理：SA-1.15（Round 1）
- 拥有文件（仅改这两份；`tools/coverage_checker.py` 为拥有文件但本次无需改动，零 diff）：
  - `scripts/code_review.sh`（1010 → 1157 行）
  - `tools/ast_analyzer.py`（655 → 861 行，新增 `--asm-injection-gate` 模式）
- JDK：`/home/z/my-project/tools/jdk21`（本次零 Java 改动，javac 不适用；bash/python 侧编译验证见 REVIEW-RUN 前置）
- 未做 git 操作；未跑真实游戏测试（仅运行静态门禁 `bash scripts/code_review.sh`，任务明确允许）。

## STATUS

**DONE（8/8 门禁升级落地并验证）— 当前仓库运行态 2 PASS / 6 FAIL，FAIL 全部为「预期新增项」或「并行代理在途状态」，无一是本代理引入的回退**（基线对比见 REVIEW-RUN 节）：

| 门 | 结果 | 归因 |
|---|---|---|
| [1/8] 空壳检测 | FAIL（LITERAL_BODY=2 EMPTY_CTOR=1） | 并行代理在途（基线即 FAIL：LITERAL_BODY=1；期间 src 又新增 2 个发现） |
| [2/8] TODO 检测 | PASS | — |
| [3/8] AST 空方法体 | FAIL（同 [1/8] 根因） | 并行代理在途（基线即 FAIL） |
| [4/8] ASM 手写注入检测 | **引擎 B（本次新增）PASS**；引擎 A（既有内联）FAIL | 引擎 A FAIL 为既有状态：`ResourceLocationBridgeSelfTest.java` R3b 点名字面路径（基线同样 FAIL，见 REQUESTS 3） |
| [5/8] Mixin 目标可见性 | PASS | — |
| [6/8] 文档一致性 | FAIL（missing=4） | 并行代理在途（基线 missing=9，文档正被逐步更新） |
| [7/8] 覆盖率 | FAIL（99.990%，empty=3） | 并行代理在途（同 [1/8] 根因） |
| [8/8] GUI 证据链静态检查（**本次新增**） | FAIL：G1 PASS / G2 PASS / **G3 FAIL（refmap 缺失，待主代理创建）** | G3 为任务预期 FAIL（REQUESTS 1）；G1/G2 一次通过 |
| [9] 终清（附加） | FAIL（files=3 rewritten=3） | 并行代理在途（基线 files=1） |
| [10] 继承图（附加） | PASS | — |
| [11] bootstrap 白名单（附加） | PASS | — |

编号对齐说明：任务文本写"门 7 ASM / 门 8 GUI"，但仓库现有脚本 ASM 检测已是红线清单第 4 项（原 [4/7]，v9.6/R1-15 落地）；按任务背景给出的红线 8 清单顺序（空壳→TODO→AST 空方法体→**ASM**→Mixin→docs→覆盖率→**GUI 证据链**）落位为 **[4/8] ASM（双引擎）+ [8/8] GUI**，附加门禁顺延 [9]/[10]/[11]（原 [8]/[9]/[10]，判定逻辑零改动）。终态行由 "PASS 7/7" 升级为 "CODE REVIEW: PASS 8/8（红线八门禁全绿；附加门禁 [9] PASS / [10] / [11]）"。

## CHANGES

### `tools/ast_analyzer.py`（+206 行）
1. **`--asm-injection-gate` 模式**（`main()` 新增 flag；该模式只读扫描、**不写 ast_report.json**，不破坏 [3/8] 的 JSON 契约交叉验证）：
   - 扫描 `src/**/*.java` 的 ClassWriter/MethodVisitor/ClassVisitor 用法（注释剥离、字符串保留——新增 `strip_comments_keep_strings()`，与既有抹空字面量的 `strip_comments()` 互补）；
   - **判定 A（生成 MC 类名）**：`cw.visit(version, access, name, ...)` 的 name 实参为字面量、或文件内 `String <ident> = "..."` 常量/局部变量首个字面量（允许 `"..." +` 拼接前缀，覆盖 TitleScreenHook 的 `generated` 形态），以 `net/minecraft`（或 `net.minecraft`）开头 → FAIL（行号+类名证据）；
   - **判定 B（MC 字节重写）**：同文件 ClassReader+ClassWriter 并存（改写管线）且存在 MC 字节输入证据任一：b1 `new ClassReader("…net/minecraft…")`、b2 `getResource*("…net/minecraft…")`、b3 JVM instrument（ClassFileTransformer/addTransformer/classBeingRedefined）+ MC 类字面 → FAIL；
   - **白名单** `ASM_GATE_WHITELIST`（3 元组：路径或文件名, 理由, 是否豁免判定 A）：`nexus/gui/TitleScreenHook.java`（生成 nexus/gui/NexusOnPressImpl*，合法）、`JavaVersionTranspiler.java`（按文件名匹配——任务写 nexus/load/，实际 compat/ 与 load/ 两份同存在，均只读校验 mod 类）、`LegacySurface.java`（R2-15 复核扩展，见 REQUESTS 2）。判定 A 对白名单仍受检（allow_mc_gen=False 条目），防白名单文件未来被改成生成 MC 名；
   - 输出：扫描统计 + `[WHITELIST]` 明细 + `[ASM-INJECTION] PASS/FAIL` 汇总，退出码 0/1。
2. 模块 docstring 用法节补 `--asm-injection-gate` 说明。

### `scripts/code_review.sh`（+147 行）
1. **[4/8] 升级为双引擎**：引擎 A = 既有内联 R1∧R2∧R3 检测（输出前缀改为"内联引擎："，豁免/WARN 复核归档零改动）；引擎 B = `python3 tools/ast_analyzer.py src --asm-injection-gate`（新增调用段：工具缺失→FAIL；退出码非零→FAIL；双引擎均过→单行 `[4/8] PASS — 双引擎零违例`）。任一引擎 FAIL 即本门 FAIL。
2. **新增 [8/8] 真实 GUI 证据链静态检查**（`gate8_gui_proof`，只查仓库内容不跑游戏）：
   - G1：`src/nexus/hooks/NexusHooks.java` 含 `"[NEXUS-GUI-PROOF]"` **代码级字符串字面量**（rg 定位 + 注释行排除，仅注释提及不算）；
   - G2：`scripts/real_client_gui_test.sh` 含 `"Mixin applied to fof"` 与 `"crash-reports"` 断言（rg -c 计数，须各 ≥1）；
   - G3：`resources/nexus-title-mojmap.mixins.json` 的 refmap 配置存在——显式 `"refmap"` 键指向的文件存在，或 Mixin 默认约定文件 `resources/nexus-title-mojmap.refmap.json` 存在；缺失即 FAIL（不 SKIP），FAIL 文本带"待主代理创建"。
3. **编号升级 7/7 → 8/8**：门标签 `[N/7]`→`[N/8]`；附加门禁 `[8]/[9]/[10]`→`[9]/[10]/[11]`（函数名/`GATE*_SKIPPED`/`EXTRA*` 变量同步顺延）；头注释重写为红线 8 八门 + 双引擎 + 门 8 说明，语义边界段补"[8/8] 只证静态要素齐备，动态证据以 real_client_gui_test.sh 运行为准"；历史注记追加 Round 1（SA-1.15）条目。
4. `coverage_checker.py` 未改（[7/8] 行为不变）。

## REVIEW-RUN（bash scripts/code_review.sh 全文，2027-01-02 05:17，退出码 1）

前置编译/静态验证：
- `bash -n scripts/code_review.sh` → **BASH_SYNTAX=OK**；`python3 -m py_compile tools/ast_analyzer.py tools/coverage_checker.py` → **PY_COMPILE=OK**。
- ASM 门正负样本测试（/tmp/asmgate，7 文件）：字面量生成 MC 名 / 常量生成 MC 名 / `new ClassReader("net/minecraft/…")` 改写 / instrument+MC 改写 **4 个坏样本全部 FAIL 并给出行号证据**；白名单 TitleScreenHook（生成 nexus 名）、LegacySurface（MC 名豁免）、干净 mod 生成器 **3 个好样本全部 PASS**。
- G3 refmap 三路测试（/tmp/g3test）：默认约定文件存在→PASS；显式 refmap 键文件存在→PASS；显式键文件缺失→FAIL。退出码 0/0/1 符合设计。
- `python3 tools/ast_analyzer.py src --asm-injection-gate` 单独运行 → PASS（退出码 0），且不写 ast_report.json。

```text
== [1/8] 空壳检测（tools/ast_analyzer.py src，六类发现全 0） ==
[1/8] FAIL — 六类发现非全 0（ LITERAL_BODY=2 EMPTY_CTOR=1）
ast_analyzer: scanned 7788 files (30651 members) in 8.4s
{'EMPTY_BODY': 0, 'LITERAL_BODY': 2, 'UOE': 0, 'NOT_IMPL': 0, 'MARKER': 0, 'EMPTY_CTOR': 1}
ast_analyzer: report -> /home/z/my-project/nexus-main/tools/ast_report.json (3 findings)
== [2/8] TODO 检测（src/，注释感知，TODO|FIXME|XXX|STUB|placeholder 代码级命中数 = 0） ==
[2/8] PASS — src/ 空壳标记命中 0（注释感知）
== [3/8] AST 空方法体检测（EMPTY_BODY/LITERAL_BODY/EMPTY_CTOR 逐类 = 0；ast_report.json 契约交叉验证） ==
[3/8] FAIL — ast_report.json 方法体三类非全 0: ['LITERAL_BODY', 'EMPTY_CTOR']
== [4/8] ASM 手写注入检测（双引擎：内联 R1∧R2∧R3 + ast_analyzer --asm-injection-gate；MC/混淆类字节只允许 Mixin；红线 1） ==
  [4/8][WARN] src/nexus/load/LegacyRedirectTable.java: W2 生成面（纯 ClassWriter）含 MC 类字面（net.minecraft.src., net.minecraft.src.BaseMod, net.minecraft.src.ModLoader…）——生成自有新类合法（如 NexusOnPressImpl），MC 字面疑为反射目标/旧版桩面清单；生成 ≠ 改写宿主字节，不判 FAIL，请复核 → 【W2-OK 生成面复核｜R2-15：纯 ClassWriter 桩生成（stubBytes 家族）；net.minecraft.src.* 字面仅为识别记账条目——installInto 对 net/minecraft/ 前缀显式 skip（:629，net.minecraft.* 永不生成），实际输出目标 = cpw/mods/fml.*、BaseMod 等旧 mod API 桩】
  [4/8][WARN] src/nexus/translate/LegacySurface.java: W2 生成面（纯 ClassWriter）含 MC 类字面（net/minecraft/world/level/material/Material…）——生成自有新类合法（如 NexusOnPressImpl），MC 字面疑为反射目标/旧版桩面清单；生成 ≠ 改写宿主字节，不判 FAIL，请复核 → 【W2-OK 生成面复核｜R2-15：纯 ClassWriter(0) 无 ClassReader；生成 1.16.5 Material 旧版桩（44 官方枚举常量），经 NexusClassLoader.defineGenerated 注入 mod 隔离舱（NexusKernel.java:732），宿主 MC 字节零接触】
  [4/8][WARN] src/nexus/translate/TranslationEngine.java: W1 改写器含 MC 类斜杠字面（net/minecraft/resources/ResourceLocation, net/minecraft/world/level/, net/minecraft/world/level/block/…）——按豁免 E2（第三方/mod 字节改写）放行，请复核改写目标非 MC 字节 → 【W1-OK 改写面复核｜R2-15：ClassReader+LoaderAwareClassWriter 改写对象 = 隔离舱 mod jar 字节（NexusClassLoader.java:289 defineClass 前置）；MC 斜杠字面为配方匹配模式与 LEGACY_PROVIDED 清单（舱内提供的旧版面，不参与重映射），非宿主字节改写目标】
  [4/8][WARN] src/nexus/translate/nsme/ForgePatchMemberBridge.java: W1 改写器含 MC 类斜杠字面（net/minecraft/advancements/critereon/ItemPredicate…）——按豁免 E2（第三方/mod 字节改写）放行，请复核改写目标非 MC 字节（未复核——新形态，请人工判定）
  [4/8][WARN] src/nexus/gui/TitleScreenHook.java: W2 生成面（纯 ClassWriter）含 MC 类字面（net.minecraft.client.gui.components.Button, net.minecraft.client.gui.components.Button$CreateNarration, net.minecraft.client.gui.components.Button$OnPress…）——生成自有新类合法（如 NexusOnPressImpl），MC 字面疑为反射目标/旧版桩面清单；生成 ≠ 改写宿主字节，不判 FAIL，请复核 → 【W2-OK 生成面复核｜R2-15：纯 ClassWriter(0)；生成自有新类 nexus/gui/NexusOnPressImpl$<hash>（MethodHandles.defineClass，跨包实现签名接口）；MC 点名字面为 mojmap反射兜底目标（Class.forName），非字节改写目标】
[4/8] FAIL — 内联引擎：手写 ASM 改写 net.minecraft.*/混淆表类字节（MC 类只允许 Mixin；红线 1）：
  src/nexus/selftest/ResourceLocationBridgeSelfTest.java
    字节发射点: 行 125(visitMethod), 132(visitMethodInsn), 137(visitMethod), 143(visitMethodInsn), 160(visitMethod), 167(visitMethodInsn), 172(visitMethod), 178(visitMethodInsn), 192(visitMethod), 207(visitMethodInsn)
    证据: 行86: MC 类点名字面 "net.minecraft.resources.ResourceLocation"
[4/8] 豁免明细: 生成自有新类 1 个（DropInSandbox.java）
[4/8] 豁免明细: 第三方/mod 字节改写器 7 个（CastShim.java, ExitGuardTransformer.java, FinalSuperclassBreaker.java, HostFieldBridge.java, TranslationEngine.java, ForgePatchMemberBridge.java, NsmeBridgeConsumption.java）
ast_analyzer: --asm-injection-gate scanned 7788 files (ClassWriter=15, ClassReader=17, ClassVisitor/MethodVisitor=16)
  [WHITELIST] nexus/compat/JavaVersionTranspiler.java — ClassReader 只读校验 mod 类字节（无 ClassWriter，不重写任何宿主类）
  [WHITELIST] nexus/gui/TitleScreenHook.java — 生成自有新类 nexus/gui/NexusOnPressImpl*（跨包实现宿主签名接口，宿主字节零接触）
  [WHITELIST] nexus/load/JavaVersionTranspiler.java — ClassReader 只读校验 mod 类字节（无 ClassWriter，不重写任何宿主类）
  [WHITELIST] nexus/translate/LegacySurface.java — 生成 net/minecraft Material 旧版桩注入 mod 隔离舱（R2-15 复核 W2-OK：宿主字节零接触）
[ASM-INJECTION] PASS — 无 net/minecraft 类名生成（5 处 ClassWriter.visit name 实参受检）/ 无 MC 类 ClassWriter 重写（ClassReader+ClassWriter 改写管线 10 个均无 MC 字节输入证据；白名单 4 个）
== [5/8] Mixin 目标可见性检测（@Mixin 目标可解析 + mixins.json 注册完备 + 可见性门控插件） ==
[5/8] PASS — 14 个 @Mixin 目标全部可解析（mojmap=3 / 混淆表=10 / src=1），5 个 mixins.json 注册双向完备，可见性门控插件齐备
== [6/8] 文档一致性验证（tools/verify_docs.py，missing=0） ==
MISSING ANALYSIS_REPORT.md:207 metric methods.total 不一致: 文档=30651 复算=30650（tools/coverage_checker.py）
MISSING ANALYSIS_REPORT.md:209 metric methods.recorded 不一致: 文档=25494 复算=25493（tools/coverage_checker.py）
MISSING DOCUMENTATION.md:407 metric methods.total 不一致: 文档=30651 复算=30650（tools/coverage_checker.py）
MISSING DOCUMENTATION.md:409 metric methods.recorded 不一致: 文档=25494 复算=25493（tools/coverage_checker.py）
  [ok] ANALYSIS_REPORT.md:208 methods.stateful = 1583（tools/coverage_checker.py 复算一致）
  [ok] ANALYSIS_REPORT.md:210 methods.handwritten = 3571（tools/coverage_checker.py 复算一致）
  [ok] ANALYSIS_REPORT.md:211 coverage.percent = 99.990（tools/coverage_checker.py 复算一致）
  [ok] ANALYSIS_REPORT.md:212 bodies.empty = 3（tools/coverage_checker.py 复算一致）
  [ok] ANALYSIS_REPORT.md:213 files.scanned = 7788（tools/ast_analyzer.py（JSON 报告） 复算一致）
  [ok] ANALYSIS_REPORT.md:214 findings.EMPTY_BODY = 0（tools/ast_analyzer.py（JSON 报告） 复算一致）
  [ok] ANALYSIS_REPORT.md:215 findings.LITERAL_BODY = 2（tools/ast_analyzer.py（JSON 报告） 复算一致）
  [ok] ANALYSIS_REPORT.md:216 findings.UOE = 0（tools/ast_analyzer.py（JSON 报告） 复算一致）
  [ok] ANALYSIS_REPORT.md:217 findings.NOT_IMPL = 0（tools/ast_analyzer.py（JSON 报告） 复算一致）
  [ok] ANALYSIS_REPORT.md:218 findings.MARKER = 0（tools/ast_analyzer.py（JSON 报告） 复算一致）
  [ok] ANALYSIS_REPORT.md:219 findings.EMPTY_CTOR = 1（tools/ast_analyzer.py（JSON 报告） 复算一致）
  [ok] DOCUMENTATION.md:404 files.scanned = 7788（tools/ast_analyzer.py（JSON 报告） 复算一致）
  [ok] DOCUMENTATION.md:405 coverage.percent = 99.990（tools/coverage_checker.py 复算一致）
  [ok] DOCUMENTATION.md:406 bodies.empty = 3（tools/coverage_checker.py 复算一致）
  [ok] DOCUMENTATION.md:408 methods.stateful = 1583（tools/coverage_checker.py 复算一致）
  [ok] DOCUMENTATION.md:410 methods.handwritten = 3571（tools/coverage_checker.py 复算一致）
checked=273 references, missing=4
[6/8] FAIL — verify_docs 退出码 1（missing>0）
== [7/8] 覆盖率检查（tools/coverage_checker.py src，100%、empty=0） ==
coverage: 99.990% (total = state + traced + handwritten, empty=3)
total: 30650 members in 7788 files (3.7s)
state: 1583, traced: 25493, handwritten: 3571
六类明细: EMPTY_BODY=0, LITERAL_BODY=2, UOE=0, NOT_IMPL=0, MARKER=0, EMPTY_CTOR=1
[7/8] FAIL — coverage_checker 退出码 1（要求 0：100% 覆盖、empty=0）
== [8/8] 真实 GUI 证据链静态检查（GUI-PROOF 特征行 + real_client_gui_test 断言 + mojmap refmap） ==
  [8/8] G1 PASS — NexusHooks.java 含 "[NEXUS-GUI-PROOF]" 代码级字符串字面量（非注释）
  [8/8] G2 PASS — real_client_gui_test.sh 含 "Mixin applied to fof"（2 处）与 "crash-reports"（3 处）断言
  [8/8] G3 FAIL — refmap 配置缺失：resources/nexus-title-mojmap.mixins.json 无 "refmap" 键，且默认约定文件 resources/nexus-title-mojmap.refmap.json 不存在（待主代理创建）
[8/8] FAIL — GUI 证据链静态检查未通过（见上 G1/G2/G3 明细）
== [9] 附加-终清检查（tools/stub_eraser.py --check，无未终清发现） ==
stub_eraser[check]: files=3 rewritten=3 dup_removed=0 skipped_done=0 skipped_changed=0 not_found=0
[9] FAIL — stub_eraser --check 退出码 1（存在未终清发现）
== [10] 附加-继承图自洽（tools/inheritance_checker.py --no-stats，条件门禁） ==
inheritance_checker: map=build/inheritance-map.properties entries=2199 extends_edges=1387 implements_edges=672
inheritance: classes=2199, extends=1387, implements=672, gaps=2584
inheritance: extends 目标 in_map=1387 src=0 jdk_root=0 jdk_prefix=0
inheritance: implements 目标 external=353 iface_evidence=148 in_map_plain=171
inheritance: 问题 cycles=0 step_limit=0 missing_extends=0 enum_implements=0 duplicate_keys=0
inheritance_checker: OK — 继承图自洽（无环；extends 目标可解析；implements 目标非 enum 形态）
stats: {"map": "build/inheritance-map.properties", "gaps_file": "build/inheritance-gaps.txt", "generated_at": "2027-01-02T05:17:53", "classes": 2199, "extends": 1387, "implements": 672, "gaps": 2584, "targets": {"in_map": 1387, "src_file": 0, "jdk_root": 0, "jdk_prefix": 0}, "impl_targets": {"external": 353, "iface_evidence": 148, "in_map_plain": 171}, "problems": {"cycles": 0, "step_limit": 0, "missing_extends": 0, "enum_implements": 0, "duplicate_keys": 0}, "consistent": true}
inheritance_checker: done in 0.0s
[10] PASS — 继承图自洽（无环；extends 目标可解析；implements 目标非 enum 形态）
== [11] 附加-bootstrap 白名单闭包自检（tools/bootstrap_whitelist_check.py，条件门禁） ==
== bootstrap 白名单闭包自检（tools/bootstrap_whitelist_check.py） ==
jar: dist/nexus-loader.jar
keep 正则: 源码提取: src/nexus/agent/NexusAgent.java（appendBootstrapHooks 同步）
keep 正则内容: nexus/hooks/.+\.class|nexus/load/SideDetector(\$.+)?\.class|nexus/core/NexusLogger(\$.+)?\.class|nexus/obf/dedicatedserver\.properties
白名单条目 6（5 class + 1 resource）：
  [class]    nexus/core/NexusLogger.class
  [class]    nexus/hooks/NexusHooks.class
  [class]    nexus/load/SideDetector$Env.class
  [class]    nexus/load/SideDetector$Side.class
  [class]    nexus/load/SideDetector.class
  [resource] nexus/obf/dedicatedserver.properties
  ── nexus/load/SideDetector.class ──
    WARN nexus/core/ModArtifact ← 方法体/签名 filterForEnv @+119（getfield）【未守护·非解析期路径——人工核对源码注释】; 方法体/签名 filterForEnv @+60（getfield）【未守护·非解析期路径——人工核对源码注释】; 方法体/签名 filterForEnv 签名（descriptor）【try-catch 守护·惰性】
    WARN nexus/translate/HostBridge ← 方法体/签名 detect @+109（invokevirtual 描述符）【try-catch 守护·惰性】; 方法体/签名 detect @+116（invokevirtual 描述符）【try-catch 守护·惰性】; 方法体/签名 detect @+119（invokevirtual）【try-catch 守护·惰性】; 方法体/签名 refreshFromRuntime @+44（invokevirtual 描述符）【try-catch 守护·惰性】; 方法体/签名 refreshFromRuntime @+51（invokevirtual 描述符）【try-catch 守护·惰性】; 方法体/签名 refreshFromRuntime @+54（invokevirtual）【try-catch 守护·惰性】
    WARN nexus/translate/TranslationEngine ← 方法体/签名 detect @+100（invokestatic）【try-catch 守护·惰性】; 方法体/签名 detect @+100（invokestatic 描述符）【try-catch 守护·惰性】; 方法体/签名 detect @+109（invokevirtual）【try-catch 守护·惰性】; 方法体/签名 detect @+116（invokevirtual）【try-catch 守护·惰性】; 方法体/签名 refreshFromRuntime @+35（invokestatic）【try-catch 守护·惰性】; 方法体/签名 refreshFromRuntime @+35（invokestatic 描述符）【try-catch 守护·惰性】; 方法体/签名 refreshFromRuntime @+44（invokevirtual）【try-catch 守护·惰性】; 方法体/签名 refreshFromRuntime @+51（invokevirtual）【try-catch 守护·惰性】
[bootstrap-whitelist] PASS — 5 个白名单类解析期可达引用闭包 ⊆ 白名单 ∪ JDK（whitelist 引用 5 / JDK 引用 35 / WARN 3 条供人工核）
[11] PASS — 白名单解析期可达引用闭包 ⊆ 白名单 ∪ JDK（WARN 供人工核，不阻断）
CODE REVIEW: FAIL（存在未通过门禁，见上）
```

**基线对比（本代理改动前，05:10 运行，7 门版）**：[1] FAIL(LITERAL_BODY=1)、[2] PASS、[3] FAIL、[4] FAIL（同一 ResourceLocationBridgeSelfTest，同证据）、[5] PASS、[6] FAIL(missing=9)、[7] FAIL(99.997%)、[8] FAIL(stub_eraser files=1)、[9] PASS、[10] PASS —— 即当前全部 FAIL 项在基线已存在（计数漂移来自并行代理在途编辑），本代理新增判定（[4/8] 引擎 B、[8/8]）分别 PASS / 按预期 FAIL（refmap 待创建），零回退。

## REQUESTS

1. **【待主代理创建】`resources/nexus-title-mojmap.refmap.json`**（门 [8/8] G3 唯一阻塞项，任务已预告）：创建后 G3 自动转绿（默认命名约定即可，无需改 mixins.json；若坚持显式 `"refmap"` 键则键值指向的文件必须存在于 resources/——门禁两种形态都认，三路测试已验证）。建议内容为 mojmap→obf 的 TitleScreen 目标/成员映射表（Mixin refmap 标准结构 `{"mappings": {...}}`）。
2. **【裁定】LegacySurface 白名单扩展**：任务规格白名单只列 TitleScreenHook / JavaVersionTranspiler，但实现期发现 `src/nexus/translate/LegacySurface.java` 生成 `net/minecraft/world/level/material/Material`（1.16.5 旧版桩，44 官方枚举常量）——既有 [4/8] 内联引擎 R2-15 已复核为 W2-OK（mod 隔离舱注入、宿主字节零接触）。为不回退既有复核结论，已将其加入 `ASM_GATE_WHITELIST`（仅豁免"生成 MC 名"判定，理由带 R2-15 引用；注释标明非任务规格原始条目）。若裁定该形态应 FAIL，删除 `tools/ast_analyzer.py` 中 `ASM_GATE_WHITELIST` 的 LegacySurface 条目即可（一行）。
3. **【既有 FAIL，非本代理范围】[4/8] 引擎 A 对 `src/nexus/selftest/ResourceLocationBridgeSelfTest.java` FAIL**：R9-16 的 WARN_REVIEWED 归档只覆盖 W1 WARN 路径，该文件同时命中 R3b（改写器 + MC 点名字面 `net.minecraft.resources.ResourceLocation`）硬 FAIL 路径（基线即如此）。需 selftest 属主处理：要么消除点名字面（改用非 MC 合成 fixture），要么在内联引擎为该文件补 R3b 复核豁免——二者都不在本代理拥有文件内（code_review.sh 是我的，但该文件的判定语义属 R9-16 复核流，不宜由本次任务单方面放宽）。
4. **【并行在途】门 [1]/[3]/[6]/[7]/[9] FAIL**：LITERAL_BODY=2（OpenGLRendererBridge.degradedAvailable 等）+ EMPTY_CTOR=1 + stub_eraser files=3 均为其他代理本轮在途改动（两次运行间计数在变：1→3 findings、stub 1→3），文档 missing 9→4 说明 docs 属主正在跟改。非本代理拥有文件，留给对应属主收口。
5. **【文档跟改，非本代理文件】`DOCUMENTATION.md` 仍写 "7/7 PASS"（§6/§6.1 及 [0/8] 表格行）**：code_review.sh 终态行已升级为 "PASS 8/8"，请文档属主同步为 8/8 并补 [8/8] GUI 证据链门与 [4/8] 双引擎描述（本代理未动 DOCUMENTATION.md——非拥有文件）。
