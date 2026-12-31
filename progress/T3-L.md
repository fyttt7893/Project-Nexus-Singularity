# T3-L 进度：DropIn 沙箱强化（DropIn Sandbox Hardening）

- **任务**：drop-in（文件替换类，Risugami's ModLoader 时代形态）沙箱加载逻辑审计+强化
- **独占**：`src/nexus/load/`（DropInSandbox.java 新建 + NexusClassLoader/ClientHarness 的 drop-in 检查点最小化改动）
- **开工**：2026-12-31 14:36 UTC｜git 基线 @91df4a3（main，干净）

## 任务清单
- [x] 通读 drop-in 相关加载逻辑，产出架构摘要（见下）
- [x] 风险点 a：defineClass 全调用点覆盖 dropInSandbox 检查（V4-07 回归防护）→ 发现 P4 缺口并修复
- [x] 风险点 b：dropin 类引用宿主 MC 类的解析顺序（宿主优先/桩兜底）→ 顺序正确，无回归
- [x] 风险点 c：隔离 dropin 之间类名冲突（MITE∩BTW=131 个同名默认包 obf 类实证）→ 跨舱各自 namespace，舱内 URL 序先到先得 + 新增记账
- [x] 强化实现：3 个修复点逐一落地（见"修复清单"）+ 13/13 冒烟实测
- [x] 16 个 dropin 清单哈希核对（见"哈希核对"）
- [x] javac 编译验证（见"编译状态"）

---

## 一、架构摘要（截至开工时 = @91df4a3）

**重要事实：`src/nexus/load/DropInSandbox.java` 在开工时不存在**——drop-in 沙箱逻辑
以 `NexusClassLoader.dropInSandbox` 布尔字段（v4 F6）形式内嵌于
`src/nexus/load/NexusClassLoader.java`。判定入口在 `src/nexus/scan/DropInDetector.java`
（无元数据 + jar 实体含 `net/minecraft/**` 类文件 → `ModArtifact.markDropIn()`）。

### 类定义路径（defineClass 全调用点，审计基准）
| # | 位置 | 路径语义 | dropInSandbox 检查（before） |
|---|------|----------|------------------------------|
| P1 | loadClass L189→defineThroughPipeline→L297 | 第一定义路径（子优先：!isParentFirst && 舱内字节）| ✅ L179/185 `sandboxRedirect → resource=null` |
| P2 | loadClass L234→defineThroughPipeline→L297 | 第二定义路径（父链 CNFE 后舱内字节；v6 架构，无 super.loadClass）| ✅ L229-230 V4-07 守卫 `!(dropInSandbox && net.minecraft.*)` |
| P3 | findClass L404 super.findClass | URLClassLoader 回退定义 | ✅ L399-403 显式 CNFE 封死 |
| P4 | defineGenerated L415 + loadClass L174（generatedClasses 注册表直取）| 引擎生成类（NxAdapters / 旧版 Material 面）| ❌ **无任何 dropInSandbox 检查（本次发现的缺口）** |
| — | FinalSuperclassBreaker L310 / CastShim L338 重定义 | P1/P2 失败后的字节改写重试 | ✅ 随宿主路径（P1/P2）受检 |
| — | HostWeaver（nexus/weaver，非舱）| 反射 defineClass 注入**宿主**加载器 `nexus.hooks.NexusHooks` | N/A（非舱内定义，非 net.minecraft.*，非 drop-in 面）|

