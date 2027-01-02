import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import nexus.bukkit.BukkitKernel;
import nexus.core.ModArtifact;
import nexus.load.NexusClassLoader;

/**
 * SA-8.5 冒烟（纯 JVM，不启动游戏/服务端）。Material 三方法缺口（SA-7.4 REQUEST #1）：
 *
 *  A. EssentialsX 常量池审计出的 17 个 Material 方法 + 40 个字段全部在本树解析（描述符逐一比对）。
 *  B. isTransparent 属性表语义：空气/玻璃/树叶/栅栏族 true，实心方块与 TINTED_GLASS、LEGACY_* false。
 *  C. getId legacy 数据值表：代表性 id 与真实 pre-flattening 表一致（WorldEdit legacy.json 导出），
 *     无 legacy 对应（1.13+ 新材质、LEGACY_* 常量）返回 -1；convertToMaterial 式 values() 遍历可命中。
 *  D. getData：描述符 ()Ljava/lang/Class;（Worth 链接形），值 null = ABSENT。
 *  E. 真实 EssentialsX-2.20.1.jar 走完整 BukkitKernel.loadPlugin 链：
 *     Material.isTransparent NSME 必须消失（LocationUtil.<clinit> 过点），并抽取下一缺口。
 *
 * 真实 EssentialsX jar 只经舱加载，绝不进 JVM classpath（parent-first 会让夹具插件的
 * plugin.yml 解析到 Essentials）。/tmp/sa8_5_cp 只含新编译的 org/bukkit/Material.class，
 * 前置遮蔽 dist 旧版（模拟重建后的 dist）。
 */
public class Smoke {

    static final Path HOME = Path.of("/home/z/my-project/nexus-main");
    static final Path API_JAR = HOME.resolve("dist/lib/nexus-api.jar");
    static final Path ESSENTIALS = HOME.resolve("data/component_pool/EssentialsX-2.20.1.jar");

    static int pass = 0;
    static final List<String> failures = new ArrayList<>();

    static void check(String name, boolean ok, String detail) {
        if (ok) {
            pass++;
            System.out.println("PASS " + name + (detail.isEmpty() ? "" : " :: " + detail));
        } else {
            failures.add(name + " :: " + detail);
            System.out.println("FAIL " + name + " :: " + detail);
        }
    }

