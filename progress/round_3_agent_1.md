# SA-3.1 Round 3 — BOTH_FAIL 36 槽位失败分类学（纯分析）

## STATUS
DONE（分析交付，可复核）— 已对 `results/dual_end/dual_*.json` 5 个文件全量 68 槽位完成联合判定复核，锁定 **36 个 BOTH_FAIL = 9 mod × 4 宿主（1.16.5 / 1.18.2 / 1.20.4 / 24w06a，槽 5/8/9/10/11/13/14/15/16）**；`1.21.1` 为 4 槽 `CLIENT_ONLY`（服务端 `roundSummary=false` + `ABSENT_FROM_REPORT`），**无 BOTH_FAIL**。
36 槽按根因聚为 5 类 + 1 空类：**C1 依赖缺失 16（44.4%）/ C2 Forge 桩 API 缺员 12（33.3%）/ C4 跨版 SRG 漂移 6（16.7%）/ C3 桩类型形态 2（5.6%）/ C5 客户端 JarJar 未装配 4（与 C3/C4 同槽位、不重复计数）/ C6 负门·超时·崩溃 0**。
关键判定：**30 槽（C1+C2+C3）属"源码已修、双端未复测"**（ichunutil 桩、R6-11 依赖装配、`ForgeConfigSpec:190`/`ForgeRegistries:24`/`NetworkRegistry:8`、R9-4 `Lazy` interface、R7-9 客户端 jarjar 均已在树内）；**仅 C4 的 6 槽仍真开放**，根因是 `.nexus-meta` sidecar 全仓只有 2 个（balm），`NexusKernel.readSidecarVersion` 返回 null → `remapForgeSrgForHost` + `attachSrgChain` 门禁永不开启。
另发现 2 个会让 Round 4 复测"假阴性"的前置缺陷：**R4-1** `stage_deps.json` 记录的 `data/components/...` 路径已失效（目录不存在）且 staging 静默 `continue`（`dual_end_test_runner.sh:593`）→ Balm 不会被装舱；**R4-2** 即 sidecar 缺口本身。
未修改 `src/`、未执行 git 操作、未启动游戏；仅新建 `results/analysis/round3_bothfail_taxonomy.md` + 本进度文件。

## ANALYSIS 摘要（分类计数表）

| # | 根因大类 | 槽数 | 占比 | 涉及槽位（mod × 宿主） | 当前状态 |
|---|---------|-----|------|----------------------|---------|
| C1 | 依赖缺失（前置 mod 未进舱） | **16** | 44.4% | 槽 8/9/10（ichunutil：PortalGun-1.10.2、PortalGun-1.12.2、Morph-1.12.2）×4 宿主 + 槽 15（Balm：waystones）×4 宿主 | 已修（`me/ichun/mods/ichunutil/common/core/Logger.java:10` + R6-11 装配），待双端复测 |
| C2 | Forge 桩 API 缺员 / 签名不符 | **12** | 33.3% | 槽 13 TConstruct（`ForgeConfigSpec$Builder.configure`）、槽 11 Morph-1.16.5（`ForgeRegistries.SOUND_EVENTS`）、槽 16 jei（`NetworkRegistry.newEventChannel`）×4 宿主 | 桩已补员，待双端复测（余留 lambda 返回桥 / FML 事件桩 / 1.21.1 私有成员） |
| C3 | 桩类型形态不符（Lazy class↔interface，CP tag） | **2** | 5.6% | 槽 5 create @1.16.5、@1.18.2 | 已根修（R9-4 `Lazy.java:30` interface），待双端复测 |
| C4 | 跨版本 SRG 名漂移 | **6** | 16.7% | 槽 5 create @1.20.4/@24w06a（NSFE `f_256750_`）+ 槽 14 Mekanism @4 宿主（NSME `m_137492_` ×2、lambda VerifyError ×2） | **仍开放**（sidecar 门禁未闭环） |
| C5 | 客户端隔离舱 JarJar 未装配 | (4)* | — | 槽 5 create ×4 宿主（仅客户端侧） | 已修（`ClientHarness.java:134–146`），待双端复测 |
| C6 | 负门命中 / 探测超时 / 宿主崩溃 | **0** | 0% | 无（`negativeGateHosts=[]`、36 槽 `crashed=false`） | 无 |
| — | **合计（去重）** | **36** | 100% | 9 mod × 4 宿主 | 30 已修待复测 / 6 仍开放 |

