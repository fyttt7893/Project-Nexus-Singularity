# Round 6 — Agent 1（SA-6.1）ArmorMaterial 值转换桥（interface→record 跨版值形态补全）

- 日期：Round 6
- 名下文件：`src/nexus/translate/TranslationEngine.java`（[D] VALUE_CONVERSION 新节 + rewriteCalls 链挂接 + TranslationSession 台账；`NsmeBridgeConsumption.java` 未动——本族诊断是 `[VALUE_CONVERSION]`，不属于 NSME 缺员学习面，无需记录）
- 未做任何 git 操作；未启动游戏（冒烟仅在宿主侧调用一次 vanilla `Bootstrap.bootStrap()` 注册表初始化——与 vanilla 数据生成同形态的 headless 初始化，不启动客户端/服务端）；未手写 ASM 修改 net/minecraft 类（只改 mod 字节 + 读宿主类头/构造器签名 + 反射调用宿主 record 公有构造器/访问器）。
- 注：同一文件本轮有 SA-6.5 并行改动（callRewriter 的 `visitFieldInsn` desc 改写面）；本代理改动集中在独立 [D] 节与链挂接点，最终按任务规定命令整文件编译 EXIT=0。

## STATUS

**DONE_WITH_REQUESTS** —— 任务要求 #1（ValueConversionBridge：被剔除接口的 mod 实例流向宿主 record 槽 → 改写为 `nexus.bridge.ArmorMaterialBridge.toRecord(Object)`，反射读 8 个 SRG 访问器构造 `csg`）、#2（obf 组件类型经 ProGuard→NexusIRemapper 链解析；失败降级保持原指令 + 诊断）、#3（编译）、#4（真实 Botania jar + 1.21.1 client classpath 冒烟：`BotaniaAPI.<clinit>` 不再 VerifyError）全部落地。冒烟：record 宿主 **31/31 PASS, EXIT=0**；接口形态宿主负控 **7/7 PASS, EXIT=0**；回归 `ResourceLocationBridgeSelfTest` 1.21.1/1.20.1 双宿主 PASS、SA-5.6 `InterfaceKindChangeSmoke` 17/17 PASS。

## ROOT-CAUSE（承接 SA-5.6 REQUESTS #1）

- SA-5.6 的 InterfaceKindFilter 把 `BotaniaAPI$2 implements csg` 剔除后，`BotaniaAPI.<clinit>` 仍在 `putstatic DUMMY_ARMOR_MATERIAL:Lcsg;` 处 VerifyError（`Type 'vazkii/botania/api/BotaniaAPI$2' is not assignable to 'csg'`）：mod 实现实例不是宿主 `final record csg`，而 record 不可被任何类 implements/extends——唯一有效形态是**值转换**（在槽前把栈顶 mod 实例换成真实 record）。
- 真实 Botania jar（`data/component_pool/Botania-1.20.1-457-FORGE.jar`）ArmorMaterial 形态槽扫描（ASM 工具）：1 putstatic（`BotaniaAPI.<clinit>`）、8 areturn（`BotaniaAPI` 4 个 default getter / `BotaniaAPIImpl` 4 个 getter）、6 处非末位 invoke 实参（`ManasteelArmorItem.<init>` → `ArmorItem.<init>(ArmorMaterial,Type,Props)` 与三个子类 → `ManasteelArmorItem.<init>(Type,ArmorMaterial,Props)`）、1 处 invokeinterface 接收者（`TerrasteelArmorItem.m_7167_` → `ArmorMaterial.m_7366_`）。

## CHANGES（全部在 `src/nexus/translate/TranslationEngine.java`）

### 1. 新节 `[D] VALUE_CONVERSION（接口 → record 跨版值转换桥）`

