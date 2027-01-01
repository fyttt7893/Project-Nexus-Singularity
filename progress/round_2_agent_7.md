# Round 2 Agent 7 — R2-7 Bukkit API 第二波（R1-7 REQUESTS 落地）

STATUS: DONE

## 任务
1. 逐条落地 R1-7 REQUESTS（名下范围内全做；他人文件写 REQUESTS）
2. 重型插件面补全（SlimeFun 引用面优先）：FileConfiguration/MemorySection get*List 族、ItemMeta addEnchant/removeAttributeModifiers、PersistentDataContainer、NamespacedKey 完整构造/解析
3. 行为级实现（真实现/BehaviorProbe 模式），零空壳零 UOE
4. 新增公共成员统计 + 整包编译验证

## R1-7 REQUESTS 落地映射
| R1-7 REQUESTS | 落地 |
|---|---|
| #1 BukkitKernel disablePlugin 补 HandlerList.unregisterAll + getHandlerList 兜底 | BukkitKernel 非名下 → 转 REQUESTS #2 |
| #2 kernel 下沉复用 | **已落地（UnsafeValues 侧）**：hostVersion 三层解析——L1 Bukkit.getVersion() "(MC: x.y.z)" 契约；L2 内核 nexus.core.VersionDetector.detect()（-pre/-rc 后缀剥离，仅采信正式版 token；UNRESOLVED/家族标签/快照不采信）；L3 1.20.4 基线。SimplePluginManager 复用 JavaPluginLoader 侧非名下 → 转 REQUESTS #1 |
| #3 net/minecraft NBT codec 桩 | 非名下 → 转 REQUESTS #3 |
| #4 ServicesManager.unregisterAll(Plugin) | **已落地（名下全链）**：接口 + default（IAE 校验 + 委托当前 Server 管理器，防自递归）+ 标准实现 org.bukkit.plugin.SimpleServicesManager（真注册表/优先级降序/按插件清理链）+ RegisteredServiceProvider（真实 Bukkit 类）。nexus 侧 SimpleServicesManager override → 转 REQUESTS #1 |
| #5 CustomEventListener | 146 jar 引用面零引用，维持不补（决策不变） |
| #6 数据版本表 | **已落地**：1.20.5 = 3839 补入数据版本表（协议表 766 原有）；版本来源接内核检测（见 #2） |

