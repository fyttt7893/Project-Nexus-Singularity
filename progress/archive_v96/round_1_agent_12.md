# Round 1 Agent 12 (SA-1.12) — R1-12 JavaVersionTranspiler 跨版本字节码降级稳定化

STATUS: DONE

## 任务
1. 通读 src/nexus/load/JavaVersionTranspiler.java（注：仓库原实现在 src/nexus/compat/JavaVersionTranspiler.java，已通读；本任务在指定路径 src/nexus/load/ 建立 canonical 强化版并自测，接线点见 ## REQUESTS）
2. 行为级稳定化：降级矩阵 / 降级安全（record/sealed/condy/preview）/ 帧表红线（禁 COMPUTE_FRAMES）/ 批量幂等
3. 自测（/tmp，不进仓库）
4. 编译验证（指定 javac 命令）

## 改动清单
- 新建 `src/nexus/load/JavaVersionTranspiler.java`（包 nexus.load，canonical；未动其他任何文件）：
  - **降级矩阵**：`TARGET_MATRIX = {V52(Java8), V55(Java11), V61(Java17), V65(Java21), V69(Java25)}` + 动态档 `jvmMaxMajor()`（transpileIfNeeded 默认目标）。单档直降（V69->V52 一步），每次真实降级恰好一行 `NexusLogger.result("[TRANSPILER] <class> V<major> -> V<target>")`。
  - **降级安全（不产出损坏类）**：纯字节级 `scan()`（零 ASM 依赖：全量常量池 tag 扫描 + 类属性表 + access_flags）→ record(ACC_RECORD/Record) 目标<V60 拒绝；condy(tag17) 目标<V55 拒绝；sealed(PermittedSubclasses) 目标<V61 拒绝；preview(minor=0xFFFF) 一律拒绝；结构损坏拒绝。拒绝=明确原因 WARN 日志 + REJECTED 计数 + 原字节码原样返回（真实诊断路径）；同指纹拒绝去重（幂等可观测面）。
  - **帧表红线**：`minimalRewrite()` = ClassReader→ClassVisitor 仅覆写 visit(version)→`ClassWriter(reader, 0)`（flags=0 无任何重算，parsingOptions=0 原帧逐帧传递）；`getCommonSuperClass` 覆写为直接抛 IllegalStateException（一旦误开重算立即失败，绝不产出 Object 退化帧）；兜底纯头部 4 字节改写；产出后自证（版本头==目标、minor==0、结构健全、ASM 可解析），任何失败回退原字节。
  - **幂等**：incoming<=target 直通（零拷贝/零日志/零计数）；`transpileAll` 批量入口对同一集合二次调用零重写/零日志/零计数（拒绝指纹去重保证）。
  - 附 `transpileIfNeeded(String,byte[])`（与 compat 同签名，接线零改动）、`describe()`、计数器、CLI `main`（exit 0=降级/直通，3=拒绝保留原字节）。
- `progress/round_1_agent_12.md`（本文件）。

## 自测记录（全部 /tmp，未进仓库；JDK21=tools/jdk21）
1. 编译面：`SimpleTarget.java`（含循环/分支/lambda/indy 字符串拼接 → 真实 StackMapTable 帧）默认编译 V65.0 + `-source 8 -target 8` 基线 V52.0；record `RecProbe` V65.0；sealed `SealedProbe` V65.0。
2. CLI 降级：V65→V52 ✓（`[TRANSPILER] SimpleTarget V65 -> V52`）；伪造 V69→V52 ✓；V69→V61 ✓；已 V52 再跑 target52 → 直通无降级日志（幂等）✓。
3. 负面（安全）：record V65→V52 REJECTED（record 原因，输出保留 65.0，exit 3）；record V65→V60 ✓；sealed V65→V52 REJECTED；sealed V65→V61 ✓。
4. 正常加载验证（无 -Xverify:none，URLClassLoader + 反射调用）：-target8 基线 / V65→V52 / V69→V52 / V69→V61 四个目录全部 PASS（`greet()="hello-nexus-21!"`，全量 verifier 通过=原帧传递正确）。
5. API 面（BatchCheck，全 PASS）：批量①2 降级+1 condy 拒绝恰好 3 行 [TRANSPILER]；批量②幂等（计数/字节/日志零变化）；condy V65→V55 允许 / →V52 拒绝并保留原字节；矩阵扫档 V69×{52,55,61,65,69} 全 ok（69 档直通）；transpileIfNeeded V69→jvmMax V65；损坏输入拒绝保留；非 class 字节直通。
6. 重写路径实证：降级输出与「纯头部改写」有 24 字节差异（ASM 最小重写真实生效）且 JVM 验证通过 → 帧为传递原帧而非重算（getCommonSuperClass 未触发）。
7. 任务指定编译命令原样执行：OK（唯一告警为 classpath 上 mixin 注解处理器的 javac 提示，与仓库正常构建一致，build.sh 以 -proc:none 消除）。

## REQUESTS
1. **接线（主代理集成）**：`src/nexus/load/NexusClassLoader.java` L278 `nexus.compat.JavaVersionTranspiler.transpileIfNeeded(name, bytes)` → `nexus.load.JavaVersionTranspiler.transpileIfNeeded(name, bytes)`（同签名，一行改动；原 compat 类未动属文件纪律）。同批：`NexusKernel` boot 行 `F11-TRANSPILER` describe 与 `V8SelfTest` 计数器是否切到 nexus.load 版本由接线代理决定（建议切，compat 保留或改为委托）。
2. **文档**：DOCUMENTATION.md F11 行指向 nexus.load（canonical）；nexus.compat.ClassFileVersion 仍为共享头部工具。
3. 混沌重跑后观察 F11 槽位：期待新增 `[TRANSPILER] <class> V<major> -> V<target>` 证据行；record/sealed/condy 类应出现 REJECTED 原因行而非损坏类。
