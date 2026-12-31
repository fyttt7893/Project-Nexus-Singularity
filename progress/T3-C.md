# T3-C Forge 生态失败基线（重型 mod 家族）——纯分析

- 任务：80 槽双端（5 宿主 ×16 槽）Forge 系失败槽逐个提取 → 错误家族归类 → T3-A 继承链修复覆盖面预测 → 运行时真值集 TSV
- 约束遵守：未改 src/ tools/ 任何文件；未 git commit/push；未跑游戏；未跑全量 build（工作树中其他并行子代理的 src/ 修改与本任务无关，本任务只读）
- 产物：
  - `scripts/t3c_extract.py`（提取器，只读，幂等可重跑）
  - `results/dual_end/verify_constraints_runtime.tsv`（T3-A 运行时真值集，**25 行，五宿主全覆盖**）
  - `results/dual_end/t3c_forge_failures.json`（服务端 55 + 客户端 55 槽机器可读清单，含 src/两 jar 装载面核对）
- 数据源：`results/dual_end/work/*/nexus-report.json`（服务端）+ `work/*/client/*/client-harness-report.json`（客户端探针，五宿主均真实现态）+ plan.json/dual_*.json/run_all.log/run_1165_fix.log + src/ dist/ 语料 jar（只读）

---

## 1. 已完成（时间线）

