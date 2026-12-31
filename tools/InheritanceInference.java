import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.MultiANewArrayInsnNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * InheritanceInference —— T3-A 证据收集器（v9.1 继承链注入的输入端）。
 *
 * 三遍语料扫描（146 jar / 123774 类）：
 *   pass-0 既有 StubGenerator.RefVisitor 引用面扫描（调用方完成，本类不动）
 *   pass-1 边表遍（SKIP_CODE）：全语料类 child→superName / child→interfaces / access
 *   pass-2 数据流遍：ClassNode 全方法 worklist 抽象解释，提取赋值性约束 (W, X)
 *
 * 任务书 §1b 原文要求 org.objectweb.asm.tree.analysis.Analyzer + 自定义 Interpreter，
 * 但 lib/ 仅分发 asm/asm-tree/asm-commons/asm-util 四 jar（analysis 包在独立的
 * asm-analysis.jar，未随仓库分发；任务书规定的编译 classpath 也只有这四个 jar，
 * 见 progress/T3-A.md "关键发现 1"）。此处改为自研同语义 worklist 数据流分析器：
 *   - 帧 = 局部变量 + 操作数栈（物理槽位模型，cat2 值占双槽）
 *   - 值格：NULL / REF(desc) / I1(任意 cat1 基本类型) / I2(cat2) / TOP
 *   - 控制流汇合 LCA 合并（沿 pass-1 superEdges 上推找公共祖先，找不到 →
 *     java/lang/Object——只丢精度不丢正确性）；null/TOP 容忍
 *   - 异常表：try 范围内可抛指令以 (locals, [excType]) 合并进 handler 入口
 *   - JSR/RET（Java 5 子程序）方法整段放弃——只丢约束不丢正确性
 *
 * 约束记录点（= JVM 验证器赋值性检查点）：
 *   invoke* 每个引用型实参 W vs desc 第 i 参 X；receiver W vs owner X（非 static、
 *   非 &lt;init&gt;）；checkcast/instanceof 输入 W vs X；putfield/putstatic 值 W vs 字段类型 X；
 *   getfield/putfield receiver W vs owner X；aastore 值 W vs 数组组件 X；areturn 值 W vs 方法返回 X。
 *
 * 过滤复用 RefVisitor 现有规则：norm()（连字符）、foreignInternal()（shadow/shaded/
 * ca_spottedleaf）、混淆视图（无斜杠默认包类型丢弃）；X 有效性 = shouldGenerate(X)
 * （JDK/SKIP 域与语料非桩域目标一并丢弃）。
 *
 * 约束下推（pass-2 完成后、边表完整时执行）：W∈语料 → 沿 superEdges 上推至首个桩域
 * 祖先 D；到 JDK/SKIP/语料外 → 丢弃。W 本身桩域 → 直接 (W, X)。X 接口证据
 * （kind==1 / forcedInterface；PREEXISTING 时读 src 文件实际声明）→ ifaceNeeds；
 * 否则 classNeeds；X enum 形态 → 不可满足记 gap。
 */
public final class InheritanceInference {

    // ==================== pass-1 边表 ====================
    /** 语料类 -> 真实超类（norm、非 Object、非 foreign；含跨域边——LCA 与下推都要） */
    static final Map<String, String> superEdges = new HashMap<>(1 << 18);
    /** 语料类 -> implements/extends 接口列表（norm、过滤后） */
    static final Map<String, Set<String>> ifaceEdges = new HashMap<>(1 << 17);
    /** 本轮扫描见过的全部语料类（norm 后；含 SKIP 域——用于 W 语料判定，resolve 时自然丢弃） */
    static final Set<String> corpusClasses = new HashSet<>(1 << 18);
    /** 语料类 -> access flags（ACC_INTERFACE/ACC_ENUM 证据） */
    static final Map<String, Integer> corpusAccess = new HashMap<>(1 << 18);

    // ==================== pass-2 原始约束（W -> X -> 出现次数）====================
    static final Map<String, Map<String, int[]>> rawPairCounts = new HashMap<>(1 << 18);
    static long rawRecordTotal;
    static long rawDistinctPairs;

    // ==================== 下推后（solver 输入）====================
    /** 桩域 D -> (类形态 X -> 证据数) */
    static final Map<String, Map<String, long[]>> classNeeds = new TreeMap<>();
    /** 桩域 D -> (接口形态 I -> 证据数) */
    static final Map<String, Map<String, long[]>> ifaceNeeds = new TreeMap<>();
    /** 语料中的桩域类直接 extends/implements（真实层次，最高权重） */
    static final long DIRECT_EV = 1_000_000L;

    // ==================== 统计 ====================
    static long statValidClass, statValidIface;
    static long statDropNoStubAncestor, statDropTrivial, statDropEnumX;
    static final List<String> resolveGaps = new ArrayList<>();

    private InheritanceInference() {
    }

    // ==================== 入口 ====================

    static void inferAll(List<Path> jars) throws Exception {
        long t0 = System.currentTimeMillis();
        for (Path jar : jars) {
            scanEdges(jar);
        }
        System.out.println("InheritanceInference: pass-1 edges over " + corpusClasses.size()
                + " corpus classes (" + (System.currentTimeMillis() - t0) + " ms)");

        long t1 = System.currentTimeMillis();
        int analyzed = 0;
        int skipped = 0;
        for (Path jar : jars) {
            int[] r = scanDataflow(jar);
            analyzed += r[0];
            skipped += r[1];
            System.out.println("  [pass-2] " + jar.getFileName() + " methods ok=" + r[0]
                    + " skipped=" + r[1] + " elapsed=" + (System.currentTimeMillis() - t1) + " ms");
        }
        System.out.println("InheritanceInference: pass-2 dataflow over " + analyzed
                + " methods (skipped " + skipped + ") in "
                + (System.currentTimeMillis() - t1) + " ms");

        resolve();
        long rawOwners = rawPairCounts.size();
        rawDistinctPairs = countEntries(rawPairCounts);
        rawPairCounts.clear(); // 释放
        System.out.println("InheritanceInference: resolved classNeeds=" + countEntries(classNeeds)
                + " ifaceNeeds=" + countEntries(ifaceNeeds)
                + " rawOwners=" + rawOwners + " rawPairs=" + rawDistinctPairs
                + " rawRecords=" + rawRecordTotal);
    }

