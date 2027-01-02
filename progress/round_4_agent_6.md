# Round 4 · SA-4.6 — Dynmap obf 字段 NSFE 根修（dfy.q RegistryBlockID）

## STATUS
DONE（根因实证 + 两桥字段直查落地 + JDK21 编译通过 + 真实 1.21.1 类路径冒烟 25/25 PASS）。
改动文件（仅名下两份）：`src/nexus/translate/nsme/NsmeBridgeSrgMember.java`、`src/nexus/translate/nsme/NsmeBridgeFabricMember.java`。
未触碰 net/minecraft 字节码（无 ASM 写入）/ 未 git 操作 / 未启动游戏。冒烟工程在舱外：`/home/z/sa46_smoke/Smoke.java`（输出 `smoke_output.txt`）。

## ROOT-CAUSE（dfy 身份 + 字段映射 + 字节实证）

### 1. dfy 在 1.21.1 的真实身份（双端映射逐行核对）
| 项 | client mappings | server mappings |
|---|---|---|
| `net.minecraft.world.level.block.Block -> dfy:` | `1.21.1_client_mappings.txt:100259` | `1.21.1_server_mappings.txt:70012` |
| 字段 `net.minecraft.core.IdMapper BLOCK_STATE_REGISTRY -> q` | `:100264` | `:70017` |
| `net.minecraft.core.IdMapper -> js:`（字段类型的宿主 obf） | `:37568` | `:7408` |

真实宿主核对（`javap -p -cp real_client/1.21.1/client-1.21.1.jar dfy`）：`public class dfy extends dtb implements dcv { public static final js<dtc> q; ... }`（dtc = BlockState）。
→ **dfy = Block，q = BLOCK_STATE_REGISTRY，类型 IdMapper（mojmap）/ js（obf）/ `net.minecraft.core.RegistryBlockID`（Spigot 类名）。**

### 2. Dynmap 字节实证（`data/component_pool/Dynmap-3.7-beta-8-spigot.jar`）
`javap -c -p org/dynmap/bukkit/helper/v121/BukkitVersionHelperSpigot121.class`（两处）：
```
getstatic     net/minecraft/world/level/block/Block.q:Lnet/minecraft/core/RegistryBlockID;
invokevirtual net/minecraft/core/RegistryBlockID.iterator:()Ljava/util/Iterator;
invokevirtual net/minecraft/world/level/block/state/IBlockData.b:()Lnet/minecraft/world/level/block/Block;
```
Dynmap Spigot 版按 **Spigot 映射**编译：类名 = Spigot 类名（多数与 mojmap 同名，但 `IdMapper→RegistryBlockID`、`BlockState→IBlockData` 是 MCP 系 Spigot 名），**成员名 = obf 名**（q、b）。

### 3. NSFE 成因（翻译链逐段核对）
| 引用段 | 原字节 | 翻译后 | 结果 |
|---|---|---|---|
| owner | `net/minecraft/world/level/block/Block` | `dfy`（类链 classToObf，Block 的 Spigot 类名 = mojmap 类名） | ✅ 正确 |
| name | `q` | `q`（memberToObf 查 "Block/q" miss → 直通；与 1.21.1 宿主 obf 名**恰好一致**） | ✅ 同版本下正确（跨版不保证） |
| desc | `Lnet/minecraft/core/RegistryBlockID;` | 原样（RegistryBlockID 非 mojmap 名：classToObf / obfToClass / backTranslateDesc 均不认） | ❌ **泄漏** |

JVM 字段解析要求 owner+name+**desc 全等** → `Class dfy does not have member field 'net.minecraft.core.RegistryBlockID q'`。
即：**字段在真实宿主存在（dfy.q:Ljs;），隔离舱/桩域没有的是正确 desc；NSFE 是 desc 异构，不是字段缺失。**

### 4. 现有桥为何不受理
- `NsmeBridgeRegistry.parse` → `FIELD dfy.q Lnet/minecraft/core/RegistryBlockID;`，`classify` = MOJMAP_MEMBER_ON_OBF_OWNER（冒烟实证）。
- `NsmeBridgeFabricMember.resolve` 链 B：`hostMemberOf(Block, "q")` / `mapFieldName(Block,"q")` 以 mojmap 名查 → miss（q 是 obf 名）→ 桥 `none`（冒烟 `[INFO] dispatch(view, no loader) -> none`）。且 BridgeContext 无加载器，无法反射。
- `NsmeBridgeSrgMember.findHostFieldDeep`（旧）：`name.equals(q) && Type.getDescriptor(type).equals(desc)` 精确比较 → `Ljs;` ≠ 泄漏 desc → null（冒烟 `pre-fix (exact-only) ... = null` 复现）。
- `NsmeTopPatternResolver.resolveMojmapOnObf`（非本人文件）：字段面只走 L1 映射前查，反射深查仅 `!s.field`（方法）。

