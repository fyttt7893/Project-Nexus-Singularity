# Round 3 · SA-3.1 — BOTH_FAIL 36 槽位失败分类学报告

> 生成时间：2027-01-02（Round 3 / SA-3.1）
> 输入：`results/dual_end/dual_{1.16.5,1.18.2,1.20.4,1.21.1,24w06a}.json`（5 个）+ `summary.json` + `run_all.log` + `family_counts.json`（旁证）
> 性质：**纯分析**，未修改 `src/`，未执行 git 操作，未启动游戏。

---

## 0. 结论摘要（TL;DR）

| # | 根因大类 | 槽位数 | 占比 | 涉及 mod（宿主数） | 当前状态（交叉核对 §5） |
|---|---------|-------|------|-------------------|------------------------|
| C1 | 依赖缺失（前置 mod 未进隔离舱） | **16** | 44.4% | PortalGun-1.10.2 / PortalGun-1.12.2 / Morph-1.12.2（ichunutil）、waystones（Balm） | 已修（ichunutil 桩 + R6-11 依赖装配），**待双端复测**；但 `stage_deps.json` 路径已陈旧 → 复测会假阴性 |
| C2 | Forge 桩 API 缺员 / 签名不符 | **12** | 33.3% | TConstruct-1.16.5、Morph-1.16.5、jei-1.20.1 | 桩已补员（`ForgeConfigSpec:190`/`ForgeRegistries:24`/`NetworkRegistry:8,26`），**待双端复测** |
| C3 | 桩类型形态不符（Lazy class↔interface，CP tag 失配） | **2** | 5.6% | create @1.16.5 / @1.18.2 | 已根修（R9-4 `Lazy` 改 interface），**待双端复测** |
| C4 | 跨版本 SRG 名漂移（mod 目标版 ≠ 宿主版） | **6** | 16.7% | create @1.20.4/@24w06a（NSFE）、Mekanism @4 宿主（NSME×2 + VerifyError×2） | **仍开放**：`.nexus-meta` sidecar 仅 balm 有 → SRG 重映射门永不开启 |
| C5 | 客户端隔离舱 JarJar 未装配（同槽位客户端侧第二根因） | (4)* | — | create ×4 宿主（仅客户端侧） | 已修（R7-9 `ClientHarness` jarjar），**待双端复测** |
| C6 | 负门命中 / 探测超时 / 宿主崩溃 | **0** | 0% | 无 | 无（`negativeGateHosts=[]`，4 宿主 `crashed=false`） |
| — | **合计（去重槽位）** | **36** | 100% | 9 mod × 4 宿主 | — |

\* C5 与 C3/C4 共享 create 的 4 个槽位，**不重复计数**：create 的 4 槽 = 服务端侧 C3(2)+C4(2) + 客户端侧 C5(4)。

**Top-3 根因**：① 前置依赖未进舱（16 槽，44%）② Forge 桩 API 缺员（12 槽，33%）③ SRG 跨版漂移（6 槽，17%）。

---

## 1. 输入口径与数据边界（重要）

| 项 | 实测 | 影响 |
|---|---|---|
| `results/dual_end/work/` | **不存在**（`ls` 报 No such file or directory） | 任务书要求读取的 `work/<host>/server/nexus-report.json` 与 `client/client-harness-report.json` 缺失；本报告改用 `dual_*.json` 内嵌的 `server.artifacts[]` 与 `client.perMod[]`（即两端报告的逐槽投影，字段同构：`file/verdict/diagnostic`） |
| 运行根 | `run_all.log:3` → `root: /home/z/my-project/nexus-baseline`（**该目录现已不存在**） | 双端基线是"外仓快照"，与当前 `nexus-main` 源码树不同代，§5 交叉核对据此判定"陈旧基线" |
| 4 个 16 槽宿主 `generatedAt` | `2026-12-31T17:22:52Z` | 早于 R6-4/R6-11/R7-9/R7-10/R8-6/R9-4/V9.5 等修复（见 §5），**36 槽不能直接当作现状** |
| `1.21.1` | `slots=4`、`server.roundSummary=false`、4 槽全 `ABSENT_FROM_REPORT` → `CLIENT_ONLY` | 1.21.1 **无 BOTH_FAIL**；服务端报告缺失是独立观测面缺陷（§6） |
| `negativeGateHit` | 4 个 16 槽宿主的 `client.perMod[]` 与 `mods[]` **均无该字段**；仅 1.21.1 有（空数组） | 当前 judge 对每槽无条件写该字段 → 缺失即"V9.6 前生成"，是基线陈旧第二铁证；负门取证退化为宿主级聚合，但 `summary.json: negativeGateHosts=[]` + 4 宿主 `crashed=false` → 仍可判定 **BOTH_FAIL 与负门无关** |
| 客户端语义 | 36 槽客户端全为 `ISOLATED_PROBED` + `exitCode=1` + `crashed=false` + `envClient=true` | "双失败"= 服务端装载失败 + 客户端隔离舱探测失败，**非进程崩溃**，不触发 HARNESS-WIPEOUT |

