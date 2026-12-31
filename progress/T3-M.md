# T3-M MixinConflictGuard 调和复查（完成）

- 时间线：2026-12-31T14:38:51Z 开始 → 2026-12-31T14:49:33Z 完成编译验证
- 环境：git main @91df4a3 起点；JDK /home/z/my-project/tools/jdk21；内存 3.9G（未全量 build，javac 单文件/单包验证 + 独立 harness 回测）
- 独占目录：`src/nexus/mixin/`（本任务实际改动仅 `src/nexus/mixin/MixinConflictGuard.java` 一个文件）
- 只读义务：`src/nexus/conflict/ConflictResolver.java`（跨包，未改动；接口缺陷见 §6）
- 命名勘误：任务描述中的 "MixinConflictHandler" 在代码库中不存在；实际类为 **MixinConflictGuard**（F4 面，F3 GUI 反射消费其 API）

## 1. 调解策略摘要（改后形态，代码即事实）

采集优先级（target 从哪来）：
1. 配置 JSON 显式 `targets` 数组（非标准声明面；官方 fixtures mixina/mixinb 依赖此面）
2. 标准面：`package` + `mixins`/`client`/`server` 类清单 + 包内其他 class —— ASM 解析 mixin 类字节码 `@Mixin(value/targets)` 注解取**真实被织入类**（sponge 注解为 RetentionPolicy.CLASS，落在 invisibleAnnotations，两面均查）
3. 兜底：全部无果的不透明配置退回包内类名登记（旧登记语义，防配置从矩阵消失）

冲突判定优先级（analyze，T3-M 后）：
1. **持久化禁用清单 > 一切**：被禁配置（菜单/GUI `disableMixin` 落 `config/nexus-conflicts.json`）退出冲突当事方集合
2. **方法级排他碰撞**：overwrite/redirect/modifyarg/modifyvariable/modifyconstant/modifyexpressionvalue 同目标同方法上 ≥2 个不同 mod —— 排他织入彼此不能共存（无论种类异同）→ 报 MIXIN_TARGET 冲突，证据含 method 与各 mod 织入种类
3. **仅可链式织入**（@Inject/@Accessor/@Invoker/@WrapOperation）：顺序注入共存（sponge HandlerList 链式语义），不仲裁，info 留痕 CO-EXIST
4. **不透明配置**（无方法级数据，如 fixture targets 数组）：保守类级仲裁（不能证明安全即报冲突，沿用旧行为）

禁用清单持久化：位置 `config/nexus-conflicts.json`（ConflictResolver.init(home)）；MixinConflictGuard 侧查询口 `isDisabled(modId, configName)`（ConcurrentHashMap 缓存 + refreshDisabled），菜单 `mixin disable/enable` 与 F3 GUI 复选框（GuiNexusConfig 反射）双向直连；describeMap 的 conflictMatrix 租户行追加 `[DISABLED]` 标记。

## 2. 双端真实数据回测（五宿主）

数据源：`results/dual_end/work/{1.16.5,1.18.2,1.20.4,1.21.1,24w06a}/nexus-report.json`（五宿主 mods 集完全一致，md5 同，16 jars；1.21.1 代表性回测全部宿主）。

| 指标（改前报告） | 数值 |
|---|---|
| mixinPipeline | 五宿主全部 ONLINE（hostMode=vanilla） |
| artifacts 带 mixinConfigs（fabric.mod.json 声明） | **0/16**（全部 Forge mod） |
| mixinMatrix.configs | 4（clumps/morph(1.16.5)/create/waystones，全部靠 jar 内 `.mixins.json` 后缀扫描发现） |
| mixinMatrix.targetsTracked | 73 —— **全部是 mixin 类自身名（假目标）**，见 §3-1 |
| mixinMatrix.conflictsFound / conflictMatrix | 0 / 空（五宿主一致） |
| conflicts.persisted/pending/resolved | 0/0/0（autoMode=true） |

