# Round 8 · SA-8.10 — Spigot 命名空间模式：同名异指 Fluid(=FluidState) 语境解决（SA-7.7 关键 REQUEST #1）

## STATUS
DONE（会话级 Spigot 命名空间模式 + 类级预扫自动判定 + 独立语境冲突表；Dynmap `IBlockData.u:()Lnet/minecraft/world/level/material/Fluid;` 改写后 = **`dtc.u:()Lepe;`**（宿主 `BlockStateBase.getFluidState()` 真实描述符），紧随的 `Fluid.c:()Z` = **`epe.c:()Z`**（FluidState.isEmpty）；JDK21 编译 exit 0；真实 Dynmap 字节 × 真实 1.21.1 客户端类路径冒烟 **29/29 PASS**，javap 独立复核一致；SA-7.7 冒烟重跑：生产断言全 PASS，仅 3 条"表大小/未收录"断言按设计变化（52→57 条、BlockBase$BlockData 已收录）；全 jar 扫描 106/106 类无异常）。
改动文件（仅名下）：`src/nexus/translate/TranslationEngine.java`（32 处 SA-8.10 标记，全部在 Spigot 命名空间面：`rewrite/rewriteCalls/remapNamespace/InterfaceKindFilter` 透传语境布尔、`NamespaceRemapper` 语境字段 + `map()` 语境分支 + `spigotOwnerToMojmapOwner` 语境分支 + `spigotCtxArgsToMojmap`、静态语境表装载/查询/日志/预扫节、`TranslationSession` 模式与台账；mojmap 链 `[A]/[C]/[D]` 逻辑零改动）、`data/mappings/spigot_class_names.properties`（+5 条伴生名，头注更新）、`data/mappings/spigot_class_names_ctx.properties`（**新建**，2 条冲突条目）。
未手写 ASM 修改 net/minecraft 类（语境对 `net/minecraft/*`、`com/mojang/*` 类自身显式关闭）/ 未 git 操作 / 未启动游戏。冒烟工程在舱外：`/home/z/sa810_smoke/`（`Smoke810.java`、`smoke.txt`、`javap_rewritten.txt`、`jarscan.txt`、`out/BukkitVersionHelperSpigot121.rewritten.class`、`probe/`）。

## Fluid 语境处理（设计）
问题：Spigot `net.minecraft.world.level.material.Fluid` = mojmap `FluidState`(epe)，mojmap `Fluid`(epd) = Spigot `FluidType`。SA-7.7 主表"mojmap 命中优先"（Forge/Fabric mod 零扰动）使 `Lnet/minecraft/world/level/material/Fluid;` 经 mojmap 直达被译成 `Lepd;`，而 `IBlockData.u()` 宿主真实返回 `Lepe;`（JVMS §5.4.3.3 按 name+desc 解析 → NSME 风险）；`Fluid.c:()Z`（FluidState.isEmpty）落在 mojmap Fluid 上 = `epd.c()F`，描述符不符。
解法（三层）：
1. **语境判定** `TranslationSession.spigotContext(className, bytes)`：① `net/minecraft/*`/`com/mojang/*` 类自身永不进入；② 会话显式置位 `setSpigotNamespace(TRUE|FALSE|null)` > `-Dnexus.spigotNamespace=true|false`；③ 自动：**类级常量池预扫**（`firstSpigotOnlyRef`，纯字节解析 CONSTANT_Utf8：裸类名精确匹配 + desc/signature 内嵌 `Lnet/minecraft/…;` 正则到类名边界）——命中任一主表 Spigot-only 名（IBlockData、BlockPosition…）即判为 Spigot 编译类；mojmap 编译的 mod 不命中任何 Spigot-only 键 → 语境关闭 → 引擎行为与接入前一致。结果按类名缓存（有界）。
2. **语境生效点 = `NamespaceRemapper.map()`**：ASM `ClassRemapper` 的全部类名出口（owner、**desc/signature 内嵌类型**、帧、注解、checkcast、ldc type）都经 `map()`，故 desc 内嵌的 `LFluid;` 与 owner 同源换为 `FluidState -> epe`（任务书"在 mapDesc 前对 desc 内 Spigot 类名做同表替换"由此在 `map()` 单点实现，覆盖面比只改 desc 更全）。语境分支**先于** mojmap 查语境冲突表 → mojmap → 宿主 obf，再落 mojmap/主表；每名一行 `[TRANSLATE] CLASS … (spigot-namespace context …)` + 会话台账 `spigotContextResolves`。
3. **成员链同源切换**：`mapFieldName/mapMethodName` 的 owner 归一（`spigotOwnerToMojmapOwner`）在语境下先查冲突表（Spigot Fluid → FluidState，即使该名同时是 mojmap 表内另一类）→ ProGuard 按 `FluidState.c()Z` 解析 = `c`（非语境会按 `Fluid.c()` = getExplosionResistance）；方法实参 desc 内嵌的 Spigot 名同样换成 mojmap 形态再组 ProGuard 键（`spigotCtxArgsToMojmap`；字段键不含 desc，保持 `""`）。
`[A]` 阶段的 SA-6.5 desc 咨询 remapper 与 `[C]` InterfaceKindFilter 的 `ns.map(iface)` 都改为接收同一语境布尔（`rewrite()` 一次判定后透传），两阶段对 `Fluid` 的解释一致；`rewriteGenerated` 走 3 参 `remapNamespace` 自行判定（引擎生成类为 mojmap 名，自动模式必为 false）。

