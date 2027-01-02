# SA-4.1 Round 4 — GriefPrevention 服务端 NSME 根修（Bukkit Server/World API 补全）

## STATUS
DONE — 根因方法 `Server.getDefaultGameMode()` 已落位（default 方法，三源仲裁永不 null），并以 ASM 反射扫描
`data/component_pool` 五个 Bukkit 插件 jar（GriefPrevention / Dynmap / EssentialsX / CoreProtect / LuckPerms）的
`org/bukkit/Server` 与 `org/bukkit/World` Methodref/Handle 引用面为基准，逐成员核对后补齐 **42 个缺口
（Server 16 / World 26）**，另补 **13 个对称面**（setDefaultGameMode 等 setter/getter、双参重载），复扫 diff = 0。
编译通过；冒烟 56/56 PASS；既有 `BukkitApiSelfTest` 263 断言在新类上仍全绿。仅改 `src/org/bukkit/Server.java`、
`src/org/bukkit/World.java`；未改 net/minecraft、未 git、未启动游戏。

## CHANGES（补齐方法清单）

### 审计方法
- 自写 ASM 扫描器（`/tmp/sa41_scan/Scan.java`，lib/asm.jar）：遍历 jar 全部 class，收集 owner ∈ {org/bukkit/Server,
  org/bukkit/World} 的 `visitMethodInsn` / `visitFieldInsn` / invokedynamic Handle / LDC Handle 引用，带 jar 归属。
- diff 器（`/tmp/sa41_scan/Diff.java`）：ASM 读我们编译产物 `Server.class/World.class` 的 name+desc 集，与引用面比对。
- 基线：Server 38 方法 / World 46 方法 → **MISSING 42**（见下）；修后 Server 59 / World 79 → **MISSING 0**。

### Server.java（+21 成员：16 缺口 + 1 对称 setter + 4 私有桥助手；getBanList 状态迁入状态舱）
| 成员 | 引用插件 | 沙箱语义（行为级） |
|---|---|---|
| `GameMode getDefaultGameMode()` **（根因）** | GriefPrevention | 三源：`setDefaultGameMode` 写入的状态舱值 → 宿主 `MinecraftServer.getDefaultGameType()`（mojmap 经 TranslationEngine 桥，枚举名同名直映）→ `SURVIVAL`；永不 null |
| `void setDefaultGameMode(GameMode)` | （对称补位） | 写同一状态舱 `__NexusServerState`；null → IAE |
| `Set<String> getIPBans()` | Dynmap | 从 `getBanList(Type.IP)` 投影 target；**getBanList 记录表迁入状态舱**（同类型跨调用共享，addBan→isBanned/getIPBans 往返成立） |
| `int getPort()` | CoreProtect | 宿主 `DedicatedServer.getPort()` → `MinecraftServer.getPort()` → 25565 |
| `String getMotd()` | Dynmap | 宿主 `getMotd()` → "A Minecraft Server" |
| `String getIp()` | Dynmap | 宿主 `getServerIp()` → ""（server.properties 默认空串） |
| `int getMaxPlayers()` | Dynmap/EssentialsX | 宿主 `MinecraftServer.getMaxPlayers()` → 20 |
| `String getServerName()` | Dynmap | spigot.yml 默认 "Unknown Server" |
| `OfflinePlayer[] getOfflinePlayers()` | GriefPrevention | 空数组（与 getOfflinePlayer 查找语义一致，非 null） |
| `List<Recipe> getRecipesFor(ItemStack)` | EssentialsX | 空列表（与 recipeIterator 同源） |
| `List<Player> matchPlayer(String)` | CoreProtect/EssentialsX | 在线玩家名字前缀忽略大小写匹配（真实语义） |
| `boolean isStopping()` | CoreProtect | false（无停服状态机） |
| `double getAverageTickTime()` | CoreProtect（自身对 LinkageError 回退 -1） | 宿主 `getTickTimesNanos()`（纳秒均值）→ `getTickTimes()`（毫秒均值）→ 标称 50.0 |
| `AsyncScheduler getAsyncScheduler()` | CoreProtect（Folia 路径 runNow） | `new AsyncScheduler()`（树内类；任务面见 REQUESTS-2） |
| `UnsafeValues getUnsafe()` | EssentialsX | 匿名 `UnsafeValues`（接口全 default） |
| `BlockData createBlockData(String)` | CoreProtect | 材质段 `Material.matchMaterial`（去 `[...]` 属性段）→ `new BlockData(m)`；不可解析 → IAE（真实契约） |
| `Inventory createInventory(InventoryHolder,int,String)` | EssentialsX | size 非 9 倍数或超出 9..54 → IAE；返回容量/持有者为构造入参的有状态背包 |
| 私有静态桥助手 ×4 | — | `__nexusHostServer / __nexusHostCall / __nexusHostInt / __nexusHostString`（无宿主/无映射/异常均回退） |

