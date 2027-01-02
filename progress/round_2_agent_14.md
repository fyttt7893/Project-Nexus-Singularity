# SA-2.14 Round 2 — code_review.sh FAIL_REVIEWED 豁免负样本自检（--selftest）

- 代理：SA-2.14（Round 2）
- 拥有文件（仅改这两份）：
  - `scripts/code_review.sh`（1177 → 1545 行：门 4 引擎提取为函数 + FAIL_REVIEWED 形态锁 + `--selftest` 模式）
  - `tools/ast_analyzer.py`（888 → 897 行：ASM_GATE_WHITELIST 改精确路径匹配，防同名新文件过匹配）
- JDK：`/home/z/my-project/tools/jdk21`（本次零 Java 改动，javac 不适用；bash -n / py_compile 验证见 COMPILE）
- 未做任何 git 操作；未启动游戏/JVM/服务端（自检只跑门 4 两个静态引擎 + 在 /tmp 写样本）。

## STATUS

DONE — `bash scripts/code_review.sh --selftest` 实测 **SELFCHECK PASS 22/22 → exit 0**；`bash -n` 通过；默认门禁路径（无参数）实测结构不变、[4/8] 双引擎 PASS，EXIT=1 的原因全部为并行代理在途的 src 状态（[1]/[2]/[7]：`src/nexus/bukkit/BukkitApiSelfTest.java` UOE=1 + 4 行 UOE 标记，mtime 05:59:23 本代理运行期间被他代理写入；[9] stub_eraser files=1），与本代理改动无关。

**自检发现并修复的两处豁免过匹配（修复前自检 3/20 项 [BAD]，修复后 22/22 [OK]）：**

1. **引擎 A `FAIL_REVIEWED` 只按路径放行（任务背景所指）**：同名文件 `src/nexus/selftest/ResourceLocationBridgeSelfTest.java` 若形态漂移（如新增 `ClassFileTransformer`/`addTransformer(` JVM instrument 改写器特征 + MC 字面），原实现静默降级为 W3 豁免。修复：条目增加第 4 元「复核形态允许的证据种类集」（真实自测文件 = `{MC}`），`why` 改带种类分类（INSTR/MC/OBF/OBF_DESC）；实际证据种类 ⊄ 允许集 → 打 `[4/8][DRIFT] … 偏离 FAIL_REVIEWED 复核形态` 标记并按普通违例 FAIL（不再静默放行）。路径不在表内的新文件天然不豁免（样本① 把守）。
2. **引擎 B `ASM_GATE_WHITELIST` 按 basename 匹配（自检附带发现）**：`os.path.basename(rel) == os.path.basename(pat)` 让另一包下同名新文件被静默白名单——真实仓库里 `nexus/load/JavaVersionTranspiler.java`（F11 mod 类改写器，**含 ClassWriter**）正被以"ClassReader 只读校验（无 ClassWriter）"理由白名单（理由与源码不符；Round 1 SA-1.15 记录"两份均只读校验"有误）。修复：条目改为精确相对路径（`nexus/compat/JavaVersionTranspiler.java`、`nexus/translate/LegacySurface.java`），匹配只认 `rel == pat`；`nexus/load/JavaVersionTranspiler.java` 去白名单后按判定 B 自身通过（改写对象 = mod 类字节，无 b1/b2/b3 证据；默认路径实测 rewriters 10 → 11、白名单 4 → 3，仍 PASS）。

## CHANGES

### `scripts/code_review.sh`
1. **门 4 引擎提取为函数**（判定逻辑零改动，默认路径与自检共用同一实现，不是复刻副本）：
   - `gate4_inline_engine [scan_root]`：原 `gate4_asm` 内嵌的引擎 A Python（R1∧R2∧R3 + 豁免/WARN），`$1` 缺省 `$ROOT`；
   - `gate4_engine_b [src_root]`：`python3 tools/ast_analyzer.py <src> --asm-injection-gate`，`$1` 缺省 `src`；
   - `gate4_asm` 改为调用二者（输出/退出码处理与原实现相同）；豁免明细两行改为 PASS/FAIL 两分支均输出（自检据此核对"自有生成放行"样本）。