## CHANGES
### TranslationEngine.java（Spigot 命名空间面）
| 位置 | 改动 |
|---|---|
| `boot()` | 记下语境冲突表同目录位置 `spigotContextNamesBeside`（`-Dnexus.spigotClassNamesCtx` 显式路径优先） |
| `rewrite()` / `rewriteCalls(…, spigotCtx)` / `remapNamespace(…, spigotCtx)` / `InterfaceKindFilter(…, spigotCtx)` | 一次判定 `session.spigotContext(className, bytes)` 后透传；3 参 `remapNamespace` 保留（自判定） |
| `NamespaceRemapper` | `spigotCtx` 字段 + 双构造（1 参 = false 兼容）；`map()` 语境分支（冲突表先于 mojmap，日志+台账）；`spigotOwnerToMojmapOwner` 语境分支；`resolveMethodName` 实参 desc 语境归一 |
| 静态节 | `SPIGOT_CONTEXT_NAMES_FILE`/`PROP`、`nexus.spigotNamespace`、`spigotContextClassNames()`（懒加载只读快照）、`loadSpigotTable(...)` 泛化装载器（主表/语境表共用，日志标签与语义说明参数化）、`spigotCtxToMojmap`（精确键）、`logSpigotContextClass`、`firstSpigotOnlyRef(byte[])`（常量池解析，未知 tag 保守不判语境）、`referencesSpigotOnlyName` |
| `TranslationSession` | `setSpigotNamespace(Boolean)` / `spigotNamespaceOverride()` / `spigotContext(className, bytes)` / `spigotContextClasses()` / `spigotContextResolves()`（台账有界） |
### data/mappings/spigot_class_names_ctx.properties（新建，2 条；仅语境下先于 mojmap）
`net.minecraft.world.level.material.Fluid=net.minecraft.world.level.material.FluidState`、`net.minecraft.world.effect.MobEffect=net.minecraft.world.effect.MobEffectInstance`（第二个同名异指：mojmap MobEffectInstance 的 Spigot 名就是 MobEffect，mappings.dev 1.21.1 复核）。
### data/mappings/spigot_class_names.properties（52 → 57 条；头注指向语境表）
非冲突伴生名（mojmap 无同名类，主表 miss 链即可，语境无关）：`FluidType=Fluid`、`FluidTypeFlowing=FlowingFluid`、`MobEffectList=MobEffect`、`BlockBase=BlockBehaviour`、`BlockBase$BlockData=BlockBehaviour$BlockStateBase`（SA-7.7 REQUESTS #2 兑现）。来源：mappings.dev 1.21.1 各类页 Spigot 行 curl 复核；目标类均存在于宿主映射（epd/epc/brx/dtb/dtb$a）。

## COMPILE
```
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src \
  -d /home/z/sa810_smoke/classes src/nexus/translate/TranslationEngine.java
→ exit 0（仅 deprecation/unchecked 提示；sourcepath 连带编译 41 个 nexus/translate 类）
```

