# Round 8 · SA-8.9 — gate_literals 升格 RCON/dispatch 契约（SA-6.14 REQUEST #1 / SA-7.14 REQUEST #2 落地）

- 代理：SA-8.9（Round 8）　仓库：/home/z/my-project/nexus-main　JDK：/home/z/my-project/tools/jdk21（本任务纯 Python/Bash，未起 JVM）
- 拥有文件（仅改这些）：`scripts/gate_literals.py`、`scripts/gate_literals.sh` + 本进度文件
- 约束遵守：**未改 src、零 git 操作、未启动游戏**；verify_round.py / dual_end_judge.py / rcon_client.py 只读（仅作锚点核验对象）

## STATUS

**DONE** — SA-6.14 / SA-7.14 REQUEST 的 5 条 RCON/dispatch 字面量已升格 `gate_literals` 单一来源（bash `.sh` 定义 ↔ python `_lit()` 导出），并在 `ANCHORS` 登记双向锚点（产出方 rcon_client.py / BukkitKernel.java；断言方 verify_round.py / dual_end_judge.py），`--check` 任一侧漂移即 FAIL。契约总数 **43 → 49**（5 条目标字面量 + 1 条 dispatch 结果段基础前缀 `LIT_RCON_DISPATCH_RESULT_PREFIX='.onCommand = '`，供运行时布尔拼接整串的产出方锚定，同 MIXIN_APPLIED_FOF 的 base 机制）。

`python3 scripts/gate_literals.py --check` → **OK (49 literals, anchors=11)**；`bash scripts/gate_literals.sh --check` 同绿（委托）。

## CHANGES

### scripts/gate_literals.sh
1. 新增 R8-9 段（`LIT_LOADED_SUCCESSFULLY_PREFIX` 之后）6 行契约：
   - `LIT_RCON_SUMMARY_PREFIX='RCON-SUMMARY sent='`（rcon_client.py:136/171 末行）
   - `LIT_RCON_NO_RESPONSE_MARK='!!! NO RESPONSE: '` / `LIT_RCON_SEND_FAILED_MARK='!!! SEND FAILED: '`（rcon_client.py:167/157，保留尾随空格）
   - `LIT_RCON_DISPATCH_PREFIX='BukkitKernel dispatch: '`（BukkitKernel.java:1122；值尾随单引号 = label 左引号，按 bash 惯用法 `'"'"'` 内嵌）
   - `LIT_RCON_DISPATCH_RESULT_PREFIX='.onCommand = '`（BukkitKernel.java:1123 `".onCommand = " + result` 基础前缀）+ `LIT_RCON_DISPATCH_TRUE='.onCommand = true'`
2. 头部纪律 #3 更新：行格式允许值内单引号以 `'"'"'` 内嵌（R8-9 起，python 侧解析还原）；契约清单链补 `R8-9 RCON/dispatch 契约扩 49：progress/round_8_agent_9.md`。

### scripts/gate_literals.py
1. **解析器扩展**：`_LINE_RE` 值段 `([^']*)` → `((?:[^']|'"'"')*)`，`_parse_sh` 以 `_SH_SQ_ESCAPE`（`'"'"'`）还原为单个 `'`——`BukkitKernel dispatch: '` 这类含引号契约可入 bash 单引号格式；**严格性不降**：非惯用法的裸单引号（如 `'it's'`）仍判 malformed → `RuntimeError`（已用临时文件单测验证）。
2. 新增导出常量（verify_round.py 侧段之后）：`RCON_SUMMARY_PREFIX` / `RCON_NO_RESPONSE_MARK` / `RCON_SEND_FAILED_MARK` / `RCON_DISPATCH_PREFIX` / `RCON_DISPATCH_RESULT_PREFIX` / `RCON_DISPATCH_TRUE`。
3. `ANCHORS` 新增 5 条双向锚点（anchors 6 → 11）：三条 RCON 行 producers=rcon_client.py、asserters=verify_round.py+dual_end_judge.py；`RCON_DISPATCH_PREFIX` producers=BukkitKernel.java、asserters=verify_round.py；`RCON_DISPATCH_TRUE` 以 `base=RCON_DISPATCH_RESULT_PREFIX` 锚定产出方（Java 源码按运行时布尔拼接、不可逐字含整串），断言方 verify_round.py:250。
4. 新增 `RCON_DISPATCH_CONTRACT` 最小集（6 名）并接入 `_selfcheck`（`CORE + REAL_CLIENT + RCON_DISPATCH` 三段联合校验：齐全/非空 + 双向锚点 + base 派生 startswith）。