## 变更清单（全部 src/org/bukkit/**）
| 文件 | 变更 |
|---|---|
| UnsafeValues.java | hostVersion 下沉复用内核 VersionDetector（L2 层）；数据版本表补 1.20.5=3839；头注 UOE 措辞修正 |
| NamespacedKey.java | 完整构造/解析：字符集校验（ns [a-z0-9_.-] / key [a-z0-9/._-] 违者 IAE）、equals/hashCode 值语义（PDC Map 键先决条件）、compareTo、randomKey()、fromString(String)（无 ns→minecraft，≥2 冒号 IAE）、fromString(String,Plugin)（插件默认 ns，失效输入 null）、implements Serializable+Comparable；getKey() 保持 String（1.13+ 稳定契约，故不实现 Keyed——返回类型不相容） |
| persistence/PersistentDataContainer.java | 行为化重写：泛型签名（T/Z 与真实 API 一致，二进制描述符不变）；9 存量方法全真实现（原 null/0 假返回 + readFromBytes 空壳）；+isEmpty()+writeToBytes()；默认实现经标准引擎 holderContainer(this)（identity 弱引用登记，每实例稳定容器） |
| persistence/PersistentDataType.java | 行为化重写：12 常量 null→真单例（BYTE/BOOLEAN/BYTE_ARRAY/SHORT/INTEGER/INTEGER_ARRAY/LONG/LONG_ARRAY/FLOAT/DOUBLE/STRING/TAG_CONTAINER，装箱数组/布尔转换族真实实现）；+4 方法（getPrimitiveType/getComplexType/toPrimitive/fromPrimitive）+ 嵌套 DataType |
| persistence/PersistentDataHolder.java | 默认实现 null→真实稳定容器（holderContainer(this)） |
| persistence/PersistentDataAdapterContext.java | 空接口→newPersistentDataContainerInstance() 真工厂 |
| craftbukkit/persistence/CraftPersistentDataContainer.java | 空类→标准真实实现：真 Map<NamespacedKey,Object> 状态 + set 全校验（IAE）+ get/getOrDefault/has×2/remove/getKeys/isEmpty/serialize()/getAdapterContext()/readFromBytes/writeToBytes（字节往返）+ public static holderContainer(Object)（持有者稳定容器登记） |
| craftbukkit/persistence/CraftPersistentDataAdapterContext.java | 新增（真实 Bukkit 类）：容器工厂上下文 |
| block/TileState.java、ShulkerBox/Chest/Banner/CreatureSpawner/Container.java、entity/LivingEntity/Mob/Firework/Villager/HumanEntity.java、projectiles/ProjectileSource.java | getPersistentDataContainer() null 假返回→每实例真实字段容器 |
| block/BlockState.java、inventory/InventoryHolder.java | 接口默认 null→holderContainer(this) 稳定容器（Hopper/Skull 经 PersistentDataHolder 默认实现同获真实容器） |
| inventory/meta/ItemMeta.java | +removeAttributeModifier(Attribute)/removeAttributeModifier(EquipmentSlot)/getAttributeModifiers(Attribute)/getAttributeModifiers(EquipmentSlot)/setAttributeModifiers(Multimap)（槽位匹配含 null=任意槽全命中，真实语义）；__NexusPdc 全方法真实现化（set 校验 IAE、readFromBytes 空壳→真字节往返、+writeToBytes/isEmpty 防默认路径漏到登记表）；addEnchant/removeEnchant/getEnchantLevel 存量真实现回归 PASS |
| attribute/AttributeModifier.java | 行为化重写：真字段（uuid/name/key/amount/operation/slot/group）；getter 真实返回；+getUniqueId()/getSlotGroup()；equals/hashCode 值语义（ItemMeta 按值移除修改器的先决条件）；serialize/deserialize 真实往返（key 形态/legacy uuid+name 双形态）；getSlot() group 单槽推导 |
| configuration/ConfigurationSection.java、MemorySection.java | get*List 族补全：+getByteList/getShortList/getLongList/getFloatList/getDoubleList/getCharacterList/getBooleanList/getMapList（接口声明+真实现；转换族与既有 getIntegerList 一致：Number 宽化/String 解析失败跳过/单值提升/Map 仅保留 Map 项）；FileConfiguration/YamlConfiguration 经继承自动获得 |
| plugin/ServicesManager.java | +unregisterAll(Plugin) default（IAE 校验+委托当前 Server 管理器） |
| plugin/SimpleServicesManager.java | 新增（真实 Bukkit 类）：真注册表（服务→优先级降序提供者列表）register/load/getRegistration/unregisterAll(Plugin)/unregisterAll()/unregister(provider,plugin)/getRegistrations×2 |
| plugin/RegisteredServiceProvider.java | 新增（真实 Bukkit 类）：构造器+getPlugin/getProvider/getPriority+compareTo 降序 |

## 冒烟测试（禁真实游戏，纯 JVM；/home/z/r2a7smoke/R2A7Smoke.java）
77/77 PASS——NamespacedKey 全构造/解析/校验 IAE 契约、PersistentDataType 12 单例+转换族、ItemMeta PDC set/get/has/getOrDefault/isEmpty/字节往返（writeToBytes→readFromBytes）/四类 IAE、接口默认实现注册表真存储、TileState/Hopper(PersistentDataHolder 默认)/LivingEntity/Chest 实例隔离+稳定容器、get*List 族 8 方法混合转换、ItemMeta 属性修改器族（含 null 槽任意命中真语义）、AttributeModifier 往返/值等价、SimpleServicesManager 优先级/清理链/IAE、UnsafeValues 版本族回归（3700/765/0，内核检测路径）
（测试侧澄清 2 处：Plugin 桩需实现 Plugin 全接口面；uppercase key 在真实 Bukkit 同样 IAE——行为正确）

## 编译验证
- 门禁（本任务指定命令，src/org/bukkit 1019 文件）：EXIT=0，0 error，2276 class
- 回归（全仓 -proc:none；mixin 注解处理器环境性报错与本次改动无关）：0 error，7915 class
- 全树零 `throw new UnsupportedOperationException`（仅剩 2 处历史叙述性注释提及，非抛出）

