# Round 3 Agent 5 (SA-3.5) — R3-5 真实模组 NSME 主线攻坚（component_pool 静态分析 + 桥接扩展）

- STATUS: DONE
- 交付物：`src/nexus/translate/nsme/SrgGapReport.java`（缺口检测器 + 15 项单元自检 PASS；javac 全 nsme 包编译通过）
- 扫描器与数据（/tmp，会话内）：`r3_5_scan.py`（纯 python 常量池解析器，含 jarjar 内嵌 jar）、`r3_5_refs.tsv`（47,556 条 SRG + 8,629 条 intermediary 成员引用 owner/name/desc）、`r3_5_matrix.json` / `r3_5_gaps.tsv`（缺口矩阵/明细）

## 1. 扫描结论（component_pool 66 jar + heavy_pool 8 jar，244MB+）

**引用 SRG 成员名（func_\d+_/field_\d+_（TSRG1）/m_\d+_/f_\d+_（TSRG2））的 jar：23 个；引用 intermediary（class_/method_/field_）的 jar：19 个；两者皆无（bukkit/neoforge-mojmap/无 MC 引用）：31 个。**

Top20 jar by SRG 引用频次（常量池 member ref 计数；declared=模组自有 SRG 形 override）：

| jar | 目标版 | classes | srgRefs | srgIds | declared |
|---|---|---|---|---|---|
| create-1.20.1-6.0.8.jar | 1.20.1 | 3888 | 29055 | 3977 | 2538 |
| create-1.18.2-0.5.1.i.jar | 1.18.2 | 2915 | 24596 | 3627 | 2178 |
| Botania-1.20.1-457-FORGE.jar | 1.20.1 | 1372 | 13763 | 3034 | 1511 |
| ImmersiveEngineering-1.20.1-10.2.0-183.jar | 1.20.1 | 1768 | 10682 | 2082 | 1347 |
| Quark-4.0-462.jar | 1.20.1 | 936 | 9729 | 2781 | 1118 |
| Mekanism-1.20.1-10.4.16.80.jar | 1.20.1 | 3141 | 7824 | 1856 | 1054 |
| appliedenergistics2-forge-15.4.12.jar | 1.20.1 | 1875 | 7764 | 1985 | 863 |
| FarmersDelight-1.20.1-1.3.4.jar | 1.20.1 | 399 | 3701 | 1656 | 541 |
| jei-1.20.1-forge-15.75.0.244.jar | 1.20.1 | 3669 | 1986 | 734 | 54 |
| collective-1.20.1-9.8.jar | 1.20.1(fabric!) | 590 | 1635 | 853 | 128 |
| Jade-1.20.1-Forge-11.13.4.jar | 1.20.1 | 242 | 1401 | 694 | 65 |
| waystones-forge-1.20.1-14.1.21.jar | 1.20.1 | 189 | 1132 | 506 | 152 |
| balm-forge-1.20.1-7.3.44.jar | 1.20.1 | 431 | 434 | 251 | 75 |
| ironchest-1.20.1-14.4.4.jar | 1.20.1 | 93 | 387 | 277 | 93 |
| Morph-1.16.5-10.2.1.jar | 1.16.5 | 150 | 201 | 101 | 20 |
| SRParasites-1.12.2v1.9.21.jar | 1.12.2 | 868 | 106 | 12 | 65 |
| spark-1.10.58-forge.jar | 1.20.4(清单) | 1306 | 68 | 56 | 0 |
| spark-1.10.37-forge.jar | 1.19.2(清单) | 1212 | 67 | 55 | 0 |
| Clumps-forge-1.20.1-12.0.0.4.jar | 1.20.1 | 15 | 29 | 28 | 7 |
| Morph-1.12.2-7.2.1.jar | 1.12.2 | 56 | 38 | 5 | 1 |

Top SRG id 频次（跨 jar）：m_41619_(1321)、m_8055_(1236)、m_61143_(1165)、f_46443_(1092)、m_91087_(1040)、m_60734_(1033)、m_41720_(924)、m_123341_/m_123343_(853)、m_123342_(839)、m_49966_(831)、f_41583_(782)、m_61124_(740)、m_7702_(736)、m_122434_(643)、m_9236_(632)、f_82480/79/81_(631/629/628)、m_58899_(614)。
intermediary Top：method_10263/10260(153)、method_10264(117)、method_8320(93)、method_43470(85)…（fabric 19 jar 全量见 /tmp/r3_5_agg.json）。
1.16.5 桥接实证：fabric-carpet 1.16.5 intermediary 字段名 = SRG 去 尾下划线（field_6173↔field_6173_，同一 obf 成员）——TSRG1 时代两命名空间 id 同源。

