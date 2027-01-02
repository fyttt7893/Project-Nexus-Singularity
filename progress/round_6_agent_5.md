# Round 6 · SA-6.5 — Dynmap dfy.q NSFE 翻译期最后一公里（hostFieldDesc 翻译期接线）

## STATUS
DONE（TranslationEngine.rewriteCalls 的 MethodVisitor 新增 `visitFieldInsn` 字段 desc 改写面：标准重映射预算后 desc 仍泄漏 MC 命名空间 → 咨询 SA-5.5 `hostFieldDescOverride` → 仅换 desc 发指令；JDK21 编译通过；真实 Dynmap `BukkitVersionHelperSpigot121` 字节 × 真实 1.21.1 类路径冒烟 **18/18 PASS**，输出指令 `getstatic dfy.q:Ljs;`）。
改动文件（仅名下一份）：`src/nexus/translate/TranslationEngine.java`（rewriteCalls 匿名 MethodVisitor：+1 懒建字段 `fieldDescRemapper`、+1 `visitFieldInsn` 覆写，共 ~50 行；其余零改动）。
未触碰 net/minecraft 字节码（钩子自带 `net/minecraft/`|`com/mojang/` 类名守卫，冒烟 [N3] 实证）/ 未 git 操作 / 未启动游戏。冒烟工程在舱外：`/home/z/sa65_smoke/`（`Smoke.java`、`smoke_output.txt`、`javap_rewritten.txt`、`nexus-loader.log`、`out/BukkitVersionHelperSpigot121.rewritten.class`）。

## 接线设计（为什么在 [A] 预算 [B]）
管线是 `rewrite = rewriteCalls([A]) → remapNamespace([B])`；我只能改 [A] 的 MethodVisitor，而 [B] 的 ClassRemapper 对字段指令只会 `mapFieldName(owner,name,desc)`——desc 走 `mapDesc→map(internalName)`，Spigot 类名 `net/minecraft/core/RegistryBlockID` 查 `classToObf` miss 后原样直通（仅 recordUnmapped），泄漏就此落到舱字节。
因此 [A] 的 `visitFieldInsn` 按 **[B] 同款 NamespaceRemapper** 先预算「标准重映射后形态」：
1. 廉价门：`desc` 不含 `Lnet/minecraft/`|`Lcom/mojang/` → 直通（零开销，不建重映射器）；类名 `net/minecraft/*`|`com/mojang/*` → 直通（红线）。
2. `mappedDesc = remapper.mapDesc(desc)`；仍含 MC 命名空间（= 标准重映射译不动的泄漏）才继续，否则交给 [B]。
3. `mappedOwner = remapper.map(owner)`、`mappedName = remapper.mapFieldName(owner,name,desc)` → 咨询 `NsmeTopPatternResolver.hostFieldDescOverride(HostContext.live(), mappedOwner, mappedName, mappedDesc)`。
4. 非 null → **仅换 desc** 发出 `(owner, name, hostDesc)`：owner/name 保持 mod 原形，仍由 [B] 做标准重映射（冒烟实证最终 `dfy.q:Ljs;`）；宿主 obf 形 desc（`Ljs;`）经 [B] `map()` 非 `net/minecraft/` 前缀直通幂等，且不会像直接发 obf owner 那样触发 [B] `mapFieldName` 的 `[TRANSLATE] ... MISS` 伪日志。`touched[0]=true` 走 toByteArray 出口；写 session 台账 + 一行 `[TRANSLATE] FIELD <class> :: owner.name:leaked -> hostDesc (desc-rewrite via hostFieldDescOverride; ...)`。
5. null（真实类型冲突 / 未知字段 / 无宿主映射 / 未 boot）→ 原样直通，保留真实 NSFE 诊断；全程 try/catch 吞异常。

## CHANGES
### src/nexus/translate/TranslationEngine.java（仅 rewriteCalls → visitMethod 返回的匿名 MethodVisitor）
1. 新增懒建字段 `NamespaceRemapper fieldDescRemapper`（每个方法首个泄漏 desc 才建；[B] 同款类型，保证预算与标准重映射语义一致）。
2. 新增 `visitFieldInsn(int opcode, String owner, String name, String desc)` 覆写（GETSTATIC/PUTSTATIC/GETFIELD/PUTFIELD 即 visitFieldInsn 全集）：按上节 1–5 执行；`HostContext.live()` 取已 boot 引擎的宿主映射 + `bridge().hostLoader()`（翻译期天然满足，冒烟 [PASS] "HostContext.live() sees booted engine"）。
3. 不改 `[B]`、不改 `rewrite()` 签名/顺序、不改 rewriteCalls 汇总行与返回语义（非 touched 仍返回原数组）。

