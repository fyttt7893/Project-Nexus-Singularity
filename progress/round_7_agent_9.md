# Round 7 — Agent 9（SA-7.9）ArmorItem 构造器 Holder 包装桥（SA-6.1 REQUESTS #2 承接）

- 日期：Round 7
- 名下文件：`src/nexus/translate/TranslationEngine.java`（[D] VALUE_CONVERSION 节内新增 Holder 包装段；`HostMemberAdapter.java` **未动**——它是 NSME 诊断静态表，不在改写管线上，Holder 包装在值转换桥内闭环无需它）
- 未做任何 git 操作；未启动游戏（冒烟仅在宿主侧调用一次 vanilla `Bootstrap.bootStrap()` 注册表初始化，与 vanilla 数据生成同形态的 headless 初始化）；未手写 ASM 修改 `net/minecraft` 类（只改 mod 字节 + **只读**宿主类字节头/方法表 + 反射调用宿主公有 `wrapAsHolder` / `Holder.direct`）。

## STATUS

**DONE** —— SA-6.1 REQUESTS #2 根修落地：值转换桥产出的真实 `csg` record 送入 1.21.1 `ArmorItem.<init>(Holder<ArmorMaterial>=Ljm;, Type, Props)` 时，调用点现在 (a) 栈顶 `toRecord` + `checkcast csg` 之后再 `toHolder` + `checkcast jm`，(b) 调用指令描述符改写为宿主真实描述符 `(Ljm;Lcsf$a;Lcul$a;)V`。冒烟（真实 1.21.1 client classpath + 真实 `Botania-1.20.1-457-FORGE.jar` 走内核同构管线）**实际执行** `new ManasteelArmorItem(Type, Props)` 及 Elementium/Manaweave/Terrasteel 三条兄弟构造链：**36/36 PASS, EXIT=0**；改前同冒烟 `NoSuchMethodError: 'void csf.<init>(csg, csf$a, cul$a)'`（11 FAIL）。回归：SA-6.1 `ValueConversionSmoke` record-host **31/31** + interface-host 负控 **7/7**；`ResourceLocationBridgeSelfTest` 1.21.1/1.20.1 PASS。

## ROOT-CAUSE（承接 SA-6.1 REQUESTS #2）

- SA-6.1 值转换桥把 mod `ArmorMaterial` 实例换成真实 `csg` record 后，`ManasteelArmorItem.<init>(Lcsf$a;Lcsg;Lcul$a;)V` 仍以 mod 版描述符调用 `csf.<init>(Lcsg;Lcsf$a;Lcul$a;)V`；1.21.1 宿主 `csf` 只有 `csf(jm<csg>, csf$a, cul$a)`（javap 实证，无 record 形态重载）→ 装载/链接/初始化通过，**执行期** NSME（改前冒烟实证，见 SMOKE）。
- 任务要求的「record → Holder.direct(record) / 注册表 wrapAsHolder」需要两件事同时成立：栈值包成 Holder **且** 调用描述符换成宿主描述符（只改其一 = VerifyError/NSME 之一），且只能改 mod 字节——宿主真实描述符必须从宿主类字节**只读**判定。

## CHANGES（全部在 `src/nexus/translate/TranslationEngine.java`，2562 → 3123 行）