`family_counts.json`（2026-12-31 16:43，另一轮 5×16 快照）按 JVM 异常族粗分：`FAILED_DIAGNOSED=45` → `ITE 22 / NSME 15 / NSFE 5 / VERIFY_ERROR 3`，与本报告 C1–C4 的异常族分布一致（`NSME` 主要来自 ichunutil/Mekanism，`ITE` 包装 NSFE/NSME/NCDFE），可作旁证。

---

## 2. 36 槽位全景矩阵（9 mod × 4 宿主）

声明 MC 版本取自 `mods[].mc`（配额口径），生态全部 `forge`。`S/C` = 服务端/客户端判定。

| 槽 | mod 文件 | 声明 MC | 宿主 | S | C | exit | 主根因（服务端） | 客户端根因 |
|----|----------|--------|------|---|---|------|------------------|-----------|
| 5 | create-1.20.1-6.0.8.jar | 1.20.1 | 1.16.5 | FAILED_DIAGNOSED | ISOLATED_PROBED | 1 | **C3** Lazy ICCE | **C5** JarJar CNFE |
| 5 | create-1.20.1-6.0.8.jar | 1.20.1 | 1.18.2 | FAILED_DIAGNOSED | ISOLATED_PROBED | 1 | **C3** Lazy ICCE | **C5** JarJar CNFE |
| 5 | create-1.20.1-6.0.8.jar | 1.20.1 | 1.20.4 | FAILED_DIAGNOSED | ISOLATED_PROBED | 1 | **C4** SRG 字段 NSFE | **C5** JarJar CNFE |
| 5 | create-1.20.1-6.0.8.jar | 1.20.1 | 24w06a | FAILED_DIAGNOSED | ISOLATED_PROBED | 1 | **C4** SRG 字段 NSFE | **C5** JarJar CNFE |
| 8 | PortalGun-1.10.2-6.0.1-fix-1.jar | 1.10.2 | ×4 宿主 | FAILED_DIAGNOSED | ISOLATED_PROBED | 1 | **C1** ichunutil NSME | 同因 |
| 9 | PortalGun-1.12.2-7.1.0.jar | 1.12.2 | ×4 宿主 | FAILED_DIAGNOSED | ISOLATED_PROBED | 1 | **C1** ichunutil NSME | 同因 |
| 10 | Morph-1.12.2-7.2.1.jar | 1.12.2 | ×4 宿主 | FAILED_DIAGNOSED | ISOLATED_PROBED | 1 | **C1** ichunutil NSME | 同因 |
| 11 | Morph-1.16.5-10.2.1.jar | 1.16.5 | ×4 宿主 | FAILED_DIAGNOSED | ISOLATED_PROBED | 1 | **C2** `ForgeRegistries.SOUND_EVENTS` NSFE | 同因 |
| 13 | TConstruct-1.16.5-3.3.4.335.jar | 1.16.5 | ×4 宿主 | FAILED_DIAGNOSED | ISOLATED_PROBED | 1 | **C2** `ForgeConfigSpec$Builder.configure` NSME | 同因 |
| 14 | Mekanism-1.20.1-10.4.16.80.jar | 1.20.1 | 1.16.5 / 1.18.2 | FAILED_DIAGNOSED | ISOLATED_PROBED | 1 | **C4** SRG 方法 NSME `m_137492_` | VerifyError（同族） |
| 14 | Mekanism-1.20.1-10.4.16.80.jar | 1.20.1 | 1.20.4 / 24w06a | FAILED_DIAGNOSED | ISOLATED_PROBED | 1 | **C4** SRG 类名 VerifyError | 同因 |
| 15 | waystones-forge-1.20.1-14.1.21.jar | 1.20.1 | ×4 宿主 | FAILED_DIAGNOSED | ISOLATED_PROBED | 1 | **C1** Balm NCDFE | 同因 |
| 16 | jei-1.20.1-forge-15.75.0.244.jar | 1.20.1 | ×4 宿主 | FAILED_DIAGNOSED | ISOLATED_PROBED | 1 | **C2** `NetworkRegistry.newEventChannel` NSME | 同因 |

