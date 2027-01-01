# Round 6 Agent 5 (SA-6.5) — R6-5 mcp_config 1.20.4 补拉（dispatch_plan R6-6，create @1.20.4 f_256750_ 解锁）

- STATUS: DONE
- 输入：results/round6_dispatch_plan.md（R6-6 行：create @1.20.4 NSFE `clf.f_256750_`
  SRG_MEMBER 亚族，数据源缺口 mcp_config_1.20.4.zip 未拉）+
  progress/round_4_agent_3.md（R4-3 同型先例：fetch_srg_1182.sh 模式 + 落位约定）
- 名下文件：
  - `scripts/fetch_srg_1204.sh`（新建，独立脚本模式，幂等 SHA1 校验 + 静态断言内置）
  - `data/mappings/mcp_config_1.20.4.zip`（新数据产物）
  - `src/nexus/translate/ForgeSrgRemapper.java`（仅 R6-5 版本登记注释——加载逻辑
    findTsrg 为命名约定 mcp_config_<ver>.zip，实测零代码改动即自动命中）
  - `data/assets_ledger.json`（scan 重生成吸收新产物——否则 --check 报 NEW 退码 2）
- 未跑真实游戏 / 未用 build.sh / 未动 git（纪律遵守）。

## 1. 数据源记录（全部现场勘验）

- **MCPConfig 1.20.4 官方 zip**（Forge maven，maven-metadata.xml 现场解析 full
  version，非硬编码时间戳）：
  `https://maven.minecraftforge.net/de/oceanlabs/mcp/mcp_config/1.20.4-20231207.112700/mcp_config-1.20.4-20231207.112700.zip`
  （1.20.4 唯一 timestamped build）→
  `data/mappings/mcp_config_1.20.4.zip` — 1,872,980 bytes，
  sha1 `55d51be7dba2ea898d2213e4312f29f76a8788c6`（maven .sha1 端点权威复核一致）；
  内层 `config/joined.tsrg` 6,011,226 bytes / 224,400 行，头行 "tsrg2 obf srg id"
  （TSRG2）；m_ 方法行 50,945 / f_ 字段行 32,991 / **f_ record-accessor 方法行 1,625**
  （R4-3 同口径计数：1.18.2=425 / 1.19.2=726 / 1.20.1=1076 / **1.20.4=1625**）。
- **Mojang 1.20.4 client mappings**（链必需项）：勘验已在位（8,897,012 bytes，
  sha1 `be76ecc174ea25580bdc9bf335481a5192d9f3b7` = version_details/1.20.4.json
  downloads.client_mappings 权威值）——脚本复核不重拉。
- **勘验注记**：Forge maven 本次实测偶发瞬断（同一 URL 先 404 后 200）——脚本
  curl 全端点三退避重试（fetch_srg_1182.sh 无此，泛化时保留差异原因）。

## 2. 静态断言（f_256750_ 解锁）

- **tsrg 行级**：1.20.4 joined.tsrg 行 73480：`\tg f_256750_ 256750`，
  owner 类行 `clf net/minecraft/src/C_243506_ 243506`（clf = 1.20.4 obf
  CreativeModeTabs，client/server 同名；C_243506_ 与 1.20.1 相同——SRG id 256750
  跨版稳定，mojmap 名 = CreativeModeTabs.SEARCH，宿主 obf 'g'）。
- **链级（/home/z/r6a5_selftest/SelfTest.java，会话级，8 checks PASS）**：
  - X1 直连 1.20.4→1.20.4：chain classes=5672 / methods=40309 / fields=24027
    （对照 1.20.1 链量级）；f_256750_ 四键全中（fieldKeys owner 键 /
    fieldGlobalKeys desc 形态 `f_256750_Lnet/minecraft/resources/ResourceKey;` /
    fieldNameGlobal → 'g'；srgFieldToMojmap → SEARCH）。
  - X2 跨版 1.20.1→1.20.4（create @1.20.4 槽位形态）：f_256750_ → 1.20.4 宿主
    obf 'g'（owner 键 + nameGlobal 双 PASS）；类链 CreativeModeTabs → clf。
- **回归**：SrgGapReport --selftest 15 checks PASS（检测器无破坏）；
  assets_ledger --check 196 文件零漂移、--srg-verify 全量在位 sha1 复核通过。

## 3. ForgeSrgRemapper 版本登记（名下最小改动）

- findTsrg（TinyRemapperIntegration/SrgGapReport 镜像）纯命名约定
  `mcp_config_<ver>.zip` → 1.20.4 文件落位即自动命中，**零代码改动**；
  仅类头 R4-3 注释段后增 R6-5 登记段（数据源版本 + 行数 + f_256750_ 双版实证），
  编译 PASS（javac exit 0），与 SA-6.8 的 desc 变体段无接触。

## REQUESTS

1. **并入资产管线**（dispatch_plan R6-6 原案 + SA-5-4 台账）：
   - prepare_assets.py：MCP_CONFIG 增 `"1.20.4": "1.20.4-20231207.112700"`
     （原注释"1.20.4 为 mojmap 运行时（无 SRG 需要）"已被 R6-6 推翻——create
     @1.20.4 SRG_MEMBER 实证需 tsrg；1.20.4 本就在其 MOD_VERSIONS）；
   - assets_ledger.py：MCP_CONFIG_COORDS 增同键值（新 zip 现无 sourceUrl/sha1Expected
     台账元数据）+ SRG_MOD_VERSIONS 增 `"1.20.4"`（--srg-verify 覆盖面）；
   - fetch_deps_and_assets.sh 评估并入 fetch_srg_1204.sh（与 1182 同候）。
2. **消费面提示（R6-6/R6-7）**：NexusKernel Forge 分支 srgEra 门（modVersion<1.20.2）
   对 modVersion=1.20.4 的 jar 不走 remapForgeSrgForHost——NSFE 桥消费路径
   （SrgGapReport.chainFor / BridgeContext）不受此门限；跨版槽（mod=1.20.1 →
   host=1.20.4）链已实测可用，24w06a 宿主仍需 R6-7 两段链。
3. **台账启发式差异备忘**：assets_ledger inspect_zip 的 f_-accessor 计数含 "\t\t"
   lvt 元行（1.18.2 记 885 vs R4-3 口径 425）——同因 1.20.4 台账将记约 3.4k 级；
   两口径均确定性，如需统一归 SA-5-4。