改后同 16-jar 轮次 harness 复算（真实 jar 实测）：
- clumps → 1 个真目标（net.minecraft.world.entity.ExperienceOrb）+ 12 个方法织入点；morph(1.16.5) → 8 真目标（**MCP 命名空间**：net.minecraft.entity.Entity 等）+ 16 方法点；create → 49 真目标（mojmap 1.20.1）+ 71 方法点；waystones → 3 真目标 + 14 方法点
- 目标矩阵 73 假键 → **61 个真实 MC 类**；四 mod 之间无共享目标键（原因：morph 是 MCP 名（net.minecraft.entity.Entity），create/clumps/waystones 是 mojmap 名（net.minecraft.world.entity.Entity）——同一逻辑类的映射命名空间不同，见 §5-3）
- 该 mod 集本来就不构成跨 mod 目标冲突（conflictsFound=0 是真实结论，而非检测失效——改前无法证明这一点）

## 3. 审计结论

**a) 同 target 同方法同注入点（@Inject 同 method 同 at）**
- 改前：类粒度仲裁 + 检测结构性失效（见 1），任何共租即"整配置禁用"过度仲裁；@Inject 本可链式共存却被仲裁。
- 改后：@Inject/@Accessor/@Invoker/@WrapOperation 共存（顺序注入），不仲裁不报告（info 留痕）；overwrite/redirect/modify 家族同方法跨 mod 才仲裁。行为级证据（合成 jar 实测）：
  - Host 上 modp/modr/modz @Inject + modq @Overwrite + mods @Redirect：判 **method=tick modq:[overwrite] mods:[redirect]** 排他碰撞 → 冲突
  - Host2 上 modt/modu 双 @Inject → CO-EXIST 不报
  - Host3 上 modv/modw 双 @Redirect 同方法 → 冲突（method=stop）

**b) 禁用清单持久化重载幂等性**
- 改前缺陷①（我的独占面）：analyze() 无条件 record() → ConflictResolver.resolve() 的持久化命中分支**不清理 PENDING**（该类在只读包）→ 重启后 pending 重复报告同一冲突。
- 改前缺陷②（只读包）：ConflictResolver 两套键命名空间永不相交——resolve() 持久化键 `MIXIN_TARGET|mixin:<target>|<modA,modB>`，mixinDisabled() 查询键 `MIXIN_TARGET|mixin:<configName>|<modId>` → 自动 DEFAULT DISABLE_MIXIN 决策对查询面/GUI 复选框永远不可见（显式菜单禁用不受影响，disableMixin/enableMixin 与 mixinDisabled 三者键一致）。
- 修复（我方）：analyze() 对已有持久化决策的冲突**不再 record()**（仅返回给内核 resolve() 做 RESOLVED 记账）→ 重启后 pending=0，日志改发 "already decided (persisted) -> auto-apply, not re-recorded"。harness PASS 2 实测 pending-after=0 ✓。缺陷①的根因分支在 ConflictResolver（接口报告 §6）；缺陷②无法在我方包内修复（键格式归属 ConflictResolver）。
- 另：当事方集合改用 TreeMap（排序）——fingerprint 跨运行稳定（mod 扫描顺序变化不再改变 parties 顺序）。

**c) mixin 配置 json 解析失败优雅跳过**
- 单配置外层 try/catch Throwable → warn 后跳过（改前已有）；改前缺口：根非对象静默抛异常进同一 catch（可接受）、`targets`/`mixins` 数组内单条目类型错误会中止整配置、被引用配置缺失是静默 continue 无可见性。
- 修复（行为级）：根非对象显式 warn（"root is JsonArray (object expected)"）；数组条目逐条校验 isString/isNumber，坏条目跳过整条而非整配置；被引用配置缺失 warn "not present in jar (skipped, mod load continues)"。harness 实测：截断 JSON（x.mixins.json）/数组根（y.mixins.json）/引用缺失（z.mixins.json）三者全部 warn + 跳过，同 jar 其余配置正常入矩阵，mod 加载不阻断 ✓。

**结构性缺陷（根因，改前 §2 数据实锤）**：sponge 标准 mixin 配置无顶层 `targets` 字段——真实 4 配置全部走 `package` 分支，矩阵记录的是 mixin 类自身名（com/simibubi/create/.../ArmorTrimMixin），不是被织入目标类 → 跨 mod 目标冲突检出**恒为 0**（73 键全是假目标，multi-tenant=0 与五宿主报告 conflictsFound=0 一致但语义完全不同：改前是检测不存在，不是无冲突）。真目标只存在于 mixin 类字节码 @Mixin 注解，从未被解析。**已修复**：ASM 解析后矩阵键即真实 MC 类名。

## 4. 修复清单（全部在 src/nexus/mixin/MixinConflictGuard.java，单文件，行为级）

