# Round 2 — SA-2.6 Bukkit 深层 API 行为级自检

## STATUS
DONE — 新建 1 个文件 `src/nexus/bukkit/BukkitApiSelfTest.java`（纯 JVM 自检，不启动游戏/服务端，无 git 操作）。
编译通过（exit 0）；运行 **263 项断言 ALL PASS**（连续两次运行结果一致；仅挂 `build/classes` 产物同样 PASS）。
对 Round 1 SA-1.7 的 +116 方法行为面（Registry 接口 + 常量池、AttributeInstance 状态舱、PotionEffectType 值缓存、
Player adventure 重载、Server#getBanList 有状态列表、World#getBlockAt/getChunkAt）形成回归防线。

## CHANGES

### 新建 `src/nexus/bukkit/BukkitApiSelfTest.java`（约 900 行，含中文沙箱语义注释）
仅此一个文件；**未改动任何既存文件**。分 6 节、263 项断言，任一失败打印 `  FAIL <name> -> <detail>` 并 `exit 1`；
全过打印 `BUKKIT-API SELFTEST: PASS (263 assertions)`。

| 节 | 断言数 | 覆盖点 |
| --- | --- | --- |
| Registry | 52 | 接口形态（ICCE 防线）/extends Iterable；MATERIAL 迭代非空（2307）且含 STONE/DIAMOND_BLOCK、无 null；`get(NamespacedKey)` 命中返同一常量实例、adventure `Key` 重载、未命中/null → null；`getOrThrow` 未命中抛 `NoSuchElementException`；`register` 冻结语义（返原值、不改表）；迭代器/keySet 只读；stream/forEach/keyStream/keySet/spliterator 计数一致；SOUNDS/EFFECT/ATTRIBUTE/BIOME/ENTITY_TYPE/ENCHANTMENT/INSTRUMENT/ART/PARTICLE_TYPE 共 9 个注册表可迭代（≥3）；`SOUNDS == SOUND_EVENT` 别名；GAME_RULE/GAME_EVENT/ITEM 空注册表遍历安全 |
| PotionEffectType | 47 | `SPEED.getId()==1(>0)`；`getByName("speed"/"SPEED"/"Speed")` 同一实例；`getById` 命中/未命中；`values()` 40 项、id/name 唯一且 >0、返回防御性拷贝；`getKey()/getName()/toString()/equals/hashCode`；`isInstant`/`getCategory`/`getColor`/`getDurationModifier`；`createEffect(200,2)` → 真实 PotionEffect（type/duration/amplifier/默认 ambient/particles/icon）、`-1` 无限时长；`serialize()` → `PotionEffect(Map)` 往返 equals |
| AttributeInstance | 45 | `new SimpleAttributeInstance(GENERIC_MAX_HEALTH,20)`：取值 20 → `setBaseValue(30)` → 加 ADD_NUMBER+5 → 35 → MULTIPLY_SCALAR_1×1.5 → 52.5 → ADD_SCALAR+10% → 57.75；按实例/按 Key 移除后值回落；`getModifiers()` 非 null/只读；`addModifier(null)` 抛 IAE；key 形态修饰器 `getModifier(Key)`；`Holder.of` 同实体同属性恒同一实例、vanilla 默认基值表（20/32/0.25/4/0）、per-entity/per-attribute 隔离、null 属性返空实例；`Attributable.getAttribute` 非 null 且稳定；无状态接口默认实现（空集合、getValue==base、no-op） |
| Player/World/Server 签名 | 67 | 反射 `getMethod` 存在性 + 返回类型：`Player.sendActionBar(Component/ComponentLike)`、`sendMessage(Component)`、`showTitle(Title)`、`getActivePotionEffects`、`getAttribute`、`add/hasPotionEffect`；`World.getBlockAt(int,int,int)/getChunkAt/getChunkAtAsync`；`Server.getRegistry/getBanList/getScoreboardManager/getWorld(String|UUID)`；`BanList` 五成员 + `BanList$Type` 枚举 NAME/IP/PROFILE；`Player extends Audience/CommandSender/HumanEntity`。行为：JDK 动态代理 + `invokeDefault` 触发默认方法（与插件 invokeinterface 同路径）——`sendActionBar/sendMessage` 不抛、`(ComponentLike) null` 抛 NPE、药水效果 add→has→getActive→remove 往返、`getAttribute` 状态舱写入读回；World 匿名子类 → `getBlockAt(100,64,-29)` 坐标/世界/AIR/getChunk(6,-2)/getRelative；`getChunkAt(6,-2).getBlock(4,64,3)` → 世界坐标 (100,64,-29)；Server 代理 `getRegistry==MATERIAL/SOUNDS`、`getWorld(未知)==null`、ScoreboardManager 两 getter 非 null |
| BanList | 35 | 无状态默认实现永不 NPE；`Server.getBanList(NAME)` 有状态全链：初始未封禁 → `addBan` 返 BanEntry → `isBanned` → `getBanEntry` target/reason/source/expiration/`hasExpired` → `getBanEntries` 含条目且只读 → `pardon` → 回到未封禁；过期条目 `hasExpired=true`/`isBanned=false`/仍可查；NAME 与 IP 列表隔离；`BanEntry` setter 生效、`save()` no-op |
| Static facades | 17 | 未绑定 Server 时 `Bukkit.getRegistry(Class)` 直走静态常量池（MATERIAL/EFFECT/未知→空）；`Registry.lookup` 13 类映射全部命中 + 未知/null → 空注册表 |