**跨宿主一致性**：对 4 宿主逐 mod 比对诊断文本，`PortalGun×2 / Morph×2 / TConstruct / waystones` 六个 mod 的服务端与客户端诊断**逐字节相同**（与宿主版本无关 → 纯"缺员/缺依赖"型）；仅 `create`、`Mekanism`、`jei` 随宿主改变异常形态（→ 版本相关型）。这是区分 C1/C2 与 C3/C4 的关键实证。

---

## 3. 分类详述

### C1 · 依赖缺失（前置 mod 未进隔离舱）— 16 槽（44.4%）

**涉及槽位**：PortalGun-1.10.2（槽 8）×4、PortalGun-1.12.2（槽 9）×4、Morph-1.12.2（槽 10）×4、waystones（槽 15）×4。

**证据行（逐字，4 宿主一致）**
```
load failed: java.lang.NoSuchMethodError: 'me.ichun.mods.ichunutil.common.core.Logger
  me.ichun.mods.ichunutil.common.core.Logger.createLogger(java.lang.String)'
  | nexus-probe-portalgun//me.ichun.mods.portalgun.common.PortalGun.<clinit>(PortalGun.java:39)

<- java.lang.NoClassDefFoundError: net/blay09/mods/balm/api/Balm
<- java.lang.ClassNotFoundException: net.blay09.mods.balm.api.Balm
   (nexus bay nexus-probe-waystones: not in own jars, kernel chain, or host loader)
   | nexus-kernel//nexus.load.NexusClassLoader.loadClass(NexusClassLoader.java:257)
```

**机理**：单槽探测按"一 mod 一舱"装配，舱内只有 mod 自身 jar + 内嵌 JarJar；ichunutil / Balm 属**独立前置 mod**（`mods.toml dependencies` 声明），未随舱装配 → 入口类 `<clinit>` 即 NSME/NCDFE，双端同因。`stage_deps.json` 证明 R6-11 已把 `waystones → balm` 解析出来（`balm-forge-1.20.1-7.3.44.jar`），但该文件 `generatedAt=2027-01-01T16:02` **晚于** 36 槽数据（2026-12-31），故本基线仍是"装配前"状态。

**建议修复文件**
- `src/nexus/core/NexusKernel.java`（依赖挂载 `ModArtifact.BY_MODID` 分支 ~L1105）
- `src/nexus/load/ClientHarness.java`（`extras` 装配 L108–L145，双端依赖可见性一致）
- `scripts/dual_end_test_runner.sh`（[0b] 依赖解析 L194–L205；**staging L593–L600 见 §5 缺陷 R4-1**）

**验证方法**：重跑 `bash scripts/dual_end_test_runner.sh --hosts 1.16.5,1.20.4 --slots 16`，断言 `DEP-STAGED: balm-forge-1.20.1-7.3.44.jar` 出现在宿主日志且 ≥1 个依赖 jar 实际落 `stage/mods/`；`PortalGun×2 / Morph-1.12.2 / waystones` 双端 `NEXUS_LOADED` → `DUAL_OK`。ichunutil 侧另需 `javap -cp dist/nexus-loader-universal.jar me.ichun.mods.ichunutil.common.core.Logger` 含 `createLogger(String)`。

---

### C2 · Forge 桩 API 缺员 / 签名不符 — 12 槽（33.3%）

**涉及槽位**：TConstruct-1.16.5（槽 13）×4、Morph-1.16.5（槽 11）×4、jei-1.20.1（槽 16）×4。

**证据行（逐字，4 宿主一致）**
```
<- java.lang.NoSuchMethodError: 'org.apache.commons.lang3.tuple.Pair
   net.minecraftforge.common.ForgeConfigSpec$Builder.configure(java.util.function.Function)'
   | nexus-probe-tconstruct//slimeknights.tconstruct.common.config.Config.<clinit>(Config.java:386)

<- java.lang.NoSuchFieldError: Class net.minecraftforge.registries.ForgeRegistries
   does not have member field 'net.minecraftforge.registries.IForgeRegistry SOUND_EVENTS'
   | nexus-probe-morph//me.ichun.mods.morph.common.Morph$Sounds.<clinit>(Morph.java:309)

<- java.lang.NoSuchMethodError: 'net.minecraftforge.network.event.EventNetworkChannel
   net.minecraftforge.network.NetworkRegistry.newEventChannel(vk, java.util.function.Supplier,
   java.util.function.Predicate, java.util.function.Predicate)'
   | nexus-probe-jei//mezz.jei.forge.network.NetworkHandler.createChannel(NetworkHandler.java:32)
```
> jei 客户端同一位置以 `net.minecraft.resources.ResourceLocation` 为首参（服务端为 obf `vk`）——同族不同命名空间，非两个根因。