## COMPILE
```
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa6_5_classes src/nexus/translate/TranslationEngine.java
→ exit 0（仅 deprecation/unchecked 提示；sourcepath 连带编译 146 class）
```

## SMOKE（真实类路径 real_client/1.21.1/classpath.txt 57 条目；宿主加载器 parent=platform，lib/* 不泄漏进宿主域）
`java -cp "/home/z/sa65_smoke/out:/tmp/sa6_5_classes:/tmp/sa65_stubs:lib/*" Smoke`（`/tmp/sa65_stubs` = 内核桩 `src/org/bukkit/**` 编译产物，仅供末尾 SA-5.5 selfTest 的 TOP1 桩域检查）。
引擎：`TranslationEngine.boot(data/mappings/1.21.1_client_mappings.txt, "1.21.1", hostLoader)`；会话 `engine.newLegacySession(null)`；被测字节 = `data/component_pool/Dynmap-3.7-beta-8-spigot.jar!org/dynmap/bukkit/helper/v121/BukkitVersionHelperSpigot121.class`（真实 jar，非合成）。
```
== SA-6.5 smoke: host classpath entries=57 (real_client/1.21.1); engine classes=file:/tmp/sa6_5_classes/
  [PASS] TranslationEngine.boot(1.21.1 client mappings, host loader)
  [PASS] HostContext.live() sees booted engine (mappings + host loader)
  [PASS] truth dfy.q : Ljs;                                   ← 宿主真实字段类型（反射，不初始化）
  [PASS] input Dynmap bytes carry getstatic Block.q:Lnet/minecraft/core/RegistryBlockID; (x2: getBlockNames + initializeBlockStates) -- count=2 totalFieldInsns=45
  [PASS] [A] rewriteCalls: Block.q desc -> Ljs; (x2), owner/name left in mod form -- Block.q:Ljs; x2, leaked x0
  [PASS] [A] rewriteCalls returned re-serialised bytes (touched path, not original array) -- in=19607B out=19669B
  [PASS] [A+B] engine.rewrite: getstatic dfy.q:Ljs; (x2) -- dfy.q:Ljs; x2
  [PASS] [A+B] no field insn keeps desc Lnet/minecraft/core/RegistryBlockID; (Dynmap NSFE symbol gone) -- remaining=0
  [INFO] other field insns whose desc still carries an MC-namespace type (7, outside SA-6.5 scope -> listed for REQUESTS): …reg:Lnet/minecraft/core/IRegistry;(×4, mod 自有字段) | net/minecraft/world/level/BlockAccessAir.a:… | net/minecraft/core/BlockPosition.c:… | net/minecraft/world/level/biome/BiomeBase.i:…
  [PASS] [B] standard owner remap still applied (Block -> dfy; no Block owner left in field insns) -- Block-owner field insns=0
  [PASS] log: [NSME-RESOLVE] desc-rewrite FIELD dfy.q:<leaked> -> Ljs;
  [PASS] log: [TRANSLATE] FIELD <dynmap class> :: Block.q:<leaked> -> Ljs; (desc-rewrite via hostFieldDescOverride
  [PASS] session ledger records every desc rewrite (2 symbols x 2 runs = 4) -- entries=4
  [PASS] [N1] unknown host field dfy.zz:<leaked> -> consultation null, desc untouched
  [PASS] [N2] mojmap name + mojmap desc -> standard remap alone (dfy.q:Ljs;), no desc-rewrite needed
  [PASS] [N3] red line: net/minecraft/* class bytes never touched by the hook (desc stays leaked)
  [PASS] [N4] non-MC desc is a zero-cost passthrough (no remapper/consultation)
  [PASS] dfy was never initialized by the translation-time consultation -- shouldBeInitialized=true
  [PASS] NsmeTopPatternResolver.selfTest PASS (SA-5.5 regression) -- [NSME-RESOLVE] self-test: PASS
SMOKE RESULT: ALL PASS
```
结构化日志实证（翻译期）：
```
[NSME-RESOLVE] desc-rewrite FIELD dfy.q:Lnet/minecraft/core/RegistryBlockID; -> Ljs; (namespace-leak; rewrite descriptor only, owner/name unchanged)
[TRANSLATE] FIELD org/dynmap/bukkit/helper/v121/BukkitVersionHelperSpigot121 :: net/minecraft/world/level/block/Block.q:Lnet/minecraft/core/RegistryBlockID; -> Ljs; (desc-rewrite via hostFieldDescOverride; owner/name unchanged, [B] remaps them to dfy.q)
CallSiteRewriter: org/dynmap/bukkit/helper/v121/BukkitVersionHelperSpigot121 legacy calls intercepted -> 19607B -> 19669B
NamespaceRemapper: org/dynmap/bukkit/helper/v121/BukkitVersionHelperSpigot121 remapped to host namespace
```
副产物（同一钩子、零额外改动）：同类 `getstatic net/minecraft/core/registries/BuiltInRegistries.e:Lnet/minecraft/core/RegistryBlocks;`（Spigot 类名 RegistryBlocks 泄漏）同样被改写 → `[NSME-RESOLVE] desc-rewrite FIELD lt.e:…RegistryBlocks; -> Ljh;`，最终 `getstatic lt.e:Ljh;`。
javap 独立复核（`javap -v -p out/BukkitVersionHelperSpigot121.rewritten.class`，不依赖冒烟自身的 ASM 扫描）：
```
getBlockNames():          0: getstatic     #820   // Field dfy.q:Ljs;
                         7: invokevirtual #94    // Method net/minecraft/core/RegistryBlockID.iterator:()Ljava/util/Iterator;   ← owner 泄漏，见 REQUESTS #2
initializeBlockStates(): 18: getstatic     #820   // Field dfy.q:Ljs;
                         59: getstatic     #826   // Field lt.e:Ljh;
```
无任何指令再引用旧 Fieldref `Block.q:RegistryBlockID`（常量池仍残留该 Utf8/Fieldref 条目——ASM `ClassWriter(reader,flags)` copyPool 的既有行为，[B] 对所有 mod 类同样如此；不被指令引用故永不参与解析，不触发 NSFE）。

