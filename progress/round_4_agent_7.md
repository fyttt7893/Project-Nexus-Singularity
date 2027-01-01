# Round 4 Agent 7 (SA-4.7) — R4-7 HOST_MEMBER_MISS 跨版语义成员适配（R3-5 REQUEST #4）

- STATUS: DONE
- 交付物：`src/nexus/translate/nsme/HostMemberAdapter.java`（新建，仅此一个名下文件；未动 ForgeSrgRemapper/TranslationEngine/NexusKernel）
- 数据面：直接复用 R3-5 会话产物 `/tmp/r3_5_gaps.tsv`（3651 行 HOST_MEMBER_MISS 明细，host=1.21.1）聚合取 top20；未重跑 SrgGapReport（其 diagnose API/矩阵即该文件来源）。

## 1. Top20 分类（合计 1580/3125 refs = 50.6%；(a) 2 / (b) 18 / (c) 0）

证据列 = 1.16.5 obf（client.txt 正向名命中）/ 1.20.1 名+obf（mcp_config_1.20.1 joined.tsrg TSRG2 id → client.txt 逆索引）/ 1.21.1 宿主后继 obf（server_mappings）。javap 实证（versions 内嵌 server-1.21.1.jar）：CompoundTag(ub) implements Tag(uy)；Container(bqk) 仅 extends Clearable(bqi)、**不**实现 RecipeInput(czc)；ItemStack(cuq) implements DataComponentGetter(kl)。

| # | srg id | mod 1.20.1 成员 | refs | 分类 | 宿主 1.21.1 后继/桥 | 证据链 |
|---|--------|----------------|------|------|---------------------|--------|
| 1 | m_41783_ | ItemStack.getTag()→Tag | 195 | (b) NBT→components | get(CUSTOM_DATA).copy()（kl.a(kp)） | 1.16.5 getTag@o；1.20.1→v；宿主无 |
| 2 | m_41784_ | getOrCreateTag | 174 | (b) | getOrDefault(CUSTOM_DATA,EMPTY)+set 回写 | @p；→w；无 |
| 3 | m_41712_ | of(CompoundTag) | 154 | (b) Provider 参数化 | parseOptional(Provider,CompoundTag)→a | @a；→a；→a |
| 4 | m_41782_ | hasTag()Z | 137 | (b) | has(CUSTOM_DATA)（kl.b(kp)） | @n；→?；无 |
| 5 | m_129239_ | NbtUtils.readBlockPos(CompoundTag)BlockPos | 121 | (b) 签名+返回型 | readBlockPos(CompoundTag,String)Optional→a | @b；→b；仅 2 参 |
| 6 | m_41751_ | setTag(CompoundTag)V | 92 | (b) | set(CUSTOM_DATA, CustomData.of) | @c；→c；无 |
| 7 | m_130055_ | FriendlyByteBuf.writeItem | 77 | (b) 网络编解码迁移 | ItemStack.STREAM_CODEC(→i).encode | @a；→a；buf 0 命中 |
| 8 | m_130267_ | FriendlyByteBuf.readItem | 68 | (b) | STREAM_CODEC.decode | @n；→r；无 |
| 9 | m_41739_ | save(CompoundTag)CompoundTag | 67 | (b) Provider | save(Provider,Tag)→b / saveOptional | @b；→b；→b |
| 10 | m_130703_ | Component$Serializer.toJson | 56 | (b) Provider | toJson(Component,Provider)→a | @a；→a；仅 2 参 |
| 11 | m_130079_ | writeNbt(CompoundTag) | 54 | **(a) DESC_WIDEN** | writeNbt(Tag)→a（唯一同返后继） | @a；→a；→a；javap ub impl uy |
| 12 | m_41788_ | hasCustomHoverName()Z | 49 | (b) | has(CUSTOM_NAME) | @t；同名；无 |
| 13 | m_44015_ | RecipeManager.getRecipeFor(…,Container,…) | 46 | (b) 参数类型重置 | getRecipeFor(…,RecipeInput,…)→a + 合成 shim | 1.16.5 无此 API；→a；→a；javap bqk⊄czc |
| 14 | m_150942_ | isSameItemSameTags | 45 | **(a) RENAME** | isSameItemSameComponents→c（唯一同形） | 1.16.5 无此 API；→同名；→c |
| 15 | m_135372_ | SynchedEntityData.define | 45 | (b) owner 移位 | $Builder.define→a（receiver 换 builder） | @a；同名；Builder |
| 16 | m_130701_ | Component$Serializer.fromJson(String) | 43 | (b) Provider | fromJson(String,Provider)→a | @a；→a；仅 2 参 |
| 17 | m_142346_ | LevelAccessor.gameEvent(…,GameEvent,…) | 41 | (b) Holder 包装 | gameEvent(…,Holder,…)→a（registryAccess 包装） | —；→a；仅 Holder 形 |
| 18 | m_41622_ | hurtAndBreak(int,LivingEntity,Consumer) | 41 | (b) 签名重构 | (int,ServerLevel,ServerPlayer,Consumer)→a / (int,LivingEntity,EquipmentSlot)→a | @a；同形；两新形 |
| 19 | m_60926_ | Properties.copy(BlockBehaviour) | 38 | (b) 拆分（非唯一后继） | ofLegacyCopy→b（默认直系）/ofFullCopy→a | @a；→a；无 copy |
| 20 | m_41737_ | getTagElement(String) | 37 | (b) | get(CUSTOM_DATA).copy().getCompound(key) | @b；→b；无 |

