# NexusLoader V9.1 主代理进度（MAIN）

## 里程碑战况（本会话，全部已推送 GitHub）
| 提交 | 内容 |
|------|------|
| af659d1 | 波次2：12 并行子代理重建（行为级工具链/F3 GUI/版本检测/V4-07/UOE消灭/门禁/双端Harness/资产1.4GB） |
| f584ae6 | **全量行为级面重建完成**：7433文件/28642成员/100%覆盖/0空壳/CODE REVIEW 5:5/BUILD OK/SELFTEST ALL PASS |
| 9e044d6 | **五宿主双端验证**：全部 HOST_OK，BASE-VERSION 五宿主精确命中（1.16.5/1.18.2/1.20.4/1.21.1/24w06a） |

## 关键根因修复清单（本会话实证）
1. PREEXISTING 污染（existsInSrc 按外层实际内容判定）→ $伴生类恢复生成
2. 阴影命名空间过滤（shadow/|shaded/|ca/spottedleaf/）→ skinsrestorer/geyser/moonrise 污染根除
3. 混淆视图过滤（Laa; 无斜杠类型）
4. 连字符包名规范化（packetevents-impl）
5. pass 8→32（深链截断）、嵌套类第三形态（域外外层点分 Map.Entry）
6. **字面量保留**（isValid 事故：return true 被语义默认值翻转为 false → Mixin 拒启）——268 手写文件按 af659d1 还原后以保留规则重升级
7. fluent setter（非 void setX → return this）
8. adventure 真品化（坏 key jar 是 examination 投毒）+ legacy/logger/examination 真依赖
9. .gitignore 锚定（未锚定 versions/ 吞了 geyser registry/mappings/versions）
10. dual_end stage 缺 dist/ 软链 → 全量 CNFE 根除
11. 门禁2注释感知化（SSSXXX/func_XXXX/历史UOE记述）

## 当前失败面（下一迭代主攻，55/80 BOTH_FAIL）
家族分布（aggregate_dual_failures.py，报告在 results/dual_end/work/*/nexus-report.json）：
1. **VerifyError 桥接桩缺继承链**（主攻）：StubGenerator 不 emit extends/implements
   → mod 子类校验失败（EntityXPOrbBig not assignable to Entity @1.16.5 实证）。
   修复方向：从宿主 jar 类层次（ClassReader 读 superName）或 legacy-stubs/ProGuard
   mappings 提取真实 MC 继承链 → 生成面 emit extends/implements（注意接口/类形态
   一致性：implements 进 forcedInterface，extends 需 superRefs map）。
2. CNFE-forge旧API：$-伴生未生成（ForgeChunkManager$LoadingValidationCallback）——
   语料引用面深度不足，同 superRefs 修复可部分覆盖
3. NoSuchMethodError：语料未覆盖方法（ichunutil Logger.createLogger）——
   考虑运行时动态兜底或语料扩充
4. InvocationTargetException：Morph 构造链（待 VerifyError 修复后重评）

## 重放管线（沙箱回收后按序执行）
```bash
cd /home/z/my-project/nexus-baseline
# 1) 基线构建（JDK 已在 tools/jdk21 恢复；若回收，见 scripts/auto_recovery_check.sh）
JDK=/home/z/my-project/tools/jdk21 bash scripts/build.sh   # 含 [0/8] 审查门禁
java -jar dist/nexus-loader.jar --selftest                 # 期望 final: ALL PASS
# 2) 表面再生成（语料变化时）：
javac -cp lib/asm.jar:lib/asm-tree.jar:lib/asm-commons.jar -d /tmp/sg tools/StubGenerator.java
java -cp /tmp/sg:lib/asm.jar:lib/asm-tree.jar:lib/asm-commons.jar StubGenerator data/components dist/fixtures
python3 tools/behavior_upgrader.py --src src
python3 tools/ast_analyzer.py src && python3 tools/stub_eraser.py && python3 tools/ast_analyzer.py src
# 3) 资产：bash scripts/fetch_deps_and_assets.sh（幂等）
# 4) 多宿主双端：bash scripts/dual_end_test_runner.sh --hosts 1.16.5,1.18.2,1.20.4,1.21.1,24w06a
# 5) 家族聚合：python3 ~/scripts/aggregate_dual_failures.py .
# 6) 整合包：bash scripts/modpack_test_runner.sh（3/16 可得；13 CurseForge 独占）
```

## 资产状态
- 五宿主 server jar SHA1-OK；client-1.20.4.jar OK；75 模组 + 60 插件语料 + mappings 22 件
- 磁盘警戒：rootfs 91%——work/ 已忽略+清理；/tmp 定期清
- dropin jar 哈希已随提取漂移校正（16 清单）

## 待办（按优先级）
1. VerifyError 家族（superRefs 继承链注入 StubGenerator）→ 重生成 + 重跑双端
2. 每修复一轮：commit+push + 家族聚合对照
3. modpacks 13 个 CurseForge 独占的替代源探索
4. 1024/1024 全槽 FUNCTIONAL_VERIFIED 验收（当前 80 槽双端 + 16×64 混沌矩阵待铺）

## T3 迭代（VerifyError 继承链攻坚，2026-12-31）
- 环境：git 干净 @de0c846，磁盘已清理（/tmp 释放 4.1G），df 报告为 overlayfs 误报
- 靶谱：80 槽 55 BOTH_FAIL，主因 VerifyError（EntityXPOrbBig not assignable to Entity——ExperienceOrbEntity 桩缺 extends Entity）
- 根因：StubGenerator.generate() L507 emit "public class X {" 从不带继承链
- 证据规模：123774 语料类 / 144 jar；64 类直接 extends 桩域 + 32047 extends 语料内类（间接链）+ 1418 BRIDGE iface + 946 GEN iface
- 方案：T3-A（opus）数据流约束提取（ASM Analyzer 传播引用类型）+ 链式求解（classNeeds 上推合并 + SCC 去环）+ 生成面 emit extends/implements + 方法/字段/构造器冲突消解
- 派发：T3-A..O 共 13 并行子代理（A 核心继承链；B 配置行为化；C/D 生态基线；E Meta 行为化；F GUI 回归；G 版本自测；H 历史加载器；I 审查门禁；L DropIn；M Mixin；N 运行时证据提取器；O TSRG2）
- 主代理独占：全量重生成 + build + 双端真测 + commit/push

## T3 继承链落地战果（2026-12-31 16:43，f50d582 → 双端重跑）
- 继承链注入 2180 类（7 类深层个案自动回退）；三真值约束全命中
- BOTH_FAIL: 55 → 45；DUAL_OK: 25 → 30；五宿主 HOST_OK + BASE-VERSION 全准
- 家族变化：NCNFE 24→0（根除）；ICCE 1→0；Clumps 全五宿主修复（VE 主靶根除）；SRParasites 全五宿主修复
- 新暴露：NSME 11→15、NSFE 1→5、ITE 16→22、VE 2→3（继承链通过后 mod 走深撞 SRG 成员映射/跨版本形变层）
- 下一迭代：T3-P SRG 成员映射运行时生效链路（T3-O 静态修复已入库但运行时 TranslationEngine 集成待查）+ ITE 根因再细分