## REQUESTS（均在本人物料之外）
1. **`rewriteCalls` 汇总行措辞**：仅发生 desc 改写时仍打印 `CallSiteRewriter: <class> legacy calls intercepted`（既有通用后缀，RL 桥亦如此）。如需精确可加 `fieldDescRewritten` 计数并追加 ` field-desc-rewritten: N`——需触碰 MethodVisitor 之外的 rewriteCalls 汇总行，本轮按"仅字段指令面"约束未动。
2. **Dynmap 同类下一跳（owner 泄漏，SA-4.6 #3 / SA-5.5 #4 不变）**：`invokevirtual net/minecraft/core/RegistryBlockID.iterator()` 仍以 Spigot 类名为 owner；本轮冒烟 [INFO] 列出其余 7 条泄漏字段指令亦全为 owner 泄漏（`BlockAccessAir.a`、`BlockPosition.c`、`BiomeBase.i`）或 mod 自有字段类型泄漏（`BukkitVersionHelperSpigot121.reg:Lnet/minecraft/core/IRegistry;` ×4——owner 是 mod 类自身，咨询面按设计 MISS）。需 Spigot 类名→mojmap 表（RegistryBlockID→IdMapper、IBlockData→BlockState、IRegistry→Registry、BiomeBase→Biome…）挂进类链面（`NamespaceRemapper.map` / 映射装载）；mod 自有字段 desc 可同法在 `visitField` 选配。
3. **诊断面小噪音（可忽略）**：预算阶段调用 `mapDesc/map` 会让 `session.unmappedRefs()` 对同一泄漏类型多记一条（[B] 再记一次；上限 256，src 内无消费者）。若要零重复，可给 TranslationSession 加"预算模式"开关或改为按 `hostMappings.obfInternal` 逐类型判定（代价是复制 `map()` 的 legacy-provided 语义）。
4. `[TRANSLATE] FIELD … desc-rewrite` 按指令出现次数逐条打印（同类 2 处 = 2 行；咨询面自身的 `[NSME-RESOLVE] desc-rewrite` 已按符号去重）。若大 jar 刷屏可在 rewriteCalls 作用域加按类+符号去重集。
5. 端到端验证：在真实 1.21.1 舱内加载 Dynmap（`NexusClassLoader` → `engine.rewrite`）确认 `BukkitVersionHelperSpigot121.getBlockNames()` 不再抛 `NoSuchFieldError: Class dfy does not have member field 'net.minecraft.core.RegistryBlockID q'`；注意该方法随后会在 `RegistryBlockID.iterator()` 的 owner 泄漏处抛 NCDFE（REQUESTS #2），属下一跳。
