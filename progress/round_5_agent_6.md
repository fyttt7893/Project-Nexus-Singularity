# Round 5 — Agent 6（SA-5.6）INTERFACE_KIND_CHANGE 适配器（接口→record 跨版语义）

- 日期：Round 5
- 名下文件：`src/nexus/translate/TranslationEngine.java`（仅类文件改写面）、`src/nexus/load/NexusClassLoader.java`（defineThroughPipeline 重试面）
- 未做任何 git 操作；未启动游戏；未手写 ASM 修改 net/minecraft 类（仅改写 mod 字节 + 读取宿主类头 access 标志，不定义宿主类）。

## STATUS

**DONE_WITH_REQUESTS** —— 任务要求 #1（implements 表剔除 + `[INTERFACE_KIND_CHANGE]` 诊断、不阻断加载）完整落地并双形态宿主冒烟通过（record 宿主 17/17 PASS、接口宿主负控 10/10 PASS，EXIT=0）；要求 #2（桥接适配器）评估结论：**字面形态不可行、值转换形态超 2 小时预算**，按任务规则只做剔除+诊断（评估与设计见下 EVALUATION，转 REQUESTS #1）。

## ROOT-CAUSE（承接 SA-4.4 实证）

- 1.20.1 `net.minecraft.world.item.ArmorMaterial` = interface；1.21.1 宿主同名类 `csg` = `public final class csg extends java.lang.Record`（`data/mappings/1.21.1_server_mappings.txt:60957`；本轮 javap 复核 `public final class csg extends java.lang.Record`）。
- [B] NamespaceRemapper 把 `BotaniaAPI$2 implements net/minecraft/world/item/ArmorMaterial` **正确**重映射为 `implements csg`，但 JVM 定义期校验"implements 目标必须是接口"→ `IncompatibleClassChangeError: class ... can not implement csg, because it is not an interface`，再经 `BotaniaAPI.<clinit>` 级联成 `NoClassDefFoundError: BotaniaAPI$2` 误报。
- 翻译管线此前对"目标形态"零感知：只改名，不看宿主该名是 class 还是 interface。

## CHANGES

### 1. `TranslationEngine.java` —— 新增 [C] INTERFACE_KIND_CHANGE 节（主动守卫）

| # | 位置 | 内容 |
|---|---|---|
| 1 | `rewriteCalls` 链最上游 | 原匿名 `ClassVisitor(ASM9, writer)` 提取为 `callRewriter`，外层包 `InterfaceKindFilter`——**复用既有 reader/writer，零额外类解析**；`CallSiteRewriter` 汇总日志按命中类型分流（`interface-kind-change: N host-non-interface target(s) dropped from implements table` vs 原 `legacy calls intercepted`） |
| 2 | `InterfaceKindFilter extends ClassVisitor`（内部类） | `visit()` 对 interfaces[] 逐项：`isHostNamespaceTarget(iface)`（`net/minecraft/*` mojmap 名 或 宿主 ProGuard 反向表 `obfToClass` 内 obf 名）→ `NamespaceRemapper.map(iface)` 求**与 [B] 完全同一映射函数**的宿主目标名 → `hostClassForm(target)` 字节级探测；非接口 → 剔除 + `touched/kindDropped` 置位 + 诊断行 + 会话台账；接口 → 保留。无宿主目标候选时原样直通（mod 自带接口/库接口零探测零改动） |
| 3 | `HostClassForm` + `hostClassForm()` + 缓存 | **纯字节级**读类头（`ClassReader.getAccess()/getSuperName()`，不定义、不链接、不初始化——与 LoaderAwareClassWriter / 热修复 #28 同一"绝不触发类定义"红线）。资源面顺序：`bridge.hostLoader()`（权威面：舱运行期对宿主 obf 名正是 `Class.forName(name,false,hostLoader)`）→ 舱加载器父链（含内核桩）→ `NexusMixinService.lookupResourceAnywhere`（R5-1 bundler `META-INF/versions` 内层 jar 面）。按类名缓存；全 miss = 保留原名（真实 NCDFE 可诊断）。record 识别：`ACC_RECORD(0x10000)` 或 `super==java/lang/Record` |
| 4 | 诊断行 | `[INTERFACE_KIND_CHANGE] <mod类> 剔除 <原接口> -> <宿主目标> (宿主形态=class/record; super=java/lang/Record; via=host-loader) implements 表剔除，装载不阻断（宿主该名非接口，跨版形态变化；原实现方法退化为普通方法）`——`NexusLogger.warn`（stdout + nexus-loader.log），grep 面 `宿主形态=class` 对 class 与 record 均命中 |
| 5 | Signature 属性 | 若泛型类签名仍引用被剔除接口（`L<name>;`）→ 保守丢弃 Signature（仅泛型元数据，擦除语义不变；JVM 不校验该属性，但反射 `getGenericInterfaces` 会解析出未实现类型），单独一行 WARN |
| 6 | `public static byte[] dropInterfaces(byte[], Set<String>)` | 按精确内部名剔除类头接口（仅改类头、不重算帧，与 FinalSuperclassBreaker 同策略）；无命中返回 null——供 NexusClassLoader 兜底面调用 |
| 7 | `TranslationSession` | 新增 `kindChanges` 台账（上限 256）+ `recordInterfaceKindChange()` + `public List<String> interfaceKindChanges()`（报告/自测断言面） |
| 8 | 类 Javadoc | 管线说明补 `[C] InterfaceKindFilter` 条目 |

