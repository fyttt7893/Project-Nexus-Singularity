# Round 7 · SA-7.7 — Spigot 类名→mojmap 映射表接入类链（Dynmap owner 泄漏）

## STATUS
DONE（新建 Spigot→mojmap 类名表 **52 条**；`NamespaceRemapper.map` 在 mojmap 表 miss 后接 Spigot 表→mojmap→宿主 obf 两跳，成员链 owner 同源归一；JDK21 编译通过；真实 Dynmap `BukkitVersionHelperSpigot121` 字节 × 真实 1.21.1 类路径冒烟 **present 模式 ALL PASS / absent（表缺失基线）模式 ALL PASS**；SA-6.5 REQUESTS #2 的 8 条泄漏指令所属 owner 族 **RegistryBlockID / BlockAccessAir / BlockPosition / BiomeBase 全部改写为 obf 名**，改写后类内 **0 条指令**再引用表中任一 Spigot 名）。
改动文件（仅名下两份）：`src/nexus/translate/TranslationEngine.java`（12 处 SA-7.7 标记：类注释 [B] 段 +1 句、boot 记表位置 +5 行、`map()` Spigot 分支 +15 行、`mapFieldName/mapMethodName` owner 归一各 +2 行、`NamespaceRemapper.spigotOwnerToMojmapOwner` +20 行、静态表装载/解析/日志节 +120 行、`TranslationSession` 台账 +15 行；其余零改动）、`data/mappings/spigot_class_names.properties`（新建，52 条）。
未触碰 net/minecraft 类字节（本链只做名字解析，不改写 MC 类；冒烟 [N7] 实证 MC 命名空间类字节经 [B] 类名链行为与既有 mojmap 链一致）/ 未 git 操作 / 未启动游戏。冒烟工程在舱外：`/home/z/sa77_smoke/`（`Smoke77.java`、`JarScan77.java`、`verify_table.py`、`mappingsdev_check.py`、`smoke_present.txt`、`smoke_absent.txt`、`jarscan.txt`、`javap_rewritten.txt`、`present/out/BukkitVersionHelperSpigot121.rewritten.class`）。

## 映射表（data/mappings/spigot_class_names.properties，52 条）
| 分组 | 条数 | 代表条目（Spigot → mojmap，1.21.1 宿主 obf） |
|---|---|---|
| SA-6.5 REQUESTS #2 的 owner 族 | 5 | `core.RegistryBlockID`→`core.IdMapper`(js) · `world.level.BlockAccessAir`→`world.level.EmptyBlockGetter`(dcl) · `core.BlockPosition`→`core.BlockPos`(jd) · `world.level.biome.BiomeBase`→`Biome`(ddw) · `BiomeBase$ClimateSettings`→`Biome$ClimateSettings`(ddw$b) |
| Dynmap 同类其余 Spigot 引用 | 24 | `IRegistry`→`Registry`(jz) · `RegistryBlocks`→`DefaultedRegistry`(jh) · `IRegistryCustom$Dimension`→`RegistryAccess$Frozen`(ka$b) · `HolderLookup$a`→`HolderLookup$Provider`(jo$a) · `MinecraftKey`→`ResourceLocation`(akr) · `IBlockData`→`BlockState`(dtc) · `IBlockAccess`→`BlockGetter`(dcc) · `TileEntity`→`BlockEntity`(dqh) · `WorldServer`→`ServerLevel`(aqu) · `TagsBlock`→`BlockTags` · `BlockFluids`→`LiquidBlock` · `IChunkAccess`→`ChunkAccess`(duy) · NBT 11 条（`NBTTagCompound`→`CompoundTag` ub…） |
| Dynmap jar 其余 1.21.x 辅助类引用 | 10 | `NBTTagList`→`ListTag`(uh) · `ChunkProviderServer`→`ServerChunkCache` · `PlayerChunkMap`→`ChunkMap` · `DataBits`→`BitStorage` · `ChunkCoordIntPair`→`ChunkPos` · `BiomeFog($GrassColor)`→`BiomeSpecialEffects($GrassColorModifier)` · `BlockRotatable`→`RotatedPillarBlock` · `ChunkRegionLoader`→`ChunkSerializer` · `IRegistryWritable`→`WritableRegistry` |
| 其他常见 Spigot 名（内核桩引用面同款） | 13 | `Chunk`→`LevelChunk` · `World`→`Level` · `Vec3D`→`Vec3` · `EnumDirection`→`Direction` · `EntityHuman`→`Player` · `EntityPlayer`→`ServerPlayer` · `EntityTypes`/`EntityLiving`/`PlayerInventory`/`TileEntityTypes`/`IChatBaseComponent`/`ChatModifier`/`MovingObjectPositionBlock` |