## CHANGES

### NsmeBridgeSrgMember.java
1. `findHostFieldDeep` 改两 pass：① 精确 pass（BFS 抽为 `findHostFieldBfs(..., tolerant=false)`，语义与旧版完全一致，所有既有调用方行为不变）；② 全 owner 精确 miss 后追加 **obf-owner + obf-name 直查容差 pass**（`tolerant=true`）：该类上同名声明字段**唯一**且请求 desc 判定为命名空间泄漏 → 采信宿主字段（setAccessible，不初始化）。
2. 新增 `isForeignDescriptor(loader, hostFieldType, desc)`（包内可见，可单测）：仅引用类型 + 数组维数一致；① 请求类型在宿主加载器**不可达** → 泄漏（Spigot 类名在 obf 宿主不存在）；② 可达但 ≠ 字段类型：仅当请求名为 MC 命名空间（net/minecraft|com/mojang）而字段真实类型为 obf（非 MC 命名空间）→ 桩域/mojmap/Spigot 泄漏；其余（两者同为宿主可达真实类型、原语、维数不一致）= 真实冲突 → false。
3. 新增 `ObfDirectField`（宿主 Field + hostOwner/hostName/**hostDesc** + mojmapOwner/mojmapName/mojmapDesc + path；`descLeaked(requested)`）与 `findHostFieldObfDirect` 两个重载：
   - `(ClassLoader, ProguardMappings, obfOwner, name, desc)`：(c) findHostFieldDeep 定位 → (a) `obfToClass` 反查声明类 mojmap owner → (b) `memberToObf` 反向索引（obf owner/obf 名 → mojmap 名，WeakHashMap 按实例懒建一次）→ `fieldDesc` 取 mojmap desc。
   - `(ClassLoader, ProguardMappingsHost, ...)`：(a) `mojmapOf`；(b) 视图接口无反查 → 置空（见 REQUESTS #2）；(c) 同上。
4. `selfTest` 加 desc 泄漏判定 6 例（不可达 Spigot 名=泄漏；JDK 真实类型=冲突；维数不一致=不采信；MC 名 vs obf 类型=泄漏）。

### NsmeBridgeFabricMember.java
5. 新增字段门面 `findHostFieldDeep(ClassLoader, ProguardMappingsHost, obfOwner, memberName, desc)`：① mojmap 名形态走链 B（`hostMemberOf` → `resolveMojmapMemberOnObfFallback`/IRemapper）取宿主 obf 名后定位；② SRG/intermediary 名直接跳过①；③ 纯 obf 形态（① miss）按原名走 SrgMember 容差直查。`resolve()`/BridgePlan 语义**未改**（无 desc 字段，不能把 q→q 伪装成 resolved）。

## COMPILE
```
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa4_6_classes \
  src/nexus/translate/nsme/NsmeBridgeSrgMember.java src/nexus/translate/nsme/NsmeBridgeFabricMember.java
→ exit 0（仅 deprecation 提示；sourcepath 连带编译 Registry/TopPatternResolver/HostMemberAdapter 等 53 class 全通过）
```

## SMOKE（真实类路径 real_client/1.21.1/classpath.txt，57 条目；宿主加载器 parent=platform，lib/* 不泄漏进宿主域）
`java -cp "out:/tmp/sa4_6_classes:lib/*" Smoke`（`/home/z/sa46_smoke/Smoke.java`）——25 项断言全 PASS：
```
mappings: ProguardMappings{classes=8269, members=99599} unmap(dfy)=net.minecraft.world.level.block.Block
direct: dfy.q : Ljs;  (IdMapper obf = js)
  [PASS] dfy.q exists on real host -- desc=Ljs;
  [PASS] pre-fix (exact-only) misses leaked desc (reproduces NSFE) -- findHostFieldBfs(tolerant=false)=null
  [PASS] post-fix findHostFieldDeep resolves dfy.q with leaked desc -- field=public static final js dfy.q
  [PASS] single-owner facade findHostField also resolves
  [PASS] exact desc Ljs; resolves (unchanged)
  [PASS] genuine type conflict (Ljava/lang/String;) stays MISS
  [PASS] array dims mismatch stays MISS
  [PASS] primitive desc stays MISS
  [PASS] mojmap field name on obf host stays MISS (name truly absent)
  [PASS] nonexistent name stays MISS
  [PASS] mojmap descriptor Lnet/minecraft/core/IdMapper; (unresolvable on obf host) resolves -- rule (1) unresolvable = leak
chain(ProguardMappings): obf-owner+obf-name-direct(desc-leak) dfy.q:Ljs; <- net/minecraft/world/level/block/Block.BLOCK_STATE_REGISTRY:Lnet/minecraft/core/IdMapper;
  [PASS] (a) unmap(dfy) -> mojmap owner -- mojmapOwner=net/minecraft/world/level/block/Block
  [PASS] (b) q -> BLOCK_STATE_REGISTRY via host mapping reverse index -- mojmapName=BLOCK_STATE_REGISTRY
  [PASS] (b') mojmap field desc = Lnet/minecraft/core/IdMapper;
  [PASS] (c) host direct: dfy.q:Ljs; and descLeaked=true -- host=dfy.q:Ljs;
  [PASS] view variant: (a) ok, (b) n/a by interface, (c) ok
  [PASS] fabric facade: mojmap name BLOCK_STATE_REGISTRY + leaked desc -> dfy.q (chain B)
  [PASS] fabric facade: pure obf form dfy.q + leaked desc -> dfy.q (direct)
  [PASS] fabric facade: no mapping view, pure obf form -> dfy.q
  [PASS] fabric facade: mojmap name + exact obf desc -> dfy.q (precise)
  [PASS] fabric facade: genuine type conflict stays MISS
  [INFO] fabric facade without mapping view, mojmap name (IRemapper inactive) -> null
parse: FIELD dfy.q Lnet/minecraft/core/RegistryBlockID; field=true
  [PASS] NSFE parses to dfy/q/Lnet/minecraft/core/RegistryBlockID;
  [PASS] classify = MOJMAP_MEMBER_ON_OBF_OWNER
  [INFO] dispatch(view, no loader) -> none / no bridge resolved MOJMAP_MEMBER_ON_OBF_OWNER ...
  dfy shouldBeInitialized (true = <clinit> NOT run) = true
  [PASS] dfy was never initialized by the bridge -- shouldBeInitialized=true
NsmeBridgeSrgMember self-test: PASS / NsmeBridgeFabricMember self-test: PASS / NsmeBridgeRegistry self-test: PASS (bridges=3)
SMOKE RESULT: ALL PASS
```
不初始化证据：全程 `Class.forName(name, false, loader)` + `getDeclaredFields()`；`sun.misc.Unsafe.shouldBeInitialized(dfy)` 在全部桥调用后仍为 true（Block.<clinit> 若被触发会因无 bootstrap 直接抛错）。

## REQUESTS（接线点，均在本人物料之外）
1. **desc 归一化消费**：`NsmeTopPatternResolver.resolveMojmapOnObf` 对 `s.field` 增加反射支（现仅 `!s.field`）：`hostLoader != null` 时调 `NsmeBridgeFabricMember.findHostFieldDeep(c.hostLoader, c.hostMappings→视图, s.owner, s.name, s.desc)`，并用 `NsmeBridgeSrgMember.findHostFieldObfDirect(...).hostDesc` 作为 Outcome 的 hostDesc——NamespaceRemapper 需据此把 `dfy.q:Lnet/minecraft/core/RegistryBlockID;` 改写为 `dfy.q:Ljs;`（只改 desc，owner/name 不动）。**这是让运行期 NSFE 真正消失的最后一公里**；本桥只负责定位与给出正确 desc。
2. `NsmeBridgeRegistry.BridgePlan` 无 desc 字段，`ProguardMappingsHost` 无 obf→mojmap 成员反查；若主代理希望 BridgeContext(dispatch) 层直接产出"obf 直达 + hostDesc"方案，需在 Registry 加 `hostDesc` 与 `mojmapMemberOf(obfOwner, obfName)`（本人未改 Registry）。
3. 同一 Dynmap 类的下一跳：`invokevirtual net/minecraft/core/RegistryBlockID.iterator()` 是 **owner 泄漏**（Spigot 类名作 owner，非字段名）——需 Spigot 类名→mojmap 表（`RegistryBlockID→IdMapper`、`IBlockData→BlockState`）或"Spigot 名按 mojmap 简单名反查"策略，属类链面（TranslationEngine/ProguardMappings 装载），不在本桥范围。
4. 跨版本注意：name 直通 q 与 1.21.1 obf 恰好一致；跨到 1.21.6 等宿主时 q 不再是 BLOCK_STATE_REGISTRY（dfy 在 1.21.6 已是 Tool）——此类形态应由 (a)(b) 身份链按 mojmap 名重映射后再定位，建议接线时优先走链 B（mojmap 名）而非纯 obf 直查。
