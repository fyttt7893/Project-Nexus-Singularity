# T2-I UOE 消灭三连（Bukkit.setServer / NetworkHooks.newSimpleChannel / SimpleChannel 空壳）

## 目标
1. `src/org/bukkit/Bukkit.java`：setServer 的 UOE → IllegalStateException
   （语义：运行期不可重绑，与真实 Bukkit 语义边界一致；null 调用保持历史复位语义）。
   全文件其余成员按项目行为化惯例：`BehaviorProbe.record("org.bukkit.Bukkit.方法","签名")`
   + 转发已绑定 Server；未绑定/转发失败退语义默认值（typedDefault）；getter 有配对
   setter 的状态化（static 字段）。
2. `src/net/minecraftforge/fml/network/`（含 simple/ 子包）：NetworkHooks.newSimpleChannel
   由 UOE 改为返回真实行为级 SimpleChannel；SimpleChannel 空壳升级为行为级实现。
   同包空壳（no-throw 链路）一并消灭。
3. 验证：JDK21 javac 编译通过 + /tmp/T2IMain.java 冒烟（不入库）。

## 独占权
只改 src/org/bukkit/Bukkit.java 与 src/net/minecraftforge/fml/network/（含 simple/）。
实际改动文件（8 文件中 7 个；FMLPlayMessages$SpawnEntity 无成员无需处置）：
- src/org/bukkit/Bukkit.java
- src/net/minecraftforge/fml/network/NetworkHooks.java
- src/net/minecraftforge/fml/network/simple/SimpleChannel.java
- src/net/minecraftforge/fml/network/PacketDistributor.java
- src/net/minecraftforge/fml/network/PacketDistributor$PacketTarget.java
- src/net/minecraftforge/fml/network/NetworkDirection.java
- src/net/minecraftforge/fml/network/NetworkEvent$Context.java

## 已完成（含每个 UOE/空壳点处置清单）

### Bukkit.java（UOE 消灭三连之 1）
| 历史问题点 | 处置 |
|---|---|
| setServer 双调抛 UOE（"Cannot redefine server implementation"）——LuckPerms/WorldEdit 家族瞬崩根因 | 改抛 `IllegalStateException("Bukkit.setServer: server implementation cannot be rebound at runtime (already bound)")`；已绑定非 null 再以非 null 调用才触发；**null 调用保持历史复位语义**（复位后可重绑，BukkitKernel.boot() 单次绑定路径不受影响） |
| 其余 13 个成员转发 `server.X()`——未绑定时 NPE 瞬崩 | 每方法 `BehaviorProbe.record("org.bukkit.Bukkit.方法","签名")` 留痕后转发；未绑定/转发抛错（catch Throwable）退语义默认值：String/Player/ConsoleCommandSender/PluginManager/Scheduler/Messenger → typedDefault（null 即 ABSENT）；getOnlinePlayers → 不可变空集合；getWorlds → 空 List；broadcastMessage → 0（零收件人，null 安全拆箱）；**getLogger 例外：退 `Logger.getLogger("Bukkit")` 真实可用 Logger**（插件早期 getLogger().info(...) 不 NPE），再失败退 typedDefault |
| getServer 状态字段 | 状态化：`private static Server __nexus_server;`（Bukkit 全静态门面，字段亦 static；getServer 为 setServer 配对 getter，纯状态读取不额外留痕） |

### NetworkHooks.java（UOE 消灭三连之 2）
| 历史问题点 | 处置 |
|---|---|
| newSimpleChannel 抛 UOE（"Forge network layer not provided"）——Forge 网络模组瞬崩根因 | 返回真实行为级 SimpleChannel 实例（首参为信道名）；`record` 留痕（name 为 String 时带引号原值，否则类名——绝不调用用户 toString）；返回类型 Object → SimpleChannel 收紧（src 内无调用方，源码级向上兼容 Object 赋值，反射调用不受影响） |

### simple/SimpleChannel.java（UOE 消灭三连之 3：空壳升级）
| 历史问题点 | 处置 |
|---|---|
| 空壳类：仅 `send(PacketTarget,Object){}` 空体 | 真实状态 `private final Map<Integer,Object> __nexus_handlers = new LinkedHashMap<>()`（保登记顺序）+ `__nexus_name` 信道名 |
| 无 registerMessage | 两个重载（5 参 / 6 参带 NetworkDirection），真实登记（存 map + record，handler 空则以消息类型为登记物保证计数递增）；签名对齐真实 Forge 擦除后描述符（`(ILjava/lang/Class;Ljava/util/function/BiConsumer;Ljava/util/function/BiFunction;Ljava/util/function/BiConsumer;...` ——模组已编译字节码直调不 NSME） |
| 无 sendToServer/sendToAll | 留痕 no-throw（真实 API 返回 void——无返回值即无可编造返回，摘要用类名+identityHashCode，绝不调用用户 toString） |
| send(PacketTarget,Object) 空体 | 留痕 no-throw；target 可为 null（留痕如实标注） |
| 无 messageBuilder | 两个重载返回**真实内部类 MessageBuilder**（真实收集 encoder/decoder/consumer/consumerNetworkThread 字段，链式返回 this；add() 将登记物回写信道 __nexus_handlers——计数真实递增） |
| 无观察手段 | `__nexus_handlerCount()`（真实计数）+ `__nexus_channelName()`；`isRemotePresent()` → false（行为层无真实远端对端——诚实语义） |

