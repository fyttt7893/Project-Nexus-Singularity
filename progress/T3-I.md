# T3-I 审查工具链回归准备——继承链门禁位

- 状态：**完成**（5 门禁盘点完毕、inheritance_checker 落地并自测通过、verify_docs/code_review.sh 适配完毕、全场景验证留证）
- 独占改动：`tools/verify_docs.py`（改）、`scripts/code_review.sh`（改）、`tools/inheritance_checker.py`（新）
- 只读核查未改：`tools/ast_analyzer.py`、`tools/coverage_checker.py`、`tools/stub_eraser.py`（三者对继承链产物天然适配，见 §3 证据）
- **build.sh 无需 diff**：门禁 6 内置于 code_review.sh（build.sh 的 `[0/8]` 调用不变）；条件门禁设计保证 T3-A 产物未落地时 build.sh 行为与当前完全一致（SKIP 不 FAIL）

---

## 1. 五门禁现状盘点（2026-12-31 14:35–14:47 实读源码）

| 门禁 | 工具 | 输入 | 检查项 | 输出 | exit code |
|---|---|---|---|---|---|
| [1/5] AST 空壳 | `tools/ast_analyzer.py src` | src/ 全部 .java（注释剥离后行级解析） | 六类：EMPTY_BODY/LITERAL_BODY/UOE/NOT_IMPL/MARKER（方法体 raw 文本含 TODO/FIXME/STUB/placeholder）/EMPTY_CTOR（private 豁免）；含 `BehaviorProbe.record(`/`__nexus_` 的体豁免 | stdout 汇总 dict + `tools/ast_report.json`（root/summary/findings，行号=签名行） | 恒 0（门禁在 code_review.sh 侧解析六类计数必须全 0） |
| [2/5] 标记扫描 | code_review.sh 内联 python | src/ 全部 .java（**注释剥离**，字符串保留） | 代码级 `TODO\|FIXME\|XXX\|STUB\|placeholder\|UnsupportedOperationException` 词边界命中=0（SSSXXX/func_XXXX 不误伤） | 命中行 file:line:text | 由命中数决定（0 命中 PASS） |
| [3/5] 覆盖率 | `tools/coverage_checker.py src` | 同 [1/5]（复用 ast_analyzer.analyze_file） | state/traced/handwritten 占比 100%、empty=0；**统计对象=源文件中声明的方法体** | stdout `coverage: XX.XXX%` + 四类计数 + 六类明细 | 0=100% 且 empty=0；否则 1 |
| [4/5] 文档查证 | `tools/verify_docs.py` | CHANGELOG/ANALYSIS_REPORT/DOCUMENTATION.md | ①路径引用存在（dist 白名单 RUNTIME_ARTIFACTS）②`<!--VERIFY:metric=KEY-->` 锚点数字与工具复算比对（锚点仅限"终态指标"节）③PENDING-BACKFILL 越界=missing ④ANALYSIS_REPORT 语料块目录存在且覆盖 tools/scripts | `checked=N references, missing=M` + 明细 | 0=missing=0；否则 1；文档不存在=2 |
| [5/5] 终清检查 | `tools/stub_eraser.py --check` | tools/ast_report.json vs 当前源码 | 报告项是否已全部行为化（rewritten/dup_removed=0） | stdout stats | 0=无未终清；1=有；2=报告/根缺失 |

---

## 2. tools/inheritance_checker.py（新，456 行）——设计与自测

### 2.1 输入 / 检查项 / exit code
- 输入：`build/inheritance-map.properties`（T3-A 产出）+ `build/inheritance-gaps.txt`（只统计**不判失败**，缺失按 0 计+WARN）+ `src/`（extends 目标解析）
- 检查项（任一命中 → exit 1）：
  1. **CYCLE**：extends 图 3 色 DFS 查环（灰节点重访），环链完整打印
  2. **STEP_LIMIT**：沿 extends 链最长走行步数（边数，备忘录 O(V+E)）> `--max-steps`（默认 1000）——"≤1000 步必须终止"
  3. **MISSING_EXTENDS**：extends 目标不在 map 键 / src 对应源文件（$ 嵌套逐段回退）/ JDK 根类（Object/Enum/Record）/ JDK 前缀（java. javax. jakarta. sun. com.sun.）；`--allow-missing-extends` 可降级 WARN（逃生舱）
  4. **ENUM_IMPLEMENTS**：implements 目标在 map 中且为 enum 形态（kind=enum 或 extends→java.lang.Enum）；目标不在 map（外部/JDK 接口）→ 放行计数 external；在 map 且自身有 implements（任务契约合法样例）→ iface_evidence
