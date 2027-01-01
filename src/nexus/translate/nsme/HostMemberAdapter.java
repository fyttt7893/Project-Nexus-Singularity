package nexus.translate.nsme;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import nexus.translate.ProguardMappings;

/**
 * HostMemberAdapter（R4-7 名下新文件）：HOST_MEMBER_MISS 跨版语义成员适配表。
 *
 * 背景（R3-5 缺口矩阵，宿主 1.21.1）：产线链 38,160 ref 中 HOST_MEMBER_MISS 3125 条
 * ——SRG id 能映射到宿主类，但成员在宿主版已改名/移位/删除（跨版语义变更）。
 * 本类固化 Top20（按跨 jar 引用计数，覆盖 1580/3125 = 50.6%）的三版对照结论，
 * 数据源（绝无臆造，全部静态勘验）：
 *  - data/mappings/mcp_config_1.20.1.zip config/joined.tsrg（TSRG2：m_N_ id ->
 *    obf 成员）+ 1.20.1_client_mappings.txt（obf -> mojmap 名，mod 目标版权威）
 *  - data/mappings/1.16.5_client_mappings.txt（TSRG1 时代名演化佐证：mcp_config
 *    1.16.5 tsrg 为 MCP 名时代（field_226097_a_），func_/field_ id 不可直查——
 *    故 1.16.5 列取 mojmap 名正向命中 + obf 名）
 *  - data/mappings/1.21.1_server_mappings.txt（宿主：后继成员在位/缺位判定）
 *  - versions 内嵌 server jar（META-INF/versions/1.21.1/server-1.21.1.jar）javap
 *    二进制佐证：CompoundTag(ub) implements Tag(uy)；Container(bqk) 仅 extends
 *    Clearable(bqi)、**不**实现 RecipeInput(czc)；ItemStack(cuq) implements
 *    DataComponentGetter(kl: get(kp)/getOrDefault/has)。
 *
 * 分类（Top20 实测）：
 *  (a) 成员改名/形变可适配（唯一后继，调用点可直接改写）——2 条：
 *      RENAME       m_150942_ isSameItemSameTags -> isSameItemSameComponents
 *      DESC_WIDEN   m_130079_ writeNbt(CompoundTag) -> writeNbt(Tag)
 *                   （宿主形参放宽为 Tag，CompoundTag implements Tag，二进制安全）
 *  (b) 语义移位/签名重构（需桥，不改写调用点）——18 条：NBT -> data components
 *      系、Provider 参数化（RegistryAccess/HolderLookup$Provider）、GameEvent ->
 *      Holder 包装、owner 移位（SynchedEntityData.define -> Builder）、网络 ItemStack
 *      编解码迁 STREAM_CODEC、Properties.copy 拆分等。
 *  (c) 真删除（无任何后继）——Top20 内 0 条（writeItem/readItem 在 FriendlyByteBuf
 *      上为真删除，但语义后继 ItemStack.STREAM_CODEC 在位，故归 (b) 桥）。
 *
 * TranslationEngine / NsmeBridgeSrgMember 消费面（本轮仅交 API，不改二者）：
 *  1. resolveMethod/resolveField 返回 null 且 SrgGapReport.diagnose == HOST_MEMBER_MISS
 *     时查 bySrgId(srgName)：
 *     - directlyAdaptable()（RENAME/DESC_WIDEN）：用 hostOwner/hostName/hostDesc 构造
 *       ProguardMappings.memberKey 在宿主映射取 obf 成员，调用点按 hostDesc 改写。
 *     - SEMANTIC_SHIFT：不改写调用点，标 NSME 走方法桥（LegacyApiBridge/NxAdapters
 *       适配清单，见 bridge 字段方案）。
 *     - DELETED：标 NSME 无桥。
 *  2. verifyAgainstMappings(home) 可在装包期用真实宿主映射复核表内全部
 *     (a) 命中与 (b) 后继在位性（selftest ⑥-⑧ 即此）。
 *
 * 用法：
 *   java nexus.translate.nsme.HostMemberAdapter --selftest [home]
 */
public final class HostMemberAdapter {

