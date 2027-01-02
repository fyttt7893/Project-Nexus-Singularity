# Round 5 · SA-5.5 — Dynmap obf 字段 NSFE 最后一公里（hostDesc 消费）

## STATUS
DONE（BridgePlan.hostDesc 落地 + resolveMojmapOnObf 字段面 hostDesc 翻译三梯 + 翻译期消费入口 + JDK21 编译通过 + 真实 1.21.1 类路径冒烟 20/20 PASS + 四个 self-test PASS）。
改动文件（仅名下两份）：`src/nexus/translate/nsme/NsmeTopPatternResolver.java`、`src/nexus/translate/nsme/NsmeBridgeRegistry.java`。
未触碰 net/minecraft 字节码（无 ASM 写入）/ 未 git 操作 / 未启动游戏。冒烟工程在舱外：`/home/z/sa55_smoke/Smoke.java`（输出 `smoke_output.txt`）。

## 缺口回顾（SA-4.6 → 本轮）
SA-4.6 已在 SrgMember/FabricMember 补了「obf owner + obf 名 + 泄漏 desc」的容差定位与身份链（`findHostFieldDeep` / `findHostFieldObfDirect`），但 `NsmeTopPatternResolver.resolveMojmapOnObf` 的字段面：
- L1（mojmap 名→obf 名）命中时 `Outcome.hostDesc` 直接回传请求 desc（`s.desc`），对字段=把泄漏 desc 原样交给消费方；
- 反射深查只走 `!s.field`（方法），Dynmap 纯 obf 形态 `dfy.q:Lnet/minecraft/core/RegistryBlockID;` 在 L1 miss（q 非 mojmap 名）后直接 MISS；
- `BridgePlan` 无 desc 字段，消费方拿不到「宿主真实 desc」，NSFE 无法在翻译期消失。

## CHANGES

### NsmeBridgeRegistry.java
1. `BridgePlan` 新增 `public final String hostDesc`（宿主侧成员完整描述符，宿主命名空间，如 `Ljs;`）。**旧四参构造器保留**（委托五参，hostDesc=null = 旧语义：桥只解析了 owner/成员名）；新增五参构造器。
2. 新增 `hostDescDiffers(String requestedDesc)`：`hostDesc != null && requestedDesc != null && !hostDesc.equals(requestedDesc)`——即「需要改写 desc 才能让 JVM 解析成功」；无宿主 desc 恒 false（旧桥不受影响）。
3. dispatch 的 `none` 方案仍走四参（hostDesc=null）。既有调用方（SrgMember/FabricMember/Consumption 四族/NexusKernel）零改动、零行为变化。

### NsmeTopPatternResolver.java
4. `resolve()` 拆为 `resolveQuiet()`（解析梯主体，无日志）+ 日志包装；`resolveQuiet` 供翻译期咨询面复用（不再每符号刷 [NSME-RESOLVE] 行）。
5. **`resolveMojmapOnObf` 字段面 hostDesc 翻译（核心）**：
   - L1 映射前查（mojmap 名→obf 名）命中时，字段 `hostDesc = fieldHostDesc(c, hostOwner, obf, s.desc, mojmapOwner=owner, mojmapName=s.name)`；与请求 desc 不同时 path 加 `+desc-rewrite`。
   - **L2a 字段反射（新增，`hostLoader != null && s.field`）**：按 owner 候选（mojmap 形态先经 `hostObfOwner` 译到 obf）× desc 候选调 SA-4.6 门面 `NsmeBridgeFabricMember.findHostFieldDeep(loader, view, obfOwner, s.name, desc)`（mojmap 名链 B + 纯 obf 直查容差）；命中后经 `NsmeBridgeSrgMember.findHostFieldObfDirect(loader, hostMappings | view, ...)` 身份链取 `hostOwner/hostName/hostDesc`（链为空时以 Field 的 `Type.getDescriptor(f.getType())` 兜底）；path=`reflection-field:<chain.path>`（Dynmap 实证 `reflection-field:obf-owner+obf-name-direct(desc-leak)`）。
   - L2b 方法反射：既有语义不变。
   - **L2c 字段映射 obf 直查（新增，无加载器也可给出宿主 desc）**：`mappedFieldHostDesc(c, obfOwner, s.name)` = (a) `obfToClass` 反查 mojmap owner → (b) `reverseFieldName`（SA-4.6 反向索引）取 mojmap 名 → `fieldDesc` 取 mojmap 字段 desc → `forwardDesc`（classToObf 逐类型前向译）得宿主 obf desc；**仅当 `isForeignDescByMapping(hostDesc, s.desc)` 判定为命名空间泄漏才 RESOLVED**（path=`mapping-obf-direct(desc-leak)`）。
   - 真实类型冲突在各层均不改写：L2a 容差 pass 自带 `isForeignDescriptor` 拒绝；L1/L2c 经 `isForeignDescByMapping`（仅规则②：请求名为 MC 命名空间而宿主真实类型为非 MC 命名空间 obf → 泄漏；JDK 类型/维数不一致/同为 MC 命名空间 → 不采信）。
