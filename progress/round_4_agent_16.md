# SA-4.16 Round 4 — 整合包 runner 单包冒烟（fabulously-optimized）

- 代理：SA-4.16（Round 4）
- 拥有文件（仅改这一份）：`scripts/modpack_test_runner.sh`（1651 → 1682 行，v10.1 → v10.2）
- JDK：`/home/z/my-project/tools/jdk21`（本次零 Java 改动；dry-run/preflight 均 0 JVM，javac 不适用）
- 未做任何 git 操作；未启动真实游戏（只跑 `--preflight` 与 `--dry-run`，真跑/`--legacy-fetch` 未触碰）。
- 混沌主线隔离：只写 `results/modpack/round_1.json`、`results/modpack.lock`、`/tmp/nexus_modpack/<stamp>/`；
  `results/master_v8*` 未被读写（mtime 仍为 04:55），`scripts/master_test_runner_v8.sh` 与本 runner 无共享路径/锁
  （已 rg 核对：master_v8 不引用 `nexus_modpack` / `results/modpack`）。

## STATUS

DONE — preflight **PASS**（items=6 missing=0，exit 0）；单包 dry-run（`--dry-run --limit 1 --mods-dir
modpacks/fabulously-optimized/mods`）**exit 0**，`results/modpack/round_1.json` 结构断言通过
（8 键齐全/类型正确/verdict=PASS/slots=[SLOT-0001]/mode=dry-run），`MODPACK-SUMMARY` 行出现在 stdout
且为 `summary.txt` 末行（rounds=1 round_failed=0 functional=1 failed=0）。附带发现并修复 1 处可用性缺口
（清单为空时未给出单包冒烟命令，纯提示、0 行为变更），`bash -n` 通过。

## RUN

### [1] preflight（只读，0 进程）

```
cd /home/z/my-project/nexus-main && JDK=/home/z/my-project/tools/jdk21 \
  bash scripts/modpack_test_runner.sh --preflight 1.21.1
=== PREFLIGHT modpack_test_runner v10.2 (host=1.21.1) — 只读资产检查，不启动任何进程 ===
[PREFLIGHT] OK      modpacks/manifest.json
[PREFLIGHT] OK      modpacks/fabulously-optimized — mods/ 43 jars
[PREFLIGHT] OK      modpacks/create-aeronautics — file create-aeronautics-bundled-1.21.1-1.3.3.jar
[PREFLIGHT] OK      modpacks/the-pixelmon-modpack — mods/ 14 jars
[PREFLIGHT] INFO    modpacks/ 语料 — unavailable-on-modrinth 13 个（不参与判据）
[PREFLIGHT] OK      versions/1.21.1/server-1.21.1.jar — 51627615 字节
[PREFLIGHT] OK      dist/nexus-loader.jar — 3649751 字节 + dist/lib/*.jar ×31
PREFLIGHT-PASS items=6 missing=0 host=1.21.1
→ exit 0
```

（首次以 v10.1 原样跑过一遍，输出逐行相同，仅 banner 版本号不同；改后复跑确认 PASS 不受影响。）

### [2] 单包 dry-run（fabulously-optimized，0 JVM）

usage 确认：默认输入是 `upload/` 的 `*.7z.001` 分卷；已解包整合包走 `--mods-dir <path>`（方案 A）。
裸跑 `--dry-run --limit 1` 在本仓必然「清单为空」exit 2（upload/ 无分卷、无顶层单模组 jar，且无 7z/py7zr），
故单包冒烟等价参数为 `--mods-dir modpacks/fabulously-optimized/mods`：

```
JDK=/home/z/my-project/tools/jdk21 bash scripts/modpack_test_runner.sh \
  --dry-run --limit 1 --mods-dir modpacks/fabulously-optimized/mods
[INFO] per-round 结果目录: …/results/modpack（上一轮 round_*.json 已清理）
=== NEXUS MODPACK TEST RUNNER v10.2 (host=1.20.1 mode=dry-run slots-j=1) ===
[INFO] --mods-dir 模式: 递归清点 modpacks/fabulously-optimized/mods
[INFO] 清单: 43 个模组条目, 0 个 sha8 重复项 → /tmp/nexus_modpack/20270102_074246/manifest.csv
=== 槽位计划表 … slots=43 waves=43 (-j 1) ===        # SLOT-0001..SLOT-0043 全 <src:mods-dir>（单包隔离，无 standalone 混入）
[INFO] 选择过滤（--limit 1）: 选中 1/43 槽位（原编号 SLOT-0001..SLOT-0001）
[INFO] dry-run: 槽位仅占位排队（echo），不启动任何 JVM
[INFO] wave 1/43: 占位排队 slot#1..#1（dry-run, 无 JVM）
[INFO] round_1.json → …/results/modpack/round_1.json（verdict=PASS functional=1 failed=0 0s）
[MODPACK-SLOT] modpacks/fabulously-optimized/mods/BetterGrassify-1.8.8+fabric.26.3.jar queued
=== FAILED 归纳 (top 10) | 槽位失败 0/1（预期FAILED:缺依赖 0 / NO-ENTRYPOINT 0 / 需修复 0） ===
--- 退出码统计 ---   rc=0 ×1
=== RUN SUMMARY ===
mode=dry-run host=1.20.1 extractor=none jobs=1
volumes=0(not-extracted) mods-dir=modpacks/fabulously-optimized/mods
manifest_entries=43 duplicates=0 slots=43 waves=43
dry_run_jvm_started=0（本轮基础设施建设；真实测试由主代理统一调度）
stamp_dir=/tmp/nexus_modpack/20270102_074246
MODPACK-SUMMARY mode=dry-run rounds=1 round_failed=0 functional=1 failed=0 elapsed=6s rounds_dir=/home/z/my-project/nexus-main/results/modpack
[INFO] 完成: 结果目录 /tmp/nexus_modpack/20270102_074246（LATEST 指针已更新）
→ exit 0
```