- exit code：**0=自洽；1=自洽性问题；2=IO/用法（map 缺失等）**；gap 统计永远不影响 exit code
- 输出契约行（机器可解析，verify_docs 复算用）：
  ```
  inheritance: classes=N, extends=N, implements=N, gaps=N
  stats: {"classes": N, "extends": N, "implements": N, "gaps": N, ...}
  ```
- `--stats-out`（默认 build/inheritance-stats.txt）写 JSON 统计；`--no-stats` 纯校验（门禁/复算用）
- map 行格式**宽松解析**（等价形态全支持，契约写在 docstring）：`X=extends A implements B,C` / `X=super=A;ifaces=B,C` / `X=enum extends java.lang.Enum implements I`（首裸词 class/interface/enum/record=kind 标记）/ `X=A`（裸值=超类）；括注 `(evidence=N)` 剔除；重复键合并（并集）计 duplicate_keys 不判失败

### 2.2 自测证据（假 map 全在 /tmp/t3i，未入仓库）
| 用例 | 期望 | 实测 |
|---|---|---|
| 问题 map（c.A→c.B→c.C→c.A 环 + d.X→d.Missing + e.Impl implements e.MyEnum(kind=enum) + 正常链 a.Foo→a.Bar→a.Baz + t3i.Local extends nexus.gui.Widget 经 src 解析 + JDK 根） | exit 1，3 问题 | **exit 1**：`CYCLE c.A -> c.B -> c.C -> c.A`；`MISSING_EXTENDS d.X -> d.Missing`；`ENUM_IMPLEMENTS e.Impl implements e.MyEnum（enum 形态：kind=enum）`；gaps=2 只统计 |
| 干净 map（super=/ifaces= 粘连形态 + 裸值形态） | exit 0 | **exit 0**，src 解析 2 处（大小写保留） |
| 6 深链 --max-steps 5 | STEP_LIMIT | **exit 1**：`s.K6（沿 extends 链最长 6 步 > 上限 5）` |
| 同链默认 1000 | 通过 | **exit 0** |
| map 缺失 | exit 2 | **exit 2**（stderr FATAL） |
| --allow-missing-extends | 降级 | missing_extends 归 0，环/enum 仍报 |
| 重复键 ×3 | 合并 | a.C extends{A,B}+implements{I1}，duplicates=2，exit 0 |
| **10 万条合成 map**（100500 类/99999 extends/14285 implements） | 性能 | **1.1s** 全量（真实规模无压力） |

---

## 3. 既有工具对继承链产物的适配性核查（全部**无需改动**）

### 3.1 ast_analyzer（任务 3）——头注释与 extends/implements 声明均不误判
构造样本（/tmp/t3i_ast/src，含 `// v5 AUTO-GENERATED` + `// v9.1 inheritance: extends X (evidence=N) implements I (evidence=M)` 头注释、类声明带 extends+implements、enum implements 接口、静态嵌套类 extends、@Override）：
- `ast_analyzer` → **scanned 5 files (8 members)，六类全 0**；成员归属正确（`com.t3i.sample.StubLike` / `NestedChild.Inner` / `EnumStub`）
- 机制确认：`strip_comments`（`//` 行注释整体抹空）→ 继承头注释在 code 视图中消失；类头 `class Foo extends Bar implements Baz` 由 TYPE_KW_RE 分支消费（`tm.group(2)`=类名→递归类体），extends/implements 子句不会被当成员
- 负样本（真正空壳：空方法/`return null;`/空构造器 + 头注释）→ 仍检出 3 findings（EMPTY_BODY=1, LITERAL_BODY=1, EMPTY_CTOR=1）——**头注释不遮蔽检测**
- src/nexus 快扫：84 文件/1012 成员，**HEAD@91df4a3 为 0 空壳**；当前工作区 1 个 MARKER——来自并行代理在飞修改（见 §6 问题 1），非继承链产物所致

