# SA-1.1 Round 1 — NexusIRemapper 内置 tiny 映射表扩为 1.21.1 全量

## STATUS
DONE — 1.21.1 块由 164 条手工摘要行扩为 Mojang 官方 client 映射全量（119,607 条生成条目），全表 119,771 条；生成器幂等；NexusIRemapper 编译通过、selfTest PASS（entries=119771 ≥ 1000），load() 全表解析+建索引实测 0.8–1.2s（< 2s 预算），单实例常驻堆约 56MB。未跑 build.sh、未跑游戏、未手写 ASM 修改 net/minecraft 类、无新增第三方依赖、无 git 写操作。

## CHANGES（逐文件）

1. `tools/gen_runtime_mappings.py`（新建，228 行）
   - 解析 `data/mappings/1.21.1_client_mappings.txt`（ProGuard：`net.minecraft.X -> abc:` 类行 + 缩进成员行，含 `68:69:` 行号前缀、`# {"fileName":...}` 注释、`<init>/<clinit>`、`lambda$...`、内部类 `fim$c`、未混淆的 `com.mojang.blaze3d.*` 恒等映射）。
   - 输出 tiny v1 方言块：类行 `c\t<obf>\t<mojmap>`；方法行 `m\t<obfName>\t<mojmapName>\t<desc>`；字段行 `f\t<obf>\t<mojmap>\t<desc>`；成员行紧跟其类行（owner 作用域）。
   - desc 转换函数 `to_jvm_desc()`：Java 类型形态（`int`/`net.minecraft.X[]`）→ JVM 描述符（`I`/`[Lnet/minecraft/X;`）。注：实测 Mojang 官方映射的成员签名类型本身写在 mojmap（original）空间，函数内仍保留 obf→mojmap 防御转换（类型名命中 obf 类映射时替换），保证输出 desc 恒为 mojmap 空间。
   - 块首为 `# version 1.21.1` 标记行 + 一行来源注释（含输入文件 sha1）；幂等：只替换该标记到下一 `# version ` 标记之间的区域，1.16.5/1.18.2/1.20.4/24w06a 块与文件头注释原样保留；重复运行输出字节不变（已验证二次运行 no-op、`--check` OK）。
   - `--check` 模式供 CI 校验表是否过期；退出码 0/1。

2. `resources/nexus/obf/runtime_mappings.tiny`（222 行 → 119,792 行，7.6MB）
   - 1.21.1 块替换为全量：8,269 类 + 111,338 成员（73,432 方法 + 37,906 字段）= 119,607 条。
   - 其它版本块（164 条）逐字节保留（真 TAB）；文件头注释更新一行说明全量块来源与再生成命令。
   - 全表总计 119,771 条（8,305 类 + 111,466 成员）。
   - ⚠ 过程事故已修复：首轮用编辑工具改文件头注释时该工具把全文 TAB 归一为空格（正是文件头警告的坑），已用按空白切分重组恢复 165 行 legacy 行的真 TAB 并以 od/grep 复验（当前文件 119,772 个含 TAB 行 = 119,607 生成 + 164 legacy 数据行 + 1 个 v1 头行）。

3. `src/nexus/translate/NexusIRemapper.java`（634 → 763 行）
   - selfTest 阈值 150 → 1000，新增全量表回归断言（见 SELF-CHECK）。
   - `activate()` 日志拆分统计：`[NEXUS] Runtime IRemapper active: <N> mappings (<C> classes, <M> members), host=<v>`。
   - `parse()` 重写为手工 `indexOf` 扫描（无 `String.split`/正则/临时数组），兼容旧格式（3 列无 desc 成员行、头行、注释、未知行静默跳过、任何输入不抛异常）；新增 classEntryCount/memberEntryCount 计数。
   - `resolveForward()` 适配全量表的撞名问题：obf 短名跨版本会复用（实测 1.16.5 TitleScreen=doy 与 1.21.1 WallHangingSignBlock=doy；eeb/fdg 同理），故成员表与反向类表改两遍写入——非宿主版本行先写、宿主版本行后写覆盖（运行宿主上 obf 名的事实语义恒以宿主版本行为准）；mojmap 前向表仍为宿主版本精确匹配优先（`better()` 未变）。
   - 成员登记新增重载消歧（`registerMember`）：同名同 obf 多 desc（桥接/合成，实测 3,152 对）→ desc 置 null 通配；同名不同 obf 的真重载（实测 1,650 对，如 `Util.logAndPauseIfInIde` b/a）→ 登记 `owner::name::desc` 精确表，查询时 desc 精确命中优先、未命中回退主表（desc 不匹配仍一律直通，"宁可不映射绝不映射错"不变）。
   - owner 缺省时的 `soleMethodByName/soleFieldByName` 由每次 O(n) 线性扫描改为加载期预索引（O(1) 查询，语义不变：全表多种 obf 结果即拒绝映射）。
   - 行列表（classRows/memberRows）在索引建成后清空释放（省约 20MB 常驻）。
   - 公共 API（activate/active/mappingCount/selfTest/openAliasResource/IRemapper 六方法）签名与语义不变；NsmeTopPatternResolver/NsmeBridgeFabricMember/ForgeSrgRemapper/MixinSupport 等使用方不受影响（已一并编译验证）。

