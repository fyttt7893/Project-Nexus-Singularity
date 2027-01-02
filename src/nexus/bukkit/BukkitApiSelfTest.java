package nexus.bukkit;

import java.io.File;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.Spliterator;
import java.util.concurrent.CompletableFuture;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.title.Title;

import org.bukkit.Art;
import org.bukkit.BanEntry;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameEvent;
import org.bukkit.GameRule;
import org.bukkit.Instrument;
import org.bukkit.Keyed;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Server;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.attribute.Attributable;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.CommandSender;
import org.bukkit.damage.DamageType;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scoreboard.ScoreboardManager;

// 嵌套枚举在本树为独立顶级类型 AttributeModifier$Operation（真实二进制名同形），静态导入常量。
import static org.bukkit.attribute.AttributeModifier$Operation.ADD_NUMBER;
import static org.bukkit.attribute.AttributeModifier$Operation.ADD_SCALAR;
import static org.bukkit.attribute.AttributeModifier$Operation.MULTIPLY_SCALAR_1;

/**
 * SA-2.6：Bukkit 深层 API 行为级自检（纯 JVM，不启动游戏/服务端）。
 *
 * <p>目的：对 Round 1 SA-1.7 的行为化改动（Registry 接口 + 13 个注册表填充、
 * AttributeInstance 状态舱、PotionEffectType 值缓存、Player adventure 重载、
 * Server#getBanList 有状态列表等）做<strong>回归防线</strong>——任何一个契约退化
 * （常量池变空、按键查不中、getValue 不随修饰器变化、默认方法 NPE、封禁往返断裂）
 * 都在这里以 FAIL 明细暴露并以 exit 1 退出。
 *
 * <p>沙箱语义：
 * <ul>
 *   <li>只依赖 {@code build/classes}（或 /tmp 产物）与 {@code lib/*}（adventure），
 *       不创建服务器实例、不加载世界、不读写存档；</li>
 *   <li>需要"接口实例"的断言（Player / Server）用 JDK 动态代理 + {@code invokeDefault}
 *       触发<strong>接口默认方法</strong>——与插件字节码 {@code invokeinterface} 命中的
 *       路径完全一致，且无需实现数百个抽象方法；</li>
 *   <li>需要"World 实例"的断言用匿名子类实现 5 个抽象 getter，再走默认
 *       {@code getBlockAt/getChunkAt} 路径；</li>
 *   <li>任一断言失败：打印 FAIL 明细并 {@code System.exit(1)}；全部通过打印
 *       {@code BUKKIT-API SELFTEST: PASS (N assertions)}。</li>
 * </ul>
 */
public final class BukkitApiSelfTest {

    /** 通过计数。 */
    private static int passed;

    /** 失败明细（名称 + 期望/实际）。 */
    private static final List<String> FAILURES = new ArrayList<>();

    /** 可抛检查异常的断言体。 */
    @FunctionalInterface
    private interface Thunk {
        void run() throws Throwable;
    }

    private BukkitApiSelfTest() {
    }

    // ==================== 入口 ====================

    public static void main(String[] args) {
        System.out.println("BUKKIT-API SELFTEST: start (pure JVM; no server, no git, no world load)");
        runSection("Registry", BukkitApiSelfTest::testRegistry);
        runSection("PotionEffectType", BukkitApiSelfTest::testPotionEffectType);
        runSection("AttributeInstance", BukkitApiSelfTest::testAttributeInstance);
        runSection("Player/World/Server", BukkitApiSelfTest::testPlayerWorldServerSignatures);
        runSection("BanList", BukkitApiSelfTest::testBanList);
        runSection("StaticFacades", BukkitApiSelfTest::testStaticFacades);
        System.out.println();
        int total = passed + FAILURES.size();
        if (!FAILURES.isEmpty()) {
            System.out.println("BUKKIT-API SELFTEST: FAIL (" + FAILURES.size() + " of " + total
                    + " assertions failed)");
            for (String failure : FAILURES) {
                System.out.println("  FAIL " + failure);
            }
            System.exit(1);
        }
        System.out.println("BUKKIT-API SELFTEST: PASS (" + passed + " assertions)");
    }

    /** 分节执行：节内致命异常记为一条 FAIL 并继续后续分节（保证 FAIL 明细完整 + exit 1）。 */
    private static void runSection(String name, Thunk section) {
        try {
            section.run();
        } catch (Throwable fatal) {
            fail("fatal in section [" + name + "]", fatal.toString());
            fatal.printStackTrace(System.out);
        }
    }

    // ==================== 1. Registry ====================