### 3.2 coverage_checker（任务 4）——口径核查：统计对象=源文件方法体，继承不新增方法体
- 读码：`analyze_file` 仅收集**声明**的方法/构造器（scan_block 只见源文件内成员）；extends/implements 是类头子句，不产生新方法体 → 分母不变
- 实证：继承样本（extends+implements+@Override 带探针）→ `coverage: 100.000%`，8 members
- 结论：隐式继承方法不参与"未覆盖"统计，**无影响**。注意点：若 T3-A 生成面补发桥接/覆盖方法体，则它们是**新声明的体**——必须带 BehaviorProbe.record（与现有生成面同一契约），门禁 1/3/5 会把守

### 3.3 gate2 标记扫描——头注释剥离验证
内联 python（注释剥离版）对样本 dir + 负样本 dir 均 **0 hits**；`// v9.1 inheritance:` 行不含 TODO/FIXME/XXX/STUB/placeholder/UOE 词，且在注释内本就被剥离

### 3.4 stub_eraser——报告键不含继承维度
member_key=(class_fqcn, name, is_ctor, params)——extends/implements 不进键；类头变化不影响体定位（body_open/close 由括号配对）

---

## 4. verify_docs 适配（任务 5）——已改（535→627 行）

1. **指标契约新增 4 键**（`INHERITANCE_METRIC_ALIASES`，复算源 `python3 tools/inheritance_checker.py --no-stats`，cwd=REPO_ROOT、默认 map 路径）：
   - `inheritance.classes`（map 条目数）/ `inheritance.extends`（**extends 边数**）/ `inheritance.implements`（**implements 边数**）/ `inheritance.gaps`（gap 文件非空非注释行数）
   - 解析多策略：stdout `stats: {...}` JSON 字面量 → 契约行正则（`\bextends=([\d,]+)` 等，词边界防 `enum_implements=`/`extends_edges=` 串号）
   - map 未生成时工具 exit 2 且无统计行 → "无法复算" → missing+1（**正确阻断文档写旧数字**）
2. **BUILD_ARTIFACTS 白名单**（对应 RUNTIME_ARTIFACTS 机制）：`build/inheritance-map.properties`、`build/inheritance-gaps.txt`、`build/inheritance-stats.txt`——文档可引用、重生成后即存在；PATH_TOKEN_RE 扩展 `build/` 前缀；**未知 build/ 路径仍实查存在**。三份现有文档的引用提取逐字符对比 HEAD 版：30/21/60 条完全一致（零回归）
3. **主代理更新文档必须遵循的数字格式**（锚点只在"终态指标"节，取值紧跟锚点同一行）：
   ```markdown
   ## 终态指标（v9.1 管线回填）

   | 指标 | 值 | 数据源 |
   |---|---|---|
   | 继承链类数 | <!--VERIFY:metric=inheritance.classes--> 7433 | tools/inheritance_checker.py |
   | extends 注入边数 | <!--VERIFY:metric=inheritance.extends--> 32047 | tools/inheritance_checker.py |
   | implements 注入边数 | <!--VERIFY:metric=inheritance.implements--> 1418 | tools/inheritance_checker.py |
   | 继承 gap 数（未解链） | <!--VERIFY:metric=inheritance.gaps--> 0 | build/inheritance-gaps.txt |
   ```
   （数字须用 `python3 tools/inheritance_checker.py` 实测值回填——上表数值是**格式样例**，不是实测）
4. 端到端验证（临时 doc + repo build/ 放假 map，跑完已全部清理）：
   - 正例：4 锚点全 `[ok] ... 复算一致`，`checked=10 references, missing=0`，exit 0（含 build/ 白名单引用 6 处）
   - 负例：数值不一致/未知键/PENDING-BACKFILL/未知 build 路径 → 4 missing，exit 1，错误信息逐条正确
   - 真实三文档当前基线：missing=12，全部为"数字不一致"——**并行代理在飞 src 编辑 vs 上轮回填数字的漂移**（files 7433→7435、methods +111、MARKER=1、empty=1），非本次改动引入；重生成后回填即消

---

## 5. scripts/code_review.sh（改）——条件门禁 [6/6]