6. 新增工具：`forwardDesc(desc, c)`（mojmap→obf 逐 L-类型，IRemapper.mapDesc 兜底；Spigot 类名映射表不认则原样——与 `backTranslateDesc` 互为反向）、`viewOf(ProguardMappings)`+`HostMappingsView`（完整映射→桥视图，供 FabricMember 门面）、`mappedFieldHostDesc`、`isForeignDescByMapping`、`fieldHostDesc`（① 宿主反射 `findHostFieldDeep` 精确→容差 取真实类型；② 映射面且判泄漏；③ 兜底请求 desc 前向翻译——绝不臆造）。
7. **消费入口**：
   - `public static String hostFieldDescOverride(HostContext, owner, name, requestedDesc)`：翻译期咨询——requestedDesc 为泄漏时返回宿主真实 desc（≠ 请求），否则 null。廉价门（desc 含 `Lnet/minecraft/`|`Lcom/mojang/`）→ `resolveQuiet` → 有界缓存（4096）→ 命中改写写一行去重 `[NSME-RESOLVE] desc-rewrite FIELD owner.name:leaked -> hostDesc (namespace-leak; rewrite descriptor only, owner/name unchanged)`。三参重载走 `HostContext.live()`（生产：宿主映射+加载器取自已 boot 的 TranslationEngine；未 boot 恒 null）。
   - `public static BridgePlan planOf(MissingSymbol, HostContext)`：解析梯 Outcome → 携带 hostDesc 的 BridgePlan（bridgeId=`top-resolver`；未解析 null）。
   - api-face 桥 `resolve()` 的方案改为五参（携带 `out.hostDesc`；仅影响其原已受理的 BUKKIT/MODLIB/UNKNOWN 面，亚族受理范围**未扩**）。
8. 修正 `fieldDesc(Field)`：改用 `Type.getDescriptor(f.getType())`（旧实现恒拼 `L<name>;`，对 int/数组字段失真；影响 api-face 反射回退与 resolveSrg L3 的 Outcome.hostDesc 正确性）。
9. `selfTest(home)` 追加 SA-5.5 断言（无加载器、仅 `1.21.1_server_mappings.txt`）：`dfy.q`+Spigot desc → RESOLVED hostDesc=`Ljs;`（mapping-obf-direct）；`Block.BLOCK_STATE_REGISTRY`+Spigot desc → `q`/`Ljs;`（mojmap-member-forward+desc-rewrite）；`dfy.q`+mojmap desc `Lnet/minecraft/core/IdMapper;` → `Ljs;`；`dfy.q:Ljava/lang/String;` 与 `dfy.zz` 必 MISS；`planOf(...).hostDesc=Ljs;`、`hostDescDiffers` 真值表、四参构造器 hostDesc=null；`hostFieldDescOverride` 泄漏→`Ljs;`/正确 desc→null/冲突→null/未知名→null。

## COMPILE
```
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa5_5_classes \
  src/nexus/translate/nsme/NsmeTopPatternResolver.java src/nexus/translate/nsme/NsmeBridgeRegistry.java
→ exit 0（仅 deprecation/unchecked 提示；sourcepath 连带编译 146 class 全通过）
```
备注：首次编译恰逢 SA-5.6 并发写 `TranslationEngine.java`（09:02:53，`InterfaceKindFilter` 瞬时未定义）报 1 错；20s 后重跑即过——非本轮改动所致。

