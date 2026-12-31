# NexusLoader V9.1 主代理进度（MAIN）

## 当前状态（2026-12-31 会话）
- 沙箱两次回收：V9 的 5 个本地提交全部丢失（未 push 是根因）。
- 远端 main = b827e9f（RECOVERY_V9.md 已受保护）。
- 本地树 = b827e9f，干净；工作 = 按 RECOVERY_V9.md §2/§3/§4 全量重放重建。

## 波次 2（并行子代理，12 个，原子独占）
| ID | 任务 | 独占 |
|----|------|------|
| T2-A | tools/behavior_upgrader.py 行为级转换器 | tools/behavior_upgrader.py（仅样本验证，不动 src） |
| T2-B | BehaviorProbe + VersionDetector | src/nexus/runtime/、src/nexus/core/VersionDetector.java |
| T2-C | F3 GUI 套件 | src/nexus/gui/（10 文件） |
| T2-D | Ecosystem 历史加载器 + ModScanner | src/nexus/core/Ecosystem.java、src/nexus/scan/ModScanner.java |
| T2-E | NexusClassLoader V4-07 修复 + EntrypointInvoker | src/nexus/load/NexusClassLoader.java、EntrypointInvoker.java |
| T2-F | NexusKernel 委托 + nexus gui 命令 + V9SelfTest | src/nexus/core/NexusKernel.java、src/nexus/ui/NexusMenu.java、src/nexus/selftest/ |
| T2-G | ast_analyzer / stub_eraser / coverage_checker | tools/ast_analyzer.py、stub_eraser.py、coverage_checker.py |
| T2-H | verify_docs + code_review.sh + 三文档骨架 | tools/verify_docs.py、scripts/code_review.sh、CHANGELOG.md、ANALYSIS_REPORT.md、DOCUMENTATION.md |
| T2-I | Bukkit/NetworkHooks/SimpleChannel UOE 消灭 | src/org/bukkit/Bukkit.java、src/net/minecraftforge/fml/network/ |
| T2-J | build.sh [0/8] 门禁 + split me/ichun | scripts/build.sh、scripts/split-kernel-api.py |
| T2-K | 自动恢复脚本 + 测试资产重拉（执行下载） | scripts/auto_recovery_check.sh、scripts/fetch_deps_and_assets.sh、progress/assets_inventory.json |
| T2-L | 双端联合测试 Harness | scripts/dual_end_test_runner.sh 及其配套 |

## 波次 2 后主代理管线（按序）
1. `python3 tools/behavior_upgrader.py --src src`（全量，幂等）
2. `ast_analyzer → stub_eraser` 循环至 0 发现
3. `coverage_checker` 确认 100%/empty=0
4. 回填三文档终态指标（真实数字）
5. `bash scripts/code_review.sh` → 5/5 PASS
6. `JDK=/home/z/my-project/tools/jdk21 bash scripts/build.sh` → BUILD OK
7. `java -jar dist/nexus-loader.jar --selftest` → ALL PASS
8. **每步里程碑立即 commit + push**

## 测试资产状态
- mods-pool/libs 已空；host jar/版本清单缺失；download/ 残留 16M 待盘点。
- 目标宿主：1.16.5 / 1.18.2 / 1.20.4 / 1.21.1 / 24w06a（红线 11）。

## 共享契约（所有子代理一致）
- `nexus.runtime.BehaviorProbe`：record(String,String) / granted(String) / <T> typedDefault(Class<?>) / <T> instance(Class<?>) / recordedCount() / tail(int)
- `nexus.core.VersionDetector`：UNRESOLVED="unresolved" / detect() / diagnostics() / detectedFrom()