| # | 成员 | 内容 |
|---|---|---|
| 1 | `HOLDER_MOJMAP` / `REGISTRY_MOJMAP` / `BUILT_IN_REGISTRIES_MOJMAP` + `*_FQCN` | 斜杠 internal 形态供映射链（`resolveHostTypeName`），点号 FQCN 形态供 `HostBridge.mcClass/mcMethod`/`memberKey`（两种键形态不同——混用即解析为 null，本轮冒烟阶段自踩自修，见 CHANGES #8） |
| 2 | `RecordRecipe.registryField`（新增字段；ArmorMaterial = `"ARMOR_MATERIAL"`） | 该值在 `BuiltInRegistries` 中的注册表字段 mojmap 名（Holder 包装的 `wrapAsHolder` 面；null = 仅 `Holder.direct`） |
| 3 | `hostHolderFormDesc(owner, name, idesc, recipeArg)` + `resolveHolderFormDesc` + `holderFormDescCache` | **静态判定（只读宿主类字节，按 owner.name.desc 缓存）**：`hostOwnerName`（已是宿主 obf 经 `obfToClass` 反向表原样；mojmap 经映射链；mod/平台类 → null 永不命中）→ `hostClassBytes` 读宿主类 → 同名同参个数方法逐位比对：非配方位必须 = mod 实参映射到宿主后的类型（`resolveHostTypeDesc`），配方位必须 = `L<Holder 宿主名>;`。宿主存在与 mod 描述符**完全一致**的方法 → null（原调用正确，不包装）；唯一 Holder 形态候选 → 返回宿主真实描述符；零命中/多义（INFO 诊断）/宿主不可见/Holder 不可解析 → null（保持原指令，真实 NSME 可诊断） |
| 4 | `holderHost()`（每进程一次缓存） | Holder 宿主 internal（1.21.1 = `jm`） |
| 5 | `ValueConversionBridge.convertCallArgs(owner, iname, idesc, what)` → 返回改写后描述符 | 先判定 Holder 形态；命中时**先**对全部配方位 `ensureBridge`（桥不可定义 → 包装与 desc 改写**一并**放弃，绝不发出 desc 与栈值类型不一致的字节）；每个配方位实参：`toRecord`+`checkcast record` 后追加 `wrapTop` = `INVOKESTATIC <X>Bridge.toHolder(Ljava/lang/Object;)Ljava/lang/Object;` + `CHECKCAST jm`（非末位实参仍在 stash/reload 区间内完成）；`visitMethodInsn` 用返回的描述符发出调用指令；`invokedynamic`（owner=null）永不命中 |
| 6 | `atSink(what, r, holderHost)` 语义升级 | 末位实参 / putfield / putstatic / areturn 共用：静态已是宿主 record 的栈顶在 **无** Holder 包装时仍按 SA-6.1 跳过（`staticallyTyped` 计数不变）；**有** Holder 包装时必须包装（`getstatic DUMMY_ARMOR_MATERIAL; → csf.<init>` 这类静态已是 record 的流也要 `toHolder`），不计入跳过 |
| 7 | `ArmedRecordRecipe.bridgeBytes()` | 同一桥类新增 `public static Object toHolder(Object)` → `TranslationEngine.recordHolder(String,Object)`（`valueBridgesDefined` 幂等面不变） |
| 8 | 运行期 `recordHolder`（内核静态入口，BehaviorProbe 记录）/ `convertToHolder` / `wrapAsHolder(registryField, value)` / `armedRecipe` | 已是 Holder → 原样；否则 `convertToRecord`（SA-6.1 链，失败 → null 不伪造空 Holder）→ `BuiltInRegistries.<registryField>.wrapAsHolder(record)`（vanilla 语义：`MappedRegistry.e(T)` = 已注册 → intrusive Reference，否则 `Holder.direct`；javap 实证）→ 注册表/方法不可用（INFO 带首因帧）→ `Holder.direct` 回退 → 两者皆无 → ERROR + null。SA-6.1 `wrapSoundAsHolder` 改为复用 `wrapAsHolder("SOUND_EVENT", …)`（同一反射面，equipSound `Direct{avo@…}` 回归保持）。诊断：`[VALUE_CONVERSION] wrapped host record csg -> Holder jm = Direct{…} (recipe …; value arrived as …; registry ARMOR_MATERIAL.wrapAsHolder, Holder.direct fallback)`（每 record←值类对一次） |
| 9 | 静态诊断 / 台账 | 类级：`[VALUE_CONVERSION] holder-wrap <mod类> :: <方法><desc> invoke csf.<init>(Lcsg;…)V arg[0/3] host sink form Holder<csg>=Ljm; (host has no record-typed overload); -> desc rewritten to (Ljm;Lcsf$a;Lcul$a;)V + nexus/bridge/ArmorMaterialBridge.toHolder + checkcast jm`；汇总行追加 `; N Holder<record>-form host sink(s) wrapped (toHolder + call desc rewritten)`；`CallSiteRewriter:` 行追加 `; holder-wrap: N Holder<record> sink(s)`。台账行尾：`… -> nexus/bridge/ArmorMaterialBridge.toRecord + checkcast csg + toHolder + checkcast jm [holder-wrap]`（SA-6.1 原行格式对非 Holder 槽逐字不变） |
| 10 | `TranslationSession` | `recordValueHolderWrap()` + `valueHolderWrapCount()`（自测断言面） |
| 11 | Javadoc | 类头 [D] 条目与 [D] 节说明补 SA-7.9 Holder 包装桥段落 |