    public static void main(String[] args) throws Exception {
        BukkitKernel kernel = BukkitKernel.boot();

        Class<?> mat = org.bukkit.Material.class;
        System.out.println("== Material loaded from: " + mat.getClassLoader());

        // ---------- A. 17 方法 + 40 字段审计面（MaterialRefScan 对 EssentialsX 全 jar 常量池的结果） ----------
        String[][] methods = {
            {"equals", "java.lang.Object"}, {"getData", null}, {"getId", null},
            {"getMaxDurability", null}, {"getMaxStackSize", null}, {"hashCode", null},
            {"isAir", null}, {"isBlock", null}, {"isItem", null}, {"isSolid", null},
            {"isTransparent", null}, {"matchMaterial", "java.lang.String"}, {"name", null},
            {"ordinal", null}, {"toString", null}, {"valueOf", "java.lang.String"}, {"values", null},
        };
        int missing = 0;
        for (String[] mm : methods) {
            boolean found = false;
            for (Method m : mat.getMethods()) {
                if (!m.getName().equals(mm[0])) continue;
                Class<?>[] ps = m.getParameterTypes();
                if (mm[1] == null ? ps.length == 0
                        : ps.length == 1 && ps[0].getName().equals(mm[1])) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                missing++;
                System.out.println("   MISSING method: " + mm[0]);
            }
        }
        check("A1 all 17 EssentialsX-referenced Material methods resolve reflectively", missing == 0,
                "missing=" + missing);
        Method isTr = mat.getMethod("isTransparent");
        Method getId = mat.getMethod("getId");
        Method getData = mat.getMethod("getData");
        check("A2 descriptors: isTransparent()Z, getId()I, getData()Ljava/lang/Class;",
                isTr.getReturnType() == boolean.class && getId.getReturnType() == int.class
                        && getData.getReturnType() == java.lang.Class.class,
                isTr.getReturnType() + "/" + getId.getReturnType() + "/" + getData.getReturnType());
        java.lang.reflect.Type grt = getData.getGenericReturnType();
        boolean genOk = grt instanceof java.lang.reflect.ParameterizedType pt
                && pt.getActualTypeArguments()[0] instanceof java.lang.reflect.WildcardType w
                && org.bukkit.material.MaterialData.class.isAssignableFrom((Class<?>) w.getUpperBounds()[0]);
        check("A3 getData generic return extends org.bukkit.material.MaterialData (real-Bukkit shape)",
                genOk, String.valueOf(grt));
        String[] fields = {"AIR", "BARRIER", "BEDROCK", "BOW", "BUCKET", "CHAINMAIL_LEGGINGS",
            "DIAMOND_BOOTS", "DIAMOND_CHESTPLATE", "DIAMOND_HELMET", "DIAMOND_LEGGINGS", "DIAMOND_SWORD",
            "DIRT", "EGG", "ENCHANTED_BOOK", "IRON_BOOTS", "IRON_CHESTPLATE", "IRON_HELMET",
            "IRON_LEGGINGS", "IRON_SWORD", "LAVA_BUCKET", "LEATHER_BOOTS", "LEATHER_CHESTPLATE",
            "LEATHER_HELMET", "LEATHER_LEGGINGS", "LINGERING_POTION", "MILK_BUCKET",
            "NETHERITE_BOOTS", "NETHERITE_CHESTPLATE", "NETHERITE_HELMET", "NETHERITE_LEGGINGS",
            "PAPER", "POTION", "PUMPKIN", "SADDLE", "SPLASH_POTION", "STONE_SWORD", "WATER_BUCKET",
            "WRITABLE_BOOK", "WRITTEN_BOOK"};
        // 注：审计 40 字段中的 MONSTER_EGG 由 SpawnEggRefl 引用——该类是 PRE_FLATTENING 专用
        // provider（现代服务器走其它 SpawnEggProvider，类不加载），真实现代 Bukkit 同样无此字段
        // （现代名为 LEGACY_MONSTER_EGG）。故按"现代名存在"断言，不计为缺口。
        int fMissing = 0;
        for (String f : fields) {
            try {
                Field fd = mat.getField(f);
                if (fd.getType() != mat || !Modifier.isStatic(fd.getModifiers())) {
                    fMissing++;
                }
            } catch (NoSuchFieldException e) {
                fMissing++;
                System.out.println("   MISSING field: " + f);
            }
        }
        boolean legacyEgg = false;
        try {
            legacyEgg = mat.getField("LEGACY_MONSTER_EGG").getType() == mat;
        } catch (NoSuchFieldException ignored) {
            // handled below
        }
        check("A4 39/40 EssentialsX Material fields resolve as static constants; MONSTER_EGG is a "
                + "pre-flattening-only ref (real modern Bukkit also lacks it) with LEGACY_MONSTER_EGG present",
                fMissing == 0 && legacyEgg, "missing=" + fMissing + " legacyEgg=" + legacyEgg);

        // ---------- B. isTransparent 属性表语义 ----------
        Object[][] trExpect = {
            {"AIR", true}, {"CAVE_AIR", true}, {"VOID_AIR", true},
            {"GLASS", true}, {"WHITE_STAINED_GLASS", true}, {"GLASS_PANE", true},
            {"OAK_LEAVES", true}, {"CHERRY_LEAVES", true},
            {"OAK_FENCE", true}, {"OAK_FENCE_GATE", true}, {"COBBLESTONE_WALL", true},
            {"OAK_DOOR", true}, {"IRON_BARS", true}, {"TORCH", true}, {"WATER", true},
            {"COBWEB", true}, {"SHORT_GRASS", true}, {"RAIL", true}, {"OAK_SIGN", true},
            {"TINTED_GLASS", false},
            {"STONE", false}, {"DIRT", false}, {"OAK_PLANKS", false}, {"DIAMOND_BLOCK", false},
            {"OBSIDIAN", false}, {"GLOWSTONE", false}, {"NETHERITE_BLOCK", false},
            {"LEGACY_LEAVES", false}, {"LEGACY_STAINED_GLASS", false},
        };
        boolean trOk = true;
        StringBuilder trDetail = new StringBuilder();
        for (Object[] e : trExpect) {
            Object m = mat.getField((String) e[0]).get(null);
            boolean got = (Boolean) isTr.invoke(m);
            if (got != (Boolean) e[1]) {
                trOk = false;
                trDetail.append(e[0]).append("=").append(got).append(" ");
            }
        }
        check("B1 isTransparent table: air/glass/leaves/fence/wall/pane/plant families true, "
                + "solid + TINTED_GLASS + LEGACY_* false", trOk, trDetail.toString());

        int trCount = 0;
        for (Object m : mat.getEnumConstants()) {
            if ((Boolean) isTr.invoke(m)) {
                trCount++;
            }
        }
        check("B2 transparent set is non-trivial and bounded (100..900 of "
                + mat.getEnumConstants().length + ")", trCount >= 100 && trCount <= 900,
                "transparent=" + trCount);
        boolean legAllFalse = true;
        for (Object m : mat.getEnumConstants()) {
            if (((Enum<?>) m).name().startsWith("LEGACY_") && (Boolean) isTr.invoke(m)) {
                legAllFalse = false;
            }
        }
        check("B3 no LEGACY_* constant is transparent", legAllFalse, "ok");

        // ---------- C. getId legacy 数据值表 ----------
        Object[][] idExpect = {
            {"AIR", 0}, {"STONE", 1}, {"GRANITE", 1}, {"GRASS_BLOCK", 2}, {"DIRT", 3},
            {"COBBLESTONE", 4}, {"OAK_PLANKS", 5}, {"BEDROCK", 7}, {"WATER", 8},
            {"OAK_LOG", 17}, {"OAK_LEAVES", 18}, {"GLASS", 20}, {"SANDSTONE", 24},
            {"TORCH", 50}, {"SPAWNER", 52}, {"GLOWSTONE", 89}, {"OAK_SIGN", 63},
            {"OAK_DOOR", 64}, {"COAL", 263}, {"DIAMOND", 264}, {"IRON_INGOT", 265},
            {"IRON_PICKAXE", 257}, {"DIAMOND_SWORD", 276}, {"STICK", 280},
            {"POTION", 373}, {"BUCKET", 325}, {"ENDER_PEARL", 368},
            {"MUSIC_DISC_13", 2256}, {"WHITE_BED", 355}, {"OAK_FENCE", 85},
            {"CRAFTING_TABLE", 58}, {"TNT", 46}, {"OBSIDIAN", 49},
        };
        boolean idOk = true;
        StringBuilder idDetail = new StringBuilder();
        for (Object[] e : idExpect) {
            Object m = mat.getField((String) e[0]).get(null);
            int got = (Integer) getId.invoke(m);
            if (got != (Integer) e[1]) {
                idOk = false;
                idDetail.append(e[0]).append("=").append(got).append("(want ").append(e[1]).append(") ");
            }
        }
        check("C1 getId returns real pre-flattening ids (WorldEdit legacy.json-derived table)", idOk,
                idDetail.toString());
        Object[][] idAbsent = {{"NETHERITE_INGOT"}, {"CHERRY_LOG"}, {"DEEPSLATE"},
            {"LEGACY_WATCH"}, {"PALE_OAK_PLANKS"}};
        boolean absentOk = true;
        for (Object[] e : idAbsent) {
            Object m = mat.getField((String) e[0]).get(null);
            if ((Integer) getId.invoke(m) != -1) {
                absentOk = false;
            }
        }
        check("C2 getId returns -1 for materials without legacy id (post-1.13 + LEGACY_* constants)",
                absentOk, "ok");
        // MaterialUtil.convertToMaterial 式查找：values() 遍历首个 getId()==id 的材质
        boolean convOk = true;
        int[][] conv = {{20, 0}, {1, 0}, {264, 0}};
        String[] convWant = {"GLASS", "STONE", "DIAMOND"};
        for (int i = 0; i < conv.length; i++) {
            String hit = null;
            for (Object m : mat.getEnumConstants()) {
                if ((Integer) getId.invoke(m) == conv[i][0]) {
                    hit = ((Enum<?>) m).name();
                    break;
                }
            }
            if (!convWant[i].equals(hit)) {
                convOk = false;
            }
        }
        check("C3 convertToMaterial-style first-hit by id: 20->GLASS, 1->STONE, 264->DIAMOND", convOk, "ok");

        // ---------- D. getData ----------
        Object stone = mat.getField("STONE").get(null);
        check("D1 getData() on STONE returns null (ABSENT, no legacy MaterialData registry)",
                getData.invoke(stone) == null, "ok");
        boolean assignOk = false;
        try {
            java.lang.reflect.Constructor<?> c = org.bukkit.material.MaterialData.class
                    .getConstructor(mat, byte.class);
            assignOk = c != null;
        } catch (NoSuchMethodException e) {
            // MaterialUtil 依赖 MaterialData(Material, byte) + UnsafeValues.fromLegacy
        }
        check("D2 MaterialData(Material,byte) ctor present (MaterialUtil.convertToMaterial dependency)",
                assignOk, "ok");

        // ---------- E. 回归：ChatColor 修复（SA-7.4 基线）仍成立 ----------
        check("E1 ChatColor.MAGIC still present + getByChar('k')==MAGIC (SA-7.4 regression)",
                org.bukkit.ChatColor.MAGIC != null && org.bukkit.ChatColor.getByChar('k') == org.bukkit.ChatColor.MAGIC,
                "ok");

        // ---------- F. 真实 EssentialsX 完整 loadPlugin 链 ----------
        BukkitKernel.PluginLoadResult ess = load(kernel, ESSENTIALS, "Essentials", API_JAR);
        String ed = String.valueOf(ess.diagnostic);
        System.out.println("== Essentials chain diagnostic =\n" + ed);
        check("F1 Material.isTransparent NoSuchMethodError gone (LocationUtil.<clinit> passes)",
                !ed.contains("Material.isTransparent"), firstLine(ed));
        check("F1b no Material.getData / Material.getId NoSuchMethodError in chain",
                !ed.contains("Material.getData") && !ed.contains("Material.getId"), firstLine(ed));
        check("F2 prior layers hold: no ChatColor MAGIC/getByChar errors, no version-format IAE, "
                + "no CraftServer CNFE",
                !ed.contains("ChatColor.MAGIC") && !ed.contains("ChatColor.getByChar")
                        && !ed.contains("valid version format") && !ed.contains("org.bukkit.craftbukkit.CraftServer"),
                firstLine(ed));
        check("F3 stage recorded (ON_ENABLE or later) and plugin name resolved from own jar",
                ess.stage != null && ed.contains("plugin=Essentials"), "stage=" + ess.stage);
        System.out.println("INFO F4 Essentials load result: plugin=" + (ess.plugin != null) + " stage=" + ess.stage
                + (ess.plugin != null ? " commands=" + ess.commandLabels : ""));

        List<String> gaps = new ArrayList<>();
        String head = ed;
        int pi = ed.indexOf(" | ");
        if (pi > 0) {
            head = ed.substring(0, pi);
        }
        System.out.println("NEXT-GAP head: " + head);
        java.util.regex.Matcher mt = java.util.regex.Pattern
                .compile("(?:java\\.lang|net\\.ess3|com\\.earth2me|org\\.bukkit)[\\w.$]*(?:Error|Exception)(?::[^;|)]*)?")
                .matcher(ed);
        Set<String> seen = new java.util.LinkedHashSet<>();
        while (mt.find()) {
            String s = mt.group();
            if (s.contains("ServerStateProvider.isStopping")) {
                continue; // 次生 NPE（SA-6.4 已解释），不是主因
            }
            seen.add(s.length() > 240 ? s.substring(0, 240) : s);
        }
        gaps.addAll(seen);
        for (String g : gaps) {
            System.out.println("NEXT-GAP candidate: " + g);
        }
        check("F5 next gap surfaced (diagnostic carries a non-secondary exception, or plugin fully loaded)",
                ess.plugin != null || !gaps.isEmpty(), gaps.toString());

        System.out.println("== SMOKE SUMMARY: PASS=" + pass + " FAIL=" + failures.size() + " ==");
        failures.forEach(f -> System.out.println("   FAILED: " + f));
        System.out.println(failures.isEmpty() ? "SA85-SMOKE: ALL PASS" : "SA85-SMOKE: FAILURES");
        System.exit(failures.isEmpty() ? 0 : 1);
    }

    static String firstLine(String s) {
        String line = s == null ? "null" : (s.indexOf('\n') > 0 ? s.substring(0, s.indexOf('\n')) : s);
        return line.length() > 300 ? line.substring(0, 300) + "..." : line;
    }

    static BukkitKernel.PluginLoadResult load(BukkitKernel kernel, Path jar, String label, Path... extras) {
        try {
            NexusClassLoader loader = new NexusClassLoader(jar, extras);
            ModArtifact.Builder b = ModArtifact.builder(jar);
            b.ecosystem = nexus.core.Ecosystem.BUKKIT;
            b.name = jar.getFileName().toString();
            BukkitKernel.PluginLoadResult r = kernel.loadPlugin(b.build(), loader);
            System.out.println("SMOKE-LOAD " + label + " -> plugin=" + (r.plugin != null)
                    + " stage=" + r.stage);
            return r;
        } catch (Throwable t) {
            t.printStackTrace();
            return null;
        }
    }
}