### 双亲委派顺序（NexusClassLoader.loadClass，v6 序）
```
1. findLoadedClass（缓存）
2. generatedClasses 命中 → P4 定义
3. !isParentFirst(name) 时【子优先舱内】：
   3a. dropInSandbox && net.minecraft.* → SANDBOX-REDIRECT（resource=null，跳过舱内字节）
   3b. 舱内字节非空 → P1 defineThroughPipeline（JavaVersionTranspiler→ExitGuard→Mixin→Translation）
   3c. 舱内 miss 且会话激活 → 宿主回退 #1（Class.forName@hostLoader，须 hostLoader 亲定义）
4. 父链（内核：NexusClassLoader.class.getClassLoader()）loadClass ← 桩/API 下沉面所在
5. !isSelfDefined && !V4-07守卫 → P2 舱内字节经管线定义
6. 宿主回退 #2（热修复 #23：parent-first 名但内核链缺失，如 guava）
7. 全 miss → CNFE（带舱名诊断）
```
- `isParentFirst`：java./javax./jdk./sun./org.spongepowered.asm./org.bukkit./nexus.api.NexusLogger/nexus.translate./nexus.hooks./nexus.runtime./net.minecraftforge./net.neoforged./org.quiltmc./gson/slf4j/log4j/mojang logging/guava/brigadier
- `isSelfDefined`（强制舱内）：`nexus.translate.generated.`、`net.minecraft.world.level.material.Material`（引擎旧版 API 面）

### 隔离边界与退出条件
- **边界**：每个 ModArtifact 一个独立 `NexusClassLoader` 实例（NexusKernel.buildLoader L708
  按工件构造；runProbes 逐 quarantined 工件调用）→ 舱间零共享（详见风险点 c）
- **沙箱不变量（v4 F6 + V4-07）**：dropInSandbox 舱内 `net.minecraft.*`（宿主原版槽位）
  永不 define；加载请求重定向宿主/父链；每次重定向落 SANDBOX-REDIRECT 日志（每类一次）
- **退出条件**：unload() → closed=true → EventBus 反注册 → URLClassLoader.close() 释放 jar 句柄

---

## 二、风险审计结论（三项）

### a. 类定义路径全量覆盖（V4-07 回归防护）——发现 1 个缺口
- P1/P2/P3 三处守卫健在（与 T2-E 交付一致），谓词 `dropInSandbox && startsWith("net.minecraft.")`
  **在 3 处重复硬编码**——新增定义路径或改动谓词时存在单点遗漏风险（回归面）
- **P4（defineGenerated/generatedClasses）无守卫**，且是**活体缺口**：
  `NexusKernel.buildLoader` L711-719 对一切带翻译会话的舱（dropin 判定 eco=UNKNOWN →
  走 else 分支 → `engine.newLegacySession`）预定义
  `net/minecraft/world/level/material/Material`（引擎旧版 API 面）→ **每个 dropin 舱都
  在舱内 define 了一个 net.minecraft.* 类**。实证：results/dual_end/work/1.18.2/
  nexus-loader.log L86/L112 "TranslationSession LEGACY_MOJMAP attached to
  BTWMod4-B0000003-dropin.jar / MITE-1.6.4-R196-dropin.jar (legacy API surface +
  adapters pre-defined)"。语义危害：若 dropin 附加类（经翻译重写后）引用该名，会命中舱内
  垫片而非宿主真类（1.17+ 宿主有真 Material）→ 跨界类型分裂；违反"vanilla 槽位永不舱内
  define"不变量（V4-07 精神）。今日 dropin 舱无入口点（RECOGNIZED_ISOLATED 即时不加载）
  故未爆雷，但守卫缺失=下一次回归的引信。
- 附：`super.loadClass` 从不被调用（v6 架构修复注释 L205-210）✅；变换器
  （ExitGuard/MixinConflictGuard/CastShim/FinalSuperclassBreaker）只产字节不 define ✅

### b. dropin 引用宿主 MC 类的解析顺序——顺序正确（宿主优先，桩兜底）
dropin 舱内附加类引用 `net.minecraft.server.MinecraftServer` 等时的实际序：
1. P1 被沙箱重定向跳过（舱内替换字节不读）→ 2. **宿主回退 #1**（会话激活时
   Class.forName@宿主加载器；须宿主亲定义）→ 3. 父链内核（API 下沉面 + 桩）→
   4. P2 被 V4-07 守卫封死 → 5. 宿主回退 #2 → 6. CNFE（真实缺失如实暴露）
