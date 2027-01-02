# SA-2.3 NSME 解析结果报告工具（scripts/nsme_report.py）—— Round 2 进度

- 代理：SA-2.3（Round 2）
- 拥有文件（仅新建这一份）：`scripts/nsme_report.py`（487 行，纯标准库，Python 3.8+）
- JDK：`/home/z/my-project/tools/jdk21`（本次零 Java 改动；仅运行既有编译产物 `dist/nexus-loader.jar` 的纯 JVM `NsmeTopPatternResolver.selfTest` main 取**真实** `[NSME-RESOLVE]` 行做验证，未启动游戏）
- 未做 git 操作；未修改 src；合成日志只写 /tmp，不入库。

## STATUS

**DONE** — 工具落地并通过三层验证：① `python3 -m py_compile` 通过；② 合成夹具（/tmp，25 行 NSME，含难例）统计与 ripgrep 独立计数一致；③ **真实 Java 代码产出的 `[NSME-RESOLVE]` 行**（selfTest，`self-test: PASS`）解析零 malformed。仓库全部历史日志（results/ results_v8_0/ results_v4_16rounds/ logs/，共 567 个 *.log/*.out）均无 `[NSME-RESOLVE]` 行（SA-1.5 落地后的混沌测试尚未重跑），工具对之打印 `NSME-REPORT: no [NSME-RESOLVE] lines found` 并 exit 0（契约）。

## CHANGES

### `scripts/nsme_report.py`（新建）
1. **输入**：一个或多个文件/目录；目录递归收集 `*.log` / `*.out`（显式给出的文件不限后缀）；realpath 去重；路径不存在 → stderr + exit 2；不可读文件 → stderr WARN 后继续。
2. **行解析**（严格对齐 `NsmeTopPatternResolver.Outcome.toLog`）：
   - 行内定位 `[NSME-RESOLVE]`（兼容 NexusLogger `[ts] [LEVEL] [NexusLoader] …` 与 log4j `[hh:mm:ss] [NexusLoader/INFO]: …` 两种前缀），剥 ANSI 色码；
   - 按规范键序 `top→family→symbol→owners→outcome→path→(host|hint)` 单调扫描键位置（键前须有空白），`symbol` 值含空格（`FIELD ctb.f_256750_ Lakq;`）、`owners=[a, b]` 均正确切分；
   - **`hint`/`host` 为行尾字段，其后不再扫键** —— 真实 hint 内嵌 `owners=[…] descs=[…] candidates=[…]` 伪键不被误切（JSON 中完整保留）；
   - 以 `top=` 开头但缺键/键序错乱 → `malformed`（单列 + 原因，不计入统计，避免静默漏计）。
3. **统计**：
   - outcome 分布（RESOLVED/MISS 原值；非标准 outcome 如 API_GAP 亦入表）+ 解析率；
   - 未解析缺口分类（gap categories）：API_GAP / SEMANTIC_SHIFT / DELETED_ON_HOST / HOST_ADAPTER_MISS / SRG_CHAIN_NOT_ARMED / SRG_CHAIN_MISS / ERROR / EXHAUSTED / NO_HINT / OTHER_HINT（前两项子串匹配，与 Java selfTest 判定同构）；
   - 解析层 `path` 分布（api-face-present:stub:asm / mojmap-member-forward / srg-chain / tiny-intermediary / reflection-hierarchy / …）；
   - **family × top 交叉表**（单元格 = resolved/total，TOP1…TOP5 顺序列 + OTHER + 行列合计）；
   - **未解析 Top-N 符号明细**（默认 20，`--top` 可调）：按出现次数排序，列 symbol / owners / hint / path / gap 类别 / 来源文件(次数)；
   - 多文件时附 per-file 表（RESOLVED/MISS/OTHER/NSME_LINES）——混沌多轮日志定位哪一轮有残余缺口。
4. **self-test 兼容**：`[NSME-RESOLVE] selftest: SKIP …` / `self-test: PASS|FAIL …` 默认**单列**在"non-resolve"节（不计入统计），`--self-test exclude` 整体隐藏；`resolveDiagnostic threw:` 行以 `[RESOLVER-ERROR]` 单独标出（混沌后需关注）。
5. **输出**：人读表格（stdout，显示宽度感知 CJK）+ `--json PATH` 机器可读（outcomes / gap / paths / family_x_top / unresolved_symbols / per_file / non_resolve_lines）。
6. **退出码**：0 正常（含无匹配行）；2 参数/路径错误；`--fail-on-unresolved` 时存在非 RESOLVED → 3（可作门禁）。`| head` 截断静默退出。
7. 显示细节：多文件时自动剥去公共目录前缀（提示 `file paths below are relative to <prefix>/`）；长 symbol/hint 显示截断（JSON 不截断）。

## RUN

### 1. 语法
```
$ python3 -m py_compile scripts/nsme_report.py && echo PY_COMPILE=OK
PY_COMPILE=OK
```

### 2. 真实行验证（既有 dist/nexus-loader.jar 的纯 JVM selfTest，非游戏）
```
$ java -cp dist/nexus-loader.jar:lib/asm*.jar nexus.translate.nsme.NsmeTopPatternResolver . > /tmp/nsme_real/selftest.out
JAVA_EXIT=0   # 19 行：11 条解析记录 + 1 条 self-test: PASS + 注册/映射加载噪音
$ python3 scripts/nsme_report.py /tmp/nsme_real --json /tmp/nsme_real/report.json
NSME-REPORT: inputs=1 files_scanned=1 files_with_nsme=1 nsme_lines=12 (resolve=11 self-test=1 other=0 malformed=0)
NSME-REPORT: resolve_rate=9/11=81.8% unresolved=2 unique_unresolved_symbols=2
NSME-REPORT: file paths below are relative to /tmp/nsme_real/

== outcome distribution ==
  OUTCOME       COUNT    PCT
  MISS          2        18.2%
  RESOLVED      9        81.8%
  TOTAL         11       100.0%
  (json -> /tmp/nsme_real/report.json)

== unresolved gap categories (breakdown of non-RESOLVED) ==
  GAP_CATEGORY              COUNT
  API_GAP                   1
  SRG_CHAIN_NOT_ARMED       1

== resolution path distribution (all resolve records) ==
  srg-chain                           4        36.4%
  api-face-present:stub:asm           2        18.2%
  mojmap-member-forward               2        18.2%
  api-face                            1        9.1%
  srg-chain+adapter                   1        9.1%
  tiny-intermediary                   1        9.1%

== family x top crosstab (cell = resolved/total) ==
  FAMILY                      TOP1-BUKKIT-API  TOP2-API-CTOR  TOP2-API-FACE  TOP3-MOJMAP-ON-OBF  TOP3-SRG-METHOD  TOP4-INTERMEDIARY-FIELD  TOP5-SRG-FIELD  TOTAL
  BUKKIT_API                  1/1              -              -              -                   -                -                        -               1/1
  FABRIC_INTERMEDIARY_MEMBER  -                -              -              -                   -                1/1                      -               1/1
  FORGE_SRG_MEMBER            -                -              -              -                   3/4              -                        1/1             4/5
  MODLIB_API                  -                0/1            1/1            -                   -                -                        -               1/2
  MOJMAP_MEMBER_ON_OBF_OWNER  -                -              -              2/2                 -                -                        -               2/2
  TOTAL                       1/1              0/1            1/1            2/2                 3/4              1/1                      1/1             9/11

== unresolved Top-20 symbols by occurrences (unique=2) ==
  1. x1  TOP2-API-CTOR  MODLIB_API  path=api-face  gap=API_GAP
  symbol: METHOD net/neoforged/neoforge/client/gui/ConfigurationScreen.<init>(Lnet/neoforged/fml/ModContainer;Lnet/mi...
  owners: net/neoforged/neoforge/client/gui/ConfigurationScreen
  hint:   API_GAP owner-bytes-absent on stub/host loaders (stub class missing or shaded copy) owners=[net/neoforged/n...
  files:  selftest.out(1)
  2. x1  TOP3-SRG-METHOD  FORGE_SRG_MEMBER  path=srg-chain+adapter  gap=SRG_CHAIN_NOT_ARMED
  symbol: METHOD x.m_137492_(Ljava/lang/String;Lvk;)Ljava/lang/String;
  owners: x, net/minecraft/Optionull
  hint:   srg-chain NOT armed; owners=[x, net/minecraft/Optionull] descs=[(Ljava/lang/String;Lvk;)Ljava/lang/String;,...
  files:  selftest.out(1)

== non-resolve [NSME-RESOLVE] lines (listed separately, excluded from stats) ==
  [self-test] selftest.out:19: self-test: PASS
EXIT=0
```
JSON 核验：两条 MISS 的 hint 原文完整（含内嵌 `owners=[…] descs=[…]`），owners 列表、path、gap 类别正确。

### 3. 合成夹具（/tmp/nsme_fixture，不入库）
python3 生成 4 文件 / 25 行 NSME：RESOLVED 6、MISS 14（x.m_137492_ 跨 3 文件共 5 次）、self-test 2、resolver-error 1、malformed 2（缺 symbol 键 / 键序颠倒），含 log4j 前缀 + ANSI 色码行、`.txt` 噪音文件（应被忽略）。ripgrep 独立计数 `outcome=RESOLVED`=6、`outcome=MISS`=16（其中 2 行为 malformed）与工具一致：
```
NSME-REPORT: inputs=1 files_scanned=4 files_with_nsme=3 nsme_lines=25 (resolve=20 self-test=2 other=1 malformed=2)
NSME-REPORT: resolve_rate=6/20=30.0% unresolved=14 unique_unresolved_symbols=7
NSME-REPORT: file paths below are relative to /tmp/nsme_fixture/
  GAP_CATEGORY              COUNT
  API_GAP                   4
  SRG_CHAIN_NOT_ARMED       3
  DELETED_ON_HOST / ERROR / EXHAUSTED / NO_HINT / OTHER_HINT / SEMANTIC_SHIFT / SRG_CHAIN_MISS  各 1
  1. x5  TOP3-SRG-METHOD  FORGE_SRG_MEMBER  path=srg-chain+adapter  gap=SRG_CHAIN_NOT_ARMED   # 跨文件聚合
  files:  round_3/nexus-loader.log(3), round_3/run.out(1), round_7/run.out(1)
  [RESOLVER-ERROR] round_3/nexus-loader.log:19: resolveDiagnostic threw: java.lang.NullPointerException: ...
  [MALFORMED] round_3/nexus-loader.log:22: top=TOP1-BUKKIT-API family=BUKKIT_API owners=[a] outcome=MISS path=api-face hint=no symbol key
            reason: missing/out-of-order key: symbol
```

### 4. 历史真实日志（无该格式 → 契约行为）
```
$ python3 scripts/nsme_report.py results_v8_0 results results_v4_16rounds logs
NSME-REPORT: no [NSME-RESOLVE] lines found (files_scanned=567)
EXIT=0        # 0.38s；非错误
```

### 5. 退出码
`--fail-on-unresolved`（有 MISS）→ 3；不存在路径 → 2（stderr `input path not found`）；无参数 → 2（argparse）；`| head -3` → 0 无栈。

## REQUESTS

1. **【流程建议，非阻塞】混沌重跑后用本工具出缺口清单**：`python3 scripts/nsme_report.py results/dual_end/work --json results/dual_end/nsme_report.json`；若要门禁化，可加 `--fail-on-unresolved`（exit 3）或按 gap 类别（API_GAP / SRG_CHAIN_NOT_ARMED）做白名单后再接入——本次未改任何 runner 脚本（非拥有文件）。
2. **【观察，供 SA-1.5 属主参考】** 纯 JVM selfTest 中 `ConfigurationScreen.<init>(ModContainer, Screen)` 走 `API_GAP owner-bytes-absent`（当前 dist 桩无该类字节），与 selfTest 的"MISS + API_GAP hint"判定一致，非回退；游戏态（stub 加载器含 neo 桩）下会走 `API_GAP arity/desc-widening` 或 resolved。
3. **【格式契约备注】** javadoc 写 `outcome=RESOLVED|MISS|API_GAP`，实际代码只发 RESOLVED/MISS，API_GAP 在 hint 内。工具两者都兼容（非 RESOLVED/MISS 的 outcome 自成 gap 类别），无需改 Java。