**机理**：三类都是"桩类存在但成员面不全"：`configure` 返回 `Pair<T,ForgeConfigSpec>` 的泛型桥缺失、`SOUND_EVENTS` 静态字段缺失、`newEventChannel` 四参重载缺失。因与宿主版本无关（4 宿主逐字相同），归"桩缺员"而非"版本漂移"。

**建议修复文件**
- `src/net/minecraftforge/common/ForgeConfigSpec.java`（`configure` ~L190）
- `src/net/minecraftforge/registries/ForgeRegistries.java`（`SOUND_EVENTS` L24；注释标 V9.5）
- `src/net/minecraftforge/network/NetworkRegistry.java`（`newEventChannel` L8 / L26）
- 若要防回归：`src/nexus/translate/nsme/NsmeBridgeRegistry.java`（缺员桥登记）

**验证方法**：`javap -s -cp dist/nexus-loader-universal.jar 'net.minecraftforge.common.ForgeConfigSpec$Builder' net.minecraftforge.registries.ForgeRegistries net.minecraftforge.network.NetworkRegistry` 与上面三条签名逐字比对；再跑单端 `round_13`(1.16.5) 复核 TConstruct/Morph 是否推进到下一层（当前已推进到 VerifyError，见 §5）。

---

### C3 · 桩类型形态不符（Lazy class↔interface，CP tag 失配）— 2 槽（5.6%）

**涉及槽位**：create（槽 5）@1.16.5、@1.18.2。

**证据行**
```
load failed: java.lang.IncompatibleClassChangeError: Method
  'net.minecraftforge.common.util.Lazy net.minecraftforge.common.util.Lazy.of(java.util.function.Supplier)'
  must be Methodref constant
  | nexus-probe-create//com.tterrag.registrate.util.nullness.NonNullSupplier.lazy(NonNullSupplier.java:31)
```

**机理**：`invokestatic` + `InterfaceMethodref` 要求 owner 为接口（JVMS §5.4.3.4）；当桩 `Lazy` 是 class 时 JVM 抛 "must be Methodref constant"。当前源码已按 R9-4 改为 `public interface Lazy<T> extends Supplier<T>`（`src/net/minecraftforge/common/util/Lazy.java:30`），并注明语料 441 处引用 100% `InterfaceMethodref`。**本基线是 class 形态时代的产物。**

**建议修复文件**
- `src/net/minecraftforge/common/util/Lazy.java`（保持 interface；勿回退）
- `src/nexus/translate/nsme/NsmeBridgeForgeLazy.java`（`ofBridge` 静态反射优先，与接口形态同步）

**验证方法**：`javap -cp dist/nexus-loader-universal.jar net.minecraftforge.common.util.Lazy` 必须输出 `public interface`；单端 1.16.5 槽 create 的 ICCE 应消失并推进到下一层（1.21.1 已推进到 `IllegalAccessError ctb.i`，见 §5）。

---

### C4 · 跨版本 SRG 名漂移（mod 目标版 ≠ 宿主版）— 6 槽（16.7%）· **仍开放**

**涉及槽位**：create @1.20.4/@24w06a（2 槽，NSFE）；Mekanism @1.16.5/@1.18.2（2 槽，NSME）；Mekanism @1.20.4/@24w06a（2 槽，VerifyError）。

