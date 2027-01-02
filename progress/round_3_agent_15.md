# Round 3 · SA-3.15 · 门禁 [4/8] W1 WARN 复核归档（ForgePatchMemberBridge / NsmeBridgeConsumption / TranslationEngine）

- 代理：SA-3.15（Round 3）
- 拥有文件（仅改此一个）：`scripts/code_review.sh`。零 src 改动、零 git 操作、未启动游戏/客户端。
- 入档时点：Round 3（复核基准 = 当前工作树；JDK /home/z/my-project/tools/jdk21 未用到——本任务纯静态复核 + bash/python 门禁）

## STATUS

DONE（门禁 [4/8] 双引擎 PASS；WARN 6 条全部复核 OK 归档，0 条待复核；`--selftest` 22/22 PASS）。
三文件均判定 **合法豁免（E2 语义：改写对象 = 隔离舱内 mod / 内核桩字节，宿主 MC 字节零接触）**，无违例需上报。

注意：`bash scripts/code_review.sh` 整体退出码 1 —— 由 **[6/8] 文档一致性** FAIL 导致（文档指标过期，
与本任务无关、改动前即如此；详见 REQUESTS #1）。[1/8]–[5/8]、[7/8]–[11] 全 PASS。

## REVIEW（逐文件判定 + 证据行号）

判定口径：R1（手写 visitXxx 字节发射）∧ R2（ClassReader+ClassWriter 改写管线）∧ R3（MC 宿主目标证据：
JVM instrument 特征 / MC 类点名字面 / 混淆表类字面 / 混淆表描述符字面）。R3 全不成立 → E2 豁免；
含 MC 斜杠整串字面 → W1（待人工确认"改写目标非 MC 字节"）。核心问题 = **ClassReader 的输入字节是谁的**。

### 1. `src/nexus/translate/nsme/ForgePatchMemberBridge.java` → 合法（W1 → 归档 W1-OK，R3-15）

| 证据 | 行号 | 内容 |
|---|---|---|
| 改写入口 | :184 | `rewrite(String className, byte[] bytes, TranslationEngine engine)`——bytes 由调用方传入 |
| R2 管线 | :208 / :211 / :213 | `new ClassReader(bytes)` → `new ClassWriter(0)` → `reader.accept(new ClassVisitor(ASM9, writer){…}, 0)` |
| R1 发射 | :221-245 | `visitMethodInsn` 覆写；:229 `super.visitMethodInsn(INVOKESTATIC, def.mojmapOwner, def.member, def.tolerantDesc)`；:244 其余原样透传；:249 仅 touched 时返回 `writer.toByteArray()` |
| MC 斜杠字面 | :87 | `"net/minecraft/advancements/critereon/ItemPredicate"` = 补丁成员表 `mojmapOwner`：既是 mod 调用点 owner **匹配键**（:173/:227），又是重定向目标 owner —— 目标是 nexus-api.jar 内 bay 桩的 Object 容忍重载（类注释 :34-39），**不是宿主 ItemPredicate 类字节** |
| MC 斜杠字面 | :275 / :286 | selfTest 的 descShape/ownerMatches 匹配样例（纯字符串比对，无 ASM） |
| obf 短名 | :277 / :281 / :287-288 | `"akr"`/`"cs"`/`"ca"` 仅 selfTest 比对；均不在混淆表 {fof,doy,eeb,fdg,fhk,zg,acx,ama,apn,aoc} → R3c 不成立 |
| 宿主映射使用面 | :102-103 | 仅 `engine.hostMappings().obfInternal(mojmapOwnerDots)` 查表得名，**不读任何宿主字节** |
| instrument 特征 | — | 全文无 ClassFileTransformer / addTransformer / classBeingRedefined（rg 零命中）→ R3a 不成立 |
| **调用点（决定性）** | `NexusClassLoader.java:359-360` | `ForgePatchMemberBridge.rewrite(name, transformed, engine)` 位于 `defineThroughPipeline`（:317）内、紧随 `engine.rewrite`（:351）；输入 `transformed` 源自 `readResourceWithRetry(resource)`（:282 P2 路径 / :232 P1 路径）= **舱内 jar（mod / nexus-api.jar / 内核链）资源字节** |
| 宿主 MC 隔离佐证 | `NexusClassLoader.java:331` / :275 | `DropInSandbox.gateBayDefine` 拒绝 drop-in 舱内定义 net.minecraft.**；注释明示"net.minecraft.* 不得经第二路径定义（只认宿主/父链）"；宿主类经 `hostFallback()` `Class.forName` 原样返回（:241-250 / :294-303），**从不进入 define 管线** |

