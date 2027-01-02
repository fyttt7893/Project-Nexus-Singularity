# Round 1 Agent 7 — R1-7 Bukkit 深层 API 补全

STATUS: DONE

## 任务
org.bukkit 深层 API 补全（重型插件兼容）：UnsafeValues / JavaPluginLoader / PluginLoader 接口族；event.* 与 scheduler/ 链路校验；全量编译 + 新增公共成员统计。

## 盘点结论
- UnsafeValues.java：v9.1 生成面（8 个 default 方法全 null/0 假返回）；Bukkit.getUnsafe() 每次新建匿名实例
- PluginLoader.java：生成面仅 disablePlugin（1 方法）；JavaPluginLoader 仅 3 构造器 + disablePlugin 空壳
- PluginLoader 接口族缺失：InvalidPluginException / InvalidDescriptionException / UnknownDependencyException（org.bukkit.plugin）
- RegisteredListener.java：getPlugin/getPriority 假返 null（createRegisteredListeners 返回类型链路依赖）
- PluginClassLoader.java：生成面仅 getPlugin() 假返 null，非 URLClassLoader
- event.*：HandlerList(register/unregister/call + priority 排序)/Event/Listener/EventHandler/Cancellable/EventException 链路完整；**CustomEventListener 检查结论**：属 2011 年前 legacy Bukkit API（org.bukkit.event.custom.*），146 jar 真实字节码引用面零引用（StubGenerator 未生成即证明），按仓库"真实引用面"设计哲学不补——若后续语料出现引用，见 REQUESTS
- scheduler/：BukkitScheduler(10 方法) + NexusScheduler（R-04 三铁律）实现完整，本次零改动（见"链路校验"）
- 基线编译：javac 全量 1015 文件 PASS（/tmp/r1a7-base）

## 变更清单（全部位于 src/org/bukkit/**）
| 文件 | 变更 |
|---|---|
| UnsafeValues.java | 行为化重写：getDataVersion/getProtocolVersion 真实宿主版本解析（"(MC: x.y.z)" 查表，基线 1.20.4=3700/765）；getForgeVersion 新增（0=vanilla 无 Forge 运行时）；fromLegacy×2 真实名称级映射（LEGACY_ 剥前缀；未映射=查找失败 null）；serialize/deserializeEntity、modifyItemStack 抛明确 UOE（无 NBT 编解码器）；getBiomeKey null=查找失败（RegionAccessor 空生成面）；typedDefault 弃用注明原因（Integer 恒 0/BlockData 恒空实例与真实值域冲突） |
| Bukkit.java | getUnsafe() 稳定单例（CraftMagicNumbers.UNSAFE 同构；原每次 new） |
| plugin/PluginLoader.java | 真实 Bukkit 全签名（5 方法）：enable/disablePlugin 默认真实分派 setEnabled；loadPlugin/loadDescription/createRegisteredListeners 默认委托标准引擎 JavaPluginLoader |
| plugin/java/JavaPluginLoader.java | 真实生命周期调度器：enablePlugin/disablePlugin 真调度 setEnabled（disable 先 cancelTasks，CraftBukkit 同构）；loadPlugin(File) 真实 jar 链（loadDescription→硬依赖检查（UnknownDependencyException 契约）→PluginClassLoader 实例化→onLoad）；loadDescription 真实读 plugin.yml（YamlConfiguration）；createRegisteredListeners 真实扫描 @EventHandler（坏签名抛 IllegalPluginAccessException 契约） |
| plugin/java/PluginClassLoader.java | 升级真 URLClassLoader 子类：构造即加载主类（TCCL=本加载器 + PENDING_DESCRIPTION 注入 + init，CraftBukkit 同构）；getPlugin() 真实返回实例；保留无参构造（v9.1 生成面） |
| plugin/RegisteredListener.java | 行为化：真字段承载 listener/executor/priority/plugin/ignoreCancelled；callEvent 真实派发（ignoreCancelled×Cancellable 短路） |
| plugin/InvalidPluginException.java、InvalidDescriptionException.java、UnknownDependencyException.java | 新增（真实 Bukkit 契约异常，PluginLoader 签名族） |
| event/HandlerList.java | 静态登记表（构造自登记）+ bakeAll/unregisterAll(Plugin)/unregisterAll(Listener)/getHandlerLists/实例 unregister(Plugin)（PlugManX 族真实 API 面） |
| material/MaterialData.java | 行为化：真实持有构造材质（getItemType 原假返 null；fromLegacy(MaterialData) 与 SlimeFun 物品系依赖） |
| block/data/BlockData.java | 最小真实化：承载 Material（fromLegacy 真实返回链）；getMaterial/getPlacementMaterial/getAsString 真实返回；matches 材质等值（近似，无状态层） |