**证据行**
```
# create @1.20.4 / @24w06a —— SRG 字段 f_256750_ 在宿主类名漂移
load failed: java.lang.NoSuchFieldError: Class clf does not have member field 'ahf f_256750_'
load failed: java.lang.NoSuchFieldError: Class cou does not have member field 'ajg f_256750_'
  | nexus-probe-create//com.tterrag.registrate.AbstractRegistrate.<init>(AbstractRegistrate.java:181)

# Mekanism @1.16.5 / @1.18.2 —— SRG 方法 m_137492_（宿主无此成员）
<- java.lang.NoSuchMethodError: 'java.lang.String x.m_137492_(java.lang.String, vk)'
<- java.lang.NoSuchMethodError: 'java.lang.String ad.m_137492_(java.lang.String, yt)'
  | nexus-probe-mekanism//mekanism.common.MekanismLang.<init>(MekanismLang.java:845)

# Mekanism @1.20.4 / @24w06a —— lambda 返回类型 SRG 类名漂移
VerifyError: Bad return type; mekanism/common/Mekanism.lambda$commonSetup$4(Lcom/google/gson/JsonObject;)Lca;
  Type 'mekanism/common/item/predicate/FullCanteenItemPredicate' is not assignable to 'ca'   (24w06a: 'cc')
```

**机理（关键，且当前仍未闭环）**：Forge 1.20.1- 运行时为 SRG 命名空间，跨宿主必须走 `remapForgeSrgForHost` + `attachSrgChain`。但该链被 **sidecar 门禁**卡住：
```java
// src/nexus/core/NexusKernel.java ~L1190
String modVersion = readSidecarVersion(file);                       // L1296 读 <jar>.nexus-meta
boolean srgEra = modVersion != null && ModArtifact.compareMc(modVersion, "1.20.2") < 0;
if (modVersion != null && srgEra) { file = ...remapForgeSrgForHost(...); session.attachSrgChain(...); }
```
实测全仓 `*.nexus-meta` **只有 2 个**（`data/component_pool/balm-forge-1.20.1-7.3.44.jar.nexus-meta`、`balm-neoforge-1.21.1-21.0.68.jar.nexus-meta`）——**create / Mekanism / jei / waystones / TConstruct / Morph / PortalGun 全部无 sidecar** → `modVersion == null` → 重映射与 SRG 链双双跳过 → C4 必然复发。`scripts/fetch_round_v4.py:260` 与 `fetch_round_v8.py:369` 本应在抓取时写 sidecar，当前池是"未带 sidecar 的历史池"。

**建议修复文件**
- `src/nexus/core/NexusKernel.java`（`readSidecarVersion` L1296 增加**回退通道**：sidecar 缺失时用 `ModArtifact` 已解析的 `mods.toml` `mcVersion` 区间下界判定 `srgEra`，并在日志打 `SIDECAR_FALLBACK`）
- `src/nexus/translate/TinyRemapperIntegration.java`（`remapForgeSrgForHost` / `srgChainFor` 缓存键纳入宿主版本）
- `scripts/fetch_round_v4.py` / `scripts/fetch_round_v8.py`（sidecar 回填：为 `data/component_pool` 存量 jar 补写 `<jar>.nexus-meta`，`modVersion` 取配额 `mc`）
- `scripts/dual_end_test_runner.sh`（L610 起 `sidecar-assert` 仅断言 Mekanism，应扩到 9 个 BOTH_FAIL mod）

**验证方法**：① `find data/component_pool -name '*.nexus-meta' | wc -l` ≥ 11；② 单端 1.20.4 槽 create 不再出现 `NoSuchFieldError: ... f_256750_`；③ `nexus-loader.log` 出现 `SRG chain attached`（或 `SrgColdBridge`）行；④ Mekanism `lambda$commonSetup$4` VerifyError 消失。

---

### C5 · 客户端隔离舱 JarJar 未装配（create 客户端侧第二根因）— 4 槽（不重复计数）

**涉及槽位**：create ×4 宿主，**仅客户端侧**（服务端侧为 C3/C4）。

**证据行**
```
com.simibubi.create.Create -> classload failed: java.lang.NoClassDefFoundError:
  com/simibubi/create/foundation/data/CreateRegistrate
  <- java.lang.NoClassDefFoundError: com/tterrag/registrate/AbstractRegistrate
  <- java.lang.ClassNotFoundException: com.tterrag.registrate.AbstractRegistrate
     (nexus bay client-harness-create: not in own jars, kernel chain, or host loader)
```

**机理**：服务端 `NexusKernel.buildLoader` 有 `collectJarJar` 装配，客户端 harness 旧版没有 → `META-INF/jarjar/` 内嵌 Registrate 从未进舱。**双端同槽位不同因**，是"双失败"里唯一服务端/客户端根因分叉的家族（其余 8 mod 双端同因）。