## 2. 缺口矩阵（host=1.21.1 server 映射；链数据源 = findTsrg 实测：仅 mcp_config_{1.16.5,1.19.2,1.20.1} + V_client_mappings + host V_server_mappings）

产线语义（NexusKernel 759-783：仅 FORGE 生态 + sidecar modVersion<1.20.2 才建/挂链；sidecar 版本以 round_v3/v4 清单为准）：

| jar | ver | 链 | refs | 解析率 | NO_TSRG | ID_ABS | MOD_PG | HOST_CLS | HOST_MEM | RSLV_FORM | FAB_COLD |
|---|---|---|---|---|---|---|---|---|---|---|---|
| create-1.18.2 | 1.18.2 | NONE | 8059 | (64.8%@1.19.2 诊断) | 8059 | — | — | — | — | — | — |
| SRParasites | 1.12.2 | NONE | 108 | — | 108 | | | | | | |
| PortalGun-1.12.2/1.10.2 | 1.12.2/1.10.2 | NONE | 17 | — | 17 | | | | | | |
| Morph-1.12.2 | 1.12.2 | NONE | 11 | — | 11 | | | | | | |
| spark-1.10.58-forge | 1.20.4 | NONE | 61 | — | 61（srgEra=false，链永不建） | | | | | | |
| collective-1.20.1 | 1.20 | NONE | 1140 | (67.0%@1.20.1 诊断) | | | | | | | 1140 |
| Botania-1.20.1 | 1.20.1 | 1.20.1 | 5816 | 77.3% | | 0 | 13 | 672 | 622 | 16 | |
| create-1.20.1 | 1.20.1 | 1.20.1 | 9100 | 70.6% | | 0 | 28 | | | | |
| Mekanism-1.20.1 | 1.20.1 | 1.20.1 | 4024 | 54.6% | | 0 | 11 | | | | |
| IE/AE2/Quark/FD/Jade/jei/balm/waystones/ironchest/Clumps×2 | 1.20.1 | 1.20.1 | 12879 | 52-80% | | 0 | 41 | | | | |
| spark-1.10.37-forge | 1.19.2 | 1.19.2 | 60 | 86.7% | | | | | | | |
| Clumps-6.0.0.28/Morph-1.16.5 | 1.16.5 | 1.16.5 | 164 | 15-25% | | | | （client 重 jar） | | | |

**成因总量（产线链 38,160 ref 中）**：NO_TSRG_FOR_MOD_VERSION 8256（create-1.18.2 占 8059；1.12.2 系 147；spark-1.20.4 61）｜HOST_CLASS_ABSENT 8377（专用服无 client-only 类——mod 客户端路径，服务端不触达，预期缺口）｜**HOST_MEMBER_MISS 3125（跨版成员更名/移除——NSME 主线可行动面；Top owner：ItemStack 187、RecipeProvider 60、FriendlyByteBuf 57、EnchantmentHelper/Enchantments 82、LivingEntity 42）**｜FABRIC_ECO_SRG_COLD 1140（collective）｜RESOLVER_FORM_MISS 114｜MOD_PROGUARD_MISS 78。ID_ABSENT_FROM_TSRG 在产线链上为 0（正确版本链全含 id）。

**Top10 可行动缺口**（owner/name/desc 全明细 /tmp/r3_5_gaps.tsv）：Botania 的 ItemStack m_41783_/m_41784_（getTag 系，1.20.5 起移除→组件化，12-15 次）、m_41712_/m_41751_/m_41739_、FriendlyByteBuf m_130055_/m_130267_、NbtUtils m_129239_、TagKey f_203868_（见 R-2）。

## 3. 缺口根因（两类，均已用 SrgGapReport 逐级定位）

**R-1 数据源缺口（REQUESTS 下载，不臆造）**：1.18.2/1.19.3/1.12.2/1.10.2 无 mcp_config joined.tsrg + 对应 client.txt。create-1.18.2 全量 8059 条 SRG 引用裸奔（诊断面 1.19.2 链可解 64.8%——TSRG2 id 跨版共享，但产线链语义下为 0）。

