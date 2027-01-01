# Round 6 派发清单报表 — BOTH_FAIL 36 槽 × NSME 亚族 × 修复状态（R5-13 / SA-5.13）

> 生成：2027-01-01 13:30 UTC · 数据源：`results/dual_end/summary.json` +
> `dual_{1.16.5,1.18.2,1.20.4,24w06a,1.21.1}.json`（4 全量宿主 run=2026-12-31T17:20
> 陈旧快照，先于 V9.5/V9.6 修复；1.21.1 为 4 槽 partial 全 CLIENT_ONLY）+
> `progress/round_4_agent_2.md`（R4-2 归因）+ 本轮树内 grep 实证。
> 工具：`python3 scripts/chaos_monitor.py --dual`（R5-13 新增，只读出三维矩阵本表）。

## 0. 联合口径基线（summary.json 2027-01-01T11:59Z）

| 口径 | 值 |
|---|---|
| DUAL_OK | **24**（6 × 4 全量宿主） |
| BOTH_FAIL | **36**（9 mod × 4 宿主） |
| SERVER_ONLY | 4（SRParasites——client NCNFE `FMLPostInitializationEvent`） |
| CLIENT_ONLY | 4（1.21.1 partial：Clumps×2/spark×2，server ABSENT_FROM_REPORT） |
| 记账面 | 68 槽（4 全量宿主 64 + 1.21.1 partial 4；满编 80 槽） |

**对 R4-2 一处勘误**：R4-2 REQUEST #R4-2-4 记「ichunutil×12 / SOUND_EVENTS×4 /
newEventChannel×4 共 16 个槽已修于树」——**算术笔误，实为 20 槽**（12+4+4）。
本轮逐项树内复核：`src/me/ichun/mods/ichunutil/common/core/Logger.java:10`
createLogger ✓、`ForgeRegistries.java:24` SOUND_EVENTS ✓、
`src/net/minecraftforge/network/NetworkRegistry.java` newEventChannel
Object 容忍重载（V9.6 R2-5）✓。全部先于 2026-12-31T17:20 之后入树或该 run 未含
→ **20 槽仅差 dist 重建+复跑即可翻绿**。

## 1. 三维矩阵（BOTH_FAIL 36 槽 = 9 mod × 4 宿主）

### 1.1 槽位明细（行=mod；server 根因家族/亚族逐宿主 + client 根因 + 修复状态）

| mod（×4 宿主 1.16.5/1.18.2/1.20.4/24w06a） | server 根因（亚族） | client 根因 | 修复状态 | 预期 |
|---|---|---|---|---|
| PortalGun-1.10.2-6.0.1 | NSME ichunutil `Logger.createLogger(String)`（MODLIB_API）×4 | 同（两端逐字一致） | **已在树修复 V9.5**·待复跑 | +4 |
| PortalGun-1.12.2-7.1.0 | 同上（MODLIB_API）×4 | 同 | **已在树修复 V9.5**·待复跑 | +4 |
| Morph-1.12.2-7.2.1 | 同上（MODLIB_API）×4 | 同 | **已在树修复 V9.5**·待复跑 | +4 |
| Morph-1.16.5-10.2.1 | NSFE `ForgeRegistries.SOUND_EVENTS`（MODLIB_API）×4 | 同 | **已在树修复 V9.5**·待复跑 | +4 |
| jei-1.20.1-forge-15.75.0 | NSME `NetworkRegistry.newEventChannel(obfRL,Sup,Pred,Pred)`（**SIGNATURE_POLLUTION**）×4 | 同（ITE 壳同根） | **已在树修复 V9.6 R2-5**·待复跑 | +4 |
| TConstruct-1.16.5-3.3.4.335 | NSME `ForgeConfigSpec$Builder.configure(Function)→Pair`（MODLIB_API）×4 | 同 | **桥已建待消费**：NsmeBridgeConfigSpec 桥在树；桩 `Builder.configure` 成员缺（R4-2-1）+ `NsmeBridgeRegistry.dispatch` 运行期消费接线（SA-5.3 在途） | +4 |
| create-1.20.1-6.0.8 | @1.16.5/1.18.2：ICCE `Lazy.of(Supplier)`（MODLIB_API）；@1.20.4/24w06a：NSFE `clf/cou.f_256750_`（**SRG_MEMBER**） | NCDFE `CreateRegistrate`（jarjar AbstractRegistrate 未入 bay）×4 | **混合**：server 桥已建待消费（Lazy.of 桩成员缺，R4-2-2）+ 数据源缺口（mcp_config_1.20.4 未拉；24w06a 无快照 SRG）+ client 结构缺口（jarjar 链） | +3~4 |
| Mekanism-1.20.1-10.4.16.80 | @1.16.5/1.18.2：NSME `x.m_137492_(String,vk)`（**SRG_MEMBER**，数据源 R4-3 已落位）；@1.20.4/24w06a：VE `FullCanteenItemPredicate`→obf `ca/cc` 不可赋值（结构缺口） | VE `ReloadListener` not assignable `PreparableReloadListener`（继承链结构缺口）×4 | **数据源已落位+结构缺口**：SRG 链待复跑；继承链/跨命名空间断言未解 | +2~4 |
| waystones-forge-1.20.1-14.1.21 | NCDFE `net.blay09.mods.balm.api.Balm`（**依赖 stage 缺**）×4 | 同（CNFE 同根） | **依赖 stage 缺**：balm-forge-1.20.1-7.3.44.jar 已在 data/components；runner stage 段特性缺（勿造 net/blay09 桩） | +4 |