### 同包 no-throw 链路空壳（任务 2"同包一并消灭"）
| 文件 | 历史问题 | 处置 |
|---|---|---|
| PacketDistributor.java | PLAYER/TRACKING_ENTITY/TRACKING_ENTITY_AND_SELF 全 null（模组 `PLAYER.with(...)` 直接 NPE）；with() 返回 null | 3 个静态字段 → 真实带名实例（public 无参 + private 带名构造器）；with() → record 留痕 + 返回真实 PacketTarget（不调用用户 Supplier） |
| PacketDistributor$PacketTarget.java | 空类 | 真实持有 `__nexus_distributor` + `__nexus_supplier`（仅持有不调用）+ `__nexus_supplier()` 自检访问器；仅经 with() 构造（与真实 Forge 一致） |
| NetworkDirection.java | PLAY_TO_CLIENT/PLAY_TO_SERVER 全 null | 真实带名实例 + `__nexus_name()` 访问器（方向名进入 registerMessage 留痕） |
| NetworkEvent$Context.java | enqueueWork 返回 null（模组 thenAccept NPE）；getSender 裸 null 无留痕 | enqueueWork → record + **真实执行**（同步内联，用户 Runnable 抛出仅留痕不反噬）+ 返回已完成 CompletableFuture（工作已做完——真实语义）；getSender → record + null（ABSENT：无网络上下文即无发送者，不反射编造假玩家） |
| FMLPlayMessages$SpawnEntity.java | 空类**无任何成员** | 无 UOE/无空壳方法，保持原样 |

## 验证结果
1. **编译**：`JDK21 javac -encoding UTF-8 -cp "lib/*" -d /tmp/t2i-classes -sourcepath src
   src/org/bukkit/Bukkit.java src/net/minecraftforge/fml/network/*.java
   src/net/minecraftforge/fml/network/simple/*.java` → **exit 0**
   （仅 sponge-mixin 注解处理器提示 + 1 条 implicit-compile 警告，无 error）。
   注：任务原 4-jar -cp（asm*/gson）下 sourcepath 传递拉入 net.minecraft.* 存根
   （引用 com.mojang.serialization/com.mojang.authlib/com.google.common.collect）
   缺 jar——按"以 lib/ 实际 jar 为准"改用 lib/* 全集后通过；另因 SimpleChannel 在
   simple/ 子目录，编译清单显式追加该 glob。
2. **冒烟**（/tmp/T2IMain.java，不入库，`java -cp /tmp/t2i-classes T2IMain`）：
   **32/32 PASS，exit 0**。关键断言：
   - setServer 首调绑定成功；双调抛 **ISE 非 UOE**（catch UOE 分支显式 FAIL 兜底）；
     setServer(null) 复位后重绑不抛（ISE 仅限非 null 重绑）；
   - 绑定态 13 个转发成员全部不抛（broadcastMessage 经代理返回 0）；
     未绑定态：getOnlinePlayers 空集合 / getName null / broadcastMessage 0 /
     getLogger 非 null 真实可用；
   - newSimpleChannel("t") 非 null 且信道名保留 "t"；
   - registerMessage 后 `__nexus_handlerCount()` 真实递增 0→1→2（带方向重载同样递增）；
   - messageBuilder 返回真实 Builder，encoder/decoder/consumer 链式返回 this，
     add() 回写登记 2→3；
   - sendToServer/sendToAll/send(null,msg) 不抛；isRemotePresent → false；
   - 同包链路：PLAYER 非 null、with(...) 返回真实 PacketTarget、
     NetworkDirection 常量非 null、enqueueWork 真实执行 Runnable 且返回已完成
     future、getSender → null（ABSENT）；
   - BehaviorProbe.recordedCount() 全程递增（0 → 38）。
3. **门禁预检**（只读工具，仅 T2-I 8 文件子树，非全 src）：
   `ast_analyzer` → scanned 8 files (47 members)，**六类全 0**；
   `coverage_checker` → **coverage 100.000%**（state=36, traced=5, handwritten=6, empty=0）。

## 阻塞
- 无。

## 交接
- NetworkHooks.newSimpleChannel 返回类型 Object → SimpleChannel（收紧）；src 内
  无调用方受影响（grep 复核：仅注释性引用于 nexus/net/NexusChannels.java）。
- Bukkit 状态字段 server → __nexus_server（private，无外部引用；BukkitKernel.boot()
  单次绑定路径复核通过）。
- SimpleChannel/MessageBuilder 方法签名对齐真实 Forge 擦除后描述符（BiConsumer/
  BiFunction/Supplier/NetworkDirection/PacketTarget），模组直调字节码不 NSME。
- 全项目门禁（code_review.sh / coverage on 整个 src）取决于其余 T2 代理完成度，
  T2-I 范围内文件已 0 发现、100% 覆盖。
- /tmp/T2IMain.java 与 /tmp/t2i-classes 为一次性冒烟产物，未入库。
