# R2-13 modpack_test_runner.sh --verify-cmd 验证入口接线（R1-14 REQUEST 落地）

- Agent: SA-2.13 (Task R2-13)
- STATUS: DONE
- 名下文件: scripts/modpack_test_runner.sh（v9 → v9.6，770 → 1022 行）
- 前置阅读: progress/round_1_agent_14.md

## 交付（v9.6）
1. **--verify-cmd "<template>"**：每槽位替换 {JAR} {MODDIR} {HOST} {IDX}（另 {SLOT} {JAVA}
   {NEXUS_HOME} {LOADER} {LOADER_CP}）后 shell 执行；rc 0=FUNCTIONAL 非0=FAILED。
   template 无任何占位符 → 按 R1-14 旧接口把 jar 以 %q 引用追加为最后一个参数（路径含空格安全）。
2. **缺省 template**（逐字提取自 master_test_runner_v8.sh [8/8] / dual_end_test_runner.sh [2]，
   未臆造任何参数）：
   `{JAVA} -Dnexus.side=client -Dnexus.home='{NEXUS_HOME}' -cp '{LOADER_CP}' nexus.load.ClientHarness '{JAR}'`
   {LOADER_CP}=dist/nexus-loader.jar + dist/lib/*.jar ×31 显式枚举（Round 1 gson NCDFE 教训）；
   JDK 候选序 = legacy_fetch_flow 同款（JDK env → tools/jdk21 → jdk21）；缺 jar/JDK → die 并给出替代指引。
3. **--limit N / --wave W**（可组合：先 wave 后 limit；基于全量清单原编号，wave=(idx/-j)+1 不重排，可对账）
   + **--slot-timeout S**（默认 300s，0=不限；`timeout -k 15` 子进程组整体收尸，超时 rc=124）。
4. **失败归纳**：探测 scripts/gate_literals.txt（每行一条字面量，# 注释忽略——SA-2.11 契约落地后自动接管；
   当前不存在 → 内置 grep -F VerifyError/APPLICATION_ERROR/Exception）。failed_summary.txt 新增
   per-slot 失败明细（rc + 首个命中字面量行）+ 跨槽位 top-N + 退出码统计。
5. **真实模式串行实现**（-j>1 时 WARN 声明"-j 仅排布"；并发写 REQUESTS）；有失败槽位 → 脚本 exit 1
   （V9.2 红线 5 同构）；dry-run 语义不变（恒占位 echo、0 JVM、全量 rc=0、exit 0）。

## 实测输出（全部通过）
- `bash -n`: SYNTAX OK；`--help` 打印新占位符表。
- **全量 dry-run（回归）**：78 槽 / 20 waves / 78 queued / 槽位失败 0/78 / exit 0（与 R1-14 一致，206 行）。
- **dry-run --wave 3 --limit 2**：`选中 2/78（原编号 SLOT-0009..SLOT-0010）`，仅 wave 3 头，`槽位失败 0/2`。
- **真跑 template 接线（--mods-dir upload, --limit 1）**：SLOT-0001 FUNCTIONAL (rc=0, 0s)，selected=1/8 functional=1，exit 0。
- **真跑 FAILED 路径（'...exit 3', --limit 2）**：per-slot 明细 `SLOT-0001 rc=1 BTWMod4... first-hit: boom VerifyError in slot`、`rc=1 ×2`、exit 1。
- **真跑 --limit 2（缺省 ClientHarness，-j 1，JVM 级单模组探测）**：
  `JDK: tools/jdk21/bin/java`、`loader: dist/nexus-loader.jar (2119090 字节) + dist/lib/*.jar ×31`；
  SLOT-0001 Advanced Machines Port MP Bukkit v0.2.1.jar → `DROPIN-DETECTED ... verdict=RECOGNIZED_ISOLATED`（beta Bukkit drop-in 无入口，沙箱隔离，rc=1）；
  SLOT-0002 Advanced Solar Panel B1.7.3 ... 同判 rc=1；exit 1。
- **真跑 --wave 19 --limit 1**：Morph-1.12.2 → `verdict=ISOLATED_PROBED`，diagnostic=NCDFE: net/minecraftforge/fml/... 全链（Bukkit/Forge 宿主类不在舱内的真实诊断）。
- **真跑扩展 template（+versions/1.20.4/client-1.20.4.jar，master_v8 [8/8] 全形态）**：
  `.cmd` = `nexus.load.ClientHarness '<Morph jar>' <client.jar>` 逐字对齐；verdict=ISOLATED_PROBED（1.12.2 模组 vs 1.20.4 宿主，版本错配被正确隔离）。
- 边界：--wave 99 → `0 个槽位命中` + `无槽位可执行` + exit 0（优雅降级）。
- 真跑槽位产物：slots/SLOT-XXXX.{cmd,out,rc,wd/}（wd 内 client-harness-report.json + nexus-loader.log，cwd 隔离不污染仓库根）。
- 已 `--clean --keep 2`（清理 9 个历史目录，/tmp 余 4.5G）。

## REQUESTS
1. 【SA-2.11 / 主代理】gate_literals 契约：runner 探测 `scripts/gate_literals.txt`（每行一条
   grep -F 字面量，# 注释与空行忽略）。落地该文件即自动接管内置三条（VerifyError /
   APPLICATION_ERROR / Exception）；如命名/格式不同请对齐或由主代理改 runner 内 load_gate_literals()。
2. 【并发】真实模式本轮串行（78 槽全量预计 ~78×探测时长；beta drop-in ~0-1s/槽，含 20s 内部
   看门狗的模组更久）。-j>1 并行（波次内 xargs -P / 并发 wait）留待下一轮。
3. 【主代理调度】缺省 template 为最小单模组探测（无宿主 client.jar → Forge/Bukkit 宿主类模组
   大概率 ISOLATED_PROBED/RECOGNIZED_ISOLATED rc=1，属真实判定而非接线缺陷）。完整 F7 客户端
   验证用：`--verify-cmd "{JAVA} -Dnexus.side=client -Dnexus.home='{NEXUS_HOME}' -cp '{LOADER_CP}' nexus.load.ClientHarness '{JAR}' <client.jar>"`（本轮 T8 已验证该形态可跑）。
4. 【磁盘】全量真跑前建议 `--clean --keep 1` + `--slot-timeout 120`（beta drop-in 秒级，含看门狗模组 ≤~25s）。