    static int countEntries(Map<String, ? extends Map<String, ?>> m) {
        int n = 0;
        for (Map<String, ?> v : m.values()) {
            n += v.size();
        }
        return n;
    }

    // ==================== pass-1：边表扫描 ====================

    static void scanEdges(Path jar) {
        try (JarFile jf = new JarFile(jar.toFile())) {
            Enumeration<JarEntry> es = jf.entries();
            while (es.hasMoreElements()) {
                JarEntry je = es.nextElement();
                if (!je.getName().endsWith(".class") || je.getName().endsWith("module-info.class")) {
                    continue;
                }
                try (InputStream in = jf.getInputStream(je)) {
                    new ClassReader(in).accept(new ClassVisitor(Opcodes.ASM9) {
                        @Override
                        public void visit(int version, int access, String name,
                                String signature, String superName, String[] interfaces) {
                            recordClassHeader(name, access, superName, interfaces);
                        }
                    }, ClassReader.SKIP_CODE);
                } catch (Exception badClass) {
                    // 单个坏类不阻断全量扫描
                }
            }
        } catch (Exception e) {
            System.err.println("edge scan fail " + jar.getFileName() + ": " + e);
        }
    }

    static void recordClassHeader(String name, int access, String superName, String[] interfaces) {
        name = StubGenerator.RefVisitor.norm(name);
        if (name == null || name.indexOf('/') < 0 || StubGenerator.RefVisitor.foreignInternal(name)) {
            return;
        }
        corpusClasses.add(name);
        corpusAccess.put(name, access);
        if (superName != null) {
            superName = StubGenerator.RefVisitor.norm(superName);
            if (superName.indexOf('/') > 0 && !superName.equals(name)
                    && !superName.startsWith("[")
                    && !StubGenerator.RefVisitor.foreignInternal(superName)) {
                superEdges.put(name, superName);
            }
        }
        if (interfaces != null) {
            for (String i : interfaces) {
                i = StubGenerator.RefVisitor.norm(i);
                if (i.indexOf('/') > 0 && !i.startsWith("[") && !i.equals(name)
                        && !StubGenerator.RefVisitor.foreignInternal(i)) {
                    ifaceEdges.computeIfAbsent(name, k -> new HashSet<>(4)).add(i);
                }
            }
        }
    }

    // ==================== pass-2：数据流扫描 ====================