    private static void testRegistry() {
        section("Registry");
        // 形态：必须是接口（插件字节码对 Registry 成员为 invokeinterface → 类形态即 ICCE）
        check("Registry is an interface (ICCE guard)", Registry.class.isInterface());
        check("Registry extends Iterable", Iterable.class.isAssignableFrom(Registry.class));
        check("Registry is assignable from its SimpleRegistry impl",
                Registry.class.isAssignableFrom(Registry.SimpleRegistry.class));
        check("Registry.ALL exposes 22 registries (10 populated + alias + 11 empty)",
                Registry.ALL.size() == 22);

        Registry<Material> materials = Registry.MATERIAL;
        check("Registry.MATERIAL non-null", materials != null);

        // 迭代非空 + 元素为同一常量实例
        int iterated = 0;
        boolean sawStone = false;
        boolean sawDiamond = false;
        boolean sawNull = false;
        for (Material material : materials) {
            iterated++;
            sawStone |= material == Material.STONE;
            sawDiamond |= material == Material.DIAMOND_BLOCK;
            sawNull |= material == null;
        }
        check("MATERIAL iteration non-empty (count=" + iterated + ")", iterated > 0);
        check("MATERIAL iteration contains STONE and DIAMOND_BLOCK", sawStone && sawDiamond);
        check("MATERIAL iteration has no null element", !sawNull);
        check("MATERIAL iteration count == Material.values().length",
                iterated == Material.values().length);
        check("MATERIAL stream() count == iteration count", materials.stream().count() == iterated);
        int[] forEachCount = {0};
        materials.forEach(material -> forEachCount[0]++);
        check("MATERIAL forEach() count == iteration count", forEachCount[0] == iterated);
        check("MATERIAL keySet() size == iteration count", materials.keySet().size() == iterated);
        check("MATERIAL keyStream() count == iteration count",
                materials.keyStream().count() == iterated);
        check("MATERIAL keySet() contains minecraft:diamond_block",
                materials.keySet().contains(NamespacedKey.minecraft("diamond_block")));
        check("MATERIAL spliterator() is IMMUTABLE",
                (materials.spliterator().characteristics() & Spliterator.IMMUTABLE) != 0);

        // get(NamespacedKey) 命中：同一常量实例（不拷贝）
        check("MATERIAL.get(STONE.getKey()) == Material.STONE (same instance)",
                materials.get(Material.STONE.getKey()) == Material.STONE);
        check("MATERIAL.get(minecraft:stone) == Material.STONE",
                materials.get(NamespacedKey.minecraft("stone")) == Material.STONE);
        check("MATERIAL.get(minecraft:diamond_block) == Material.DIAMOND_BLOCK",
                materials.get(NamespacedKey.minecraft("diamond_block")) == Material.DIAMOND_BLOCK);
        check("MATERIAL.get(minecraft:air) == Material.AIR",
                materials.get(NamespacedKey.minecraft("air")) == Material.AIR);

        // adventure Key 重载
        check("MATERIAL.get(Key minecraft:stone) == Material.STONE",
                materials.get(Key.key("minecraft", "stone")) == Material.STONE);
        check("MATERIAL.get(Key.key(\"stone\")) == Material.STONE (default namespace)",
                materials.get(Key.key("stone")) == Material.STONE);

        // 未命中 → null（真实 API 契约，不抛）
        check("MATERIAL.get(unknown key) == null",
                materials.get(nk("no_such_material")) == null);
        check("MATERIAL.get((NamespacedKey) null) == null", materials.get((NamespacedKey) null) == null);
        check("MATERIAL.get((Key) null) == null", materials.get((Key) null) == null);

        // getOrThrow 强契约
        check("MATERIAL.getOrThrow(minecraft:stone) == Material.STONE",
                materials.getOrThrow(NamespacedKey.minecraft("stone")) == Material.STONE);
        check("MATERIAL.getOrThrow(Key stone) == Material.STONE",
                materials.getOrThrow(Key.key("stone")) == Material.STONE);
        checkThrows("MATERIAL.getOrThrow(unknown) throws NoSuchElementException",
                NoSuchElementException.class,
                () -> materials.getOrThrow(nk("no_such_material")));
        checkThrows("MATERIAL.getOrThrow((Key) null) throws NoSuchElementException",
                NoSuchElementException.class, () -> materials.getOrThrow((Key) null));

        // 冻结语义：register 不写入、返原值；迭代器只读
        int before = iterated;
        Material returned = materials.register(nk("frozen"), Material.BEDROCK);
        check("register() is frozen: returns the original value", returned == Material.BEDROCK);
        check("register() is frozen: registry size unchanged", count(materials) == before);
        check("register() is frozen: key absent afterwards",
                materials.get(nk("frozen")) == null);
        checkThrows("MATERIAL iterator is read-only (remove() unsupported)",
                UnsupportedOperationException.class, () -> materials.iterator().remove());
        checkThrows("MATERIAL keySet() is unmodifiable",
                UnsupportedOperationException.class,
                () -> materials.keySet().add(nk("inject")));

        // 至少 3 个其它注册表可迭代（这里覆盖 9 个真实常量池注册表）
        int nonMaterial = 0;
        nonMaterial += count(Registry.SOUNDS) > 0 ? 1 : 0;
        nonMaterial += count(Registry.EFFECT) > 0 ? 1 : 0;
        nonMaterial += count(Registry.ATTRIBUTE) > 0 ? 1 : 0;
        nonMaterial += count(Registry.BIOME) > 0 ? 1 : 0;
        nonMaterial += count(Registry.ENTITY_TYPE) > 0 ? 1 : 0;
        nonMaterial += count(Registry.ENCHANTMENT) > 0 ? 1 : 0;
        nonMaterial += count(Registry.INSTRUMENT) > 0 ? 1 : 0;
        nonMaterial += count(Registry.ART) > 0 ? 1 : 0;
        nonMaterial += count(Registry.PARTICLE_TYPE) > 0 ? 1 : 0;
        check("at least 3 non-MATERIAL registries iterable (actual=" + nonMaterial + ")",
                nonMaterial >= 3);
        check("exactly 9 populated registries beyond MATERIAL", nonMaterial == 9);

        check("Registry.SOUNDS iteration non-empty", count(Registry.SOUNDS) > 0);
        check("SOUNDS.get(SOUND key) returns same instance",
                Registry.SOUNDS.get(Sound.ENTITY_PLAYER_LEVELUP.getKey()) == Sound.ENTITY_PLAYER_LEVELUP);
        check("SOUNDS == SOUND_EVENT (alias registries)", Registry.SOUNDS == Registry.SOUND_EVENT);
        check("Registry.EFFECT.get(speed key) == PotionEffectType.SPEED",
                Registry.EFFECT.get(PotionEffectType.SPEED.getKey()) == PotionEffectType.SPEED);
        check("Registry.ATTRIBUTE.get(generic.max_health) == Attribute.GENERIC_MAX_HEALTH",
                Registry.ATTRIBUTE.get(Attribute.GENERIC_MAX_HEALTH.getKey()) == Attribute.GENERIC_MAX_HEALTH);
        check("Registry.BIOME iteration count == Biome.values().length",
                count(Registry.BIOME) == Biome.values().length);
        check("Registry.ENTITY_TYPE.get(player key) == EntityType.PLAYER",
                Registry.ENTITY_TYPE.get(EntityType.PLAYER.getKey()) == EntityType.PLAYER);
        check("Registry.ENCHANTMENT iteration non-empty", count(Registry.ENCHANTMENT) > 0);
        check("Registry.INSTRUMENT iteration non-empty", count(Registry.INSTRUMENT) > 0);
        check("Registry.ART iteration non-empty", count(Registry.ART) > 0);
        check("Registry.PARTICLE_TYPE iteration non-empty", count(Registry.PARTICLE_TYPE) > 0);

        // 空注册表：遍历/流/键集合安全，不返 null、不伪造键
        check("GAME_RULE empty registry: iteration yields 0", count(Registry.GAME_RULE) == 0);
        check("GAME_RULE empty registry: keySet() empty", Registry.GAME_RULE.keySet().isEmpty());
        check("GAME_RULE empty registry: stream() empty", Registry.GAME_RULE.stream().count() == 0);
        check("GAME_RULE empty registry: get(any) == null",
                Registry.GAME_RULE.get(nk("do_daylight_cycle")) == null);
        check("GAME_EVENT empty registry: iteration yields 0", count(Registry.GAME_EVENT) == 0);
        check("ITEM empty registry: iteration yields 0", count(Registry.ITEM) == 0);
    }