### 设计取舍
- `.onCommand = true` 的产出方 BukkitKernel.java 源码为 `".onCommand = " + result`（运行时拼接），无法逐字锚定 → 复用既有 `base` 派生机制（MIXIN_APPLIED_FOF 同款），新增基础前缀字面量而非放松校验。
- `LIT_RCON_DISPATCH_PREFIX` 值含尾随 `'`，与旧纪律「值内无单引号」冲突 → 扩展为 bash 标准惯用法 `'"'"'` 转义（bash `source` 语义天然正确，python 侧解析还原；已验证双侧取值逐字一致），而非降级为不含引号的弱前缀（verify_round 的 `re.escape(prefix + cmd)` 精确匹配依赖该引号）。

## RUN

```
$ python3 scripts/gate_literals.py --check
gate_literals CHECK: OK (49 literals, GUI_PROOF_MARKERS=4, NEGATIVE_MARKERS=2, REAL_CLIENT_GUI_VERDICTS=2, anchors=11)
$ bash scripts/gate_literals.sh --check        # 同绿（委托 python 侧）
$ bash -c 'source scripts/gate_literals.sh; echo "[$LIT_RCON_DISPATCH_PREFIX]"'
[BukkitKernel dispatch: ']                     # bash 侧取值与 python 侧逐字一致
$ python3 scripts/verify_round.py --selftest   # 下游回归（只读）
SELFTEST PASS: 35 checks, 0 failed
$ python3 scripts/test_dual_judge.py           # 下游回归（只读）
OK
```

另：临时文件单测——惯用法 `'"'"'` 正确还原为 `'`；裸单引号 malformed 仍被 `_parse_sh` 拦截（严格性不降）。

## REQUESTS

1. **scripts/verify_round.py**（非本代理文件）：`RCON_DISPATCH_PREFIX`(:249) / `RCON_DISPATCH_TRUE_RE`(:250) / `RCON_SUMMARY_RE`(:259) / `RCON_SEND_FAILED_MARK`(:260) / `RCON_NO_RESPONSE_MARK`(:261) 现为 LOCAL 常量，建议改为 `from gate_literals import RCON_DISPATCH_PREFIX, RCON_SUMMARY_PREFIX, ...` 拼装（`re.escape(gates.RCON_DISPATCH_PREFIX + cmd)` 语义不变），彻底消除第二份拷贝——当前由 ANCHORS 双向锚点保证漂移即 `--check` FAIL，属过渡态防护。
2. **scripts/dual_end_judge.py**（非本代理文件）：`RCON_SUMMARY_LINE`(:178) / `RCON_NO_RESPONSE`(:179) 同上，建议改用 `gates.RCON_SUMMARY_PREFIX` / `gates.RCON_NO_RESPONSE_MARK` / `gates.RCON_SEND_FAILED_MARK` 组装正则；注意 :179 现为交替分支 `(?:NO RESPONSE|SEND FAILED)`，契约值仅现于 docstring(:35/:535)，锚点已登记但属弱锚（代码侧消费需显式引契约才算强锚）。
3. **后续若新增含引号契约**：沿用 `'"'"'` 惯用法写入 `.sh`（勿用 `'\''`，解析器不识别）；`gate_literals.py` 头部纪律与 `.sh` #3 已注明。
