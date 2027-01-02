# Round 6 Agent 9 (SA-6.9) — FullCanteenItemPredicate 跨命名空间桥

- Task ID: R6-9（dispatch_plan 行 R6-10，难任务）
- Agent: SA-6.9
- Started: 2027-01-01 14:10 UTC / 收工 14:35 UTC
- STATUS: DONE

## 交付（名下文件）
- `src/net/minecraft/advancements/critereon/ItemPredicate.java`（ItemPredicate 桩实际路径；任务提示的
  `advancements/ItemPredicate` 不存在，grep 实际为 critereon/1.17+ 与 criterion/1.16 两形态，mod 只用前者）：
  - 保持 **class**（interface 化被证据否定，见下），新增
    `public static void register(net.minecraft.resources.ResourceLocation, java.util.function.Function)`
    （mod 真实调用面精确形态，原桩缺员 = bay 面 NSME 源）+
    `register(Object, Function)` Object 容忍重载（R2-5 newEventChannel 同型思路——跨命名空间
    desc 翻译错配容忍）。均 BehaviorProbe.record，纯增量、零既有成员改动。
- 未新建 net/minecraftforge 辅助桩（register 为 Forge 补丁成员但落在 net.minecraft 类上，javap
  实证调用点 owner=net.minecraft.advancements.critereon.ItemPredicate）。

## 形态证据
- **mod 侧**（javap Mekanism-1.20.1-10.4.16.80.jar）：
  - `FullCanteenItemPredicate extends CustomItemPredicate`（私有 ctor 单例，INSTANCE/ID static）；
  - `CustomItemPredicate extends net.minecraft.advancements.critereon.ItemPredicate`（**supers 位 → class
    形态必需**；interface 化即 ICCE "has interface as super class"）；
  - 调用面：`invokestatic ItemPredicate.register:(Lnet/minecraft/resources/ResourceLocation;Ljava/util/function/Function;)V`
    ×2（commonSetup：FullCanteen + MaxedModuleContainer，常量池 #1281）；
    `lambda$commonSetup$4(JsonObject)ItemPredicate` = `getstatic INSTANCE; areturn`（b205 10b0）。
  - 语料扫描：全 jar 仅 2 类引用 ItemPredicate（Mekanism.class / CustomItemPredicate.class）。
  - 1.20.1 Proguard 映射 ItemPredicate 成员无 register → Forge 补丁成员（跨命名空间面）。
- **宿主侧**（javap 真实 server jar）：1.16.5 `bq`=普通 class（可继承——该宿主无 VE、只 NSME，与家族
  分布自洽）；**1.20.4 `ca` / 24w06a `cc` / 1.21.1 `cs` 均 `public final class ... extends
  java.lang.Record`**（映射：critereon.ItemPredicate→ca@2156/cc@2213/cs@2611）→ final record 不可被
  mod 父链继承。VE 链路：FinalSuperclassBreaker 把 CustomItemPredicate 超类降级 Object →
  lambda `()Lca;/()Lcc;` areturn 断言失败（dual_1.20.4/24w06a server artifacts/13 原文）。
- **结论（按引用证据定形）**：桩 = mod 父链的 Object 容忍形态（非 final class + 全调用面），
  承载 mod 1.20.1 mojmap 编译期形态；宿主 final record 面由 CastShim（已接线
  NexusClassLoader L346）降级装载。

## 验证（全 /tmp，无真实游戏、无 build.sh）
1. 桩文件编译 EXIT=0（-sourcepath src 闭包）。
2. javac 片段（任务字面 `class X extends FullCanteenItemPredicate` 不可编译——mod 单例**私有 ctor**，
   javac "has private access"；等价形态全过）：INSTANCE→ItemPredicate 赋值、`Y extends
   CustomItemPredicate`→ItemPredicate 赋值、lambda `(JsonObject)->ItemPredicate` 逐字形态、
   register 双重载调用面。SNIPPET_EXIT=0。
3. **桩世界 JVM 实测**（真实 mod 字节码 + 新桩，URLClassLoader，无引擎）：
   `ItemPredicate.isAssignableFrom(FullCanteenItemPredicate) = true`（赋值统一断言成立）；
   register(RL,Function)/register(Object,Function) 运行期解析+调用 OK（BehaviorProbe 双记录）。STUB-WORLD PASS。
4. 回归：src/net/minecraft 全部 11 个引用 ItemPredicate 的桩文件编译 EXIT=0。

## REQUESTS
1. **#R6-9-1（主代理，引擎消费决策）**：宿主 final record 化（ca/cc/cs）下，NamespaceRemapper 是否对
   「mod supers 位引用的宿主 final 化 MC 类」重定向 bay 桩（本桩现已全调用面齐，重定向后 1.20.4/24w06a
   两槽 VE+NSME 双层统一）；或维持现状 CastShim checkcast 降级装载（装载过、执行路径真实 CCE）。
   重定向风险：ItemPredicate$Builder 等伴生引用需同步，否则 desc 半译态。
2. **#R6-9-2（转 SA-6.8/R6-8）**：桩世界复现 `Mekanism.addReloadListenersLowest @5 invokevirtual:
   mekanism ReloadListener not assignable net.minecraft.server.packs.resources.PreparableReloadListener`
   （经 FullCanteenItemPredicate.<clinit>→Mekanism.rl→Mekanism 类校验触发）——client 家族 VE 在桩面同样成立，
   stub PreparableReloadListener 形态勘验的现成复现器：/tmp/r69/stubworld/StubWorld.java。
3. **#R6-9-3（主代理 R6-1）**：dist 重建后 nexus-api.jar 才含 register 成员（现 jar 为旧桩，已验证缺该
   成员）；随后 dual @1.20.4/24w06a 复跑——server 两槽预期 = CastShim 装载面（F1-CAST-SHIM 日志为证）+
   本桩 bay 面。
4. **#R6-9-4**：字面验证片段被 mod 私有 ctor 阻断（证据见上），已用等价赋值链+lambda 形态替代——如需
   字面 `X extends FullCanteenItemPredicate` 形态，须 mod 侧字节改写（FinalSuperclassBreaker 同域，
   引擎侧事项，非桩面）。