即 **宿主真类优先，宿主没有（如 obf 名/新名宿主不存在）才落桩**，桩由父链定义被各舱
共享（与 org.bukkit parent-first 同语义），不破坏舱隔离（舱内从不 define net.minecraft.*）。
已知边界（如实记录，不在本任务修复面）：
- dropin 无会话（映射缺失/TranslationEngine 未引导）时 hostFallback()==null →
  net.minecraft.* 只有桩兜底无宿主解析——现状设计（映射缺失=降级模式）
- 沙箱谓词只覆盖 `net.minecraft.*`；`com.mojang.*`（authlib/brigadier 替换面）不在
  DropInDetector 判据也不在谓词内 → 纯 com.mojang 替换 jar 不会被判为 dropin（跨独占目录，移交主代理决策）

### c. 隔离 dropin 之间类名冲突——各自隔离 namespace（非先到先得），舱内 URL 序先到先得
- **实证语料**：`MITE-1.6.4-R196-dropin.jar`（1186 类）∩ `BTWMod4-B0000003-dropin.jar`
  （904 类）= **131 个同名默认包 obf 类**（aab/aan/abf/abi/abn/...，python zipfile 实测）
- **跨舱**：每工件独立 NexusClassLoader 实例 → 131 个同名类各自在各自舱内 define，
  互不可见、无 Class 对象混淆 → **各自隔离 namespace**，先到先得不成立（不存在共享定义点）
- **舱内**（jarjar extras 同舱多 jar）：URLClassLoader 资源查找按 URL 数组序
  （主 jar 在前，extras 在后）**确定性先到先得**——此前无任何留痕。本次强化补
  SANDBOX-SHADOW 记账（见修复 3）
- obf 短名（a/aa/aab）不命中 `net.minecraft.` 前缀 → 按附加类舱内隔离 define，
  正确（现代宿主布局无这些名字，零遮蔽；manifest "obf 短名零污染"语义成立）

---

## 三、修复清单（before/after）

### 修复 1：新建 `src/nexus/load/DropInSandbox.java`（策略中枢，去重 3 处硬编码谓词）
- **before**：`dropInSandbox && name.startsWith("net.minecraft.")` 在 P1(L179)/P2(L229-230)/
  P3(L399) 三处独立硬编码；SANDBOX-REDIRECT 日志逻辑内联在 P1
- **after**：谓词统一为 `DropInSandbox.isVanillaSlot(dropInSandbox, name)`；重定向日志统一为
  `DropInSandbox.logRedirect(dedupLog, name, detail)`（P1 消息文本逐字保留：
  "SANDBOX-REDIRECT: <name> (drop-in replacement class NOT defined in bay; host original
  preserved)"，冒烟 T5a 断言通过）；新增 `noteIntraBayShadowing(...)`（修复 3a 用）。
  架构摘要同步固化在类 javadoc（含四定义路径/委派序/隔离边界/退出条件/已知边界）。
- 新增公开工具面：`isVanillaSlot` / `logRedirect` / `noteIntraBayShadowing`，全部真实行为
  （谓词判定 + 去重日志 + URL 枚举记账），零空壳

### 修复 2：defineGenerated（P4 第 4 定义路径）补 dropInSandbox 守卫（V4-07 精神闭环）
- **before**：`defineGenerated(internalName, bytes)` 无条件注册 generatedClasses 并 defineClass；
  dropin 舱+LEGACY_MOJMAP 会话 → `net.minecraft.world.level.material.Material` 垫片被定义进
  dropin 舱（dual_end 日志实证，见风险点 a）
- **after**：isVanillaSlot 命中 → 不注册不定义，落 `SANDBOX-REDIRECT: <name> (engine shim
  defineGenerated refused; ...)` 一次性日志；loadClass 内 generatedClasses 直取点（L172）同步
  加同谓词前置（防御纵深：即使注册表被污染也定义不出去）。EngineSelfTest/NexusKernel 非
  dropin 舱不受影响（谓词含 dropInSandbox 短路）；dropin 舱无入口点不加载任何类，跳过
  垫片定义零行为回归（1.17+ 宿主有真 Material，重定向语义更正确）

