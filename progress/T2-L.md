# T2-L 双端联合测试 Harness 进度

## 任务目标
编写 `scripts/dual_end_test_runner.sh`（+ `dual_end_` 前缀辅助脚本）：红线 11 双端
（服务端 + 客户端）联合测试；BASE-VERSION 断言；dry-run 资产对账；**只写与验证
脚本本身，真实游戏测试由主代理统一调度**。

## 状态：已完成（2026-12-31 12:38 收工）

- [x] 开工：2026-12-31 12:20
- [x] 通读既有测试体系（master_test_runner_v8 / modpack_test_runner / run_round_v2 /
      acceptance_v8 / rcon_client.py / ClientHarness / SideDetector / master_v8_summary.json /
      verify_round.py / aggregate_v8.py / round_v4_01.json / VersionDetector）
- [x] 编写 dual_end_test_runner.sh + dual_end_plan.py + dual_end_judge.py
- [x] bash -n × 1 + py_compile × 2 全部通过
- [x] 合成数据验证 judge 全部联合判定分支
- [x] /tmp 桩沙箱全链路彩排（零游戏进程）通过
- [x] 真实仓库 dry-run 执行并记录缺失清单（两个时间点快照，见下）
- [x] 收工更新本文件

## 交付文件（独占范围内，未动其他任何文件）

| 文件 | 职责 |
|------|------|
| `scripts/dual_end_test_runner.sh` | 主入口：参数解析 → 计划/资产门禁 → 逐宿主（服务端 JVM 真实启动 + ClientHarness 客户端端 + 联合判定）→ 汇总 |
| `scripts/dual_end_plan.py` | 计划构建 + dry-run 资产就位校验（退出码 0=齐/2=缺失）+ `results/dual_end/plan.json` |
| `scripts/dual_end_judge.py` | 联合判定引擎：per-mod 两端 rank → DUAL_OK/SERVER_ONLY/CLIENT_FAIL/...；BASE-VERSION 断言；写 `dual_<host>.json` + 全量重建 `summary.json` |
| `results/dual_end/plan.json` | dry-run 产物（机器可读对账单） |

## 设计决策

### 1. 服务端启动参数——逐字取自 master_test_runner_v8.sh [4/8]
`-Xmx2200M -XX:MaxMetaspaceSize=768m -Dnexus.home=<stage> -Dnexus.conflict.auto=true
-Dnexus.channel.port=25999 --add-opens java.base/java.lang=ALL-UNNAMED
--add-opens java.base/java.net=ALL-UNNAMED -javaagent:dist/nexus-loader.jar -jar
server-<host>.jar nogui`（cwd=stage/server，stdin=/dev/null）。
等待/判定标志同 master_v8 [5/8]：`"Done ("`（600s）→ `NEXUS-ROUND-SUMMARY`
（nexus-loader.log，900s）。逐宿主 stage 目录隔离取自 modpack_test_runner.sh
（`-Dnexus.home=stage`，mods/plugins/world 互不污染）。

### 2. 客户端端驱动方式——ClientHarness（master_v8 [8/8] 同构）
`java -Dnexus.side=client -Dnexus.home=<stage> -cp <loader+显式枚举 dist/lib/*.jar>
nexus.load.ClientHarness <modAbs> <client-1.20.4.jar>`；逐 mod 独立 cwd
（stage/client/NN/）隔离 client-harness-report.json；`timeout 300` 包裹（内部探测
看门狗 20s）。classpath 显式枚举（不展开引号内 glob——master Round 1 gson NCDFE
事故教训）。ClientHarness 退出码仅记证据，判定以 report JSON 的 verdict 为准，
缺失时回退 grep `CLIENT-HARNESS verdict=`。注意：harness 不经 javaagent、不 boot
内核，故 BASE-VERSION 只在服务端端断言；客户端端断言 `env=client`
（SIDE-DETECTION-CONFIRMED / CLIENT-HARNESS env=client）。