**建议修复文件**
- `src/nexus/load/ClientHarness.java`（L134–L146 `JarJarExtractor.collectJarJar` → `extras`，R7-9 已落地）
- `src/nexus/load/JarJarExtractor.java`（提取缓存与 `-Dnexus.home` 落点）

**验证方法**：`client-harness-report.json` 中 create 的 `diagnostic` 不再含 `CreateRegistrate`/`AbstractRegistrate` CNFE；`stage/client/<n>/` 下存在 registrate jar 提取物。

---

### C6 · 负门命中 / 探测超时 / 宿主崩溃 — 0 槽

`summary.json: negativeGateHosts=[]`、`negativeGateTripped=false`（4 宿主）、`crashed=false`（36 槽全量）、`reachedDone=true`、`stoppedClean=true`、`baseVersionAsserts` 5/5 `ok`。**36 个 BOTH_FAIL 无一由负门/超时/崩溃导致**，全部是"装载期可诊断异常"。仅观测面有缺口：4 个 16 槽宿主的 `perMod[]`/`mods[]` 缺 `negativeGateHit` 字段（当前 `scripts/dual_end_judge.py:199-205` 已对每槽无条件写入 → 缺失即"V9.6 前生成"的旧文件），见 §6。

---

## 4. 分类计数（按 mod 聚合，便于派工）

| mod | 槽 | 声明 MC | 槽数 | 主根因 | 异常族（family_counts 口径） |
|-----|----|--------|------|--------|------------------------------|
| PortalGun-1.10.2-6.0.1-fix-1.jar | 8 | 1.10.2 | 4 | C1 ichunutil | NSME |
| PortalGun-1.12.2-7.1.0.jar | 9 | 1.12.2 | 4 | C1 ichunutil | NSME |
| Morph-1.12.2-7.2.1.jar | 10 | 1.12.2 | 4 | C1 ichunutil | NSME |
| waystones-forge-1.20.1-14.1.21.jar | 15 | 1.20.1 | 4 | C1 Balm | ITE(包 NCDFE) |
| TConstruct-1.16.5-3.3.4.335.jar | 13 | 1.16.5 | 4 | C2 configure | ITE(包 NSME) |
| Morph-1.16.5-10.2.1.jar | 11 | 1.16.5 | 4 | C2 SOUND_EVENTS | ITE(包 NSFE) |
| jei-1.20.1-forge-15.75.0.244.jar | 16 | 1.20.1 | 4 | C2 newEventChannel | ITE(包 NSME) |
| create-1.20.1-6.0.8.jar | 5 | 1.20.1 | 4 | C3(2)+C4(2) / 客户端 C5(4) | ICCE 2 + NSFE 2 |
| Mekanism-1.20.1-10.4.16.80.jar | 14 | 1.20.1 | 4 | C4 SRG | ITE 2 + VERIFY_ERROR 2 |
| **合计** | — | — | **36** | — | — |

---

## 5. 现状交叉核对（防"重复修已修项"）

36 槽数据（2026-12-31）早于当前源码树多轮修复。用 `results/round_13`(host 1.16.5) 与 `round_16`(host 1.21.1) 的 `nexus-report.json` 交叉核对，并逐个 grep 源码确认：

| 家族 | 当前源码是否已有修复（文件:行） | 最新单端实测 | 判定 |
|------|----------------------------------|-------------|------|
| C1 ichunutil | ✅ `src/me/ichun/mods/ichunutil/common/core/Logger.java:10` `createLogger(String)` | PortalGun×2 + Morph-1.12.2 → `NEXUS_LOADED`（round_13/16） | **已修，待双端复测** |
| C1 Balm | ✅ R6-11 `stage_deps.json` + `NexusKernel.BY_MODID`(L1105) + `ClientHarness.extras`(L108) | waystones 推进到 balm 内部 `NSME nf.o()`（round_13）→ 依赖已可见 | **装配已修；但 §5 缺陷 R4-1 会让复测假阴性** |
| C2 configure | ✅ `ForgeConfigSpec.java:190` | TConstruct → VerifyError `lambda$missingFluids$2` | **缺员已修；余留 lambda 返回桥（R8-6 已落 `CastShim.java:76`），待复测** |
| C2 SOUND_EVENTS | ✅ `ForgeRegistries.java:24` | Morph-1.16.5 → CNFE `FMLServerStoppedEvent` | **缺员已修；余留 FML 事件桩**（`src/net/minecraftforge/fml/event/server/FMLServerStoppedEvent.java` 已存在，需确认进舱链） |
| C2 newEventChannel | ✅ `NetworkRegistry.java:8,26` | jei @1.16.5 → `NEXUS_LOADED`；@1.21.1 → `IllegalAccessError akr` | **缺员已修；1.21.1 余留私有成员访问**（`HostFieldBridge.java:23` 已针对同类 `ctb.i` 落地） |
| C3 Lazy | ✅ `Lazy.java:30` interface（R9-4） | round_13 仍 ICCE = 旧 dist 残影；round_16 已推进到 IAE | **已修，待双端复测** |
| C4 SRG | ❌ sidecar 门禁未闭环（全仓仅 2 个 `.nexus-meta`） | create NSFE / Mekanism NSME+VerifyError **仍在** | **仍开放（本轮最高优先）** |
| C5 JarJar | ✅ `ClientHarness.java:134–L146`（R7-9） | 需 client-harness-report 复核 | **已修，待双端复测** |

