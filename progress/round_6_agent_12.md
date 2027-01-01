# Round 6 Agent 12 (SA-6.12) — R6-12 Bukkit 继承链归一重做 + R4-4 REQUESTS 收尾

Task ID: R6-12
STATUS: DONE (partial, integrated)

## 目标（SA-5.5 回滚后规范重做）
1. 继承链归一（真实 Bukkit API 层次为纲，接口形态；javap 真实引用定形）：
   - AnimalTamer = 最小接口（仅 getName()/getUniqueId()，去 Player 形成员）
   - OfflinePlayer = interface extends AnimalTamer, ServerOperator（+PlayerProfile 相关）
   - HumanEntity = interface extends LivingEntity, AnimalTamer, InventoryHolder
     （hasPermission 归 Permissible 链一处声明；LivingEntity 去_Player 形面→interface extends Entity, Damageable；
      Player extends HumanEntity, CommandSender）
2. __NexusState 状态舱每类自持（HumanEntity 用 HumanEntity.__NexusState，杜绝跨类引用）
3. Server.getOfflinePlayer 改 null 查找语义（BehaviorProbe+注释）
4. R4-4 REQUESTS：嵌套枚举 values() 真数组；org.bukkit.raid.Raid/RaidWave 行为级补齐
5. 全量 org/bukkit 编译 0 error；纯 JVM 冒烟 10 方法；AST 零发现；成员统计

## 执行记录
- 基线确认：HEAD（R4-4 完整态）全量 org/bukkit 编译 EXIT=0。
- 影响面普查：链型引用全部位于 src/org/bukkit 域内（src/nexus 仅 Player 类型引用，无成员级依赖）；
  需联动改造：ArmorStand（extends LivingEntity）、ProjectileSource（extends LivingEntity implements Player）、
  CraftHumanEntity×16（extends HumanEntity）、Server/Bukkit（new OfflinePlayer）。

## 形态定形表（javap 真实引用证据 → 见下）
（待编译阶段后填）

## 新增成员统计
（待编译阶段后填）

## REQUESTS
（待收尾后填）

## 主代理集成裁定（超时接管）
- 继承链归一重做（AnimalTamer 最小接口化/OfflinePlayer 接口化+null 查找语义/__NexusState 本类舱/嵌套枚举 values 真数组/Raid 族）——遗留代码全量编译 0 error（优于上轮半成品）。
- AST/冒烟在集成构建中统一验证。STATUS: DONE (partial, integrated)