    /** 适配类别（见类注释 (a)/(b)/(c) 分类）。 */
    public enum AdaptKind {
        /** (a) 改名：同参同返，唯一后继，直接换名。 */
        RENAME,
        /** (a) 形变：形参放宽为父类/接口（子类型兼容，二进制安全改写 desc）。 */
        DESC_WIDEN,
        /** (b) 语义移位/签名重构/owner 移位：需方法桥，不改写调用点。 */
        SEMANTIC_SHIFT,
        /** (c) 真删除：无任何后继。 */
        DELETED
    }

    /** 单条跨版成员适配记录（数据全部来自三版映射静态对照，evidence 字段可溯源）。 */
    public static final class Adaptation {
        /** TSRG2 SRG id（m_N_/f_N_；func_/field_ TSRG1 形按数字归一后等价命中）。 */
        public final String srgId;
        /** mod 版（1.20.1，池内 jar 绝大多数目标版）mojmap 宿主类（点号 FQCN）。 */
        public final String mojOwner;
        /** mod 版 mojmap 成员名（tsrg obf -> client.txt 逆索引确证）。 */
        public final String mojName;
        /** mod 版引用方 JVM 描述符（R3-5 gaps TSV 实测形态）。 */
        public final String modDesc;
        /** 分类。 */
        public final AdaptKind kind;
        /** 1.21.1 后继/桥目标宿主类（点号；默认同 mojOwner，owner 移位时不同）。 */
        public final String hostOwner;
        /** 1.21.1 后继成员名（(a) 为直配后继；(b) 可为 null = 纯组件面，见 bridge）。 */
        public final String hostName;
        /** 1.21.1 后继 JVM 描述符（(a) 必填；(b) 桥目标在位时填，否则 null）。 */
        public final String hostDesc;
        /** (b)(c) 桥方案（人读 + 适配清单录入）；(a) 为 null。 */
        public final String bridge;
        /** 三版映射证据（1.16.5 obf / 1.20.1 / 1.21.1 后继 obf + javap 佐证）。 */
        public final String evidence;
        /** R3-5 缺口矩阵跨 jar 引用计数（host=1.21.1，含产线链与诊断 bestfit 链）。 */
        public final int refCount;

        Adaptation(String srgId, String mojOwner, String mojName, String modDesc,
                AdaptKind kind, String hostOwner, String hostName, String hostDesc,
                String bridge, String evidence, int refCount) {
            this.srgId = srgId;
            this.mojOwner = mojOwner;
            this.mojName = mojName;
            this.modDesc = modDesc;
            this.kind = kind;
            this.hostOwner = hostOwner;
            this.hostName = hostName;
            this.hostDesc = hostDesc;
            this.bridge = bridge;
            this.evidence = evidence;
            this.refCount = refCount;
        }

        /** (a) 类：可直接以 hostOwner/hostName/hostDesc 改写调用点。 */
        public boolean directlyAdaptable() {
            return kind == AdaptKind.RENAME || kind == AdaptKind.DESC_WIDEN;
        }

        /** 宿主映射查询键（ProguardMappings.memberKey 形态；hostName null 时返回 null）。 */
        public String hostMemberKey() {
            if (hostName == null || hostDesc == null) {
                return null;
            }
            return ProguardMappings.memberKey(hostOwner, hostName, argsOnly(hostDesc));
        }

        /** mod 侧旧形态查询键（复核用：宿主映射中必为 null，即 HOST_MEMBER_MISS 本体）。 */
        public String modMemberKey() {
            return ProguardMappings.memberKey(mojOwner, mojName, argsOnly(modDesc));
        }

        @Override
        public String toString() {
            return srgId + " " + mojOwner.replace('.', '/') + "/" + mojName + " : "
                    + kind + (directlyAdaptable()
                            ? " -> " + hostName + hostDesc
                            : (hostName != null ? " -> bridge:" + hostName : ""))
                    + " [" + refCount + " refs] " + evidence;
        }
    }

    // ======================= 数据表（Top20 HOST_MEMBER_MISS，host=1.21.1） =======================
    // 证据速记：1.16.5/1.20.1 列为 ProGuard 官方映射实证（名@obf）；1.21.1 列为宿主
    // server_mappings 实证。mod 版 obf 见 1.20.1_client_mappings.txt 行（getTag->v 等）。