| # | 成员 | 内容 |
|---|---|---|
| 1 | `RecordComponentRecipe` / `RecordRecipe` / `RECORD_RECIPES` | per-type 配方表（与 `RECIPES` 同形态）；首条 `armorMaterialRecipe()`：`net/minecraft/world/item/ArmorMaterial` → 桥 `nexus/bridge/ArmorMaterialBridge`，7 个 record 组件 ← mod 侧 8 个 SRG 访问器：`defense(Map)` ← `m_7366_(Type)=getDefenseForType` 逐宿主 `ArmorItem$Type` 枚举常量；`enchantmentValue` ← `m_6646_`；`equipSound(Holder<SoundEvent>)` ← `m_7344_` + 注册表 `wrapAsHolder`（回退 `Holder.direct`）；`repairIngredient(Supplier)` ← 惰性委托 `m_6230_`；`layers(List<Layer>)` ← `m_6082_=getName()` → `new Layer(RL)`（name 含 ':' 按 RL 拆分；否则 `minecraft:` 命名空间 = 1.20.1 `HumanoidArmorLayer` 纹理路径同形）；`toughness` ← `m_6651_`；`knockbackResistance` ← `m_6649_`。`m_266425_(Type)=getDurabilityForType` 在 1.21.1 无对应组件（耐久迁入 `ArmorItem.Type`），显式丢弃并在 Javadoc 标注 |
| 2 | `armedRecordRecipes()`（每进程一次，双检锁） | **武装判据（静态，不定义宿主类）**：目标经 `resolveHostTypeName`（ProGuard `obfInternal` → `NexusIRemapper.active().map` 链）解析 → `hostClassForm` 字节形态为 record（接口形态 = 旧版宿主 → 配方 **dormant** 零扰动；非 record class → 不武装）→ 新增 `hostRecordShape`（`SKIP_CODE` 解析 Record 属性组件数 + `<init>` 描述符 + 字段表）校验规范构造器描述符与各组件字段类型（按 ProGuard 字段名 `defense->b` 等）逐位匹配。任一失败 → `[VALUE_CONVERSION] recipe ArmorMaterial NOT ARMED for host X: <reason> — sinks kept original`（WARN，不阻断） |
| 3 | `ValueConversionBridge extends ClassVisitor` | 挂在 InterfaceKindFilter 之后、callRewriter 之前（复用同一 reader/writer，`COMPUTE_FRAMES|MAXS` 重算吸收插入指令）。槽改写面：`PUTSTATIC/PUTFIELD` 字段类型、`ARETURN` 方法返回类型、`INVOKE*/INVOKEDYNAMIC` 实参类型（mod mojmap 形态 `Lnet/minecraft/.../ArmorMaterial;` 与 jar 级预重映射 obf 形态 `Lcsg;` 双形态命中）。改写 = `INVOKESTATIC nexus/bridge/ArmorMaterialBridge.toRecord(Ljava/lang/Object;)Ljava/lang/Object;` + `CHECKCAST <宿主 record>`。末位实参 = 栈顶直接转换；**非末位实参** = 其上实参按类型宽度自顶向下 `xSTORE` 到新局部槽（基址 = max(预扫 `visitMaxs` 的 maxLocals, 显式实参槽数)) → 转换 → 原序 `xLOAD` 回载。**静态已是宿主类型的栈顶**（前一产值指令为 GETFIELD/GETSTATIC/CHECKCAST/INVOKE 返回且类型 = 宿主 record，如 `getstatic DUMMY_ARMOR_MATERIAL; areturn`）不计改写；标签/分支/ALOAD/LDC 等保守视为未知 |
| 4 | 门控与预扫 | `classMightUseRecordSink`：仅当宿主有已武装配方且本类字节快扫命中配方目标名（mojmap / obf 双形态）才插入 visitor + 一次 `scanMaxLocals` 预扫（`SKIP_DEBUG|SKIP_FRAMES`，只收 `visitMaxs`）；无命中/接口宿主 → 链与 SA-5.6 完全一致（零扰动） |
| 5 | `ArmedRecordRecipe.bridgeBytes()` + `defineRecordBridge()` | ASM 生成 `public final class nexus/bridge/ArmorMaterialBridge { public static Object toRecord(Object) { return TranslationEngine.recordValue("ArmorMaterial", o); } }`；会话内首个槽命中时经 `session.loader().defineGenerated` 注入舱（NxAdapters 模式；`nexus.bridge.` 非 parent-first，`loadClass` 先查 generatedClasses → 解析到舱内副本），幂等集合 `session.valueBridgesDefined`。桥类定义失败 → 该类全部槽保持原指令 + WARN（绝不发出会 CNFE 的改写） |
| 6 | `recordValue(String,Object)` / `convertToRecord` | 运行期（内核静态方法，由舱内桥调用）：null → null；已是宿主 record（`getstatic` 槽再流出）→ 原样透传；否则按配方反射构造：访问器解析 `SRG 名 → mojmap 名 → 宿主同组件访问器 obf 名（jar 级重映射改名情形）→ 名无关唯一签名匹配（歧义拒绝猜测）`，仅 public 方法；`defense` 逐类型调用，访问器抛错（Botania 实证：`Map.of(BOOTS..HELMET)` 无 BODY 项 → NPE）= 该类型省略（宿主 `getDefense(type)` 为 0，与 vanilla `getOrDefault` 语义一致）+ WARN；**单组件失败不拖垮整条记录**（该组件取中性值 null/0/空表，其余组件保持 mod 真实值，WARN 指名组件与首因）；整条失败（构造器/类不可达）→ ERROR + null（槽为 null，使用点真实 NPE 可诊断；不伪造"零值 record"） |
| 7 | 诊断行 | 静态：`[VALUE_CONVERSION] recipe ArmorMaterial ARMED for host 1.21.1: net/minecraft/world/item/ArmorMaterial -> record csg (canonical ctor (Ljava/util/Map;ILjm;Ljava/util/function/Supplier;Ljava/util/List;FF)V); ...` / `... NOT ARMED ...` / `... dormant: host form ... is an interface`；桥：`[VALUE_CONVERSION] bridge class nexus/bridge/ArmorMaterialBridge defined in bay`；类：`[VALUE_CONVERSION] <mod类>: N host-record sink(s) rewritten to bridge toRecord(Object); M sink(s) statically already host-typed (no rewrite)[; kept original: ...]`；`CallSiteRewriter:` 行追加 `; value-conversion: N host-record sink(s) bridged`；运行期：`[VALUE_CONVERSION] converted mod instance <mod类> -> host record csg = csg[...]` / `runtime conversion component degraded for component X of ... :: <首因>` / `defense type omitted for defense accessor m_7366_(BODY) of ...` / `runtime conversion FAILED for ...`（每 key 一次，反射 ITE 剥壳） |
| 8 | `TranslationSession` | `valueConversions` 台账（每改写槽一行：`mod类 :: 方法 槽 -> 桥.toRecord + checkcast csg`，上限 512）+ `valueConversions()`；`valueBridgesDefined` + `valueBridges()`（自测断言面） |
| 9 | 公共自测面 | `public static List<String> valueConversionRecipes()`（已武装配方摘要：`ArmorMaterial -> csg (ctor)`） |
| 10 | `hostClassForm` 重构 | 抽出 `hostClassBytes` / `HostClassBytes{bytes, via}`（资源面序不变：host-loader → 舱父链 → classpath-anywhere），供 record 形态解析复用；`readFormViaLoader` 语义不变 |
| 11 | 类 Javadoc | 管线说明补 `[D] ValueConversionBridge` 条目 |