    /** 遍历计数（for-each 路径，不依赖 size()）。 */
    private static int count(Iterable<?> iterable) {
        int count = 0;
        for (Object ignored : iterable) {
            count++;
        }
        return count;
    }

    /** 自检专用命名空间键（nexus:<key>，不会与 minecraft 常量池冲突）。 */
    private static NamespacedKey nk(String key) {
        return new NamespacedKey("nexus", key);
    }

    // ==================== 2. PotionEffectType ====================

    private static void testPotionEffectType() {
        section("PotionEffectType");
        check("PotionEffectType.SPEED.getId() > 0 (== 1)",
                PotionEffectType.SPEED.getId() > 0 && PotionEffectType.SPEED.getId() == 1);
        check("getByName(\"speed\") == SPEED (same instance)",
                PotionEffectType.getByName("speed") == PotionEffectType.SPEED);
        check("getByName(\"SPEED\") == SPEED (upper-case constant name)",
                PotionEffectType.getByName("SPEED") == PotionEffectType.SPEED);
        check("getByName(\"Speed\") == SPEED (case-insensitive fallback)",
                PotionEffectType.getByName("Speed") == PotionEffectType.SPEED);
        check("getByName(\"night_vision\") == NIGHT_VISION",
                PotionEffectType.getByName("night_vision") == PotionEffectType.NIGHT_VISION);
        check("getByName(unknown) == null", PotionEffectType.getByName("nexus:no_such_effect") == null);
        check("getByName(null) == null", PotionEffectType.getByName(null) == null);

        check("getById(1) == SPEED", PotionEffectType.getById(1) == PotionEffectType.SPEED);
        check("getById(SPEED.getId()) == SPEED",
                PotionEffectType.getById(PotionEffectType.SPEED.getId()) == PotionEffectType.SPEED);
        check("getById(0) == null", PotionEffectType.getById(0) == null);
        check("getById(-1) == null", PotionEffectType.getById(-1) == null);
        check("getById(9999) == null", PotionEffectType.getById(9999) == null);

        PotionEffectType[] values = PotionEffectType.values();
        check("values().length == 40", values.length == 40);
        boolean noNull = true;
        boolean containsSpeed = false;
        Set<Integer> ids = new HashSet<>();
        Set<String> names = new HashSet<>();
        for (PotionEffectType type : values) {
            noNull &= type != null;
            containsSpeed |= type == PotionEffectType.SPEED;
            if (type != null) {
                ids.add(type.getId());
                names.add(type.getName());
            }
        }
        check("values() has no null element", noNull);
        check("values() contains SPEED", containsSpeed);
        check("values() ids are unique and all > 0", ids.size() == 40 && !ids.contains(0));
        check("values() names are unique and non-null", names.size() == 40 && !names.contains(null));
        values[0] = null;
        check("values() returns a defensive copy (mutation does not leak)",
                PotionEffectType.values()[0] != null);
        check("FREEZING id == 40 (1.21.x tail)", PotionEffectType.FREEZING.getId() == 40);
        check("getByName(\"freezing\") == FREEZING",
                PotionEffectType.getByName("freezing") == PotionEffectType.FREEZING);

        check("SPEED.getKey() equals minecraft:speed",
                NamespacedKey.minecraft("speed").equals(PotionEffectType.SPEED.getKey()));
        check("SPEED.getName() == \"speed\"", "speed".equals(PotionEffectType.SPEED.getName()));
        check("SPEED.toString() == \"speed\"", "speed".equals(PotionEffectType.SPEED.toString()));
        check("SPEED.equals(new PotionEffectType(1, \"speed\"))",
                PotionEffectType.SPEED.equals(new PotionEffectType(1, "speed")));
        check("SPEED.hashCode() == new(1, \"speed\").hashCode()",
                PotionEffectType.SPEED.hashCode() == new PotionEffectType(1, "speed").hashCode());
        check("!SPEED.equals(SLOWNESS)", !PotionEffectType.SPEED.equals(PotionEffectType.SLOWNESS));
        check("!SPEED.equals(null)", !PotionEffectType.SPEED.equals(null));

        check("isInstant(INSTANT_HEALTH)", PotionEffectType.INSTANT_HEALTH.isInstant());
        check("isInstant(INSTANT_DAMAGE)", PotionEffectType.INSTANT_DAMAGE.isInstant());
        check("!isInstant(SPEED)", !PotionEffectType.SPEED.isInstant());
        check("SPEED.getCategory() == BENEFICIAL",
                PotionEffectType.SPEED.getCategory() == PotionEffectType.Category.BENEFICIAL);
        check("POISON.getCategory() == HARMFUL",
                PotionEffectType.POISON.getCategory() == PotionEffectType.Category.HARMFUL);
        check("getCategory() never null across values()", allCategoriesNonNull(values));
        check("getDurationModifier() == 1.0", PotionEffectType.SPEED.getDurationModifier() == 1.0d);
        check("getColor() non-null", PotionEffectType.SPEED.getColor() != null);

        // createEffect → 真实 PotionEffect 实例（原返 null）
        PotionEffect effect = PotionEffectType.SPEED.createEffect(200, 2);
        check("createEffect(200, 2) non-null", effect != null);
        check("createEffect.getType() == SPEED", effect.getType() == PotionEffectType.SPEED);
        check("createEffect.getDuration() == 200", effect.getDuration() == 200);
        check("createEffect.getAmplifier() == 2", effect.getAmplifier() == 2);
        check("createEffect default !isAmbient()", !effect.isAmbient());
        check("createEffect default hasParticles()", effect.hasParticles());
        check("createEffect default isShowIcon()", effect.isShowIcon());
        check("createEffect(-1, 0) preserves infinite duration",
                PotionEffectType.SPEED.createEffect(-1, 0).getDuration() == -1);

        // serialize → Map 构造 往返
        Map<?, ?> serialized = effect.serialize();
        check("serialize() non-null with type/duration/amplifier keys",
                serialized != null && "speed".equals(serialized.get("type"))
                        && Integer.valueOf(200).equals(serialized.get("duration"))
                        && Integer.valueOf(2).equals(serialized.get("amplifier")));
        PotionEffect restored = new PotionEffect(serialized);
        check("Map ctor round-trip: type == SPEED", restored.getType() == PotionEffectType.SPEED);
        check("Map ctor round-trip: duration/amplifier preserved",
                restored.getDuration() == 200 && restored.getAmplifier() == 2);
        check("Map ctor round-trip: equals(original)", restored.equals(effect));
    }

