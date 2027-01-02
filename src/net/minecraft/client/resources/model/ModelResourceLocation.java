package net.minecraft.client.resources.model;

import nexus.runtime.BehaviorProbe;

/**
 * ModelResourceLocation —— 模型资源定位（SA-8.11 / Round 8 手写补齐；取代 v9.1 生成态空壳，文件不再带
 * AUTO-GENERATED 标记，StubGenerator 重生成时按手写件保留）。
 *
 * 真实形态核对（字节码 + mappings，非推测）：
 * <ul>
 * <li>1.21.1 原版：{@code real_client/1.21.1/client-1.21.1.jar} 中 {@code gsu}（mappings 1.21.1_client_mappings.txt:32309）
 *     为 {@code record ModelResourceLocation(ResourceLocation id, String variant)}：{@code INVENTORY_VARIANT="inventory"}；
 *     构造 {@code (ResourceLocation, String)} 以 {@code lowercaseVariant = toLowerCase(Locale.ROOT)} 规范化变体；
 *     {@code static vanilla(String path, String variant) = (withDefaultNamespace(path), variant)}；{@code static inventory(ResourceLocation)}；
 *     {@code getVariant() / id() / variant()}；{@code toString = id + "#" + variant}（makeConcatWithConstants 配方 {@code \u0001#\u0001}）；
 *     equals/hashCode 按 record 语义覆盖 (id, variant)。</li>
 * <li>1.20.1 原版：mappings 1.20.1_client_mappings.txt:27138 {@code fwy} 为 {@code class extends ResourceLocation}，
 *     {@code VARIANT_SEPARATOR='#'}，构造 {@code (String ns, String path, String variant)} 与 {@code (ResourceLocation, String)}，
 *     {@code vanilla / lowercaseVariant / getVariant}；equals 仅对 ModelResourceLocation 且 (id, variant) 同才为真。</li>
 * <li>{@code standalone(ResourceLocation)}：原版两代均无，为 NeoForge 1.21.1 对本类的补丁成员。语料 205 jar 常量池扫描：
 *     {@code standalone:(Lnet/minecraft/resources/ResourceLocation;)Lnet/minecraft/client/resources/model/ModelResourceLocation;}
 *     被 20 类 invokestatic（Mekanism 1.21.1 ×4：BaseModelCache / $MekanismModelData / RenderTransmitterBase / ChemicalModel；
 *     Quark 4.1 ×8；IE / balm / AE2 / pipez / moonlight / cc-tweaked / sophisticatedbackpacks 等）。IE 1.21.1 {@code DynamicModel}
 *     以 {@code new ModelResourceLocation(ieLoc(..), "standalone")} 手工构造等价实例（ldc "standalone"）→ 变体字面量为 "standalone"。</li>
 * </ul>
 * 继承：保留 {@code extends ResourceLocation}（1.20.1 真实形态 + StubGenerator 语料证据）。1.21.1 原版为 record 不继承，
 * 但多出的父类不改变语料引用面（扫描结果：经本类接收者的成员引用仅 {@code <init>(RL,String)}×25 类、
 * {@code <init>(String,String,String)}×7 类（Quark 4.0 / emi 1.20.1）、{@code standalone}×20、{@code id()}×17、
 * {@code inventory}×2、{@code variant()}×2、{@code getVariant()}×1、{@code equals}×1；无任何经本类接收者调用 ResourceLocation
 * 成员），而 1.20.1 形态（三 String 构造）在继承下才成立。
 *
 * 等价语义按原版（两代一致）：仅当对方也是 ModelResourceLocation 且 id 与 variant 均相同才相等；
 * {@code hashCode = 31 * super.hashCode() + variant.hashCode()}（1.20.1 原版同式）。原版本身即不对称：
 * {@code ResourceLocation.equals(MRL)} 只比 namespace/path（MRL 是 ResourceLocation）。
 */
public class ModelResourceLocation extends net.minecraft.resources.ResourceLocation {

    /** 1.20.1 原版 fwy.VARIANT_SEPARATOR（toString 分隔符；1.21.1 原版以字面 '#' 内联于 makeConcatWithConstants 配方）。 */
    public static final char VARIANT_SEPARATOR = '#';

    /** 1.21.1 原版 gsu.a：ConstantValue "inventory"。 */
    public static final String INVENTORY_VARIANT = "inventory";

    /** NeoForge 1.21.1 standalone 补丁所用变体字面量（IE 1.21.1 DynamicModel 字节码 ldc 核对）。 */
    public static final String STANDALONE_VARIANT = "standalone";

    private final String variant;

