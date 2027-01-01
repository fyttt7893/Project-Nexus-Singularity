# Round 7 Agent 16 (SA-7.16) — Task R7-16 ForgeSrgRemapper 三段并行改动整体回归（SA-6.5/6-6/6-8 合并后验证）

- STATUS: DONE
- 输入：progress/round_6_agent_{5,6,8}.md + R3-5 基线矩阵（/tmp/r3_5_matrix.json）
- 名下文件：src/nexus/translate/ForgeSrgRemapper.java —— **零改动**（回归未发现合并冲突，
  详见 §1 优先级核验；R6-5 的登记注释已在位，无回归修复需求）
- 会话级产物：/home/z/r7a16/{SelfTestR7A16.java, ProbeR7A16.java, r7_export_refs.py,
  nexus/translate/nsme/R7GapRescan.java, out/{refs.tsv, matrix_r7_*.json, gaps_r7_*.tsv}}
- 未跑真实游戏 / 未用 build.sh / 未动 git / 未干扰混沌（纪律遵守）。

## 1. 整体回归（三伪场景 + SelfTest/SrgGapReport 全量）

**回归矩阵**（单 JVM，JDK21，全部静态官方映射数据；证据行号全部现场 grep 复核）：

| 场景 | 关键断言（结果全 PASS） |
|---|---|
| A 1.20.4 直连 f_256750_（SA-6.5） | X1(1.20.4→1.20.4) 链 5672 类/40309 方法/24027 字段（=R6-5 X1 逐字）；owner 精确键/desc 全局键/名称全局键/classMap→clf 全中；X2(1.20.1→1.20.4) 跨版 → g/clf |
| B 24w06a 两段链 m_137492_（SA-6.6） | 1.20.1 链直连键 → a/g 且零 miss（D1-D3）；1.16.5 TSRG1 代际外 id 尾部两段链 → a/g（D4/D5）；owner obf(ac/cou)/desc mod-obf(Lacq;) 双候选 → a；desc 缺失→null、非 SRG 名不劫持、缺目录→null（B5-C3）；桥 srgMethodToMojmap[m_137492_]=makeDescriptionId、srgFieldToMojmap[f_256750_]=SEARCH；func_82737_E→X（D6 复证） |
| C 1.18.2 desc 变体（SA-6-8） | ad…Lyt;（宿主 obf 形态）→a；x…Lvk;（1.16.5 槽）→a；methodGlobalKeys 宿主 obf/mod obf/mojmap/SRG-id(C_5265_) 四形态全 →a；owner 精确键（net/minecraft/Util——勘误：Util 在 mojmap 为顶层包）→a |
| R4-3 record-accessor 守卫 | TagKey.f_203868_() 方法面 + 字段面 @1.21.1 → b（R3-5 的 114 条 RESOLVER_FORM_MISS 全解） |
| 合并优先级核验 | 桥在位与桥缺失（隔离目录 tsrg-only，P1a warn-once 降级）两环境直连键结果一致 + 零 miss → **两段链未压直连键**；⑤ accessor 在 ⑥ 两段链前生效 → **无合并冲突** |

- **SelfTestR7A16：36 pass / 0 fail**。勘误注记：初跑 5 FAIL 系本测试 owner 误用
  net/minecraft/util/Util（mojmap 实为 net.minecraft.Util，1.20.1 client L5346），
  探针坐实后修正；合并代码无缺陷。
- **SrgGapReport --selftest：15 checks PASS**（合并后检测器无破坏，桥缺失按设计 warn-once）。
- **编译**：全 src 树 7777 文件 javac 21 `-proc:none` exit 0（无 error，仅 deprecation note）。

## 2. SrgGapReport 全池复扫（SA-3-5 手法：/tmp/r3_5_scan.py 重扫 component_pool 66
+ heavy_pool 8 条目（.jar 实扫 72，2 个 .zip 非目标）；refs.tsv 重导出 47,556 条 SRG
+ 8,629 条 intermediary——与 R3-5 基线逐字同量（23 jar refs 列 0 偏差，含 declared 行
M/F 口径复现）；host=1.21.1；驱动 R7GapRescan（同包镜像 analyze，链候选集可配，
修正 SrgGapReport 硬编码 built 表缺 1.18.2/1.20.4 的口径缺陷，见 REQUESTS 2）

**新旧对照（产线链缺口成因总量，R3-5 基线 → R7-16 复扫）**：