    private static boolean allCategoriesNonNull(PotionEffectType[] values) {
        for (PotionEffectType type : PotionEffectType.values()) {
            if (type == null || type.getCategory() == null) {
                return false;
            }
        }
        return true;
    }

    // ==================== 3. AttributeInstance ====================

    private static void testAttributeInstance() {
        section("AttributeInstance");
        check("AttributeInstance is an interface", AttributeInstance.class.isInterface());
        check("Attributable is an interface (ICCE guard)", Attributable.class.isInterface());

        // 3.1 SimpleAttributeInstance：取值 → 加修饰器 → getValue 变化
        AttributeInstance instance =
                new AttributeInstance.SimpleAttributeInstance(Attribute.GENERIC_MAX_HEALTH, 20.0d);
        check("SimpleAttributeInstance.getAttribute() == GENERIC_MAX_HEALTH",
                instance.getAttribute() == Attribute.GENERIC_MAX_HEALTH);
        check("getBaseValue() == 20", near(instance.getBaseValue(), 20.0d));
        check("getModifiers() non-null (was null pre-R1-7)", instance.getModifiers() != null);
        check("getModifiers() empty initially", instance.getModifiers().isEmpty());
        check("getValue() == base when no modifiers", near(instance.getValue(), 20.0d));
        instance.setBaseValue(30.0d);
        check("setBaseValue(30) → getBaseValue() == 30", near(instance.getBaseValue(), 30.0d));
        check("getValue() follows new base (30)", near(instance.getValue(), 30.0d));

        AttributeModifier addFive = new AttributeModifier("nexus:add_five", 5.0d, ADD_NUMBER);
        instance.addModifier(addFive);
        check("addModifier → getModifiers().size() == 1", instance.getModifiers().size() == 1);
        check("getValue() == 30 + 5 (ADD_NUMBER)", near(instance.getValue(), 35.0d));
        AttributeModifier half = new AttributeModifier("nexus:half", 0.5d, MULTIPLY_SCALAR_1);
        instance.addModifier(half);
        check("getValue() == 35 × 1.5 (MULTIPLY_SCALAR_1 applied after ADD_NUMBER)",
                near(instance.getValue(), 52.5d));
        AttributeModifier tenPercent = new AttributeModifier("nexus:ten_pct", 0.1d, ADD_SCALAR);
        instance.addModifier(tenPercent);
        check("getValue() multiplies by 1.1 (ADD_SCALAR → scalar path)", near(instance.getValue(), 57.75d));
        check("getModifiers() is an unmodifiable view",
                throwsUoe(() -> instance.getModifiers().add(addFive)));
        checkThrows("addModifier(null) throws IllegalArgumentException", IllegalArgumentException.class,
                () -> instance.addModifier(null));

        instance.removeModifier(tenPercent);
        check("removeModifier(instance) → size 2, value back to 52.5",
                instance.getModifiers().size() == 2 && near(instance.getValue(), 52.5d));
        checkNoThrow("removeModifier(unknown instance) is a no-op",
                () -> instance.removeModifier(new AttributeModifier("nexus:absent", 1.0d, ADD_NUMBER)));
        check("removeModifier(unknown instance) leaves value unchanged", near(instance.getValue(), 52.5d));

        // 3.2 key 形态修饰器：getModifier(Key) / removeModifier(Key)
        AttributeModifier keyed = new AttributeModifier(nk("keyed_mod"),
                2.0d, ADD_NUMBER, null);
        check("key-form modifier getKey() non-null", keyed.getKey() != null);
        instance.addModifier(keyed);
        check("getModifier(Key) finds keyed modifier",
                instance.getModifier(Key.key("nexus", "keyed_mod")) == keyed);
        check("getModifier(unknown Key) == null", instance.getModifier(Key.key("nexus", "absent")) == null);
        check("getModifier(null Key) == null", instance.getModifier(null) == null);
        check("getValue() == (30 + 5 + 2) × 1.5 == 55.5", near(instance.getValue(), 55.5d));
        instance.removeModifier(Key.key("nexus", "keyed_mod"));
        check("removeModifier(Key) removes and value back to 52.5",
                instance.getModifiers().size() == 2 && near(instance.getValue(), 52.5d));
        checkNoThrow("removeModifier((Key) null) is a no-op", () -> instance.removeModifier((Key) null));
        instance.removeModifier(addFive);
        instance.removeModifier(half);
        check("removing all modifiers → getValue() == base (30)", near(instance.getValue(), 30.0d));

        // 3.3 Holder：per-实体状态舱（同实体同属性恒同一实例）
        Object entity = new Object();
        AttributeInstance first = AttributeInstance.Holder.of(entity, Attribute.GENERIC_MAX_HEALTH);
        AttributeInstance second = AttributeInstance.Holder.of(entity, Attribute.GENERIC_MAX_HEALTH);
        check("Holder.of(same entity, same attribute) → same instance", first == second);
        check("Holder default base GENERIC_MAX_HEALTH == 20", near(first.getBaseValue(), 20.0d));
        check("Holder default base GENERIC_FOLLOW_RANGE == 32",
                near(AttributeInstance.Holder.of(entity, Attribute.GENERIC_FOLLOW_RANGE).getBaseValue(), 32.0d));
        check("Holder default base GENERIC_MOVEMENT_SPEED == 0.25",
                near(AttributeInstance.Holder.of(entity, Attribute.GENERIC_MOVEMENT_SPEED).getBaseValue(), 0.25d));
        check("Holder default base GENERIC_ATTACK_SPEED == 4",
                near(AttributeInstance.Holder.of(entity, Attribute.GENERIC_ATTACK_SPEED).getBaseValue(), 4.0d));
        check("Holder default base GENERIC_ARMOR == 0",
                near(AttributeInstance.Holder.of(entity, Attribute.GENERIC_ARMOR).getBaseValue(), 0.0d));
        first.setBaseValue(50.0d);
        check("Holder setBaseValue(50) read back through the other handle",
                near(second.getValue(), 50.0d));
        first.addModifier(new AttributeModifier("nexus:holder_add", 5.0d, ADD_NUMBER));
        check("Holder modifier visible through the other handle (55.0)",
                second.getModifiers().size() == 1 && near(second.getValue(), 55.0d));
        AttributeInstance otherEntity = AttributeInstance.Holder.of(new Object(), Attribute.GENERIC_MAX_HEALTH);
        check("Holder per-entity isolation (different entity → fresh instance, base 20)",
                otherEntity != first && near(otherEntity.getBaseValue(), 20.0d));
        AttributeInstance otherAttribute = AttributeInstance.Holder.of(entity, Attribute.GENERIC_MOVEMENT_SPEED);
        check("Holder per-attribute isolation (different attribute → different instance)",
                otherAttribute != first);
        AttributeInstance nullAttribute = AttributeInstance.Holder.of(entity, null);
        check("Holder.of(null attribute) → non-null empty instance (getAttribute null, base 0)",
                nullAttribute != null && nullAttribute.getAttribute() == null
                        && near(nullAttribute.getBaseValue(), 0.0d));

        // 3.4 Attributable 默认派发 + 无状态接口默认实现
        Attributable attributable = new Attributable() {
        };
        AttributeInstance viaAttributable = attributable.getAttribute(Attribute.GENERIC_MAX_HEALTH);
        check("Attributable.getAttribute(GENERIC_MAX_HEALTH) non-null (was null pre-R1-7)",
                viaAttributable != null);
        check("Attributable.getAttribute returns the same instance on repeat",
                viaAttributable == attributable.getAttribute(Attribute.GENERIC_MAX_HEALTH));
        check("Attributable.getAttribute(null) still returns non-null",
                attributable.getAttribute(null) != null);
        AttributeInstance stateless = new AttributeInstance() {
            @Override
            public Attribute getAttribute() {
                return Attribute.GENERIC_LUCK;
            }

            @Override
            public double getBaseValue() {
                return 1.0d;
            }

            @Override
            public void setBaseValue(double value) {
                // 无状态：不存值
            }
        };
        check("stateless impl: getModifiers() empty, not null",
                stateless.getModifiers() != null && stateless.getModifiers().isEmpty());
        check("stateless impl: getValue() == base", near(stateless.getValue(), 1.0d));
        checkNoThrow("stateless impl: addModifier is a no-op",
                () -> stateless.addModifier(new AttributeModifier("nexus:s", 1.0d, ADD_NUMBER)));
        check("stateless impl: getValue() unchanged after addModifier", near(stateless.getValue(), 1.0d));
        check("stateless impl: getModifier(Key) == null", stateless.getModifier(Key.key("nexus", "s")) == null);
    }