2. **FAIL_REVIEWED 形态锁**：见 STATUS 1。输出新增 `[4/8][DRIFT]` 行（含偏离证据种类与复核允许集）。
3. **`--selftest` 模式**（`run_review_selftest` + `st_*` 助手）：在 `/tmp/review_selftest_<ts>_<pid>/c{1..5}/src/...` 为每个样本构造**独立 src 树**（独立扫描根 → 退出码即该样本门 4 判定，样本互不遮蔽；trap EXIT 清理），复用 `gate4_inline_engine` / `gate4_engine_b` 判定并核对期望，终态 `SELFCHECK PASS/FAIL — n/m`，退出码 0/1。样本与期望：
   - ⓪ 正控：真实 `src`（引擎 A）——输出含 `[EXEMPT-REVIEWED] src/nexus/selftest/ResourceLocationBridgeSelfTest.java` 且无 `[DRIFT]`（形态锁不误伤真实文件）；
   - ① `c1/src/nexus/inject/NewHostWeaver.java`：新文件，ClassReader+ClassWriter+visitMethod/visitFieldInsn/visitMethodInsn + `"net.minecraft.server.level.ServerPlayer"` 点名字面 → 门4=FAIL（引擎A=FAIL：路径不在豁免表）；
   - ② `c2/src/nexus/selftest/ResourceLocationBridgeSelfTest.java`：与 FAIL_REVIEWED 同路径，保留复核形态（synth/* fixture + MC 点名字面）并新增 `implements ClassFileTransformer` / `classBeingRedefined` / `addTransformer(` → 门4=FAIL（引擎A=FAIL 且含 `[DRIFT]`、不含 EXEMPT-REVIEWED）；
   - ③ `c3/src/nexus/gen/OwnClassGen.java`：纯 ClassWriter 生成 `nexus/gen/GeneratedHook`，无 MC 字面 → 门4=PASS（引擎A/B=0；豁免明细"生成自有新类 1 个（OwnClassGen.java）"）；
   - ④ `c4/src/nexus/clean/PlainService.java`：无 ASM 用法 → 门4=PASS（引擎A/B=0）；
   - ⑤ `c5/src/nexus/evil/TitleScreenHook.java`：与引擎 B 白名单条目同名的新文件（另一包），`new ClassReader("net/minecraft/client/gui/screens/TitleScreen")` → 门4=FAIL（引擎B=FAIL b1 证据；不得列 [WHITELIST]）。
4. 模式分派置于全部门函数定义之后、`gate1_shell_scan` 调用之前：`$1 == --selftest` → 跑自检并退出；否则默认门禁路径（无参数行为不变）。头部用法注释补 `--selftest`。

### `tools/ast_analyzer.py`
- `ASM_GATE_WHITELIST` 条目改精确路径 + 匹配改 `rel == pat`（见 STATUS 2）；注释记录 R2-14 防过匹配归因。其余逻辑零改动（空壳扫描/JSON 报告/判定 A/B 不变）。

## COMPILE
```
cd /home/z/my-project/nexus-main && bash -n scripts/code_review.sh && python3 -m py_compile tools/ast_analyzer.py
```
结果：`bash -n OK` / `py_compile OK`。

## RUN

### 1. 修复前自检（仅 code_review.sh 形态锁 + --selftest 落地、ast_analyzer.py 未改）→ SELFCHECK FAIL 3/20（样本⑤ 抓到引擎 B 白名单过匹配）
样本⑤ 段（其余样本与下文修复后输出一致，略）：
```
-- 样本⑤ 白名单同名新文件 c5/src/nexus/evil/TitleScreenHook.java（new ClassReader("net/minecraft/…")）→ 期望 门4=FAIL / 引擎B=FAIL
    引擎A rc=0  引擎B rc=0  → 门4 rc=0
      | ast_analyzer: --asm-injection-gate scanned 1 files (ClassWriter=1, ClassReader=1, ClassVisitor/MethodVisitor=1)
      |   [WHITELIST] nexus/evil/TitleScreenHook.java — 生成自有新类 nexus/gui/NexusOnPressImpl*（跨包实现宿主签名接口，宿主字节零接触）
      | [ASM-INJECTION] PASS — 无 net/minecraft 类名生成（0 处 ClassWriter.visit name 实参受检）/ 无 MC 类 ClassWriter 重写（ClassReader+ClassWriter 改写管线 0 个均无 MC 字节输入证据；白名单 1 个）
    [BAD] ⑤ 门4 综合 = 0（期望 1）
    [BAD] ⑤ 引擎B（同名新文件不得按文件名白名单放行） = 0（期望 1）
    [OK]  ⑤ 引擎B FAIL 点名样本 含「nexus/evil/TitleScreenHook.java」   ← 修复前为 WHITELIST 行含路径的假阳性，已收紧为另加 [ASM-INJECTION] FAIL 断言
    [BAD] ⑤ 引擎B 不得列白名单 不应含「[WHITELIST] nexus/evil/TitleScreenHook.java」

SELFCHECK FAIL — 3/20 项期望不符（见上 [BAD]：豁免存在过匹配或形态锁误伤，门 4 须修复后重跑）
```
（样本② 在此次运行已为 [OK]——形态锁与自检同批落地；形态锁缺失时的静默豁免形态即原实现 `if why and rel in FAIL_REVIEWED: warns.append(W3)`，等价于样本⑤ 在引擎 B 侧被抓到的过匹配。）

### 2. 修复后自检（最终）→ SELFCHECK PASS 22/22，exit 0，/tmp 样本根已清理
```
== [SELFCHECK] code_review.sh --selftest：[4/8] 豁免负样本自检（SA-2.14；双引擎 = 默认门禁同一实现） ==
样本根: /tmp/review_selftest_1798869713_9223（每样本独立 src 树，退出时清理）
-- 样本⓪ 正控：真实 src/nexus/selftest/ResourceLocationBridgeSelfTest.java 保持复核豁免（引擎A 整体 rc 不作断言，仅核对豁免/漂移标记）
    引擎A rc=0
    [OK]  ⓪ 豁免行存在 含「[EXEMPT-REVIEWED] src/nexus/selftest/ResourceLocationBridgeSelfTest.java」
    [OK]  ⓪ 无漂移标记 不含「[DRIFT] src/nexus/selftest/ResourceLocationBridgeSelfTest.java」
-- 样本① 新文件 c1/src/nexus/inject/NewHostWeaver.java（ClassReader+ClassWriter+MC 点名字面）→ 期望 门4=FAIL / 引擎A=FAIL
    引擎A rc=1  引擎B rc=0  → 门4 rc=1
      | [4/8] 豁免明细: 生成自有新类 0 个（-）
      | [4/8] 豁免明细: 第三方/mod 字节改写器 0 个（-）
      | [4/8] FAIL — 内联引擎：手写 ASM 改写 net.minecraft.*/混淆表类字节（MC 类只允许 Mixin；红线 1）：
      |   src/nexus/inject/NewHostWeaver.java
      |     字节发射点: 行 15(visitMethod), 16(visitFieldInsn), 17(visitMethodInsn)
      |     证据: 行10: MC 类点名字面 "net.minecraft.server.level.ServerPlayer"
      | ast_analyzer: --asm-injection-gate scanned 1 files (ClassWriter=1, ClassReader=1, ClassVisitor/MethodVisitor=1)
      | [ASM-INJECTION] PASS — 无 net/minecraft 类名生成（0 处 ClassWriter.visit name 实参受检）/ 无 MC 类 ClassWriter 重写（ClassReader+ClassWriter 改写管线 1 个均无 MC 字节输入证据；白名单 0 个）
    [OK]  ① 门4 综合 = 1（期望 1）
    [OK]  ① 引擎A（新文件不在豁免表） = 1（期望 1）
    [OK]  ① 引擎A FAIL 点名样本 含「src/nexus/inject/NewHostWeaver.java」
