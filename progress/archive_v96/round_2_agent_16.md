# Round 2 · Agent 16（SA-2.16 / Task R2-16）文档 Round 1 完成态收尾 + progress 索引

- STATUS: DONE
- 开始/结束: 2027-01-01 11:1x–11:3x UTC（本地会话）
- 职责范围: CHANGELOG.md / DOCUMENTATION.md v9.6 收尾、progress/INDEX.md 新建、tools/verify_docs.py 可运行性复核
- 约束遵守: 禁 git / 禁真实游戏 / 禁 build.sh 全程未违反；verify_docs.py 零改动（复核通过，无 bug 需修）

## 改动清单

1. `CHANGELOG.md` v9.6 条目收尾（保持既有粒度）：
   - 标题「Round 1 进行中」→「Round 1 完成，Round 2 进行中」。
   - 调度 bullet 补「完成并集成推送（commit 83d3bf18）」+ Round 2 进行中。
   - 原「状态：Round 1 In Progress（代码尚未入树）」bullet 重写为「Round 1 完成
     （16/16 子代理集成，commit 83d3bf18）」：入树清单（core/title-obf/title-mojmap/
     server-obf 四分片、`src/nexus/translate/NexusIRemapper.java`、
     `resources/nexus/obf/runtime_mappings.tiny`、`tools/ScreenCapture.java`）+
     门禁 7/7 / 构建 OK / 安装器 12/12（`scripts/test_installer.sh`）+ 集成期两处修正：
     （1）KernelConflicts——`src/nexus/translate/nsme/NsmeBridgeForgeNetwork.java`
     内核域字节码引用已下沉类触发 split-kernel-api 硬冲突审计（exit 4）→ 返回
     Object + 内核链加载器反射构造；（2）门禁 2 UOE 零容忍——
     `src/org/bukkit/UnsafeValues.java` 三处 NBT 编解码降级改专用异常
     NbtCodecUnavailableException（树内逐项核实后入档）。R1-16 REQUEST #2 的
     路径前缀补全随之落地。
2. `DOCUMENTATION.md`：
   - §2 Mixin 小节「Round 1 进行中/尚未入树」→「Round 1 已集成，commit
     83d3bf18」（分片/IRemapper 补全真实路径）；§2 表 nexus.load 行补
     JavaVersionTranspiler（F11 canonical，R1-12）/ JarJarExtractor（R1-8）/
     DropInSandbox（R1-9）/ EcosystemDetector（R1-11），nexus.compat 行改
     「F11 共享头部工具」（R1-12 REQUEST #2 落地）。
   - §2 新增「GL 垫片架构（F12）」段（GL11/GL13/GL20Bridge + GLDispatch
     MethodHandle 转发/降级、GLListBridge R2-14 扩面、src/org/lwjgl 影子垫片 +
     DisplayBridge GLFW 反射桥/无头桩化、GLConstants verifyAgainstHost）。
   - §5.2 追加 F12 验收命令与 `[F12-GL-MATRIX]` 证据行说明；§5.3 安装器
     断言口径 10/10 → 12/12（Round 1 集成实测）。
3. `progress/INDEX.md`（新建）：round_*_agent_* 全量索引表（轮次/代理/文件/
   标题/DONE|PARTIAL/REQUESTS 消账——消账判定全部基于树内接线点实测复核，
   逐文件注明承接关系）；快照时间 2027-01-01 11:25 UTC，Round 2 未建档代理
   （SA-2.2/2.4/2.10/2.13）显式列出；备注含指标漂移证据。
4. `tools/verify_docs.py`：未改动。两次运行：11:25 UTC checked=151 missing=0
   exit 0（28817/1408/25107/2302/7711 全一致）；收尾复跑 checked=160 missing=5
   ——missing 全为指标漂移（28839/2324/7712，Round 2 并行改码所致），文件引用
   检查 160/160 全 PASS（含本轮新增全部路径引用），错误信息可读。

## REQUESTS

1. **主代理（集成阶段）**：终态指标重算回填——本轮收尾时 verify_docs 已因并行
   改码漂移至 missing=5（文档 28817/2302/7711 vs 复算 28839/2324/7712），按
   流程在 Round 2 集成时统一重跑回填（INDEX.md 已注明「集成时重算」）。
2. **集成阶段复扫 progress/INDEX.md**：快照后 Round 2 新建档文件（SA-2.2/
   2.4/2.10/2.13）与状态翻转（IN_PROGRESS→DONE）需补录；建议每轮集成后由
   文档代理滚动维护。
3. **遗留 REQUESTS 未消账清单**（跨轮移交，详见 INDEX 表）：HostWeaver
   javadoc/注释残留（R1-15 #5、R1-1 #2——PresenceConfigPlugin/
   MixinDedicatedServer_V*/MixinClientPresence 等）；GL11/GL13/GL20 垫片
   （R1-13 #1，R2-2 领地进行中）；MixinConflictHandler 当前会话败方跳过织入
   钩子（R1-10 #1）；NexusKernel boot F11-TRANSPILER 计数切 nexus.load
   （R2-12 #1，NexusKernel 属主执行）。
4. Round 2 各子代理进度文件由其本人维护——本索引仅快照收录，不代改他代理
   状态列。