    // ==================== 4. Player / World / Server 签名反射 + 默认方法行为 ====================

    private static void testPlayerWorldServerSignatures() {
        section("Player / World / Server signatures (reflection, no NPE)");
        check("Player is an interface", Player.class.isInterface());
        check("World is an interface", World.class.isInterface());
        check("Server is an interface", Server.class.isInterface());
        check("Player extends net.kyori.adventure.audience.Audience (Paper invokeinterface guard)",
                Audience.class.isAssignableFrom(Player.class));
        check("Player extends CommandSender", CommandSender.class.isAssignableFrom(Player.class));
        check("Player extends HumanEntity / LivingEntity",
                HumanEntity.class.isAssignableFrom(Player.class)
                        && LivingEntity.class.isAssignableFrom(Player.class));

        // 4.1 方法签名存在（反射 getMethod：缺即 NSME；返回类型不符即形态错误）
        checkMethod("Player.sendActionBar(Component)", Player.class, "sendActionBar", void.class, Component.class);
        checkMethod("Player.sendActionBar(ComponentLike)", Player.class, "sendActionBar", void.class,
                ComponentLike.class);
        checkMethod("Player.sendMessage(Component)", Player.class, "sendMessage", void.class, Component.class);
        checkMethod("Player.showTitle(Title)", Player.class, "showTitle", void.class, Title.class);
        checkMethod("Player.getActivePotionEffects()", Player.class, "getActivePotionEffects",
                Collection.class);
        checkMethod("Player.getAttribute(Attribute)", Player.class, "getAttribute", AttributeInstance.class,
                Attribute.class);
        checkMethod("Player.addPotionEffect(PotionEffect)", Player.class, "addPotionEffect",
                boolean.class, PotionEffect.class);
        checkMethod("Player.hasPotionEffect(PotionEffectType)", Player.class, "hasPotionEffect",
                boolean.class, PotionEffectType.class);

        checkMethod("World.getBlockAt(int,int,int)", World.class, "getBlockAt", Block.class,
                int.class, int.class, int.class);
        checkMethod("World.getChunkAt(int,int)", World.class, "getChunkAt", Chunk.class, int.class, int.class);
        checkMethod("World.getChunkAtAsync(int,int,boolean)", World.class, "getChunkAtAsync",
                CompletableFuture.class, int.class, int.class, boolean.class);

        checkMethod("Server.getRegistry(Class)", Server.class, "getRegistry", Registry.class, Class.class);
        checkMethod("Server.getBanList(BanList$Type)", Server.class, "getBanList", BanList.class,
                BanList.Type.class);
        checkMethod("Server.getScoreboardManager()", Server.class, "getScoreboardManager",
                ScoreboardManager.class);
        checkMethod("Server.getWorld(String)", Server.class, "getWorld", World.class, String.class);
        checkMethod("Server.getWorld(UUID)", Server.class, "getWorld", World.class, java.util.UUID.class);
        check("BanList$Type is an enum with NAME/IP/PROFILE",
                BanList.Type.class.isEnum() && BanList.Type.values().length == 3
                        && BanList.Type.valueOf("NAME") != null && BanList.Type.valueOf("IP") != null
                        && BanList.Type.valueOf("PROFILE") != null);
        checkMethod("BanList.addBan(String,String,Date,String)", BanList.class, "addBan",
                BanEntry.class, String.class, String.class, Date.class, String.class);
        checkMethod("BanList.getBanEntry(String)", BanList.class, "getBanEntry", BanEntry.class, String.class);
        checkMethod("BanList.isBanned(String)", BanList.class, "isBanned", boolean.class, String.class);
        checkMethod("BanList.pardon(String)", BanList.class, "pardon", void.class, String.class);
        checkMethod("BanList.getBanEntries()", BanList.class, "getBanEntries", Set.class);

        // 4.2 Player 默认方法行为（动态代理 → invokeDefault，与 invokeinterface 同路径）
        Player player = proxy(Player.class, "Player");
        check("Player proxy created (no method clash in hierarchy)", player != null);
        checkNoThrow("Player.sendActionBar(Component) does not throw",
                () -> player.sendActionBar(Component.text("hello action bar")));
        checkNoThrow("Player.sendMessage(Component) does not throw",
                () -> player.sendMessage(Component.text("hello chat")));
        checkNoThrow("Player.sendActionBar(ComponentLike) does not throw",
                () -> player.sendActionBar((ComponentLike) () -> Component.text("lazy")));
        // 契约（以 Player.java 源码 Javadoc 为准）：Component 重载"静默丢弃"（含 null，不抛）；
        // ComponentLike 重载对 null 抛 NPE（与 adventure 契约一致）。
        checkNoThrow("Player.sendActionBar((Component) null) silently dropped (no throw)",
                () -> player.sendActionBar((Component) null));
        checkNoThrow("Player.sendMessage((Component) null) silently dropped (no throw)",
                () -> player.sendMessage((Component) null));
        checkThrows("Player.sendActionBar((ComponentLike) null) → NPE (adventure contract)",
                NullPointerException.class, () -> player.sendActionBar((ComponentLike) null));
        check("Player.getActivePotionEffects() non-null and empty initially",
                player.getActivePotionEffects() != null && player.getActivePotionEffects().isEmpty());
        check("Player.addPotionEffect(SPEED) returns true",
                player.addPotionEffect(PotionEffectType.SPEED.createEffect(100, 1)));
        check("Player.hasPotionEffect(SPEED) after add", player.hasPotionEffect(PotionEffectType.SPEED));
        check("Player.getActivePotionEffects() exposes the added SPEED effect",
                player.getActivePotionEffects().size() == 1
                        && player.getActivePotionEffects().iterator().next().getType() == PotionEffectType.SPEED);
        check("Player.getActivePotionEffects() is an unmodifiable snapshot",
                throwsUoe(() -> player.getActivePotionEffects().clear()));
        checkNoThrow("Player.removePotionEffect(SPEED) does not throw",
                () -> player.removePotionEffect(PotionEffectType.SPEED));
        check("Player.hasPotionEffect(SPEED) false after remove",
                !player.hasPotionEffect(PotionEffectType.SPEED));
        AttributeInstance playerAttribute = player.getAttribute(Attribute.GENERIC_MAX_HEALTH);
        check("Player.getAttribute(GENERIC_MAX_HEALTH) non-null with default base 20",
                playerAttribute != null && near(playerAttribute.getBaseValue(), 20.0d));
        playerAttribute.setBaseValue(40.0d);
        check("Player.getAttribute returns the same state holder (setBaseValue 40 read back as 40)",
                near(player.getAttribute(Attribute.GENERIC_MAX_HEALTH).getValue(), 40.0d));
        checkNoThrow("Player.getAttribute(null) does not throw", () -> player.getAttribute(null));

        // 4.3 World 默认方法行为（匿名子类仅实现 5 个抽象 getter）
        World world = new World() {
            @Override
            public String getName() {
                return "nexus_selftest";
            }

            @Override
            public File getWorldFolder() {
                return new File(".");
            }

            @Override
            public List<Player> getPlayers() {
                return Collections.emptyList();
            }

            @Override
            public WorldBorder getWorldBorder() {
                return null;
            }

            @Override
            public long getSeed() {
                return 0L;
            }
        };
        Block block = world.getBlockAt(100, 64, -29);
        check("World.getBlockAt(100,64,-29) non-null (was null pre-R1-7)", block != null);
        check("Block coords (100,64,-29)", block.getX() == 100 && block.getY() == 64 && block.getZ() == -29);
        check("Block.getWorld() == world", block.getWorld() == world);
        check("Block.getType() == AIR without NPE", block.getType() == Material.AIR);
        check("Block.isEmpty() for AIR", block.isEmpty());
        check("Block.getBlockData().getMaterial() == AIR",
                block.getBlockData() != null && block.getBlockData().getMaterial() == Material.AIR);
        Location location = block.getLocation();
        check("Block.getLocation() carries coords + world",
                location != null && location.getBlockX() == 100 && location.getBlockY() == 64
                        && location.getBlockZ() == -29 && location.getWorld() == world);
        check("Block.getChunk() → chunk (6,-2)",
                block.getChunk() != null && block.getChunk().getX() == 6 && block.getChunk().getZ() == -2);
        check("Block.getRelative(1,0,0).getX() == 101", block.getRelative(1, 0, 0).getX() == 101);
        check("Block.getRelative(BlockFace.UP).getY() == 65", block.getRelative(BlockFace.UP).getY() == 65);
        Chunk chunk = world.getChunkAt(6, -2);
        check("World.getChunkAt(6,-2) non-null with coords + world",
                chunk != null && chunk.getX() == 6 && chunk.getZ() == -2 && chunk.getWorld() == world);
        Block inChunk = chunk.getBlock(4, 64, 3);
        check("Chunk.getBlock(4,64,3) → world (100,64,-29)",
                inChunk.getX() == 100 && inChunk.getY() == 64 && inChunk.getZ() == -29);
        check("World.getChunkAt(x,z,true) delegates to sync path",
                world.getChunkAt(6, -2, true).getX() == 6);
        check("World.getChunkAtAsync(...) completes with the chunk",
                world.getChunkAtAsync(6, -2, false).join().getZ() == -2);

        // 4.4 Server 默认面（动态代理）：注册表 / 计分板 / 世界查找
        Server server = proxy(Server.class, "Server");
        check("Server proxy created", server != null);
        check("Server.getRegistry(Material.class) == Registry.MATERIAL",
                server.getRegistry(Material.class) == Registry.MATERIAL);
        check("Server.getRegistry(Sound.class) == Registry.SOUNDS",
                server.getRegistry(Sound.class) == Registry.SOUNDS);
        check("Server.getWorld(unknown) == null (lookup contract)", server.getWorld("nexus:none") == null);
        check("Server.getWorld(UUID) == null (lookup contract)",
                server.getWorld(java.util.UUID.randomUUID()) == null);
        check("Server.getScoreboardManager() non-null", server.getScoreboardManager() != null);
        check("ScoreboardManager.getMainScoreboard() non-null",
                server.getScoreboardManager().getMainScoreboard() != null);
        check("ScoreboardManager.getNewScoreboard() non-null",
                server.getScoreboardManager().getNewScoreboard() != null);
    }