### World.java（+33 成员：26 缺口 + 7 对称面；状态舱 `__NexusWorldState` 时间/天气/出生点/区块集）
| 成员 | 引用插件 | 沙箱语义 |
|---|---|---|
| `getBlockAt(Location)` / `getChunkAt(Location)` / `getChunkAtAsync(int,int)` | CoreProtect/Dynmap/GriefPrevention | 委托坐标形态（null → IAE） |
| `getEmptyChunkSnapshot(int,int,boolean,boolean)` | Dynmap | 新建空 `ChunkSnapshot`（接口全 default） |
| `getEntities()` / `getLivingEntities()` | CoreProtect/EssentialsX/GriefPrevention | 玩家集 + 已加载区块实体；生物子集 |
| `getNearbyEntities(Location,x,y,z)` + 既有 6 参升级 | CoreProtect | 以 location 为中心、x/y/z 全宽包围盒过滤 getEntities（原返空列表） |
| `getFullTime()` / `setFullTime(long)` | EssentialsX | 状态舱独立时钟（gameTime/dayTime 模型） |
| `getHighestBlockAt(int,int)` / `getHighestBlockAt(Location)` | GriefPrevention | 最高 Y 处方块 |
| `getHighestBlockYAt(int,int)` / `getHighestBlockYAt(Location)` + 既有 HeightMap 形态升级 | Dynmap/EssentialsX/GriefPrevention | 自 build 顶向下逐 Y 扫描首个非空方块（纯 AIR 舱仍为 minHeight，结果不变） |
| `getLogicalHeight()` | EssentialsX | NORMAL 384 / NETHER 128 / THE_END 256 |
| `getSeaLevel()` | Dynmap/EssentialsX/GriefPrevention | 63 |
| `getSpawnLocation()` / `setSpawnLocation(Location)` / `setSpawnLocation(int,int,int)` | Dynmap/EssentialsX | 状态舱；默认 (0.5, highestY(0,0), 0.5) |
| `isChunkInUse(int,int)` | Dynmap | 任一在线玩家所在区块命中 |
| `isChunkLoaded(Chunk)` | CoreProtect | 委托坐标形态 |
| `loadChunk(int,int,boolean)` / `loadChunk(int,int)` | Dynmap | 状态舱登记 → true |
| `unloadChunk(int,int,boolean)` / `unloadChunk(int,int,boolean,boolean)` / `unloadChunkRequest(int,int)` | Dynmap | safe+占用 → false；注销成功 → true；未登记 → false |
| `setTime(long)` / `getTime()`（改读舱） | EssentialsX | 同一状态舱读写 |
| `setStorm` / `getWeatherDuration` / `setWeatherDuration` / `setThundering` / `getThunderDuration` / `setThunderDuration`；`hasStorm`/`isThundering` 改读舱 | EssentialsX | 状态翻转时按原版区间随机刷新持续时长；setter/getter 对称 |
| `generateTree(Location,TreeType)` | EssentialsX | false（无生成引擎；null 入参 IAE） |
| 既有 `isChunkLoaded(int,int)` / `getLoadedChunks()` 改读舱 | — | 与 loadChunk/unloadChunk 往返自洽（原恒 false / 空数组） |

### 5 jar 引用面内未改（已核对存在）
Server：broadcastMessage/dispatchCommand/getBanList/getBukkitVersion/getConsoleSender/getEntity/getGlobalRegionScheduler/
getItemFactory/getMessenger/getOfflinePlayer×2/getOnlineMode/getOnlinePlayers/getPlayer×2/getPlayerExact/getPluginCommand/
getPluginManager/getRecipesFor(新增)/getRegionScheduler/getScheduler/getServicesManager/getVersion/getWorld/getWorlds/
isPrimaryThread/recipeIterator；World：createExplosion×2/dropItem/dropItemNaturally/getBlockAt(III)/getChunkAt(II)/
getChunkAtAsync×3/getEnvironment/getLoadedChunks/getName/getNearbyEntities(6)/getPVP/getPlayers/getTime/getUID/
getWorldBorder/getWorldFolder/hasStorm/isChunkGenerated/isChunkLoaded(II)/isThundering/spawn×2/spawnEntity/
strikeLightning×2。