| 时间(UTC) | 内容 |
|---|---|
| 14:20–14:30 | 读 MAIN/summary/plan/dual_*，确认 16 槽全 Forge 生态（MITE/BTW=dropin RECOGNIZED_ISOLATED，不占失败面）；55 BOTH_FAIL 全为 Forge 系 |
| 14:30–14:40 | **发现服务端五宿主数据状态分裂**（§2.1）：1.16.5=dist 修复后重跑，4 宿主=修复前残影 |
| 14:40–15:00 | 服务端逐槽根因解析 + 家族归类；源码级根因定位（StubGenerator/装载器/映射链），全部带 zip/javap/常量池实证 |
| 15:00–15:25 | 客户端探针挖掘（work/*/client/）：**五宿主均真实现态**，产出第 4 个 VerifyError 约束对（Mekanism）+ create 客户端 jarjar 缺提取证据 |
| 15:25–15:40 | `t3c_extract.py` 成型（服务端+客户端+语料字节码超类/接口推导），TSV 25 行落盘；本报告 |

## 2. 发现的问题

### 2.1 【关键·数据质量】服务端五宿主数据状态分裂——44 槽中 24 槽是"装置残影"
- 1.16.5 报告 = 13:56 `run_1165_fix.log` 重跑，stage 有 `dist→ROOT/dist` 软链；1.18.2/1.20.4/1.21.1/24w06a = 13:51–13:53 旧态，stage 无软链（ls 实证）→ bay 无 nexus-api.jar → CNFE 泛滥
- **逐类实证**：4 残影宿主 CNFE 的全部缺失类（Entity/command.ICommand/creativetab.CreativeTabs/data.IDataProvider/util.IStringSerializable/ModelFile/ForgeChunkManager$LoadingValidationCallback）**全部存在于 dist/lib/nexus-api.jar**（JSON inApiJar=True 逐条核对）；1.16.5 同 mod 均走到更深失败
- 残影分布：每残影宿主 11 失败槽中 6 槽残影（Clumps/Mekanism/Morph-1.12.2/SRParasites/TConstruct/create），5 槽真实现态（PortalGun×2/Morph-1.16.5/jei/waystones——Logger/IOUtil 桩在 nexus-loader.jar 内核链，mezzdev/blay09 两 jar 皆无，与 dist 无关）
- **客户端探针无此问题**（classpath 完整）→ 五宿主真实现态家族由客户端证据实证（§2.3）；summary.json 的 55 BOTH_FAIL=31 真实+24 残影，**T3-A 验收前必须重跑 4 残影宿主**（当前 runner L237-240 已无条件建软链，重跑自愈）

### 2.2 真实现态失败家族与根因（每家族附证据链）

| 家族 | mod（槽） | 服务端表现 | 客户端表现（5 宿主实证） | 根因（实证） |
|---|---|---|---|---|
| **F1 VerifyError-继承链** | Clumps(1.16.5) | VerifyError @1.16.5（Bad type on operand stack） | 同错 ×5 宿主 | 桩 `ExperienceOrbEntity` 无 extends Entity（`src/.../ExperienceOrbEntity.java` 实证 `public class X {`）；mod 类 EntityXPOrbBig extends ExperienceOrbEntity（javap） |
| | TConstruct(1.16.5) | VerifyError @1.16.5（Bad return type） | 同错 ×5 | 桩 `FlowingFluidBlock` 无 extends Block（src 实证） |
| | Mekanism(1.20.1) | （走不到：先 NSME） | **VerifyError ×5**（ReloadListener 不可赋值给 PreparableReloadListener） | 桩 `ResourceManagerReloadListener` 裸接口无 extends；且 `PreparableReloadListener` 桩**形态错**（生成成 class，真实为 interface）→ T3-A 注入时须同步修形态，否则 interface extends class 编译失败 |
| **F2 NSME-SRG 成员映射** | Mekanism(1.20.1) | NSME `x.m_137492_(String, vk)` @1.16.5 | （客户端先死于 VerifyError） | 原始字节码=`net/minecraft/Util.m_137492_(String, ResourceLocation)`（mojmap 类名+SRG 方法名=1.20.1 Forge 运行时格式）。运行时：类主已映射（1.16.5 map L447 `net.minecraft.Util -> x`）、描述符已映射（ResourceLocation→vk），**方法名（SRG）未映射**——宿主成员表按 mojmap 名（makeDescriptionId→a）键控，SRG 键 m_137492_ 缺失；SRG 数据在手未生效（data/mappings/mcp_config_1.20.1.zip joined.tsrg 有 `a(...) m_137492_`） |
| **F3 NSME-桩缺失/陈旧** | Morph-1.12.2 / PortalGun-1.10.2 / PortalGun-1.12.2 | NSME `Logger.createLogger(String)` ×5 宿主（服务端实证：1.16.5 真值 + 4 残影宿主同错） | 同错 ×5/each | 桩 `src/me/ichun/.../Logger.java` 仅 3 实例方法（error/info/warn）；语料 jar（Morph/PortalGun 自身）字节码含 createLogger 调用（zip 扫描实证）→ 双重根因：①StubGenerator `existsInSrc` skip：语料 12:32–12:34 扩容（75 jar）后 13:29 重生成时旧桩被跳过不刷新 ②RefVisitor.visitMethodInsn 不记录 INVOKESTATIC |
| **F4 ICCE-静态性** | Morph-1.16.5 | ICCE `IOUtil.extractFiles` Expected static ×5 宿主 | 同错 ×5 | 桩 `public int extractFiles(...)`=实例（stubSignatureLine 实证）；mod invokestatic → ICCE。根因=F4：RefVisitor 不记录 INVOKESTATIC → 一律生成实例方法 |
| | SRParasites(1.12.2) | ICCE @1.16.5（FluidRegistry.enableUniversalBucket）；残影宿主 CNFE | 同错 ×5 | 桩 `public void enableUniversalBucket()`=实例（src 实证）；SRPMain.<clinit> invokestatic |
| **F5 NSFE-SRG 字段+jarjar 未扫** | create(1.20.1) | NSFE `CreativeModeTabs.f_256750_` @1.16.5 | **CNFE `com.tterrag.registrate.AbstractRegistrate` ×5**（客户端 harness 未提取 jarjar） | f_256750_ 引用位于 create jar 的 **META-INF/jarjar/Registrate-MC1.20-1.3.3.jar→AbstractRegistrate.class**（zip 实证）；StubGenerator.scan 只扫顶层 .class → 该字段永不入语料面；桩仅 f_256725_…f_257028_。客户端侧 EntrypointInvoker 未做 extractJarJar（服务端 ForgeKernel 有）→ 双根因 |
| **F6 CNFE-白名单缺口** | jei(1.20.1) | CNFE `net.mezzdev.config.api.Configs` ×5 宿主 | 同错 ×5 | src/无、nexus-loader.jar 无、nexus-api.jar 无；①GENERATE_PREFIXES 白名单无 `net/mezzdev/`（jei 引用面在语料但不生成）②mezz_config 库不在 data/components（DependencyMount 日志实证）③依赖池未 staged（stage data/ 只有 mappings） |
| | waystones(1.20.1) | CNFE `net.blay09.mods.balm.api.Balm` ×5 宿主 | 同错 ×5 | 同白名单缺口；**balm-forge-1.20.1-7.3.44.jar 实际在 data/components（含真类）**——依赖池未 staged 进 stage + findPoolDependency 找 $STAGE/data/components 落空 → 未挂载 |

桩面装载分布（解释家族宿主无关性）：Logger/IOUtil/FluidRegistry 桩在 **nexus-loader.jar**（内核链，五宿主可见）→ F3/F4 五宿主同错；MC 桩（Entity/Block/ExperienceOrbEntity/FlowingFluidBlock/ReloadListener 系）在 **nexus-api.jar**（bay 本地）→ F1 依赖 dist 软链（1.16.5 服务端+全部客户端可见）；mezzdev/blay09 两 jar 皆无 → F6。

### 2.3 客户端探针（work/*/client/）——残影宿主真值来源
五宿主 ×16 槽客户端探针 55 失败，家族分布（按 mod 聚合，全部 ×5 宿主一致）：
VerifyError: Clumps/TConstruct/Mekanism；NSME: Morph-1.12.2/PortalGun×2；ICCE: Morph-1.16.5/SRParasites；CNFE: create(AbstractRegistrate)/jei(mezzdev)/waystones(balm)。
→ 与服务端 1.16.5 真值逐 mod 一致（除 Mekanism 客户端更深=VerifyError、create 客户端更浅=jarjar CNFE 两处分叉）。

