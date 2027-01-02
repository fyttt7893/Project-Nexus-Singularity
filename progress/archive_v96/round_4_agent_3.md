# Round 4 Agent 3 (SA-4.3) — R4-3 SRG 缺口数据源落地（R3-5 REQUESTS 前三项）

- STATUS: DONE
- 输入：progress/round_3_agent_5.md（缺口矩阵：NO_TSRG 8256 / RESOLVER_FORM_MISS 114 /
  FABRIC_ECO_SRG_COLD 1140）
- 名下文件：
  - `src/nexus/translate/ForgeSrgRemapper.java`（L4 record-accessor 桥：方法行守卫放行 +
    srgFieldToMojmap 表 + resolveMethod ⑤ 级回退 resolveRecordAccessor）
  - `src/nexus/core/NexusKernel.java`（仅 fabricLike SRG 冷桥判定扩展：preFabricRemap 捕获 +
    挂链分支 + jarHasSrgMemberRefs 常量池检测面及 3 个解析辅助）
  - `scripts/fetch_srg_1182.sh`（新建，幂等 SHA1 校验下载）
  - `data/mappings/`（mcp_config_1.18.2.zip + 1.18.2_client_mappings.txt 新数据产物）

## 1. 1.18.2 tsrg 落地（NO_TSRG 8256 条 → 0）

- URL 结构确证（maven-metadata.xml 现场解析，脚本不硬编码时间戳）：
  `https://maven.minecraftforge.net/de/oceanlabs/mcp/mcp_config/1.18.2-20220404.173914/mcp_config-1.18.2-20220404.173914.zip`
  （备选历史 build 1.18.2-20220228.144236）
- **勘验发现**：R3-5 REQUESTS 记 1.18.2_client_mappings.txt "已有 ✅" 系笔误——data/mappings/
  实际只有 1.18.2_server_mappings.txt；remapForgeSrgForHost 必需 `<ver>_client_mappings.txt`
  （专用服语料必需项），本代理一并补齐。
- 产物（SHA1 校验落位，findTsrg 候选 1 `mcp_config_<ver>.zip` 命中）：
  - `data/mappings/mcp_config_1.18.2.zip` — 1,513,918 bytes，
    sha1 `ce7571bb8b3367a0368e4b94f6a182e1b523bb4a`；内 config/joined.tsrg 4,755,548 bytes
    / 180,995 行，头行 "tsrg2 obf srg id"（TSRG2）；m_ 方法行 42,102 / f_ 字段行 27,073 /
    **f_ record-accessor 方法行 425**
  - `data/mappings/1.18.2_client_mappings.txt` — 6,716,693 bytes / 89,108 行，
    sha1 `a661c6a55a0600bd391bdbbd6827654c05b2109c`（piston-meta version_details 校验）
- 链构建实测（mod=1.18.2 client，host=1.21.1 server）：
  classes=4059 / methods=23166 / fields=16767（对照 1.20.1 链 5070/31831/21195——同为
  TSRG2 双段链量级，缺口 8,059 条 SRG 引用数据面修复）。
  create-1.18.2 最高频 id m_41619_（ItemStack.isEmpty，1321 次引用）已可解。

## 2. L4 record-accessor 桥（RESOLVER_FORM_MISS 114 条）

- **格式勘验修正**：TSRG2 record 组件并非 R3-5 猜测的"类行 component 条目/无方法行"——
  实测为普通字段行（`b f_203868_ 203868`）+ **同 id 的 accessor 方法行**
  （`b ()Lyt; f_203868_ 203885` = TagKey.location()，1.18.2 tsrg 行 12423；1.19.2/1.20.1
  同构 726/1076 行）。旧方法行守卫（func_/m_ only）把 f_ 方法行整类丢弃 = 114 条 miss 根因。
- 双层修复（ForgeSrgRemapper）：
  1. **主修复**：方法行守卫对 tsrg2 放行 f_/field_ 前缀（TSRG1 无 record，不放行）——
     方法键/全局键/名称全局键全量入表；
  2. **⑤ 级回退** `resolveRecordAccessor`：方法行缺失/build 期宿主未解的残余形态，
     srg 字段名 → srgFieldToMojmap 表（字段行 build 期逆译，与宿主可解析性无关）→
     组件 mojmap 名 = accessor 方法名（Java record 语义）→ ① 宿主 ProGuard accessor
     （memberKey(owner, component, argsOnly)）→ ② 宿主 record 字段 obf 名兜底
     （R3-5 原建议；TagKey 双版勘验 1.20.1/1.21.1 location 字段/方法 obf 同名 b）。
     严格 f_/field_ 前缀 + tsrg2 时代门控，对普通方法名零误伤。