### 2. `rewriteCalls` 链挂接

`InterfaceKindFilter(ValueConversionBridge?(callRewriter))`：仅 `valueBridgeActive` 时插入；`touched` 置位后走同一 `toByteArray` 出口；汇总日志追加 value-conversion 计数。

## COMPILE

规定命令（整文件，含 SA-6.5 并行改动；EXIT=0，零 error）：
```
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src \
  -d /tmp/sa6_1_classes src/nexus/translate/TranslationEngine.java
→ EXIT=0（TranslationEngine.class 38297B；隐式编译依赖 157 个 class）
```
TranslationEngine.java：本轮起点 1381 行 → 2553 行（含 SA-6.5 并行增量；本代理 [D] 节约 +560 行）。

## SMOKE

冒烟工作区 `/home/z/sa61_smoke/`（仓库外）：`ValueConversionSmoke.java`（断言面）+ `build_and_run.sh`（编译 + 运行）。**真实工件**：宿主 = `real_client/1.21.1/classpath.txt`（client-1.21.1.jar + 56 个库）URLClassLoader；mod = 真实 `Botania-1.20.1-457-FORGE.jar`，走内核同构路径 `TinyRemapperIntegration.remapForgeSrgForHost(jar, home, "1.20.1")`（产物 `Botania-1.20.1-457-FORGE__srg__1.21.1__5a801fb7.jar`，1372 类）+ `srgChainFor("1.20.1")` + `LEGACY_MOJMAP` 会话 + `NexusClassLoader` 完整 define 管线（ExitGuard → Mixin → TranslationEngine [A/B/C/D] → CastShim → defineClass），映射 `data/mappings/1.21.1_server_mappings.txt`（生产同款）。附加合成 jar `synth-sinks.jar`（putfield / 非末位 invoke 实参含 long+int 尾参 / areturn 槽探针）。

