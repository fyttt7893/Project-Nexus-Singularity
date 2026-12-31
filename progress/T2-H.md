# T2-H 文档查证 + 审查门禁（verify_docs / code_review.sh / 三文档）

## 目标
1. `scripts/code_review.sh`：5 道审查门禁（ast_analyzer 六类全 0 / src 空壳标记 0 命中 /
   coverage_checker 100% / verify_docs missing=0 / stub_eraser --check 无发现），
   `set -euo pipefail`，每道 `[n/5] PASS/FAIL`，任一 FAIL 退出非 0。
2. `tools/verify_docs.py`：三文档查证器（文件引用 / 数字声明锚点 / 语料目录），
   Python3 标准库，`checked=N references, missing=M`，M>0 退出 1。
3. `CHANGELOG.md` / `ANALYSIS_REPORT.md` / `DOCUMENTATION.md`：真实、可查证、
   零占位符（终态指标节的回填槽位 + `VERIFY:metric=键` 锚点除外）。

## 已完成
- ✅ scripts/code_review.sh（bash -n 通过；五门禁：工具缺失即 FAIL 不跳过；
  门禁 1 六类计数正则解析 ast_analyzer 真实输出已校准）
- ✅ tools/verify_docs.py（py_compile 通过；已对 T2-G 真实工具输出校准解析器；
  合成文档端到端测试：越界锚点/未知键/无取值/数值不一致/缺引用全部按预期捕捉）
- ✅ CHANGELOG.md（v1→v9.1 真实迭代史；v7 如实标注"战报失传不虚构"）
- ✅ ANALYSIS_REPORT.md（§1 空壳根因 §2 行为化策略 §3 历史加载器依据表
  §4 V4-07 泄漏根因 §5 VersionDetector 8 级（按 T2-B 已落地实现实测撰写）
  §6 诚实边界 §7 语料清单（corpus 标记块）+ 终态指标节）
- ✅ DOCUMENTATION.md（架构子包实测 / build.sh 阶段实测 / NexusMenu 命令实测
  含 gui / 自测体系 V4+V8+V9 / 门禁用法 + 锚点契约 / 终态指标节）

## verify_docs.py 规则清单（实现即契约）
1. **文件引用**：三文档中 `src/` `tools/` `scripts/` `dist/` 开头的路径 token
   必须存在（URL 内子串跳过；dist/ 四制品 nexus-loader.jar / nexus-loader-fat.jar /
   nexus-verifier.jar / nexus-installer.jar 白名单放行）。
2. **锚点契约**：`<!--VERIFY:metric=KEY-->`（KEY 为 ASCII 契约键）只允许出现在
   标题含"终态指标"的章节；锚点**后同一行**取值（回填占位标记或数字）。
   契约键：methods.total / methods.stateful / methods.recorded /
   methods.handwritten / coverage.percent / bodies.empty → 复算调
   `python3 tools/coverage_checker.py src`；files.scanned / findings.<六类> →
   复算调 `python3 tools/ast_analyzer.py src`（优先读其重写的 tools/ast_report.json，
   stdout 解析兜底）。取值为占位 → missing+1；无法复算 → missing+1；
   不一致 → missing+1（coverage.percent 容差 0.0005，整数精确）。
3. **占位纪律**：回填占位标记只允许出现在"终态指标"节（越界 → missing+1）。
4. **语料目录**：ANALYSIS_REPORT.md 的 corpus-begin/end 标记块内反引号目录
   必须存在；清单必须覆盖 `tools` 与 `scripts`（缺一 → missing+1）。
5. 输出 `checked=N references, missing=M`；M>0 退出 1；文档文件缺失退出 2。

## 解析器校准记录（2026-12-31 实测）
- ast_analyzer：stdout `scanned 6080 files` + `{'EMPTY_BODY': 4530, ...}` +
  JSON 报告 tools/ast_report.json（files_scanned + summary）——三层策略全通过。
- coverage_checker：`coverage: 7.181% (total = state + traced + handwritten,
  empty=22891)` + `total: 24662 members` + `state: 0, traced: 2, handwritten: 1769`
  ——别名含 state/traced，全通过。
- stub_eraser --check：当前 22891 发现（rc=1，行为化前预期）。

## 基线（本代理收工时实测）
`python3 tools/verify_docs.py` → **checked=177 references, missing=21**：
- 17 = 终态指标回填槽位（13 ANALYSIS + 4 DOCUMENTATION）——**设计内预期**，
  等主代理管线回填；
- 4 = `tools/behavior_upgrader.py` 文件引用（T2-A 并行创建中，当时未落盘）——
  T2-A 落位后重跑即归零；若主代理接手时仍缺失，将文档中该路径改述为
  名字引用即可（见"交接"）。

## 验证输出摘录
- `bash -n scripts/code_review.sh` → SYNTAX OK
- `python3 -m py_compile tools/verify_docs.py` → OK
- 合成文档端到端测试：8 类违规全部按预期捕捉（越界锚点/未知键/无取值/
  数值不一致 12345≠22891/缺文件引用/占位越界/语料漏 tools+scripts 各计 missing）

## 阻塞 / 交接
1. **T2-A 未落位**（tools/behavior_upgrader.py）：三文档中 4 处路径引用待其
   落位后自动归零；CODE REVIEW 门禁 1/2/3/5 当前必 FAIL（行为化未执行：
   ast 六类 22891 发现、覆盖率 7.181%、src 有空壳标记命中），属主代理管线
   第 1-2 步（behavior_upgrader --src + stub_eraser 循环）执行前预期态。
2. **T2-J build.sh [0/8] 未落位**：DOCUMENTATION §3 已按波次契约写明 [0/8]
   前置门禁阶段；T2-J 落地后无需改文档。
3. **回填流程**（主代理）：跑 §6.2 管线 → 用实测值替换两文档终态指标节的
   占位槽位（锚点行不动）→ `python3 tools/verify_docs.py` 至 missing=0 →
   `bash scripts/code_review.sh` 至 5/5。
4. **v8 判定分布核对**：NEXUS_LOADED 457 / FUNCTIONAL 64 / RECOGNIZED_ISOLATED
   224 / ISOLATED_PROBED 35 / FAILED_DIAGNOSED 388 = 1168（master_v8_summary.json）。

## 状态
- 收工（2026-12-31）。git 提交由主代理执行（本代理禁 git）。