    // ==================== 5. BanList 往返 ====================

    private static void testBanList() {
        section("BanList");
        // 5.1 无状态默认实现：永不 NPE
        BanList stateless = new BanList() {
        };
        check("stateless BanList.getBanEntries() empty, non-null",
                stateless.getBanEntries() != null && stateless.getBanEntries().isEmpty());
        check("stateless BanList.isBanned(x) false", !stateless.isBanned("x"));
        check("stateless BanList.getBanEntry(x) null", stateless.getBanEntry("x") == null);
        check("stateless BanList.addBan(...) returns null", stateless.addBan("x", "r", null, "s") == null);
        checkNoThrow("stateless BanList.pardon(x) no-op", () -> stateless.pardon("x"));

        // 5.2 Server#getBanList：有状态列表全链往返
        Server server = proxy(Server.class, "Server");
        check("Server proxy created for BanList", server != null);
        BanList names = server.getBanList(BanList.Type.NAME);
        check("Server.getBanList(NAME) non-null", names != null);
        check("initially isBanned(\"Notch\") false", !names.isBanned("Notch"));
        check("initially getBanEntry(\"Notch\") null", names.getBanEntry("Notch") == null);
        check("initially getBanEntries() empty", names.getBanEntries().isEmpty());

        BanEntry entry = names.addBan("Notch", "griefing", null, "server");
        check("addBan(...) returns a BanEntry", entry != null);
        check("addBan → isBanned true", names.isBanned("Notch"));
        check("addBan → getBanEntry target == \"Notch\"",
                names.getBanEntry("Notch") != null && "Notch".equals(names.getBanEntry("Notch").getTarget()));
        check("BanEntry reason/source/expiration round-trip",
                "griefing".equals(entry.getReason()) && "server".equals(entry.getSource())
                        && entry.getExpiration() == null);
        check("permanent BanEntry.hasExpired() false", !entry.hasExpired());
        check("getBanEntries() size 1 and contains entry",
                names.getBanEntries().size() == 1 && names.getBanEntries().contains(entry));
        check("getBanEntries() is unmodifiable", throwsUoe(() -> names.getBanEntries().clear()));
        check("other target stays unbanned", !names.isBanned("Steve"));
        check("isBanned(null) false", !names.isBanned(null));
        check("getBanEntry(null) null", names.getBanEntry(null) == null);

        names.pardon("Notch");
        check("pardon → isBanned false", !names.isBanned("Notch"));
        check("pardon → getBanEntry null", names.getBanEntry("Notch") == null);
        check("pardon → getBanEntries() empty", names.getBanEntries().isEmpty());
        checkNoThrow("pardon(unknown) no-op", () -> names.pardon("nobody"));
        checkNoThrow("pardon(null) no-op", () -> names.pardon(null));

        // 5.3 过期条目：hasExpired true、isBanned false、条目仍可查
        BanEntry expired = names.addBan("OldGriefer", "expired",
                new Date(System.currentTimeMillis() - 60_000L), "server");
        check("expired ban: hasExpired() true", expired.hasExpired());
        check("expired ban: isBanned false", !names.isBanned("OldGriefer"));
        check("expired ban: getBanEntry still retrievable", names.getBanEntry("OldGriefer") != null);

        // 5.4 类型隔离 + BanEntry 可写面
        BanList ips = server.getBanList(BanList.Type.IP);
        check("BanList.Type.IP list non-null", ips != null);
        names.addBan("Isolated", null, null, "server");
        check("NAME and IP lists are isolated", names.isBanned("Isolated") && !ips.isBanned("Isolated"));
        ips.addBan("127.0.0.1", "spam", null, "server");
        check("IP list add → isBanned, NAME list unaffected",
                ips.isBanned("127.0.0.1") && !names.isBanned("127.0.0.1"));
        BanEntry mutable = names.getBanEntry("Isolated");
        check("BanEntry from addBan with null reason: getReason() null", mutable != null && mutable.getReason() == null);
        mutable.setReason("updated");
        mutable.setSource("admin");
        mutable.setExpiration(null);
        check("BanEntry setters (reason/source) take effect",
                "updated".equals(mutable.getReason()) && "admin".equals(mutable.getSource()));
        checkNoThrow("BanEntry.save() no-op", mutable::save);
        check("BanEntry.toString() non-null", mutable.toString() != null);
    }

