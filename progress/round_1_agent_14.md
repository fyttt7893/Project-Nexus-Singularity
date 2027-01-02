# R1-14（Round 1 重开）modpack_test_runner.sh runner 加固（SA-1.14）

- 日期: 2027-01-02（Round 1）
- 名下文件: scripts/modpack_test_runner.sh（v9.9 → v10.0，1307 → 1464 行）
- 约束遵守: 未 git 操作、未手写 ASM、未启动任何游戏/JVM（仅 bash -n + 内嵌 Python heredoc 编译 + 0-JVM dry-run 冒烟）

## STATUS: DONE

## CHANGES（scripts/modpack_test_runner.sh v9.9 → v10.0）

1. **per-round 结构化结果**：新增 `count_slot_rcs` / `write_round_json`——每轮结束写
   `results/modpack/round_<N>.json`（round / verdict=PASS|FAILED / functional / failed /
   elapsed_s / mode / slots / stamp_dir）。轮次定义：真实模式 1 轮 = 1 个并发批次
   （launch_batch，wait 全量收割后按本批 .rc 统计；.rc 缺失按失败计，fail-closed）；
   dry-run 1 轮 = 1 个选中 wave；`--legacy-fetch` 1 轮 = 1 个整合包 boot（verdict=PASS
   当且仅当 reached Done；functional/failed 为 loader 判定计数）。
2. **MODPACK-SUMMARY 行**：main() 汇总块末行打印（同步落 STAMPDIR/summary.txt）——
   `MODPACK-SUMMARY mode=... rounds=N round_failed=N functional=N failed=N elapsed=Ns rounds_dir=...`；
   `--legacy-fetch` 由汇总 python 打印同格式行（并注入 results/modpacks_summary.json 的
   rounds/round_failed 字段）。
3. **FAILED 非零退出**：真实模式 `FAILED_COUNT>0 或 ROUND_FAILED_TOTAL>0` → exit 1
   （`--depscan-strict` exit 3 优先级不变；dry-run 占位 .rc 恒 0 → 恒 PASS、rc=0 语义不变）；
   `--legacy-fetch` round_failed>0 → exit 1（原恒 0，属本轮语义加固，见 REQUESTS#2）。
4. **红线 3（后台轮询锁死）**：`--legacy-fetch` 服务端 Popen 后 while+sleep(3s) 轮询补
   crash 标记提前终止（`"Exception in thread \"main\""` / `LinkageError`（前 8000 字节，
   与既有 crash 判定同构））——Done 轮询与 NEXUS-ROUND-SUMMARY 轮询两处均覆盖；
   真实模式并发批次 wait 全量收割后新增 `jobs -p` 自检（残留后台任务 >0 告警）。
   静态断言：全脚本非注释行 0 处 nohup 命令。
5. **单实例锁**：`flock results/modpack.lock`（原 /tmp/nexus_modpack/runner.lock → 仓库级
   锁，覆盖主流程与 `--legacy-fetch`）；`--clean` 在锁前退出不受影响；锁在 round_*.json
   清理之前获取（被拒实例不会误删上一轮结果）。
6. **入口顺序加固**：先 cd 仓库根再加锁/建时间戳目录（修复旧版 `--out` 相对路径时
   STAMPDIR 创建目录与写入目录不一致的隐患）；每次运行锁内清理上一轮 round_*.json（幂等）。
7. **兼容性**：参数与既有行为全兼容（--dry-run / --mods-dir / --limit / --wave / -j /
   --depscan / --depscan-strict / --verify-cmd / --slot-timeout / --clean / --legacy-fetch /
   --keep / --no-nested / 位置参数 hostVersion 均不变）；头部注释更新 v10.0 changelog；
   新增全局变量 REPO_ROOT / ROUNDS_DIR / ROUND_SEQ / ROUND_FAILED_TOTAL / RUN_T0。

## COMPILE（验证输出）

- `bash -n scripts/modpack_test_runner.sh` → **通过**（FINAL-BASH-N-OK，1463 行）
- 内嵌 Python heredoc **5/5 compile OK**（py7zr 解包 4 行 / expand_nested_packs 77 行 /
  depscan PY2 17 行 / legacy boot 146 行 / legacy summary 31 行）
- 静态断言：非注释行 **0 处 nohup 命令**（红线 3 合规）
- 0-JVM 冒烟（`--dry-run --mods-dir <单假 jar> -j 2`）：rc=0；
  `results/modpack/round_1.json` = `{"round":1,"verdict":"PASS","functional":1,"failed":0,...}`
  （json.tool 校验通过）；末行打印 `MODPACK-SUMMARY mode=dry-run rounds=1 round_failed=0
  functional=1 failed=0 elapsed=0s`（同步写入 summary.txt）
- 单实例锁冒烟：`flock results/modpack.lock` 被占用时第二实例 **rc=1** +
  `[ERROR] 另一 modpack_test_runner 实例正在运行（锁: .../results/modpack.lock）`；
  被拒实例未清理 round_*.json（清理在锁后，顺序正确）
- `write_round_json` / `count_slot_rcs` 单测：PASS/FAILED 轮 JSON 结构、ROUND_SEQ 与
  ROUND_FAILED_TOTAL 计数正确（含 .rc 缺失 fail-closed 归入 failed）
- 冒烟产物已全部清理（/tmp/nexus_modpack、results/modpack、results/modpack.lock 复原/移除，
  不留残迹）

## REQUESTS

1. 【主代理】真实模式整链路（JVM 真跑 `-j N`）本轮未执行（任务红线：禁止启动游戏）——
   建议下一轮以 `--limit 2 -j 2` 小规模真跑验证 per-round JSON 的 FAILED → exit 1 链路。
2. 【主代理】`--legacy-fetch` 的 exit 1 语义为**新增**（原恒 0）：若有调度脚本以 rc==0
   判定 legacy 成功，需改为解析 MODPACK-SUMMARY 行或 `results/modpack/round_*.json`。
3. 【主代理】锁路径由 /tmp/nexus_modpack/runner.lock 迁至 results/modpack.lock——
   如有外部工具引用旧锁路径需同步（仓库内 grep 无其他引用，is_nonmod_artifact 的
   'runner.lock' 过滤项保留以兼容旧工件）。