实现要点：
- **接口实例不实现抽象方法**：Player/Server 用 `java.lang.reflect.Proxy` + `InvocationHandler.invokeDefault`（JDK 16+）执行
  默认方法，抽象方法若被意外调用则抛 `UnsupportedOperationException` 便于定位；World 用匿名子类仅实现 5 个抽象 getter。
- **分节隔离**：`runSection` 让单节致命异常只记一条 FAIL 并继续后续节，FAIL 明细完整后再 `exit 1`。
- 自检专用键统一 `nexus:<key>`（`NamespacedKey` 对大写/非法字符抛 IAE，自检本身也受此约束）。

## COMPILE
```
cd /home/z/my-project/nexus-main && rm -rf /tmp/sa2_6_classes && mkdir -p /tmp/sa2_6_classes && \
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none \
  -cp "lib/*" -sourcepath src -d /tmp/sa2_6_classes src/nexus/bukkit/BukkitApiSelfTest.java
```
结果：**exit 0**（COMPILE_OK；仅 javac 的 deprecated/unchecked 提示 note，无 error）。产物 348 class
（`-cp lib/*` 不含 build/classes，故 javac 经 `-sourcepath src` 隐式编译了引用到的 org.bukkit/nexus.runtime 源，
与 SA-1.7 改动后的源码一致）。

## RUN
```
cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/java \
  -cp "/tmp/sa2_6_classes:build/classes:lib/*" nexus.bukkit.BukkitApiSelfTest
```
结果：**exit 0**
```
BUKKIT-API SELFTEST: start (pure JVM; no server, no git, no world load)
== Registry ==                 (52 ok)
== PotionEffectType ==         (47 ok)
== AttributeInstance ==        (45 ok)
== Player / World / Server signatures (reflection, no NPE) ==   (67 ok)
== BanList ==                  (35 ok)
== Static facades (Bukkit.getRegistry / Registry.lookup) ==     (17 ok)

BUKKIT-API SELFTEST: PASS (263 assertions)
```
附加验证（均在 /tmp）：
1. 连续第二次运行：同样 `PASS (263 assertions)`（结果可复现，无随机依赖）。
2. 仅挂 `build/classes` 既有产物（自检 class 单独隔离到 `/tmp/sa2_6_only` 置于 classpath 首位）：
   `PASS (263 assertions)` —— 证明对实际编译产物同样成立，而非只对 /tmp 隐式编译产物成立。
3. 失败路径已实际触发验证（开发期两次契约不匹配时）：打印 `BUKKIT-API SELFTEST: FAIL (n of m assertions failed)`
   + `  FAIL <断言名> -> <期望/实际>` 并 **exit 1**。
4. 运行会经 `BehaviorProbe → NexusLogger` 向 stdout 镜像输出约 3.2k 行 `[NexusLoader] BehaviorProbe: …` 留痕
   （未初始化日志文件句柄，仓库内未产生日志文件；过滤后自检输出 277 行）。

自检过程中发现并按**源码契约**校正的 3 处假设（均为自检侧修正，非产品缺陷）：
- `Registry.ALL` 实际 **22** 项（10 个真实常量池 + SOUND_EVENT 别名 + 11 个空注册表），不是 23；`Registry.Lookup`
  的 13 类映射中有 3 类（DamageType/GameEvent/GameRule）指向空注册表。
- `Player.sendActionBar(Component)` 对 null 为**静默丢弃**（源码 Javadoc 明示"不抛异常"），仅
  `sendActionBar(ComponentLike)` 对 null 抛 NPE —— SA-1.7 报告把两者并列写成"null 抛 NPE"，措辞略有歧义。
- `AttributeModifier.Operation.ADD_SCALAR` 在 `AttributeInstance#getValue` 中落入 scalar 分支
  （`value_add × Π(1+amount)`，即"先加算后乘算"的简化公式），自检按此文档语义钉住（57.75）。

## REQUESTS
- 无阻塞。
- 建议（非本任务文件）：
  1. 把本自检纳入构建/CI 尾步（RUN 命令见上），作为 `org.bukkit` 行为面的常驻回归门禁。
  2. 若后续要让 `ADD_SCALAR` 精确对齐 vanilla 三阶段合成（`base×(1+Σscalar)` 先于 MULTIPLY_SCALAR_1），
     同步更新自检中标有 "ADD_SCALAR → scalar path" 的断言。
  3. 若后续决定 `Player.sendActionBar(Component)` 对 null 也抛 NPE（与 Paper 更严格对齐），同步更新自检中标有
     "silently dropped (no throw)" 的两条断言。
