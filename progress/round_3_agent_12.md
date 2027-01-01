# Round 3 Agent 12 (SA-3.12 / R3-12) — Transpiler 边缘矩阵 + ExitGuard halt 复核归档

- STATUS: DONE
- 范围: JavaVersionTranspiler 真实语料矩阵复核；降级产物帧完整性抽验；ExitGuardTransformer halt 快扫门复核归档。
- 结论: **零 VerifyError、零语义违例、halt 拦截实证 PASS；未发现真 bug，名下源文件零改动**（编译面已复验 EXIT 0）。

## 1. 真实语料矩阵（data/component_pool 6 jar，全部类，目标=V52，离线跑批器 /tmp/r3a12）

跑批器: /tmp/r3a12/BatchRunner.java（纯 /tmp，未进仓库）——逐类调公共 API
`nexus.load.JavaVersionTranspiler.transpile(cls, bytes, 52)`（= transpileIfNeeded 管线的显式目标形态；
transpileIfNeeded(name,bytes) 默认 jvmMax(V65) 路径另验直通同引用 PASS），
公共计数器增量分类 + 返回字节语义断言（直通/拒绝=同引用零拷贝；降级=新数组+版本头命中+minor=0），
REJECTED 原因分布由 NexusLogger stdout 捕获解析。每 jar 独立 JVM。

| jar | incoming 分布 | 直通 | 降级 | 拒绝 | 拒绝原因 |
|---|---|---|---|---|---|
| Clumps-6.0.0.28 (MC1.16.5 老档) | V52×6 | **6** | 0 | 0 | — |
| LuckPerms-Bukkit-5.5.95 | V52×240,V53×1,V55×4 | **240** | 5 (4×V55→52, 1×V53→52) | 0 | — |
| CoreProtect-CE-25.0 | V49×38,V51×82,V52×6172,V53×1,V55×659 | **6292** | 660 (659×V55→52, 1×V53→52) | 0 | — |
| GriefPrevention | V60×119 | 0 | 115 | **4** | record×4 |
| Botania-1.20.1-457-FORGE | V61×1372 | 0 | 1345 | **27** | record×26, sealed×1 |
| create-1.21.1-6.0.10 | V65×2692 | 0 | 2524 | **168** | record×163, sealed×5 |
| **合计** | 11386 类 | **6538** | **4649** | **199** | record×193, sealed×6, condy×0, preview×0, 损坏×0 |

- 语义违例 = **0**（全部 6 jar：直通/拒绝均同引用原字节、降级版本头==52、无 FALLBACK_ORIGINAL）。
- 预期吻合：老 jar（≤V52）全直通；新 jar 按特性降级/拒绝（record/sealed 见拒因分布；
  真实语料无 condy/preview 类 —— condy 拒绝路径由 R1-12 合成类覆盖）。
