# R7-10 dual_end runner .nexus-meta sidecar 拷贝修复（R6-8 REQUEST#1 落地） (SA-7.10)

## STATUS: DONE

- 名下文件：scripts/dual_end_test_runner.sh（staging 段 + dry-run 段 + 头注释）。
  **master_test_runner_v8.sh 零改动**（排查结论见 §3；其现有 diff 全部为 SA-7.3 的
  R7-3 [5/8] 自毁早停，未触碰）。
- 输入：R6-8 REQUESTS + dual_end_test_runner.sh [1] staging 块（R6-10 依赖 stage
  逻辑原样保留，仅追加 sidecar 行，无回退）。

## 1. 修复内容（dual_end_test_runner.sh）

staging python 块（[1] 服务端段）对每个模组集 jar 与 [0b] 依赖 jar 同批拷
`<jar>.nexus-meta` 到 `$STAGE/{mods,plugins}/<jar>.nexus-meta`（内核 readSidecarVersion
只认 sibling，NexusKernel L1072-1083）：

- 探测顺序：源 jar 同目录 sibling → MOD_POOL_DIRS（dual_end_plan.py 同序：mods,
  plugins, data/components, data/component_pool, data/heavy_pool, dist/fixtures）
  → **nexus-quarantine**（内核 quarantine 把 sidecar 随 jar 一起搬入，NexusKernel
  L207-212 热修 #1b；当前混沌 JVM -Dnexus.home=ROOT 运行中已把 ROOT/mods 全部
  quarantine——sidecar 真身现只在 quarantine，68 个）。
- sha1 防错配：sidecar 自带 sha1 与源 jar 实测 sha1 不符 = 描述他版 jar → WARN 不拷。
- 候选去重（sibling 与池目录同路径不重复探测/告警）。
- stage 后断言：Mekanism `*.jar.nexus-meta` 落位（缺 → `FAIL sidecar-assert` +
  `<host> mekanism-sidecar-missing` 记 failures.txt，不中断宿主——同 BASE-VERSION
  证据账风格）。
- dry-run 段新增只读 sidecar 覆盖对账（`-- dry-run sidecar 覆盖: N 有 / M 缺` +
  逐缺 SIDECAR-MISS(sim) 行，与 staging 块探测逻辑同构）。

## 2. dry-run + staging 模拟实证（未启动任何游戏进程）

- `bash -n` 两脚本 PASS；`--dry-run --hosts 1.16.5,1.18.2` exit 0：
  `sidecar 覆盖: 16 有 / 1 缺`（缺 = balm 依赖 jar，见 REQUESTS）。
- staging 块逐字抽取实跑（plan.json → /tmp 临时 stage）：**16 jar + 16 sidecar
  落位**，含 `Mekanism-1.20.1-10.4.16.80.jar.nexus-meta`
  （`{"modVersion":"1.20.1",...,"sha1":"b7f12ae7..."}`）——readSidecarVersion
  sibling 命中 → findTsrg(1.20.1) → remapForgeSrgForHost+attachSrgChain 前置就位。
- 负面用例：sha1 不符 sidecar 拒拷 + WARN；sibling 优先于 quarantine（fakeroot
  实测 9.9.9 胜 8.8.8）；断言正/负路径（OK 1/1 / FAIL 0/1+记账）均实测。
- 旧 stage 复核：results/dual_end/work/1.21.1（修复前真跑）stage mods 0 sidecar、
  被 stage 内 quarantine 搬走的 4 jar 亦无 sidecar——与 R6-8 §4 根因吻合。

## 3. master_test_runner_v8.sh staging 排查（零改动结论）

master_v8 无独立 stage 目录：[1/8] fetch_round_v8.py 直接把 jar+sidecar 写入
ROOT/{mods,plugins}（L315/L352/L411），JVM 以 `-Dnexus.home=$ROOT` 直用
（L218）→ **staging 面无 sidecar 拷贝缺口**。唯二无 sidecar：nexus-verifier.jar
（L183 harness 拷贝，非模组，无需 SRG 链）+ balm 依赖（fetch DEPENDENCIES 段
不写 sidecar，见 REQUESTS#1）。

## 4. sidecar 对照表（当前快照；源 = 探测命中处，均为 sha1 实证匹配）