    private static final List<Adaptation> buildTable() {
        List<Adaptation> t = new ArrayList<>();
        // ---- ItemStack NBT -> data components 系（1.20.5 起 NBT 直接访问全撤） ----
        t.add(new Adaptation("m_41783_", "net.minecraft.world.item.ItemStack", "getTag",
                "()Lnet/minecraft/nbt/CompoundTag;", AdaptKind.SEMANTIC_SHIFT,
                "net.minecraft.world.item.ItemStack", null, null,
                "get(DataComponents.CUSTOM_DATA).copy()（ItemStack(cuq) implements kl"
                        + ".a(kp)=get/getOrDefault；无 NBT 时 null 而非空 tag）",
                "1.16.5 getTag@o; 1.20.1 getTag->v; 1.21.1 无 getTag（javap: cuq implements kl）",
                195));
        t.add(new Adaptation("m_41784_", "net.minecraft.world.item.ItemStack", "getOrCreateTag",
                "()Lnet/minecraft/nbt/CompoundTag;", AdaptKind.SEMANTIC_SHIFT,
                "net.minecraft.world.item.ItemStack", null, null,
                "getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY) + set 回写"
                        + "（1.20.5 起 CustomData 组件）",
                "1.16.5 getOrCreateTag@p; 1.20.1 getOrCreateTag->w; 1.21.1 无",
                174));
        t.add(new Adaptation("m_41712_", "net.minecraft.world.item.ItemStack", "of",
                "(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/world/item/ItemStack;",
                AdaptKind.SEMANTIC_SHIFT,
                "net.minecraft.world.item.ItemStack", "parseOptional",
                "(Lnet/minecraft/core/HolderLookup$Provider;Lnet/minecraft/nbt/CompoundTag;)"
                        + "Lnet/minecraft/world/item/ItemStack;",
                "静态工厂改 parseOptional(HolderLookup$Provider, CompoundTag)（obf a）——"
                        + "provider=level.registryAccess()；或 parse(Provider, Tag)",
                "1.16.5 of@a; 1.20.1 of(CompoundTag)->a; 1.21.1 parseOptional->a",
                154));
        t.add(new Adaptation("m_41782_", "net.minecraft.world.item.ItemStack", "hasTag",
                "()Z", AdaptKind.SEMANTIC_SHIFT,
                "net.minecraft.world.item.ItemStack", null, null,
                "has(DataComponents.CUSTOM_DATA)（kl.b(kp)）",
                "1.16.5 hasTag@n; 1.20.1 hasTag; 1.21.1 无（javap: kl.b(kp)）",
                137));
        t.add(new Adaptation("m_41751_", "net.minecraft.world.item.ItemStack", "setTag",
                "(Lnet/minecraft/nbt/CompoundTag;)V", AdaptKind.SEMANTIC_SHIFT,
                "net.minecraft.world.item.ItemStack", null, null,
                "set(DataComponents.CUSTOM_DATA, CustomData.of(tag))（set->b(kp,T)）",
                "1.16.5 setTag@c; 1.20.1 setTag(CompoundTag)->c; 1.21.1 无 setTag",
                92));
        t.add(new Adaptation("m_41739_", "net.minecraft.world.item.ItemStack", "save",
                "(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/nbt/CompoundTag;",
                AdaptKind.SEMANTIC_SHIFT,
                "net.minecraft.world.item.ItemStack", "save",
                "(Lnet/minecraft/core/HolderLookup$Provider;Lnet/minecraft/nbt/Tag;)"
                        + "Lnet/minecraft/nbt/Tag;",
                "save(HolderLookup$Provider, Tag)->b / saveOptional(Provider)->b——需 provider，"
                        + "空栈语义用 saveOptional",
                "1.16.5 save@b; 1.20.1 save(CompoundTag)->b; 1.21.1 save(Provider,Tag)->b",
                67));
        t.add(new Adaptation("m_41788_", "net.minecraft.world.item.ItemStack", "hasCustomHoverName",
                "()Z", AdaptKind.SEMANTIC_SHIFT,
                "net.minecraft.world.item.ItemStack", null, null,
                "has(DataComponents.CUSTOM_NAME)（kl.b(kp)）",
                "1.16.5 hasCustomHoverName@t; 1.20.1 同名; 1.21.1 无",
                49));
        t.add(new Adaptation("m_150942_", "net.minecraft.world.item.ItemStack",
                "isSameItemSameTags",
                "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Z",
                AdaptKind.RENAME,
                "net.minecraft.world.item.ItemStack", "isSameItemSameComponents",
                "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Z",
                null,
                "1.20.1 isSameItemSameTags（1.16.5 无此 API）；1.21.1"
                        + " isSameItemSameComponents->c 唯一同形后继",
                45));
        t.add(new Adaptation("m_41622_", "net.minecraft.world.item.ItemStack", "hurtAndBreak",
                "(ILnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Consumer;)V",
                AdaptKind.SEMANTIC_SHIFT,
                "net.minecraft.world.item.ItemStack", "hurtAndBreak",
                "(ILnet/minecraft/server/level/ServerLevel;Lnet/minecraft/server/level/ServerPlayer;"
                        + "Ljava/util/function/Consumer;)V",
                "旧 (int,LivingEntity,Consumer) 形删除；新 (int,ServerLevel,ServerPlayer,Consumer)"
                        + "->a 或 (int,LivingEntity,EquipmentSlot)->a——桥按调用语境二选一",
                "1.16.5 hurtAndBreak@a; 1.20.1 同形; 1.21.1 两新形（obf a）",
                41));
        t.add(new Adaptation("m_41737_", "net.minecraft.world.item.ItemStack", "getTagElement",
                "(Ljava/lang/String;)Lnet/minecraft/nbt/CompoundTag;", AdaptKind.SEMANTIC_SHIFT,
                "net.minecraft.world.item.ItemStack", null, null,
                "get(DataComponents.CUSTOM_DATA).copy().getCompound(key) 系（组件读路径）",
                "1.16.5 getTagElement@b; 1.20.1 getTagElement->b; 1.21.1 无",
                37));
        // ---- NbtUtils ----
        t.add(new Adaptation("m_129239_", "net.minecraft.nbt.NbtUtils", "readBlockPos",
                "(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/core/BlockPos;",
                AdaptKind.SEMANTIC_SHIFT,
                "net.minecraft.nbt.NbtUtils", "readBlockPos",
                "(Lnet/minecraft/nbt/CompoundTag;Ljava/lang/String;)Ljava/util/Optional;",
                "后继 readBlockPos(CompoundTag,String)->a 返回 Optional——桥补 key 形参"
                        + "（1.20.1 单参版 key 布局与 orElse 语义需桥内复核，无运行期游戏验证）",
                "1.16.5 readBlockPos@b; 1.20.1 readBlockPos(CompoundTag)->b; 1.21.1 仅 2 参形->a",
                121));
        // ---- FriendlyByteBuf ----
        t.add(new Adaptation("m_130055_", "net.minecraft.network.FriendlyByteBuf", "writeItem",
                "(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/network/FriendlyByteBuf;",
                AdaptKind.SEMANTIC_SHIFT,
                "net.minecraft.world.item.ItemStack", null, null,
                "ItemStack.STREAM_CODEC（1.21.1 字段->i）.encode(RegistryFriendlyByteBuf, stack)"
                        + "——buf 级方法真删除",
                "1.16.5 writeItem@a; 1.20.1 writeItem->a; 1.21.1 FriendlyByteBuf 无任何"
                        + " ItemStack 方法（宿主映射 0 命中）",
                77));
        t.add(new Adaptation("m_130267_", "net.minecraft.network.FriendlyByteBuf", "readItem",
                "()Lnet/minecraft/world/item/ItemStack;", AdaptKind.SEMANTIC_SHIFT,
                "net.minecraft.world.item.ItemStack", null, null,
                "ItemStack.STREAM_CODEC.decode(RegistryFriendlyByteBuf)——同 writeItem 迁移",
                "1.16.5 readItem@n; 1.20.1 readItem->r; 1.21.1 FriendlyByteBuf 无",
                68));
        t.add(new Adaptation("m_130079_", "net.minecraft.network.FriendlyByteBuf", "writeNbt",
                "(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/network/FriendlyByteBuf;",
                AdaptKind.DESC_WIDEN,
                "net.minecraft.network.FriendlyByteBuf", "writeNbt",
                "(Lnet/minecraft/nbt/Tag;)Lnet/minecraft/network/FriendlyByteBuf;",
                null,
                "1.16.5 writeNbt@a; 1.20.1 writeNbt(CompoundTag)->a; 1.21.1 writeNbt(Tag)->a"
                        + " 唯一同返后继（javap: CompoundTag(ub) implements Tag(uy)——二进制安全）",
                54));
        // ---- Component$Serializer（1.21 起 JSON 编解码需 registries provider） ----
        t.add(new Adaptation("m_130703_", "net.minecraft.network.chat.Component$Serializer",
                "toJson", "(Lnet/minecraft/network/chat/Component;)Ljava/lang/String;",
                AdaptKind.SEMANTIC_SHIFT,
                "net.minecraft.network.chat.Component$Serializer", "toJson",
                "(Lnet/minecraft/network/chat/Component;Lnet/minecraft/core/HolderLookup$Provider;)"
                        + "Ljava/lang/String;",
                "toJson(Component, HolderLookup$Provider)->a——provider=level.registryAccess()",
                "1.16.5 toJson@a; 1.20.1 toJson->a; 1.21.1 仅 2 参形->a",
                56));
        t.add(new Adaptation("m_130701_", "net.minecraft.network.chat.Component$Serializer",
                "fromJson", "(Ljava/lang/String;)Lnet/minecraft/network/chat/MutableComponent;",
                AdaptKind.SEMANTIC_SHIFT,
                "net.minecraft.network.chat.Component$Serializer", "fromJson",
                "(Ljava/lang/String;Lnet/minecraft/core/HolderLookup$Provider;)"
                        + "Lnet/minecraft/network/chat/MutableComponent;",
                "fromJson(String, HolderLookup$Provider)->a",
                "1.16.5 fromJson@a; 1.20.1 fromJson(String)->a; 1.21.1 仅 2 参形->a",
                43));
        // ---- RecipeManager（Container -> RecipeInput 参数类型重置） ----
        t.add(new Adaptation("m_44015_", "net.minecraft.world.item.crafting.RecipeManager",
                "getRecipeFor",
                "(Lnet/minecraft/world/item/crafting/RecipeType;Lnet/minecraft/world/level/Container;"
                        + "Lnet/minecraft/world/level/Level;)Ljava/util/Optional;",
                AdaptKind.SEMANTIC_SHIFT,
                "net.minecraft.world.item.crafting.RecipeManager", "getRecipeFor",
                "(Lnet/minecraft/world/item/crafting/RecipeType;"
                        + "Lnet/minecraft/world/item/crafting/RecipeInput;"
                        + "Lnet/minecraft/world/level/Level;)Ljava/util/Optional;",
                "getRecipeFor(RecipeType, RecipeInput, Level)->a——Container(bqk) 不实现"
                        + " RecipeInput(czc)（javap 实证），需合成 shim（getItem/size 委托）",
                "1.16.5 RecipeManager 无此 API; 1.20.1 getRecipeFor(Container)->a; 1.21.1"
                        + " getRecipeFor(RecipeInput)->a",
                46));
        // ---- SynchedEntityData.define -> Builder.define（owner 移位） ----
        t.add(new Adaptation("m_135372_", "net.minecraft.network.syncher.SynchedEntityData",
                "define",
                "(Lnet/minecraft/network/syncher/EntityDataAccessor;Ljava/lang/Object;)V",
                AdaptKind.SEMANTIC_SHIFT,
                "net.minecraft.network.syncher.SynchedEntityData$Builder", "define",
                "(Lnet/minecraft/network/syncher/EntityDataAccessor;Ljava/lang/Object;)V",
                "移至 SynchedEntityData$Builder.define（owner 移位 + receiver 换 builder——"
                        + "defineSynchedData(SynchedEntityData.Builder) 语境改写）",
                "1.16.5 define@a; 1.20.1 SynchedEntityData.define; 1.21.1 Builder.define->a",
                45));
        // ---- LevelAccessor.gameEvent（GameEvent -> Holder<GameEvent> 包装） ----
        t.add(new Adaptation("m_142346_", "net.minecraft.world.level.LevelAccessor", "gameEvent",
                "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/level/gameevent/GameEvent;"
                        + "Lnet/minecraft/core/BlockPos;)V",
                AdaptKind.SEMANTIC_SHIFT,
                "net.minecraft.world.level.LevelAccessor", "gameEvent",
                "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/Holder;"
                        + "Lnet/minecraft/core/BlockPos;)V",
                "gameEvent(Entity, Holder<GameEvent>, BlockPos)->a——GameEvent 需经"
                        + "registryAccess().get(Registries.GAME_EVENT) 包装成 Holder",
                "1.20.1 (Entity,GameEvent,BlockPos)->a; 1.21.1 仅 Holder 形->a",
                41));
        // ---- BlockBehaviour$Properties.copy 拆分（非唯一后继，默认直系语义 ofLegacyCopy） ----
        t.add(new Adaptation("m_60926_",
                "net.minecraft.world.level.block.state.BlockBehaviour$Properties", "copy",
                "(Lnet/minecraft/world/level/block/state/BlockBehaviour;)"
                        + "Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;",
                AdaptKind.SEMANTIC_SHIFT,
                "net.minecraft.world.level.block.state.BlockBehaviour$Properties",
                "ofLegacyCopy",
                "(Lnet/minecraft/world/level/block/state/BlockBehaviour;)"
                        + "Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;",
                "拆分为 ofLegacyCopy(直系语义)->b / ofFullCopy->a 双后继——非唯一，桥默认"
                        + " ofLegacyCopy（老 copy 语义），需按 mod 用途复核",
                "1.16.5 copy@a; 1.20.1 copy->a; 1.21.1 无 copy（ofLegacyCopy->b/ofFullCopy->a）",
                38));
        return t;
    }

