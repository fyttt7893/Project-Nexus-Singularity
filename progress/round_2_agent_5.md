# Round 2 — SA-2.5 ForgeSrgRemapper 链式重映射自检入口

## STATUS
DONE — 仅改动 `src/nexus/translate/ForgeSrgRemapper.java`（1600 → 1899 行），编译通过，
纯 JVM 自检 **15/15 PASS**（exit 0）；WARN 路径（内置表缺失）与同 JVM 重复运行均验证通过。
未 git 操作、未启动游戏、未手写 ASM 修改任何 net/minecraft 类、未触碰 MixinEnvironment。

## CHANGES（仅 ForgeSrgRemapper.java，含中文注释 + [SRG] 结构化日志）

### 1. `public static String selfTest()`（纯 JVM，绝不抛异常）
- **A 段 · 无 tsrg 表 → 单行 WARN 语义**：`build(null,…)` 与 `build(<缺失路径>,…)` 均返回
  `EMPTY_CHAIN`（身份断言）；同一缺口形态重复 build 只打 **1 行** `[SRG] WARN mapping table
  missing`（经 `NexusLogger.tail()` 计数断言去重）；空链 `resolveMethod/resolveField` 为
  null，`asmRemapper().map/mapMethodName/mapFieldName/mapDesc` 与 `mapDescRuntime` 全部恒等。
- **B 段 · 最小 SRG 内存表 + 反射注入伪 NexusIRemapper**：私有构造直接实例化（不触碰任何
  数据源），TSRG1 形态 3 条核心 + 1 条 L-desc 样本：
  `net/minecraft/src/C_1234_ → TitleScreen`、`func_12345_a → init`、`field_12346_b → fading`、
  `func_12347_c → renderBackground`（desc `(Lnet/minecraft/src/C_2345_;IIF)V`，`C_2345_ → GuiGraphics`）；
  `hostMappingsRef/modMappingsRef` 保持 null（宿主 ProGuard 缺失 = SA-1.6 链尾设计场景）。
  - B1：`NexusIRemapper.active()==null` 时全链 miss → 原名保留 / null（不抛）；
  - 注入：`active()` 为 null 时 `NexusIRemapper.load("1.21.1")`（package-private 同包直调），
    反射 `getDeclaredField("active")` + `trySetAccessible` 写入，**finally 还原**；已有挂载
    实例时直接复用（不写静态字段）。
  - B2（链式两段均命中：SRG 名→mojmap→obf）：
    - 方法面 `mapMethodName(C_1234_, func_12345_a, ()V)` = `aT_`（`resolveMethod` 同值）；
    - desc 面（方法）`mapMethodName(C_1234_, func_12347_c, (Lnet/minecraft/src/C_2345_;IIF)V)`
      = `b`——SRG 时代 desc 经 `descToMojmap` 译为 mojmap desc 后被链尾精确匹配；
    - desc 失配 `(I)V` → 保持原名 `func_12345_a`（宁可不映射，绝不映射错）；
    - 字段面 `mapFieldName(C_1234_, field_12346_b, Z)` = `y`（`resolveField` 同值）；
    - 类面 `map(TitleScreen)` = `fof`（classMap miss → `mapClassChained` 链尾）；
    - desc 面 `mapDescRuntime("(LTitleScreen;)V")` = `mapDesc(...)` = `(Lfof;)V`；
    - 自加载 1.21.1 表额外断言独立硬编码真值 `aT_/b/y/fof`（非循环自证）。
- **C 段 · 产线 `build()` 路径**：临时最小 tsrg（`java.io.tmpdir/nexus-srg-selftest*/joined.tsrg`，
  5 行：2 类行 + 2 方法行 + 1 字段行，TSRG1 格式）+ 内存 `ProguardMappings`（obf↔mojmap 类表、
  args-only 成员键、fieldDesc）+ `hostMappings=null` → 缺口 WARN + EMPTY 表降级；构建期类链
  `chainedViaIRemapper=2`，`map(C_1234_)`=`fof`、`mapDescRuntime("(LC_1234_;)V")`=`(Lfof;)V`、
  方法/字段/L-desc 方法全部经链尾命中。临时目录 finally 清理。
- 收尾：`tailRestored`（active 还原为 prev）+ `cacheStampSeparated`（还原后同三元组回到
  null——缓存键链尾身份戳分离实证）。
- 返回单行：`[SRG] selftest PASS: checks=15 tail=…; <ok 标签…>` / `[SRG] selftest FAIL: checks=N
  failed=M; <明细…> | ok: …` / `[SRG] selftest WARN: …`（内置表缺失 entryCount=0，或当前挂载
  表不含锚定样本——环境缺口非失败，不抛异常）。

