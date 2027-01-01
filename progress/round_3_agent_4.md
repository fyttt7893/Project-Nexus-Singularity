# R3-4 modpack_test_runner.sh 并发 + gate_literals 接入 + F7 客户端模板（R2-13 REQUESTS 落地）

- Agent: SA-3.4 (Task R3-4)
- STATUS: DONE
- 名下文件: scripts/modpack_test_runner.sh（v9.6 → v9.7，1023 → 1137 行）
- 前置阅读: progress/round_2_agent_13.md

## 交付（v9.7，对应任务 5 项）
1. **gate_literals 接入（REQUESTS#1）**：`load_gate_literals()` 改 source
   `scripts/gate_literals.sh`，失败归纳采用 `NEGATIVE_MARKERS`（= `$LIT_VERIFY_ERROR`
   `$LIT_APPLICATION_ERROR`）；契约文件缺失 / LIT_*·NEGATIVE_MARKERS 无效 → 回退内置
   VerifyError/APPLICATION_ERROR/Exception（单测验证两条路径）。
2. **真跑并发（REQUESTS#2）**：`-j N`（**默认 1**，原 4）真并发——选中槽位清单（原编号序）
   按 N 分块：`launch_batch()` 后台子壳 `( run_slot ) &` + 任务表 pid→SLOT-ID 回显 +
   `wait` 全量收割；输出 per-slot 重定向（.out/.rc/.cmd/.wd 独立文件 = 线程安全，.rc 即
   计数临时文件），`merged_slot_report()` 跑后按编号序合并回显 rc；--limit/--wave 仅作用于
   选择、并发仅作用于分块（正交）。尾批不满 N 走 leftover chunk 分支。
3. **F7 客户端模板（REQUESTS#3）**：「验证入口」注释补完整示例，逐字提取自
   dual_end_test_runner.sh（行号指该文件）：[A] [2] 客户端端 L370-372 per-mod 完整形态 →
   `{JAVA} -Dnexus.side=client -Dnexus.home='{NEXUS_HOME}' -cp '{LOADER_CP}' nexus.load.ClientHarness '{JAR}' versions/1.20.4/client-1.20.4.jar`
   （缺省 template = 去掉末尾 client.jar 的最小单模组探测；-Dnexus.home 在 dual_end 指向
   其 stage，本 runner 取 {NEXUS_HOME}=仓库根 = master_v8 [8/8] L366 同形态，已注明）；
   [B] [2b] GUI 段 L445-446（-Djava.awt.headless=false + fatjar + --verify-gui，无 mod 参数）。
   无臆造参数；实测该模板可跑（见下）。
4. **进程清理断言（幂等复核）**：`check_process_cleanup()`——timeout 组杀 + wait 收割后
   `ps` 计数断言 0 新增残留 ClientHarness 进程，写 run 日志 + summary
   （process_cleanup_leftover_clientharness=N）；跑前基线快照差分（其他实例 JVM 不计入
   本轮）；awk 排除本 runner 及其 fork（cmdline 含 modpack_test_runner——防 --verify-cmd
   模板文本自匹配，已实测）。时间戳目录 + flock 幂等不变。

## 实测输出（全部通过）
- `bash -n`: SYNTAX OK；`--help` 输出 v9.7 变更块 + 新用法（顺带修复旧 usage 恒泄漏
  `set -uo pipefail`/常量到帮助输出的瑕疵——改为锚定「测试钩子」行截止）。
- **dry-run 全量回归**（默认 -j 1）：78 槽 / 78 waves / 78 queued / 槽位失败 0/78 /
  exit 0；`gate literals: source scripts/gate_literals.sh（SA-2.11 契约，LIT_* 负面标记
  2 条: VerifyError APPLICATION_ERROR）`。
- **dry-run -j 4 对照**（R2-13 布局回归）：78 槽 / **20 waves** / 0/78 / exit 0；
  `--wave 3 --limit 2 -j 4` → `选中 2/78（原编号 SLOT-0009..SLOT-0010）`（与 R2-13 一致）。
- **真跑 --limit 4 -j 2**（缺省 ClientHarness，JVM 级单模组探测）：
  `并发批次 1/2 (-j 2): 2 槽位 [SLOT-0001 SLOT-0002]` → SLOT-0002 rc=1(1s)、SLOT-0001
  rc=1(1s)（并行：两槽同批完成）；`批次 2/2: [SLOT-0003 SLOT-0004]` → SLOT-0003 rc=1(0s)、
  **SLOT-0004 FUNCTIONAL rc=0**（Aether Expansion Mp_AnvilCompat.jar → verdict=NEXUS_LOADED）；
  failed_summary：`槽位失败 3/4 | literals: VerifyError APPLICATION_ERROR` + per-slot 明细 +
  `rc=0 ×1 / rc=1 ×3`；`进程清理断言: 0 个残留`；selected=4/78 executed=4 functional=1
  failed=3；exit 1（失败槽位=真实判定，V9.2 红线 5 同构）。全程 4.9s（含 779M 解包）。
- **真跑 --limit 4 -j 3**（尾批不满分支）：`批次 1/2: 3 槽位 [SLOT-0001..0003]` +
  `批次 2/2: 1 槽位 [SLOT-0004]`，清理断言 0，exit 1。
- **真跑 F7 完整模板 --limit 1 -j 1**（--verify-cmd + versions/1.20.4/client-1.20.4.jar）：
  beta Bukkit drop-in vs 1.20.4 宿主 → `verdict=RECOGNIZED_ISOLATED` rc=1（真实判定）；
  模板文本含 ClientHarness 仍 `进程清理断言: 0 个`（自匹配排除生效）。
- gate_literals 回退单测：契约文件缺 LIT_APPLICATION_ERROR/NEGATIVE_MARKERS →
  `[WARN] ... 契约变量，回退内置` + `GATE_LITERALS=VerifyError APPLICATION_ERROR Exception`。
- 已 `--clean --keep 2`（清理 7 个历史目录，/tmp 余 3.1G，ps 存活 ClientHarness=0）。

## REQUESTS
1. 【主代理】默认 -j 已按 R3-4 规约改为 1（串行）；wave 布局语义随 -j 变化（wave=(idx/-j)+1），
   与 R2-13 对照时请显式 `-j 4`（本轮已回归 78 槽/20 波一致）。全量真跑建议 `-j 2..4
   --slot-timeout 120 --clean --keep 1`。
2. 【SA-2.11】NEGATIVE_MARKERS 无 "Exception" 字面量（契约即零容忍双标记），失败明细
   first-hit 对 NCDFE/Exception 类输出常为 `<无字面量命中>`——如需更丰富 first-hit 可在
   gate_literals.sh 增补 LIT_（如 LIT_EXCEPTION）并纳入 NEGATIVE_MARKERS，runner 自动跟随。
3. 【主代理】F7 完整模板 [B]（GUI 槽位 --verify-gui）为单命令形态（无 per-mod），如需 GUI
   批量槽位可仿 [A] 追加 client.jar；GUI 截图链路仍属 dual_end [2b] 职责，本 runner 未复制。