## 3. fabricLike 冷桥（FABRIC_ECO_SRG_COLD 1140 条）

- NexusKernel buildLoader：fabricLike 分支（remapForHost 后）新增三重门判定——
  ① jar 引用面含 SRG 形成员名（`jarHasSrgMemberRefs`：常量池级 CONSTANT_Utf8 直读扫描，
  早退；仅 minecraftRefs 非空时进入）② sidecar modVersion 在位 ③ srgEra（<1.20.2）——
  命中时 `remapForgeSrgForHost`（SRG_CHAINS 唯一公开构建面）+ `attachSrgChain`。
  sidecar 查找用 remapForHost 前原始路径（产物在 nexus-remapped/ 无 sidecar）。
- 检测面实测：collective-1.20.1-9.8.jar=TRUE（857 个唯一 SRG 成员名，python 常量池
  复扫）；create-1.18.2=TRUE；appleskin-fabric（intermediary）/Literally-Nothing=FALSE。
- 冷桥暖化量化（CollectiveProbe）：collective 857 个 SRG 成员名在 1.20.1 链上名称级
  可解 **651/857 = 76.0%**（修复前 0%——链永不挂载）；其余 24% 为 HOST_MEMBER_MISS
  类跨版语义变更（R3-5 已归因，属适配器面）。

## 4. 验证

- 编译（`/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -cp "lib/*" -sourcepath src
  -d /tmp/r4a3 <文件>`）：ForgeSrgRemapper.java / NexusKernel.java / TranslationEngine +
  TinyRemapperIntegration + nsme 包 + ObfuscationReflectionHelper 全部 PASS（exit 0）。
- **SelfTest 16 checks PASS**（/home/z/r4a3_selftest/SelfTest.java，会话级）：
  A1/A1b 1.18.2 链规模 + f_ 方法行真入方法键（>100 行，含 f_203868_）；
  A2 m_41619_ 可解；A3/A4 TagKey.f_203868_ 方法/字段 → b；B1/B2 1.20.1 链 Botania
  TagKey.f_203868_()→b、DimensionType.f_63857_()→i（1.21.1 ultraWarm）；
  C1 合成链（仅字段行无方法行）L4 回退 → b；C2 TSRG1 时代门控 → null；
  C3 mojmap 名不被劫持；D1-D5 检测面四 jar + sidecar 读取。
- 回归：SrgGapReport --selftest **15 checks PASS**（未破坏 SA-3.5 检测器）。
- 未跑真实游戏 / 未用 build.sh / 未动 git（纪律遵守）。

## REQUESTS

1. **脚本并入**：建议主代理把 fetch_srg_1182.sh 并入资产管线——prepare_assets.py 的
   MCP_CONFIG dict 增 `"1.18.2": "1.18.2-20220404.173914"`，且 1.18.2 需入
   MOD_VERSIONS（client_mappings 抓取面——本次勘验其原清单漏 1.18.2）。
2. **fabric jij**：fabricLike SRG 冷桥未对 META-INF/jars 内嵌库做 SRG 重映射
   （Forge 分支有 jarJar 循环，fabric 分支按最小改动保持）——collective 类 jar 若含
   jij 内 SRG 引用需扩展循环。
3. **HOST_MEMBER_MISS 3125 条**（ItemStack.getTag 系等跨版语义变更）仍待
   NxAdapters/LegacyApiBridge 适配清单（继承 R3-5 REQUEST #4，明细 /tmp/r3_5_gaps.tsv
   已失，需重扫或 SA-3.5 归档）。
4. **1.12.2/1.10.2 链**（147 条 NO_TSRG）：MCP 9.42 CSV 历史格式，建议单列评估
   （继承 R3-5 REQUEST #1 后半）。
5. **spark-1.20.4**（61 条 NO_TSRG，srgEra=false 永不建链）：1.20.4 为 mojmap 运行时，
   其 68 条 srg 形引用为跨版残留——建议 SrgGapReport 增设不可行动标注，避免误计入
   可修复缺口。