**来源与核对（全部三条独立核对通过，脚本 `mappingsdev_check.py` / `verify_table.py` 留档）**：
1. `javap -v -p` 列出 Dynmap `BukkitVersionHelperSpigot121` 全部 `Fieldref/Methodref/InterfaceMethodref`（48 条 MC 引用），其中 owner 为 mojmap 表不存在的 Spigot 名即泄漏面；按表中映射后 **43/43 成员引用在 real_client/1.21.1/client-1.21.1.jar 上 javap 可解析**（含层级继承，如 `RegistryBlockID.iterator`→`js.iterator`、`BlockAccessAir.a`→`dcl.a:Ldcl;`、`IChunkAccess.k/u`→`duy`）；`MinecraftServer.getServer` 为客户端 jar 缺成员（非本链面）、`IRegistry.iterator` 继承自 `java.lang.Iterable`。
2. mappings.dev 1.21.1 各类页 **Spigot 命名空间行**逐条比对：**52/52 MATCH**（修正了两处凭记忆的错判：`RegistryBlocks`≠MappedRegistry 而是 **DefaultedRegistry**；`BlockAccessAir`↔**EmptyBlockGetter**；`IChunkAccess`↔**ChunkAccess** 而非 LevelChunk）。
3. 冲突检查：52 个键 **无一**是 1.21.1 mojmap 表中的类名（mojmap 命中优先，表只在 miss 后咨询，故表内不收同名异指条目）；52 个目标 **全部**存在于宿主 mojmap 表。

## CHANGES
### TranslationEngine.java（类名链面）
1. **表装载**（`spigotClassNames()` public static，懒加载一次、只读快照）：路径序 `-Dnexus.spigotClassNames` > `boot(mappingsFile)` 记下的同目录 `spigot_class_names.properties`（`spigotClassNamesBeside`）> `nexus.home|user.dir` 下 `data/mappings/`；文件缺失/不可读 = 空表 = 本链关闭（引擎行为与接入前完全一致，absent 模式实证）。仅收 `net.minecraft.*=net.minecraft.*` 形键值；一行 INFO `Spigot class-name table loaded: N entries from <path>`。
2. **`spigotToMojmap(dotted)`**：精确键 → 内部类外层前缀派生（`Foo$Bar`→`mojmap(Foo)$Bar`，**仅限大写开头的具名后缀**；`$1`/`$a` 形不派生——两套映射的匿名类编号无对应保证，宁可 miss 保留真实 NCDFE，冒烟 [N6]）。
3. **`NamespaceRemapper.map()`**：`net/minecraft/*` 且非 legacy-provided → mojmap 表命中即返回（不变）→ **miss 才**查 Spigot 表→mojmap→`obfInternal` → 命中返回 obf 并记 `[TRANSLATE] CLASS <spigot> -> <mojmap> -> <obf> (spigot-class-name chain: mojmap table miss, Spigot table hit)`（每名一行、4096 上限去重）+ 会话台账；仍 miss → 既有 `recordUnmapped` + 原名直通。ASM `ClassRemapper` 的所有类名出口（owner/desc/signature/注解/checkcast/ldc type/帧）都经 `map()`，故一处接入全链生效（Signature 实证：`reg` 字段 `Lnet/minecraft/core/IRegistry<Lnet/minecraft/world/level/biome/BiomeBase;>;` → `Ljz<Lddw;>;`）。
4. **成员链 owner 归一**（`mapFieldName`/`mapMethodName` 开头，`spigotOwnerToMojmapOwner`）：owner 为 mojmap 表未知的 `net/minecraft/*` 且命中表 → 换成 mojmap owner 再走既有 ProGuard/`walkHierarchy`/`resolveObfOwnerMojmapName`/`isObfOwner` 链；mojmap 已知 owner 零扰动。Spigot 字节成员名本就是 obf 名（`q`、`aD_`、`iterator`），ProGuard 按 mojmap 名键天然 miss 后直通即正确——归一只为让回退面看到真实类。
5. **`TranslationSession`**：`spigotClassResolves`（上限 256）+ `recordSpigotClassResolve` + public `spigotClassResolves()`（报告/自测断言面）。
6. 类注释 [B] 段 +1 句说明。不改 `[A]`/`[C]`/`[D]`、不改 `rewrite()` 顺序与返回语义、不改 SA-6.5 的 `visitFieldInsn` desc 钩子（其对 `Block.q` 的咨询路径因 desc 已被类链译出而自然不再触发——生产结果 `dfy.q:Ljs;` 不变，见 SMOKE）。