### 2. `NexusClassLoader.java` —— defineThroughPipeline 兜底重试（被动守卫）

| # | 内容 |
|---|---|
| 1 | `defineThroughPipeline` catch 块（F1 FinalSuperclassBreaker 之后、`defineFailureLog` 之后）：`nonInterfaceTargetOf(defineFailure)` 从 ICCE 报文 `class X can not implement Y, because it is not an interface` 提取 Y（兼容 `cannot implement` 拼写；点分→内部名）→ `TranslationEngine.dropInterfaces(transformed, {Y})` → 重定义 → `[INTERFACE_KIND_CHANGE] <类> 剔除 <Y> (宿主形态=class; via=defineClass-ICCE-retry) implements 表剔除后重定义成功，装载不阻断 :: <原 ICCE>`；重试失败记 ERROR 后走原失败路径（不吞原始异常） |
| 2 | 兜底面覆盖主动面不命中的全部情形：翻译会话未激活（`noOpSession`，`rewrite` 直通）、`TranslationEngine.get()==null`（引擎 boot 失败）、宿主资源面全 miss |
| 3 | 类 Javadoc 管线说明补"define 失败重试面：… / SA-5.6 ICCE 接口形态剔除重试" |

**语义如实标注**：剔除后原 `implements` 方法退化为普通方法，mod 侧实现类**不再是**宿主 `csg` 的实例（也不可能成为——见 EVALUATION）；凡把实现类实例送入 `csg` 形态槽的字节码仍在该点真实失败（冒烟 [C] 实证 VerifyError 而非 ICCE，诊断更精确），属 REQUESTS #1 的值转换桥范围。

## COMPILE

规定命令（EXIT=0，仅 Note 级提示，零 error）：

```
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none \
  -cp "lib/*" -sourcepath src -d /tmp/sa5_6_classes \
  src/nexus/translate/TranslationEngine.java src/nexus/load/NexusClassLoader.java
→ EXIT=0（TranslationEngine.class 17877B / NexusClassLoader.class 20362B，/tmp/sa5_6_classes）
```

行数：TranslationEngine.java 1117→1381（+264）、NexusClassLoader.java 809→864（+55）。

## SMOKE

冒烟工作区 `/home/z/sa5_6_smoke/`（仓库外，不改名下文件之外任何文件）：`InterfaceKindChangeSmoke.java`（ASM 合成 mod 字节 + 真实 `NexusClassLoader` define 管线断言）、`host/`（record 宿主桩：`csg` = `public record csg(int,float)` → javac 产出 `public final class csg extends java.lang.Record`，与 SA-4.4 宿主实形一致；`cwi` = interface）、`host-iface/`（负控宿主桩：`csg` 为 interface，模拟 1.20.x 旧形态）。映射用**真实** `data/mappings/1.21.1_server_mappings.txt`（断言 `ArmorMaterial -> csg`、`Tier -> cwi`）。

mod 字节（1.20.1 mojmap 形态）：`vazkii/botania/api/BotaniaAPI$2 implements ArmorMaterial+Tier+ModMarker`（SRG 方法 `m_6646_/m_6230_`，包私有）、`ModMarker`（mod 接口）、`TierOnly implements Tier`（对照）、`synth/ObfForm implements csg`（srgEra 预重映射 obf 形态，零 net/minecraft 引用）、`BotaniaAPI`（`<clinit>: DUMMY_ARMOR_MATERIAL = new BotaniaAPI$2()`，`putstatic Lcsg;` 级联探针）。