| jar（modset 16 槽） | sidecar 源 | modVersion | 判定 |
|---|---|---|---|
| Clumps-6.0.0.28.jar | nexus-quarantine/ | 1.16.5 | 有 |
| spark-1.10.37-forge.jar | nexus-quarantine/ | 1.19.2 | 有 |
| Clumps-forge-1.20.1-12.0.0.4.jar | nexus-quarantine/ | 1.20.1 | 有 |
| spark-1.10.58-forge.jar | nexus-quarantine/ | 1.20.4 | 有 |
| create-1.20.1-6.0.8.jar | nexus-quarantine/ | 1.20.1 | 有 |
| MITE-1.6.4-R196-dropin.jar | nexus-quarantine/ | 1.6.4 | 有 |
| BTWMod4-B0000003-dropin.jar | nexus-quarantine/ | 1.5.2 | 有 |
| PortalGun-1.10.2-6.0.1-fix-1.jar | nexus-quarantine/ | 1.10.2 | 有 |
| PortalGun-1.12.2-7.1.0.jar | nexus-quarantine/ | 1.12.2 | 有 |
| Morph-1.12.2-7.2.1.jar | nexus-quarantine/ | 1.12.2 | 有 |
| Morph-1.16.5-10.2.1.jar | nexus-quarantine/ | 1.16.5 | 有 |
| SRParasites-1.12.2v1.9.21.jar | nexus-quarantine/ | 1.12.2 | 有 |
| TConstruct-1.16.5-3.3.4.335.jar | nexus-quarantine/ | 1.16.5 | 有 |
| **Mekanism-1.20.1-10.4.16.80.jar** | nexus-quarantine/ | 1.20.1 | **有** |
| waystones-forge-1.20.1-14.1.21.jar | nexus-quarantine/ | 1.20.1 | 有 |
| jei-1.20.1-forge-15.75.0.244.jar | nexus-quarantine/ | 1.20.1 | 有 |
| balm-forge-1.20.1-7.3.44.jar (dep) | **无**（全池 0 命中） | — | **缺** |

池层 ls 实证：ROOT/mods、plugins = **空**（混沌 JVM 运行中 quarantine 全量）；
data/components、data/component_pool、data/heavy_pool、dist/fixtures = jar 有、
**sidecar 0**；nexus-quarantine = 71 jar + 68 sidecar（缺 3：balm×2 依赖 +
nexus-verifier harness jar）。fetch_round_v8.py 重跑会清空重灌 ROOT/{mods,plugins}
并重写 sidecar（sibling 探测即直接命中，无需 quarantine 兜底）。

## REQUESTS

1. **fetch_round_v8.py DEPENDENCIES 段补 sidecar**（非本人名下文件）：L374-395
   balm 依赖 jar 拷入 mods/ 但不写 `<jar>.nexus-meta`——master_v8 与 dual_end [0b]
   面的 balm（跨宿主 SRG 链）同缺。建议同槽位格式
   `{"modVersion": slot mc, "eco", "loader", "sha1"}`。
2. **sidecar 生成链归属**（答任务问）：sidecar 由 scripts/fetch_round*.py 写入
   （v8: L315/L352/L411，next-to-jar in ROOT/{mods,plugins}）；data/components
   等池目录从未生成。若派发希望池内 jar 也可带 sidecar，需另派 fetch 侧任务。
   备选：dual_end_plan 已知每槽 mc+sha1（plan.json modset 条目），未来可为缺
   sidecar 的 jar 生成——本任务按"只拷不造"纪律未实施。
3. **客户端面注记**：ClientHarness extras 传 ROOT 池路径（data/components 等，
   无 sidecar 同放）；当前客户端面无 SRG 链消费（grep ClientHarness 无
   sidecar 引用），如后续需要客户端 SRG 链，extras 应改传 staged 路径。
4. R6-8 REQUEST#3 复跑预期现在可验证：runner 修复后 Mekanism server @1.16.5/
   1.18.2 应过 m_137492_ NSME（sidecar 落位 + R6-8 §3 链路已证）；建议 R7 复跑
   派发引用本表。
5. 混沌面（-Dnexus.home=ROOT，运行中）不受本修复影响——其 mods 直读 + sidecar
   在位（quarantine 前）；两探测顺序互不干扰。