### [3] 断言（python3 结构校验 + 进程/隔离核查）

```
results/modpack/round_1.json =
{"round": 1, "verdict": "PASS", "functional": 1, "failed": 0, "elapsed_s": 0,
 "mode": "dry-run", "slots": ["SLOT-0001"], "stamp_dir": "/tmp/nexus_modpack/20270102_074246"}
ASSERT round_1.json: OK   # round/verdict/functional/failed/elapsed_s/mode/slots/stamp_dir 8 键 + 类型 + PASS + slots 长度 = functional+failed
ASSERT summary.txt 末行: MODPACK-SUMMARY mode=dry-run rounds=1 round_failed=0 functional=1 failed=0 …
slots/SLOT-0001.rc = 0 ；slots/SLOT-0001.out = "[MODPACK-SLOT] … queued"
ps 核查: 无 nexus.load.ClientHarness 进程（dry-run 0 JVM）；master_v8 的 server JVM（pid 6297）为混沌主线所有，未触碰
```

### [4] 附加 dry-run 探针（均 0 JVM，均 PASS）

| 命令 | 结果 |
|---|---|
| `--dry-run --mods-dir modpacks/fabulously-optimized/mods -j 2 --limit 3` | rounds=2（round_1 slots=[0001,0002]、round_2 slots=[0003]），exit 0，两份 JSON 结构合法 |
| `--dry-run --limit 1 --mods-dir "/tmp/nexus_modpack_path test/mods"`（路径含空格） | exit 0，`[MODPACK-SLOT]` 路径完整未拆词 |
| `--bogus` / `--dry-run --limit abc` / `--mods-dir /nonexistent/dir` | 均 exit 1 + 明确中文错误（参数校验正确） |
| 从 `/tmp` 调 `--preflight 1.21.1` | PASS（入口先 cd 仓库根，cwd 无关） |

探针后已复跑 [2] 的规范单包命令，`results/modpack/round_1.json` 为最终单轮产物。

## CHANGES

### `scripts/modpack_test_runner.sh`（v10.1 → v10.2；`bash -n` OK，1682 行）

| 位置 | 变更 |
|---|---|
| L2 / 新增 L4–12 | 版本号 v10.2 + 变更日志（SA-4.16 归因、冒烟验证记录） |
| 新增 L246–264 `print_modpack_dir_hints()` | 枚举 `modpacks/*/mods`（`mods/*.jar` ≥1）并打印可复制的 `--dry-run --limit 1 --mods-dir modpacks/<slug>/mods`（含 jar 数注释）；无命中静默返回 |
| L1521–1528（原 L1492–1496） | 清单为空分支：`[ -n "$MODS_DIR" ] \|\| print_degraded_notice` 改为 `if [ -z "$MODS_DIR" ]; then print_degraded_notice; print_modpack_dir_hints; fi` |
| L1157 / L1458 | PREFLIGHT 与主流程 banner 版本号 v10.1 → v10.2 |

缺陷性质与设计说明：

1. **发现**：本仓整合包语料在 `modpacks/<slug>/mods`（preflight [2] 亦以此判资产），而 runner 主流程默认只扫
   `upload/` 分卷；裸跑 `--dry-run --limit 1` 得到 exit 2「清单为空」+ DEGRADED 通知，但通知只给
   `--mods-dir <path>` 占位，不告诉调用者语料在哪 → 单包冒烟需要读源码才能拼出参数。
2. **修复边界**：纯提示。不改清单来源、不改预检、不改退出码（仍 exit 2）、不改 `round_*.json` /
   `MODPACK-SUMMARY` 契约；dry-run 仍 0 JVM。未做「自动回退到 modpacks/」这类行为变更——那会让
   「跑哪份语料」变得隐式，与 fail-closed 语义冲突，且超出冒烟范围。
3. **判据同源**：提示条件 = `modpacks/<slug>/mods` 下 `*.jar` ≥1，与 preflight [2] 的
   `pack_asset_status()` 第一优先级一致（create-aeronautics 无 mods/ 故不列出，其资产是单文件 jar，需放入目录后再 `--mods-dir`）。
4. 改后实测：裸跑 `--dry-run --limit 1` 在 DEGRADED 通知后新增
   `[INFO] 检测到已解包整合包语料…` + 两行命令（fabulously-optimized 43 jars / the-pixelmon-modpack 14 jars），exit 仍为 2。
5. 未发现参数解析/路径的硬缺陷：`--`/位置参数、数值校验、相对 `--mods-dir`（仓库根相对，入口先 cd）、含空格路径、
   多轮 per-round 写盘均验证正常，故除上述提示外未改动其他逻辑。

## REQUESTS

- 主代理：真跑单包前请注意 fabulously-optimized 的 manifest `game_versions` 为 **26.4.1**（fabric），与 preflight
  host=1.21.1 不匹配；runner 的 dry-run 不校验「包 ↔ 宿主版本」兼容性。建议真跑选 host 与包版本一致的
  the-pixelmon-modpack（1.21.1 / neoforge，mods/ 14 jars）或 create-aeronautics（1.21.1），FO 留待对应宿主就绪。
- 可选（非本代理文件）：`scripts/fetch_modpack.py` 重建语料后，可考虑在 manifest 里为每个 pack 写一行
  `smoke_cmd`（即本 runner 的 `--dry-run --limit 1 --mods-dir …`），让上层调度无需再读 runner 源码。
- 本次未跑 `--legacy-fetch` / 真跑模式（任务禁止启动真实游戏）；`--clean` 亦未执行（/tmp/nexus_modpack 历史目录保留）。