    /** 不可变表（Top20，按 R3-5 引用计数降序语义）。 */
    public static final List<Adaptation> TABLE =
            Collections.unmodifiableList(buildTable());

    private static final Map<String, Adaptation> BY_SRG = new HashMap<>();
    private static final Map<String, Adaptation> BY_MOJMAP = new HashMap<>();
    static {
        for (Adaptation a : TABLE) {
            Adaptation prev = BY_SRG.put(a.srgId, a);
            if (prev != null) {
                throw new IllegalStateException("duplicate srgId " + a.srgId);
            }
            BY_MOJMAP.putIfAbsent(a.mojOwner.replace('.', '/') + "/" + a.mojName
                    + "/" + argsOnly(a.modDesc), a);
        }
    }

    // ======================= 查询 API =======================

    /** 按 SRG 名查（m_N_/f_N_ TSRG2 或 func_N_/field_N_ TSRG1——按数字归一等价）。 */
    public static Adaptation bySrgId(String srgName) {
        if (srgName == null || srgName.length() < 3) {
            return null;
        }
        String n = normalizeSrgId(srgName);
        return n == null ? null : BY_SRG.get(n);
    }

    /**
     * 泛化查询：owner + name + desc（owner 点号/斜杠均可；name 为 SRG id 或 mojmap 名；
     * desc 为完整 JVM 描述符或仅 args 段）。任一 null 字段退化为可空匹配。
     */
    public static Adaptation resolve(String owner, String name, String desc) {
        if (name == null) {
            return null;
        }
        Adaptation hit = bySrgId(name);
        if (hit != null && (owner == null || sameOwner(owner, hit.mojOwner))
                && (desc == null || sameDesc(desc, hit.modDesc))) {
            return hit;
        }
        if (owner == null || desc == null) {
            return null;
        }
        String key = owner.replace('.', '/') + "/" + name + "/" + argsOnly(desc);
        return BY_MOJMAP.get(key);
    }