```
java -cp "/home/z/sa61_smoke/classes:/tmp/sa6_1_classes:lib/*" ValueConversionSmoke record-host \
  data/mappings/1.21.1_server_mappings.txt <repo> real_client/1.21.1 \
  data/component_pool/Botania-1.20.1-457-FORGE.jar /home/z/sa61_smoke/run_record
→ == SA-6.1 VALUE_CONVERSION SMOKE SUMMARY: PASS (failures=0) ==  EXIT=0（31 PASS）
```

### A) record 宿主（真实 1.21.1 client + 真实 Botania jar）—— 31/31 PASS（`/home/z/sa61_smoke/run_record.out`）

关键证据：
```
[VALUE_CONVERSION] recipe ArmorMaterial ARMED for host 1.21.1: net/minecraft/world/item/ArmorMaterial -> record csg (canonical ctor (Ljava/util/Map;ILjm;Ljava/util/function/Supplier;Ljava/util/List;FF)V); mod-instance sinks putstatic/putfield/areturn/invoke-args -> nexus/bridge/ArmorMaterialBridge.toRecord(Object) + checkcast csg
[VALUE_CONVERSION] bridge class nexus/bridge/ArmorMaterialBridge defined in bay (toRecord(Object) -> TranslationEngine.recordValue("ArmorMaterial", o) -> csg)
[VALUE_CONVERSION] vazkii.botania.api.BotaniaAPI: 1 host-record sink(s) rewritten to bridge toRecord(Object); 4 sink(s) statically already host-typed (no rewrite)
CallSiteRewriter: vazkii.botania.api.BotaniaAPI legacy calls intercepted; value-conversion: 1 host-record sink(s) bridged -> 5060B -> 5175B
[INTERFACE_KIND_CHANGE] vazkii.botania.api.BotaniaAPI$2 剔除 csg -> csg (宿主形态=class/record; ...)        ← SA-5.6 链保持
[VALUE_CONVERSION] converted mod instance vazkii.botania.api.BotaniaAPI$2 -> host record csg = csg[defense={HELMET=0, CHESTPLATE=0, LEGGINGS=0, BOOTS=0, BODY=0}, enchantmentValue=0, equipSound=null, repairIngredient=...$$Lambda..., layers=[csg$a@...], toughness=0.0, knockbackResistance=0.0]
SMOKE PASS: [B] BotaniaAPI.<clinit> no VerifyError: Class.forName(..., initialize=true) succeeded (loader is bay)
SMOKE PASS: [B] DUMMY_ARMOR_MATERIAL is a REAL host csg record (not BotaniaAPI$2)
SMOKE PASS: [B] defense map built from BotaniaAPI$2.m_7366_ over all host ArmorItem$Type constants (dummy: all 0)
SMOKE PASS: [B] repairIngredient Supplier delegates to m_6230_ -> host Ingredient (Ingredient.EMPTY)
SMOKE PASS: [B] layers <- m_6082_()="missingno" -> [Layer(minecraft:missingno)]
SMOKE PASS: [C] bridge class nexus.bridge.ArmorMaterialBridge defined in bay on first sink hit
SMOKE PASS: [C] ledger records BotaniaAPI.<clinit> putstatic DUMMY_ARMOR_MATERIAL slot rewritten
SMOKE PASS: [D] BotaniaAPI default getters (getstatic DUMMY_ARMOR_MATERIAL; areturn) counted as statically host-typed, NOT rewritten
SMOKE PASS: [D] BotaniaAPIImpl.getManasteelArmorMaterial() returns a host csg record (field set via bridged sink)
[INFO] [D] manasteel material components: {defense={HELMET=2, CHESTPLATE=6, LEGGINGS=5, BOOTS=2}, enchantmentValue=18, equipSound=Direct{avo@...}, repairIngredient=...$$Lambda..., layers=[csg$a@...], toughness=0.0, knockbackResistance=0.0}   ← Botania 真实材质数值经桥完整带出
SMOKE PASS: [E] putfield Lcsg; <- new synth.ModArmorMaterial rewritten: field holds host csg record
SMOKE PASS: [E] NON-LAST invoke arg (Callee.m(String, ArmorMaterial, long, int)) rewritten with trailing long/int stash+reload; verifies + returns host csg record
SMOKE PASS: [F] real ManasteelArmorItem (invoke ArmorItem.<init>(ArmorMaterial,Type,Properties) arg[0/3] NOT-LAST) defined+linked+initialised without VerifyError
SMOKE PASS: [F] ledger records mod->mod ManasteelArmorItem.<init>(Type, ArmorMaterial, Props) arg[1/3] rewrites for Manasteel(2-arg ctor delegation)/Elementium/Manaweave/Terrasteel
```
会话台账（8 槽）：`BotaniaAPI.<clinit> putstatic`、`BotaniaAPIImpl.getXArmorMaterial() areturn ×4`、`ManasteelArmorItem.<init> → csf.<init>(Lcsg;Lcsf$a;Lcul$a;)V arg[0/3]`、`Manasteel/Elementium/Manaweave/TerrasteelArmorItem.<init> → ManasteelArmorItem.<init>(Lcsf$a;Lcsg;Lcul$a;)V arg[1/3]`。