    static int[] scanDataflow(Path jar) {
        int ok = 0;
        int skipped = 0;
        try (JarFile jf = new JarFile(jar.toFile())) {
            Enumeration<JarEntry> es = jf.entries();
            while (es.hasMoreElements()) {
                JarEntry je = es.nextElement();
                if (!je.getName().endsWith(".class") || je.getName().endsWith("module-info.class")) {
                    continue;
                }
                try (InputStream in = jf.getInputStream(je)) {
                    ClassNode cn = new ClassNode();
                    new ClassReader(in).accept(cn, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                    String cnName = StubGenerator.RefVisitor.norm(cn.name);
                    // SKIP/foreign 域类：值上推不可能达桩域，分析纯耗时——跳过
                    //（pass-1 已记录其层次供 LCA 用）
                    if (skipAnalysis(cnName)) {
                        continue;
                    }
                    if (cn.methods != null) {
                        for (MethodNode mn : cn.methods) {
                            int r = analyzeMethod(cnName, mn);
                            if (r > 0) {
                                ok++;
                            } else if (r < 0) {
                                skipped++;
                            }
                        }
                    }
                } catch (Exception badClass) {
                    // 坏类只丢自身证据
                }
            }
        } catch (Exception e) {
            System.err.println("dataflow scan fail " + jar.getFileName() + ": " + e);
        }
        return new int[]{ok, skipped};
    }

    static boolean skipAnalysis(String internalName) {
        if (internalName == null || internalName.indexOf('/') < 0) {
            return true;
        }
        if (StubGenerator.RefVisitor.foreignInternal(internalName)) {
            return true;
        }
        for (String p : StubGenerator.SKIP_PREFIXES) {
            if (internalName.startsWith(p)) {
                return true;
            }
        }
        return false;
    }

    // ==================== 抽象值 ====================

    /** REF 之外的标记值（d 为非 'L'/'[' 起始的标记串或 null=TOP）；REF 实例持完整描述符。不可变。 */
    static final class V {
        static final V TOP = new V(null);
        static final V NULL = new V("N");
        static final V I1 = new V("I");
        static final V I2 = new V("J");
        final String d;

        V(String d) {
            this.d = d;
        }

        static V of(String desc) {
            switch (desc.charAt(0)) {
                case 'L':
                case '[':
                    return new V(desc);
                case 'J':
                case 'D':
                    return I2;
                default:
                    return I1;
            }
        }

        boolean isRef() {
            return d != null && d.length() >= 2 && (d.charAt(0) == 'L' || d.charAt(0) == '[');
        }

        boolean isClassRef() {
            return d != null && d.length() > 2 && d.charAt(0) == 'L'
                    && d.charAt(d.length() - 1) == ';';
        }

        String internal() {
            return isClassRef() ? d.substring(1, d.length() - 1) : null;
        }

        static int cat(V v) {
            return v == I2 ? 2 : 1;
        }

        @Override
        public String toString() {
            return d == null ? "TOP" : d;
        }
    }

    static V merge(V a, V b) {
        if (a == b) {
            return a;
        }
        if (a == null || b == null) {
            return V.TOP;
        }
        if (a == V.TOP || b == V.TOP) {
            return V.TOP;
        }
        if (a == V.NULL) {
            return b;
        }
        if (b == V.NULL) {
            return a;
        }
        if (a == V.I1 && b == V.I1) {
            return V.I1;
        }
        if (a == V.I2 && b == V.I2) {
            return V.I2;
        }
        if (a.isRef() && b.isRef()) {
            if (a.d.equals(b.d)) {
                return a;
            }
            return new V(lca(a.d, b.d));
        }
        return V.TOP;
    }

    /** 控制流汇合的公共祖先（desc 级；数组按组件递归；找不到 → java/lang/Object）。 */
    static String lca(String a, String b) {
        if (a.equals(b)) {
            return a;
        }
        char ca = a.charAt(0);
        char cb = b.charAt(0);
        if (ca == '[' && cb == '[') {
            String ac = a.substring(1);
            String bc = b.substring(1);
            if (ac.charAt(0) == 'L' && bc.charAt(0) == 'L') {
                return "[" + lca(ac, bc);
            }
            return "Ljava/lang/Object;";
        }
        if (ca != 'L' || cb != 'L') {
            return "Ljava/lang/Object;";
        }
        String ia = a.substring(1, a.length() - 1);
        String ib = b.substring(1, b.length() - 1);
        Set<String> chain = new HashSet<>();
        String c = ia;
        for (int i = 0; i < 128 && c != null; i++) {
            if (!chain.add(c)) {
                break;
            }
            c = superEdges.get(c);
        }
        c = ib;
        for (int i = 0; i < 128 && c != null; i++) {
            if (chain.contains(c)) {
                return "L" + c + ";";
            }
            c = superEdges.get(c);
        }
        return "Ljava/lang/Object;";
    }

    // ==================== 帧 ====================

    static final class Frame {
        V[] locals;
        V[] stack;
        int sp;

        Frame(int maxLocals, int maxStack) {
            locals = new V[Math.max(4, maxLocals)];
            stack = new V[Math.max(8, maxStack)];
        }

        Frame copy() {
            Frame f = new Frame(locals.length, stack.length);
            System.arraycopy(locals, 0, f.locals, 0, locals.length);
            System.arraycopy(stack, 0, f.stack, 0, stack.length);
            f.sp = sp;
            return f;
        }

        void push(V v) {
            if (V.cat(v) == 2) {
                ensure(sp + 2);
                stack[sp++] = V.TOP; // 物理低位槽（pad）
                stack[sp++] = v;
            } else {
                ensure(sp + 1);
                stack[sp++] = v;
            }
        }

        V popCat1() {
            if (sp < 1) {
                return V.TOP;
            }
            return stack[--sp];
        }

        /** 按描述符弹出（cat2 弹双槽）。 */
        V popByDesc(String desc) {
            char c = desc.charAt(0);
            if ((c == 'J' || c == 'D') && sp >= 2) {
                sp -= 2;
                return V.I2;
            }
            return popCat1();
        }

        void ensure(int cap) {
            if (cap > stack.length) {
                V[] ns = new V[Math.max(cap, stack.length * 2)];
                System.arraycopy(stack, 0, ns, 0, stack.length);
                stack = ns;
            }
        }
    }

    // ==================== 单方法分析 ====================

    /** @return 1 = 分析完成；0 = 无代码；-1 = 放弃（JSR/异常/预算耗尽）。 */
    static int analyzeMethod(String ownerInternal, MethodNode mn) {
        if (mn.instructions == null || mn.instructions.size() == 0) {
            return 0;
        }
        AbstractInsnNode[] insns = mn.instructions.toArray();
        int n = insns.length;
        for (AbstractInsnNode in : insns) {
            int op = in.getOpcode();
            if (op == Opcodes.JSR || op == Opcodes.RET) {
                return -1; // Java5 子程序：放弃（只丢约束）
            }
        }
        try {
            Map<LabelNode, Integer> lidx = new IdentityHashMap<>();
            for (int i = 0; i < n; i++) {
                if (insns[i] instanceof LabelNode) {
                    lidx.put((LabelNode) insns[i], i);
                }
            }
            // 每条指令的覆盖异常处理器：(handlerIdx, excCode)。excCode 0=any(TOP)
            List<int[]>[] handlersAt = new List[n];
            if (mn.tryCatchBlocks != null) {
                for (TryCatchBlockNode tcb : mn.tryCatchBlocks) {
                    Integer s = lidx.get(tcb.start);
                    Integer e = lidx.get(tcb.end);
                    Integer h = lidx.get(tcb.handler);
                    if (s == null || e == null || h == null || e <= s) {
                        continue;
                    }
                    String t = tcb.type;
                    final String key = t == null ? "" : t;
                    Integer code = excTypesCache.get(key);
                    if (code == null) {
                        excTypes.add(key);
                        code = excTypes.size();
                        excTypesCache.put(key, code);
                    }
                    for (int i = s; i < e && i < n; i++) {
                        if (handlersAt[i] == null) {
                            handlersAt[i] = new ArrayList<>(2);
                        }
                        handlersAt[i].add(new int[]{h, code});
                    }
                }
            }

            Frame[] frames = new Frame[n];
            boolean[] queued = new boolean[n];
            Deque<Integer> work = new ArrayDeque<>();

            Frame entry = new Frame(Math.max(mn.maxLocals, 4) + 2,
                    Math.max(mn.maxStack, 4) + 4);
            int slot = 0;
            if ((mn.access & Opcodes.ACC_STATIC) == 0) {
                entry.locals[slot++] = new V("L" + ownerInternal + ";");
            }
            for (Type t : Type.getArgumentTypes(mn.desc)) {
                switch (t.getSort()) {
                    case Type.OBJECT, Type.ARRAY -> entry.locals[slot++] = V.of(t.getDescriptor());
                    case Type.LONG, Type.DOUBLE -> {
                        entry.locals[slot] = V.I2;
                        entry.locals[slot + 1] = V.TOP;
                        slot += 2;
                    }
                    default -> entry.locals[slot++] = V.I1;
                }
            }
            if (mergeInto(frames, 0, entry)) {
                work.add(0);
                queued[0] = true;
            }

            int budget = n * 24 + 128;
            while (!work.isEmpty()) {
                if (--budget < 0) {
                    return -1; // 防御性放弃
                }
                int i = work.poll();
                queued[i] = false;
                if (frames[i] == null) {
                    continue;
                }
                Frame cur = frames[i].copy();
                List<Integer> succs = new ArrayList<>(3);
                boolean falls = simulate(cur, insns[i], mn, succs, lidx);
                if (handlersAt[i] != null && canThrow(insns[i].getOpcode())) {
                    for (int[] h : handlersAt[i]) {
                        Frame hf = new Frame(cur.locals.length, 4);
                        System.arraycopy(cur.locals, 0, hf.locals, 0,
                                Math.min(cur.locals.length, hf.locals.length));
                        String t = h[1] == 0 ? null : excTypes.get(h[1] - 1);
                        hf.push(t == null ? V.TOP : new V("L" + t + ";"));
                        if (mergeInto(frames, h[0], hf)) {
                            queue(work, queued, h[0]);
                        }
                    }
                }
                if (falls) {
                    if (mergeInto(frames, i + 1, cur)) {
                        queue(work, queued, i + 1);
                    }
                }
                for (Integer s : succs) {
                    if (s != null && s != i + 1) {
                        if (mergeInto(frames, s, cur)) {
                            queue(work, queued, s);
                        }
                    }
                }
            }
            return 1;
        } catch (Exception | Error e) {
            return -1;
        }
    }

    static final List<String> excTypes = new ArrayList<>();
    static final Map<String, Integer> excTypesCache = new HashMap<>();

    static void queue(Deque<Integer> work, boolean[] queued, int i) {
        if (!queued[i]) {
            queued[i] = true;
            work.add(i);
        }
    }

    static boolean mergeInto(Frame[] frames, int idx, Frame src) {
        if (idx < 0 || idx >= frames.length) {
            return false;
        }
        if (frames[idx] == null) {
            frames[idx] = src.copy();
            return true;
        }
        Frame dst = frames[idx];
        boolean changed = false;
        if (dst.locals.length != src.locals.length) {
            int len = Math.max(dst.locals.length, src.locals.length);
            V[] nl = new V[len];
            for (int i = 0; i < len; i++) {
                V a = i < dst.locals.length ? dst.locals[i] : null;
                V b = i < src.locals.length ? src.locals[i] : null;
                V m = merge(a, b);
                if (m != a) {
                    changed = true;
                }
                nl[i] = m;
            }
            dst.locals = nl;
        } else {
            for (int i = 0; i < dst.locals.length; i++) {
                V m = merge(dst.locals[i], src.locals[i]);
                if (m != dst.locals[i]) {
                    dst.locals[i] = m;
                    changed = true;
                }
            }
        }
        if (dst.sp != src.sp) {
            // 有效代码不应出现；防御性取较大栈并 TOP 化（只丢精度）
            int len = Math.max(dst.sp, src.sp);
            V[] ns = new V[Math.max(len, dst.stack.length)];
            for (int i = 0; i < len; i++) {
                V a = i < dst.sp ? dst.stack[i] : null;
                V b = i < src.sp ? src.stack[i] : null;
                ns[i] = merge(a, b);
            }
            dst.stack = ns;
            dst.sp = len;
            changed = true;
        } else {
            for (int i = 0; i < dst.sp; i++) {
                V m = merge(dst.stack[i], src.stack[i]);
                if (m != dst.stack[i]) {
                    dst.stack[i] = m;
                    changed = true;
                }
            }
        }
        return changed;
    }

    static boolean canThrow(int op) {
        switch (op) {
            case Opcodes.INVOKEVIRTUAL:
            case Opcodes.INVOKESPECIAL:
            case Opcodes.INVOKESTATIC:
            case Opcodes.INVOKEINTERFACE:
            case Opcodes.INVOKEDYNAMIC:
            case Opcodes.GETFIELD:
            case Opcodes.PUTFIELD:
            case Opcodes.GETSTATIC:
            case Opcodes.PUTSTATIC:
            case Opcodes.ATHROW:
            case Opcodes.AALOAD:
            case Opcodes.AASTORE:
            case Opcodes.BALOAD:
            case Opcodes.BASTORE:
            case Opcodes.CALOAD:
            case Opcodes.CASTORE:
            case Opcodes.SALOAD:
            case Opcodes.SASTORE:
            case Opcodes.IALOAD:
            case Opcodes.IASTORE:
            case Opcodes.LALOAD:
            case Opcodes.LASTORE:
            case Opcodes.FALOAD:
            case Opcodes.FASTORE:
            case Opcodes.DALOAD:
            case Opcodes.DASTORE:
            case Opcodes.ARRAYLENGTH:
            case Opcodes.MONITORENTER:
            case Opcodes.MONITOREXIT:
            case Opcodes.CHECKCAST:
            case Opcodes.IDIV:
            case Opcodes.LDIV:
            case Opcodes.FDIV:
            case Opcodes.DDIV:
            case Opcodes.IREM:
            case Opcodes.LREM:
            case Opcodes.FREM:
            case Opcodes.DREM:
            case Opcodes.LDC:
            case Opcodes.NEW:
            case Opcodes.ANEWARRAY:
            case Opcodes.MULTIANEWARRAY:
            case Opcodes.NEWARRAY:
                return true;
            default:
                return false;
        }
    }

    // ==================== 指令模拟（返回是否 fallthrough；跳转目标进 succs）====================

    static boolean simulate(Frame f, AbstractInsnNode in, MethodNode mn,
            List<Integer> succs, Map<LabelNode, Integer> lidx) {
        int op = in.getOpcode();
        if (op == -1) {
            return true; // Label / Frame / LineNumber
        }
        switch (op) {
            // ---- 常量 ----
            case Opcodes.ACONST_NULL:
                f.push(V.NULL);
                return true;
            case Opcodes.ICONST_M1: case Opcodes.ICONST_0: case Opcodes.ICONST_1:
            case Opcodes.ICONST_2: case Opcodes.ICONST_3: case Opcodes.ICONST_4:
            case Opcodes.ICONST_5: case Opcodes.BIPUSH: case Opcodes.SIPUSH:
            case Opcodes.FCONST_0: case Opcodes.FCONST_1: case Opcodes.FCONST_2:
                f.push(V.I1);
                return true;
            case Opcodes.LCONST_0: case Opcodes.LCONST_1:
            case Opcodes.DCONST_0: case Opcodes.DCONST_1:
                f.push(V.I2);
                return true;
            case Opcodes.LDC: {
                Object cst = ((LdcInsnNode) in).cst;
                if (cst instanceof Integer || cst instanceof Short || cst instanceof Byte
                        || cst instanceof Float) {
                    f.push(V.I1);
                } else if (cst instanceof Long || cst instanceof Double) {
                    f.push(V.I2);
                } else if (cst instanceof String) {
                    f.push(new V("Ljava/lang/String;"));
                } else if (cst instanceof Type) {
                    int sort = ((Type) cst).getSort();
                    if (sort == Type.METHOD) {
                        f.push(new V("Ljava/lang/invoke/MethodType;"));
                    } else {
                        f.push(new V("Ljava/lang/Class;"));
                    }
                } else if (cst instanceof org.objectweb.asm.Handle) {
                    f.push(new V("Ljava/lang/invoke/MethodHandle;"));
                } else if (cst instanceof org.objectweb.asm.ConstantDynamic) {
                    f.push(V.of(((org.objectweb.asm.ConstantDynamic) cst).getDescriptor()));
                } else {
                    f.push(V.I1);
                }
                return true;
            }
            // ---- 局部变量 ----
            case Opcodes.ILOAD: case Opcodes.FLOAD: case Opcodes.ALOAD: {
                int v = ((VarInsnNode) in).var;
                f.push(f.locals[v] == null ? V.TOP : f.locals[v]);
                return true;
            }
            case Opcodes.LLOAD: case Opcodes.DLOAD: {
                int v = ((VarInsnNode) in).var;
                f.push(f.locals[v] != null && V.cat(f.locals[v]) == 2 ? f.locals[v] : V.I2);
                return true;
            }
            case Opcodes.ISTORE: case Opcodes.FSTORE: case Opcodes.ASTORE: {
                int v = ((VarInsnNode) in).var;
                f.locals[v] = f.popCat1();
                return true;
            }
            case Opcodes.LSTORE: case Opcodes.DSTORE: {
                int v = ((VarInsnNode) in).var;
                f.locals[v] = f.popByDesc(op == Opcodes.LSTORE ? "J" : "D");
                f.locals[v + 1] = V.TOP;
                return true;
            }
            case Opcodes.IINC:
                return true;
            // ---- 数组 ----
            case Opcodes.IALOAD: case Opcodes.FALOAD: case Opcodes.AALOAD:
            case Opcodes.BALOAD: case Opcodes.CALOAD: case Opcodes.SALOAD: {
                f.popCat1(); // index
                V arr = f.popCat1();
                f.push(componentOf(arr));
                return true;
            }
            case Opcodes.LALOAD: case Opcodes.DALOAD: {
                f.popCat1();
                f.popCat1();
                f.push(V.I2);
                return true;
            }
            case Opcodes.IASTORE: case Opcodes.FASTORE: case Opcodes.BASTORE:
            case Opcodes.CASTORE: case Opcodes.SASTORE: {
                f.popCat1(); // value
                f.popCat1(); // index
                f.popCat1(); // array
                return true;
            }
            case Opcodes.LASTORE: case Opcodes.DASTORE: {
                f.popByDesc(op == Opcodes.LASTORE ? "J" : "D");
                f.popCat1();
                f.popCat1();
                return true;
            }
            case Opcodes.AASTORE: {
                V val = f.popCat1();
                f.popCat1(); // index
                V arr = f.popCat1();
                if (arr != null && arr.isRef() && arr.d.length() > 2 && arr.d.charAt(1) == 'L') {
                    record(val, arr.d.substring(1, arr.d.length() - 1));
                }
                return true;
            }
            case Opcodes.ARRAYLENGTH:
                f.popCat1();
                f.push(V.I1);
                return true;
            // ---- 栈操作（物理槽位语义，cat2 组合形式统一成立）----
            case Opcodes.POP:
                f.popCat1();
                return true;
            case Opcodes.POP2:
                f.sp = Math.max(0, f.sp - 2);
                return true;
            case Opcodes.DUP: {
                f.ensure(f.sp + 1);
                f.stack[f.sp] = f.stack[f.sp - 1];
                f.sp++;
                return true;
            }
            case Opcodes.DUP_X1: {
                // [.., b, a] -> [.., a, b, a]
                f.ensure(f.sp + 1);
                V a = f.stack[f.sp - 1];
                V b = f.stack[f.sp - 2];
                f.stack[f.sp - 2] = a;
                f.stack[f.sp - 1] = b;
                f.stack[f.sp] = a;
                f.sp++;
                return true;
            }
            case Opcodes.DUP_X2: {
                // [.., c, b, a] -> [.., a, c, b, a]
                f.ensure(f.sp + 1);
                V a = f.stack[f.sp - 1];
                V b = f.stack[f.sp - 2];
                V c = f.stack[f.sp - 3];
                f.stack[f.sp - 3] = a;
                f.stack[f.sp - 2] = c;
                f.stack[f.sp - 1] = b;
                f.stack[f.sp] = a;
                f.sp++;
                return true;
            }
            case Opcodes.DUP2: {
                f.ensure(f.sp + 2);
                f.stack[f.sp] = f.stack[f.sp - 2];
                f.stack[f.sp + 1] = f.stack[f.sp - 1];
                f.sp += 2;
                return true;
            }
            case Opcodes.DUP2_X1: {
                // [.., c, b, a] -> [.., b, a, c, b, a]
                f.ensure(f.sp + 2);
                V a = f.stack[f.sp - 1];
                V b = f.stack[f.sp - 2];
                V c = f.stack[f.sp - 3];
                f.stack[f.sp - 3] = b;
                f.stack[f.sp - 2] = a;
                f.stack[f.sp - 1] = c;
                f.stack[f.sp] = b;
                f.stack[f.sp + 1] = a;
                f.sp += 2;
                return true;
            }
            case Opcodes.DUP2_X2: {
                // [.., d, c, b, a] -> [.., b, a, d, c, b, a]
                f.ensure(f.sp + 2);
                V a = f.stack[f.sp - 1];
                V b = f.stack[f.sp - 2];
                V c = f.stack[f.sp - 3];
                V d = f.stack[f.sp - 4];
                f.stack[f.sp - 4] = b;
                f.stack[f.sp - 3] = a;
                f.stack[f.sp - 2] = d;
                f.stack[f.sp - 1] = c;
                f.stack[f.sp] = b;
                f.stack[f.sp + 1] = a;
                f.sp += 2;
                return true;
            }
            case Opcodes.SWAP: {
                V a = f.stack[f.sp - 1];
                f.stack[f.sp - 1] = f.stack[f.sp - 2];
                f.stack[f.sp - 2] = a;
                return true;
            }
            // ---- 算术 ----
            case Opcodes.IADD: case Opcodes.ISUB: case Opcodes.IMUL:
            case Opcodes.IDIV: case Opcodes.IREM: case Opcodes.IAND:
            case Opcodes.IOR: case Opcodes.IXOR: case Opcodes.ISHL:
            case Opcodes.ISHR: case Opcodes.IUSHR:
            case Opcodes.FADD: case Opcodes.FSUB: case Opcodes.FMUL:
            case Opcodes.FDIV: case Opcodes.FREM:
                f.sp -= 2;
                f.push(V.I1);
                return true;
            case Opcodes.LADD: case Opcodes.LSUB: case Opcodes.LMUL:
            case Opcodes.LDIV: case Opcodes.LREM: case Opcodes.LAND:
            case Opcodes.LOR: case Opcodes.LXOR:
                f.sp -= 4;
                f.push(V.I2);
                return true;
            case Opcodes.LSHL: case Opcodes.LSHR: case Opcodes.LUSHR:
                f.sp -= 3;
                f.push(V.I2);
                return true;
            case Opcodes.DADD: case Opcodes.DSUB: case Opcodes.DMUL:
            case Opcodes.DDIV: case Opcodes.DREM:
                f.sp -= 4;
                f.push(V.I2);
                return true;
            case Opcodes.INEG: case Opcodes.FNEG: case Opcodes.I2B:
            case Opcodes.I2C: case Opcodes.I2S:
                f.sp--;
                f.push(V.I1);
                return true;
            case Opcodes.LNEG: case Opcodes.DNEG:
                f.sp -= 2;
                f.push(V.I2);
                return true;
            case Opcodes.I2L: case Opcodes.I2D: case Opcodes.F2L: case Opcodes.F2D:
                f.sp--;
                f.push(V.I2);
                return true;
            case Opcodes.L2I: case Opcodes.L2F: case Opcodes.D2I: case Opcodes.D2F:
            case Opcodes.F2I:
                f.sp -= 2;
                f.push(V.I1);
                return true;
            case Opcodes.L2D: case Opcodes.D2L:
                return true; // 双槽→双槽，布局不变
            case Opcodes.I2F:
                return true; // cat1→cat1，布局不变
            case Opcodes.LCMP:
                f.sp -= 4;
                f.push(V.I1);
                return true;
            case Opcodes.FCMPL: case Opcodes.FCMPG:
                f.sp -= 2;
                f.push(V.I1);
                return true;
            case Opcodes.DCMPL: case Opcodes.DCMPG:
                f.sp -= 4;
                f.push(V.I1);
                return true;
            // ---- 返回 ----
            case Opcodes.RETURN:
                return false;
            case Opcodes.IRETURN: case Opcodes.FRETURN:
                f.sp -= 1;
                return false;
            case Opcodes.LRETURN: case Opcodes.DRETURN:
                f.sp -= 2;
                return false;
            case Opcodes.ARETURN: {
                V v = f.popCat1();
                Type rt = Type.getReturnType(mn.desc);
                if (rt.getSort() == Type.OBJECT) {
                    record(v, rt.getInternalName());
                }
                return false;
            }
            // ---- 字段 ----
            case Opcodes.GETSTATIC: {
                FieldInsnNode fin = (FieldInsnNode) in;
                f.push(V.of(StubGenerator.RefVisitor.norm(fin.desc)));
                return true;
            }
            case Opcodes.PUTSTATIC: {
                FieldInsnNode fin = (FieldInsnNode) in;
                String desc = StubGenerator.RefVisitor.norm(fin.desc);
                V v = f.popByDesc(desc);
                Type ft = Type.getType(desc);
                if (ft.getSort() == Type.OBJECT) {
                    record(v, ft.getInternalName());
                }
                return true;
            }
            case Opcodes.GETFIELD: {
                FieldInsnNode fin = (FieldInsnNode) in;
                V recv = f.popCat1();
                record(recv, StubGenerator.RefVisitor.norm(fin.owner));
                f.push(V.of(StubGenerator.RefVisitor.norm(fin.desc)));
                return true;
            }
            case Opcodes.PUTFIELD: {
                FieldInsnNode fin = (FieldInsnNode) in;
                String desc = StubGenerator.RefVisitor.norm(fin.desc);
                V v = f.popByDesc(desc);
                V recv = f.popCat1();
                record(recv, StubGenerator.RefVisitor.norm(fin.owner));
                Type ft = Type.getType(desc);
                if (ft.getSort() == Type.OBJECT) {
                    record(v, ft.getInternalName());
                }
                return true;
            }
            // ---- 调用 ----
            case Opcodes.INVOKEVIRTUAL:
            case Opcodes.INVOKESPECIAL:
            case Opcodes.INVOKESTATIC:
            case Opcodes.INVOKEINTERFACE: {
                MethodInsnNode min = (MethodInsnNode) in;
                String desc = StubGenerator.RefVisitor.norm(min.desc);
                String owner = StubGenerator.RefVisitor.norm(min.owner);
                Type[] at = Type.getArgumentTypes(desc);
                Type rt = Type.getReturnType(desc);
                V[] args = new V[at.length];
                for (int k = at.length - 1; k >= 0; k--) {
                    args[k] = f.popByDesc(at[k].getDescriptor());
                }
                V recv = null;
                if (op != Opcodes.INVOKESTATIC) {
                    recv = f.popCat1();
                }
                // receiver 必须可赋值给 owner（<init> receiver 为未初始化 this/super 调用——跳过）
                if (recv != null && !min.name.equals("<init>") && owner.indexOf('/') > 0) {
                    record(recv, owner);
                }
                for (int k = 0; k < at.length; k++) {
                    if (at[k].getSort() == Type.OBJECT) {
                        record(args[k], at[k].getInternalName());
                    }
                }
                if (rt.getSort() != Type.VOID) {
                    f.push(V.of(rt.getDescriptor()));
                }
                return true;
            }
            case Opcodes.INVOKEDYNAMIC: {
                InvokeDynamicInsnNode din = (InvokeDynamicInsnNode) in;
                Type[] at = Type.getArgumentTypes(din.desc);
                Type rt = Type.getReturnType(din.desc);
                for (int k = at.length - 1; k >= 0; k--) {
                    f.popByDesc(at[k].getDescriptor());
                }
                if (rt.getSort() != Type.VOID) {
                    f.push(V.of(rt.getDescriptor()));
                }
                return true;
            }
            // ---- 对象 ----
            case Opcodes.NEW:
                f.push(new V("L" + StubGenerator.RefVisitor.norm(((TypeInsnNode) in).desc) + ";"));
                return true;
            case Opcodes.NEWARRAY: {
                f.popCat1();
                String d;
                switch (((IntInsnNode) in).operand) {
                    case 4: d = "[Z"; break;
                    case 5: d = "[C"; break;
                    case 6: d = "[F"; break;
                    case 7: d = "[D"; break;
                    case 8: d = "[B"; break;
                    case 9: d = "[S"; break;
                    default: d = "[I"; break;
                }
                f.push(new V(d));
                return true;
            }
            case Opcodes.ANEWARRAY: {
                f.popCat1();
                f.push(new V("[L" + StubGenerator.RefVisitor.norm(((TypeInsnNode) in).desc) + ";"));
                return true;
            }
            case Opcodes.CHECKCAST: {
                V v = f.popCat1();
                String t = StubGenerator.RefVisitor.norm(((TypeInsnNode) in).desc);
                if (t.indexOf('/') > 0 && !t.startsWith("[")) {
                    record(v, t);
                    f.push(new V("L" + t + ";"));
                } else {
                    f.push(t.startsWith("[") ? new V(t) : V.TOP);
                }
                return true;
            }
            case Opcodes.INSTANCEOF: {
                V v = f.popCat1();
                String t = StubGenerator.RefVisitor.norm(((TypeInsnNode) in).desc);
                if (t.indexOf('/') > 0 && !t.startsWith("[")) {
                    record(v, t);
                }
                f.push(V.I1);
                return true;
            }
            case Opcodes.MULTIANEWARRAY: {
                MultiANewArrayInsnNode main = (MultiANewArrayInsnNode) in;
                for (int k = 0; k < main.dims; k++) {
                    f.popCat1();
                }
                f.push(V.of(StubGenerator.RefVisitor.norm(main.desc)));
                return true;
            }
            case Opcodes.MONITORENTER:
            case Opcodes.MONITOREXIT:
                f.popCat1();
                return true;
            case Opcodes.ATHROW:
                f.popCat1();
                return false;
            // ---- 控制流 ----
            case Opcodes.GOTO: {
                succs.add(lidx.get(((JumpInsnNode) in).label));
                return false;
            }
            case Opcodes.IFEQ: case Opcodes.IFNE: case Opcodes.IFLT:
            case Opcodes.IFGE: case Opcodes.IFGT: case Opcodes.IFLE:
            case Opcodes.IFNULL: case Opcodes.IFNONNULL:
                f.popCat1();
                succs.add(lidx.get(((JumpInsnNode) in).label));
                return true;
            case Opcodes.IF_ICMPEQ: case Opcodes.IF_ICMPNE: case Opcodes.IF_ICMPLT:
            case Opcodes.IF_ICMPGE: case Opcodes.IF_ICMPGT: case Opcodes.IF_ICMPLE:
            case Opcodes.IF_ACMPEQ: case Opcodes.IF_ACMPNE:
                f.sp -= 2;
                succs.add(lidx.get(((JumpInsnNode) in).label));
                return true;
            case Opcodes.TABLESWITCH: {
                TableSwitchInsnNode ts = (TableSwitchInsnNode) in;
                f.popCat1();
                for (LabelNode l : ts.labels) {
                    Integer t = lidx.get(l);
                    if (t != null && !succs.contains(t)) {
                        succs.add(t);
                    }
                }
                Integer d = lidx.get(ts.dflt);
                if (d != null && !succs.contains(d)) {
                    succs.add(d);
                }
                return false;
            }
            case Opcodes.LOOKUPSWITCH: {
                LookupSwitchInsnNode ls = (LookupSwitchInsnNode) in;
                f.popCat1();
                for (LabelNode l : ls.labels) {
                    Integer t = lidx.get(l);
                    if (t != null && !succs.contains(t)) {
                        succs.add(t);
                    }
                }
                Integer d = lidx.get(ls.dflt);
                if (d != null && !succs.contains(d)) {
                    succs.add(d);
                }
                return false;
            }
            default:
                // 未覆盖操作码（理论不可达）：放弃该方法（只丢约束）
                throw new Abort();
        }
    }

    static final class Abort extends RuntimeException {
    }

    static V componentOf(V arr) {
        if (arr == null || !arr.isRef() || arr.d.length() < 2 || arr.d.charAt(0) != '[') {
            return V.TOP;
        }
        String comp = arr.d.substring(1);
        char c = comp.charAt(0);
        if (c == 'L' || c == '[') {
            return new V(comp);
        }
        return (c == 'J' || c == 'D') ? V.I2 : V.I1;
    }

    // ==================== 约束记录（含全部过滤规则）====================

    /** (D, X) -> 首个原始 W（gap 行溯源用；DIRECT 边无）。 */
    static final Map<String, String> NEED_ORIGIN = new HashMap<>(1 << 16);

    static String needOrigin(String d, String x) {
        return NEED_ORIGIN.get(d + '\u0001' + x);
    }

    static final HashMap<String, String> CANON = new HashMap<>(1 << 18);

    /** 字符串规范化去重（语料内同一类名跨调用点重复，避免百万级重复 String）。 */
    static String canonical(String s) {
        String c = CANON.putIfAbsent(s, s);
        return c == null ? s : c;
    }

    static void record(V value, String xInternalRaw) {
        if (value == null || !value.isClassRef()) {
            return; // null/TOP/数组/基本类型值：无可赋值性证据
        }
        String w = StubGenerator.RefVisitor.norm(value.internal());
        String x = StubGenerator.RefVisitor.norm(xInternalRaw);
        if (w == null || x == null || w.equals(x)) {
            return;
        }
        if (w.indexOf('/') < 0 || x.indexOf('/') < 0) {
            return; // 混淆视图（默认包无斜杠类型）
        }
        if (StubGenerator.RefVisitor.foreignInternal(w)
                || StubGenerator.RefVisitor.foreignInternal(x)) {
            return; // 阴影/改包域
        }
        if (!StubGenerator.shouldGenerate(x)) {
            return; // X 非桩域（JDK/SKIP/语料非桩域目标）
        }
        if (!StubGenerator.shouldGenerate(w) && !corpusClasses.contains(w)) {
            return; // W 既非桩域也非语料
        }
        // 下推前置：W 无最近桩域祖先（JDK 封闭链/语料外）→ 约束与桩宇宙无关，即时丢弃
        //（superEdges/ifaceEdges 在 pass-1 已完整；与 resolve() 的 stubDomainAncestor 同式）
        if (stubDomainAncestor(w) == null) {
            statDropNoStubAncestor++;
            return;
        }
        w = canonical(w);
        x = canonical(x);
        Map<String, int[]> sub = rawPairCounts.computeIfAbsent(w, k -> new HashMap<>(8));
        int[] box = sub.get(x);
        if (box == null) {
            sub.put(x, new int[]{1});
        } else {
            box[0]++;
        }
        rawRecordTotal++;
    }

    // ==================== 下推解析 ====================

    static void resolve() {
        // 1) 语料中的桩域类：真实 extends/implements 直接证据（最高权重）
        for (Map.Entry<String, Integer> e : corpusAccess.entrySet()) {
            String c = e.getKey();
            if (!StubGenerator.shouldGenerate(c)) {
                continue;
            }
            boolean iface = (e.getValue() & Opcodes.ACC_INTERFACE) != 0;
            if (!iface) {
                String s = superEdges.get(c);
                if (s != null && !s.equals(c) && validClassTarget(s)) {
                    bump(classNeeds, c, s, DIRECT_EV);
                }
            }
            for (String i : ifaceEdges.getOrDefault(c, Set.of())) {
                if (!i.equals(c) && validIfaceTarget(i)) {
                    bump(ifaceNeeds, c, i, DIRECT_EV);
                }
            }
        }
        // 2) 数据流约束下推
        for (Map.Entry<String, Map<String, int[]>> e : rawPairCounts.entrySet()) {
            String w = e.getKey();
            String d = stubDomainAncestor(w);
            for (Map.Entry<String, int[]> p : e.getValue().entrySet()) {
                String x = p.getKey();
                int cnt = p.getValue()[0];
                if (d == null) {
                    statDropNoStubAncestor += cnt;
                    continue;
                }
                if (x.equals(d)) {
                    statDropTrivial += cnt; // 平凡（约束下推后 D==X）
                    continue;
                }
                int xs = InheritanceSolver.shapeOf(x);
                if (xs == InheritanceSolver.SHAPE_ENUM) {
                    statDropEnumX += cnt;
                    resolveGaps.add(w + "\t->\t" + x + "\tENUM-X-unsatisfiable(evidence=" + cnt + ")");
                    continue;
                }
                if (xs == InheritanceSolver.SHAPE_INTERFACE) {
                    bump(ifaceNeeds, d, x, cnt);
                    NEED_ORIGIN.putIfAbsent(d + '\u0001' + x, w);
                    statValidIface += cnt;
                } else {
                    bump(classNeeds, d, x, cnt);
                    NEED_ORIGIN.putIfAbsent(d + '\u0001' + x, w);
                    statValidClass += cnt;
                }
            }
        }
    }

    static boolean validClassTarget(String x) {
        return StubGenerator.shouldGenerate(x)
                && InheritanceSolver.shapeOf(x) == InheritanceSolver.SHAPE_CLASS;
    }

    static boolean validIfaceTarget(String x) {
        if (!StubGenerator.shouldGenerate(x)) {
            return false;
        }
        return InheritanceSolver.shapeOf(x) == InheritanceSolver.SHAPE_INTERFACE;
    }

    // 下推备忘录（null 结果以 containsKey 判；"")
    static final Map<String, String> STUB_ANCESTOR_MEMO = new HashMap<>(1 << 17);

    /**
     * W（桩域类或语料类）的最近桩域祖先：W∈桩域 → W 自身（直接 (W,X)）；否则 BFS
     * 祖先闭包（superEdges 优先于 ifaceEdges——超类链在队列前，同层按声明序），
     * 首个 shouldGenerate(D) 者即 D；纯 JDK 域分支剪枝（不可回桩域）；语料接口的
     * extends 接口在其 ifaceEdges 中同样可达（mekanism ReloadListener implements
     * ResourceManagerReloadListener 实证）。null = 不可达（语料外/JDK 封闭链）。
     */
    static String stubDomainAncestor(String w) {
        String memo = STUB_ANCESTOR_MEMO.get(w);
        if (memo != null) {
            return memo.isEmpty() ? null : memo;
        }
        String r = stubDomainAncestor0(w);
        STUB_ANCESTOR_MEMO.put(w, r == null ? "" : r);
        return r;
    }

    static String stubDomainAncestor0(String w) {
        if (StubGenerator.shouldGenerate(w)) {
            return w;
        }
        ArrayDeque<String> q = new ArrayDeque<>();
        Set<String> visited = new HashSet<>();
        q.add(w);
        visited.add(w);
        int budget = 512;
        while (!q.isEmpty() && budget-- > 0) {
            String c = q.poll();
            if (!c.equals(w) && StubGenerator.shouldGenerate(c)) {
                return c;
            }
            // 纯 JDK 域分支剪枝：其祖先不可能回桩域
            if (c.startsWith("java/") || c.startsWith("javax/") || c.startsWith("jdk/")
                    || c.startsWith("sun/") || c.startsWith("com/sun/")) {
                continue;
            }
            String sup = superEdges.get(c);
            if (sup != null && visited.add(sup)) {
                q.add(sup);
            }
            for (String i : ifaceEdges.getOrDefault(c, Set.of())) {
                if (visited.add(i)) {
                    q.add(i);
                }
            }
        }
        return null;
    }

    static void bump(Map<String, Map<String, long[]>> m, String d, String x, long ev) {
        m.computeIfAbsent(d, k -> new TreeMap<>())
                .merge(x, new long[]{ev}, (a, b) -> new long[]{a[0] + b[0]});
    }
}