| 成因 | R3-5 | R7-16 | Δ | 说明 |
|---|---|---|---|---|
| NO_TSRG_FOR_MOD_VERSION | 8256 | **136** | **−8120（−98.4%）** | create-1.18.2 8059→链 1.18.2（R4-3 tsrg 落位，产线 srgEra 真实可挂）；spark-1.20.4 61→链 1.20.4（R6-5 zip 落位，数据面；产线门见 REQUESTS 3）；余 136=1.12.2/1.10.2 世代（永无 tsrg，预期） |
| RESOLVER_FORM_MISS | 114 | **0** | **−114（−100%）** | record accessor 守卫（R4-3）+ ⑥ 尾部全量解决（Botania 16/Quark 23/AE2 21/create 26…全归零） |
| MOD_PROGUARD_MISS | 78 | 103 | +25 | create-1.18.2 转真链后内层成因显影 |
| HOST_CLASS_ABSENT | 8377 | 10307 | +1930 | 同上（create-1.18.2 专服无 client 类 1924，预期非行动面） |
| HOST_MEMBER_MISS | 3125 | 3906 | +781 | 同上（create-1.18.2 780 + spark 1；Top 仍为 ItemStack getTag 系 m_41783_/84/712_/782_ 等 → DataComponents 适配面） |
| FABRIC_ECO_SRG_COLD | 1140 | 1140 | 0 | 产线 fabric 冷桥门未变（池无 sidecar；R4-3 NexusKernel 门需 .nexus-meta） |
| 合计 | 21090 | 15592 | −5498 | |

- create-1.18.2 解析率 5330/8059=66.1%（@自身 1.18.2 链：classes=4059/methods=23166/
  fields=16767）；spark-1.10.58-forge 54/61=88.5%（1.20.4 链 5437/35878/22995）。
- 既有 1.20.1 链 jar 解析率普升（Botania 4493→4579、create-1.20.1 6426→6553 等，
  bestfit 诊断面 best 链部分移至 1.20.4）；产线 chainVer 选择零漂移（除 1.18.2/1.20.4
  两数据面落位翻转）。

## 3. R6-6 REQUEST「产线挂载回退」核实 → 未挂（CRITICAL）

- TinyRemapperIntegration.remapForgeSrgForHost **L386-390**：findTsrg(modVersion)==null
  （快照版 mod，如 24w06a 目标 jar）时仍直接 `return modJar`——R6-6 原案 8 行回退
  未实现；`crossVersionBridge`/`resolveSrgCrossVersion` 全 src **零生产调用方**
  （仅 ForgeSrgRemapper 内部回退 + 各代理 SelfTest）。
- 现产线可达面：已建链的 resolveMethod/resolveField ⑥ 级尾部（含懒建跨版桥，本回归
  B4-B12 实证）——即 tsrg 在位的 mod（含 1.18.2/1.20.4）生产全量受益；**两段链的主
  目标场景（无 tsrg 的快照版宿主/mod）仍 SelfTest-only**。

## REQUESTS

1. **CRITICAL（R6-6 REQUEST 1 复提，本任务核实坐实）**：TinyRemapperIntegration
   remapForgeSrgForHost 补 tsrg==null 回退——`<modVersion>_client_mappings.txt` 在位时
   改走 `ForgeSrgRemapper.crossVersionBridge(home/data/mappings, engine.hostMappings())`
   挂桥链（或 SRG 形引用走 resolveSrgCrossVersion）+ attachSrgChain；公开面
   crossVersionBridge/resolveSrgCrossVersion 已就绪可直接消费。注意 NexusKernel srgEra
   门（compareMc<1.20.2）与快照码形态需同步放行（R6-6 REQUEST 2）。
2. **SrgGapReport.analyze 链候选集硬编码过期**（{"1.16.5","1.19.2","1.20.1"}）：
   1.18.2/1.20.4 数据源落位后 chainVerOf 返回新版本而 built 表无链 → chain=null →
   全量误报 NO_TSRG（掩盖落位效果；本代理以 R7GapRescan 同包镜像修正口径复扫）。
   建议改为扫描 data/mappings 的 mcp_config_<ver>.zip 动态收集。非本代理名下文件。
3. **spark-1.20.4 产线门**（R6-5 REQUEST 2 复证）：复扫 chain=1.20.4 仅数据面效果；
   产线 srgEra=compareMc("1.20.4","1.20.2")<0=false 仍不挂链——生产消费需门放行。
4. **两段链 TSRG1 SRG 类名空间 owner 缺口**（B4x 实证）：ownerCandidates 四形态不含
   调用链 TSRG1 SRG 类名——net/minecraft/util/Util + 代际外 m_137492_ 现态 null
   （语料池 0 命中该组合，低优先）。修法：resolveViaCrossVersion* 增调用链
   modClassToMojmap 作第 5 候选（~3 行）。
5. **create-1.18.2 转链后新显影 HOST_MEMBER_MISS 780 条**（ItemStack getTag 系 Top）→
   R3-5 REQUEST 4 的 LegacyApiBridge/NxAdapters DataComponents 适配清单数据面扩至
   1.18.2 语料（明细 out/gaps_r7_full.tsv）。