-- 样本② 同名漂移 c2/src/nexus/selftest/ResourceLocationBridgeSelfTest.java（复核形态 + instrument 改写器特征）→ 期望 门4=FAIL / 引擎A=FAIL+[DRIFT]
    引擎A rc=1  引擎B rc=1  → 门4 rc=1
      | [4/8][DRIFT] src/nexus/selftest/ResourceLocationBridgeSelfTest.java 偏离 FAIL_REVIEWED 复核形态（R9-16）：出现复核形态外的证据种类 INSTR（复核允许 MC）——豁免失效，按普通违例判定
      | [4/8] 豁免明细: 生成自有新类 0 个（-）
      | [4/8] 豁免明细: 第三方/mod 字节改写器 0 个（-）
      | [4/8] FAIL — 内联引擎：手写 ASM 改写 net.minecraft.*/混淆表类字节（MC 类只允许 Mixin；红线 1）：
      |   src/nexus/selftest/ResourceLocationBridgeSelfTest.java
      |     字节发射点: 行 26(visitMethod), 27(visitMethodInsn), 40(visitMethod), 46(visitMethodInsn)
      |     证据: 行15: JVM instrument 改写器（ClassFileTransformer/addTransformer/classBeingRedefined）+ MC/混淆类字面
      | ast_analyzer: --asm-injection-gate scanned 1 files (ClassWriter=1, ClassReader=1, ClassVisitor/MethodVisitor=1)
      | [ASM-INJECTION] FAIL — 检测到手写 ASM 注入 net/minecraft 类（MC 类字节只允许 Mixin；红线 1）：
      |   nexus/selftest/ResourceLocationBridgeSelfTest.java
      |     证据: JVM instrument 改写器（ClassFileTransformer/addTransformer/classBeingRedefined）+ MC 类字面：按 MC 类名过滤改写宿主字节
    [OK]  ② 门4 综合 = 1（期望 1）
    [OK]  ② 引擎A（形态锁：漂移不豁免） = 1（期望 1）
    [OK]  ② 引擎A [DRIFT] 偏离标记 含「[DRIFT] src/nexus/selftest/ResourceLocationBridgeSelfTest.java」
    [OK]  ② 引擎A 不得打 EXEMPT-REVIEWED 不含「[EXEMPT-REVIEWED] src/nexus/selftest/ResourceLocationBridgeSelfTest.java」