## 3. VerifyError 约束对（T3-A 运行时真值集）

`results/dual_end/verify_constraints_runtime.tsv`（value_type \t expected_type \t mod \t host；全五宿主合并去重，25 行=15 原始+10 桩层推导，全部真实提取）：

**原始运行时对（3 对 ×5 宿主）：**
```
com.blamejared.clumps.entities.EntityXPOrbBig  → net.minecraft.entity.Entity                     （Clumps, Bad type on operand stack, Clumps.update @161 invokevirtual）
net.minecraft.block.FlowingFluidBlock          → net.minecraft.block.Block                       （TConstruct, Bad return type, TConstruct.missingBlock @862 areturn）
mekanism.common.ReloadListener                 → net.minecraft.server.packs.resources.PreparableReloadListener （Mekanism, Bad type on operand stack, Mekanism.addReloadListenersLowest @5 invokevirtual，客户端探针）
```
**桩层推导对（T3-A 需 emit 的 extends，语料 jar super_name/interfaces 实证）：**
```
net.minecraft.entity.item.ExperienceOrbEntity              → net.minecraft.entity.Entity                       （Clumps：EntityXPOrbBig 的 super）
net.minecraft.server.packs.resources.ResourceManagerReloadListener → net.minecraft.server.packs.resources.PreparableReloadListener （Mekanism：ReloadListener 的 implements；真实 1.20.1 两均 interface）
```
- 推导规则：超类路径优先（类→类合法）；仅当值类型 super=Object 时取 implements 路径（此时期望类型必为接口）；已过滤 iface→class 非法对（如 IEntityAdditionalSpawnData→Entity 已弃置）
- **形态警告**：`PreparableReloadListener` 桩现为 class（kind=2）而真实为 interface——T3-A 注入 `ResourceManagerReloadListener extends PreparableReloadListener` 前必须修正形态（MAIN.md 已列"接口/类形态一致性"，此处给出具体命中实例）
- 每宿主去重后各 5 行（3 原始+2 推导），主机列 1.16.5/1.18.2/1.20.4/1.21.1/24w06a 全覆盖

## 4. 预测：T3-A 继承链修复覆盖面

重跑后（T3-A 前）服务端预测分布（由客户端实证外推）：F1 VerifyError×10（Clumps/TConstruct×5，Mekanism 服务端先遇 F2）+ F2×5 + F3×15 + F4×10 + F5×5 + F6×10 = 55。

| 家族 | 槽数 | T3-A 本体（emit extends/implements） | 说明 |
|---|---|---|---|
| F1 VerifyError | 服务端 10 + 客户端 15 | ✅ **直接覆盖**（4 约束对注入后赋值链成立） | 消除后暴露次级失败（SRG 调用面/mantle 面/行为层），Clumps 桩已含其调用的 func_ 方法（语料引用生成，抽查 2/2 对齐），TConstruct/Mekanism 待重跑观察 |
| F2 NSME-SRG 成员 | 5 | ❌ | 运行时成员表需并入 mcp_config joined.tsrg（srg→obf）或 remapForgeSrgForHost 成员级执行（T3-O/N 域） |
| F3 NSME-桩缺失 | 15 | ❌（本体）⚠️（窗口） | 若重生成绕过 existsInSrc 刷新旧桩，createLogger 会被生成——但无 INVOKESTATIC 记录则生成实例方法 → NSME 变 ICCE 仍失败 |
| F4 ICCE-静态性 | 10 | ❌ | INVOKESTATIC→static 发射（GETSTATIC→static 字段已有先例，方法侧缺失） |
| F5 NSFE+jarjar | 5 服务端（客户端另有 5 CNFE） | ❌ | StubGenerator 扫 META-INF/jarjar|jars 内嵌 jar +（或）SRG 字段运行时映射 + 客户端 harness 补 extractJarJar |
| F6 CNFE-白名单 | 10 | ❌ | GENERATE_PREFIXES 加 net/mezzdev/、net/blay09/ + 依赖池 staged 进 dual_end（balm 即真 jar 挂载；mezz_config 需资产补拉） |

**净预测**：T3-A 本体直接消灭 F1（双端 25 槽侧面；单计服务端槽 10/55=18%）；F3+F4=25 槽可由"T3-A 重生成窗口"顺带解决（前提：静态性+桩刷新入策略，建议并入 T3-A 交付或独立快随）；F2/F5/F6=20 槽+客户端 create 5 槽需独立修复。回归哨兵：spark×2/Clumps-1.20.1（DUAL_OK×5）与 MITE/BTW（RECOGNIZED_ISOLATED）不得倒退。