运行：
```
java -cp "/tmp/sa5_6_classes:/home/z/sa5_6_smoke/smoke-classes:lib/*:/home/z/sa5_6_smoke/host" \
  InterfaceKindChangeSmoke data/mappings/1.21.1_server_mappings.txt /home/z/sa5_6_smoke/host /home/z/sa5_6_smoke
```

### A) record 宿主（1.21.1 形态）—— 17/17 PASS，EXIT=0（`smoke_record_host.out`）

```
[WARN] [INTERFACE_KIND_CHANGE] vazkii.botania.api.BotaniaAPI$2 剔除 net/minecraft/world/item/ArmorMaterial -> csg (宿主形态=class/record; super=java/lang/Record; via=host-loader) implements 表剔除，装载不阻断（宿主该名非接口，跨版形态变化；原实现方法退化为普通方法）
[INFO] CallSiteRewriter: vazkii.botania.api.BotaniaAPI$2 interface-kind-change: 1 host-non-interface target(s) dropped from implements table -> 359B -> 357B
[INFO] NamespaceRemapper: vazkii.botania.api.BotaniaAPI$2 remapped to host namespace
SMOKE PASS: [P1] BotaniaAPI$2 defined (no ICCE) via pipeline; loader is bay
SMOKE PASS: [P1] ArmorMaterial(->csg, host record) dropped from implements table      (interfaces=[cwi@host, vazkii.botania.api.ModMarker@bay])
SMOKE PASS: [P1] Tier(->cwi, host interface) KEPT in implements table
SMOKE PASS: [P1] mod-namespace interface ModMarker KEPT untouched
SMOKE PASS: [P1] instance constructible; former interface impls are ordinary methods  (m_6646_=15 m_6230_=1)
SMOKE PASS: [P1] session ledger records the kind change
SMOKE PASS: [P1] diagnostic line: '[INTERFACE_KIND_CHANGE] <mod类> 剔除 <接口> (宿主形态=class...)'
SMOKE PASS: [P2] control TierOnly implements only cwi; no kind change recorded       (interfaces=[cwi@host] ledger=1)
[WARN] [INTERFACE_KIND_CHANGE] synth.ObfForm 剔除 csg -> csg (宿主形态=class/record; super=java/lang/Record; via=host-loader) ...
SMOKE PASS: [P3] pre-remapped obf form 'implements csg' dropped too (guard independent of [B] fast path)
SMOKE INFO: [C] cascade probe (KNOWN LIMITATION, -> REQUESTS #1): BotaniaAPI fails as VerifyError: Bad type on operand stack
[ERROR] defineClass FAILED (first cause) for synth.ObfForm [bytes=139B]: java.lang.IncompatibleClassChangeError: class synth.ObfForm can not implement csg, because it is not an interface (csg is in unnamed module of loader 'app')
[WARN] [INTERFACE_KIND_CHANGE] synth.ObfForm 剔除 csg (宿主形态=class; via=defineClass-ICCE-retry) implements 表剔除后重定义成功，装载不阻断 :: ...
SMOKE PASS: [R] reactive ICCE retry: ObfForm defined without proactive pass; csg dropped   (noOpSession 舱，主动面关闭)
SMOKE PASS: [R] reactive diagnostic line present (via=defineClass-ICCE-retry)
SMOKE PASS: [R] first-cause log line shows the JVM ICCE
== SA-5.6 INTERFACE_KIND_CHANGE SMOKE SUMMARY: PASS (failures=0) ==
```

级联探针 [C] 全文（已知限制的实证，不计失败）：
```
java.lang.VerifyError: Bad type on operand stack
  Location: vazkii/botania/api/BotaniaAPI.<clinit>()V @7: putstatic
  Reason:   Type 'vazkii/botania/api/BotaniaAPI$2' (current frame, stack[0]) is not assignable to 'csg'
```
（修复前同一字节码在 `BotaniaAPI$2` 定义期 ICCE → `BotaniaAPI` 期 NCDFE 误报；修复后 `BotaniaAPI$2` 正常定义，失败点精确落在 `putstatic Lcsg;` 形态槽——这就是 REQUESTS #1 值转换桥要接的面。）

### B) 接口宿主负控（1.20.x 旧形态）—— 10/10 PASS，EXIT=0（`smoke_interface_host.out`）

```
SMOKE PASS: negative-control host stub csg is an INTERFACE (legacy shape)
SMOKE PASS: [N1] legacy-shape host: csg (interface) KEPT in implements table
SMOKE PASS: [N2] no [INTERFACE_KIND_CHANGE] diagnostic emitted      (WARN 行含标记数=0)
SMOKE PASS: [N3] session ledger empty
SMOKE PASS: [N4] typed slot putstatic Lcsg; <- new BotaniaAPI$2 verifies+initialises (no cascade)
SMOKE PASS: [N5] control TierOnly unchanged
== SA-5.6 INTERFACE_KIND_CHANGE SMOKE SUMMARY: PASS (failures=0) ==
```