4. `data/mappings/1.21.1_client_mappings.txt`（新增数据文件，9,598,610 字节）
   - 任务指定的输入文件在仓库中不存在（data/mappings 只有 1.21.1_server_mappings.txt 与 1.21.6_client_mappings.txt）。已从 Mojang piston-meta 官方源下载 1.21.1 client.txt（sha1 2244b6f072256667bcd9a73df124d6c58de77992，与版本清单一致；同清单的 server.txt sha1/字节数与仓库既有 1.21.1_server_mappings.txt 完全吻合，佐证来源可信）。此文件在我的授权文件清单之外，属任务前置数据补齐，已在 REQUESTS 说明。

## COMPILE
```
cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none \
  -cp "lib/*" -sourcepath src -d /tmp/sa1_1_classes src/nexus/translate/NexusIRemapper.java
```
结果：EXIT=0，无警告。附加验证：`NsmeTopPatternResolver.java NsmeBridgeFabricMember.java ForgeSrgRemapper.java MixinSupport.java` 同法编译 EXIT=0（使用方无 API 破坏）。

## SELF-CHECK
临时 main（/tmp/sa1_1_selftest/Sa11SelfTest.java，仅调用 `NexusIRemapper.selfTest()` 计时，未放进 src）：
```
/home/z/my-project/tools/jdk21/bin/java -cp "/tmp/sa1_1_selftest:/tmp/sa1_1_classes:resources:lib/*" Sa11SelfTest
```
输出（原样）：
```
[NEXUS] IRemapper selftest PASS: entries=119771, fof<->TitleScreen roundtrip ok, desc map/unmap ok (fof/apn), unknown passthrough ok, owner-scoped members ok (fof.aT_/doy.b/apn.e), full-table ok (WallHangingSignBlock=doy, overload desc disambiguation)
selftest wall time: 499 ms
```
- 断言面：entries=119771 ≥ 1000 ✓；fof↔TitleScreen 往返、mapDesc/unmapDesc(fof/apn) ✓；未知类/成员/desc 直通 + null/空输入不抛异常 ✓；owner 消歧（fof.aT_/doy.b/apn.e）与 desc 不匹配回退 ✓；新增全量表断言：`map(WallHangingSignBlock)=doy`、宿主优先反向 `unmap(doy)=WallHangingSignBlock`、`mapMethodName(TitleScreen,tick,()V)=e`、真重载 desc 消歧 `Util.logAndPauseIfInIde (Ljava/lang/String;)V→b` / `(Ljava/lang/String;Ljava/lang/Throwable;)V→a` ✓。
- 性能：`load("1.21.1")`（读 8MB 资源 + 解析 119,792 行 + 建全部索引）三次实测 812/857/1248 ms，均 < 2s；单实例 retained heap ≈ 56MB（baseline 4MB）。
- 附加：`-Dmixin.env.refMapRemappingFile=<表路径>` 外部覆盖路径同样 PASS（119771 entries）；`python3 tools/gen_runtime_mappings.py --check` → OK。

## REQUESTS
1. 数据文件补齐备案：`data/mappings/1.21.1_client_mappings.txt` 为本轮从 Mojang 官方源新增（我的授权文件清单外、任务输入缺失的补齐），请主代理确认收录（后续重生成表依赖它；脚本对缺失输入会报错并提示下载来源）。
2. 构建集成提示：`resources/nexus/obf/runtime_mappings.tiny` 现为 7.6MB，构建产物（jar/打包资源）体积相应增长，如打包脚本有资源体积门限请主代理在构建脚本侧放行或告知阈值。
3. 无其它跨文件配合事项；Mixin 侧（DeclaredTarget/MixinConfig.remapClassName/mapMethodName 查表路径）无需改动即可获得全量重映射能力。
