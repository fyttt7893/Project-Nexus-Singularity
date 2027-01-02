# SA-2.13 Round 2 — modpack_test_runner.sh 资产预检与下一轮真跑准备

## STATUS
DONE — 新增 `--preflight` 只读资产预检模式 + 真跑模式启动前自动预检（缺失即 exit 2 并打印重建命令）；头部注释更新为 v10.1。`bash -n` 通过；`--preflight` 实测运行（0 进程启动）：**PREFLIGHT-FAIL items=6 missing=4 → exit 2**（当前环境资产被清除，符合预期）。dry-run 语义不变（不预检、rc 恒 0）。未启动任何游戏/JVM/服务端进程，无 git 操作，仅修改 `scripts/modpack_test_runner.sh`。

## CHANGES（仅 scripts/modpack_test_runner.sh）

1. 头部注释：版本 v10.0 → v10.1，新增「v10.1 变更（Round 2，SA-2.13）」说明段（预检项、退出码、自动预检时机、dry-run 豁免）；用法区新增两行 `--preflight` 示例。
2. 全局：`PREFLIGHT=0`（模式开关）、`PREFLIGHT_MISSING` / `PREFLIGHT_ITEMS`（判据计数）；`parse_args` 新增 `--preflight`（与其他运行模式互斥，优先退出；位置参数 host 仍生效于 [3] 检查）。
3. 新增「资产预检（v10.1，SA-2.13）」节（`preflight_line` / `print_rebuild_hints` / `pack_asset_status` / `run_preflight`），检查项：
   - [1] `modpacks/manifest.json`（存在性；无 python3 解析或 JSON 损坏另计 1 项 MISSING）；
   - [2] 各整合包资产：manifest 中 `status=downloaded` 的包逐项检查——`modpacks/<slug>/mods/*.jar ≥1`（OK，报 jar 数）或 manifest `file` 字段所指包文件（fetch_modpack.py 布局 `modpacks/<slug>/<file>`）或 slug 目录下任意 `*.mrpack`（兜底）；均无 → MISSING。`unavailable-on-modrinth` 包仅打印 INFO 计数行、不参与判据；manifest 存在但 downloaded=0 → 额外 1 项 MISSING（语料空壳判据）；
   - [3] `versions/<host>/server-<host>.jar`（host=位置参数，缺省 1.20.1；MISSING 时列出可用宿主目录）；
   - [4] `dist/nexus-loader.jar`（OK 时附字节数 + `dist/lib/*.jar` 计数）。
   - 末行 `PREFLIGHT-PASS items=N missing=0` 或 `PREFLIGHT-FAIL items=N missing=M`；FAIL 追加重建命令：`python3 scripts/fetch_modpack.py --budget 3500 --count 16` / `bash scripts/fetch_deps_and_assets.sh --only host,mods` / `bash scripts/build.sh`。
4. 入口接线：
   - `--preflight` 分支位于 `cd 仓库根` 之后、flock 之前 → 不建锁、不建时间戳目录、不清理 `round_*.json`、不启动任何进程；exit 0（PASS）/ 2（FAIL）。
   - 自动预检：单实例锁内、`rm -f round_*.json` 之前，`[ "$DRY_RUN" -eq 0 ] || [ "$LEGACY_FETCH" -eq 1 ]` 时调用同一 `run_preflight`；失败 → `[ERROR] 真跑前置预检失败（missing=N）→ exit 2` + 重建命令（预检失败不破坏上一轮 per-round 结果）。dry-run 不预检（0 JVM 占位、rc 恒 0 语义不变）。
5. `main()` banner 版本号同步 v10.1。

## COMPILE
```
cd /home/z/my-project/nexus-main && bash -n scripts/modpack_test_runner.sh
```
结果：`BASH-N OK`（无语法错误）。附加：`--help` 渲染验证通过（usage 区含 2 行 --preflight 示例）。