**R-2 解析链 bug（新发现，SrgGapReport 已可检测/自测）**：
1. **TSRG2 record 组件访问器 = f_ 前缀方法名**：Forge SRG 运行时把 record accessor 方法命名为组件 id（Botania `INVOKEVIRTUAL TagKey.f_203868_()`，实证 tsrg 行 19422-19430：只有字段行 `b f_203868_`，无方法行）。ForgeSrgRemapper 方法行守卫（func_/m_ only）永不入键 → 114 条 RESOLVER_FORM_MISS（TagKey.f_203868_/f_203867_、DimensionType.f_63857_/f_63858_、StructureTemplate$StructureBlockInfo.f_74677_/75/76 等）。**修复方向（主代理）**：方法 ref + 严格 f_ 名 + tsrg 字段行命中 → mojmap 组件名 → 宿主 record 字段 obf 名即 accessor 方法名（1.21.1 TagKey.location→b，memberKey(owner, component, "") 取值用作方法名）。
2. **FABRIC 生态 multiloader jar 的 SRG 引用冷桥**：collective-1.20.1（fabric.mod.json 优先于 mods.toml 被 EcosystemDetector 判 FABRIC）含 1140 条 TSRG2 形 SRG 引用；NexusKernel 仅给 FORGE 生态挂 srgChain → TranslationEngine.NamespaceRemapper 的 SRG 回退（session.srgChain()）与 NsmeBridgeSrgMember 全冷。**修复方向**：fabricLike 分支检测 SRG 形引用（a.minecraftRefs 或本扫描面）时同样 remapForgeSrgForHost + attachSrgChain。
3. MOD_PROGUARD_MISS 78 条：tsrg id 在位但 mod 版 client.txt 逆索引缺键（create 28：mod 自有 Screen 子类 override m_7222_ getFocused——继承类定位差一跳；IE 14、Botania 13、Mekanism 11）——resolveViaMojmap 阶段对 mod-owner 引用零兜底，需宿主侧按 tsrg owner 类反查（桥接面）。

## 4. 验证

- `javac -cp build/classes:lib/* src/nexus/translate/nsme/*.java` 全包编译通过（零警告级依赖，未改任何既有文件）。
- `SrgGapReport --selftest`：**PASS（15 checks）**（TSRG1/TSRG2 双时代合成链：正常解析/六类成因/链选择/fabric 冷桥/严格形态）。
- 全池实跑：23 SRG jar × 3 链 → 矩阵 + gaps TSV 落盘（/tmp/r3_5_matrix.json、/tmp/r3_5_gaps.tsv）。

## REQUESTS

1. **数据源（高优）**：下载 mcp_config 1.18.2（de.oceanlabs.mcp:mcp_config:1.18.2 zip，maven.minecraftforge.net，取 config/joined.tsrg）+ `1.18.2_client_mappings.txt`（Mojang 官方，已有 ✅）——补 create-1.18.2 的 8059 条 SRG 引用链；如需 1.12.2 链（heavy_pool Morph/PortalGun/SRParasites 147 条）：MCPConfig 1.12.2 joined.tsrg + MCP 9.42 CSV（历史格式不同，tsrg 不可直接复用——建议单列评估）。
2. **桥接扩展（R-2.1，主代理接 ForgeSrgRemapper/桥——均本代理禁改）**：NsmeBridgeSrgMember 增加 L4 record-accessor 解析（f_ 方法名→组件名→宿主字段 obf 名；自测数据形态见 SrgGapReport.selfTest ⑥+注释）。检测面已就绪：`SrgGapReport.diagnose()` 返回 RESOLVER_FORM_MISS 即此。
3. **接线（R-2.2）**：NexusKernel fabricLike 分支对含 SRG 形引用 jar 挂 SRG 链（collective 类 multiloader jar 1140 条；检测面：FABRIC_ECO_SRG_COLD）。
4. **HOST_MEMBER_MISS 适配面**（3125 条，跨版语义变更非重命名）：ItemStack.getTag 系（1.20.5+ DataComponents 适配器）、FriendlyByteBuf ItemStack 编解码——建议进 LegacyApiBridge/NxAdapters 适配清单（明细 /tmp/r3_5_gaps.tsv）。
5. /tmp/r3_5_refs.tsv 等扫描产物为会话级；如需留存请主代理归档至 fixtures/。