## SMOKE（真实类路径 real_client/1.21.1/classpath.txt 57 条目；宿主加载器 parent=platform；引擎类 /home/z/sa810_smoke/classes）
`java -cp "smoke_classes:classes:lib/*" Smoke810`；引擎 `boot(data/mappings/1.21.1_client_mappings.txt, "1.21.1", hostLoader)`（两表按同目录规则自动装载）；会话 `engine.newLegacySession(null)`；被测字节 = `data/component_pool/Dynmap-3.7-beta-8-spigot.jar!org/dynmap/bukkit/helper/v121/BukkitVersionHelperSpigot121.class`。
```
  [PASS] Spigot main table loaded (57 entries: SA-7.7 52 + 5 companion names) -- size=57
  [PASS] Spigot context table loaded from beside the host mappings (Fluid=FluidState, MobEffect=MobEffectInstance) -- {…Fluid=…FluidState, …MobEffect=…MobEffectInstance}
  [PASS] host truth: dtc.u() returns epe (FluidState), epe.c()Z, epd.c()F        ← 真实 client-1.21.1.jar 只读反射
  [PASS] input Dynmap bytes carry IBlockData.u:()LFluid; followed by Fluid.c:()Z (SA-7.7 REQUESTS #1 symptom) -- IBlockData.u x1, Fluid.c x1
  [PASS] [baseline] context OFF keeps SA-7.7 behaviour: dtc.u:()Lepd; + epd.c:()Z (desc/return type mismatch) -- x1, x1   ← 旧行为复现
  [PASS] [baseline] no context ledger entries when OFF
  [PASS] auto mode: Dynmap class is detected as Spigot-compiled (prescan hits Spigot-only names like IBlockData) -- [org/dynmap/…/BukkitVersionHelperSpigot121 (prescan hit net/minecraft/core/IRegistryCustom$Dimension)]
  [PASS] [A+B] IBlockData.u:()Lnet/minecraft/world/level/material/Fluid; -> dtc.u:()Lepe; (host getFluidState desc) -- dtc.u:()Lepe; x1; dtc.u:()Lepd; x0
  [PASS] [A+B] Fluid.c:()Z -> epe.c:()Z (FluidState.isEmpty; owner normalised to FluidState before member lookup) -- epe.c:()Z x1, epd.c:()Z x0
  [PASS] [A+B] no instruction of the rewritten class references mojmap Fluid (epd) any more -- Lepd; mentions=0
  [PASS] [A+B] no instruction references the Spigot Fluid name any more
  [PASS] session ledger: context resolve Fluid -> FluidState -> epe -- [net/minecraft/world/level/material/Fluid -> …FluidState -> epe, (x2: [A] 咨询面 + [B])]
  [PASS] session ledger: Dynmap class recorded as context class (prescan reason)
  [PASS] log: [TRANSLATE] CLASS ... Fluid -> ... FluidState -> epe (spigot-namespace context ...)
  [PASS] SA-7.7 regression: Spigot-only owners still rewritten (js.iterator x2, ddw$b.toString x1) + SA-6.5 dfy.q:Ljs; x2
  [PASS] session ledger: SA-7.7 class chain entries still recorded (RegistryBlockID -> IdMapper -> js) -- entries=197
  [PASS] [N1] mojmap-compiled class is NOT in Spigot context (no Spigot-only name in its constant pool)
  [PASS] [N1] mojmap BlockState.getFluidState()FluidState -> owner dtc, desc ()Lepe; (mojmap FluidState kept, not epd) -- [invokevirtual dtc.getFluidState:()Lepe;] (member name unchanged = pre-existing walkHierarchy slashed-owner issue, REQUESTS)
  [PASS] [N1] mojmap FluidState.isEmpty() (declared on the class) -> epe.c:()Z
  [PASS] [N1] mojmap Fluid.isEmpty() -> epd.b:()Z (mojmap Fluid kept, not Spigot FluidState)
  [PASS] [N1] no context resolve recorded for mojmap classes
  [PASS] [N2] Fluid-only class is not auto-detected as Spigot (Fluid is also a mojmap name -> ambiguous)
  [PASS] [N2] auto: Fluid.c:()Z stays mojmap epd.c:()Z (explicit session mode needed for Fluid-only classes)
  [PASS] [N2] forced session mode: Fluid.c:()Z -> epe.c:()Z and the class is ledgered as session-forced -- [synth/spigot/FluidOnlyProbe (session-forced)]
  [PASS] [N2] forced mode never applies to net/minecraft/* class bytes (MC classes keep mojmap semantics)
  [PASS] [N3] Spigot MobEffect.b:()Z (= MobEffectInstance.isInfiniteDuration) -> brz.b:()Z (not mojmap MobEffect brx)
  [PASS] [N3] same class: MobEffect-typed method parameter desc rewritten to (Lbrz;)Z
  [PASS] [N3] same class: field of Spigot-only type IBlockData -> dtc (SA-7.7 chain, unchanged) -- [f:Ldtc;]
  [PASS] [N4] Spigot FluidType (main table companion) -> mojmap Fluid epd, isEmpty -> b -- [invokevirtual epd.b:()Z]
SMOKE RESULT: ALL PASS
```
javap 独立复核（`javap -v -p out/BukkitVersionHelperSpigot121.rewritten.class`，不依赖冒烟的 ASM 扫描；`javap_rewritten.txt`）：
```
       274: invokevirtual #905                // Method dtc.u:()Lepe;      ← 原 IBlockData.u:()Lnet/minecraft/world/level/material/Fluid;
       277: invokevirtual #908                // Method epe.c:()Z         ← 原 Fluid.c:()Z
```
（常量池仍残留旧 `#318 IBlockData.u:()L…Fluid;` / `#322 Fluid.c:()Z` Utf8/Methodref——ASM copy-pool 既有行为，无指令引用，SA-7.7 已述。）
引擎日志（`/home/z/sa810_smoke/nexus-loader.log`）：`Spigot context class-name table loaded: 2 entries from …/spigot_class_names_ctx.properties`；`[TRANSLATE] CLASS net/minecraft/world/level/material/Fluid -> net.minecraft.world.level.material.FluidState -> epe (spigot-namespace context: same-name Spigot entry consulted before the mojmap table)`；`[TRANSLATE] CLASS net/minecraft/world/effect/MobEffect -> net.minecraft.world.effect.MobEffectInstance -> brz (…)`。
SA-7.7 冒烟重跑（`/home/z/sa77_smoke/Smoke77.java` + 新引擎类）：present 模式生产断言全 PASS（11 条 owner 形态、0 泄漏、[N1] mojmap 语义保持、[N7] MC 类字节照常），**3 条按设计变化**：`Spigot table loaded (52 entries)` → 57、同名日志断言 → 57、`[N2] BlockBase$BlockData stays leaked` → 现已解析为 `dtb$a`；absent 模式 ALL PASS（两表皆缺 = 引擎与接入前一致）。
全 jar 探针（`JarScan77`，Dynmap 106 个引用 net/minecraft 的类逐一经 `engine.rewrite`）：106/106 重序列化无异常；1.21.x 辅助类中 Fluid 语境解析生效（日志见上）；仍存活的非 mojmap 名只剩 `net/minecraft/server/v1_13_R2…v1_16_R3/**`（旧版 helper 的 relocated 包）、`chunk/ChunkStatus`（旧版包名）、`SerializableChunkData`（宿主无此类）、`Material`（LEGACY_PROVIDED 自有面）——与 SA-7.7 结论一致。