## RUN（preflight 实测，0 进程启动）

1. `bash scripts/modpack_test_runner.sh --preflight`（缺省 host=1.20.1）→ **EXIT=2**：
```
=== PREFLIGHT modpack_test_runner v10.1 (host=1.20.1) — 只读资产检查，不启动任何进程 ===
[PREFLIGHT] OK      modpacks/manifest.json
[PREFLIGHT] MISSING modpacks/fabulously-optimized — 无 mods/*.jar、无 Fabulously.Optimized-v16.1.0-alpha.3.mrpack、无 *.mrpack
[PREFLIGHT] MISSING modpacks/create-aeronautics — 无 mods/*.jar、无 create-aeronautics-bundled-1.21.1-1.3.3.jar、无 *.mrpack
[PREFLIGHT] MISSING modpacks/the-pixelmon-modpack — 无 mods/*.jar、无 The Pixelmon Modpack 9.4.6.mrpack、无 *.mrpack
[PREFLIGHT] INFO    modpacks/ 语料 — unavailable-on-modrinth 13 个（不参与判据）
[PREFLIGHT] MISSING versions/1.20.1/server-1.20.1.jar — host=1.20.1；现有宿主目录: 24w06a 1.18.2 1.20.4 1.21.1 1.16.5
[PREFLIGHT] OK      dist/nexus-loader.jar — 3519439 字节 + dist/lib/*.jar ×31
PREFLIGHT-FAIL items=6 missing=4 host=1.20.1
[PREFLIGHT] 重建命令（按缺失项补齐后重跑；均幂等可反复执行）：
  python3 scripts/fetch_modpack.py --budget 3500 --count 16     # [1][2] modpacks 语料（manifest + mrpack + mods/）
  bash scripts/fetch_deps_and_assets.sh --only host,mods        # [3] 宿主 server jar（+ mods 语料）
  bash scripts/build.sh                                          # [4] dist/nexus-loader.jar
```
2. `bash scripts/modpack_test_runner.sh --preflight 1.21.1` → EXIT=2，missing=3（server-1.21.1.jar 存在 → OK；仅 3 个整合包资产缺失）。
3. 真跑自动预检：`bash scripts/modpack_test_runner.sh --limit 1` → 打印同一预检清单后 `[ERROR] 真跑前置预检失败（missing=4）→ exit 2`，**EXIT=2**；未打印主流程 banner、未创建 /tmp/nexus_modpack 时间戳目录、未启动任何 JVM（ps 无 ClientHarness）。
4. dry-run 豁免验证：`bash scripts/modpack_test_runner.sh --dry-run` 输出中 PREFLIGHT 行数 = 0（不预检，既有语义不变）。
5. 副作用核查：`--preflight` 运行前后 `results/modpack/round_*.json` 与 `/tmp/nexus_modpack` 均无变化（预检失败不清理上一轮结果，符合设计）。

## REQUESTS
1. 重建语料后请重跑 `bash scripts/modpack_test_runner.sh --preflight` 确认 PREFLIGHT-PASS 再调度真跑；注意缺省 host=1.20.1 的 `versions/1.20.1/server-1.20.1.jar` 当前不存在（fetch_deps_and_assets.sh 的 HOSTS 清单为 1.16.5/1.18.2/1.20.4/1.21.1/24w06a，不含 1.20.1）——若下一轮真跑仍以 1.20.1 为宿主，需主代理确认 1.20.1 server jar 的获取途径，或改用位置参数指定已有宿主（如 `--legacy-fetch 1.21.1`）。
2. 预检为 fail-closed 全量判据（普通真跑即使 `--verify-cmd` 不引用 loader 亦要求 4 类资产齐备）；如主代理希望 `--mods-dir`/自定义 `--verify-cmd` 场景放宽 modpacks 语料判据，请指示，我可在预检函数加模式裁剪参数（当前按任务字面「同一预检」实现）。