### 3. 联合判定（dual_end_judge.py）
等级：FUNCTIONAL_VERIFIED(6) > NEXUS_LOADED(5) > HOST_LOADED(4) >
RECOGNIZED_ISOLATED(3) > ISOLATED_PROBED(2) > ISOLATED_TIMEOUT(1) >
FAILED_DIAGNOSED/UNREADABLE(0)（= CompatVerdict 真实 label 集）。
"≥RECOGNIZED" = rank ≥ 3。优先级：BOTH_FAIL（双崩）> SERVER_FAIL（服务端未
Done，整宿主）> CLIENT_FAIL（客户端无 verdict / env!=client）> DUAL_OK（两端
≥RECOGNIZED）> SERVER_ONLY > CLIENT_ONLY > BOTH_FAIL。任务书三项命名
（DUAL_OK/SERVER_ONLY/CLIENT_FAIL）全覆盖，补 SERVER_FAIL/CLIENT_ONLY/BOTH_FAIL
使判定矩阵完备。

### 4. BASE-VERSION 断言（红线：版本检测准确）
grep `BASE-VERSION: <v> (from <src>)`（nexus-loader.log + server/run.out）；
断言 v ∉ {unknown, unresolved, 空} 且 v == 宿主真实版本；缺行也判失败。
**不设置** `-Dnexus.baseGameVersion`/环境变量（那会让断言空洞）。为给检测器真实
证据源：(a) 服务端 jar 保留版本化文件名 `server-<host>.jar`（L4 classpath 通道
真实命中，正式版+快照均覆盖）；(b) 在 stage/server/ 写真实启动器惯例的
`version.json`（`{"id":"<host>"}`，L5 通道）。刻意**不**把整个 data/ 软链进
stage（防 L5 误读全局 version_manifest 的 latest.release ≠ 宿主）——只软链
`data/mappings/<host>_server_mappings.txt` 单文件（TranslationEngine 数据源）。

### 5. 关键 bug（沙箱彩排抓到并修复）
- `-Dnexus.home` 传相对路径会被内核 `Paths.get(prop).toAbsolutePath()` 以 JVM
  cwd（=stage/server）解析 → 全部运行期路径已改绝对路径；
- pid 文件写相对 `.pid`（`&` 优先级高于 `cd &&`——master 用绝对路径故无恙）→
  改 `$SRV/.pid` 绝对路径；
- 客户端 harness 未切 cwd 会把 report 写到仓库根 → 改 `( cd "$CDIR" && ... )`。
- 进程终止只用精确 pid（kill TERM→等待→kill -9），绝不用 `pkill -f server.jar`
  （并行子代理安全）。

### 6. 其他
- 资产路径全部变量化（T2-K 布局）：`data/version_manifest.json`（回退
  `data/version_manifest_v2.json`）、`data/version_details/<host>.json`、
  `versions/<host>/server-<host>.jar`、`versions/1.20.4/client-1.20.4.jar`、
  `dist/nexus-loader.jar`、`data/mappings/<host>_server_mappings.txt`（告警级）。
- JDK21 = `/home/z/my-project/tools/jdk21`（可用 `DUAL_END_JDK`/`JDK` 覆盖；
  旧脚本默认 `/home/z/my-project/jdk21` 在本沙箱不存在）。
- 缺省 modset = 配额 manifest（`data/round_v4_01.json` 回退 `round_v3_01.json`）
  前 N 槽；模组候选池 = mods/plugins/data/components/data/component_pool/
  data/heavy_pool/dist/fixtures；bukkit 家族→stage/plugins 其余→stage/mods
  （镜像 fetch_round_v8 规则）；带 SHA1 的槽位做 sha1 复核。
- 退出码：0 全宿主 HOST_OK / 1 存在 SERVER_CRASH 或 BASE_VERSION_MISMATCH /
  2 资产缺失 / 3 并发运行（runner.pid 守卫）/ 64 参数错误。
- 单实例守卫 + 每宿主结束清理 world/libraries/logs（保留全部日志与报告证据）。

## 验证记录

1. `bash -n scripts/dual_end_test_runner.sh` ✅
2. `python3 -m py_compile scripts/dual_end_plan.py scripts/dual_end_judge.py` ✅
3. 合成数据（/tmp）验证 judge：DUAL_OK / CLIENT_FAIL（无 verdict）/ CLIENT_ONLY /
   SERVER_ONLY / BASE-VERSION 不匹配（HOST_BASE_VERSION_MISMATCH）/ 服务端崩
   （HOST_SERVER_CRASH + BOTH_FAIL）全部按预期 ✅