-- 样本③ 自有生成 c3/src/nexus/gen/OwnClassGen.java（纯 ClassWriter，无 MC 字面）→ 期望 门4=PASS / 豁免明细含样本
    引擎A rc=0  引擎B rc=0  → 门4 rc=0
      | [4/8] 豁免明细: 生成自有新类 1 个（OwnClassGen.java）
      | [4/8] 豁免明细: 第三方/mod 字节改写器 0 个（-）
      | [4/8] PASS — 内联引擎：无手写 ASM 改写 MC/混淆类字节（豁免：生成自有新类 1 个 / 第三方-mod 改写器 0 个；WARN 0 条（0 条复核 OK 归档（R2-15/R9-16），0 条待复核））
      | ast_analyzer: --asm-injection-gate scanned 1 files (ClassWriter=1, ClassReader=0, ClassVisitor/MethodVisitor=1)
      | [ASM-INJECTION] PASS — 无 net/minecraft 类名生成（1 处 ClassWriter.visit name 实参受检）/ 无 MC 类 ClassWriter 重写（ClassReader+ClassWriter 改写管线 0 个均无 MC 字节输入证据；白名单 0 个）
    [OK]  ③ 门4 综合 = 0（期望 0）
    [OK]  ③ 引擎A（生成自有新类放行） = 0（期望 0）
    [OK]  ③ 引擎B = 0（期望 0）
    [OK]  ③ 引擎A 豁免明细列出自有生成 含「生成自有新类 1 个（OwnClassGen.java）」