> 结论：36 槽中 **30 槽（C1 16 + C2 12 + C3 2）属"已修未复测"**，**6 槽（C4）仍开放**；C5 是 create 4 槽的客户端侧并行缺陷（已修未复测）。Round 4 的正确姿势是**先复测再派修**，避免把已修项重做一遍。

### 5.1 复测前必须先修的两个"假阴性"缺陷

| 编号 | 缺陷 | 证据 | 影响 | 建议修复 |
|------|------|------|------|---------|
| **R4-1** | `stage_deps.json` 记录的依赖路径已失效，且 staging **静默跳过** | `stage_deps.json`: `"path": "data/components/balm-forge-1.20.1-7.3.44.jar"`；实测 `data/components` **目录不存在**（jar 在 `data/component_pool/`）；`dual_end_test_runner.sh:593` `if not os.path.isfile(d["path"]): continue` | 复测时 Balm **不会**被装入 → waystones NCDFE 原样复发，C1 被误判"未修" | runner 改为按 `file` 名在 `MOD_POOL_DIRS` 重解析（`find_sidecar` 同构），找不到则**非零退出**而非 `continue`；并重生成 `stage_deps.json` |
| **R4-2** | 存量 mod 无 `.nexus-meta` sidecar → SRG 链门禁恒关 | 全仓 `find -name '*.nexus-meta'` = 2（仅 balm）；`NexusKernel.java:1190` 以 `modVersion != null` 为前置 | C4 全家族（create/Mekanism 6 槽）必复发，且 `sidecar-assert` 只覆盖 Mekanism | 为 `data/component_pool` 回填 sidecar（`modVersion` = 配额 `mc`），`readSidecarVersion` 增加 mods.toml 回退 |

---

## 6. 观测面缺陷（非 BOTH_FAIL，但影响判读）

1. **`negativeGateHit` 字段缺失 = 基线陈旧的第二个铁证**：4 个 16 槽宿主的 `client.perMod[]` 与 `mods[]` 均无该字段，而**当前** `scripts/dual_end_judge.py:199-205` 对每个槽位**无条件**写入 `negativeGateHit=neg_hit`（V9.6 红线 3）。字段缺失只能解释为这 4 个文件由 V9.6 之前的 judge 生成（与 `generatedAt=2026-12-31` 一致）→ 结论是**重跑生成**，而不是改 judge。副作用：负门取证只能退化为 `summary.negativeGateHosts` 的宿主级聚合（当前为 `[]`）。
2. **1.21.1 服务端报告缺失**：`server.roundSummary=false`、4 槽 `ABSENT_FROM_REPORT`（`judge.py:100` 权重 -1）→ 全部落 `CLIENT_ONLY`，掩盖了服务端真实状态。建议对 `roundSummary=false` 单独定级为 `SERVER_REPORT_MISSING` 而非并入 `CLIENT_ONLY`。
3. **`results/dual_end/work/` 不落盘**：`dual_*.json` 内 `baseVersion.evidence` 仍指向 `/home/z/my-project/nexus-baseline/results/dual_end/work/<host>/...`（外仓路径），当前仓无法复核原始 `nexus-report.json`。建议 runner 把 `work/` 一并归档或把报告内嵌（现已内嵌 `artifacts`，应删绝对路径依赖）。
4. **`guiProofMissingHosts` = 4 宿主**（1.16.5/1.18.2/1.20.4/24w06a）：GUI 证据缺失与 BOTH_FAIL 无关，但会使这些宿主的"通过"缺少 GUI 侧证。

---