\* C5 与 C3/C4 共用 create 的 4 个槽位（服务端侧 C3/C4、客户端侧 C5），为唯一"双端异因"家族；其余 8 mod 双端同因（诊断文本 4 宿主逐字相同）。

**Top-3 根因**：① 前置依赖未进舱 16 槽（44%）② Forge 桩 API 缺员 12 槽（33%）③ SRG 跨版漂移 6 槽（17%，唯一仍开放）。
**证据特征**：`PortalGun×2/Morph-1.12.2/TConstruct/Morph-1.16.5/waystones/jei` 七个 mod 的诊断在 4 宿主**逐字节一致** → 缺员/缺依赖型；`create`、`Mekanism`、`jei`（客户端命名空间）随宿主改变异常形态 → 版本相关型。

## CHANGES（逐文件）
1. `results/analysis/round3_bothfail_taxonomy.md`（新建）
   - §0 结论摘要计数表；§1 输入口径与数据边界（`work/` 不存在 → 改用 `dual_*.json` 内嵌 `server.artifacts[]`/`client.perMod[]`；外仓根 `nexus-baseline` 已消失；`negativeGateHit` 在 4 宿主缺失）。
   - §2 36 槽位全景矩阵（mod / 声明 MC / 宿主 / S 判定 / C 判定 / exit / 双端根因）。
   - §3 C1–C6 逐类：槽位清单 + 逐字证据行 + 机理 + **建议修复文件（`src/nexus/...` 具体路径与行号）** + 验证方法。
   - §4 按 mod 聚合计数表（含 `family_counts.json` 异常族对照）。
   - §5 现状交叉核对（`round_13`/`round_16` + 源码 grep）+ 两个复测前置缺陷 R4-1/R4-2。
   - §6 观测面缺陷 4 项；§7 Round 4 派发建议（SA-4.1…SA-4.6）；§8 方法与局限。
2. `progress/round_3_agent_1.md`（本文件）。

## 关键证据（逐字，摘自 `dual_*.json`）
```
C1  NSME 'me.ichun.mods.ichunutil.common.core.Logger me.ichun.mods.ichunutil.common.core.Logger.createLogger(java.lang.String)'
    <- NoClassDefFoundError: net/blay09/mods/balm/api/Balm  (nexus bay nexus-probe-waystones: not in own jars, kernel chain, or host loader)
C2  NSME 'org.apache.commons.lang3.tuple.Pair net.minecraftforge.common.ForgeConfigSpec$Builder.configure(java.util.function.Function)'
    NSFE Class net.minecraftforge.registries.ForgeRegistries does not have member field '...IForgeRegistry SOUND_EVENTS'
    NSME '...EventNetworkChannel net.minecraftforge.network.NetworkRegistry.newEventChannel(vk, Supplier, Predicate, Predicate)'
C3  ICCE Method 'net.minecraftforge.common.util.Lazy ... Lazy.of(java.util.function.Supplier)' must be Methodref constant
C4  NSFE Class clf does not have member field 'ahf f_256750_'   (24w06a: Class cou / 'ajg f_256750_')
    NSME 'java.lang.String x.m_137492_(java.lang.String, vk)' (1.18.2: ad.m_137492_(String, yt))
    VerifyError lambda$commonSetup$4(...)Lca; FullCanteenItemPredicate is not assignable to 'ca' (24w06a: 'cc')
C5  NoClassDefFoundError: com/simibubi/create/foundation/data/CreateRegistrate <- ...com/tterrag/registrate/AbstractRegistrate (nexus bay client-harness-create)
```