- 产物：/tmp/r3a12/results/*.tsv（逐类明细）、*.log（每类 [TRANSPILER] 证据行 + 拒绝原因 + nest 警告）。

### 边缘观察（非缺陷，归档备查）
1. **module-info 边缘**：LuckPerms `META-INF/versions/9/module-info.class`(V53) 与 CoreProtect
   MR-jar 类(V53) 被降级 V52。实载 module-info 会 ClassFormatError(unknown tag 19)——但接线路径
   （NexusClassLoader defineClass）永不定义 module-info，属无害边缘；建议后续加固时跳过 module-info 条目。
2. **nestmate 语义降级实证**：降级警告 1926 次（CoreProtect 309/GriefPrevention 41/Botania 597/create 979）；
   真实运行期印证 1 例（CoreProtect `SuspendResumeLock$1` V55→52 跨巢私有访问 IllegalAccessError）
   —— 与 javadoc「警告不拒绝」语义完全一致，非帧问题。
3. ArraysShim(V53 MR 条目) 降级后真实 JVM 验证通过（其 MISSING-DEP 为 jar 内重定位类名不匹配，与转译无关）。

## 2. 帧完整性抽验（红线 3 负面断言预演）——VerifyError = 0

- 全量扫（LoadProbe，URLClassLoader(parent=platform) + Class.forName(init=true) 真实链接+验证+初始化；
  候选=引用闭包仅 JDK 的降级产物 437 个）：**333 个真实加载验证 PASS，VerifyError=0**
  （missingDep=101 为缺 mod 依赖的正常链接期失败，非帧问题；behavioral=3 非帧运行期差异）。
- 抽验头名（4 个跨档降级产物，`-Xlog:class+load=info` 真实加载 + 反射调用，证据
  /tmp/r3a12/results/finalverify_classload.log）：
  | 类 | 档位 | 结果 |
  |---|---|---|
  | net.coreprotect.hikari.metrics.MetricsTracker | V55→V52 | 加载+验证+初始化+newInstance OK |
  | com.griefprevention.visualization.VisualizationProvider | V60→V52 | 加载+验证+初始化 OK |
  | vazkii.botania.common.lib.BotaniaTags | V61→V52 | 加载+验证+初始化+newInstance OK |
  | com.simibubi.create.foundation.utility.RecipeGenericsUtil | V65→V52 | 加载+验证+初始化+newInstance OK |
  - **FinalVerify 汇总: ok=4, verifyError=0 —— 原帧传递正确（若帧被 COMPUTE_FRAMES 重算退化，此处应 VerifyError）**。

## 3. ExitGuard halt 修复复核（R1-9 在位 + 独立实证）

- 源码面：`hasExitCall`（L38-43）已含 `halt` 名 + System/Runtime owner 双条件（R1-9 修复在位），
  与下游 `isExitCall`（exit/halt × System/Runtime × (I)V）对齐。
- 实证面（/tmp/r3a12 驱动 nexus.load.HaltGuardProbe，javac 真实编译的 halt-only 类——字节串
  无 "exit"、仅 "halt"+java/lang/Runtime；证据 /tmp/r3a12/results/haltguard.log）：
  - 旧门模拟（仅 exit 名）：对 halt-only 返回 false ⇒ 修复前将**未重写直通**（= R1-9 所修漏洞）；
  - 现门 `hasExitCall(halt-only)=true`；transform 注入 NexusProbeExitException（字节确实改变）；
  - 重写字节真实加载 + 反射调用 `haltNow()` ⇒ 捕获
    `NexusProbeExitException("isolated mod attempted JVM exit(0) from probe.HaltOnly — blocked by Nexus ExitGuard (host survives)")`，宿主 JVM 存活；
  - 对照：无 exit/halt 干净类快路径同引用直通（#29 语义保持）。
- 副证（意外实证）：复核驱动 v1 误从源目录加载**未重写**的 halt-only 类 ⇒ Runtime.halt(0) 静默杀死
  探测 JVM（exit 0、输出截断）——halt 绕过=宿主死亡的真实演示。
- 结论：**修复在位且有效，无新 bug，不改文件**。已知设计面（非缺陷）：快扫为子串门，
  "halt" 字面 + Runtime 引用但无真实调用的类会误入重写管线（LoaderAwareClassWriter 保证语义无损，仅性能开销，#29 既有权衡）。

## 4. 编译验证
- 未发现 bug ⇒ 未改仓库源码（名下两文件零改动）。编译面复验（/tmp 批栈，`javac -encoding UTF-8 -cp "lib/*"`）：
  JavaVersionTranspiler（+ClassFileVersion+NexusLogger）EXIT 0；ExitGuardTransformer（+LoaderAwareClassWriter+NexusProbeExitException）EXIT 0（仅 mixin 注解处理器既有 note，与 build.sh -proc:none 一致）。

## REQUESTS
1. 无接线需求（本轮纯复核，名下文件零改动）。
2. （可选加固，非缺陷）transpile 管线可考虑跳过 `module-info` 条目（矩阵边缘观察-1；当前路径无害）。
3. （可选）矩阵 TSV/日志留 /tmp/r3a12（不进仓库）；若需长期归档请主代理裁决位置。

## 工作日志
- 勘察: NexusClassLoader L278 已接 nexus.load.JavaVersionTranspiler.transpileIfNeeded；读 R1-12/R1-9 进度对齐语义。
- 跑批: 6 jar × 全部 11386 类 → 矩阵 + 语义断言零违例。
- 抽验: LoadProbe 全量（333 加载验证）+ FinalVerify 4 类 -Xlog:class+load 反射调用 → VerifyError=0。
- ExitGuard: 源码复核 + halt-only 真实类拦截实证 PASS（含 v1 意外 halt 死亡副证）。