    /** 全表（只读）。 */
    public static List<Adaptation> table() {
        return TABLE;
    }

    /** SRG 名归一：func_N_/field_N_（TSRG1）与 m_N_/f_N_（TSRG2）数字段等价。 */
    static String normalizeSrgId(String s) {
        String t = s.trim();
        int under = t.lastIndexOf('_');
        if (under != t.length() - 1 || under < 4) {
            return null; // 非严格 SRG 形（区分 fabric intermediary field_1234 无尾下划线）
        }
        String digits = t.substring(t.indexOf('_') + 1, under);
        if (digits.isEmpty()) {
            return null;
        }
        for (int i = 0; i < digits.length(); i++) {
            if (!Character.isDigit(digits.charAt(i))) {
                return null;
            }
        }
        String prefix = t.startsWith("func_") || t.startsWith("m_") ? "m_"
                : t.startsWith("field_") || t.startsWith("f_") ? "f_" : null;
        return prefix == null ? null : prefix + digits + "_";
    }

    static boolean sameOwner(String a, String b) {
        return a.replace('.', '/').equals(b.replace('.', '/'));
    }

    static boolean sameDesc(String want, String have) {
        return want.equals(have) || want.equals(argsOnly(have)) || argsOnly(want).equals(argsOnly(have));
    }