## REQUESTS
1. **[P0] 先修 R4-1 再复测**：`scripts/dual_end_test_runner.sh:593` 的 `if not os.path.isfile(d["path"]): continue` 改为按 `file` 名在 `MOD_POOL_DIRS`（`data/components|component_pool|heavy_pool|mods|plugins|dist/fixtures`）重解析，解析失败**非零退出**；同时重生成 `results/dual_end/stage_deps.json`（现记录 `data/components/balm-forge-1.20.1-7.3.44.jar`，该目录已不存在，jar 实际在 `data/component_pool/`）。否则 Round 4 复测会把 C1/Balm 误判为"未修"。
2. **[P0] 派 SA-4.4 攻 C4（唯一仍开放类）**：为 `data/component_pool` 存量 jar 回填 `<jar>.nexus-meta`（`modVersion` 取配额 `mc`；参考 `scripts/fetch_round_v4.py:260` / `fetch_round_v8.py:369` 写法），并给 `src/nexus/core/NexusKernel.java:1296 readSidecarVersion` 加 `mods.toml mcVersion` 回退通道（L1190 门禁 `modVersion != null` 是当前唯一闸门）；`sidecar-assert`（runner L610）从只覆盖 Mekanism 扩到 9 个 BOTH_FAIL mod。验收：create@1.20.4/@24w06a 无 `f_256750_` NSFE、Mekanism 4 宿主无 `m_137492_` NSME 与 `lambda$commonSetup$4` VerifyError。
3. **[P1] 复测而非重修（30 槽）**：C1（16）/C2（12）/C3（2）的修复均已在树内（`me/ichun/mods/ichunutil/common/core/Logger.java:10`、`src/net/minecraftforge/common/ForgeConfigSpec.java:190`、`src/net/minecraftforge/registries/ForgeRegistries.java:24`、`src/net/minecraftforge/network/NetworkRegistry.java:8,26`、`src/net/minecraftforge/common/util/Lazy.java:30`、`src/nexus/load/ClientHarness.java:134-146`），请求按 SA-4.1/4.2/4.3/4.5 直接跑双端复测并回填 `dual_*.json`，不要重复实现。
4. **[P1] 观测面（SA-4.6）**：① 4 个 16 槽宿主的 `perMod[]`/`mods[]` 无 `negativeGateHit` 字段，而当前 `scripts/dual_end_judge.py:199-205` 对每槽**无条件**写入该字段（V9.6 红线 3）→ 说明这 4 个 JSON 由 V9.6 之前的 judge 生成，**结论是重跑生成而非改码**（这也是基线陈旧的第二个铁证）；② 1.21.1 `server.roundSummary=false` + 4 槽 `ABSENT_FROM_REPORT` 目前落 `CLIENT_ONLY`（`judge.py:100` 权重 -1），建议单列 `SERVER_REPORT_MISSING`；③ `results/dual_end/work/` 不落盘且 `baseVersion.evidence` 指向已消失的 `/home/z/my-project/nexus-baseline/...`，建议归档 `work/` 或去除绝对路径依赖。
5. **[P2] 已知余留（复测后按新证据再派）**：TConstruct `lambda$missingFluids$2` VerifyError 与 Mekanism lambda VerifyError 同族（`src/nexus/load/CastShim.java:76` lambda areturn 桥已落地，待实测确认）；Morph-1.16.5 余留 CNFE `net.minecraftforge.fml.event.server.FMLServerStoppedEvent`（桩文件已存在于 `src/net/minecraftforge/fml/event/server/`，需确认进舱链）；jei/waystones @1.21.1 余留 `IllegalAccessError akr`（`src/nexus/load/HostFieldBridge.java:23` 已有同类 `ctb.i` 私有字段桥）。