| # | 缺陷 | 修复 | 证据 |
|---|---|---|---|
| 1 | 目标检测结构性失效（矩阵键=mixin 类名，真目标从未解析） | parseMixinClass：ASM 读 mixin 类字节码 @Mixin(value/targets) 取真目标；invisible+visible 双注解面 | create 49/morph 8/clumps 1/waystones 3 真目标；矩阵 73→61 真键 |
| 2 | 无方法级仲裁粒度（整配置级禁用，过度仲裁） | collectMethodWeaves：@Inject/@Overwrite/@Redirect/@ModifyArg/@ModifyVariable/@ModifyConstant/@Accessor/@Invoker/MixinExtras(@ModifyExpressionValue/@WrapOperation) → target→目标方法名→织入种类；scanWeaves 分级判定（排他碰撞才仲裁，链式共存不仲裁） | Host 冲突命中 method=tick（overwrite vs redirect）；Host2 双 Inject 判共存 |
| 3 | method 选择器解析缺陷（两轮自测迭代） | 目标方法名取自注解 method 属性（"tick"/"tick()V"/"a.b.C.tick(Lx;)V"/';'多选择器，仅切括号外 ';'），无属性时回退 mixin 方法名（@Overwrite 语义） | clumps weaves=canMerge/playerTouch/repairPlayerItems[modifyvariable,inject]/merge...（改前出现 ")Z"、"II)Z" 垃圾键已清除） |
| 4 | 幂等缺口：持久化决策命中后 PENDING 不清理（重复报告） | analyze()：hasPersistedDecision → 不 record，仅返回交内核 resolve() 记 RESOLVED | harness PASS 2：conflicts returned=3, pending-after=0 |
| 5 | "被禁配置下次启动自动跳过"类 javadoc 声称无实现（禁用清单无执行点） | analyze() 当事方集合剔除 isDisabled 配置（矩阵显示保留 [DISABLED] 标记，GUI 仍可再启用） | harness PASS 3：禁 modq 后 Host 排他仅剩 mods 一方 → 冲突消失 |
| 6 | parties 顺序非确定（HashMap）→ fingerprint 跨运行漂移 | byMod 用 TreeMap，parties/detail 均按 modId 排序 | fingerprint = MIXIN_TARGET\|mixin:Host\|modp,modq,modr,mods,modz（排序稳定） |
| 7 | JSON 健壮性/可见性（§3c） | 根类型/条目类型/引用缺失三类 warn + 粒度化跳过 | modx/mody/modz 三坏 jar 全部优雅跳过 |
| 8 | 报告面信息不足 | describeMap 新增 coExistTargets/methodLevelConflicts/opaqueConflicts；conflictMatrix 租户标 [DISABLED] | 见 harness PASS 1 输出 |

未动（明确不改）：safeTransform / MixinSupport（F4 事中防护已正确）；configsOf（无调用方的公开 API，保留）；ConflictResolver（只读）。

## 5. 回测中发现的跨面问题（本任务不改，供后续任务/主代理）

1. **ConflictResolver 键命名空间断裂**（§3b 缺陷②）：resolve() 持久化键 vs mixinDisabled 查询键永不相交 → 自动 DISABLE_MIXIN 决策永远不可见/不可执行。修复需在 ConflictResolver 内统一键格式（或 mixinDisabled 增加按 target+parties 的第二查询面）。
2. **resolve() 持久化分支不清 PENDING**（§3b 缺陷①）：我方已用"不重复 record"规避用户可见面，但 ConflictResolver 直连消费方（GUI pending 列表等）仍应在该分支 `PENDING.remove(c)`。
3. **映射命名空间分裂**：morph(MCP) 与 create/clumps(1.20.1 mojmap) 织入同一逻辑 MC 类（Entity/LivingEntity/Player）但矩阵键不同 → 跨版本 mod 组合的目标冲突检测需经 TranslationEngine 统一命名空间（跨包，超出本任务）。
4. **mod 的 mixinConfigs 无 Nexus 侧执行点**：vanilla 模式 mod mixin 本就不由 Nexus 织入（白名单仅自有 Sentinel/presence）；fabric host 模式整 jar 委托宿主。禁用清单目前是"仲裁+显示"面；真正对宿主委托路径的执行（如委托前剔除被禁配置）属 NexusKernel 委托步骤，跨包不改。
5. 观察项：控制台输出 "[modp" 渲染为 "odp" —— 沙箱日志捕获对 `[m` 序列的吞字（SGR 解析误伤），持久化文件/fingerprint 不受影响（CONFLICT 行无括号前缀完好）。