### 1.2 亚族 × 修复状态 汇总（server 根因口径，36 槽）

| 亚族 \ 状态 | S1 已在树(V9.5) | S2 已在树(V9.6) | S3 桥待消费+桩缺 | S4 桥待消费+数据/结构 | S5 数据源已落+结构 | S6 依赖 stage | 小计 |
|---|---|---|---|---|---|---|---|
| MODLIB_API | 16 | 0 | 4 | 2 | 0 | 0 | **22** |
| SIGNATURE_POLLUTION | 0 | 4 | 0 | 0 | 0 | 0 | **4** |
| SRG_MEMBER | 0 | 0 | 0 | 2 | 2 | 0 | **4** |
| INTERMEDIARY_MEMBER | 0 | 0 | 0 | 0 | 0 | 0 | **0** |
| BUKKIT_API | 0 | 0 | 0 | 0 | 0 | 0 | **0** |
| 非NSME族（NCDFE-Balm/VE-Mekanism） | 0 | 0 | 0 | 0 | 2 | 4 | **6** |
| **合计** | **16** | **4** | **4** | **4** | **4** | **4** | **36** |

亚族注记：
- **INTERMEDIARY_MEMBER / BUKKIT_API 在双端 BOTH_FAIL 面为 0**（36 槽全为 forge 生态
  mod）——双端矩阵的两亚族为空轴；但混沌面非空（v95 历史 NSME×36 亚族分布：
  SRG_MEMBER×8 / SIGNATURE_POLLUTION×4 / MODLIB_API×9 / **BUKKIT_API×12** /
  UNCLASSIFIED×3——见 §4 工具输出），混沌主线复跑后须 `--dispatch` 复扫。
- SRG_MEMBER 4 槽全部落在 2027-01-01 R4-3 数据源落位（mcp_config_1.16.5/1.18.2.zip）
  之后待复跑/跨版链的槽位。

## 2. Round 6 派发清单（16 子代理任务建议表，主代理可直接采用）