## COMPILE
```
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src \
  -d /tmp/sa4_1_classes src/org/bukkit/Server.java src/org/bukkit/World.java
→ exit 0（仅既有 unchecked Note）
```
附加验证：`BukkitKernel.java` + `org/bukkit/craftbukkit/CraftServer.java`（Server/World 的既有实现类）在
`-cp /tmp/sa4_1_classes:lib/* -sourcepath src` 下编译 exit 0（新增均为 default，不新增抽象成员）。

## SMOKE
```
java -cp "/tmp/sa41_smoke:/tmp/sa4_1_classes:build/classes:lib/*" Smoke
→ SMOKE_RESULT pass=56 fail=0
```
- 根因面：`Server.class.getMethod("getDefaultGameMode")` 存在/default/返回 GameMode；具体实现类调用非 null（SURVIVAL）；
  `setDefaultGameMode(CREATIVE)` → `getDefaultGameMode()==CREATIVE`（同一状态舱）；null 入参 IAE；
  `Proxy` + `InvocationHandler.invokeDefault`（BukkitApiSelfTest 同构手法）路径非 null。
- Server 补齐面 17 项全过（含 addBan→getIPBans 跨调用命中、createBlockData 非法串 IAE、createInventory 非法容量 IAE）。
- World 状态舱往返 35 项全过（load→isLoaded→getLoadedChunks[1]→unload→false；setTime/getTime 6000；setStorm→hasStorm+duration>0；
  setSpawnLocation 往返；getHighestBlockYAt==-64；getLogicalHeight 384；getSeaLevel 63 等）。
- 回归：`nexus.bukkit.BukkitApiSelfTest`（以 /tmp/sa4_1_classes 优先类路径重编译运行）→ `BUKKIT-API SELFTEST: PASS (263 assertions)`。
- 冒烟源码：`/tmp/sa41_smoke/Smoke.java`；完整输出：`/tmp/sa41_smoke/smoke_output.txt`。

## REQUESTS
1. **[P0] 复测 GriefPrevention 服务端**：重跑双端脚本确认 `[BUKKIT] ON_ENABLE GriefPrevention` 不再 NSME；若进入下一级缺口，
   按同法扫描（GriefPrevention 还引用 `Player.getInventory`/`ItemStack.setItemMeta` 等，均已在树）。
2. **[P1] AsyncScheduler 任务面（非本人文件）**：`io.papermc.paper.threadedregions.scheduler.AsyncScheduler.runNow/runDelayed/runAtFixedRate`
   仍返 null（CoreProtect Folia 路径取 ScheduledTask 返回值）；建议 SA 补有状态实现或由 BukkitKernel 接管 `getAsyncScheduler()` 覆写。
3. **[P1] HostWorld 宿主真值覆写（BukkitKernel.java）**：`isChunkLoaded/getLoadedChunks` 现为状态舱语义；宿主门面可经
   `ServerLevel.getChunkSource().hasChunk` 覆写为真实加载集；`getHighestBlockYAt` 现为逐 Y 扫描（每层经 getBlockAt 探针留痕
   ~768 行/次），若宿主提供真实方块面即得真实高度，否则建议覆写为 `Heightmap` 真值并抑制逐层留痕。
4. **[P2] 池内其余 Bukkit jar 的 Server/World 引用面（未在本任务 5 jar 范围）**：WorldGuard/Multiverse/WorldEdit 另有 Server 16 /
   World 33 个成员缺口（getAllowNether/getViewDistance/getDifficulty/getGameRuleValue(String)/getWorldType/setBiome/
   getGenerator 等，需 WorldType/SpawnCategory/BiomeProvider 等类型）；清单见 `/tmp/sa41_scan/refs_other_jars.txt` + Diff 输出。
5. **[P2] BehaviorProbe.emit 无去重/限速**：高频 API（getBlockAt 逐层扫描）每次留痕一行日志；建议环形缓冲外再加按 api 限速。