## COMPILE

规定命令（EXIT=0，零 error）：
```
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src \
  -d /tmp/sa7_9_classes src/nexus/translate/TranslationEngine.java
→ EXIT=0（TranslationEngine.class 47106B；隐式编译依赖 158 个 class）
```

## SMOKE

冒烟工作区 `/home/z/sa79_smoke/`（仓库外）：`HolderWrapSmoke.java`（断言面）+ `build_and_run.sh`（编译 + 运行；`<engineOutDir> <runOutFile>`）。**真实工件**：宿主 = `real_client/1.21.1/classpath.txt`（client-1.21.1.jar + 56 库）URLClassLoader；mod = 真实 `data/component_pool/Botania-1.20.1-457-FORGE.jar`，走内核同构路径 `TinyRemapperIntegration.remapForgeSrgForHost(jar, home, "1.20.1")`（产物 `Botania-1.20.1-457-FORGE__srg__1.21.1__5a801fb7.jar`）+ `srgChainFor("1.20.1")` + `LEGACY_MOJMAP` 会话 + `NexusClassLoader` 完整 define 管线；映射 `data/mappings/1.21.1_server_mappings.txt`（生产同款）。与 SA-6.1 冒烟的差别：本轮**真正执行**构造链（`new ManasteelArmorItem(csf$a, cul$a)` 等经 bay 反射实例化），并读回 `ArmorItem.material` Holder。

### BEFORE（改前引擎 `/tmp/sa7_9_before`，同一冒烟）—— `run_before_final.out`，FAIL (failures=11)
```
SMOKE PASS: [S] raw jar-level-remapped ManasteelArmorItem calls csf.<init>(Lcsg;Lcsf$a;Lcul$a;)V (csg-typed, NSME on host)
SMOKE FAIL: [S] engine.rewrite rewrites the ArmorItem.<init> call site to host desc (Ljm;Lcsf$a;Lcul$a;)V => FAIL (rewritten desc=(Lcsg;Lcsf$a;Lcul$a;)V)
SMOKE FAIL: [C] EXECUTED new vazkii.botania.common.item.equipment.armor.manasteel.ManasteelArmorItem without VerifyError/NSME => FAIL (threw java.lang.NoSuchMethodError: 'void csf.<init>(csg, csf$a, cul$a)')
SMOKE FAIL: [D] EXECUTED new …ManaweaveArmorItem … => FAIL (threw java.lang.NoSuchMethodError: 'void csf.<init>(csg, csf$a, cul$a)')
SMOKE FAIL: [D] EXECUTED new …TerrasteelArmorItem … => FAIL (threw java.lang.NoSuchMethodError: 'void csf.<init>(csg, csf$a, cul$a)')
== SA-7.9 HOLDER-WRAP SMOKE SUMMARY: FAIL (failures=11) ==
```
（= SA-6.1 REQUESTS #2 预言的执行期 NSME，在真实 jar 上坐实。）

