package nexus.runtime;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Queue;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;

import nexus.core.NexusLogger;

/**
 * BehaviorProbe：行为探针运行时（V9 行为级 API 面的统一设施）。
 *
 * 由 behavior_upgrader.py 行为化的桥接类在方法体内统一调用：
 *   - record(...)：行为留痕，调用事实永不静默丢失；
 *   - typedDefault(...)：按返回类型给"语义默认值"，与真实 Mod API 的
 *     ABSENT（无值）语义一致——String 一律 null（真实 API 以 null 表达
 *     缺失，而非空字符串），集合给不可变空集合，数值给 0，boolean 给
 *     false，数组给零长数组，Optional 给 empty()；
 *   - instance(...)：反射尽力构造（无参构造器优先，失败后按参数最少
 *     顺序带语义默认参数尝试其余构造器），构造不出返回 null（ABSENT）。
 *
 * 全部公开方法 no-throw（内部 catch Throwable），可被任意宿主代码路径
 * 安全调用；nexus.runtime. 前缀在 NexusClassLoader 中 parent-first，故
 * 全 JVM 共享同一探针实例（各隔离舱留痕互通，recordedCount/tail 全局记账）。
 *
 * 留痕存储为 ConcurrentLinkedQueue 环形缓冲，上限 8192 条（超出淘汰最旧）；
 * 每条留痕同时镜像输出到 NexusLogger（项目日志惯例：stdout + 独立证据
 * 文件 nexus-loader.log），NexusLogger 不可用时回退 System.out 并加
 * "[Nexus][Behavior]" 前缀。留痕行格式："BehaviorProbe: api :: detail"。
 */
public final class BehaviorProbe {

    /** 环形缓冲容量（超出淘汰最旧留痕；弱并发下瞬时可能略有出入，无害）。 */
    private static final int CAPACITY = 8192;

    /** 环形缓冲（弱一致快照语义；元素为完整格式化留痕行）。 */
    private static final ConcurrentLinkedQueue<String> RING = new ConcurrentLinkedQueue<>();

    /** 累计留痕总数（单调递增，含已被环形缓冲淘汰的条目；recordedCount 的数据源）。 */
    private static final AtomicLong TOTAL = new AtomicLong();

    /** 当前在环条数估计（淘汰控制用；与 RING 实际大小的轻微竞态漂移自愈）。 */
    private static final AtomicLong IN_RING = new AtomicLong();

    /** 留痕行时间戳（与 NexusLogger 同款格式）。 */
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSSXXX");

    /** 递归构造守卫：本线程正在尽力构造的类型集合（typedDefault 与 instance 互相委托时防环）。 */
    private static final ThreadLocal<Set<String>> IN_FLIGHT = ThreadLocal.withInitial(HashSet::new);

    private BehaviorProbe() {
    }

    /**
     * 行为留痕：记录一次 API 调用事实并镜像输出到日志。
     * no-throw：任何内部失败（含日志器不可用）均被吞掉，绝不影响宿主调用路径。
     *
     * @param api    被调用的 API 标识（惯例：全限定名#方法 或类全名）
     * @param detail 调用细节（参数摘要/返回类型/语义说明等）
     */
    public static void record(String api, String detail) {
        try {
            String line = "BehaviorProbe: " + String.valueOf(api) + " :: " + String.valueOf(detail);
            RING.add("[" + OffsetDateTime.now().format(TS) + "] " + line);
            TOTAL.incrementAndGet();
            IN_RING.incrementAndGet();
            evict();
            emit(line);
        } catch (Throwable t) {
            // no-throw 红线：留痕失败绝不反噬宿主
        }
    }

    /**
     * 记录一次 API 授权并返回 true（调用方以授权语义短路；恒为 true，no-throw）。
     */
    public static boolean granted(String api) {
        record(api, "granted");
        return true;
    }