### 2. `public static void main(String[] args)`
调用 `selfTest()` 并 `System.out.println` 单行结果；`FAIL` 退出码 2，PASS/WARN 退出码 0。

### 3. 类 javadoc 增补 SA-2.5 段落（自检三段语义与入口）。

## COMPILE
```
cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 \
  -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa2_5_classes \
  src/nexus/translate/ForgeSrgRemapper.java
```
结果：**COMPILE_OK**（仅既存 deprecation note）。
附加：直接调用方联合编译通过（NexusKernel / NsmeTopPatternResolver / NsmeBridgeRegistry /
NsmeBridgeFabricMember / NsmeBridgeSrgMember / SrgGapReport / TinyRemapperIntegration /
TranslationEngine / ObfuscationReflectionHelper）——签名零破坏。

## RUN
```
java -cp "/tmp/sa2_5_classes:build/classes:lib/*" nexus.translate.ForgeSrgRemapper
```
关键诊断行（NexusLogger stdout）：
```
[WARN] [SRG] WARN mapping table missing: tsrg=null — SRG chain NOT built (empty chain returned, ...)
[WARN] [SRG] WARN mapping table missing: tsrg=/tmp/nexus-srg-selftest-missing-….tsrg — SRG chain NOT built (...)
[INFO] [SRG] chained remap engaged via NexusIRemapper (mojmap->obf fallback): kind=method net.minecraft.client.gui.screens.TitleScreen/init -> aT_
[INFO] [SRG] chained remap engaged via NexusIRemapper (mojmap->obf fallback): kind=field net.minecraft.client.gui.screens.TitleScreen/fading -> y
[INFO] [SRG] chained remap engaged via NexusIRemapper (mojmap->obf fallback): kind=class net/minecraft/client/gui/screens/TitleScreen -> fof
[WARN] [SRG] WARN mapping table missing: modProguard=ok hostProguard=MISSING — substituting EMPTY tables (degraded build; ...)
[INFO] ForgeSrgRemapper: chain built tsrg=v1 classes=2 chainedViaIRemapper=2 methods=0 fields=0 unmapped=3 nameGlobal=0/0 (tsrg=joined.tsrg)
```
selfTest 输出行（exit 0）：
```
[SRG] selftest PASS: checks=15 tail=selfloaded-1.21.1(entries=119771); noTsrg=EMPTY_CHAIN; noTsrg=warnOncePerShape; noTsrg=resolveNull; noTsrg=identity; noTail=identity; anchor=1.21.1 ground truth (aT_/b/y/fof); chain method func_12345_a->init->aT_; chain methodDesc func_12347_c->renderBackground->b; chain descMismatch=(I)V kept; chain field field_12346_b->fading->y; chain class TitleScreen->fof; chain desc (Lnet/minecraft/client/gui/screens/TitleScreen;)V->(Lfof;)V; buildPath tsrg1 class/method/field/desc via chain tail; tailRestored; cacheStampSeparated
```
附加验证：
- WARN 路径（classpath 不含 `build/classes`，内置表缺失）：
  `[SRG] selftest WARN: NexusIRemapper builtin table unavailable (entryCount=0; …) — chain tail NOT verifiable, chained checks skipped; load NOT interrupted | passed checks=7 fails=0`，exit 0，不抛；
- 同 JVM 连续两次 `selfTest()`：均 15/15 PASS（静态去重集 GAP_WARNED/CHAIN_HIT_LOGGED 不影响断言——缺失路径按 nanoTime 唯一）；
- 临时目录 `/tmp/nexus-srg-selftest*` 运行后已清理。

## REQUESTS
- 无阻塞。备注（非本任务文件）：
  1. 自检依赖 `build/classes` 上的 `nexus/obf/runtime_mappings.tiny`（或运行期已挂载的
     `NexusIRemapper.active()`）；若希望 `SelfTestRunner --selftest` 纳入本项，可在其清单
     追加 `ForgeSrgRemapper::selfTest`（返回行含 `selftest PASS/WARN/FAIL` 可直接判定）。
  2. 自检揭示的产线事实（非 bug）：`build(tsrg, modPg, null)` 降级构建日志 `methods=0 fields=0`
     仅统计直连键（host ProGuard 命中），srg→mojmap 名表照常建立、成员第二段经链尾补全——
     如需日志更直观，可考虑在 chain built 行追加 `nameTables=srgMethodToMojmap.size()/…`。