## COMPILE
```
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /home/z/sa77_smoke/classes src/nexus/translate/TranslationEngine.java
→ exit 0（仅 deprecation/unchecked 提示；sourcepath 连带编译 158 class）
```

## SMOKE（真实类路径 real_client/1.21.1/classpath.txt 57 条目；宿主加载器 parent=platform；引擎类 /home/z/sa77_smoke/classes）
`java -Dsa77.mode=present|absent -cp "smoke_classes:classes:lib/*" Smoke77`；引擎 `TranslationEngine.boot(data/mappings/1.21.1_client_mappings.txt, "1.21.1", hostLoader)`（表按同目录规则自动装载）；会话 `engine.newLegacySession(null)`；被测字节 = `data/component_pool/Dynmap-3.7-beta-8-spigot.jar!org/dynmap/bukkit/helper/v121/BukkitVersionHelperSpigot121.class`。
```
== SA-7.7 smoke (mode=present)
  [PASS] Spigot table loaded from beside the host mappings (52 entries) -- RegistryBlockID->net.minecraft.core.IdMapper
  [PASS] input Dynmap bytes carry the SA-6.5 leaked owner forms as member insns (RegistryBlockID.iterator x2, BlockAccessAir.a, BlockPosition.c/u/v/w, BiomeBase.i field+method, BiomeBase.g, BiomeBase$ClimateSettings.toString) -- target member insns=11 (+ type insns new/checkcast=9)
  [PASS] [A+B] every leaked-owner instruction is rewritten to its host obf form (11 member insns) -- js.iterator x2; dcl.a:Ldcl; x1; jd.c:Ljd; x1; jd.u/v/w x1 each; ddw.i:Lddw$b; x1; ddw.i()I x1; ddw.g()F x1; ddw$b.toString x1
  [PASS] [A+B] no instruction references a target Spigot owner any more (owner or desc) -- remaining=0
  [PASS] [A+B] no instruction of the rewritten class references ANY of the 52 Spigot names (owner/desc) -- remaining=0
  [INFO] instructions still in net/minecraft/* form (2): MinecraftServer.getServer / MinecraftServer.bc  ← 宿主真名（未混淆类），bc 的 desc 已译为 ()Lka$b;
  [PASS] log: [TRANSLATE] CLASS net/minecraft/core/RegistryBlockID -> net.minecraft.core.IdMapper -> js
  [PASS] log: [TRANSLATE] CLASS net/minecraft/world/level/BlockAccessAir -> net.minecraft.world.level.EmptyBlockGetter -> dcl
  [PASS] log: [TRANSLATE] CLASS net/minecraft/world/level/biome/BiomeBase$ClimateSettings -> net.minecraft.world.level.biome.Biome$ClimateSettings -> ddw$b
  [PASS] session ledger records the 4 SA-6.5 owner families (Spigot -> mojmap -> obf) -- entries=197
  [PASS] session.unmappedRefs no longer records any Spigot table name
  [PASS] [A+B] SA-6.5 regression: getstatic dfy.q:Ljs; x2 still produced
  [PASS] [A+B] SA-6.5 desc-rewrite consultation superseded by the class chain (no [NSME-RESOLVE] desc-rewrite for Block.q)
  [PASS] [N1] mojmap-compiled bytes keep mojmap semantics (Fluid stays epd = mojmap Fluid, not Spigot FluidState epe)
  [PASS] [N2] Spigot name NOT in table (BlockBase$BlockData) stays leaked (real NCDFE diagnosis kept)
  [PASS] [N3] explicit inner entry: BiomeBase$ClimateSettings -> ddw$b (invoke owner)
  [PASS] [N4] explicit inner entry: IRegistryCustom$Dimension -> ka$b (RegistryAccess$Frozen)
  [PASS] [N5] Spigot obf-form inner name HolderLookup$a -> jo$a (HolderLookup$Provider)
  [PASS] [N6] anonymous inner suffix ($1) is NOT derived from the outer entry
  [PASS] [N7] net/minecraft/* class bytes still pass [B] class chain (getstatic dfy.q:Ljs;)
  [INFO] Spigot names still present in the class file bytes: 29 (constant-pool leftovers, see below)
SMOKE RESULT (present): ALL PASS
== SA-7.7 smoke (mode=absent)  ← 表复制到隔离目录旁无表 + nexus.home 指向隔离目录
  [PASS] [absent] Spigot table resolves to EMPTY (chain disabled) -- size=0
  [PASS] [absent] baseline reproduced: every target-owner mention still leaks except SA-6.5's 2 Block.q descs -- input mentions=27 output mentions=25
  [PASS] [absent] baseline: RegistryBlockID.iterator owner still leaks (SA-6.5 REQUESTS #2 symptom) -- x2
  [PASS] [absent] no [TRANSLATE] CLASS line without the table
  [PASS] [absent] session ledger empty
SMOKE RESULT (absent): ALL PASS
```
javap 独立复核（`javap -v -p present/out/…/BukkitVersionHelperSpigot121.class`，不依赖冒烟的 ASM 扫描；`javap_rewritten.txt`）：
```
getBlockNames():          7: invokevirtual #830 // Method js.iterator:()Ljava/util/Iterator;      ← 原 RegistryBlockID.iterator
initializeBlockStates(): 25: invokevirtual #830 // Method js.iterator:()Ljava/util/Iterator;
                        171: getstatic     #882 // Field dcl.a:Ldcl;                              ← 原 BlockAccessAir.a
                        174: getstatic     #887 // Field jd.c:Ljd;                               ← 原 BlockPosition.c
getBiomeBaseList…:        4: getfield      #915 // Field ddw.i:Lddw$b;                          ← 原 BiomeBase.i (GETFIELD)
                          7: invokevirtual #916 // Method ddw$b.toString:()Ljava/lang/String;     ← 原 BiomeBase$ClimateSettings.toString
                          6: invokevirtual #911 // Method ddw.i:()I                              ← 原 BiomeBase.i:()I (getWaterColor)
                          4: invokevirtual #912 // Method ddw.g:()F                              ← 原 BiomeBase.g:()F
getLightLevel…:           9: invokevirtual #936/#938/#939 // Method jd.u/v/w:()I                 ← 原 BlockPosition.u/v/w
  private static jz<ddw> reg;   descriptor: Ljz;   Signature: #821 // Ljz<Lddw;>;                 ← 原 IRegistry<BiomeBase>
```
代码行里剩余的 `net/minecraft/*` 仅 `net/minecraft/server/MinecraftServer`（宿主真名，1.21.1 未混淆）。常量池仍残留旧 Fieldref/Methodref（`#94 // net/minecraft/core/RegistryBlockID.iterator`、`#257 BlockAccessAir.a`…，共 29 个 Spigot Utf8）——ASM `ClassWriter(reader,…)` copy-pool 的既有行为（[B] 对所有 mod 类同样如此，SA-6.5 已述），**无任何指令/属性引用**，不参与解析。
jar 级覆盖探针（`JarScan77`：Dynmap 全 jar 106 个引用 net/minecraft 的类逐一经 `engine.rewrite`）：会话台账 **32 个不同 Spigot 名**全部解析（上表前三组）；仍存活的非 mojmap 名只剩 `net/minecraft/world/level/chunk/ChunkStatus`（旧版 helper 的 1.20 包名）、`chunk/storage/SerializableChunkData`（1.21.1 宿主本无此类，真实 miss）、`world/level/material/Material`（引擎 LEGACY_PROVIDED 自有面）及 `net/minecraft/server/v1_13_R2…v1_16_R3/**`（旧版 helper 的 relocated 包，宿主永不加载）。
SA-6.5 冒烟（`/home/z/sa65_smoke/Smoke.java`）对新引擎重跑：生产结果项全 PASS（`[A+B] dfy.q:Ljs; x2`、无泄漏 desc、Block→dfy）；其 **[A] 阶段 desc 改写路径的 8 项断言按设计失效**（`[A] Block.q desc -> Ljs`、`[NSME-RESOLVE] desc-rewrite` 日志、desc-rewrite 台账、`[N1]/[N3]` 的"desc 保持泄漏"前提）——desc 现由 [B] 类名链直接译出，不再需要 [A] 咨询；其 selfTest FAIL 为本轮环境缺 `/tmp/sa65_stubs` 桩（"owner-bytes-absent on stub loaders"），与本改动无关。