    /**
     * 按类型返回语义默认值（ABSENT 语义，no-throw）：
     * boolean（含包装）→ false；数值基本类型（含包装）→ 0（char 为 (char)0，
     * double/float 为 0.0）；void/Void → null；数组 → 组件类型零长数组；
     * String → null（注意：这是真实 Mod API 的 ABSENT "无值" 语义——真实
     * API 以 null 表达缺失而非空字符串，故此处刻意不返回 ""）；
     * List/Set/Map/Collection → 不可变空集合（仅精确接口匹配，子接口给
     * 可赋值的空实现，避免可赋值性破坏）；Optional 族 → empty()；
     * 其余 → {@link #instance} 尽力构造，失败亦为 null（ABSENT）。
     */
    public static <T> T typedDefault(Class<?> type) {
        try {
            return typedDefault0(type);
        } catch (Throwable t) {
            return null; // no-throw + ABSENT
        }
    }

    /**
     * 反射尽力构造一个实例（no-throw）：先试无参构造器（setAccessible），
     * 失败后按参数最少顺序带语义默认参数尝试其余构造器；全部失败返回 null
     * （ABSENT 语义）。接口/抽象类/枚举不可实例化——返回 null 并 record
     * 一条 absent 留痕（诊断可见）。数组类型请走 typedDefault（零长数组）。
     */
    public static <T> T instance(Class<?> type) {
        try {
            if (type == null) {
                return null;
            }
            if (type.isInterface() || Modifier.isAbstract(type.getModifiers())) {
                record(type.getName(), "absent: "
                        + (type.isInterface() ? "interface" : "abstract class") + " (ABSENT)");
                return null;
            }
            if (type.isEnum()) {
                // JVM 禁止反射实例化枚举：直接 ABSENT，不留到逐构造器试错
                record(type.getName(), "absent: enum (ABSENT)");
                return null;
            }
            return construct(type);
        } catch (Throwable t) {
            try {
                record(type == null ? "null" : type.getName(),
                        "absent: " + t.getClass().getSimpleName() + " (ABSENT)");
            } catch (Throwable ignored) {
                // no-throw 红线
            }
            return null;
        }
    }

    /** 累计留痕总数（单调递增，含已被环形缓冲淘汰的条目；供自测与 Diagnostics）。 */
    public static long recordedCount() {
        return TOTAL.get();
    }

    /**
     * 最近 n 条留痕（环形缓冲末尾切片；n 不大于在环条数时全量）。
     * n 小于等于 0 或无留痕时返回空列表；永不返回 null、永不抛出。
     */
    public static List<String> tail(int n) {
        try {
            List<String> all = new ArrayList<>(RING);
            if (n <= 0 || all.isEmpty()) {
                return new ArrayList<>();
            }
            int from = Math.max(0, all.size() - n);
            return new ArrayList<>(all.subList(from, all.size()));
        } catch (Throwable t) {
            return new ArrayList<>();
        }
    }

    // ==================== 内部实现 ====================