| # | 任务 | 目标槽位族 | 攻坚点 | 预期收益槽数 |
|---|---|---|---|---|
| R6-1 | （主代理独占）dist 重建 + 双端五宿主复跑收割 | BOTH_FAIL 20 已在树槽 | build.sh 重建（JDK=tools/jdk21）→ dual_end_test_runner.sh 全量 → 刷新 dual_*.json 基线（当前 run 数据陈旧） | **+20** |
| R6-2 | Builder.configure 桩成员（R4-2-1 消账） | TConstruct ×4（MODLIB_API） | `ForgeConfigSpec$Builder` 补 `<T> Pair<T,ForgeConfigSpec> configure(Function<Builder,T>)`，委托 NsmeBridgeConfigSpec.configureBridge | +4 |
| R6-3 | Lazy.of 桩成员（R4-2-2 消账） | create server ×2 @1.16.5/1.18.2（ICCE/MODLIB_API） | `Lazy.java` 补 `public static Lazy of(Supplier<?>)`（static 形态；规格=NsmeBridgeForgeLazy.stubSignatureSpec） | +2* |
| R6-4 | NSME 桥消费链验收（SA-5.3 交接） | 桥族（ConfigSpec/ForgeLazy） | `NsmeBridgeRegistry.dispatch` 消费链实证（现有消费点仅 SrgMember/FabricMember）+ /tmp 伪场景 ×2 + 桩自测 | R6-2/3 前置 |
| R6-5 | create client jarjar 链 | create ×4 client（NCDFE） | JarJarExtractor 为何 registrate `AbstractRegistrate` 未入 bay（CreateRegistrate 类定义失败根因链） | create 4 槽解锁前置 |
| R6-6 | mcp_config 1.20.4 补拉 | create @1.20.4（SRG_MEMBER f_256750_） | fetch_srg_1182.sh 模式复制 + prepare_assets.py MCP_CONFIG dict 增 `"1.20.4"`（R4-3 REQ#1 同型） | +1* |
| R6-7 | 24w06a 跨版 SRG 链 | create @24w06a（SRG_MEMBER） | SRG→(1.20.1 tsrg mojmap 名)→(24w06a_server_mappings obf) 两段链（快照无 mcp_config；mojmap 名跨版稳定） | +1（难） |
| R6-8 | Mekanism client 继承链 VE | Mekanism ×4 client（VE） | `mekanism ReloadListener` → `PreparableReloadListener` 可赋值（桩形态统一 class/interface；client.resources.ReloadListener 与 server.packs 域分叉勘验；superRefs 链） | Mekanism 4 槽解锁前置 |
| R6-9 | Mekanism SRG 复跑验证 | Mekanism server ×2 @1.16.5/1.18.2（SRG_MEMBER） | `m_137492_` ForgeSrgRemapper 运行时挂链复核（R4-3 数据源已落位）+ 单槽复跑取证 | +2* |
| R6-10 | FullCanteenItemPredicate 跨命名空间桥 | Mekanism server ×2 @1.20.4/24w06a（VE） | mod 断言类 → obf `ca`/`cc`（ItemPredicate）赋值统一（参照 MAIN T3-Q#5 class_5819/RandomSource 桥接统一思路） | +2（难） |
| R6-11 | waystones 依赖 stage | waystones ×4（NCDFE） | dual_end runner stage 段 mods.toml 依赖解析 + balm-forge jar 同批装入（MAIN F6#2；balm 已在 components） | +4 |
| R6-12 | FMLPostInitializationEvent 桩 | SRParasites ×4（SERVER_ONLY 旁系） | 新桩 net/minecraftforge/fml/common/event/（R4-2-3；neoforge 侧已有同类） | +4（SERVER_ONLY→DUAL_OK） |
| R6-13 | 1.21.1 复跑扩面（4→16 槽） | CLIENT_ONLY 4 槽回收 | SA-5.1 bundler 捕获修复落地后 1.21.1 全量 16 槽复跑（当前 server ABSENT_FROM_REPORT） | +4 回收（另开 12 新槽面） |
| R6-14 | 混沌主线重启 + 盯梢 | 16×64 混沌面 | SA-5.1 修复后 JDK=tools/jdk21 重启主控；chaos_monitor --watch/--dispatch/--dual 轮询（R5-9 checklist 为凭） | 混沌面（含 BUKKIT_API 亚族 12 例证据） |
| R6-15 | 六签名回归断言固化 + 二阶失败归纳 | 20 已修槽防回退 | Logger.createLogger / SOUND_EVENTS / newEventChannel / configure / Lazy.of / FMLPostInitializationEvent 固化 stubSignatureSpec 断言；复跑后 BOTH_FAIL 二阶失败面归纳（jei→mezzdev 深层等） | 防回退 |
| R6-16 | 文档收尾 + 推演-实测对照 + GUI 证明 | 治理/验收面 | 本报表 §3 推演 vs 复跑实测对照表回填；guiProofMissingHosts（1.16.5/1.18.2/1.20.4/24w06a）GUI 证明补齐 | 验收面 |

\* 槽位翻绿需组合：create 槽 = R6-3/6/7（server）+ R6-5（client）；Mekanism 槽 =
R6-9/10（server）+ R6-8（client）。

## 3. 预期修复后数字推演（DUAL_OK 24 → ？，逐槽判定）

| 步骤 | 动作（任务号） | DUAL_OK 累计 | 槽级判定 |
|---|---|---|---|
| 基线 | —（陈旧 run 快照） | 24 | — |
| +20 | R6-1 复跑收割（已在树修复，零新代码） | **44** | 12 ichunutil + 4 SOUND_EVENTS + 4 newEventChannel；唯一风险=二阶失败（jei mezzdev 深层已根修、R6-15 盯梢） |
| +4 | R6-2+R6-4（TConstruct） | **48** | 桥+桩成员+消费接线三件套齐即翻绿 |
| +2 | R6-3+R6-5（create @1.16.5/1.18.2） | **50** | server Lazy.of 桩 + client jarjar 双解 |
| +1 | R6-6+R6-5（create @1.20.4） | **51** | mcp_config_1.20.4 数据源 + jarjar |
| +2 | R6-8+R6-9（Mekanism @1.16.5/1.18.2） | **53** | client 继承链 + server SRG 复跑（数据源已落位） |
| +4 | R6-11（waystones stage） | **57** | balm jar 在库，runner 特性为唯一缺口 |
| +4 | R6-12（SRParasites 桩） | **61** | 一行桩消 SERVER_ONLY×4 |
| +4 | R6-13（1.21.1 回收） | **65** | CLIENT_ONLY 4 槽 = 同 mod 在其余 4 宿主全 DUAL_OK，纯 harness 项 |
| +1 | R6-7（create @24w06a，难） | 66 | 跨版 SRG 链，无直接 mcp_config |
| +2 | R6-10（Mekanism @1.20.4/24w06a，难） | 68 | 跨命名空间断言统一 |