## REQUESTS（均在本人物料之外）
1. **mojmap 面既有缺陷（本轮冒烟发现，非 SA-8.10 引入）**：`NamespaceRemapper.resolveMethodName` 调 `walkHierarchy(owner, …)` 时传入的是斜杠形 owner（`net/minecraft/world/level/block/state/BlockState`），而 `walkHierarchy` 首行 `hostMappings.obfInternal(mojmapOwner)` 查的是点号键 → 恒 null → 层级回退从不生效；父类/父接口声明的 mojmap 成员（`BlockState.getFluidState()` 声明于 `BlockBehaviour$BlockStateBase`、`BlockState.getBlock()` 等）经 ProGuard 直查 miss 后保持 mojmap 名（冒烟 [N1]：`dtc.getFluidState:()Lepe;`）→ 运行期 NSME。`resolveObfOwnerMojmapName` 路径传入点号 owner 故正常。修法一行：`walkHierarchy` 开头 `mojmapOwner = mojmapOwner.replace('/', '.')`。本轮按"仅 Spigot 命名空间面"未动（Spigot 成员名为 obf 名，不依赖此回退）。
2. **Bukkit 插件舱接线**：自动预扫对"只引用 Fluid/MobEffect 等冲突名、不引用任何 Spigot-only 名"的类无法判定（冒烟 [N2]），建议插件加载器在创建 `TranslationSession` 后对 `plugins/` 舱显式 `setSpigotNamespace(true)`（或全局 `-Dnexus.spigotNamespace=true`）；mod 舱保持自动。
3. **SA-7.7 冒烟脚本**：`/home/z/sa77_smoke/Smoke77.java` 的 `52 entries`（2 处）与 `[N2] BlockBase$BlockData stays leaked` 断言需更新为 57 条 / 已解析版本。
4. **语境表扩展**：其他版本若出现新的同名异指 Spigot 名，只需追加到 `spigot_class_names_ctx.properties`（主表保持"mojmap 不存在的 Spigot 名"约束）；可按宿主版本做冲突键自检（键不得与主表键重叠、目标须存在于宿主映射）。
5. **端到端**：真实 1.21.1 舱内加载 Dynmap，确认 `BukkitVersionHelperSpigot121` 的 `getFluidState` 调用链（`dtc.u:()Lepe;` → `epe.c:()Z`）不再 NSME；下一跳预期落在 REQUESTS #1 的 mojmap 层级回退或 `MinecraftServer.getServer()`（客户端 jar 缺此静态方法）。