## SMOKE（真实类路径 real_client/1.21.1/classpath.txt，57 条目；宿主加载器 parent=platform，lib/* 不泄漏进宿主域）
`java -cp "out:/tmp/sa5_5_classes:/tmp/sa5_5_stubs:lib/*" Smoke`（`/home/z/sa55_smoke/Smoke.java`；`/tmp/sa5_5_stubs` = 内核桩 `src/org/bukkit/**` 的编译产物，仅供 selfTest 的 TOP1 桩域检查与本轮无关）——**20/20 PASS**：
```
mappings: ProguardMappings{classes=8269, members=99599} unmap(dfy)=net.minecraft.world.level.block.Block
truth: dfy.q : Ljs;  (IdMapper obf = js)
  [PASS] truth dfy.q:Ljs;
  [PASS] resolveDiagnostic(NSFE) RESOLVED dfy/q hostDesc=Ljs; -- path=reflection-field:obf-owner+obf-name-direct(desc-leak)
  [PASS] path is reflection-field (SA-4.6 chain, desc-leak)
  [PASS] BridgePlan.hostDesc = Ljs; -- plan=top-resolver dfy.q:Ljs; (reflection-field:obf-owner+obf-name-direct(desc-leak))
  [PASS] plan.hostDescDiffers(leaked)=true / hostDescDiffers(Ljs;)=false
  [PASS] legacy 4-arg ctor: hostDesc=null, resolved, hostDescDiffers=false
  [PASS] hostFieldDescOverride(dfy.q, leaked) -> Ljs;
  [PASS] rewritten desc == real host field descriptor -- rewritten=Ljs; hostField=js
  [PASS] already-correct desc -> no override (null)
  [PASS] second consult hits cache with same value
  [PASS] hostFieldDescOverride(dfy.q, mojmap desc IdMapper) -> Ljs;
  [PASS] genuine type conflict (Ljava/lang/String;) stays MISS
  [PASS] nonexistent field name stays MISS
  [PASS] no override for genuine conflict / unknown name
  [PASS] mojmap-name form -> q with hostDesc=Ljs; (mojmap-member-forward+desc-rewrite)
  [PASS] mappings-only: dfy.q -> hostDesc=Ljs; via mapping-obf-direct(desc-leak)
  [PASS] loader-only: dfy.q -> hostDesc=Ljs; via reflection-field
  [INFO] dispatch(no loader, no mappings) -> none (unchanged by SA-5.5; hostDesc path is planOf / hostFieldDescOverride)
  [PASS] dfy was never initialized by the resolver -- shouldBeInitialized=true
NsmeBridgeSrgMember self-test: PASS / NsmeBridgeFabricMember self-test: PASS / NsmeBridgeRegistry self-test: PASS (bridges=3)
  [PASS] NsmeTopPatternResolver.selfTest PASS (incl. SA-5.5 dfy.q assertions)
  [PASS] bridge self tests PASS
SMOKE RESULT: ALL PASS
```
结构化日志实证（翻译期咨询面）：`[NSME-RESOLVE] desc-rewrite FIELD dfy.q:Lnet/minecraft/core/RegistryBlockID; -> Ljs; (namespace-leak; rewrite descriptor only, owner/name unchanged)`；mojmap 形态 `Lnet/minecraft/core/IdMapper;` 同样归一到 `Ljs;`。
`nexus.translate.nsme.NsmeTopPatternResolver /home/z/my-project/nexus-main`（selfTest main）→ `[NSME-RESOLVE] self-test: PASS`。
不初始化证据：全程 `Class.forName(name, false, loader)` + `getDeclaredFields()`；`Unsafe.shouldBeInitialized(dfy)` 在全部解析/咨询调用后仍为 true。