## 7. Round 4 派发建议（每类一个 SA 编号 + 目标文件）

| SA | 目标 | 目标文件（具体路径） | 验收判据 |
|----|------|---------------------|---------|
| **SA-4.1** | C1 依赖装配复测 + R4-1 修复 | `scripts/dual_end_test_runner.sh`（L194–L205 解析、L593–L600 staging）、`src/nexus/core/NexusKernel.java`（L1105 `BY_MODID`）、`src/nexus/load/ClientHarness.java`（L108–L145）、重生成 `results/dual_end/stage_deps.json` | 日志出现 `DEP-STAGED: balm-forge-1.20.1-7.3.44.jar`；`PortalGun×2/Morph-1.12.2/waystones` 双端 `DUAL_OK`（16 槽清零） |
| **SA-4.2** | C2 桩 API 回归验证 + 余留 FML 事件桩 | `src/net/minecraftforge/common/ForgeConfigSpec.java`(L190)、`src/net/minecraftforge/registries/ForgeRegistries.java`(L24)、`src/net/minecraftforge/network/NetworkRegistry.java`(L8/L26)、`src/net/minecraftforge/fml/event/server/FMLServerStoppedEvent.java` | `javap -s` 三签名逐字匹配；TConstruct/Morph/jei 推进到"无 NSME/NSFE"（12 槽清零或推进到 C4） |
| **SA-4.3** | C3 Lazy 形态固化 | `src/net/minecraftforge/common/util/Lazy.java`(L30 interface)、`src/nexus/translate/nsme/NsmeBridgeForgeLazy.java` | `javap` 输出 `public interface`；create@1.16.5/@1.18.2 ICCE 消失（2 槽清零） |
| **SA-4.4** | **C4 SRG sidecar 门禁（本轮最高优先，唯一仍开放类）** | `src/nexus/core/NexusKernel.java`（L1190 门禁 + L1296 `readSidecarVersion` 回退）、`src/nexus/translate/TinyRemapperIntegration.java`、`scripts/fetch_round_v4.py`(L260)/`scripts/fetch_round_v8.py`(L369) sidecar 回填、`scripts/dual_end_test_runner.sh`(L610 `sidecar-assert` 扩面) | `data/component_pool/*.nexus-meta` ≥ 11；create@1.20.4/@24w06a 无 `f_256750_` NSFE；Mekanism 4 宿主无 `m_137492_` NSME / `lambda$commonSetup$4` VerifyError（6 槽清零） |
| **SA-4.5** | C5 客户端 JarJar 复测 | `src/nexus/load/ClientHarness.java`(L134–L146)、`src/nexus/load/JarJarExtractor.java` | `client-harness-report.json` 中 create 无 `CreateRegistrate`/`AbstractRegistrate` CNFE（4 槽客户端侧清零） |
| **SA-4.6** | 观测面修补（重跑生成 + 1.21.1 分级 + work 归档） | `scripts/dual_end_judge.py`(L199–L205 已无条件写 `negativeGateHit`，需重跑而非改码；L100 `ABSENT_FROM_REPORT` 权重)、`scripts/dual_end_test_runner.sh`（work 归档段） | 重跑后 5 宿主 `perMod[]` 均含 `negativeGateHit`；1.21.1 单列为 `SERVER_REPORT_MISSING`；`work/` 或内嵌报告可复核 |

> 派发顺序建议：**SA-4.1 + SA-4.4 先行**（两者都是"复测前置"，不做则 36 槽复测结论不可信）→ 再 SA-4.2/4.3/4.5（已修项复测）→ SA-4.6 收尾。

---

## 8. 方法与局限

- **方法**：以 `dual_*.json` 的 `mods[]`（联合判定）为槽位清单，回查 `server.artifacts[]` / `client.perMod[]` 的 `diagnostic` 提取异常头 + `<-` 根因链；按"是否随宿主版本变化"切分缺员型（C1/C2）与版本型（C3/C4）；再用 `round_13`/`round_16` 与源码 grep 做"已修/未修"定性。
- **局限**：① `work/` 原始报告不可得，诊断以 `dual_*.json` 内嵌投影为准（字段同构，可信度足够）；② 4 宿主基线为 2026-12-31 外仓快照，**不能代表当前源码状态**，本报告已在 §5 显式标注；③ 未实跑任何 mod（任务禁止启动游戏），"已修"判定基于源码存在性 + 后续单端轮实测，最终以 Round 4 双端复测为准。