### C) 回归：`nexus.selftest.ResourceLocationBridgeSelfTest`（1.21.1 armed）—— PASS (failures=0)，GATE/BRIDGE/KEPT/OBF-BRIDGE 四面全绿（rewriteCalls 链重构零扰动）。

## EVALUATION（任务要求 #2：桥接适配器工作量评估）

| 方案 | 可行性 | 工作量 | 结论 |
|---|---|---|---|
| (a) 生成"实现等价方法"的内部类替代接口 | **不可行**：宿主目标是 `final class extends Record`，任何类（生成的或 mod 的）都不能 implements/extends 它；生成的内部类只是另一个非 `csg` 类型，无法流入 `csg` 形态槽（冒烟 [C] 同一 VerifyError） | — | 放弃 |
| (b) **值转换桥**（唯一有效形态）：在实现类实例进入 `csg` 形态槽处（`putstatic/putfield/areturn/invoke` 实参与接收者）改写为 `INVOKESTATIC` 工厂，按 per-type 配方用 mod 实现类的 accessor 结果构造真实 record——ArmorMaterial@1.21.1 配方：`Map<ArmorItem.Type,Integer> defense` ← 逐 Type 调 `getDefenseForType`；`int enchantmentValue` ← `getEnchantmentValue`；`Holder<SoundEvent> equipSound` ← `getEquipSound` + 注册表 `wrapAsHolder`；`Supplier<Ingredient>` ← `getRepairIngredient`；`List<Layer>` ← `getLayerLocation` → `new Layer`；`toughness/knockbackResistance` ← 同名 getter | 可行 | 需：宿主 obf 构造器/组件/Holder API 核名 + 每 (实现类,目标) 生成工厂 + 栈重排的 sink 改写（COMPUTE_FRAMES 交互）+ 真宿主验证，**估 ≥ 2–3 h** | 超预算 → REQUESTS #1 |
| (c) 通用"零值 record"桥（反射按组件类型取默认值构造） | 技术可行（~1 h） | 但语义不安全：零护甲/`Holder` 为 null 的材质在穿戴时才在 vanilla 深处 NPE/零伤害——**静默误行为比装载期响亮 VerifyError 更差** | **有意不做** |

## REQUESTS

1. **【根修 · 翻译管线 owner/主代理】ArmorMaterial 值转换桥（方案 b）**：Botania 真实字节中 `BotaniaAPI.DUMMY_ARMOR_MATERIAL`（`putstatic Lcsg;`）、`BotaniaAPIImpl.getManasteelArmorMaterial()` 等（`areturn Lcsg;`）、`new ArmorItem(ArmorMaterial,…)`（1.21.1 ctor 改收 `Holder<ArmorMaterial>`——API 形态变化，与 SA-4.7 HostMemberAdapter 域重叠）均需把 mod 实现实例转换为真实 `csg` record；本轮剔除+诊断已把失败点从"`BotaniaAPI$2` 定义期 ICCE → NCDFE 误报"收敛到精确的形态槽 VerifyError。建议承接方：TranslationEngine 新增 per-type `RecordRecipe`（首条 ArmorMaterial）+ sink 改写（先 `putstatic/putfield/areturn` 栈顶形态，再扩 invoke 实参/接收者）。
2. **【主代理】INDEX.md 行更新**：`progress/INDEX.md` 当前 R5 表 SA-5.6 行仍为"data/external 库挂载接线"，本轮 SA-5.6 实为 INTERFACE_KIND_CHANGE 适配器，请集成时改行（INDEX 不在名下文件）。
3. **【可选 · 主代理】** 冒烟可升格为树内自测 `src/nexus/selftest/InterfaceKindChangeSelfTest.java`（现位于 `/home/z/sa5_6_smoke/InterfaceKindChangeSmoke.java`，参数 `<1.21.1_server_mappings.txt> <hostStubDir> <workDir> [interface-host]`），与 ResourceLocationBridgeSelfTest 同形态。
4. **【信息】** `isHostNamespaceTarget` 仅覆盖 `net.minecraft/*` 与宿主 ProGuard 反向表 obf 名；Forge/NeoForge API 面的接口→类形态变化（目前无实证）如出现，需把 `net/minecraftforge/`/`net/neoforged/` 纳入并以其父链（内核桩/宿主）解析形态。