## 6. ConflictResolver（只读）接口报告

- 位置：`src/nexus/conflict/ConflictResolver.java`；持久化：`<home>/config/nexus-conflicts.json`，Gson `Map<fingerprint, Decision{action,winner,decidedBy,decidedAt}>`，init(home) 载入，resolve/disableMixin/enableMixin 落盘。
- MIXIN_TARGET 默认策略：`DISABLE_MIXIN`，winner=parties.get(0)（现在经我方排序后=字典序第一方）。
- 缺陷面（见 §5-1/§5-2）：`mixinDisabled(modId, configName)` 键格式 `MIXIN_TARGET|mixin:<configName>|<modId>` 与 `Conflict.fingerprint()`（`type|mixin:<target>|<逗号parties>`）不相交——显式菜单禁用链路自洽，但 resolve() 产物不可查询；resolve() persisted 分支无 `PENDING.remove(c)`。建议下一迭代在 ConflictResolver 内修（两处各一行级改动），GUI 复选框即可反映自动决策。

## 7. 编译与测试证据

- 编译（javac 单文件+单包，禁全量 build 约束下）：
  - `javac -encoding UTF-8 -nowarn -proc:none -cp lib/gson.jar:lib/asm.jar:lib/asm-tree.jar:lib/asm-commons.jar:lib/asm-util.jar:lib/sponge-mixin.jar -sourcepath src -d /tmp/t3m-final src/nexus/mixin/*.java src/nexus/mixin/client/*.java src/nexus/mixin/server/*.java`
  - 2026-12-31T14:49:33Z：**OK（58 classes）**（隐式闭包含 ConflictResolver/ModArtifact/NexusLogger/MixinSupport 等）
- 行为级 harness（/tmp/t3m-test/TestGuard，非真实游戏测试：真实 4 jar + 官方 fixture-mixina/mixinb + 8 合成方法级 jar + 3 坏配置 jar）：
  - PASS 1：Host(method-level, evidence=modq:[overwrite] mods:[redirect]) / Host3(双 redirect) / fixture(不透明类级) 3 冲突；Host2 双 @Inject 判 CO-EXIST；矩阵 65 真键；describeMap coExistTargets=1, methodLevelConflicts=2, opaqueConflicts=1
  - PASS 2（重启模拟：re-init 载入 3 决策 + 再 analyze）：conflicts returned=3, **pending-after=0（幂等 ✓）**，全部走 auto-applied persisted
  - PASS 3（disableMixin(modq)+refreshDisabled+再 analyze）：Host 冲突消失（排他仅剩一方 → CO-EXIST）✓
  - PASS 4：isDisabled(modq,q.mixins.json)=true ✓
  - 坏配置三连：warn+跳过、同 jar 其余配置正常 ✓
- 门禁局部复验（仅本包/本文件，全量 build 未跑）：
  - `ast_analyzer.py src/nexus/mixin`：8 files/89 members，六类全 0 ✓
  - `coverage_checker.py src/nexus/mixin`：100.000%，empty=0 ✓
  - 门禁2 marker 扫描（MixinConflictGuard.java）：0 命中 ✓
  - `stub_eraser.py --check`：0 rewritten ✓
  - `verify_docs.py`：missing=12 均为**并行子代理在途改动**造成的全仓数字漂移（files 7433→7436 等，非本任务引入；本包扫描全绿）
- 注意：工作树含多个并行 T3 子代理改动（git status 多文件 M）；本任务触碰面仅 `src/nexus/mixin/MixinConflictGuard.java` + 本报告。未 commit（按约束）。

## 8. 下一步（建议）

1. ConflictResolver 两处一行级修复（§6）→ GUI 复选框可见自动决策
2. 主代理全量 build + selftest + 双端重跑（预期 nexus-report.mixinMatrix.targetsTracked 73→61 真键、新字段 coExistTargets/methodLevelConflicts/opaqueConflicts 落地；fixture 冲突对仍应产生 CONFLICT-DETECTED + nexus-conflicts.json 持久化）
3. 跨命名空间目标归一（TranslationEngine 联动，§5-3）