    // ==================== 6. 静态门面 / lookup ====================

    private static void testStaticFacades() {
        section("Static facades (Bukkit.getRegistry / Registry.lookup)");
        check("Bukkit.getRegistry(Material.class) == Registry.MATERIAL (unbound server)",
                Bukkit.getRegistry(Material.class) == Registry.MATERIAL);
        check("Bukkit.getRegistry(PotionEffectType.class) == Registry.EFFECT",
                Bukkit.getRegistry(PotionEffectType.class) == Registry.EFFECT);
        check("Bukkit.getRegistry(unknown) → non-null empty registry",
                Bukkit.getRegistry(Keyed.class) != null && count(Bukkit.getRegistry(Keyed.class)) == 0);

        check("Registry.lookup(Material.class) == MATERIAL", Registry.lookup(Material.class) == Registry.MATERIAL);
        check("Registry.lookup(Sound.class) == SOUNDS", Registry.lookup(Sound.class) == Registry.SOUNDS);
        check("Registry.lookup(PotionEffectType.class) == EFFECT",
                Registry.lookup(PotionEffectType.class) == Registry.EFFECT);
        check("Registry.lookup(Attribute.class) == ATTRIBUTE",
                Registry.lookup(Attribute.class) == Registry.ATTRIBUTE);
        check("Registry.lookup(Biome.class) == BIOME", Registry.lookup(Biome.class) == Registry.BIOME);
        check("Registry.lookup(EntityType.class) == ENTITY_TYPE",
                Registry.lookup(EntityType.class) == Registry.ENTITY_TYPE);
        check("Registry.lookup(Enchantment.class) == ENCHANTMENT",
                Registry.lookup(Enchantment.class) == Registry.ENCHANTMENT);
        check("Registry.lookup(Instrument.class) == INSTRUMENT",
                Registry.lookup(Instrument.class) == Registry.INSTRUMENT);
        check("Registry.lookup(Art.class) == ART", Registry.lookup(Art.class) == Registry.ART);
        check("Registry.lookup(Particle.class) == PARTICLE_TYPE",
                Registry.lookup(Particle.class) == Registry.PARTICLE_TYPE);
        check("Registry.lookup(GameEvent.class) == GAME_EVENT (empty)",
                Registry.lookup((Class) GameEvent.class) == Registry.GAME_EVENT);
        check("Registry.lookup(GameRule.class) == GAME_RULE (empty)",
                Registry.lookup((Class) GameRule.class) == Registry.GAME_RULE);
        check("Registry.lookup(DamageType.class) == DAMAGE_TYPE (empty)",
                Registry.lookup((Class) DamageType.class) == Registry.DAMAGE_TYPE);
        check("Registry.lookup(null) → non-null empty registry",
                Registry.lookup((Class) null) != null && count(Registry.lookup((Class) null)) == 0);
    }