## hostDesc 链路（一图）
```
Dynmap 字节  getstatic net/minecraft/world/level/block/Block.q:Lnet/minecraft/core/RegistryBlockID;
  │ 类链（既有）       owner → dfy        name q（直通=宿主 obf）
  ▼
NSFE 诊断 → parse → MissingSymbol{dfy, q, Lnet/minecraft/core/RegistryBlockID;, field}
  │ classify → MOJMAP_MEMBER_ON_OBF_OWNER → resolveMojmapOnObf
  ├─ L1 memberToObf(Block|dfy, q) ── miss（q 是 obf 名）
  ├─ L2a FabricMember.findHostFieldDeep(loader, view, dfy, q, leaked) → Field dfy.q   （精确 miss → 同名唯一+desc 泄漏容差）
  │      └ SrgMember.findHostFieldObfDirect → ObfDirectField{hostOwner=dfy, hostName=q, hostDesc=Ljs;,
  │                                                   mojmapOwner=Block, mojmapName=BLOCK_STATE_REGISTRY, mojmapDesc=Lnet/minecraft/core/IdMapper;}
  │      └ Outcome{resolved, dfy, q, hostDesc=Ljs;, path=reflection-field:obf-owner+obf-name-direct(desc-leak)}
  ├─ L2c（无加载器）(a) obfToClass(dfy)=Block (b) reverseFieldName(dfy,q)=BLOCK_STATE_REGISTRY → fieldDesc=IdMapper → forwardDesc → Ljs;
  ▼
Outcome.hostDesc=Ljs;  →  planOf → BridgePlan{top-resolver, dfy, q, hostDesc=Ljs;}（hostDescDiffers(leaked)=true）
                        →  hostFieldDescOverride(owner, name, leaked) = "Ljs;"（翻译期：只改 desc）
```

## REQUESTS（接线点，均在本人物料之外）
1. **TranslationEngine 翻译期 desc 改写（让运行期 NSFE 真正消失的最后一跳）**：ASM `Remapper.mapFieldName(owner,name,desc)` 无法改 desc，而 `mapDesc→map(internalName)` 对 `net/minecraft/core/RegistryBlockID` 查 `classToObf` miss 后原样直通（仅 recordUnmapped）——泄漏 desc 就此落到舱字节。建议在 rewriteCalls 链的 MethodVisitor 覆写 `visitFieldInsn(opcode, owner, name, desc)`（仅 GETSTATIC/PUTSTATIC/GETFIELD/PUTFIELD）：标准重映射后若 desc 仍含 `Lnet/minecraft/`/`Lcom/mojang/`（即未被 classToObf 译动的 MC 命名空间类型），调 `NsmeTopPatternResolver.hostFieldDescOverride(mappedOwner, mappedName, mappedDesc)`；非 null → 以 `(mappedOwner, mappedName, override)` 发出指令并记一行 `[TRANSLATE] FIELD owner.name:leaked -> hostDesc (desc-rewrite)`。前置条件：`HostContext.live()` 需 `TranslationEngine.get()` 已 boot（翻译期天然满足）且 `bridge().hostLoader()` 为宿主 app 加载器（`walkHierarchy` 已在用）。`visitField`（mod 自身字段类型泄漏）可同法选配。
2. **内核重试面**：`NexusKernel.nsmeFabricMemberRetry` 经 `NsmeBridgeFabricMember.resolveDiagnostic → dispatch(BridgeContext 无加载器)` 对 Dynmap 形态仍得 `none`（本轮未扩 api-face 亚族，刻意不改 dispatch 语义）。建议 `!plan.resolved()` 时追加 `NsmeTopPatternResolver.planOf(symbol, HostContext.live())`：resolved 且 `plan.hostDescDiffers(symbol.desc)` 时，反射核验 `Type.getDescriptor(getDeclaredField(hostMemberName).getType()).equals(plan.hostDesc)` 后前缀 `[NSME-BRIDGE top-resolver dfy.q desc-rewrite Ljs; retry-verified via reflection]`。注意重试只「识别」不改字节——真正修复依赖 REQUEST #1。
3. **可选：`ProguardMappingsHost.mojmapMemberOf(obfOwner, obfName)` default 方法**（返回 null 的默认实现，向后兼容）——仅当主代理希望 dispatch（仅桥视图、无加载器）也能对纯 obf 形态给出 hostDesc 时才需要（配合 L2c 的反向索引）；REQUEST #1/#2 走 `HostContext`（持完整 ProguardMappings）不需要它。
4. Dynmap 同类下一跳（SA-4.6 #3 不变）：`invokevirtual net/minecraft/core/RegistryBlockID.iterator()` 是 **owner 泄漏**（Spigot 类名作 owner），需 Spigot 类名→mojmap 表（`RegistryBlockID→IdMapper`、`IBlockData→BlockState`）或 Spigot 简单名反查策略，属类链面（TranslationEngine/映射装载），不在本桥范围。
5. 跨版本：obf 直查（q）只对当前已加载宿主映射的版本成立（`hostMappings` 即宿主版映射，天然一致）；mojmap 名形态优先走 L1（按映射重映射后再定位），勿依赖 `q` 的字面稳定性。