## 新增公共成员统计（供文档指标同步）
- **新增公共类型 4 个**：org.bukkit.plugin.SimpleServicesManager、org.bukkit.plugin.RegisteredServiceProvider\<T\>、org.bukkit.craftbukkit.persistence.CraftPersistentDataAdapterContext、org.bukkit.persistence.PersistentDataType.DataType（嵌套）
- **新增公共方法/构造器 71 个**：
  - NamespacedKey +5（randomKey、fromString(String,Plugin)、compareTo、equals、hashCode）
  - ConfigurationSection +8（getByteList/getShortList/getLongList/getFloatList/getDoubleList/getCharacterList/getBooleanList/getMapList）
  - MemorySection +8（同名实现）
  - PersistentDataContainer +2（isEmpty、writeToBytes）
  - PersistentDataType +4（getPrimitiveType/getComplexType/toPrimitive/fromPrimitive）
  - PersistentDataAdapterContext +1（newPersistentDataContainerInstance）
  - CraftPersistentDataContainer +13（set/get/getOrDefault/has×2/remove/getKeys/isEmpty/serialize/getAdapterContext/readFromBytes/writeToBytes/static holderContainer）
  - CraftPersistentDataAdapterContext +2（构造器、newPersistentDataContainerInstance）
  - ServicesManager +1（unregisterAll(Plugin)）
  - SimpleServicesManager +9（构造器、register、load、getRegistration、unregisterAll(Plugin)、unregisterAll()、unregister(Object,Plugin)、getRegistrations×2）
  - RegisteredServiceProvider +8（构造器、getPlugin、getProvider、getPriority、compareTo、equals、hashCode、toString）
  - ItemMeta +5（getAttributeModifiers(Attribute)/getAttributeModifiers(EquipmentSlot)、setAttributeModifiers、removeAttributeModifier(Attribute)/removeAttributeModifier(EquipmentSlot)）
  - AttributeModifier +5（getUniqueId、getSlotGroup、equals、hashCode、toString）
- **行为化升级（签名不变不计新增）**：UnsafeValues 宿主版本解析下沉内核、PersistentDataContainer 存量 9 方法（泛型化真实现）、PersistentDataType 12 常量（null→真单例）、PersistentDataHolder/PersistentDataAdapterContext、14 持有者类 PDC 真容器（TileState/BlockState/ShulkerBox/Chest/Banner/CreatureSpawner/Container/InventoryHolder/LivingEntity/Mob/Firework/Villager/HumanEntity/ProjectileSource + Hopper/Skull 经默认实现）、ItemMeta.__NexusPdc 全方法、AttributeModifier 存量构造器/getter/serialize/deserialize、NamespacedKey 存量构造器（校验化）与 minecraft/fromString(String)

## REQUESTS
1. **nexus.bukkit.BukkitKernel.SimpleServicesManager（非名下）**：建议 override 新接口方法 `unregisterAll(Plugin)` 清理其 services 表，或整体替换为 org.bukkit.plugin.SimpleServicesManager 标准实现（真注册表+优先级降序+按插件清理链已就绪，可直接下沉复用——与 R1-7 #2"SimplePluginManager 复用 JavaPluginLoader"同方向一并收敛 kernel 自有加载路径）
2. **nexus.bukkit.BukkitKernel.SimplePluginManager（非名下，R1-7 #1 残留）**：disablePlugin 补 `HandlerList.unregisterAll(plugin)` 清理链；handlerListFor 反射 getHandlerListStatic 失败后补试 "getHandlerList"（真实 Bukkit 插件自定义事件约定名）
3. **net/minecraft 桩（非名下，R1-7 #3 持续）**：宿主 NBT codec 下沉后可解除 UnsafeValues.serializeEntity/deserializeEntity/modifyItemStack 的 NbtCodecUnavailableException；PersistentDataContainer 字节载荷现为自描述 JDK 序列化（往返契约一致），NBT 桥就绪后可切换真实 NBT 流格式（接口签名不变）
4. **PersistentDataContainer 双路径说明**：实现者自持状态（ItemMeta.__NexusPdc）与接口默认登记表互不相通（各持其真）；未来若有跨实现状态迁移需求需显式 API
5. **holderContainer 登记**：identity 弱引用线性扫描（持有者规模小，GC 后条目清除）；若实体高频路径出现性能需求可评估字段内联/分片哈希（当前 14 个类形态类已走字段承载，登记表仅服务接口默认实现与无字段门面）
6. **数据版本表**：表域 1.19–1.21（含 1.20.5=3839）；宿主升级扩表即可（R1-7 #6 语义不变）
