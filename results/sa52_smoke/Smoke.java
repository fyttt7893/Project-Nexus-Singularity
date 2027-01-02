import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import net.minecraftforge.common.ForgeConfigSpec;

/** SA-5.2 冒烟：ForgeConfigSpec$Builder define 族重载面 + 行为断言。 */
public class Smoke {

    static int pass = 0;
    static int fail = 0;
    static List<String> failures = new ArrayList<>();

    static void check(String name, boolean ok, String detail) {
        if (ok) {
            pass++;
            System.out.println("PASS " + name + (detail.isEmpty() ? "" : " :: " + detail));
        } else {
            fail++;
            failures.add(name + " :: " + detail);
            System.out.println("FAIL " + name + " :: " + detail);
        }
    }

    /** Class -> JVM 描述符段（禁止手写描述符字符串——本轮冒烟教训）。 */
    static String d(Class<?> c) {
        if (c == void.class) {
            return "V";
        }
        if (c.isPrimitive()) {
            if (c == int.class) {
                return "I";
            }
            if (c == long.class) {
                return "J";
            }
            if (c == double.class) {
                return "D";
            }
            if (c == float.class) {
                return "F";
            }
            if (c == boolean.class) {
                return "Z";
            }
            if (c == byte.class) {
                return "B";
            }
            if (c == short.class) {
                return "S";
            }
            if (c == char.class) {
                return "C";
            }
        }
        if (c.isArray()) {
            return "[" + d(c.getComponentType());
        }
        return "L" + c.getName().replace('.', '/') + ";";
    }

    /** name + 擦除 desc（javap Methodref 同口径；参数用真实 Class 构造）。 */
    static String ref(String name, Class<?> ret, Class<?>... params) {
        StringBuilder sb = new StringBuilder(name).append(':').append('(');
        for (Class<?> p : params) {
            sb.append(d(p));
        }
        return sb.append(')').append(d(ret)).toString();
    }

    /** 从反射 Method 生成同口径引用串。 */
    static String refOf(Method m) {
        return ref(m.getName(), m.getReturnType(), m.getParameterTypes());
    }

    /** 模拟 config 文件读回路径：向 spec 值表写入原始（未解析）值。 */
    @SuppressWarnings("unchecked")
    static void rawSet(ForgeConfigSpec.ConfigValue<?> cv, Object raw) throws Exception {
        java.lang.reflect.Field specF = ForgeConfigSpec.ConfigValue.class.getDeclaredField("spec");
        specF.setAccessible(true);
        java.lang.reflect.Field pathF = ForgeConfigSpec.ConfigValue.class.getDeclaredField("path");
        pathF.setAccessible(true);
        java.lang.reflect.Field valuesF = ForgeConfigSpec.class.getDeclaredField("values");
        valuesF.setAccessible(true);
        ((java.util.Map<String, Object>) valuesF.get(specF.get(cv))).put((String) pathF.get(cv), raw);
    }