如实标注的降级（WARN，均不阻断）：
```
[VALUE_CONVERSION] runtime conversion component degraded for component equipSound of vazkii.botania.api.BotaniaAPI$2 -> csg; that component set to neutral value, other components keep mod values :: java.lang.NoSuchFieldError: Class avp does not have member field 'avo av'
   ← 1.20.1 m_7344_() 返回 SoundEvents.ARMOR_EQUIP_LEATHER（字段 SoundEvent），1.21.1 同字段已是 Holder<SoundEvent>：跨版 API 形态变化（字段描述符），非本桥范围 → REQUESTS #2
[VALUE_CONVERSION] runtime conversion defense type omitted for defense accessor m_7366_(BODY) of vazkii.botania.common.impl.BotaniaAPIImpl$ArmorMaterial threw; host getDefense(type) is 0 for it (vanilla getOrDefault semantics) :: java.lang.NullPointerException
   ← Botania 材质 Map.of(BOOTS..HELMET) 无 BODY 项（1.20.1 本就无 BODY 护甲），省略 = vanilla 语义
```

### B) 接口形态宿主负控（1.20.x 旧形态；SA-5.6 stub `host-iface/` + 合成 mod.jar）—— 7/7 PASS，EXIT=0（`/home/z/sa61_smoke/run_iface.out`）

```
[VALUE_CONVERSION] recipe ArmorMaterial dormant: host form of net/minecraft/world/item/ArmorMaterial -> csg is an interface (legacy shape; zero perturbation)
SMOKE PASS: [N] recipe ArmorMaterial DORMANT (host form interface): zero armed recipes
SMOKE PASS: [N] typed slot putstatic Lcsg; <- new BotaniaAPI$2 kept (no conversion): DUMMY is the mod impl instance of interface csg
SMOKE PASS: [N] no bridge class defined in bay and ledger empty (zero perturbation)
SMOKE PASS: [N] no '[VALUE_CONVERSION] ... rewritten' class lines
```

### C) 回归

