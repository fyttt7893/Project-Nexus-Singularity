# Round 6 Agent 8 (SA-6.8) — R6-8 Mekanism SRG 链复跑取证（dispatch_plan R6-9）

- STATUS: DONE
- 输入：dispatch R6-9 + progress/round_4_agent_3.md（R4-3 数据源落地）+ T3-C F2 / R1-5 链路分析
- 名下文件：**零源码修改**（desc 变体四形态实测全覆盖，无缺口——避免与 SA-6.5/6-6 冲突）
- 自测：/home/z/r6a8_selftest/SelfTest.java（单 JVM，**13 PASS / 0 FAIL**）

## 1. 静态勘验（tsrg 表 + 宿主映射 grep 行）

| 版本 | 证据 | 行号 |
|---|---|---|
| 1.18.2 tsrg (TSRG2) | `a (Ljava/lang/String;Lyt;)Ljava/lang/String; m_137492_ 137492` | joined.tsrg L4301 |
| 1.20.1 tsrg (TSRG2) | `a (Ljava/lang/String;Lacq;)Ljava/lang/String; m_137492_ 137492` | joined.tsrg L1454 |
| **1.16.5 tsrg (TSRG1)** | **m_137492_ 不存在**（grep `137492` 全表 0 命中；同方法为 `a (Ljava/lang/String;Lvk;)Ljava/lang/String; func_200697_a`，类行 L420 `x net/minecraft/util/Util`） | — |

宿主 ProGuard（server）：1.16.5 `net.minecraft.Util -> x` L447 / `makeDescriptionId(String,ResourceLocation) -> a` L458 / `ResourceLocation -> vk` L12447；1.18.2 `Util -> ad` L694 / `makeDescriptionId -> a` L710 / `RL -> yt` L14615。mod 侧 1.20.1 client：`Util -> ac` L5346 / `makeDescriptionId -> a` L5362 / `RL -> acq` L42968。

**任务前提修正**：链挂哪个 tsrg 由 sidecar modVersion 驱动（NexusKernel L966 readSidecarVersion
→ findTsrg(home, modVersion)，TinyRemapperIntegration L456）。Mekanism-1.20.1 sidecar =
`{"modVersion":"1.20.1"}` → 两槽位均挂 **mcp_config_1.20.1.zip**（1.18.2 tsrg 数据非本槽
解析源，仅作跨版 id 稳定性佐证）；**"srgChain 挂 1.16.5 tsrg" 字面配置不可解 m_ 形名**
（SelfTest C2：resolveMethod → null + miss 日志）——1.16.5 tsrg 是 TSRG1/func_ 时代，其
m_137492_ 等价物为 func_200697_a。

## 2. desc 变体覆盖（四形态实测，无需修）

build(1.20.1 tsrg, 1.20.1_client, host=slot_server) 后 methodGlobalKeys 中 m_137492_ 预置
四形态全部在位（probe 实测）：
1. SRG-id 形 `Lnet/minecraft/src/C_5265_;` 2. mojmap 形 `Lnet/minecraft/resources/ResourceLocation;`
3. mod obf 形 `Lacq;` 4. **宿主 obf 形 `Lvk;`（1.16.5 槽）/ `Lyt;`（1.18.2 槽）** → 全部 → `a`

→ vk/yt 参数 desc 形态已被变体④（translateDescToHost）覆盖，**ForgeSrgRemapper desc 变体
预置逻辑无缺口，零改动**（SA-6.5/6-6 名下段落未触碰）。

## 3. 单 JVM 端到端（13 PASS / 0 FAIL，JDK21 单进程）

- A 槽@1.16.5（tsrg=1.20.1+host=1.16.5_server）：链 v2 classes=3451/methods=19710/fields=11853；
  **A3 `resolveMethod("x","m_137492_","(Ljava/lang/String;Lvk;)Ljava/lang/String;") → "a"**
  （NSME 实测形态逐字命中，dual_1.16.5.json MekanismLang.<init>）；A5 NSME 桥实际入口
  `NsmeBridgeSrgMember.resolveMethodName(x, vk形) → "a"`；A2/A2b/A4/A6 全局键/owner 键/
  混装形态全过。
- B 槽@1.18.2 同构：链 4366/27104/17833；`resolveMethod("ad","m_137492_","...Lyt;...") → "a"`
  （NSME 实测 `ad.m_137492_(String, yt)` 逐字命中）；B3 桥入口 → "a"。
- C 字面配置对照组：1.16.5 tsrg 链 TSRG1，m_137492_ → null（不可解性坐实）；
  TSRG1 回归控制 `func_200697_a(Lvk;) → "a"`（1.16.5 时代 mod 如 TConstruct 链自洽）。

## 4. 真实链路缺口（不在名下文件 → REQUESTS）

**dual_end 复跑仍会 NSME**：dual_end_test_runner.sh staging（L275 python 块）只 copyfile
mod jar 到 `$STAGE/mods/`，**不携带 `.nexus-meta` sidecar**；而 `-Dnexus.home=$STAGE` 下
readSidecarVersion 两级查找（sibling + parent.parent/mods）均落在 stage 内空路径 →
modVersion=null → NexusKernel L971 `if (modVersion != null && srgEra)` 永假 →
remapForgeSrgForHost + attachSrgChain **从未挂链**（类名翻译走 legacy 会话，故 x/ad/vk/yt
已换名而成员名残留 = 观测形态完全吻合）。sidecar 仅 ROOT/mods/ 有（59 个；
data/components 等池 0 个）——stale 2026-12-31 dual run（修复前快照）与此一致。
另注：混沌面（-Dnexus.home=ROOT 直用 ROOT/mods，sidecar 在位）链可挂，SRG_MEMBER 缺口
集中于 dual_end 面。

## REQUESTS

1. **dual_end runner staging 补 sidecar（+2 槽解锁前置）**：staging python 块对每个
   `m["path"]` 同源探测 `<file>.nexus-meta`（MOD_POOL_DIRS 顺序池查找，ROOT/mods 命中
   Mekanism/Clumps 等 59 个），copy 到 `$STAGE/mods/<file>.nexus-meta`。仅此项修复后，
   Mekanism server @1.16.5/1.18.2 的 m_137492_ 链即端到端生效（本报告 §3 已证）。
2. **任务派发口径修正**：后续涉及 SRG 链的派发请写明"tsrg 按 sidecar modVersion（=mod
   编译目标版）选择，hostMappings 按槽位宿主版"——1.16.5 tsrg 无 m_ 形 id（func_200697_a
   才是其本版名），"挂宿主版 tsrg"为不可解配置。
3. **复跑预期**：runner 修复 + R6-1 复跑后，Mekanism server 两槽应过 NSME；槽位整体翻绿
   仍叠 client VE（ReloadListener 继承链，SA-6.7/R6-8 在途）+ @1.20.4/24w06a VE
   （FullCanteenItemPredicate，R6-10）。
4. C2 miss 日志形态（`SRG method mapping miss owner=x name=m_137492_`）建议并入
   chaos_monitor --dispatch 的 NO_TSRG/链未挂判别特征（可区分"链未挂"vs"链挂了查无"）。