**结论**：
- **现实推演 DUAL_OK = 65/68（95.6%）**（R6-1..R6-13 全落地）；
  理论天花板 **68/68**（含 R6-7/R6-10 两个难点任务）。
- **剩余硬缺口 3 槽**：
  1. create @24w06a——缺数据源（24w06a 快照无 Forge SRG/mcp_config 时代映射；
     唯一出路=mojmap 名跨版两段链 R6-7）；
  2. Mekanism @1.20.4 / @24w06a——缺跨命名空间结构（mod 断言类
     FullCanteenItemPredicate 对 obf ItemPredicate `ca`/`cc` 的赋值统一 R6-10）。
- 1.21.1 扩到 16 槽满编（+12 新槽）后总记账面 80：按其余宿主同 modset 分布预估
  另得约 +6 DUAL_OK / +9 新 BOTH_FAIL（1.21.1 为 mojmap 时代宿主，SRG 族缺口
  形态不同，以复跑实测为准）。

## 4. 工具产出样例（`python3 scripts/chaos_monitor.py --dual` / `--dispatch`）

```
$ python3 scripts/chaos_monitor.py --dual
══════ 双端 BOTH_FAIL 三维矩阵派发（CHAOS DUAL DISPATCH · R5-13）══════
联合口径: DUAL_OK 24 / BOTH_FAIL 36 / SERVER_ONLY 4 / CLIENT_ONLY 4 · hosts=5
  · Mekanism  1.16.5=NSME/SRG_MEMBER | 1.18.2=NSME/SRG_MEMBER | 1.20.4=VE | 24w06a=VE
  · create    1.16.5=ICCE/MODLIB_API | 1.18.2=ICCE/MODLIB_API | 1.20.4=NSFE/SRG_MEMBER | 24w06a=NSFE/SRG_MEMBER
  · jei       ×4 = NSME/SIGNATURE_POLLUTION
BOTH_FAIL 36 槽 · 亚族 × 修复状态:
  MODLIB_API 16/0/4/2/0/0 · SIGNATURE_POLLUTION 0/4/… · SRG_MEMBER 0/0/0/2/2/0 · 非NSME族 0/0/0/0/2/4

$ python3 scripts/chaos_monitor.py --log results/master_v95_full.log --dispatch   （混沌面亚族实证）
  [T3|NSME] 36 例 … 亚族分布: SRG_MEMBER×8、SIGNATURE_POLLUTION×4、MODLIB_API×9、BUKKIT_API×12、UNCLASSIFIED×3
  [T5|NSFE] 6 例 … 亚族分布: SRG_MEMBER×3、MODLIB_API×3
```

（回归：v95r2 历史日志家族分布 NSME×36/NSFE×6/NCDFE×15/OTHER×153 与 R4-8 基线一致；
9/9 亚族分类单测 PASS。）

## 5. REQUESTS（转主代理）

1. **R6-1 收割优先**：20 已在树槽只差 dist 重建+复跑——建议 Round 6 首动作（R4-2
   REQUEST #R4-2-4 同项，基数勘误 16→20）。
2. **R4-2-1/R4-2-2 桩成员仍未消账**（Builder.configure / Lazy.of，本轮树内复核
   确认缺）——派 R6-2/R6-3（SA-5.3 只接线消费，桩成员需桩 owner 落地）。
3. chaos_monitor.py `--dual` 的 DUAL_FIX_STATUS 快照表为手工维护数据——复跑后需
   刷新（建议 R6-15/R6-16 承接：以新 dual_*.json 重算状态列）。
4. 混沌面 BUKKIT_API×12（v95 历史实证）在双端 BOTH_FAIL 面为 0——混沌主线重启
   （R6-14）后该亚族须单独派发（Bukkit API 缺口非本轮双端报表覆盖面）。