    // ==================== 断言工具 ====================

    private static void section(String title) {
        System.out.println();
        System.out.println("== " + title + " ==");
    }

    private static void check(String name, boolean condition) {
        if (condition) {
            passed++;
            System.out.println("  ok   " + name);
        } else {
            fail(name, null);
        }
    }

    private static void checkNoThrow(String name, Thunk thunk) {
        try {
            thunk.run();
            passed++;
            System.out.println("  ok   " + name);
        } catch (Throwable thrown) {
            fail(name, "threw " + thrown);
        }
    }

    private static void checkThrows(String name, Class<? extends Throwable> expected, Thunk thunk) {
        try {
            thunk.run();
            fail(name, "expected " + expected.getSimpleName() + " but nothing was thrown");
        } catch (Throwable thrown) {
            Throwable root = thrown;
            while (root.getCause() != null && root.getCause() != root) {
                root = root.getCause();
            }
            if (expected.isInstance(root)) {
                passed++;
                System.out.println("  ok   " + name);
            } else {
                fail(name, "expected " + expected.getSimpleName() + " but got " + thrown);
            }
        }
    }

    private static boolean throwsUoe(Thunk thunk) {
        try {
            thunk.run();
            return false;
        } catch (UnsupportedOperationException expected) {
            return true;
        } catch (Throwable other) {
            return false;
        }
    }

    private static boolean near(double expected, double actual) {
        return Math.abs(expected - actual) < 1.0e-9d;
    }

    private static void checkMethod(String name, Class<?> owner, String method, Class<?> returnType,
            Class<?>... params) {
        try {
            Method found = owner.getMethod(method, params);
            check(name + " exists", Objects.equals(found.getReturnType(), returnType));
        } catch (NoSuchMethodException missing) {
            fail(name + " exists", missing.toString());
        }
    }

    private static void fail(String name, String detail) {
        String line = name + (detail == null ? "" : " -> " + detail);
        FAILURES.add(line);
        System.out.println("  FAIL " + line);
    }

    /**
     * 接口动态代理：默认方法经 {@code invokeDefault} 执行（与插件 invokeinterface 命中路径一致）；
     * 抽象方法不被调用（调用即 UnsupportedOperationException，便于定位意外路径）。
     */
    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, String label) {
        InvocationHandler handler = (instance, method, args) -> {
            if (method.isDefault()) {
                return InvocationHandler.invokeDefault(instance, method, args);
            }
            switch (method.getName()) {
                case "toString":
                    return label + "$Proxy";
                case "hashCode":
                    return System.identityHashCode(instance);
                case "equals":
                    return instance == args[0];
                default:
                    // 自检专用 fail-fast：抽象方法被意外调用即断言失败（非产品 UOE 桩）
                    throw new AssertionError(
                            label + " proxy: abstract method not expected here: " + method);
            }
        };
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler);
    }
}