## REQUESTS（均在本人物料之外）
1. **同名异指冲突（下一跳，Dynmap 真实残留）**：Spigot `net.minecraft.world.level.material.Fluid` = mojmap `FluidState`(epe)，mojmap `Fluid`(epd) = Spigot `FluidType`。Dynmap 同类 `IBlockData.u:()Lnet/minecraft/world/level/material/Fluid;`（= `BlockStateBase.getFluidState()`，真实返回 `Lepe;`）现经 mojmap 直达被译成 `dtc.u:()Lepd;`——返回类型与宿主方法描述符不一致（JVMS §5.4.3.3 按 name+desc 解析）→ 运行期 NSME 风险；`Fluid.c:()Z` 亦落在 epd 上。本轮按"mojmap 命中优先"原则未收冲突条目（否则会劫持 Forge/Fabric mod 的 mojmap `Fluid`）。建议：给 `TranslationSession` 加 **Spigot 命名空间模式**（Bukkit 插件 jar 置位；或类级预扫命中任一表内 Spigot-only 名即判为 Spigot 编译类），置位时表优先于 mojmap；届时在表内追加 `Fluid=FluidState`、`FluidType=Fluid` 等冲突条目（mappings.dev 已核实）。
2. **表覆盖面扩展**：`net/minecraft/world/level/block/state/BlockBase$BlockData` ↔ `BlockBehaviour$BlockStateBase`（mappings.dev 已核实，可加入）；`SerializableChunkData` 在 1.21.1 不存在属真实 miss；旧版 helper 的 `net/minecraft/server/v1_1x_Rx/**` relocated 包名需按版本单独建表（宿主 1.21.1 永不加载，优先级低）。
3. **`unmappedRefs` 语义噪音**：Spigot 类的 obf 成员名（`BlockPos.u`、`Biome.i`…）经 owner 归一后仍被 `recordUnmapped` 记为"未映射"（直通即正确）。若需净化，可在 `mapMethodName/mapFieldName` 感知 owner 曾被归一（Spigot 来源）时跳过记录——需改 `resolveMethodName` 签名，本轮按"仅类名链面"未动。
4. **SA-6.5 冒烟脚本**：`/home/z/sa65_smoke/Smoke.java` 的 [A] 阶段 desc-rewrite 断言应改为"[B] 类名链直接译出"版本（可参考 `Smoke77.java` 第 4 节）；其 selfTest 需 `/tmp/sa65_stubs` 桩域。
5. **常量池残留**：ASM copy-pool 保留旧 Spigot Utf8/Fieldref（29 个，无引用）。如需零残留可在 `LoaderAwareClassWriter` 对 `[B]` 路径改用非 copy-pool 构造（`new ClassWriter(flags)`，代价是池略大/略慢）；与本链正确性无关。
6. 端到端：真实 1.21.1 舱内加载 Dynmap，确认 `BukkitVersionHelperSpigot121.getBlockNames()/getLightLevel/getBiomeBaseList` 不再在 `RegistryBlockID.iterator`/`BlockAccessAir.a`/`BlockPosition.*`/`BiomeBase.*` 处 NCDFE；下一跳预期落在 REQUESTS #1 的 `Fluid` 冲突或 `MinecraftServer.getServer()`（客户端 jar 无此静态方法，专服有）。