结论：改写对象 = 舱内 define 管线中的 mod 字节；MC 斜杠字面为匹配键/桩 owner 名；无宿主字节读写 → E2 合法。
归档条目已入 `WARN_REVIEWED`（形态 W1 / 标记 "W1-OK 改写面复核" / 轮次 R3-15 / 证据如上）。

### 2. `src/nexus/translate/nsme/NsmeBridgeConsumption.java` → 合法（E2 直通；**当前不产生 W1**）

| 证据 | 行号 | 内容 |
|---|---|---|
| 改写入口 | :640 | `generateShadow(GapDef def, byte[] stubBytes, ClassLoader bayLoader)` |
| **输入字节来源** | :371 → :614-630 | `stubBytes = readStub(def.ownerInternal)`；`readStub` = `NsmeBridgeConsumption.class.getClassLoader().getResourceAsStream(internalName + ".class")` —— **内核 jar 自身的桩类字节**（ForgeConfigSpec$Builder / Lazy 桩，owner 见 :127-132 的 `BUILDER_OWNER_INTERNAL` / `LAZY_OWNER_INTERNAL`，均 net.minecraftforge.*） |
| R2 管线 | :660 / :661 / :662-680 | `new ClassReader(stubBytes)` → `new ClassWriter(reader, COMPUTE_MAXS)` → accept（Lazy 族摘除原 get() :666-668） |
| R1 发射 | :720-791 | `addBridgeMembers`：`writer.visitMethod`（:732 of / :748 get / :776 configure）、`visitMethodInsn`（:738/:753/:763/:781）、`visitFieldInsn`（:742/:756/:761）；owner 全为 `def.ownerInternal`（Forge 桩）、`nexus/runtime/BehaviorProbe`、`java/util/function/Supplier`、`nexus/translate/nsme/NsmeBridgeConfigSpec`、`org/apache/commons/lang3/tuple/Pair`（CHECKCAST :786） |
| 输出去向 | :377 → :393 → :434/:455/:525 | 影子字节经 `bay.defineGenerated(...)` **仅注入隔离舱** generated 缓存；:399-407 校验定义加载器 == bayLoader，否则不计 |
| 只读 ClassReader | :512 / :536 / :550 / :570 / :703 / :842 | getSuperName / getInterfaces / NestHost / NestMembers / stubHasMember（SKIP_CODE）/ selfTest getClassName —— 输入均为 `readStub(member)`（:438/:446）或影子产物，无 writer |
| MC 字面 | — | 全文 **零** `net/minecraft` 文本（rg 零命中）→ 无 W1/W2；`net.minecraftforge.*` 诊断样例（:800-818）不匹配 MC 正则 |
| instrument 特征 | — | 无 ClassFileTransformer / addTransformer / classBeingRedefined |
| 调用点 | `NexusKernel.java:1257` | `NsmeBridgeConsumption.predefineInto(loader)`，紧随 :1239 构造舱加载器（NxAdapters 模式预定义） |

结论：改写对象 = 内核桩字节副本 → 舱内影子；宿主 MC 字节零接触 → E2 合法。
**与任务描述的差异**：当前工作树中该文件**不报 W1**（零 MC 字面），仅出现在"豁免明细: 第三方/mod 字节改写器 8 个"列表中。
因此 **未** 向 `WARN_REVIEWED` 补条目——表按 路径+W 种类 匹配，给当前无 WARN 的文件预归档会让未来任何新形态 W1
无人复核自动 OK（与"新形态请人工判定"语义相悖）。判定结论记录于此与脚本注释（WARN_REVIEWED 表头）。

### 3. `src/nexus/translate/TranslationEngine.java` → 合法（既有 R2-15 条目 + R3-15 再复核，SA-2.10 改动后）