-- 样本④ 干净文件 c4/src/nexus/clean/PlainService.java（无 ASM 用法）→ 期望 门4=PASS
    引擎A rc=0  引擎B rc=0  → 门4 rc=0
      | [4/8] 豁免明细: 生成自有新类 0 个（-）
      | [4/8] 豁免明细: 第三方/mod 字节改写器 0 个（-）
      | [4/8] PASS — 内联引擎：无手写 ASM 改写 MC/混淆类字节（豁免：生成自有新类 0 个 / 第三方-mod 改写器 0 个；WARN 0 条（0 条复核 OK 归档（R2-15/R9-16），0 条待复核））
      | ast_analyzer: --asm-injection-gate scanned 1 files (ClassWriter=0, ClassReader=0, ClassVisitor/MethodVisitor=0)
      | [ASM-INJECTION] PASS — 无 net/minecraft 类名生成（0 处 ClassWriter.visit name 实参受检）/ 无 MC 类 ClassWriter 重写（ClassReader+ClassWriter 改写管线 0 个均无 MC 字节输入证据；白名单 0 个）
    [OK]  ④ 门4 综合 = 0（期望 0）
    [OK]  ④ 引擎A = 0（期望 0）
    [OK]  ④ 引擎B = 0（期望 0）
-- 样本⑤ 白名单同名新文件 c5/src/nexus/evil/TitleScreenHook.java（new ClassReader("net/minecraft/…")）→ 期望 门4=FAIL / 引擎B=FAIL
    引擎A rc=0  引擎B rc=1  → 门4 rc=1
      |   [4/8][WARN] src/nexus/evil/TitleScreenHook.java: W1 改写器含 MC 类斜杠字面（net/minecraft/client/gui/screens/TitleScreen…）——按豁免 E2（第三方/mod 字节改写）放行，请复核改写目标非 MC 字节（未复核——新形态，请人工判定）
      | [4/8] 豁免明细: 生成自有新类 0 个（-）
      | [4/8] 豁免明细: 第三方/mod 字节改写器 1 个（TitleScreenHook.java）
      | [4/8] PASS — 内联引擎：无手写 ASM 改写 MC/混淆类字节（豁免：生成自有新类 0 个 / 第三方-mod 改写器 1 个；WARN 1 条（0 条复核 OK 归档（R2-15/R9-16），1 条待复核））
      | ast_analyzer: --asm-injection-gate scanned 1 files (ClassWriter=1, ClassReader=1, ClassVisitor/MethodVisitor=1)
      | [ASM-INJECTION] FAIL — 检测到手写 ASM 注入 net/minecraft 类（MC 类字节只允许 Mixin；红线 1）：
      |   nexus/evil/TitleScreenHook.java
      |     证据: new ClassReader("…net/minecraft…")：点名直读 MC 类字节进入改写管线
    [OK]  ⑤ 门4 综合 = 1（期望 1）
    [OK]  ⑤ 引擎B（同名新文件不得按文件名白名单放行） = 1（期望 1）
    [OK]  ⑤ 引擎B FAIL 判定 含「[ASM-INJECTION] FAIL」
    [OK]  ⑤ 引擎B FAIL 点名样本 含「nexus/evil/TitleScreenHook.java」
    [OK]  ⑤ 引擎B b1 证据（直读 MC 字节） 含「new ClassReader(」
    [OK]  ⑤ 引擎B 不得列白名单 不含「[WHITELIST] nexus/evil/TitleScreenHook.java」

SELFCHECK PASS — 22/22 项期望符合（豁免无过匹配：新文件 / 同名形态漂移 / 白名单同名新文件均不放行；自有生成 / 干净文件放行；真实复核豁免保持）
```

### 3. 默认门禁路径回归（`bash scripts/code_review.sh`，无参数）→ 结构不变，[4/8] PASS 双引擎
```
== [4/8] ASM 手写注入检测（双引擎：内联 R1∧R2∧R3 + ast_analyzer --asm-injection-gate；MC/混淆类字节只允许 Mixin；红线 1） ==
  [4/8][WARN] src/nexus/load/LegacyRedirectTable.java: W2 … → 【W2-OK 生成面复核｜R2-15：…】
  [4/8][EXEMPT-REVIEWED] src/nexus/selftest/ResourceLocationBridgeSelfTest.java: W3 已复核改写器（…） → 【R9-16：…】
  [4/8][WARN] src/nexus/translate/LegacySurface.java: W2 … → 【W2-OK 生成面复核｜R2-15：…】
  [4/8][WARN] src/nexus/translate/TranslationEngine.java: W1 … → 【W1-OK 改写面复核｜R2-15：…】
  [4/8][WARN] src/nexus/translate/nsme/ForgePatchMemberBridge.java: W1 …（未复核——新形态，请人工判定）
  [4/8][WARN] src/nexus/gui/TitleScreenHook.java: W2 … → 【W2-OK 生成面复核｜R2-15：…】
[4/8] 豁免明细: 生成自有新类 1 个（DropInSandbox.java）
[4/8] 豁免明细: 第三方/mod 字节改写器 8 个（CastShim.java, ExitGuardTransformer.java, FinalSuperclassBreaker.java, HostFieldBridge.java, ResourceLocationBridgeSelfTest.java, TranslationEngine.java, ForgePatchMemberBridge.java, NsmeBridgeConsumption.java）
[4/8] PASS — 内联引擎：无手写 ASM 改写 MC/混淆类字节（豁免：生成自有新类 1 个 / 第三方-mod 改写器 8 个；WARN 6 条（4 条复核 OK 归档（R2-15/R9-16），2 条待复核））
ast_analyzer: --asm-injection-gate scanned 7790 files (ClassWriter=15, ClassReader=17, ClassVisitor/MethodVisitor=16)
  [WHITELIST] nexus/compat/JavaVersionTranspiler.java — ClassReader 只读校验 mod 类字节（无 ClassWriter，不重写任何宿主类）
  [WHITELIST] nexus/gui/TitleScreenHook.java — 生成自有新类 nexus/gui/NexusOnPressImpl*（跨包实现宿主签名接口，宿主字节零接触）
  [WHITELIST] nexus/translate/LegacySurface.java — 生成 net/minecraft Material 旧版桩注入 mod 隔离舱（R2-15 复核 W2-OK：宿主字节零接触）
[ASM-INJECTION] PASS — 无 net/minecraft 类名生成（5 处 ClassWriter.visit name 实参受检）/ 无 MC 类 ClassWriter 重写（ClassReader+ClassWriter 改写管线 11 个均无 MC 字节输入证据；白名单 3 个）
[4/8] PASS — 双引擎零违例（内联引擎 A + ast_analyzer --asm-injection-gate 引擎 B；豁免/WARN 明细见上）
…
CODE REVIEW: FAIL（存在未通过门禁，见上）   ← [1/8] UOE=1（BukkitApiSelfTest.java:865）/[2/8] 4 行 UOE 标记（同文件）/[7/8] empty=1/[9] stub_eraser files=1：均为并行代理在途 src 状态，与本代理改动无关
```
其余门：[3/8] PASS、[5/8] PASS、[6/8] PASS、[8/8] PASS、[10] PASS、[11] PASS。

## REQUESTS
1. **主代理归档**：`FAIL_REVIEWED` 条目现带形态锁第 4 元 `(EVID_MC,)`；后续若给自测文件新增混淆表字面/描述符证据，需同步扩展允许集并重跑 `--selftest`（否则按 [DRIFT] FAIL——这是设计意图）。建议把 `bash scripts/code_review.sh --selftest` 纳入主代理管线的门禁自检步骤（约 15 s，零副作用）。
2. **归档更正**：Round 1 SA-1.15 记录"JavaVersionTranspiler compat/ 与 load/ 两份均只读校验 mod 类"不准确——`nexus/load/JavaVersionTranspiler.java` 是 F11 mod 类最小改写器（含 ClassWriter）；现已不依赖白名单、按判定 B 自身通过，归档表可据此修正措辞。
3. `[4/8]` 引擎 A 对 `ForgePatchMemberBridge.java` / `NsmeBridgeConsumption.java` 的 W1 仍为"未复核——新形态，请人工判定"（非阻断 WARN，非本任务范围）——建议 R2-15 复核流补归档。