### AFTER（新引擎 `/tmp/sa7_9_classes`）—— `run_after_final.out`，**PASS (failures=0)，36/36，EXIT=0**
```
[H] host 1.21.1 ArmorItem.<init> takes Holder<ArmorMaterial> (jm<csg>), not csg => PASS
[H] host 1.21.1 ArmorItem has NO (csg, Type, Properties) constructor => PASS
[H] loader-patch emulation: BuiltInRegistries.ITEM (lt.g).m null -> IdentityHashMap, frozen true -> false (…post-freeze item construction policy)
[A] recipe ArmorMaterial ARMED for host record csg (SA-6.1 chain intact) => PASS
[S] engine.rewrite rewrites the ArmorItem.<init> call site to host desc (Ljm;Lcsf$a;Lcul$a;)V => PASS
[S] rewritten bytes call nexus/bridge/ArmorMaterialBridge.toHolder(Object) right before the ctor call => PASS
[S] rewritten bytes keep the mod->mod ManasteelArmorItem.<init>(Lcsf$a;Lcsg;Lcul$a;)V call site (no Holder on mod->mod sink) => PASS
[B] DUMMY_ARMOR_MATERIAL is a host csg record (SA-6.1 putstatic sink unchanged; NOT wrapped to Holder) => PASS
[C] EXECUTED new vazkii.botania.common.item.equipment.armor.manasteel.ManasteelArmorItem[class csf$a, class cul$a] via bay
[C] real ManasteelArmorItem constructed: is a host csf (ArmorItem) => PASS
[C] real ManasteelArmorItem.material field is a host jm (Holder<csg>), NOT a bare csg record => PASS
[C] real ManasteelArmorItem.material.value() is a host csg record built from the mod ArmorMaterial instance => PASS
[C] real ManasteelArmorItem: Holder-wrapped record keeps the mod values (enchantmentValue=18, Botania manasteel=18) => PASS
[C] real ManasteelArmorItem: host ArmorItem.getEnchantmentValue() (= material.get().getEnchantmentValue()) = 18 => PASS
[D] real ElementiumHelmItem -> ElementiumArmorItem … material is a host jm … => PASS   (enchantmentValue=18)
[D] real manaweave.ManaweaveArmorItem … material is a host jm … => PASS                  (enchantmentValue=18)
[D] real terrasteel.TerrasteelArmorItem … material is a host jm … => PASS               (enchantmentValue=26)
[E] BotaniaAPI.getManasteelArmorMaterial() still returns the bare host csg record (areturn sink not Holder-wrapped) => PASS
[F] ledger records the Holder-wrapped sink: ManasteelArmorItem.<init> -> csf.<init> arg[0/3] -> toRecord + checkcast csg + toHolder + checkcast jm [holder-wrap] => PASS
[F] session.valueHolderWrapCount() == ledger holder-wrap lines (2) => PASS
[F] mod->mod ManasteelArmorItem.<init>(Type, ArmorMaterial, Props) arg[1/3] sinks stay record-typed (4 bay sites, none Holder-wrapped) => PASS
[F] no runtime FATAL conversion failure logged => PASS
[F] runtime wrap diagnostic once per mod class: '[VALUE_CONVERSION] wrapped host record ... -> Holder' => PASS
== SA-7.9 HOLDER-WRAP SMOKE SUMMARY: PASS (failures=0) ==
```
引擎诊断（真实日志）：
```
[VALUE_CONVERSION] holder-wrap vazkii.botania.common.item.equipment.armor.manasteel.ManasteelArmorItem :: <init>(Lcsf$a;Lcsg;Lcul$a;)V invoke csf.<init>(Lcsg;Lcsf$a;Lcul$a;)V arg[0/3] host sink form Holder<csg>=Ljm; (host has no record-typed overload); -> desc rewritten to (Ljm;Lcsf$a;Lcul$a;)V + nexus/bridge/ArmorMaterialBridge.toHolder + checkcast jm
[VALUE_CONVERSION] vazkii.botania.common.item.equipment.armor.manasteel.ManasteelArmorItem: 2 host-record sink(s) rewritten to bridge toRecord(Object); 0 sink(s) statically already host-typed (no rewrite); 1 Holder<record>-form host sink(s) wrapped (toHolder + call desc rewritten)
CallSiteRewriter: vazkii.botania.common.item.equipment.armor.manasteel.ManasteelArmorItem legacy calls intercepted; value-conversion: 2 host-record sink(s) bridged; holder-wrap: 1 Holder<record> sink(s) -> 8397B -> 8577B
[VALUE_CONVERSION] wrapped host record csg -> Holder jm = Direct{csg[defense={HELMET=2, CHESTPLATE=6, LEGGINGS=5, BOOTS=2}, enchantmentValue=18, equipSound=Direct{avo@53975510}, repairIngredient=…$$Lambda…, layers=[csg$a@…], toughness=0.0, knockbackResistance=0.0]} (recipe ArmorMaterial; value arrived as csg; registry ARMOR_MATERIAL.wrapAsHolder, Holder.direct fallback)
```
（holder-wrap 站点共 2 = `[S]` 静态探针 1 + bay 内真实定义 1；`ElementiumHelmItem → ElementiumArmorItem(Type, Props)` 与 Manaweave/Terrasteel 均经 mod→mod `ManasteelArmorItem.<init>(Lcsf$a;Lcsg;Lcul$a;)V`（record 本体，不包装）汇聚到同一被包装的 `csf.<init>` 站点。）

