# Round 9 Agent 12 — R9-12 dist 重建与混沌互斥锁（工程面）

- Task ID: R9-12（round9_dispatch_plan.md R9-15）
- 状态: ✅ COMPLETE（16:15Z）——名下交付全量落地并验证
- 范围纪律: 仅改 scripts/build.sh 锁段 + scripts/master_test_runner_v8.sh 锁段；混沌运行零交互（不执行主控/不 git/不 pkill/不真实游戏）

## 交付物
1. **scripts/build.sh 锁段（L29-74）**：触碰 dist/ 前取 /tmp/nexus-dist.lock **排他锁**（flock, fd 9）。默认非阻塞被持即明确拒绝（exit 7，打印「混沌运行中，--force 跳过」）；`NEXUS_DIST_LOCK_WAIT>0` 切有界等待；`--force` 跳锁（醒目 WARN）；未知参数 exit 2。辅 **master.pid 存活探测兜底**（感知无锁态老混沌实例）。
2. **scripts/master_test_runner_v8.sh 锁段（L68-87）**：单实例守卫后取**共享锁**（`flock -s -w ${NEXUS_DIST_LOCK_WAIT:-600}`），EXIT trap 显式释放（`flock -u 9; exec 9>&-`）+ 进程退出内核兜底（覆盖 neg_trip exit 1 / exit 2/3/5 / pkill -9）。

## 部署方式（防运行中脚本编辑竞态）
混沌在跑（pid 24084）——运行中 bash 的脚本禁就地改写（fd 偏移漂移会破坏执行）。采用 **cp -p → 编辑副本 → bash -n → mv 原子替换**。验证：pid 24084 fd 255 → `master_test_runner_v8.sh (deleted)`（继续读旧 inode，零交互）；round 02 正常推进。

## 验证（全部通过）
- `bash -n`：两脚本 SYNTAX OK
- 模拟场景（双并发 shell，隔离锁路径 NEXUS_DIST_LOCK，载荷=部署文件逐字提取的锁段，diff 一致 ✔）：
  - S1 空闲：排他锁获取成功
  - S2 混沌持共享锁 → 构建 exit 7 +「混沌运行中，--force 跳过」
  - S3 `--force` → 跳锁 PROCEED + WARN
  - S4 构建持排他锁 4s → 混沌侧等待 3.4s 后获得共享锁
  - S4b 等待超时（1s）→ FATAL exit 3
  - S5 持有者退出后锁立即释放（flock -n 复取 OK）
  - S8 双混沌并行共享锁 OK
  - S6b stale master.pid → 放行至 flock 路径
- 真实文件（仅安全拒绝路径）：`timeout 8 bash scripts/build.sh` → **exit 7**「混沌运行中，--force 跳过（master_test_runner pid 24084 存活，dist 重建拒绝）」，dist 金丝雀（全树 size+mtime 指纹）UNCHANGED；`--bogus-arg` → exit 2
- 测试未触碰真实 /tmp/nexus-dist.lock（仍不存在）

## 已知限制（③ 记录在案）
1. 当前混沌（pid 24084，15:59 启动）早于本修复、无锁态——锁无法感知；**master.pid 探测兜底已覆盖**（实测 T-A 拒绝重建）。
2. fd 9 被子进程继承——异常残留子进程可能延长持锁（--force 为逃生口）。
3. build_fatjar.py 仅经 build.sh 调用（已核）→ 排他锁覆盖；直调 python 脚本绕锁不在本面。

## 退出码语义
build.sh: 7=锁/pid 拒绝（--force 跳过），2=未知参数；runner: 3=锁获取失败/flock 缺失。

## 证据
- 测试产物：/home/z/r9_12_work/（run_tests.log、t_build_side.sh、t_runner_side.sh、lock_block_*.sh、部署前原版 .orig.bak）
