# Round 4 Agent 4 (SA-4.4) — R4-4 Bukkit 46 类缺口补全（R3-8 REQUEST 落地）

Task ID: R4-4
STATUS: DONE

## 缺口消账（R3-8 清单 → 剩余 → 本轮）
- R3-8 原始计数 46 类；本轮从 scan.json（ecosystem_gaps）提取 org/bukkit + org/spigotmc 全部缺口 39 类
  （46 原计数与 39 差值 7 类已被 SA-3.7 112 文件波覆盖，如 potion/boss/attribute/advancement 族——
  本轮扫描时该四族均已在库）。
- 39/39 全部新建补齐，存量文件零改动；既有 src/org/spigotmc 目录为零（本轮 4 文件为首建）。
- R3-8 REQUESTS 第 1 条显式点名的 entity/{Ambient,WaterMob,Snowman,Golem,ComplexEntityPart,Flying,NPC}、
  block/data/type/{Stairs,TrapDoor}、EntityBreakDoorEvent 与第 2 条 spigotmc {WatchdogThread,SpigotConfig}
  ——全部在账消。

## 消账表（39 类；refs=类级引用数，成员级证据加注）
| 域 | 类 |
|---|---|
| entity 标记族 | Ambient(5j) WaterMob(4j) Flying(2j) Golem(3j) NPC(2j) Fish ComplexLivingEntity |
| entity 实体族 | Snowman(3j) Shulker Ghast Allay Silverfish Skeleton Ravager Turtle Mule Donkey ComplexEntityPart(3j) EnderDragonPart(2j) EvokerFangs(接口·invokeinterface getOwner) |
| minecart | StorageMinecart(+InventoryHolder+Lootable) PoweredMinecart |
| block/data/type | Stairs(4r·补宿主消 InnerClasses NCDFE) TrapDoor(3r) Jukebox Leaves(接口·invokeinterface isPersistent) CommandBlock |
| event | EntityBreakDoorEvent(2j) ItemMergeEvent PlayerSignOpenEvent(+Cause) RaidTriggerEvent |
| loot | Lootable(接口·invokeinterface getLootTable) LootTable |
| command | CommandException |
| spigotmc | WatchdogThread(22r·invokestatic tick) SpigotConfig(22r·getstatic config) CustomTimingsHandler EntityMountEvent |

## 新增成员统计（39 文件 1117 行）
- 新类型 39：class 35 + interface 4（Leaves/EvokerFangs/LootTable/Lootable——interface 形态按成员级
  InterfaceMethodref 证据定形，保证 invokeinterface 链接兼容；default 方法承载探针）
- 公共方法 92（显式 public 82 + 接口 default 隐式 public 10）；公共构造器 11；公共字段 5
  （Cause 4 常量真实例 + SpigotConfig.config）
- 成员级引用面 100% 落位（12 项 owner 级 Methodref/Fieldref/InterfaceMethodref 全实现）；
  查找失败语义统一 null；无 UOE/标记词

## 验证
- 全量编译 src/org/bukkit + src/org/spigotmc（1059 文件）：javac EXIT=0
- 纯 JVM 冒烟 18 项断言全过（10 方法抽检超额覆盖：Leaves/EvokerFangs(Proxy·invokeinterface)/
  Lootable/Stairs/TrapDoor/Snowman/EnderDragonPart/WatchdogThread/SpigotConfig/CustomTimingsHandler +
  事件/Cause/CommandException），PASS=18 FAIL=0
- AST 自检：tools/ast_analyzer.py src（7769 文件 29918 成员）六类空壳 0 发现，我的文件域 0
- 复扫：scan.json 39 缺口类 0 缺失

## REQUESTS
1. 【嵌套枚举 values() null 遗留（非本轮域）】既有 Stairs$Shape.values() 等返回 null、
   PlayerKickEvent$Cause 常量=null——mod 调用即 NPE；建议按本轮 PlayerSignOpenEvent$Cause
   真实例+真数组模式批量升级（约 20+ 文件）。
2.【继承链正规化】合成链 Mob extends Enderman / LivingEntity extends ZombieVillager 与真实
   Bukkit 链（Mob extends LivingEntity extends Entity）反转——Ambient instanceof Creature 等
   跨族判定在桩面为 false；无 NCDFE 风险，但建议下轮做层级归一（影响面大需专项）。
3. 【org.bukkit.raid.Raid / event.raid.RaidEvent】不在 R3-8 缺口面（本轮 RaidTriggerEvent 直基
   Event）；若后续 mod 引用 Raid 族需补 2 类。
4. 【无主数据源重申（R3-8 转交）】org/lwjgl（GLFW 12j/64x 等）、me/shedaniel/rei、
   dan200/computercraft、dev/emi、org/openzen、org/enginehub——需拉 jar 入池或轻量桩。