### 冒烟环境说明（如实标注）
- 宿主 1.21.1 vanilla `Item.<init>(Properties)` 调 `BuiltInRegistries.ITEM.createIntrusiveHolder(this)`，`Bootstrap.bootStrap()` 冻结注册表后 vanilla（无 loader 补丁）jar 上 `new Item()` 抛 `This registry can't create intrusive holders` / `Registry is already frozen`——这是 **harness 环境限制**（真实游戏 NeoForge/Fabric registry-sync 均放行冻结后构造 Item），冒烟在宿主侧反射恢复 ITEM 注册表的 intrusive map + frozen 标志以**模拟 loader 补丁**（不碰引擎/mod 字节；`[H]` 行记录）。栈帧实证该异常来自 `cul.<init>` → `ju.f`，发生在 `csf.<init>` 已被成功解析之后（即 Holder 描述符链接已正确）。
- `csg.<clinit>`（CODEC）需要 vanilla bootstrap（`tryDetectVersion` 不够，冒烟实测 "Not bootstrapped"），故保留 `Bootstrap.bootStrap()`。

### 回归
| 自测 | 结果 |
|---|---|
| SA-6.1 `ValueConversionSmoke record-host`（真实 1.21.1 + 真实 Botania；新引擎类路径） | **31/31 PASS, EXIT=0**（`/home/z/sa79_smoke/sa61_regress/run_record.out`；[A]-[F] 全部逐字保持，equipSound `Direct{avo@…}` 保持） |
| SA-6.1 `ValueConversionSmoke interface-host`（1.20.x 接口形态负控） | **7/7 PASS, EXIT=0**（配方休眠、零桥类、台账为空） |
| `nexus.selftest.ResourceLocationBridgeSelfTest` 1.21.1 / 1.20.1 | PASS (failures=0) / PASS (failures=0) |
| SA-5.6 `InterfaceKindChangeSmoke`（record stub 宿主） | 14 PASS / 0 FAIL 后在 [R] 反应式步骤中止：`synth.ObfForm` `NoClassDefFoundError: csg`（bay `hostFallback` 对 stub 目录解析失败）。**改前引擎同一冒烟结果逐字相同**（`/home/z/sa79_smoke/sa56_before/run.out`）= 当前树 `NexusClassLoader` 演进导致的 harness 环境漂移，非本轮回归（SA-6.1 当时 17/17 为其时树状态）。 |

## REQUESTS

1. **【消账 · SA-6.1 REQUESTS #2】** ArmorItem 构造器 Holder 形态已在本桥闭环（desc 改写 + toHolder 包装），无需 HostMemberAdapter 新增条目。
2. **【信息 · 翻译管线 owner】调用描述符跨版形态族**：本轮 Holder 形态判定（宿主类字节同名同参个数方法逐位比对 + 调用 desc 改写）是一般化机制，目前只对「配方位 = Holder<record>」启用；同类跨版签名变化（如 SA-6.1 REQUESTS #3 的 `SoundEvents` 字段 `avo→jm`、HostMemberAdapter 的 DESC_WIDEN 族）可复用 `hostHolderFormDesc` 的候选比对骨架扩展为通用 `hostCallDesc`（非配方位放宽为子类型兼容）。
3. **【信息 · harness】** 冒烟升格为树内自测时（`src/nexus/selftest/HolderWrapSelfTest.java`）须带上 ITEM 注册表 loader 补丁模拟（`lt.g.m`/`l`），否则 vanilla 冻结后 `new Item()` 必抛；参数 `<mappings> <repoHome> <real_client/1.21.1> <botania.jar> <workDir>`，现位于 `/home/z/sa79_smoke/HolderWrapSmoke.java`。
4. **【信息 · 已知残留（SA-6.1 REQUESTS #4 未承接）】** `TerrasteelArmorItem.m_7167_` 的 `invokeinterface csg.m_7364_(Type)`（接收者形态）仍不在范围：若该路径以 Holder/record 接收者执行仍 ICCE，需接收者转换或 `invokeinterface→invokevirtual` 改写。
5. **【可选 · 主代理】INDEX.md 行更新**：SA-7.9 = ArmorItem 构造器 Holder 包装桥（消 SA-6.1 REQUESTS #2）。