## 链路校验
- event.*：HandlerList→Event→Listener→@EventHandler→RegisteredListener→callEvent 全链真实派发；BukkitKernel.SimplePluginManager 管理器侧实例同样入 HandlerList 静态登记表（构造自登记），unregisterAll(Plugin) 覆盖管理器侧列表
- scheduler/：零改动；全仓 7697 文件编译 PASS 证 NexusScheduler/BukkitScheduler 未破坏
- 冒烟测试（禁真实游戏，纯 JVM）：30/30 PASS——版本族(3700/765/0)、fromLegacy 三形态、IAE/UOE 契约、loadPlugin 真实 jar 链（ctor-desc 注入/onLoad）、enable/disable 真生命周期、坏签名 IllegalPluginAccessException、createRegisteredListeners 构建+派发+ignoreCancelled 短路、HandlerList register/unregisterAll/bakeAll、PluginLoader 默认分派/委托

## 编译验证
- 全量 src/org/bukkit（1018 文件，含新增 3）：`javac -encoding UTF-8 -cp "lib/*" -sourcepath src -d /tmp/r1a7` EXIT=0（2281 class）
- 回归：全仓 7694+3 文件整体编译 EXIT=0（nexus.bukkit.BukkitKernel/NexusScheduler 等消费方无破坏）

## 新增公共成员统计（供文档指标同步）
- 新增公共类型 3 个：InvalidPluginException、InvalidDescriptionException、UnknownDependencyException
- 新增公共方法/构造器 30 个：
  - UnsafeValues +1（getForgeVersion）
  - PluginLoader +4（enablePlugin、loadPlugin、loadDescription、createRegisteredListeners）
  - JavaPluginLoader +4（同名 override：enablePlugin、loadPlugin、loadDescription、createRegisteredListeners）
  - PluginClassLoader +1（真实构造器 (JavaPluginLoader,PluginDescriptionFile,File,File,ClassLoader)）
  - RegisteredListener +5（2 构造器、getListener、isIgnoringCancelled、callEvent）
  - HandlerList +5（bakeAll、unregisterAll(Plugin)、unregisterAll(Listener)、getHandlerLists、unregister(Plugin)）
  - 三个异常类 3×3=9 构造器
  - BlockData +1（Material 构造器）
- 行为化升级（签名不变，不计新增）：UnsafeValues 存量 8 方法、JavaPluginLoader.disablePlugin、PluginClassLoader.getPlugin、RegisteredListener.getPlugin/getPriority、MaterialData.getItemType、BlockData.getMaterial/getPlacementMaterial/getAsString(boolean)/matches、Bukkit.getUnsafe

## REQUESTS
1. **nexus.bukkit.BukkitKernel（非本人名下文件）**：建议 SimplePluginManager.disablePlugin 增加 `HandlerList.unregisterAll(plugin)`（真实 Bukkit 清理链）；handlerListFor 反射建议 getHandlerListStatic 失败后补试 "getHandlerList"（真实 Bukkit 插件自定义事件约定名，当前兜底 new HandlerList() 已可用但事件自带静态列表被闲置）
2. **nexus.bukkit.BukkitKernel**：SimplePluginManager 可下沉复用 org.bukkit.plugin.java.JavaPluginLoader（PluginClassLoader 通用 jar 加载链已就绪，kernel 自有 newInstance 路径可收敛）
3. **net/minecraft 桩配套（未改）**：UnsafeValues.serializeEntity/deserializeEntity/modifyItemStack 的 UOE 解除需宿主 NBT 编解码器下沉（DataFixerUpper/实体序列化面），若 R2 需要请先在 net.minecraft 侧提供 codec 桩
4. **ServicesManager**：真实 Bukkit 有 unregisterAll(Plugin)（disablePlugin 清理链）；当前接口无此面——若补需 nexus 侧 SimpleServicesManager 配套
5. **CustomEventListener**：2011 前 legacy API，146 jar 引用面零引用，未补；若后续语料扩展出现 org.bukkit.event.custom.* 引用再行补全
6. **数据版本表**：UnsafeValues 覆盖 1.19–1.21 常见宿主版本；宿主升级超出表域时按 1.20.4 基线（3700/765），扩表即可
