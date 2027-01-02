# Round 3 Agent 8 (SA-3.8) — NCDFE 家族静态分析（component_pool 真实依赖缺口）

Task ID: R3-8
STATUS: DONE

## 产出物
- 扫描器：`/tmp/r38_scan.py`（常量池精确解析：CONSTANT_Class + 描述符/签名提取 + JarJar 嵌套递归）
  + 成员级扫描 `/tmp/r38_members.py`；结果 `/tmp/r38_out/scan.json`。
- 新桩 8 文件（9 类，全部新建，既有文件零改动）+ 编译验证 + 链接探针通过。

## 一、分类聚合（66 jar，外部引用 752,636 处）
| 类别 | 引用数 | 说明 |
|---|---|---|
| JDK | 461,445 | java/javax/jdk/sun，排除 |
| MC | 207,600 | net/minecraft.* → 交翻译管线（top: ItemStack 8168、BlockPos 6958、Level 6434） |
| 生态 API | 33,989 | 桩面覆盖检查（含 fabricmc/api 内核 lib 已提供 387 处） |
| 第三方库 | 11,890 | 挂载链检查（另 JarJar 内嵌已满足 15,086：create 系 6759/6083/1924） |
| lib 已提供 | 31,937 | dist/lib（KERNEL_LIBS）+ 宿主回退 |
| MC bundled data | 4,783 | com/mojang/*（宿主/翻译回退） |
| 未知(mod域) | 15,529 | 跨 mod API / 第三方缺数据源 |

## 二、生态 API 缺口 TOP15（修复前；全部在桩面命名空间内）
| # | jars | refs | 缺失类 FQN | 引用 mod（样本） | 本轮处置 |
|---|---|---|---|---|---|
| 1 | 12 | 233 | net/minecraftforge/network/NetworkEvent | Botania,FD,IE,Jade,Mekanism,AE2,balm,collective,create×2,ironchest,jei | ✅ 补桩 |
| 2 | 11 | 208 | net/neoforged/neoforge/capabilities/Capabilities | FD,IE,Jade,Mekanism,AE2,balm,create,ironchest,jei,sophisticated×2 | ✅ 补桩 |
| 3 | 11 | 91 | net/minecraftforge/common/Tags | Botania,FD,IE,Jade,Mekanism,Quark,AE2,collective,create×2,ironchest | ✅ 补桩(+Tags$Biomes) |
| 4 | 10 | 85 | net/neoforged/neoforge/common/Tags | FD,IE,Jade,Mekanism,AE2,create,ironchest,jei,sophisticated×2 | ✅ 补桩(+Tags$Biomes) |
| 5 | 10 | 14 | net/neoforged/neoforge/client/event/ClientTickEvent | FD,IE,Jade,Mekanism,AE2,balm,create,jei,sophisticated×2 | 下轮（$Pre/$Post 已存在，缺宿主） |
| 6 | 9 | 16 | net/minecraftforge/client/event/EntityRenderersEvent | Botania,FD,IE,Mekanism,AE2,balm,create×2,ironchest | 下轮 |
| 7 | 8 | 20 | net/minecraftforge/client/event/InputEvent | Botania,IE,Jade,Mekanism,AE2,balm,create×2 | 下轮 |
| 8 | 8 | 17 | net/neoforged/neoforge/client/event/EntityRenderersEvent | FD,IE,Mekanism,AE2,balm,create,ironchest,sophisticated | 下轮 |
| 9 | 8 | 10 | …EntityRenderersEvent$RegisterLayerDefinitions（两生态同缺口） | 同上 | 下轮 |
| 10 | 8 | 9 | net/neoforged/neoforge/client/event/ClientPlayerNetworkEvent | Jade,Mekanism,AE2,balm,create,jei,sophisticated×2 | 下轮 |
| 11 | 8 | 8 | net/minecraftforge/network/simple/IndexedMessageCodec | Botania,FD,IE,Jade,Mekanism,balm,collective,ironchest | 下轮 |
| 12 | 7 | 28 | net/neoforged/neoforge/event/level/LevelEvent(+$Unload/$Load) | IE,Mekanism,AE2,balm,create,sophisticated×2 | 下轮 |
| 14 | 7 | 18 | net/minecraftforge/event/level/BlockEvent | Botania,Mekanism,Quark,AE2,balm,collective,create | 下轮 |
| 15 | 7 | 15 | net/minecraftforge/client/event/ScreenEvent | Botania,Jade,Mekanism,balm,create×2,jei | 下轮 |
| 备注 | 5 | 300 | net/neoforged/api/distmarker/OnlyIn（refs 最高注解面） | IE,AE2,create,ironchest,sophisticatedcore | ✅ 补桩 |
| 备注 | 6+3 | 129+38 | net/neoforged/fml/common/EventBusSubscriber(+$Bus) | FD,IE,Mekanism,AE2,create,ironchest | ✅ 补桩 |

补桩后缺口收敛：371→363 类（我名下），高频头部（12j/11j/11j/10j/5j/6j 档）全部关闭。
根因形态：StubGenerator 只生成「被引用的嵌套类」文件，宿主类被跳过 → mod 常量池
InnerClasses 外层项解析即 NCDFE（宿主缺失殃及全部嵌套桩）。

## 三、第三方库挂载链
已满足（无需动作）：dist/lib KERNEL_LIBS（slf4j/log4j/guava/gson/joml/netty/fastutil/
nightconfig/adventure/brigadier/commons-lang3 等 31,937 处）+ JarJar 内嵌 15,086 处 +
lib fabric-loader.jar 提供 net/fabricmc/api（EnvType/Environment，387 处——内核 parent-first）。

池候选映射（可挂载）：
- mezz/jei/api/**（14-18j，最高频 mod 域缺口）→ component_pool `jei-1.20.1-forge-15.75.0.244.jar` / `jei-1.21.1-neoforge-19.76.1.484.jar`（依赖挂载需同生态匹配，v6 F5 已支持）
- me/shedaniel/math/**（4j）→ components `cloth-config-15.0.166-neoforge.jar`
- dev/architectury/{fluid,event,hooks} → components `architectury-13.0.12-neoforge.jar`
- org/apache/commons → components `slimefun-united-4.10-alpha.jar`（脏源）/ 仓库根 `libraries/commons-io`（未入挂载链）

需要数据源（无现成 jar）：
- org/lwjgl/glfw/GLFW(12j,64x)、opengl/GL11、system/MemoryUtil（运行时真实类，非注解）
- me/shedaniel/rei/**（5j，REI API 无池 jar）
- dan200/computercraft/api（7j）、org/openzen/zencode（5j）、com/blamejared（5j）、dev/emi（8j）、org/enginehub/piston（4j）、net/createmod+dev/engine_room（create 自有域，无独立 jar）
- org/jetbrains/annotations（49j,~11k refs）/org/intellij/com/google/errorprone/com/google/auto
  → CLASS 保留期注解，JVM 加载引用类时不解析 → **非 NCDFE 风险**，仅反射读注解时才触发，可不处理。

## 四、本轮补桩（8 新文件，编译+链接探针通过）
1. src/net/minecraftforge/network/NetworkEvent.java（extends Event + 行为探针）
2. src/net/minecraftforge/common/Tags.java（常量宿主 + <clinit> 探针）
3. src/net/minecraftforge/common/Tags$Biomes.java（14 字段，成员级扫描实证）
4. src/net/neoforged/neoforge/common/Tags.java（+getTagTranslationKey(TagKey) 真实调用）
5. src/net/neoforged/neoforge/common/Tags$Biomes.java（10 字段）
6. src/net/neoforged/neoforge/capabilities/Capabilities.java
7. src/net/neoforged/api/distmarker/OnlyIn.java（镜像 Forge 版）
8. src/net/neoforged/fml/common/EventBusSubscriber.java（注解 + Bus{FORGE,GAME,MOD} 跨代超集）
编译：`javac -cp build/classes:build/api-classes` OK（9 class）；链接探针（实例化/注解/
静态字段/Bus 枚举/Dist.isClient）运行通过。下沉面：含 net/minecraft 引用的 #3/#4/#5 随
split-kernel-api 下沉 api-classes，其余留 agent 域（宿主形态与 BiomeDictionary 先例一致）。

## REQUESTS
1. 【SA-3.7 / org/bukkit 族缺口，46 类非我领地】org/bukkit/entity/{Ambient(5j),WaterMob(4j),
   Snowman,Golem,ComplexEntityPart(3j),Flying,NPC(2j)}、block/data/type/{Stairs,TrapDoor}、
   event/entity/EntityBreakDoorEvent(2j)——主引用者 EssentialsX/worldedit×3/worldguard/CoreProtect。
2. 【org/spigotmc + org/lwjgl，无主命名空间】org/spigotmc/WatchdogThread(3j,22x)、
   SpigotConfig(3j,22x)（worldedit 系）；org/lwjgl/glfw/GLFW(12j,64x)、opengl/GL11、
   system/MemoryUtil——src/org/lwjgl 已有 12 文件可作落点参考。
3. 【nexus/scan/JarIntrospector + nexus/forge/ForgeKernel（nexus 域非我名下）】补
   `Lnet/neoforged/fml/common/EventBusSubscriber;`（顶级 FQN）静态订阅识别描述符
   （现只认 Mod$EventBusSubscriber 旧形态；1.21 语料已全部迁移），ForgeKernel.readBusValue
   同步加分支；SideDetector 可考虑补 net/neoforged/api/distmarker/OnlyIn 识别。
4. 【数据源】REI（me/shedaniel/rei，5j）、CC:Tweaked（dan200，7j）、EMI（dev/emi，8j）、
   ZenCode（org/openzen，5j）、worldedit-core（org/enginehub，4j）需要拉取 jar 入池；
   org/lwjgl 3 也可考虑轻量桩替代。
5. 【下轮补桩建议（我名下，频次序）】ClientTickEvent(neo宿主)、EntityRenderersEvent(双生态宿主
   +RegisterLayerDefinitions)、InputEvent(双)、ScreenEvent(双)、ClientPlayerNetworkEvent(neo宿主)、
   IndexedMessageCodec(forge)、LevelEvent+$Load/$Unload(neo)、BlockEvent(forge宿主)——
   全部为「宿主文件缺失、嵌套 $ 文件已存在」形态，成本 1 文件/类。

## 纪律确认
- 名下仅新建：src/net/minecraftforge/**、src/net/neoforged/**；src/org/bukkit/** 零改动。
- 未跑 git / 真实游戏 / build.sh；扫描全部为静态字节码解析。
