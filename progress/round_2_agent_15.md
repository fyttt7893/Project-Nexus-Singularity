# Round 2 Agent SA-2.15 (Task R2-15) — code_review WARN 复核归档 + 门禁鲁棒性

STATUS: DONE

## 目标
1. 逐条复核门禁 4 的 4 条 WARN，确认豁免形态，code_review.sh WARN 输出行加注复核标记，证据归档。
2. 门禁 4 混淆名表扩展（含 DedicatedServerMappings 目标表）+ obf 名正则精确匹配。
3. 跑完整 code_review.sh 记录 Round-2 基线（如实记录归属）。

## 工作日志
- [复核] 四条 WARN 逐条读源码核实（见归档表）——全部确认豁免形态。
- [修改] scripts/code_review.sh（R2-15 名下唯一变更文件）：
  1. WARN 输出行注入复核标记：WARN_REVIEWED 表（4 条，绑定期望形态 W1/W2 前缀——
     文件偏离复核形态时标记自动失效，回归"待人工判定"）；PASS 终态行改为
     "WARN %d 条（%d 条 R2-15 复核 OK，%d 条待复核）"。
  2. 混淆名表三源合并：S1 resources/nexus/obf/*.properties *.target（复核确认
     现有 glob 已同时覆盖 titlescreen fof/doy/eeb/fdg/fhk + dedicatedserver
     zg/acx/ama/apn/aoc，实测表=10 名）；S2 新增映射读取面回读——按
     src/nexus/mixin/**/*Mappings.java（DedicatedServerMappings/TitleScreenMappings）
     的 getResourceAsStream("/nexus/obf/*.properties") 声明回读目标表（目录改名/
     搬迁不缺位）；S3 兜底硬编码十目标（obf 目录全缺时实测仍检出 fof/Lzg;）。
  3. obf 名正则精确化：STR_LIT → OBF_LIT `"([A-Za-z0-9][A-Za-z0-9_$]{0,19})"`
     （首字符字母/数字形态，整串精确等值集合判定）；新增 OBF_DESC 描述符内嵌
     形态 "L<obf>;" 检测（合成用例 BadRewriter "(Lzg;)V" 实测 FAIL）。
- [测试] 合成用例（/tmp/g4test，沿用 R1-15 用例树）：obf 字面 "fof" FAIL、
  "Lzg;" FAIL；"fof$1"/"path/to/fof"/"foof" 零误报；@Mixin targets="fof" 行跳过
  （生成面豁免）；真实仓库表实测 = {acx,ama,aoc,apn,doy,eeb,fdg,fhk,fof,zg}。
- [基线] 完整 code_review.sh 见下表；总耗时 13.7s。

## WARN 复核归档表（R2-15，证据 = 类名 + 输出目标）
| 文件 | WARN | 标记 | 复核结论（输出目标） |
|------|------|------|----------------------|
| src/nexus/translate/LegacySurface.java | W2 生成面 | W2-OK 生成面复核 | 纯 ClassWriter(0) 无 ClassReader；输出目标 = 1.16.5 Material 旧版桩（44 官方枚举常量）注入 mod 隔离舱（NexusClassLoader.defineGenerated，NexusKernel.java:732）；MC 字面 = 生成类自身名，宿主 MC 字节零接触 |
| src/nexus/translate/TranslationEngine.java | W1 改写面 | W1-OK 改写面复核 | ClassReader+LoaderAwareClassWriter 改写对象 = 隔离舱 mod jar 字节（NexusClassLoader.java:289 defineClass 前置，豁免 E2）；MC 斜杠字面 = 配方匹配模式 + LEGACY_PROVIDED 清单（舱内提供的旧版面，不参与重映射），非宿主字节目标 |
| src/nexus/gui/TitleScreenHook.java | W2 生成面 | W2-OK 生成面复核 | 纯 ClassWriter(0)；输出目标 = 自有新类 nexus/gui/NexusOnPressImpl$<hash>（MethodHandles.defineClass，跨包实现签名接口）；MC 点名字面 = mojmap 反射兜底目标（Class.forName），非字节改写目标 |
| src/nexus/load/LegacyRedirectTable.java | W2 生成面 | W2-OK 生成面复核 | 纯 ClassWriter 桩生成（stubBytes 家族）；输出目标 = cpw/mods/fml.*、BaseMod 等旧 mod API 桩；net.minecraft.src.* 字面仅识别记账——installInto 对 net/minecraft/ 前缀显式 skip（:629，net.minecraft.* 永不生成） |

## Round-2 基线快照（bash scripts/code_review.sh，2025-xx-xx，13.7s）
| # | 门禁 | 结果 | 详情 |
|---|------|------|------|
| 1/7 | 空壳检测 | PASS | 六类发现全 0 |
| 2/7 | TODO 检测 | PASS | 命中 0（R1 的 STUB/UOE 命中已被并行代理修复） |
| 3/7 | AST 空方法体 | PASS | 三类全 0，ast_report.json 契约一致（files=7712） |
| 4/7 | ASM 手写注入 | **PASS** | 0 违例；豁免 生成 1 + mod 改写器 4；WARN 4 条（4 条 R2-15 复核 OK，0 待复核——输出行已带 W?-OK 标记） |
| 5/7 | Mixin 目标可见性 | PASS | 14 目标全可解析（mojmap=3/混淆表=10/src=1）；5 mixins.json 双向完备 |
| 6/7 | 文档一致性 | **FAIL** | missing=5：ANALYSIS_REPORT.md:193 + DOCUMENTATION.md:249 指标滞后（files.scanned 7711→7712、methods.total 28817→28840、handwritten 2302→2325）——Round-2 并行在途 src 变更后文档数字未回填，非引用断链；归属文档回填代理，本代理禁改 |
| 7/7 | 覆盖率 | PASS | 100.000%，empty=0，六类全 0 |
| 附加8 | 终清 | PASS | files=0 |
| 附加9 | 继承图 | PASS | 2196 类自洽无环（gaps=2584 只统计） |
| 终态 | CODE REVIEW: FAIL（exit 1） | | 唯一 FAIL=门禁 6 文档指标滞后（见 REQUESTS-1） |

注：预期 7/7 PASS 未达成，唯一缺口是门禁 6 的两份文档 5 个数字（ANALYSIS_REPORT.md:193 /
DOCUMENTATION.md:249——文档领地，非本代理名下文件，按纪律不修只报）。

## REQUESTS
1. [文档回填代理/主代理] ANALYSIS_REPORT.md:193 与 DOCUMENTATION.md:249 五处终态指标回填：
   files.scanned 7711→7712、methods.total 28817→28840、methods.handwritten 2302→2325
   （Round-2 并行 src 落定后统一回填——本次基线 missing=5 全部由此产生；回填后
   code_review.sh 应达 "PASS 7/7"）。
2. [主代理] 门禁 4 的 4 条 WARN 已完成复核归档（W?-OK 标记已入输出行 + 本表证据），
   后续 WARN 若偏离复核形态会自动显示"回归待人工判定"，请以标记失效为升级信号。
3. [weaver/后续] 若未来出现"斜杠整串字面 + 手动 getResource 读宿主 MC 字节再改写"
   形态（已知边界，见 gate4 注释），请人工升级为 FAIL 判定；当前代码库无此形态。
