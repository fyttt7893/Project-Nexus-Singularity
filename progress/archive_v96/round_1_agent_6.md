# Round 1 Agent 6 (R1-6): SRG 运行时成员映射链路强化

STATUS: DONE

## 改动清单（仅 src/nexus/translate/ForgeSrgRemapper.java，无新建文件；其余既有文件零触碰）

1. **运行时解析全链 `resolveMethod/resolveField`（新增 public API）**：
   SRG owner 精确键 → SRG 全局 desc 键 → SRG 名称全局键（srg id 全局唯一，desc 失配兜底）
   → mojmap 阶段（owner/desc 译 mojmap 后查宿主 ProGuard）→ 原名。
   - miss 只记日志：`recordMiss` 输出 owner/name/desc 三元组（去重 256 / warn 32 上限，防千级残留引用日志风暴；T3-O 实测残留可达 798–1647/jar），`missTotal()` 聚合。
   - 全 try/catch 包裹，**任何映射缺陷不抛异常、不中断加载**（回退原名 → 运行期真实可诊断错误）。
2. **全局键 desc 形态变体（治 NSME/NSFE 实证）**：每个成功 join 的成员预置 4 形态 desc 键——
   SRG 时代 / mojmap / mod 版 obf（语料噪声）/ **宿主 obf**（新增 `translateDescToHost`）。
   jar 级重映射后残留 SRG 名的调用点（owner/desc 已被 ClassRemapper 译为宿主 obf 形态，
   即 dual_end 实证 `x.m_137492_(Ljava/lang/String;Lvk;)` NSME、`cou f_256750_` NSFE 形态）
   在 TranslationEngine 二遍扫描的**现有 raw `methodGlobalKeys/fieldGlobalKeys.get(name+desc)`
   读取路径上即可命中**（未改 TranslationEngine 一行）。
3. **名称全局键 `methodNameGlobal/fieldNameGlobal`**：ProGuard 复杂类型行使字段 desc 缺失
   （`ProguardMappings.parse` 跳过 → keyDesc=null → 全局部键零条目，create f_256750_ NSFE
   实证路径）与跨版本签名形变的最后防线。
4. **链懒加载缓存 `CHAIN_CACHE`（ChainKey = tsrg 路径+size+mtime+两侧 ProGuard 实例同一性）**：
   remapForgeSrgForHost 此前对主 jar + 每个 JarJar 内嵌库逐一全量重建（tsrg 两遍扫描 + ~10^5
   成员逆索引），现同输入组合只构建一次。
5. **mojmap 回退数据源**：构建期回填 `hostMappingsRef/tsrg2Era` + 新表 `modClassToMojmap`
   （TSRG1: SRG→mojmap；TSRG2: 恒等），支撑 mojmap 阶段 owner/desc 翻译。
6. **运行时描述符桥 `mapDescRuntime`**：desc 内部名（Lnet/minecraft/...;）经 classMap 译为宿主
   obf，供加载期/反射路径调用。
7. asmRemapper 委托 resolveMethod/resolveField（保持 Remapper 语义：未解析返回原名）。
8. 数据源勘验：findTsrg 候选（mcp_config_<v>.zip / forge_tsrg_<v>.tsrg / joined_<v>.tsrg）与
   prepare_assets.py 产出命名一致，路径无缺陷（本沙箱无 mappings 资产可实测，如实标注）。

## 验证
- 编译（任务命令）：`javac -encoding UTF-8 -cp "lib/*" -sourcepath src -d /tmp/r1a6
  src/nexus/translate/ForgeSrgRemapper.java` → exit 0。
- 下游兼容编译：TranslationEngine/TinyRemapperIntegration/ProguardMappings/
  ObfuscationReflectionHelper/NexusKernel 全部 exit 0（公共 API 兼容，既有字段/方法签名未动）。
- 合成语料端到端（TSRG1+TSRG2 双链，/tmp 隔离）：41/41 断言 PASS——含 NSME 形态
  （host-desc 变体经 TranslationEngine 现有 raw 读取路径命中）、NSFE 形态、名称级兜底、
  mojmap 阶段、miss 三元组日志、链缓存复用/区分、remapClass 端到端（owner/name/desc 三键齐换）。
  测试文件运行后已清理，不入库。

## REQUESTS（非本人领地）
1. **TranslationEngine.NamespaceRemapper（R1-5/SA-1.1）**：将 `srg.methodGlobalKeys.get(name+desc)`
   / `srg.fieldGlobalKeys.get(name+desc)` 替换为 `srg.resolveMethod(owner,name,desc)` /
   `srg.resolveField(owner,name,desc)`（null→保留原名）——可额外获得名称级兜底（desc 缺失字段，
   如 f_256750_）+ mojmap 阶段 + miss 日志；字段描述符可走 `srg.mapDescRuntime(desc)`。
2. **资产脚本**：补宿主版 mcp_config zip（现仅 mod 侧 1.16.5/1.19.2/1.20.1）以支撑跨版本
   SRG-id 桥（T3-O 遗留边界 2：stepOn 签名形变类）。
3. **ObfuscationReflectionHelper（net.minecraftforge.fml.common，SA-1.1 领地）**：findField/
   methodExists 未接 SRG 链（docstring 声称按链查询，实现为纯反射）——建议经
   TranslationSession.srgChain().resolveField/resolveMethod 回退 SRG 名再抛真实异常。