### 修复 3：舱内同名遮蔽记账（SANDBOX-SHADOW）+ ClientHarness 沙箱对齐
- 3a **before**：舱内 jarjar extras 同名类先到先得但零留痕；**after**：dropin 舱 P1/P2 经
  管线定义成功后，用 `findResources(resource)` 枚举舱内 URL 提供方（仅舱自身 URL，不含父链），
  >1 时落 `SANDBOX-SHADOW: <类> @ <舱名> provided by N bay URLs, first-wins by URL order: …`。
  冒烟 T6b/T5c 实测：主 jar 副本胜出（id=main-jar-wins），日志同时列出胜出与被遮蔽 URL
- 3b **before**：`ClientHarness`（双端测试客户端入口，独占目录内）用 3 参构造器
  `new NexusClassLoader(name, modJar, null, extras)` → dropInSandbox 恒 false。**MITE/BTW/
  fixture-dropin 实际流经该入口**（results/dual_end/work/1.18.2/client/06、07 报告实证），
  且 modJar URL 先于 client.jar → dropin 的 `net/minecraft/server/MinecraftServer`、
  `net/minecraft/client/main/Main` 替换类一旦被引用将以子优先**替换**舱内 client.jar 真类
  （服务端被沙箱、客户端被应用——语义分裂）。**after**：扫描后 `DropInDetector.isDropIn`
  判定 → `sandboxPolicyReport`（服务端同款 DROPIN-DETECTED 留痕）→ 4 参构造传
  dropInSandbox → 报告新增 `dropInSandbox` 字段（证据）。今日无入口点 → 判决与双端
  summary 零变化，仅日志/报告增量（安全强化）

### 哈希核对（任务 4 结论：行为真实）
16 个配额清单（data/round_v4_01..16.json，dropin 槽位 idx 6/7/67）逐一实测：
- **MITE-1.6.4-R196-dropin.jar**：磁盘 sha1 `cbcf720b…` == 16/16 清单一致 ✅
- **BTWMod4-B0000003-dropin.jar**：磁盘 sha1 `d740a844…` == 16/16 清单一致 ✅
  （以上为 9e044d6 "jar 时间戳哈希漂移校正"后的现状，ensure_heavy 缓存命中路径
  `sha1_file(cached)` 实算真哈希，清单记账真实）
- **fixture-dropin.jar**（repo-fixture 槽）：清单两代值（v4_01-05 `fbc6b3d3…`，
  v4_06-16 `e26151ba…`）均为**放置时实算哈希**（fetch_round_v4.py L334
  `real_sha1=sha1_file(dest)`），当前 dist 重建件 `2489701b…`——jar cf 无确定性时间戳，
  每次重建必漂移；清单值是各轮放置时刻的真实快照（记账真实），但无重校验机制，
  与"当前 dist 件"比必然滞后 1-2 代。**结论：哈希核对行为真实（放置时实算+API sha1
  双向校验仅 Modrinth 组件有强制校验），fixture 侧为纯记账**；如需防漂移应改 build.sh
  生成确定性 jar（scripts/ 不在独占目录，移交主代理决策）

---

## 四、编译状态
- **字面任务命令**：`javac -cp src -sourcepath src -d /tmp/t3l-literal
  src/nexus/load/DropInSandbox.java` → **EXIT 0**（DropInSandbox 仅依赖 JDK + NexusLogger
  经 sourcepath 源码解析，无第三方 jar；产物 nexus/load/DropInSandbox.class +
  nexus/core/NexusLogger.class；T2-E 时代的"缺 CP 编不过"针对 ASM/Mixin 依赖文件，本文件无此依赖）
- **正式全量验证**（含关联改动文件，build.sh 同款 CP 26 lib jar）：
  `javac -encoding UTF-8 -nowarn -proc:none -cp <lib 全量> -sourcepath src -d /tmp/t3l
  src/nexus/load/DropInSandbox.java src/nexus/load/NexusClassLoader.java
  src/nexus/load/ClientHarness.java` → **EXIT 0**（仅 deprecation/unchecked 提示，与基线一致）