    /** 描述符 args 段（到 ')' 含）。 */
    static String argsOnly(String desc) {
        int close = desc.indexOf(')');
        return close >= 0 ? desc.substring(0, close + 1) : desc;
    }

    // ======================= 装包期复核 =======================

    /** 复核结果。 */
    public static final class Verify {
        /** (a) 命中数（旧形态宿主缺 + 后继在位）。 */
        public final int adaptableHits;
        /** (b) 后继在位数（hostName 非空者）。 */
        public final int shiftSuccessors;
        /** 宿主映射缺席复核数（mod 旧形态必须 MISS）。 */
        public final int oldShapeMisses;
        /** 表内 hostName=null 的纯组件面条数（跳过后继在位复核）。 */
        public final int componentOnly;

        Verify(int a, int b, int c, int d) {
            this.adaptableHits = a;
            this.shiftSuccessors = b;
            this.oldShapeMisses = c;
            this.componentOnly = d;
        }
    }

    /**
     * 用真实宿主映射（home/data/mappings/1.21.1_server_mappings.txt）复核表：
     *  1. mod 旧形态在宿主必须缺（HOST_MEMBER_MISS 本体）；
     *  2. (a) 后继必须在位；
     *  3. (b) hostName 非空的后继必须在位。
     * 映射文件缺席时抛 IllegalStateException（调用方自行降级）。
     */
    public static Verify verifyAgainstMappings(Path home) throws Exception {
        Path hostFile = home.resolve("data").resolve("mappings")
                .resolve("1.21.1_server_mappings.txt");
        if (!Files.isRegularFile(hostFile)) {
            throw new IllegalStateException("host mappings absent: " + hostFile);
        }
        ProguardMappings host = ProguardMappings.loadCached(hostFile);
        int adaptable = 0;
        int successor = 0;
        int oldMiss = 0;
        int componentOnly = 0;
        for (Adaptation a : TABLE) {
            if (host.memberToObf.containsKey(a.modMemberKey())) {
                throw new AssertionError("old shape present on host (table stale): " + a);
            }
            oldMiss++;
            String key = a.hostMemberKey();
            if (key == null) {
                componentOnly++;
                continue;
            }
            if (!host.memberToObf.containsKey(key)) {
                throw new AssertionError("successor absent on host (data error): " + a);
            }
            if (a.directlyAdaptable()) {
                adaptable++;
            } else {
                successor++;
            }
        }
        return new Verify(adaptable, successor, oldMiss, componentOnly);
    }