4. /tmp 桩沙箱全链路彩排（桩 java，**零游戏进程**）：计划→资产门禁→stage
   建立→服务端桩（写报告+Done+挂起）→Done/SUMMARY/BASE-VERSION 检出→优雅停
   （clean=1）→客户端桩逐 mod（modA→NEXUS_LOADED / modB2→ISOLATED_PROBED）→
   联合判定 modA=DUAL_OK、modB2=SERVER_ONLY（server RECOGNIZED_ISOLATED ≥
   RECOGNIZED 而 client ISOLATED_PROBED < RECOGNIZED）→ summary.json →
   退出码 0 ✅；参数校验（未知宿主 64）与 pid 守卫（3）✅
5. 真实仓库 `bash scripts/dual_end_test_runner.sh --dry-run` ✅（见下）

## dry-run 缺失清单（T2-K 对账单；两次快照，证明与 T2-K 并行重拉实时对账）

### 快照 A（12:31，开工时）——10 项缺失：
- VERSION-MANIFEST: data/version_manifest.json（或 v2 旧名）
- SERVER-JAR: versions/{1.16.5,1.18.2,1.20.4,1.21.1,24w06a}/server-*.jar × 5
- CLIENT-JAR: versions/1.20.4/client-1.20.4.jar
- MOD: MITE-1.6.4-R196-dropin.jar / BTWMod4-B0000003-dropin.jar / TConstruct-1.16.5-3.3.4.335.jar
- （告警级）mappings × 5 缺失

### 快照 B（12:34，收工前复验）——T2-K 已补齐大部分，仅剩 2 项：
- ✅ data/version_manifest.json、五宿主 server jar（全部 sha1-OK）、
  client-1.20.4.jar（24.4MB）、TConstruct 均已就位
- ❌ MOD: MITE-1.6.4-R196-dropin.jar（候选池均未命中；heavy_pool 有原始 zip
  `MITE-1.6.4-R196.zip`，需 fetch_round_v8 式 class/ 提取成 dropin jar）
- ❌ MOD: BTWMod4-B0000003-dropin.jar（同上，`BTWMod4-B0000003.zip`）
- ⚠️ mappings × 5 仍缺（告警级，不阻塞；缺了只是跨版本转译降级）
- 16 槽模组集其余 14 项全部就位且 sha1-OK；dist/nexus-loader.jar 就位
  （含 nexus/load/ClientHarness.class 入口，已核对）

## 阻塞 / 交接

- **无脚本侧阻塞**。等待 T2-K 补齐最后 2 个 dropin jar（或主代理用
  `--modset` 显式绕开这两个槽即可立即开跑真实双端测试）。
- 环境卫生：真实仓库内本任务只执行过 dry-run（纯资产检查，从未启动任何游戏
  进程/JVM）；彩排全部在 /tmp 桩沙箱完成且沙箱已删除；收工时无任何本任务
  残留进程（宿主机上现存的其他 sleep 属并行子代理的拉取重试循环，与 T2-L
  无关）。
- 主代理调度真实测试命令示例：
  - 全五宿主 × 16 槽：`JDK=/home/z/my-project/tools/jdk21 bash scripts/dual_end_test_runner.sh`
  - 单宿主快速冒烟：`bash scripts/dual_end_test_runner.sh --hosts 1.20.4 --slots 4 --modset fixture-sideclient.jar,Clumps-6.0.0.28.jar`
  - 结果：`results/dual_end/dual_<host>.json` + `results/dual_end/summary.json`
    （结构对齐 round JSON / master_v8_summary.json：perHost/jointCounts/
    baseVersionAsserts/verdictDistribution{server,client}）。
- 风险提示（真实跑时关注）：(1) VersionDetector 若在真实 1.16.5/24w06a 宿主上
  只给家族级估计（L6）而无 L4/L5 命中，BASE-VERSION 断言会 FAIL——这是检测器
  的真实缺陷（T2-B 域），dual_end 会如实报 HOST_BASE_VERSION_MISMATCH；
  (2) 24w06a 是快照协议（proto 1073742000），channel 端口 25999 顺序复用无冲突。