- **行为冒烟（纯 JVM，无真实游戏）**：/home/z/t3l/T3LMain.java（自建 fixture：
  /tmp/t3l-main.jar 含附加类+同名类、/tmp/t3l-extra.jar 含同名异体类、真命 Material 字节）
  → **13 PASS / 0 FAIL**：
  - T1 附加类经完整管线定义在 dropin 舱（id=additive-ok）
  - T2 net.minecraft.* 三定义路径（P1/P2/P3）全封死，CNFE=重定向生效证据
  - T3 defineGenerated P4 新守卫拒收垫片 + SANDBOX-REDIRECT 留痕（engine shim refused）
  - T4 非 dropin 舱 defineGenerated 正常（Material 垫片定义成功，无过度拦截）
  - T5a SANDBOX-REDIRECT 文本与 v4 F6 原文逐字兼容（下游 grep 不破）
  - T5b/T5c P4 拒收留痕 + SANDBOX-SHADOW 记账（2 提供方 + 胜出/被遮蔽 URL 双列）
  - T6a/T6b 舱内 URL 序先到先得可观测（主 jar id=main-jar-wins 胜出）
  - T7 谓词边界：非沙箱=false、obf 短名 aab=false（附加类舱内隔离）、null=false
- **V4-07/V9-05 语义回归**：冒烟 T2 即 V9-05 断言同构（additive 定义在舱 +
  net.minecraft.* 未泄漏），通过

## 发现的问题（移交主代理）
1. `com.mojang.*` 替换面不在 DropInDetector 判据/沙箱谓词内（纯 com.mojang 替换 jar
   不会被沙箱化）——src/nexus/scan/ 非本任务独占，未动
2. fixture jar 确定性时间戳缺失 → 清单哈希代际漂移（scripts/build.sh L159 jar cf 无
   --date）——scripts/ 非独占，未动
3. dropin 舱无入口点（RECOGNIZED_ISOLATED 即时返回）→ SANDBOX-REDIRECT 在双端真测中
   从未触发（grep results/dual_end/work/*/nexus-loader.log 为 0），守卫为纯防御纵深；
   若未来对 dropin 附加类做功能级探测，本任务的 P4 守卫即为前置条件

## 阻塞点
- 无（JDK /home/z/my-project/tools/jdk21 可用，两轮编译均 EXIT 0）
- 注：并行子代理同树工作（GuiNexusConfig/ModScanner 等改动非本任务），全量 build 禁令下
  未验证整体 build，仅单文件 javac 验证（任务规定允许）

## 时间线
- 14:36 开工；通读 NexusClassLoader/DropInDetector/NexusKernel/ClientHarness + 16 清单哈希实测
- 14:37-14:39 三处修复实现（DropInSandbox 新建 / NexusClassLoader 4 检查点收拢+P4 新守卫+
  遮蔽记账 / ClientHarness 沙箱对齐）
- 14:40-14:41 编译验证（字面命令 EXIT 0 + 全量 CP EXIT 0）+ 行为冒烟 13/13 PASS
- 14:42 收工（未 commit——禁令遵守；工作树仅含本任务 3 文件 + progress 改动）

## 改动文件清单（本任务全部）
- `src/nexus/load/DropInSandbox.java`（新建，~130 行：谓词/日志/记账 + 架构摘要 javadoc）
- `src/nexus/load/NexusClassLoader.java`（最小化 5 处 drop-in 检查点：generated 直取前置守卫 /
  P1 谓词+日志收拢 / P2 V4-07 谓词收拢 / findClass 谓词收拢 / defineGenerated P4 新守卫 /
  遮蔽记账钩入）
- `src/nexus/load/ClientHarness.java`（dropin 检测 + 4 参构造 + DROPIN-DETECTED 留痕 +
  报告 dropInSandbox 字段）
- `progress/T3-L.md`（本文件）
- 工作树中其余改动（GuiNexusConfig/ModScanner/T3-D/E/F/M/N 等）属其他并行子代理，
  本任务未触碰