    // ======================= 自测 =======================

    /** 自测（返回通过的检查数；失败抛 AssertionError）。 */
    public static int selftest(Path home) throws Exception {
        int pass = 0;
        // ① 表规模与唯一性（Top20 全覆盖）
        check(TABLE.size() == 20, "table size");
        pass++;
        // ② 分类普查：RENAME 1 / DESC_WIDEN 1 / SEMANTIC_SHIFT 18 / DELETED 0
        int rename = 0, widen = 0, shift = 0, deleted = 0;
        for (Adaptation a : TABLE) {
            switch (a.kind) {
                case RENAME: rename++; break;
                case DESC_WIDEN: widen++; break;
                case SEMANTIC_SHIFT: shift++; break;
                default: deleted++; break;
            }
        }
        check(rename == 1 && widen == 1 && shift == 18 && deleted == 0, "kind census");
        pass++;
        // ③ 引用计数和 = 1580（R3-5 gaps TSV 跨 jar 聚合）
        int refs = 0;
        for (Adaptation a : TABLE) {
            refs += a.refCount;
        }
        check(refs == 1580, "ref sum");
        pass++;
        // ④ (a)-1 RENAME：m_150942_ isSameItemSameTags -> isSameItemSameComponents
        Adaptation a1 = bySrgId("m_150942_");
        check(a1 != null && a1.kind == AdaptKind.RENAME && a1.directlyAdaptable()
                && "isSameItemSameComponents".equals(a1.hostName)
                && a1.mojName.equals("isSameItemSameTags")
                && sameDesc(a1.modDesc, a1.hostDesc), "RENAME m_150942_");
        pass++;
        // ⑤ TSRG1 时代等价：func_150942_ 同条
        check(bySrgId("func_150942_") == a1, "TSRG1 era normalize");
        pass++;
        // ⑥ (a)-2 DESC_WIDEN：m_130079_ writeNbt(CompoundTag) -> writeNbt(Tag)
        Adaptation a2 = bySrgId("m_130079_");
        check(a2 != null && a2.kind == AdaptKind.DESC_WIDEN
                && "writeNbt".equals(a2.hostName)
                && "(Lnet/minecraft/nbt/Tag;)".equals(argsOnly(a2.hostDesc)),
                "DESC_WIDEN m_130079_");
        pass++;
        // ⑦ (b) 如实标注：getTag 系语义移位 + 桥非空；hostName=null（组件面）
        Adaptation b1 = bySrgId("m_41783_");
        check(b1 != null && b1.kind == AdaptKind.SEMANTIC_SHIFT
                && !b1.directlyAdaptable() && b1.hostName == null
                && b1.bridge != null && b1.bridge.contains("CUSTOM_DATA"),
                "SEMANTIC_SHIFT getTag");
        pass++;
        // ⑧ owner 移位标注：SynchedEntityData.define -> $Builder.define
        Adaptation b2 = bySrgId("m_135372_");
        check(b2 != null && "net.minecraft.network.syncher.SynchedEntityData$Builder"
                .equals(b2.hostOwner) && "define".equals(b2.hostName), "owner shift define");
        pass++;
        // ⑨ 泛化 resolve：slash owner + srg name / dots owner + mojmap name
        check(resolve("net/minecraft/world/item/ItemStack", "m_41783_",
                "()Lnet/minecraft/nbt/CompoundTag;") == b1, "resolve srg form");
        pass++;
        check(resolve("net.minecraft.world.item.ItemStack", "getTag",
                "()Lnet/minecraft/nbt/CompoundTag;") == b1, "resolve mojmap form");
        pass++;
        // ⑩ 非 SRG 形（fabric intermediary 无尾下划线）不命中
        check(bySrgId("field_6173") == null && bySrgId("method_10263") == null,
                "non-strict srg form");
        pass++;
        // ⑪ writeItem/readItem 真删除标注（FriendlyByteBuf 无后继成员，桥走 STREAM_CODEC）
        Adaptation b3 = bySrgId("m_130055_");
        Adaptation b4 = bySrgId("m_130267_");
        check(b3 != null && b4 != null && b3.hostName == null && b4.hostName == null
                && b3.bridge.contains("STREAM_CODEC") && b4.bridge.contains("STREAM_CODEC"),
                "buf codec removal marked");
        pass++;
        // ⑫ copy 拆分非唯一后继如实标注（default ofLegacyCopy，bridge 注明双后继）
        Adaptation b5 = bySrgId("m_60926_");
        check(b5 != null && "ofLegacyCopy".equals(b5.hostName)
                && b5.bridge.contains("ofFullCopy"), "copy split non-unique");
        pass++;
        // ⑬ 宿主映射复核（数据在位时）：旧形态全缺 + 后继全在位
        Path hostFile = home.resolve("data").resolve("mappings")
                .resolve("1.21.1_server_mappings.txt");
        if (Files.isRegularFile(hostFile)) {
            Verify v = verifyAgainstMappings(home);
            check(v.oldShapeMisses == 20, "host verify old-miss");
            check(v.adaptableHits == 2, "host verify adaptable");
            check(v.shiftSuccessors + v.componentOnly == 18, "host verify shift");
            // writeNbt 后继 obf 与 isSameItemSameComponents 后继 obf 实证
            ProguardMappings host = ProguardMappings.loadCached(hostFile);
            check("a".equals(host.memberToObf.get(a2.hostMemberKey()))
                    && "c".equals(host.memberToObf.get(a1.hostMemberKey())),
                    "host verify obf names");
            pass += 4;
        } else {
            System.out.println("[selftest] SKIP data checks (no 1.21.1_server_mappings.txt)");
        }
        return pass;
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError("selftest FAILED: " + what);
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0 || "--selftest".equals(args[0])) {
            Path home = Path.of(args.length > 1 ? args[1] : ".");
            int pass = selftest(home);
            System.out.println("HostMemberAdapter --selftest PASS (" + pass + " checks)");
            for (Adaptation a : TABLE) {
                System.out.println("  " + a);
            }
            return;
        }
        if ("--table".equals(args[0])) {
            for (Adaptation a : TABLE) {
                System.out.println(a);
            }
            return;
        }
        Adaptation hit = resolve(args.length > 0 ? args[0] : null,
                args.length > 1 ? args[1] : null, args.length > 2 ? args[2] : null);
        System.out.println(hit == null ? "NO ADAPTATION" : hit);
    }

    private HostMemberAdapter() {
    }
}
