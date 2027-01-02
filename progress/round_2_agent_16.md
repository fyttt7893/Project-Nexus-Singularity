# Round 2 · SA-2.16 · verify_docs.py `--fix` 自动回填模式

## STATUS

DONE（实现 + 实测通过）。仅修改 `tools/verify_docs.py`；未动 src、未 git 操作、未启动游戏。

## CHANGES（仅 tools/verify_docs.py）

1. 新增 `--fix` 参数（`argparse`，默认关闭）。默认模式代码路径一字未改
   （校验 + missing 报告 + `checked=... missing=...` + 退出码完全一致）。
2. 新增 `fix_docs(docs)`：
   - 扫描 `<!--VERIFY:metric=KEY--> value` 指标行（沿用现有 `ANCHOR_RE` / `VALUE_RE` /
     `_sections` / `recompute_metric` 契约，不引入新解析逻辑）。
   - 按工具复算值**原地只替换数字本身**（`PENDING-BACKFILL` 占位同样回填），
     行内其它文本与换行风格不动；同行多锚点用位移补偿逐个替换。
   - 已与复算一致的值不重写（幂等，`updated 0 metrics`）。
   - 回填后立即重跑 `verify()`，输出 `verify_docs --fix: updated N metrics, missing=M`，
     M>0 退出码 1。
3. 新增 `_format_metric_value(old_raw, value, metric)`：保留旧值书写风格——
   `%` 及其前的空白、千分位逗号、小数位数（`coverage.percent` 默认 1 位小数）。
4. 安全约束（不猜值）：以下情况一律 **WARN + 跳过**，不写入任何内容——
   - 锚点后无非数字取值（如 `abc`）；
   - 锚点在"终态指标"章节之外；
   - 锚点 KEY 不是契约键（不在 `KNOWN_METRICS`）；
   - 复算源不可用/输出不可解析（工具缺失、map 未生成等）。
5. 模块 docstring 补充 `--fix` 模式说明。

## RUN（实测记录）

### 1) 指定用例：故意改坏 → --fix 回填 → 默认模式 PASS

```
$ sed -i '407s/30676/30677/' DOCUMENTATION.md      # 故意改坏 methods.total +1
$ python3 tools/verify_docs.py                     # 默认模式：如实报漂移
MISSING DOCUMENTATION.md:407 metric methods.total 不一致: 文档=30677 复算=30676（tools/coverage_checker.py）
checked=273 references, missing=1

$ python3 tools/verify_docs.py --fix
  [fix] DOCUMENTATION.md:407 methods.total: 30677 -> 30676（tools/coverage_checker.py 复算）
verify_docs --fix: updated 1 metrics, missing=0
exit=0

$ sed -n 407p DOCUMENTATION.md                     # 只改数字，其余文本原样
| 方法总数 | <!--VERIFY:metric=methods.total--> 30676 | `tools/coverage_checker.py` |

$ python3 tools/verify_docs.py                     # 默认模式确认 PASS
checked=273 references, missing=0
exit=0
```

### 2) 边缘用例（临时文档 /tmp/vd_fix_edge.md，不触碰仓库文档）

覆盖：PENDING-BACKFILL 回填、千分位 `30,675` 风格保留、`99.0 %` 的 % 与空白保留、
同行双锚点位移补偿、已一致值不重写，以及 3 条 WARN 跳过路径（越界锚点 / 非数字取值 /
非契约键）：

```
$ python3 tools/verify_docs.py --fix --docs /tmp/vd_fix_edge.md
  [fix] ...:8  methods.total: 99999 -> 30677
  [fix] ...:9  methods.total: PENDING-BACKFILL -> 30677
  [fix] ...:12 methods.total: 30,675 -> 30,677
  [fix] ...:13 coverage.percent: 99.0 % -> 100.0 %
  [fix] ...:14 methods.total: 30676 -> 30677
  [fix] ...:15 methods.stateful: 1584 -> 1585
  [fix] ...:15 bodies.empty: 5 -> 0
WARN ...:2  metric 锚点 methods.total 在终态指标章节之外，跳过回填
WARN ...:10 metric methods.total 后无非数字取值，跳过回填（不猜值）
WARN ...:11 metric 锚点 unknown.key 不是契约键，跳过回填
verify_docs --fix: updated 7 metrics, missing=3
exit=1
```

（missing=3 即被 WARN 跳过的 3 处结构问题——它们不是数字漂移，--fix 不猜值、留待人工。）

### 3) 真实漂移回填演示（仓库文档的 /tmp 副本）

本会话期间并行代理持续改动 src（TitleScreenConfigPlugin.java 等），指标真实漂移
（30676→30694→30698，handwritten 3583→3601→3605→3607，files 7788→7789）。
对副本运行 `--fix`：

```
$ python3 tools/verify_docs.py --fix --docs /tmp/fixdemo/DOCUMENTATION.md /tmp/fixdemo/ANALYSIS_REPORT.md
  [fix] /tmp/fixdemo/DOCUMENTATION.md:404 files.scanned: 7788 -> 7789（tools/ast_analyzer.py（JSON 报告） 复算）
  [fix] /tmp/fixdemo/DOCUMENTATION.md:407 methods.total: 30676 -> 30694（tools/coverage_checker.py 复算）
  ...（共 6 处）
verify_docs --fix: updated 6 metrics, missing=0
exit=0
```

幂等性：src 稳定时连续第二次运行输出 `verify_docs --fix: updated 0 metrics, missing=0`。

## REQUESTS

1. **集成时请运行一次 `python3 tools/verify_docs.py --fix`**：当前仓库文档因并行代理的
   在途 src 改动处于真实漂移状态（默认模式 missing=6：methods.total / methods.handwritten /
   files.scanned × 两文档），本代理按约定未回填不属于自己的文档文件。src 稳定后一条命令
   即可全量回填并使校验转绿。
2. `--fix` 只改指标数字、不改其它文本；若希望同时自动修复结构类问题（越界锚点、非契约键、
   缺取值），需另行约定（当前设计为 WARN 跳过、不猜值）。