    public static void main(String[] args) throws Exception {
        Class<?> builder = Class.forName("net.minecraftforge.common.ForgeConfigSpec$Builder");
        Class<?> cvClass = ForgeConfigSpec.ConfigValue.class;
        Class<?> boolClass = ForgeConfigSpec.BooleanValue.class;
        Class<?> intClass = ForgeConfigSpec.IntValue.class;
        Class<?> longClass = ForgeConfigSpec.LongValue.class;
        Class<?> doubleClass = ForgeConfigSpec.DoubleValue.class;
        Class<?> enumClass = ForgeConfigSpec.EnumValue.class;
        Class<?> enumGetMethod = com.electronwill.nightconfig.core.EnumGetMethod.class;

        // ---------- 1. 反射枚举 define* 方法 ----------
        Set<String> defineMethods = new TreeSet<>();
        int defineCount = 0;
        for (Method m : builder.getDeclaredMethods()) {
            if (!m.getName().startsWith("define") || m.isSynthetic() || m.isBridge()
                    || !Modifier.isPublic(m.getModifiers())) {
                continue;
            }
            defineCount++;
            defineMethods.add(m.getName() + "(" + Arrays.toString(m.getParameterTypes()).replace("class ", "")
                    + ") -> " + m.getReturnType().getSimpleName());
        }
        System.out.println("== Builder define* public methods: " + defineCount + " ==");
        defineMethods.forEach(s -> System.out.println("   " + s));

        // ---------- 2. 真实 Forge mod 字节码引用面对齐（component_pool javap Methodref 实录） ----------
        String[][] modRefs = {
            {ref("define", cvClass, String.class, Object.class), "Mekanism/IE/FD/balm"},
            {ref("define", cvClass, String.class, Object.class, java.util.function.Predicate.class), "Mekanism(NSME Top-2 根修)"},
            {ref("define", boolClass, String.class, boolean.class), "Mekanism/IE/FD/Botania/balm"},
            {ref("defineInRange", intClass, String.class, int.class, int.class, int.class), "Mekanism/IE/Botania"},
            {ref("defineInRange", doubleClass, String.class, double.class, double.class, double.class), "Mekanism/IE/Botania/FD"},
            {ref("defineInRange", longClass, String.class, long.class, long.class, long.class), "Mekanism"},
            {ref("defineEnum", enumClass, String.class, Enum.class), "Mekanism/IE/balm"},
            {ref("defineEnum", enumClass, String.class, Enum.class, enumGetMethod), "balm(BalmForgeConfig)"},
            {ref("defineList", cvClass, String.class, List.class, java.util.function.Predicate.class), "Botania/IE/FD"},
            {ref("defineListAllowEmpty", cvClass, String.class, java.util.function.Supplier.class,
                    java.util.function.Predicate.class), "Mekanism"},
            {ref("defineListAllowEmpty", cvClass, List.class, java.util.function.Supplier.class,
                    java.util.function.Predicate.class), "Mekanism"},
            {ref("defineListAllowEmpty", cvClass, String.class, List.class,
                    java.util.function.Predicate.class), "balm(ConfiguredList/Set)"},
        };
        Set<String> haveRefs = new LinkedHashSet<>();
        for (Method m : builder.getDeclaredMethods()) {
            if (m.isSynthetic() || m.isBridge() || !m.getName().startsWith("define")) {
                continue;
            }
            haveRefs.add(refOf(m));
        }
        int aligned = 0;
        for (String[] r : modRefs) {
            boolean ok = haveRefs.contains(r[0]);
            check("MODREF " + r[0] + " [" + r[1] + "]", ok, ok ? "PRESENT" : "MISSING");
            if (ok) {
                aligned++;
            }
        }
        System.out.println("== mod-linkage alignment: " + aligned + "/" + modRefs.length + " ==");

        // ---------- 3. 真实 Forge define 族全量存在性 ----------
        List<String> canonical = Arrays.asList(
                ref("define", cvClass, String.class, Object.class),
                ref("define", cvClass, String.class, Object.class, java.util.function.Predicate.class),
                ref("define", cvClass, String.class, Object.class, Object.class, Object.class),
                ref("define", boolClass, String.class, boolean.class),
                ref("define", boolClass, String.class, boolean.class, boolean.class),
                ref("define", boolClass, List.class, boolean.class),
                ref("defineInRange", intClass, String.class, int.class, int.class, int.class),
                ref("defineInRange", longClass, String.class, long.class, long.class, long.class),
                ref("defineInRange", doubleClass, String.class, double.class, double.class, double.class),
                ref("defineInRange", intClass, List.class, int.class, int.class, int.class),
                ref("defineInRange", longClass, List.class, long.class, long.class, long.class),
                ref("defineInRange", doubleClass, List.class, double.class, double.class, double.class),
                ref("defineInRange", cvClass, String.class, Object.class, Object.class, Object.class),
                ref("defineInRange", cvClass, String.class, Object.class, Object.class, Object.class, Class.class),
                ref("defineInList", cvClass, String.class, Object.class, java.util.Collection.class),
                ref("defineInList", cvClass, List.class, Object.class, java.util.Collection.class),
                ref("defineEnum", enumClass, String.class, Enum.class),
                ref("defineEnum", enumClass, String.class, Enum.class, java.util.Collection.class),
                ref("defineEnum", enumClass, String.class, Enum.class, Enum[].class),
                ref("defineEnum", enumClass, String.class, Enum.class, java.util.function.Predicate.class),
                ref("defineEnum", enumClass, String.class, Enum.class, enumGetMethod),
                ref("defineEnum", enumClass, List.class, Enum.class),
                ref("defineEnum", enumClass, List.class, Enum.class, java.util.Collection.class),
                ref("defineEnum", enumClass, List.class, Enum.class, java.util.function.Predicate.class),
                ref("defineEnum", enumClass, List.class, Enum.class, enumGetMethod),
                ref("defineList", cvClass, String.class, List.class, java.util.function.Predicate.class),
                ref("defineList", cvClass, List.class, List.class, java.util.function.Predicate.class),
                ref("defineListAllowEmpty", cvClass, String.class, java.util.function.Supplier.class,
                        java.util.function.Predicate.class),
                ref("defineListAllowEmpty", cvClass, List.class, java.util.function.Supplier.class,
                        java.util.function.Predicate.class),
                ref("defineListAllowEmpty", cvClass, String.class, List.class,
                        java.util.function.Predicate.class),
                ref("defineListAllowEmpty", cvClass, List.class, List.class,
                        java.util.function.Predicate.class));
        int canonOk = 0;
        for (String c : canonical) {
            if (haveRefs.contains(c)) {
                canonOk++;
            } else {
                check("CANON " + c, false, "MISSING");
            }
        }
        check("CANONICAL define family (" + canonical.size() + " forms)", canonOk == canonical.size(),
                canonOk + "/" + canonical.size());

        // ---------- 4. 行为断言（define 族真实注册 + 校验语义） ----------
        long probeBefore = nexus.runtime.BehaviorProbe.recordedCount();

        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();

        // T1: define(String, Object, Predicate) —— NSME Top-2 根修点
        ForgeConfigSpec.ConfigValue<String> t1 = b.define("t1", "default", v -> v instanceof String s
                && s.length() <= 8);
        check("T1 define(S,O,Pred) returns ConfigValue w/ default", t1 != null
                && "default".equals(t1.get()), "get()=" + t1.get());
        t1.set("ok-value");
        check("T1 validator accepts valid", "ok-value".equals(t1.get()), "get()=" + t1.get());
        t1.set("this-value-is-way-too-long!!");
        check("T1 validator rejects invalid -> default", "default".equals(t1.get()), "get()=" + t1.get());

        // T2: define(String, T, T, T) 区间
        ForgeConfigSpec.ConfigValue<Integer> t2 = b.define("t2", 50, 0, 100);
        t2.set(150);
        check("T2 define(S,T,T,T) rejects out-of-range", Integer.valueOf(50).equals(t2.get()),
                "get()=" + t2.get());
        t2.set(75);
        check("T2 range accepts in-range", Integer.valueOf(75).equals(t2.get()), "get()=" + t2.get());

        // T3: defineInRange int/List/generic(Class)
        ForgeConfigSpec.IntValue t3a = b.defineInRange("t3a", 5, 1, 10);
        t3a.set(99);
        check("T3 defineInRange(S,III) invalid -> default", Integer.valueOf(5).equals(t3a.get()),
                "get()=" + t3a.get());
        ForgeConfigSpec.IntValue t3b = b.defineInRange(List.of("cat", "t3b"), 5, 1, 10);
        check("T3 defineInRange(List,III) registers", t3b != null && t3b.get() == 5, "get()=" + t3b.get());
        ForgeConfigSpec.ConfigValue<Float> t3c = b.defineInRange("t3c", 2.5f, 0f, 5f, Float.class);
        t3c.set(9.9f);
        check("T3 defineInRange(S,T,T,T,Class) range", Float.valueOf(2.5f).equals(t3c.get()), "get()=" + t3c.get());

        // T4: defineInList
        ForgeConfigSpec.ConfigValue<String> t4 = b.defineInList("t4", "A", List.of("A", "B"));
        t4.set("B");
        check("T4 defineInList accepts member", "B".equals(t4.get()), "get()=" + t4.get());
        t4.set("C");
        check("T4 defineInList rejects non-member -> default", "A".equals(t4.get()), "get()=" + t4.get());

        // T5/T6: defineEnum + EnumGetMethod
        ForgeConfigSpec.EnumValue<Color> t5 = b.defineEnum("t5", Color.RED,
                com.electronwill.nightconfig.core.EnumGetMethod.NAME_IGNORECASE);
        rawSet(t5, "blue");
        check("T5 defineEnum EnumGetMethod NAME_IGNORECASE", Color.BLUE.equals(t5.get()), "get()=" + t5.get());
        ForgeConfigSpec.EnumValue<Color> t6 = b.defineEnum("t6", Color.RED,
                com.electronwill.nightconfig.core.EnumGetMethod.ORDINAL_OR_NAME);
        rawSet(t6, "1");
        check("T6 defineEnum ORDINAL_OR_NAME ordinal", Color.BLUE.equals(t6.get()), "get()=" + t6.get());
        rawSet(t6, "GREEN");
        check("T6 defineEnum ORDINAL_OR_NAME name", Color.GREEN.equals(t6.get()), "get()=" + t6.get());
        ForgeConfigSpec.EnumValue<Color> t6b = b.defineEnum("t6b", Color.RED, List.of(Color.RED));
        rawSet(t6b, "BLUE");
        check("T6b defineEnum Collection restricts", Color.RED.equals(t6b.get()), "get()=" + t6b.get());

        // T7: defineList —— 默认值必须以 List 形态取回（历史 String 默认值 CCE 根修点）
        ForgeConfigSpec.ConfigValue<List<? extends String>> t7 = b.defineList("t7",
                List.of("a", "b"), v -> v instanceof String s && s.length() <= 3);
        Object got7 = t7.get();
        check("T7 defineList default is List (no CCE)", got7 instanceof List<?> l
                && l.size() == 2 && l.contains("a"), "get()=" + got7 + " ("
                + (got7 == null ? "null" : got7.getClass().getSimpleName()) + ")");
        t7.set(List.of("a", "toolong"));
        check("T7 defineList element validator rejects -> default",
                t7.get().equals(List.of("a", "b")), "get()=" + t7.get());
        t7.set(List.of("x", "y"));
        check("T7 defineList element validator accepts", t7.get().equals(List.of("x", "y")),
                "get()=" + t7.get());

        // T8: defineListAllowEmpty（balm List 形态 + Supplier 双形态）
        ForgeConfigSpec.ConfigValue<List<? extends String>> t8a = b.defineListAllowEmpty("t8a",
                List.of(), (java.util.function.Predicate<Object>) v -> true);
        check("T8a defineListAllowEmpty(S,List,Pred) empty default",
                t8a.get() instanceof List<?> l && l.isEmpty(), "get()=" + t8a.get());
        ForgeConfigSpec.ConfigValue<List<? extends String>> t8b = b.defineListAllowEmpty("t8b",
                (java.util.function.Supplier<List<? extends String>>) () -> List.of("s"), v -> true);
        check("T8b defineListAllowEmpty(S,Supplier,Pred)", t8b.get().equals(List.of("s")), "get()=" + t8b.get());
        ForgeConfigSpec.ConfigValue<List<? extends String>> t8c = b.defineListAllowEmpty(
                List.of("nested", "t8c"), () -> List.of("n"), v -> true);
        check("T8c defineListAllowEmpty(List,Supplier,Pred)", t8c.get().equals(List.of("n")), "get()=" + t8c.get());

        long probeAfter = nexus.runtime.BehaviorProbe.recordedCount();
        check("BEHAVIOR define 族留痕（BehaviorProbe.recordedCount 增长）", probeAfter > probeBefore,
                probeBefore + " -> " + probeAfter);

        // ---------- 5. 持久化往返（List 值盘上逗号形态） ----------
        System.setProperty("nexus.home", "/home/z/my-project/nexus-main/results/sa52_smoke/home");
        java.nio.file.Files.deleteIfExists(java.nio.file.Path.of(
                "/home/z/my-project/nexus-main/results/sa52_smoke/home/config/nexus-common.toml.properties"));
        ForgeConfigSpec.Builder pb = new ForgeConfigSpec.Builder();
        pb.defineList("persist.list", List.of("a", "b"), v -> true);
        pb.define("persist.int", 42);
        pb.build().save();
        ForgeConfigSpec.Builder rb = new ForgeConfigSpec.Builder();
        ForgeConfigSpec.ConfigValue<List<? extends String>> pl2 = rb.defineList("persist.list",
                List.of("x"), v -> true);
        ForgeConfigSpec.ConfigValue<Integer> pi2 = rb.define("persist.int", 7);
        rb.build();
        Object loadedList = pl2.get();
        check("P1 list round-trip", loadedList instanceof List<?> l && l.size() == 2
                && l.contains("a") && l.contains("b"), "get()=" + loadedList);
        check("P2 int round-trip", Integer.valueOf(42).equals(pi2.get()), "get()=" + pi2.get());

        System.out.println("== SMOKE SUMMARY: PASS=" + pass + " FAIL=" + fail + " ==");
        if (!failures.isEmpty()) {
            failures.forEach(f -> System.out.println("   FAILED: " + f));
        }
        System.out.println(fail == 0 ? "SA52-SMOKE: ALL PASS" : "SA52-SMOKE: FAILURES");
        System.exit(fail == 0 ? 0 : 1);
    }

    public enum Color {
        RED,
        BLUE,
        GREEN
    }
}
