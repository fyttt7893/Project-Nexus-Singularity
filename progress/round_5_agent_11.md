# SA-5.11 Round 5 — dual_end 全宿主复测准备（资产 + 脚本预检，未启动游戏）

## STATUS
DONE — 5 宿主 real_client 资产预检 5/5 PASS；dry-run 5 次（每宿主一次）+ 全宿主一次均 rc=0 且
`REAL-CLIENT-GUI: DRYRUN` 行版本与宿主一一对应；修正 2 个脚本问题（runner 版本解析段漂移、
GUI 脚本 PASS 文案硬编码 fof）；`bash -n` / `gate_literals --check` / `code_review [8/8]` /
`test_dual_judge.py` 全绿。未启动真实游戏、无 git 操作。

## PREFLIGHT（5 宿主，只读探测；`/tmp/sa5_11/dryrun2_<host>.log` 为 dry-run 全量日志）

| host | classpath.txt | launch.properties | assetIndex（=version_details） | 索引 sha1 | 资源对象 | natives | EXPECTED_OBF | 版本化 refmap（dist jar） | dry-run DRYRUN 行 |
|---|---|---|---|---|---|---|---|---|---|
| 1.16.5 | 50 条 / 缺 0 | version=1.16.5 java=8 | `1.16` MATCH | OK | 2615 / 缺 0 / 尺寸错 0 | 24 文件 | `doy` | `nexus-title-mojmap-1.16.5.refmap.json` OK | `version=1.16.5 host=1.16.5 资产就位` rc=0 |
| 1.18.2 | 53 / 0 | version=1.18.2 java=17 | `1.18` MATCH | OK | 3071 / 0 / 0 | 24 | `eeb` | `…-1.18.2.refmap.json` OK | `version=1.18.2 host=1.18.2 资产就位` rc=0 |
| 1.20.4 | 53 / 0 | version=1.20.4 java=17 | `12` MATCH | OK | 3813 / 0 / 0 | **0**（见 REQUESTS-2） | `fdg` | `…-1.20.4.refmap.json` OK | `version=1.20.4 host=1.20.4 资产就位` rc=0 |
| 1.21.1 | 57 / 0 | version=1.21.1 java=21 | `17` MATCH | OK | 3913 / 0 / 0 | **0**（见 REQUESTS-2） | `fof` | `…-1.21.1.refmap.json` OK | `version=1.21.1 host=1.21.1 资产就位` rc=0 |
| 24w06a | 56 / 0 | version=24w06a java=17 | `13` MATCH | OK | 3842 / 0 / 0 | 24 | `fhk` | `…-24w06a.refmap.json` OK | `version=24w06a host=24w06a 资产就位` rc=0 |

- 五宿主 `assetsDir` 同指 `real_client/assets`；`indexes/{1.16,1.18,12,17,13}.json` 齐全且 sha1 与
  `data/version_details/<host>.json` 的 `assetIndex.sha1` 一致；对象按内容寻址全部在位且尺寸正确。
- 版本解析链（真实客户端）实证：5 个 client jar 内嵌 `version.json` 的 `id` 均等于宿主名
  （VersionDetector L4 首选通道）→ `TitleScreenConfigPlugin` refmap 名 `nexus-title-mojmap-<id>.refmap.json`
  对 24w06a 精确命中（`24w06a`，无 `1.20.5-alpha.` 之类前缀）→ `titlescreen.properties`
  `24w06a.init=aO_` / `target=fhk`；`runtime_mappings.tiny` 五个 `# version` 块均含
  TitleScreen→obf 类行（doy/eeb/fdg/fof/fhk）与 init 行（b/b/aN_/aT_/aO_）。
- 1.16.5 EXPECTED_OBF 解析实证 `doy`（非 fof 回退）；修正前基线 dry-run 五次均误报
  `version=1.20.4`（见 CHANGES-1）。
- 旁证：另一代理今日独立跑 `real_client_gui_test.sh --version 1.20.4`（results/real_gui_1204）
  PASS（proof=1 / shot 524,651 B / mixinAppliedFoF=1 即 "Mixin applied to fdg" 命中 / crash 0），
  说明 EXPECTED_OBF 按版本机制在真实 1.20.4 客户端上已实证有效。

## CHANGES
### scripts/dual_end_test_runner.sh（仅 [0c] / [2b-A] 版本解析段 + dry-run 打印 + 头部对应注释）
1. **[0c] 两文件同检**：新增 `real_client_assets_ready <v>`（`classpath.txt` **与** `launch.properties`），
   `[0c]` 回退判定改用该函数。原因：子脚本对缺 classpath.txt 退 2（资产缺失），但对
   launch.properties 缺失/不全走 `fail` 退 1（FAILED）——原只探 classpath.txt 会把"资产未就位"
   误报成"注入失败"。回退消息同步改为 `{classpath.txt,launch.properties} 不全`。
2. **dry-run 按宿主逐行打印**：原先只打 `[0c]` 的 `$CLIENT_HOST`（缺省 1.20.4）一行，`--hosts 1.16.5`
   也报 `version=1.20.4`，与真实执行 `[2b-A]`（宿主资产就位即用 `<HOST>`）不一致。现与 `[2b-A]`
   同口径逐宿主打印：`REAL-CLIENT-GUI: DRYRUN (version=<v> host=<h> 资产就位; 真实客户端未启动)`
   或 `… 资产缺失 real_client/<v>/{classpath.txt,launch.properties}; 真实执行前需: python3 scripts/fetch_real_client.py --version <v>`。
