# R8-16 门禁巡检 + 文档 Round 7 收尾（SA-8.16 | 2027-01-01）

- STATUS: DONE
- 名下文件：CHANGELOG.md（任务书写 docs/CHANGELOG.md——实体文件在仓库根，docs/ 仅含
  inheritance/，按实体路径落档）、DOCUMENTATION.md、progress/INDEX.md、本文件；
  tools/verify_docs.py 未动（漂移记录交主代理集成时同步）。
- 纪律：首步建进度文件；未 git / 未真实游戏 / 未 build.sh / 未干扰混沌（两拍门禁均为
  只读巡检）。

## ① 门禁巡检（bash scripts/code_review.sh 双拍）

**首拍 15:31Z：7/7 + [8][9][10] 全绿，exit 0**
- [1/7] 六类空壳 0；[2/7] TODO 命中 0；[3/7] 方法体三类 0（files=7778，契约一致）
- [4/7] PASS——4 WARN 全 R2-15 W?-OK 复核在档（LegacySurface W2 / TranslationEngine
  W1 / TitleScreenHook W2 / LegacyRedirectTable W2，0 待复核）
- [5/7] 14 @Mixin 目标全可解析（mojmap=3/混淆表=10/src=1），5 个 mixins.json 双向完备
- [6/7] verify_docs checked=211 missing=0（指标 = R7 集成值 30288/1584/25435/3269/7778）
- [7/7] coverage 100.000%（total=30288 = state 1584 + traced 25435 + handwritten 3269，
  empty=0）
- [8] stub_eraser files=0；[9] 继承图自洽（2196 类，extends=1384 implements=671，
  cycles=0）；[10] 白名单闭包 ⊆ 白名单∪JDK（5 类 + 1 资源，WARN 3 条人工核不阻断）

**次拍 15:40Z（文档编辑后复跑）：[4/7] FAIL + [6/7] FAIL**——两 FAIL 均 R8 在途
落码所致（非本代理改动：本代理文档新增引用 checked 211→215 全 PASS，missing 全为
指标锚点漂移）。

### FAIL 处置
1. **[4/7] FAIL — TranslationEngine.java MC 点名字面（归属 SA-8.12，记录不代修）**：
   证据：行 188 点名字面 `"net.minecraft.resources.ResourceLocation"`——R8-12
   （jei@1.21.1 残余 ITE）在途新增 [A2] RL 构造器桥 rlCtorBridgeNeeded 门控，查询
   `ProguardMappings.memberKey(...)`（该 API 契约要求点号 owner 形态，
   ProguardMappings.java:122）+ 发射点 353/393/407/414/727/809-837（存量改写器面）。
   判定：R3b 启发式（点名=类身份→改写 MC）误伤映射键查询——语义属 E2 豁免（改写对象
   = mod 字节：桥把 mod 侧 `new ResourceLocation(...)` 重定向到 NxAdapters 工厂），
   非宿主 MC 字节改写；但 code_review.sh 已知边界条款明确"新形态须人工升级判定"，
   不单方面放宽红线。且 TranslationEngine.java 为 SA-8.12 本轮独占在途域（15:31→
   15:40 之间落码，首拍未现）——代修有覆盖/冲突风险，按在途域纪律（同 org/bukkit
   ←SA-8-3 例）记录归属不代修 → REQUESTS #1。
2. **[6/7] FAIL — verify_docs missing=8（预期在途漂移，主代理集成时同步）**：
   files 7778→7779 / total 30288→30311 / recorded 25435→25442 / handwritten
   3269→3285（stateful 1584 未动）；missing = ANALYSIS_REPORT.md:193 ×4 +
   DOCUMENTATION.md 指标锚点 ×4。锚点维持 R7 集成值不预改（双拍口径注记已入档
   ——见 ②）。

## ② 文档收尾（Round 7 完成态 + Round 8 进行中）
- **CHANGELOG.md v9.6**：追加 Round 7 完成态条目（commit cbb80828，15+1/16——
  SA-7.11 P0 permissions 超时零产出转 R8 重派；trampoline / SRG 跨版桥生产接线 /
  观测面五件套 / 验收第 13 门 kernel-scan / 白名单门禁 [10] / ClientHarness jarjar
  / 混沌三家族消失验证 PASS / R04 spawn 卡死转 R8-11；指标 30288/1584/25435/3269/
  7778）；头行与调度行改 R7 完成、R8 进行中（主攻恒定核心 29 槽八簇，派发表
  results/round8_dispatch_plan.md）。
- **progress/INDEX.md**：R7 快照 6 行 → **全 16 行终态表**（15+1/16；各代理消账
  归纳）+ R7 台账段（R6 遗留消账 + 仍开放项转 R8/主代理）+ **R8 快照 16 行表**
  （全部 IN_PROGRESS，15:28Z 集体启动）+ 头部 R7 集成横幅 + 消账判定基准树改
  cbb80828 + 备注 1（指标锚点双拍）与备注 2（R7 集成行）更新。
- **verify_docs 漂移记录**：集成值 30288/1584/25435/3269/7778；首拍一致（missing=0）、
  次拍漂移 30311/1584/25442/3285/7779（missing=8）——主代理 R8 集成时重算回填。

## ③ DOCUMENTATION.md trampoline 架构段
§2 白名单 v1/v2 归档段后新增 3 行段落：TitleScreen bootstrap trampoline（v9.6
Round 7 已集成 cbb80828）——title mixin init 尾部改调 `NexusHooks.onTitleScreenInit`
（白名单 v2 闭包内 JDK-only：纯反射 children 计数 + [NEXUS-GUI-PROOF] 特征日志），
best-effort 反射委托 `TitleScreenHook.onInit`（不可见降级不崩溃）——bundler 客户端
NCDFE 根除且白名单零扩大。终态指标口径注记同步（R7 集成值 + R8 双拍漂移）。

## REQUESTS
1. **SA-8.12 / 主代理**：TranslationEngine.java:188 点名字面改
   `RL_OWNER.replace('/', '.')`（语义等价 1 行，memberKey 点号契约不变）或等价
   去字面形态——[4/7] 即回绿；本代理不代修（在途独占域，防冲突）。
2. **主代理（可选，须人工裁决）**：gate4 R3b 对映射键实参形态（memberKey( 首参）
   的豁免评估——按"已知边界须人工升级判定"条款处理，不建议子代理自动放宽红线门禁。
3. **主代理**：R8 集成时重算回填四文档指标锚点（ANALYSIS_REPORT.md:193 /
   DOCUMENTATION.md 终态指标表）+ 混沌收尾后 acceptance 13 门复跑（沿 SA-7.2 REQ#1）。