(c) 真删除：Top20 内 0 条——writeItem/readItem 在 FriendlyByteBuf 上虽为类级真删除（宿主 0 命中），但语义后继 STREAM_CODEC 在位，如实归 (b)。

## 2. 自测（HostMemberAdapter --selftest）

- 编译（纪律命令原样）：`javac -encoding UTF-8 -cp "lib/*" -sourcepath src -d /tmp/r4a7 src/nexus/translate/nsme/HostMemberAdapter.java` → 通过（仅注解处理器 notice）。
- `java -cp "/tmp/r4a7:lib/*" nexus.translate.nsme.HostMemberAdapter --selftest .` → **PASS (17 checks)**：
  ① 表规模 20 ② 分类普查 RENAME1/DESC_WIDEN1/SEMANTIC_SHIFT18/DELETED0 ③ refs 和=1580 ④ RENAME m_150942_→isSameItemSameComponents ⑤ func_/m_ 时代归一等价 ⑥ DESC_WIDEN m_130079_→writeNbt(Tag) ⑦ getTag 语义移位+桥标注 ⑧ define owner 移位 ⑨ resolve 双形态（srg/mojmap） ⑩ fabric intermediary 形不命中 ⑪ buf codec 删除标注 ⑫ copy 拆分非唯一标注 ⑬⑭⑮⑯ 宿主映射复核（数据在位时）：20 条旧形态宿主全缺、2 条 (a) 后继在位（obf a/c 实证）、18 条 (b) 后继/组件面标注一致。
- API：`bySrgId(srgName)`（TSRG1/TSRG2 归一）、`resolve(owner,name,desc)`、`table()`、`Adaptation.directlyAdaptable()/hostMemberKey()/modMemberKey()`、`verifyAgainstMappings(home)`。

## 3. 三版对照方法（绝无臆造）

- 1.20.1（mod 目标版权威）：mcp_config_1.20.1.zip joined.tsrg（TSRG2，id→obf 成员）→ 1.20.1_client_mappings.txt 逆索引（obf→mojmap 名）。
- 1.16.5（名演化佐证）：mcp_config 1.16.5 tsrg 为 MCP 名时代（field_226097_a_），func_ id 不可直查——改用 mojmap 名正向命中 client.txt 取 obf，全部 20 条（除 1.20.2+ 新增的 isSameItemSameTags/getRecipeFor 形）在 1.16.5 同名在位。
- 1.21.1（宿主）：server_mappings 类在位性 + 后继 memberKey 在位性（verifyAgainstMappings 全表机器复核）；关键继承关系用宿主 server jar javap 二进制实证。

## REQUESTS

1. **TranslationEngine / NsmeBridgeSrgMember 接线（主代理——本轮禁改，仅交 API）**：resolveMethod/Field 返回 null 且 `SrgGapReport.diagnose()==HOST_MEMBER_MISS` 时查 `HostMemberAdapter.bySrgId(srgName)`：`directlyAdaptable()`（2 条）→ 用 `hostMemberKey()` 在宿主 ProguardMappings 取 obf 后直接改写调用点（RENAME 换名、DESC_WIDEN 放宽 desc——CompoundTag implements Tag 已 javap 实证，二进制安全）；`SEMANTIC_SHIFT`（18 条）→ 不改写调用点，标 NSME 走方法桥；`DELETED` → NSME 无桥。装包期可先 `verifyAgainstMappings(home)` 复核表新鲜度。
2. **(b) 桥方案入 LegacyApiBridge/NxAdapters 适配清单**（与 R3-5 REQUEST #4 汇合，优先级按 refs）：NBT→components 8 条（getTag 系/hasCustomHoverName→CUSTOM_DATA/CUSTOM_NAME，桥=kl.a(kp)/b(kp)/b(kp,T)）；Provider 参数化 4 条（toJson/fromJson/save/parseOptional——provider=level.registryAccess()）；STREAM_CODEC 2 条（writeItem/readItem，需 RegistryFriendlyByteBuf）；Container→RecipeInput 合成 shim 1 条（javap 证实无接口关系，getItem/size 委托）；GameEvent→Holder 包装 1 条；Builder owner 移位 1 条（defineSynchedData 语境改写）；hurtAndBreak 签名重构 1 条；copy 拆分默认 ofLegacyCopy 1 条。
3. **需装包期 A/B 复核的语义点**（无运行期游戏验证，表内 bridge 已标注）：readBlockPos 单参版 key/空缺语义；hurtAndBreak 语境二选一；copy 双后继（ofLegacyCopy/ofFullCopy）按 mod 用途。
4. **长尾**：Top20 覆盖 50.6%，余 1545 条建议按同法批量三版对照（会话级脚本 /home/z/r4a7/resolve.py + /tmp/r3_5_gaps.tsv 明细，如需留存请归档 fixtures/）。top21-30 预分类均为 (b) 形态：setHoverName、Ingredient fromNetwork/fromJson/toNetwork/toJson（codec 迁移）、BlockEntity.load→loadAdditional(+Provider)、ContainerHelper.loadAllItems(+Provider)、Recipe.getResultItem(RegistryAccess→Provider)。
