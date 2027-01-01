# Round 5 Agent 4 (SA-5.4) — 数据源台账统一 + version_details 回填

Task ID: R5-4
STATUS: DONE

名下文件：
- `scripts/assets_ledger.py`（新建，四模式：scan 缺省 / --check / --backfill-details / --srg-verify；
  --live-verify 现场复核 maven .sha1，含 3 次短退避重试——实测边缘缓存偶发 404）
- `data/assets_ledger.json`（112KB，195 条目全量台账）
- `data/version_details/**`（五宿主 + 1.19.2/1.20.1/1.21.6 共 8 文件：全部在位且校验通过，
  本次未改动任何文件——回填脚本幂等，防将来缺失）

## 1. 台账（scan 全量跑一次 + --check 复核）

- 扫描面：data/{mappings,external,component_pool,components,heavy_pool,version_details} +
  data/version_manifest{,_v2}.json + versions/（共 **195 文件 / 724,644,004 bytes / 来源 URL 可考 149**）。
- 类目：mappings 24 / external 12 / component_pool 66 / components 75 / heavy_pool 8 /
  version_details 8 / version_manifest 2。
- sha1 复核：**OK=136 / MISMATCH=0 / 无权威源=59**（无权威源=43 早期轮池文件无 slot +
  2 本地上传 zip + 4 R5-6 新 external 未落账 + 6 fabric tiny 无 pinned sha1 + 2 manifest +
  2 dropin 派生 jar）。
- 来源考据链：mappings/jar ← version_details downloads.url（piston-data，sha1 权威复核）；
  mcp_config ← maven.minecraftforge.net（4 zip 全部 --live-verify 实测 sha1 匹配）；
  池 jar ← round_v[34]_*.json 槽位（Modrinth sha1 + 项目页 URL；同名 + 跨池同 sha1 双通道）；
  external ← progress/round_4_agent_5.md §三坐标表；heavy ← local:// 自描述槽（raw 落账 sha1）。
- dropin 派生 jar（MITE/BTWMod4，components/）：槽位 sha1 记为 historicalSha1 快照
  （zip 重打包不稳定），不作完整性契约——避免每次抽取误报。
- `--check` 复核：195 文件零漂移 PASS（漂移注入实测：新增文件 → exit 2 命中）。

## 2. version_details 回填（dual-end dry-run WARN 消除）

- `--backfill-details`：五宿主 1.16.5/1.18.2/1.20.4/1.21.1/24w06a 从 data/version_manifest.json
  链（piston-meta /v1/packages/<sha1>/<id>.json）幂等回填；manifest 包 URL 内嵌 sha1 =
  content-addressed 权威锚。实测 8/8（含 1.19.2/1.20.1/1.21.6）全部 `ok-verified`。
- 勘验：五宿主文件实际已于 Jan 1 11:15 由 fetch_deps_and_assets.sh 落盘（任务书所述
  1.21.1.json 缺失 WARN 为历史状态）——本任务使其可复核/可重现。文件保留 piston 完整
  json（id/type/releaseTime/downloads sha1 为子集；javaVersion/libraries 消费面字段不动）。
- `dual_end_plan.py` dry-run 实测：**PASS，WARN=0**（无 version_details/mappings 告警）。

## 3. SRG 数据源全量核验（--srg-verify，清单入台账 srgChainData 节）

| 数据文件 | 状态 | bytes / 行数 | sha1 |
|---|---|---|---|
| mcp_config_1.16.5.zip（TSRG1） | OK（live sha1 ✓） | 777,652 / tsrg 65,287 行（m_ 35,526 / f_ 19,841） | a81464c6…ccf51 |
| mcp_config_1.18.2.zip（TSRG2） | OK（live ✓） | 1,513,918 / 180,995 行（m_ 42,102 / f_ 27,073 / f_-accessor 885）——**m_/f_ 与 R4-3 台账逐项一致** | ce7571bb…3bb4a |
| mcp_config_1.19.2.zip（TSRG2） | OK（live ✓） | 1,637,294 / 193,588 行（m_ 44,929 / f_ 28,897 / fa 1,491） | f825e1ca…35818 |
| mcp_config_1.20.1.zip（TSRG2） | OK（live ✓） | 1,740,711 / 212,139 行（m_ 48,575 / f_ 31,003 / fa 2,199） | c7d2938…a23f0 |
| {1.16.5,1.18.2,1.19.2,1.20.1}_client_mappings.txt | 4/4 OK | sha1 对 version_details 校验通过 | （台账逐条） |
| 五宿主 <H>_server_mappings.txt | 5/5 OK | 55,863 / 67,712 / 89,113 / 97,630 / 92,050 行 | （台账逐条） |

- **缺失清单：无**——SRG 链数据面（4 mod 版 tsrg+client_mappings + 5 宿主 official）
  全量在位且 sha1 复核通过，chainReady 4/4。
- 1.21.1/24w06a 无 _client_mappings.txt：宿主侧只用 server_mappings（hostMappings），
  两者均为 mojmap 运行时（srgEra=false），非缺口（仅记录）。

## REQUESTS

1. **24w06a SRG 数据源（MCPConfig 坐标，按要求落账）**：MCPConfig 官方无 24w06a 构建
   （maven.minecraftforge.net/de/oceanlabs/mcp/mcp_config/maven-metadata.xml 实测 245 版本、
   零 24w* 快照条目）。替代坐标 **NeoForm**（MCPConfig 后继）：
   `net.neoforged:neoform:24w06a-20240207.194656`
   @ `https://maven.neoforged.net/releases/net/neoforged/neoform/24w06a-20240207.194656/neoform-24w06a-20240207.194656.zip`
   （HTTP 200 实测）。注：24w06a 为 mojmap 运行时，srgEra=false，当前引擎不需其 SRG 链；
   若未来快照 mod 语料需建链，从该 zip 取 config/joined.tsrg。
2. **R5-6 落账衔接**：data/external 新增 CraftTweaker-forge-1.20.1-14.0.9 /
   CraftTweaker-neoforge-1.21.1-21.0.41 / cloth-config-1.20.1-forge-11.1.165 的坐标+sha1
   尚未落进度文件——台账已按 R4-5 REQUESTS 仓律重建坐标（sha1Ok=null 不臆造），
   请 R5-6 落账后把 `scripts/assets_ledger.py` EXTERNAL_SOURCES 表三行 sha1 字段补上。
3. **43 早期轮池文件 unattributed**（component_pool 31 + components 12：v1/v2 轮 manifest
   JSON 未持久化）+ fabric_intermediary ×6 无 pinned sha1：可选增强——--live-verify 扩
   fabric maven .sha1 端点；早期文件可经 Modrinth API（文件名+sha1→project）反查补 URL。
4. **建议**主 runner/CI 并入 `python3 scripts/assets_ledger.py --check`（漂移 exit 2）
   作为资产门禁。

纪律遵守：未用 git / 未跑真实游戏 / 未动 build.sh。