| 证据 | 行号 | 内容 |
|---|---|---|
| 改写入口 | :357-364 | `rewrite(className, bytes, session)`："对隔离舱 mod 字节码执行 [A] 配方拦截 + [B] 命名空间重映射" |
| [A] R2 管线 | :376 / :377-379 / :382 | `new ClassReader(bytes)` → `LoaderAwareClassWriter(reader, session.loader()…, COMPUTE_FRAMES\|COMPUTE_MAXS)` → accept |
| [A] R1 发射 | :416-448 | `visitMethodInsn` 覆写；:426/:440 改写为 `INVOKESTATIC nexus/translate/generated/NxAdapters.<adapter>`；:447 其余透传 |
| [B] R2 管线 | :485 / :489 / :490-492 / :502-505 | `referencesMinecraft` 门 → ClassReader → LoaderAwareClassWriter → `BridgeMemberDedup` → asm-commons `ClassRemapper` |
| 生成面（无 Reader） | :977 / :979 | 纯 `ClassWriter(0)` 生成自有类 `nexus/translate/generated/NxAdapters`；:1009/:1019 `CHECKCAST net/minecraft/resources/ResourceLocation` 为生成类内的类型引用 |
| 只读预扫 | :267 | `scanRlCtorCallsBridgeable`：ClassReader + 无 writer 的 ClassVisitor，仅判定可桥性 |
| MC 斜杠字面 | :48 / :140-149 / :168 / :249 / :253 / :1009 / :1019 | LEGACY_PROVIDED 清单、配方 ownerPrefix/desc、RL_OWNER、适配器 desc/checkcast —— 全部是**舱内字节引用名的匹配模式/生成类型**，非改写目标 |
| **SA-2.10 改动区** | :558-830 | `NamespaceRemapper` 新增"obf owner + mojmap 成员名"放行：`mapFieldName` :626-634、`mapMethodName` :647-654、`resolveMethodName` :705-718、`resolveObfOwnerMojmapName` :736-790、`isObfOwner` :793-806、`logTranslate` :813-830。全部是 `Remapper` 回调内的**名称映射**（查 ProGuard 反向表 / NexusIRemapper），**不新增任何 ClassReader/ClassWriter/visitXxx 发射**，作用对象仍是 [B] 管线中的舱内字节 |
| SA-2.10 "obf 字面"核实 | :184 / :561 / :648 / :707 / :709 等 | fof / aT_ / dga / akr / cs 等 obf 名**仅出现于 javadoc/行注释**（门禁注释剥离后不计）；代码区字面仅 `"net/minecraft/"` 前缀判定（:575/:595/:651/:795，不构成 MC 类点名）、`"<init>"/"<clinit>"`、日志串——混淆表类字面正则扫描代码区**零命中** → R3 不成立（与门禁实际输出一致：W1 而非 FAIL） |
| 调用点 | `NexusClassLoader.java:348-351` | `engine.rewrite(name, transformed, session)` 在 `defineThroughPipeline` 内，输入同文件 1（舱内 jar 字节）；`rewriteGenerated`（:471）作用于自生成 NxAdapters（`NexusKernel.java:1244-1246`） |

结论：R2-15 判定（改写对象 = 隔离舱 mod 字节）在 SA-2.10 改动后**仍然成立**。既有条目已更新：
轮次 `R2-15` → `R2-15+R3-15`，证据刷新（原引用 `NexusClassLoader.java:289` 已漂移为 :351；补 SA-2.10 区结论）。

## RUN

`bash -n scripts/code_review.sh` → SYNTAX OK。

`bash scripts/code_review.sh`（门 4 相关行，逐字摘录）：

```
[4/8][WARN] src/nexus/translate/TranslationEngine.java: W1 改写器含 MC 类斜杠字面（net/minecraft/resources/ResourceLocation, …）——按豁免 E2（第三方/mod 字节改写）放行，请复核改写目标非 MC 字节 → 【W1-OK 改写面复核｜R2-15+R3-15：…】
[4/8][WARN] src/nexus/translate/nsme/ForgePatchMemberBridge.java: W1 改写器含 MC 类斜杠字面（net/minecraft/advancements/critereon/ItemPredicate…）——按豁免 E2（第三方/mod 字节改写）放行，请复核改写目标非 MC 字节 → 【W1-OK 改写面复核｜R3-15：…】
[4/8] 豁免明细: 第三方/mod 字节改写器 8 个（CastShim.java, ExitGuardTransformer.java, FinalSuperclassBreaker.java, HostFieldBridge.java, ResourceLocationBridgeSelfTest.java, TranslationEngine.java, ForgePatchMemberBridge.java, NsmeBridgeConsumption.java）
[4/8] PASS — 内联引擎：无手写 ASM 改写 MC/混淆类字节（豁免：生成自有新类 1 个 / 第三方-mod 改写器 8 个；WARN 6 条（6 条复核 OK 归档（R2-15/R9-16/R3-15），0 条待复核））
[ASM-INJECTION] PASS — 无 net/minecraft 类名生成（5 处 ClassWriter.visit name 实参受检）/ 无 MC 类 ClassWriter 重写（ClassReader+ClassWriter 改写管线 11 个均无 MC 字节输入证据；白名单 3 个）
[4/8] PASS — 双引擎零违例（内联引擎 A + ast_analyzer --asm-injection-gate 引擎 B；豁免/WARN 明细见上）
```