3. **[2b-A] 每宿主从 `[0c]` 回退值起算**（`REAL_GUI_VERSION_FALLBACK`），不再继承上一宿主的
   解析结果（原逻辑：宿主 A 就位、宿主 B 缺失时会静默沿用 A 的版本）；判定复用同一函数。
4. 头部 [0c] 说明注释同步（行数不变，`usage()` 的 `sed -n '2,58p'` 范围无需调整）。

### scripts/real_client_gui_test.sh（仅版本相关文案/解析）
1. **PASS 文案去硬编码 fof（SA-4.11 REQUEST #2）**：`REAL-CLIENT-GUI: PASS (version=<v>
   proof+screenshot+mixin-applied-to-<EXPECTED_OBF>, no crash)`；FAIL 文案
   `Mixin applied to <EXPECTED_OBF> evidence missing (version=<v>)`；摘要行
   `mixinAppliedObf=<n>(obf=<EXPECTED_OBF>)`。JSON 键 `mixinAppliedFoF` **保持不变**
   （`dual_end_judge.py real_client_gui_assert` 按此键读取，已加注释说明）。
2. **EXPECTED_OBF 解析加固**：`VERSION` 中的 `.` 按字面转义（1.16.5 等三段式版本不再被当正则通配；
   负例 `1x16x5` 验证不命中）；映射缺失回退 fof 时打 WARN（原静默回退）。五版本实测
   doy/eeb/fdg/fof/fhk。
3. 织入证据标记 `MIXIN_MARKER="Mixin applied to $EXPECTED_OBF"`，1.21.1 分支保留契约整串
   `'Mixin applied to fof'`（R2-11 门禁 `gate_literals.sh LIT_MIXIN_APPLIED_FOF` 与
   `code_review.sh [8/8] G2` 要求该字面量在断言方脚本逐字出现；门禁文件非本代理名下，未改）。
4. 头部/行内注释中的 `TitleScreen(fof)` 改为版本中性表述。

### 验证
- `bash -n` 两脚本 OK；`bash scripts/gate_literals.sh --check` → OK（43 literals, anchors=6）；
  `bash scripts/code_review.sh` 的 `[8/8]` G1/G2/G3 PASS（脚本整体 FAIL 为既有 [1/8] LITERAL_BODY=3 /
  [3/8] / [7/8] / [9] Java 侧门禁，与本次改动无关）；`python3 scripts/test_dual_judge.py` 60 tests OK。
- dry-run：`--dry-run --hosts <h>` ×5 → rc=0，DRYRUN 行版本 = 宿主；`--dry-run`（全 5 宿主）→ 5 行逐一对应。
- 回退路径用伪资产树模拟（不动真实资产）：仅 1.21.1 就位 → `[0c]` 回退 1.21.1 且各行 version=1.21.1；
  1.20.4 仅 classpath.txt → 视为不全（回退）；全无 → 各行 `资产缺失` + fetch 提示。
- `real_client_gui_test.sh --version 9.9.9` → 退 2，未启动 Xvfb/java（资产门禁先于一切进程）。
- 副作用：dry-run 按其既定行为重写了 `results/dual_end/plan.json` 与 `stage_deps.json`
  （终态 = 全 5 宿主 × 16 槽，与主代理即将执行的真实运行一致）。

## REQUESTS
1. **1.16.5 宿主 Java 版本风险（沿用 SA-4.11 REQUESTS-1，仍开放）**：version json 声明 `javaVersion=8`，
   沙箱只有 `jdk21`；若 1.16.5 轮真实客户端出现非 NexusLoader 侧崩溃，建议单独传 `JDK=`/`DUAL_END_JDK=`
   或判定时区分宿主自身兼容性问题，而非判注入失败。
2. **1.20.4 / 1.21.1 的 `real_client/<h>/natives/` 为空（既有状态）**：LWJGL 3.3.2 对
   `org.lwjgl.librarypath` 指向空目录会回退到 classpath `*-natives-linux.jar` 自解压（今日 1.20.4
   真实 GUI PASS 已实证），不阻断；如需补齐可幂等重跑 `python3 scripts/fetch_real_client.py --version 1.20.4`
   （及 1.21.1），非必需。
3. **门禁字面量契约泛化（非本代理文件）**：`gate_literals.{sh,py}` 的 `MIXIN_APPLIED_FOF` 与
   `code_review.sh` G2 仍锚定 fof 整串；当前通过 1.21.1 显式分支满足。若后续希望契约改为
   "前缀 `Mixin applied to ` + 按版本派生"，需同步修改这三个门禁文件及其 ANCHORS。
4. **dry-run 输出格式变化**：`REAL-CLIENT-GUI: DRYRUN` 行新增 `host=` 字段且每宿主一行（原仅一行）。
   仓库内无脚本 grep `DRYRUN`，仅人工/日志消费；若外部看板按旧格式解析请同步。
5. `code_review.sh` 整体 FAIL（LITERAL_BODY=3 / coverage_checker / stub_eraser）为既有问题，建议对应
   文件责任人处理；与 dual_end 预检无关。
