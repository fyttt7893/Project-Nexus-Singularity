# T2-G 进度 — ast_analyzer / stub_eraser / coverage_checker

## 任务
独占创建 3 文件：tools/ast_analyzer.py、tools/stub_eraser.py、tools/coverage_checker.py。
- [ ] ast_analyzer：注释感知行级扫描，六类空壳，报告行号=签名行，豁免 private ctor，括号配对真解析 enum 体
- [ ] stub_eraser：按报告行为化终清 + 去重 record 噪音 + 幂等 + --check 门禁
- [ ] coverage_checker：state/traced/handwritten/empty 只读统计，100% 门禁
- [ ] 真实 src 实测基线（ast 六类 + coverage）
- [ ] /tmp/t2g-sample 样本验证（erase→ast 0→javac→幂等二跑 0 改动）

## 状态
- 开工：2026-12-31。RECOVERY_V9 已读（§1/§3/§4 坑 1/2/3/5 重点）。
- 当前树：6070 个 .java（5806 AUTO-GENERATED + 264 手写），比 V9 会话期 7406 少
  （测试资产/部分域未重拉，属正常——主代理后续会补）。
- BehaviorProbe.java 尚未恢复（T2-B 并行中）→ 样本验证用契约临时版。

## 阻塞 / 交接
- （收工时填写）