## 5. T3-A 后仍需独立修复项（优先级）

1. **P0 INVOKESTATIC→static 方法生成**（tools/StubGenerator.java RefVisitor.visitMethodInsn 增记 opcode==INVOKESTATIC；generate() 发射 static）——覆盖 F4×10 + F3×15 的方法存在性
2. **P0 桩刷新策略**（existsInSrc skip 致语料扩容后旧桩永不更新——Logger 3 方法实证；生成头标记的桩可安全重建）
3. **P0（流程）4 残影宿主重跑**——否则 24 槽验收无真值（runner 已自动建 dist 软链）
4. **P1 GENERATE_PREFIXES 白名单扩容**（net/mezzdev/、net/blay09/）+ dual_end 依赖池 staging（data/components→$STAGE/data/components，balm 真类可直接挂载）——F6×10
5. **P1 SRG 成员运行时映射**（成员表并入 joined.tsrg srg→obf 面，数据已在手）——F2×5（Mekanism 服务端）
6. **P2 StubGenerator 扫 jarjar 内嵌 jar**（META-INF/jarjar/*.jar 递归）——F5 服务端根因；**P2 客户端 harness 补 extractJarJar**——create 客户端 CNFE
7. **P2 形态修正**：PreparableReloadListener class→interface（T3-A 形态消解的已知命中案例）

## 6. 验收对照表（T3-A 修复 + 全宿主重跑后逐槽核对）

| 槽（mod） | 现真值（服务端 1.16.5 / 客户端×5） | T3-A 后预期 | 通过判据 |
|---|---|---|---|
| Clumps-6.0.0.28 | VerifyError / VerifyError | **双端 VerifyError 消失**，进次级或 DUAL_OK | 诊断无 `not assignable to 'net/minecraft/entity/Entity'` |
| TConstruct-1.16.5 | VerifyError / VerifyError | 同上 | 无 `Bad return type…FlowingFluidBlock` |
| Mekanism-1.20.1 | NSME x.m_137492_ / **VerifyError** | 服务端 NSME 不变（F2 独立）；**客户端 VerifyError 消失** | 客户端无 `ReloadListener…not assignable` |
| Morph-1.12.2 / PortalGun×2 | NSME createLogger 双端×5 | 本体不变；含静态性+桩刷新则 `<clinit>` 通过 | 诊断无 createLogger |
| Morph-1.16.5 / SRParasites | ICCE static 双端×5 | 不变（除非静态性入 T3-A） | 无 `Expected static method` |
| create-1.20.1 | NSFE f_256750_ / CNFE AbstractRegistrate | 不变（F5 独立修复后双端过） | —（回归哨兵：不得更差） |
| jei / waystones | CNFE mezzdev/Balm 双端×5 | 不变（F6 独立修复） | — |
| spark-1.10.37 / spark-1.10.58 / Clumps-forge-1.20.1 | DUAL_OK×5 | **必须维持 DUAL_OK** | joint 不倒退 |
| MITE / BTW（dropin） | RECOGNIZED_ISOLATED×5 | 维持 | 不出现 FAILED_DIAGNOSED |
| 4 残影宿主 24 槽 | CNFE 残影 | 重跑后收敛到本表同 mod 服务端家族；残影类 CNFE 全部消失（7 个类均 inApi=True） | 重跑报告缺失类 ∉ nexus-api.jar 条目集 |
| **TSV 回归** | 25 行 | 重跑后重新生成应只剩**未修复家族**的约束（F1 修复后 Clumps/TConstruct/Mekanism 4 对应消失） | `python3 scripts/t3c_extract.py` 差分 |

## 7. 下一步
- [ ] 主代理：重跑双端 5 宿主（runner 已自动建 dist 软链）固化真值
- [ ] T3-A：消费 `verify_constraints_runtime.tsv`（4 对约束 + PreparableReloadListener 形态警告）
- [ ] 主代理：考虑把 §5 P0（INVOKESTATIC/桩刷新）并入 T3-A 重生成窗口，P1/P2 派发
- [ ] 重跑后 `python3 scripts/t3c_extract.py` 重生成清单做差分（幂等）

## 8. 阻塞点
- 无本任务阻塞。**跨任务风险**：①24 服务端槽为装置残影，T3-A 在 4 宿主上无法直接验收（须重跑）②并行子代理正在改 src/（观测到 39 文件 M 状态）——本分析基于 13:45 构建 jar 与运行时报告，若 T3-A 已改 StubGenerator 行为，重生成预测需按其交付说明校正 ③`verify_constraints_all.tsv`（另一代理产出，含客户端）与本 TSV 原始对一致，可交叉校验
