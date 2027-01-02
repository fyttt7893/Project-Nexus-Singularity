# Round 3 — Agent 15 (SA-3.15) 门禁巡检与漂移修复

- Task ID: R3-15
- STATUS: DONE

## 任务清单与结果
1. ✅ 门禁全量巡检（首跑 + 末段终跑两次，含 gate5 加固后回归）
2. ✅ FAIL 项处置：本轮 0 FAIL，无 src 小违例可修项
3. ✅ verify_docs missing=0（checked=160，无在途漂移；R2-15 REQUESTS-1 文档回填已闭环）
4. ✅ 门禁扩展评估（[4/7] 豁免边界 / [5/7] 分片覆盖），[5/7] 小幅加固已实施
5. ✅ R2-15 三源合并混淆名表回归复核：通过

## 门禁结果表（末段终跑，bash scripts/code_review.sh，exit 0）
| # | 门禁 | 结果 | 详情 |
|---|------|------|------|
| 1/7 | 空壳检测 | PASS | 六类发现全 0 |
| 2/7 | TODO 检测 | PASS | 命中 0（注释感知） |
| 3/7 | AST 空方法体 | PASS | 三类全 0；ast_report.json 契约一致（files=7718） |
| 4/7 | ASM 手写注入 | PASS | 豁免 生成 1 + mod 改写器 4；WARN 4 条全部 R2-15 复核 OK（0 待复核） |
| 5/7 | Mixin 目标可见性 | PASS | 14 目标可解析（mojmap=3/混淆表=10/src=1）；5 mixins.json 双向完备；插件门控齐备 |
| 6/7 | 文档一致性 | PASS | missing=0（checked=160） |
| 7/7 | 覆盖率 | PASS | 100.000%、empty=0（total=29213/7718 files；state 1426 + traced 25123 + handwritten 2664） |
| 附加8 | 终清 | PASS | files=0 |
| 附加9 | 继承图 | PASS | 2196 类自洽无环（gaps=2584 仅统计） |
| 终态 | **CODE REVIEW: PASS 7/7（附加 [8]/[9] PASS）** | exit 0 | |

两次快照（巡检首跑/末段终跑）结果一致，未观测到并行在途漂移。

## 门禁扩展评估
### [4/7] /tmp 生成器豁免边界 vs dist/fixtures 生成桩 —— 无误报风险
- 读实现确认：gate4 **无任何路径式豁免**（不存在 "/tmp 豁免"）；豁免全部是结构性的
  （E1 纯 ClassWriter 无 ClassReader；E2 改写器无 MC/混淆目标证据 R3）。
- 扫描面硬编码 `src/nexus/** + src/org/**` 的 .java：/tmp 生成器（含 /tmp/g4test）、
  tools/StubGenerator.java（dist/fixtures 生成器本体）、dist/fixtures/*.jar（编译产物）、
  根 fixtures/src/**（含 net/minecraft 桩）均**天然不在扫描范围** → 不会误报。
- 残余边界（与 R2-15 记录一致）：若生成桩 .java 未来被拷入 src/nexus|org，生成面含
  MC 字面仅落 W2 WARN 人工复核，非静默放行——可接受，无需改动。

### [5/7] 新分片配置双向完备覆盖 —— 已覆盖，并小幅加固
- 实现原为 `os.listdir(resources/)`——5 分片（nexus.mixins.json、nexus-presence、
  nexus-title-mojmap、nexus-title-obf、nexus-server-obf）全在根层，14/14 注册
  双向完备（实测 @Mixin 类 14 个 = 注册条目 14 个，0 死项 0 重复；mojmap/obf 目标
  均由带 plugin 的配置承载）。
- **已实施加固（R3-15，scripts/code_review.sh 名下）**：
  1. `os.listdir` → `os.walk` 递归收集 resources/**/*.mixins.json（当前行为不变，
     未来分片落子目录不再漏扫——原实现漏扫时其 @Mixin 会误报"未注册"）；
  2. 重复注册诊断修正：同文件内重复（原输出 "a.json 与 a.json" 自指）改报
     "同文件内重复注册"。
- 加固后全量回归：7/7 + [8]/[9] 全绿（见上表），bash -n 语法校验通过。

## R2-15 三源合并混淆名表回归复核 —— 通过
- S1：resources/nexus/obf/{titlescreen,dedicatedserver}.properties *.target 实测
  = {acx,ama,aoc,apn,doy,eeb,fdg,fhk,fof,zg} 共 10 名，与 R2-15 归档一致；
- S2：DedicatedServerMappings/TitleScreenMappings 读取面声明的 2 个 properties
  均存在（回读目标表无缺位）；
- S3：兜底硬编码 10 名仍在（synthetic 树实测生效）；
- 正则精确性：OBF_LIT "fof"/"fof$1"/"path/to/fof"/"foof" 仅命中 "fof"；OBF_DESC
  "(Lzg;)V" 命中 zg；
- 合成树 /tmp/g4test 重放 gate4：3 个 bad 文件（ObfViolator/Violator/BadRewriter）
  FAIL、ok 文件豁免——检测/豁免判定无回归；
- 4 条 WARN 复核标记（W?-OK）输出行全部有效。

## 变更文件
- scripts/code_review.sh（唯一变更，R3-15 名下）：gate5 V2 递归收集 + 重复注册诊断修正。
- 无 src 修复（本轮 0 FAIL、0 小违例——无可修项）。

## REQUESTS
1. [主代理] 无阻断项：门禁 7/7 + 附加 [8]/[9] 全绿，verify_docs missing=0（R2-15
   REQUESTS-1 的文档指标回填已由文档归属方落地闭环，本轮确认）。
2. [信息/门禁维护] gate5 已小幅加固（resources 递归收集 + 同文件重复注册诊断），
   行为对当前 5 分片完全不变（终跑全绿验证）；后续若新增分片请置于 resources/
   任意层级均可被覆盖。
3. [信息/weaver] [4/7] 评估结论：dist/fixtures 生成桩与 /tmp 生成器零误报风险
   （无路径豁免，扫描面仅 src/nexus+src/org）；已知残留边界同 R2-15 记录——
   "斜杠整串字面 + 手动 getResource 读宿主 MC 字节再改写"形态仍仅 WARN，出现时人工升级。