| 自测 | 结果 |
|---|---|
| `nexus.selftest.ResourceLocationBridgeSelfTest` 1.21.1（armed） | PASS (failures=0)：GATE/BRIDGE/KEPT/OBF-BRIDGE 全绿 |
| `ResourceLocationBridgeSelfTest` 1.20.1（ unarmed；无宿主加载器） | PASS (failures=0)；配方走 NOT ARMED 降级面：`host class bytes of cdk not visible on any resource face — ... sinks kept original` |
| SA-5.6 `InterfaceKindChangeSmoke`（record stub 宿主 `csg(int,float)`，新引擎类路径） | 17/17 PASS；其 [C] 级联探针仍 VerifyError = **正确降级**：`recipe ArmorMaterial NOT ARMED for host 1.21.1-stub: component defense type mismatch: host b:I vs recipe Ljava/util/Map;`（stub record 形状与真实 1.21.1 不同 → 不武装，槽保持原指令） |

### 冒烟环境说明

真实游戏中 `csg.<clinit>`（CODEC → `BuiltInRegistries.SOUND_EVENT`）在 vanilla bootstrap 期完成；headless 冒烟须先 `SharedConstants.tryDetectVersion()` + `Bootstrap.bootStrap()`（宿主侧注册表初始化，~11 s；不启动游戏），否则 `csg.<clinit>` 抛 `IllegalArgumentException: Not bootstrapped`——与本桥无关的 harness 前置。

## REQUESTS

1. **【信息 · 已解决 SA-5.6 REQUESTS #1】** `BotaniaAPI.<clinit>` VerifyError 根修落地；`DUMMY_ARMOR_MATERIAL` 与 `BotaniaAPIImpl.getXArmorMaterial()` 均为真实 `csg` record（manasteel 真实数值 defense={HELMET=2, CHESTPLATE=6, LEGGINGS=5, BOOTS=2} / enchantmentValue=18）。
2. **【根修 · 翻译管线 owner】ArmorItem 构造器跨版形态**：`ManasteelArmorItem.<init>` 经本桥后向 `csf.<init>(Lcsg;Lcsf$a;Lcul$a;)V` 传入真实 `csg`，但 1.21.1 `ArmorItem` 规范构造器为 `(Holder<ArmorMaterial>=Ljm;, ArmorItem$Type, Item$Properties)`——装载/链接/初始化已通过，**执行期**将 NSME。承接面：SA-4.7 HostMemberAdapter（ctor 实参/签名形态）或在该 sink 把 `csg` 再包成 `BuiltInRegistries.ARMOR_MATERIAL.wrapAsHolder`。
3. **【根修 · 字段描述符族（SA-6.5 `hostFieldDescOverride` 同族）】SoundEvents 常量跨版类型变化**：1.20.1 `SoundEvents.ARMOR_EQUIP_LEATHER:Lnet/minecraft/sounds/SoundEvent;` 在 1.21.1 为 `Holder<SoundEvent> (Ljm;)` → `BotaniaAPI$2.m_7344_()` 执行期 `NoSuchFieldError: Class avp does not have member field 'avo av'`。本桥对该组件中性化（null）并 WARN；若 SA-6.5 的 desc 咨询面补上 `avo→jm` 规则，DUMMY 的 equipSound 即自动恢复（无需改本桥）。
4. **【可选 · 后续】invokeinterface 接收者形态**：`TerrasteelArmorItem.m_7167_` 的 `invokeinterface csg.m_7364_(Type)`（接收者在栈底）未在本轮范围——需 `invokeinterface→invokevirtual`/record 访问器改写或接收者转换（栈重排），运行期为 ICCE。
5. **【可选 · 主代理】** 冒烟可升格为树内自测 `src/nexus/selftest/ValueConversionSelfTest.java`（现位于 `/home/z/sa61_smoke/ValueConversionSmoke.java`，参数 `<mappings> <repoHome> <real_client/1.21.1> <botania.jar> <workDir>`；负控 `interface-host <mappings> <repo> <stubHostDir> <sa5_6_smoke> <workDir>`）。
6. **【主代理】INDEX.md 行更新**：SA-6.1 实为 ArmorMaterial 值转换桥（非其他），请集成时核对行描述（INDEX 不在名下文件）。
7. **【信息】** 配方 `layers` 的资产命名空间默认 `minecraft`（= 1.20.1 `HumanoidArmorLayer` 的 `textures/models/armor/<name>_layer_N.png` 路径语义）；mod 若经 Forge 1.20.1 的 armor texture hook 自定义纹理，1.21.1 侧渲染路径可能不同——纯外观面，不影响装载与数值。