    /** typedDefault 主体（已由公开方法包 try/catch）。 */
    @SuppressWarnings("unchecked")
    private static <T> T typedDefault0(Class<?> type) {
        if (type == null) {
            return null;
        }
        // void/Void：无值
        if (type == void.class || type == Void.class) {
            return null;
        }
        // boolean 族
        if (type == boolean.class || type == Boolean.class) {
            return (T) Boolean.FALSE;
        }
        // 数值族（含 char）
        if (type == byte.class || type == Byte.class) {
            return (T) Byte.valueOf((byte) 0);
        }
        if (type == short.class || type == Short.class) {
            return (T) Short.valueOf((short) 0);
        }
        if (type == int.class || type == Integer.class) {
            return (T) Integer.valueOf(0);
        }
        if (type == long.class || type == Long.class) {
            return (T) Long.valueOf(0L);
        }
        if (type == float.class || type == Float.class) {
            return (T) Float.valueOf(0.0f);
        }
        if (type == double.class || type == Double.class) {
            return (T) Double.valueOf(0.0d);
        }
        if (type == char.class || type == Character.class) {
            return (T) Character.valueOf((char) 0);
        }
        // 数组：组件类型零长数组（多维组件由 Array.newInstance 递归语义天然覆盖）
        if (type.isArray()) {
            return (T) Array.newInstance(type.getComponentType(), 0);
        }
        // String：null —— 真实 API 的 ABSENT "无值" 语义（见类 javadoc）
        if (type == String.class) {
            return null;
        }
        // 集合族接口：不可变空集合（精确匹配；子接口给可赋值的空实现）
        if (type == List.class) {
            return (T) List.of();
        }
        if (type == Set.class) {
            return (T) Set.of();
        }
        if (type == Map.class) {
            return (T) Map.of();
        }
        if (type == Collection.class || type == Iterable.class) {
            return (T) List.of();
        }
        if (type == SortedSet.class) {
            return (T) Collections.unmodifiableSortedSet(new TreeSet<>());
        }
        if (type == NavigableSet.class) {
            return (T) Collections.unmodifiableNavigableSet(new TreeSet<>());
        }
        if (type == SortedMap.class) {
            return (T) Collections.unmodifiableSortedMap(new TreeMap<>());
        }
        if (type == NavigableMap.class) {
            return (T) Collections.unmodifiableNavigableMap(new TreeMap<>());
        }
        if (type == Queue.class || type == Deque.class) {
            // JDK 无不可变 Queue/Deque 空实现：空可变 ArrayDeque 保可赋值性
            return (T) new ArrayDeque<>();
        }
        // Optional 族
        if (type == Optional.class) {
            return (T) Optional.empty();
        }
        if (type == OptionalInt.class) {
            return (T) OptionalInt.empty();
        }
        if (type == OptionalLong.class) {
            return (T) OptionalLong.empty();
        }
        if (type == OptionalDouble.class) {
            return (T) OptionalDouble.empty();
        }
        // 其余：反射尽力构造（失败 → null，ABSENT）
        return instance(type);
    }

    /** 反射构造主体：无参优先，失败按参数最少顺序带语义默认参数重试。 */
    @SuppressWarnings("unchecked")
    private static <T> T construct(Class<?> type) {
        Set<String> inFlight = IN_FLIGHT.get();
        String key = type.getName();
        if (!inFlight.add(key)) {
            // 递归守卫：构造参数又指回本类型（typedDefault 与 instance 互相委托成环）
            record(key, "absent: recursion guard (ABSENT)");
            return null;
        }
        try {
            Constructor<?>[] ctors = type.getDeclaredConstructors();
            Arrays.sort(ctors, Comparator.comparingInt(Constructor::getParameterCount));
            Throwable failure = null;
            for (Constructor<?> c : ctors) {
                try {
                    c.setAccessible(true);
                    Class<?>[] ptypes = c.getParameterTypes();
                    Object[] args = new Object[ptypes.length];
                    for (int i = 0; i < ptypes.length; i++) {
                        args[i] = typedDefault(ptypes[i]);
                    }
                    return (T) c.newInstance(args);
                } catch (Throwable perCtor) {
                    failure = perCtor; // 本构造器失败：尝试下一个（参数最少优先）
                }
            }
            record(key, "absent: no constructible path"
                    + (failure == null ? "" : " (" + failure.getClass().getSimpleName() + ")")
                    + " (ABSENT)");
            return null;
        } finally {
            inFlight.remove(key);
        }
    }

    /** 环形淘汰：在环计数超上限时从队头淘汰最旧留痕。 */
    private static void evict() {
        while (IN_RING.get() > CAPACITY) {
            if (RING.poll() == null) {
                IN_RING.set(0); // 队列已空：纠正计数漂移
                return;
            }
            IN_RING.decrementAndGet();
        }
    }

    /** 镜像输出：走 NexusLogger（项目惯例）；不可用时回退 System.out。 */
    private static void emit(String line) {
        try {
            NexusLogger.info(line);
        } catch (Throwable loggerUnavailable) {
            try {
                System.out.println("[Nexus][Behavior] " + line);
            } catch (Throwable ignored) {
                // no-throw 红线：连 stdout 都失败（极端宿主）则静默
            }
        }
    }
}
