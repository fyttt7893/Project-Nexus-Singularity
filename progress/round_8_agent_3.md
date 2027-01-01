# Round 8 Agent 3 (R8-3) — LuckPerms adventure 注入 + P0 permissions 补齐
- 状态: 启动
- 计划: ① 读 dispatch plan R8-3 + gap report ② 检测 LuckPerms jarinjar adventure ③ 补 P0 permissions 11 项 ④ javap 静态验证 ⑤ 编译验证

## 侦勘结论（15:35Z）
- ① LuckPerms jarinjar 检测：外层 LuckPerms-Bukkit-5.5.95.jar（310 条目）+ 内层 luckperms-bukkit.jarinjar（709 类）
  均零 net/kyori 类、零嵌套 jar → **无内嵌 adventure**（真实 Paper 语义=宿主提供）。
- E 簇根因定位（R1/R5 NEXUS-MOD 栈实证）：`getDeclaredMethods0`→CNFE `net.kyori.adventure.text.Component`
  由 **内核 org.bukkit API 面签名**（CommandSender.sendMessage(Component) 等，src/org/bukkit 82 处 net.kyori 引用）
  在 BukkitKernel.registerEvents:408 反射解析时经 nexus-kernel URLClassLoader 解析失败——
  **NexusAgent.KERNEL_LIBS 未含 lib/ adventure 族**（build.sh 已装配 dist/lib 六件但运行时挂载表漏引）。
- ② P0 permissions 现状：#1-#9 + #10 树内已在（R7-11 注记）；**#11 Server.getOperators() 缺**。
- 组件池 38 jar 全扫描：零 net/kyori 打包 → parent-first 无遮蔽风险。
- 方案：KERNEL_LIBS += adventure 六件（api/key/text/legacy/logger-slf4j/examination）；
  PARENT_FIRST_PREFIXES += "net.kyori.adventure."（Paper PluginClassLoader 同语义：服务器保留前缀）；
  Server.getOperators() 补齐（Set<OfflinePlayer>，空集查找语义）。

## 落地变更（15:50Z）
1. **adventure 挂载**（src/nexus/agent/NexusAgent.java KERNEL_LIBS）：
   += adventure-api / adventure-key / adventure-text / adventure-legacy / adventure-logger-slf4j / examination
   六件（build.sh 已装配 dist/lib，本表此前漏挂——E 簇根因）。
2. **舱语义**（src/nexus/load/NexusClassLoader.java PARENT_FIRST_PREFIXES）：+= "net.kyori.adventure."
   （真实 Paper PluginClassLoader 服务器保留前缀同语义；防舱内 shade 副本与内核签名面类身份分裂；
   组件池 38 jar 实测零 net/kyori 打包，无既有遮蔽方）。
3. **P0 #11**（src/org/bukkit/Server.java）：default Set<OfflinePlayer> getOperators()
   （BehaviorProbe 记账 + 空集查找语义；描述符 ()Ljava/util/Set; 与 LP 引用面逐字一致）。

## 验证（15:55Z）
- **编译**：javac 全量 7779 文件（build.sh 同 CP 含 adventure 真品六件）COMPILE_OK。
- **P0 静态验证（javap LuckPerms 引用面 vs 编译树声明面）**：11/11 缺口=0
  （10/10 索引核对 + #6 PermissionAttachmentInfo.<init> 描述符逐字断言）。
  LP P0 引用类（LPBukkitPlugin/PermissibleInjector/LuckPerms{Permissible,PermissionAttachment,
  PermissionMap}/MonitoredPermissibleBase/BukkitConnectionListener）常量池 org/bukkit 成员引用 59 项全核：
  51 项直接命中 + 8 项继承链解析（ServerOperator.setOp/PlayerEvent.getPlayer/Permissible.addAttachment/
  PluginBase.getName/Object.toString）——链接期可解析，非缺口。
- **E 簇同形冒烟**（nexus-kernel 模拟 ±adventure 六件）：
  - 基线（不挂）：`NoClassDefFoundError: net/kyori/adventure/text/Component` @ getDeclaredMethods0——
    E 簇栈形精确复现（内核 org.bukkit 签名面 CommandSender/HumanEntity/PlayerLoginEvent）；
  - R8-3（挂）：LINK-OK resolved=45（全签名面解析通过）。
- **UOE/LITERAL_BODY 禁令**：名下改动文件扫描零命中。gate_literals.sh source 通过。

## 侦勘边界（如实）
- LuckPerms 5.5.95 自有 adventure 为运行时下载重定位副本（me.lucko.luckperms.lib.adventure，
  server/plugins/LuckPerms/libs/adventure-4.21.1-remapped.jar 等 24 件已缓存）——与内核 net.kyori.adventure
  包名不相交，parent-first 无冲突面；E 簇 NCDFE 全名形态仅可能来自内核侧（已证）。
- 【REQUESTS·越界新发现】`JavaPlugin.getCommand:(Ljava/lang/String;)Lorg/bukkit/command/PluginCommand;`
  树内缺（gap report §3 "已核验非缺口"名单疑与 PluginDescriptionFile.getCommands() 混淆）。
  LPBukkitPlugin.registerCommands() 字节码 9 调用且不在其 try/catch(Exception) 覆盖段（96-101）——
  adventure+P0 修复落地后 LP enable 链下一级 NSME 风险点，归 plugin/java 包（本任务界外），建议另派。
- 状态: 完成（静态+编译+冒烟三验通过；混沌实测待主线下轮验证）