- 设计：`build/inheritance-map.properties` **存在才启用**（硬门禁）；不存在 → `[6/6] SKIP`（不 FAIL 不计数，终态行 `CODE REVIEW: PASS 5/5（[6/6] 继承链门禁未启用：...）` 保持历史 grep 兼容；map 存在且全过 → `CODE REVIEW: PASS 6/6`）。工具缺失（极端）→ FAIL（与其他门禁哲学一致）
- 验证（从真实脚本原样抽取 gate6 函数的隔离 harness + 三次全脚本运行）：
  | 场景 | 结果 |
  |---|---|
  | map 缺失（当前工作区） | `[6/6] SKIP`，不引入失败 |
  | 干净 map | inheritance_checker 全输出 + `[6/6] PASS` |
  | 问题 map | 3 问题打印 + `[6/6] FAIL`（FAILED=1） |
  | 全脚本（map 缺失） | 其余门禁照常，[6/6] SKIP，终态 FAIL 由在飞编辑导致（非 gate6） |
- 说明：bash -n 语法过；门禁内用 `--no-stats`（门禁零副作用）

---

## 6. 发现的问题（给主代理）

1. **ModScanner MARKER 误伤风险（门禁 1 会挂）**：并行代理在飞修改的 `src/nexus/scan/ModScanner.java` `refineFabricFamily` 方法体内注释含 `placeholder-api 2.1.4+1.20.1`——ast_analyzer 的 MARKER 对方法体 **raw 文本**（含注释、大小写敏感）扫描，`placeholder` 小写命中 → 当前 MARKER=1 → 门禁 1/3 FAIL。建议该代理把注释改为 `PlaceholderAPI`（大小写不匹配即豁免）或把该词移出方法体；否则全量重生成后门禁 1 仍会挂。
2. **build/ 目录被并发删除观察**：两次全脚本运行窗口内，先确认存在的 `build/inheritance-map.properties` 在 ~60s 后消失（并行代理在跑 build/ 清理/实验）。条件门禁天然容忍；正式全量重生成后 map 常驻即无此问题。主代理跑 [6/6] 前请勿并发清 build/。
3. **inheritance-stats.txt 双写**：T3-A 计划生成它，inheritance_checker 默认也写（--no-stats 可禁）。同源 map 派生、幂等；管线中 inheritance_checker 在重生成之后跑，以其为准。verify_docs 复算**不读 stats 文件**（读 checker stdout），无功能冲突。
4. **T3-A map 行格式未定稿**：checker 宽松解析覆盖 extends/implements/super=/ifaces=/kind 标记/裸值/括注六形态；若 T3-A 定稿格式超出，在 `parse_value` 补一条形态即可（契约在 docstring，10 分钟工作量）。建议主代理在重生成后先单跑 `python3 tools/inheritance_checker.py` 看解析计数是否与 StubGenerator 自报数一致。
5. **extends 目标解析口径**：map 键 ∪ src/ 源文件（$ 嵌套回退）∪ JDK 根/前缀。与 T3-A "桩宇宙自包含"（语料无真实 net/minecraft 类，extends 目标全在桩域 src/ 或 JDK）的实证一致；若 T3-A 决定 map 含语料内类目标，先试 `--allow-missing-extends` 降级并回告 T3-I 补口径。

## 7. 主代理执行顺序建议（重生成→upgrader→ast→inheritance_checker→code_review.sh）

```bash
cd /home/z/my-project/nexus-baseline
# 1) 全量重生成（先删生成态再跑，T3-A 交接；产出 build/inheritance-map.properties + gaps + 桩头注释）
#    ...StubGenerator data/components dist/fixtures
# 2) 行为化升级
python3 tools/behavior_upgrader.py --src src
# 3) AST 快扫 + 终清（旧序保持）
python3 tools/ast_analyzer.py src && python3 tools/stub_eraser.py && python3 tools/ast_analyzer.py src
# 4) 继承图自洽校验（同时刷新 build/inheritance-stats.txt 供文档回填取数）
python3 tools/inheritance_checker.py            # exit 0 才继续；数字以本次输出回填文档
# 5) 全门禁（[6/6] 自动启用；文档回填后 missing=0）
bash scripts/code_review.sh                     # 期望 CODE REVIEW: PASS 6/6
# 6) 全量构建 + 双端真测（主代理独占）
JDK=/home/z/my-project/tools/jdk21 bash scripts/build.sh
```
关键依赖关系：文档继承数字必须在**步骤 4 之后**回填（锚点复算跑的是同一 inheritance_checker）；build.sh 无需任何改动。

## 8. 阻塞点
- 无。工具链就绪，等 T3-A 产物落地即自动生效（[6/6] 条件门禁）。