    /**
     * 桩兼容构造器：真实两代 API 均无此构造（1.21.1 record 主构造为 (ResourceLocation, String)；1.20.1 为三 String /
     * (ResourceLocation, String)），语料 205 jar 常量池对本类 {@code <init>()V} 零引用；保留仅为既有编译产物
     * （SA-7.2 冒烟等以 {@code new ModelResourceLocation()} 作 RegisterAdditional 载体）二进制兼容。
     * 语义：空定位 —— id = {@code minecraft:}（默认命名空间、空路径），variant = ""（ABSENT）；原生成态 {@code super(null)}
     * 会把 path 置 null，在 equals/toString 链上潜伏 NPE，故改为显式空路径。
     */
    public ModelResourceLocation() {
        this(new net.minecraft.resources.ResourceLocation(net.minecraft.resources.ResourceLocation.DEFAULT_NAMESPACE, ""), "");
    }

    /** 真实 1.21.1 record 主构造 / 1.20.1 {@code (ResourceLocation, String)}：id 取 namespace+path，variant 经 lowercaseVariant。 */
    public ModelResourceLocation(net.minecraft.resources.ResourceLocation id, String variant) {
        super(id.getNamespace(), id.getPath());
        this.variant = lowercaseVariant(variant);
        BehaviorProbe.record("net.minecraft.client.resources.model.ModelResourceLocation.<init>",
                "<init>(ResourceLocation,String) id=" + id + " variant=" + this.variant);
    }

    /** 真实 1.20.1 {@code (String namespace, String path, String variant)}（Quark 4.0 / emi 1.20.1 语料调用形态）。 */
    public ModelResourceLocation(String namespace, String path, String variant) {
        super(namespace, path);
        this.variant = lowercaseVariant(variant);
        BehaviorProbe.record("net.minecraft.client.resources.model.ModelResourceLocation.<init>",
                "<init>(String,String,String) id=" + namespace + ":" + path + " variant=" + this.variant);
    }

    /**
     * NeoForge 1.21.1 补丁成员：独立（非 blockstate）模型定位。Mekanism 1.21.1 {@code BaseModelCache$MekanismModelData.<init>}
     * 与 {@code registerJSONAndBake}、{@code ChemicalModel}、{@code RenderTransmitterBase} 直接 invokestatic 本方法
     * （SA-7.2 REQUESTS #4 的 NSME 首错点）。行为级：等价于 {@code new ModelResourceLocation(location, "standalone")}。
     */
    public static ModelResourceLocation standalone(net.minecraft.resources.ResourceLocation location) {
        BehaviorProbe.record("net.minecraft.client.resources.model.ModelResourceLocation.standalone",
                "standalone(ResourceLocation) location=" + location + " -> variant=" + STANDALONE_VARIANT);
        if (location == null) {
            // 与真实构造链一致：id 为 null 时在取 namespace 处 NPE，不静默兜底
            throw new NullPointerException("location");
        }
        return new ModelResourceLocation(location, STANDALONE_VARIANT);
    }

    /** 真实两代 vanilla(String path, String variant) = (minecraft:path, variant)。 */
    public static ModelResourceLocation vanilla(String path, String variant) {
        BehaviorProbe.record("net.minecraft.client.resources.model.ModelResourceLocation.vanilla",
                "vanilla(String,String) path=" + path + " variant=" + variant);
        return new ModelResourceLocation(net.minecraft.resources.ResourceLocation.withDefaultNamespace(path), variant);
    }

    /** 真实两代 inventory(ResourceLocation id) = (id, "inventory")（Mekanism 1.21.1 MekanismModelCache.onBake / modernfix 调用）。 */
    public static ModelResourceLocation inventory(net.minecraft.resources.ResourceLocation id) {
        BehaviorProbe.record("net.minecraft.client.resources.model.ModelResourceLocation.inventory",
                "inventory(ResourceLocation) id=" + id + " -> variant=" + INVENTORY_VARIANT);
        return new ModelResourceLocation(id, INVENTORY_VARIANT);
    }

    /** 真实 lowercaseVariant(String)：toLowerCase(Locale.ROOT)（对 null NPE，与原版一致）。 */
    public static String lowercaseVariant(String variant) {
        return variant.toLowerCase(java.util.Locale.ROOT);
    }

    /** 真实 getVariant()：规范化后的变体。 */
    public String getVariant() {
        return this.variant;
    }

    /** 真实 1.21.1 record 组件访问器 id()：独立于本实例的 ResourceLocation 视图（namespace/path 同）。 */
    public net.minecraft.resources.ResourceLocation id() {
        return new net.minecraft.resources.ResourceLocation(getNamespace(), getPath());
    }

    /** 真实 1.21.1 record 组件访问器 variant()（与 getVariant 同值）。 */
    public String variant() {
        return this.variant;
    }

    @Override
    public String toString() {
        return super.toString() + VARIANT_SEPARATOR + this.variant;
    }

    @Override
    public int hashCode() {
        return 31 * super.hashCode() + this.variant.hashCode();
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ModelResourceLocation modelresourcelocation)) {
            return false;
        }
        return super.equals(other) && this.variant.equals(modelresourcelocation.variant);
    }
}