改动前对照：ForgePatchMemberBridge 行尾为"（未复核——新形态，请人工判定）"；汇总为"4 条复核 OK 归档，2 条待复核"。

`bash scripts/code_review.sh --selftest` → `SELFCHECK PASS — 22/22 项期望符合`（豁免无过匹配：新文件 / 同名形态漂移 /
白名单同名新文件均不放行；自有生成 / 干净文件放行；真实复核豁免保持）。

整体终态：`CODE REVIEW: FAIL（存在未通过门禁，见上）` —— 唯一 FAIL = [6/8]（见 REQUESTS #1），exit=1；[1/8][2/8][3/8][4/8][5/8][7/8][8/8][9][10][11] 全 PASS。

### 对 scripts/code_review.sh 的改动清单

1. `WARN_REVIEWED` 表：新增 `ForgePatchMemberBridge.java` 条目（W1 / W1-OK 改写面复核 / R3-15 / 证据）。
2. `WARN_REVIEWED` 表：`TranslationEngine.java` 条目轮次 `R2-15` → `R2-15+R3-15`，证据刷新（行号漂移修正 + SA-2.10 区结论）。
3. 表头注释：归档来源补 R3-15（progress/round_3_agent_15.md）；记录 NsmeBridgeConsumption 同轮复核、不预归档的理由。
4. 规则注释 W1 示例补 ForgePatchMemberBridge；PASS 汇总标签 `（R2-15/R9-16）` → `（R2-15/R9-16/R3-15）`。
5. **顺带修正（计数失真，请主代理知悉）**：原汇总 `待复核 = len(warns) - reviewed` 把 `FAIL_REVIEWED` 的 W3
   `[EXEMPT-REVIEWED]` 行（已归档豁免）也算作"待复核"——改动前显示"4 OK / 2 待复核"，实际待复核只有 1 条。
   现在W3 行计入 `reviewed`，汇总与实际一致（6 OK / 0 待复核）。判定逻辑（PASS/FAIL、WARN 行内容、形态锁）零变化，
   `--selftest` 22/22 不受影响。

## REQUESTS

1. **[6/8] FAIL 与本任务无关，需文档 owner 刷新指标**：`tools/verify_docs.py` missing=6 —— `ANALYSIS_REPORT.md:221/224/227`
   与 `DOCUMENTATION.md:452/455/458` 的 `files.scanned`（7791→7792）、`methods.total`（30821→30853）、
   `methods.handwritten`（3729→3761）与当前 src 复算不一致（Round 3 新增源码所致）。改动 code_review.sh 前后该门结果相同。
2. 任务描述称 `NsmeBridgeConsumption.java` 报 W1 —— 当前工作树中它**不报 W1**（零 MC 字面，纯 E2 直通）。按上理由未预归档；
   若主代理仍希望留一条"休眠"归档条目作记录，告知即可一行补入（但不建议，见 REVIEW #2）。
3. 可选加固（未做，超出归档范围）：`WARN_REVIEWED` 只按 路径 + W 种类 匹配，无 `FAIL_REVIEWED` 那样的形态锁——
   已归档文件未来出现**另一含义**的 MC 字面仍会自动 W1-OK。可考虑给条目加第 5 元"期望 MC 字面子串"参与匹配，偏离即回归待复核。
4. 归档标签提示：`scripts/code_review.sh:860`（门 5 V2 段）存在一条**非本代理所写**的既有注释 "R3-15 加固：os.listdir → os.walk…"，
   与本轮归档标签 R3-15 同名（疑为早前轮次同编号残留）。本代理未改动该行；主代理按标签归档时请注意区分。
