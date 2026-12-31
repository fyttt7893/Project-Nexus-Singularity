import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * InheritanceSolver —— T3-A v9.1 继承链求解器（链式合并 + SCC 去环 + gap 分类）。
 *
 * 输入（InheritanceInference 已完成的下推产物，均为桩域 internal 名）：
 *   classNeeds : D -> (X[类形态] -> 证据数)
 *   ifaceNeeds : D -> (I[接口形态] -> 证据数)
 *   resolveGaps: 推断层已判不可满足（X=enum）的原始对
 *
 * 求解：
 *   1) 形态/已声明消解——D 在 src 真实存在（--emit-root 模式下带 AUTO-GENERATED
 *      标记的文件视为不存在）时不可改写：已声明的边原样入 map（真值），未声明的
 *      需求记 gap（HANDWRITTEN_*，重放/手工补）。
 *   2) 链式合并——单继承下 D 的全部类形态候选按证据降序选主超类，其余候选若沿
 *      已 emit 的超类链可达（D <: X1 <: ... <: X）则视为已满足（链式合并），
 *      否则记 gap（SUPER_CONFLICT）。
 *   3) 接口面——类 D 的 ifaceNeeds 全量 implements；接口 D 的 ifaceNeeds 变
 *      extends（接口多继承）；enum D 仅 implements（enum 不可 extends）。
 *      接口 D 出现类形态候选 → gap（IFACE_FORM：X 保持 class、接口形态证据不足）。
 *   4) SCC 去环——emit 边与 src 已声明边并入一张图，Tarjan 求强连通分量；
 *      尺寸>1 的分量丢弃其中证据数最低的 emit 边（版本偏差环），记 gap（CYCLE），
 *      迭代至无环（tools/inheritance_checker.py 门禁 [6/6] 的 CYCLE/STEP_LIMIT 契约）。
 *   5) 生成面消解（拓扑序，两轮迭代收敛）——
 *      方法冲突：D 与超类链最近祖先同 erasure：返回同 → 删子类版（继承即可）；
 *      返回不同 → 调用点计数高者保留（低者删除）；静态面（INVOKESTATIC-only）
 *      方法发射 static。多接口 default 冲突：≥2 个已 implements 接口（含其
 *      extends 闭包）发射同 erasure 方法且 D 未声明 → D 覆写（forcedOverride）。
 *      字段遮蔽：D 与超类链祖先同名同 desc 字段 → 删子类版。
 *      构造器 super 链：X1 为 src 真实手写类且无 ()V 时，D 的每个构造器
 *      显式 super(BehaviorProbe.typedDefault(X.class)/默认值/null)（取 X1
 *      参数最少构造器）。
 *
 * 产物（StubGenerator 落盘）：
 *   build/inheritance-map.properties（--emit-root 模式 → <emitRoot>/build/）
 *     a.b.C=class extends a.b.X1 (evidence=N) implements a.b.I1 (evidence=M), ...
 *     extends 目标非 map 键时补 kind 裸条目（a.b.X=class）——保证
 *     inheritance_checker 的 MISSING_EXTENDS 解析（in_map）。
 *   build/inheritance-gaps.txt  分类 gap 清单（只统计不判失败）。
 *   build/inheritance-stats.txt JSON（classes/extends/implements/gaps 与
 *     inheritance_checker --stats-out 同口径 + 生成侧明细）。
 */
final class InheritanceSolver {

    static final int SHAPE_CLASS = 0;
    static final int SHAPE_INTERFACE = 1;
    static final int SHAPE_ENUM = 2;
    static final int SHAPE_RECORD = 3;

    // ==================== 求解产物（generate() 消费）====================

    /** D(internal) -> X1(internal)——最终 extends 目标（仅本次可 emit 的 D）。 */
    static final Map<String, String> parentOf = new TreeMap<>();
    /** D(internal) -> 接口列表（internal；类 D=implements 面，接口 D=extends 面；证据降序）。 */
    static final Map<String, List<String>> ifacesOf = new TreeMap<>();
    /** D -> "name+desc" 集合——方法冲突消解后跳过发射（继承/败者）。 */
    static final Map<String, Set<String>> dropMethods = new HashMap<>();
    /** D -> (erasureKey -> "name+desc")——多接口 default 冲突需 D 覆写的胜者签名。 */
    static final Map<String, Map<String, String>> forcedOverrides = new HashMap<>();
    /** D -> 字段名集合——超类链同名同 desc 遮蔽，删子类版。 */
    static final Map<String, Set<String>> dropFields = new HashMap<>();
    /** D -> 手写超类参数最少构造器的参数类型文本列表（无则无显式 super 实参）。 */
    /** T3-A 自动回退：javac 错误驱动的排除集（这些 D 不注入继承边——深层冲突回退）。 */
    static final java.util.Set<String> INHERIT_EXCLUDE = new HashSet<>();

    static final Map<String, List<String>> ctorSuperParams = new HashMap<>();
    /**
     * T3-A 修复（抽象补齐）：D -> (looseKey -> 签名原文 "RET NAME(PARAMS)")。
     * src 手写祖先（abstract 方法 / 接口非 default 成员）沿链传递，D 未声明 →
     * 必须 override 生成（否则 javac "not abstract and does not override"）。
     */
    static final Map<String, Map<String, String>> abstractImpl = new HashMap<>();

    // ==================== map/gap/stat 产物 ====================

    /** FQCN -> (shapeWord, extendsList[FQCN], implementsList[FQCN], evidenceOf)——含手写已声明条目。 */
    static final Map<String, MapEntry> mapEntries = new TreeMap<>();
    static final List<String> gapLines = new ArrayList<>();
    static final Map<String, Long> gapCategoryCounts = new TreeMap<>();

    static long statClassNeeds, statIfaceNeeds;
    static long statDirectEdges, statChainMerged, statSatisfiedDeclared;
    static long statDroppedEdges;

    static final class MapEntry {
        String shapeWord = "class";
        final List<String> extendsFqcns = new ArrayList<>();
        final List<String> implementsFqcns = new ArrayList<>();
        final List<String> evidence = new ArrayList<>();
    }

    private InheritanceSolver() {
    }

    // ==================== 形态判定（与 generate() 同式；src 权威）====================

    /** src 真实声明缓存（--emit-root 模式：AUTO-GENERATED 文件视为不存在）。 */
    static final Map<String, SrcDecl> SRC_DECLS = new HashMap<>();

    static SrcDecl srcDeclOf(String internalName) {
        if (SRC_DECLS.containsKey(internalName)) {
            return SRC_DECLS.get(internalName); // 可能 null
        }
        SrcDecl d = parseSrcDecl(internalName);
        SRC_DECLS.put(internalName, d);
        return d;
    }

    /** internal -> 简单名。 */
    static String simpleOf(String internal) {
        int s = internal.lastIndexOf('/');
        return s < 0 ? internal : internal.substring(s + 1);
    }

    /**
     * 形态判定（单一真值，generate() 同式）：
     * src 真实声明（enum/interface/class/record，权威）→ 否则 enum 迹（values/valueOf
     * + 自类型静态）→ 否则 (forcedInterface ∨ kind==1) 且无构造器引用 → 接口 → 类。
     * 注意 --emit-root 模式下 AUTO-GENERATED 文件视为不存在（重放同语义）。
     */
    static int shapeOf(String internalName) {
        SrcDecl d = srcDeclOf(internalName);
        if (d != null) {
            switch (d.shape) {
                case "enum": return SHAPE_ENUM;
                case "interface": return SHAPE_INTERFACE;
                case "record": return SHAPE_RECORD;
                default: return SHAPE_CLASS;
            }
        }
        Set<String> methods = StubGenerator.methodRefs.getOrDefault(internalName, Set.of());
        Set<String> enumCands = StubGenerator.selfTypedStatics.getOrDefault(internalName, Set.of());
        boolean enumSigns = methods.stream().anyMatch(k ->
                k.startsWith("values()") || k.startsWith("valueOf(Ljava/lang/String;)"));
        if (enumSigns && !enumCands.isEmpty()) {
            return SHAPE_ENUM;
        }
        Integer k = StubGenerator.kind.get(internalName);
        boolean forced = StubGenerator.forcedInterface.contains(internalName);
        if ((forced || (k != null && k == 1))
                && StubGenerator.ctorRefs.getOrDefault(internalName, Set.of()).isEmpty()) {
            return SHAPE_INTERFACE;
        }
        return SHAPE_CLASS;
    }

    static String shapeWord(int shape) {
        switch (shape) {
            case SHAPE_INTERFACE: return "interface";
            case SHAPE_ENUM: return "enum";
            case SHAPE_RECORD: return "record";
            default: return "class";
        }
    }

    // ==================== src 文件轻解析 ====================

    /** 手写（或生成态）源文件声明面：形态 + extends/implements（解析到 internal 名）+ 构造器签名。 */
    static final class SrcDecl {
        String shape;
        final List<String> supers = new ArrayList<>();   // extends（类：单；接口：多）
        final List<String> ifaces = new ArrayList<>();  // implements
        boolean hasAnyCtor;
        boolean hasNoArgCtor;
        final List<List<String>> ctorParams = new ArrayList<>();
        /** 全部成员方法签名原文 "RET NAME(PARAMS)"（含 import 上下文解析所需原文本）。 */
        final List<String> methodSigs = new ArrayList<>();
        /** 无体成员（abstract 方法 / 接口非 default 方法）签名原文——子类必须 override。 */
        final List<String> abstractSigs = new ArrayList<>();
        /** import 块原文（抽象补齐整段抄写时并入子类）。 */
        final List<String> imports = new ArrayList<>();
    }

    static final Pattern PKG_RE = Pattern.compile(
            "(?m)^\\s*package\\s+([\\w.]+)\\s*;");
    static final Pattern IMPORT_RE = Pattern.compile(
            "(?m)^\\s*import\\s+(?:static\\s+)?([\\w.$]+)\\s*;");
    static final Pattern TYPE_RE = Pattern.compile(
            "(?m)^[ \\t]*(?:@[\\w.$]+(?:\\([^;{]*?\\))?\\s+)*"
                    + "(?:public\\s+|protected\\s+|private\\s+)?"
                    + "(?:static\\s+|final\\s+|abstract\\s+|sealed\\s+|non-sealed\\s+)*"
                    + "(class|interface|enum|record|@interface)\\s+([\\w$]+)");
    static final Pattern CTOR_ANY_RE = Pattern.compile(
            "(?m)^\\s*(?:(public|protected|private)\\s+)?([\\w$]+)\\s*\\(([\\w<>,. \\t\\[\\]$?]*)\\)\\s*(?:throws\\s+[\\w.,\\s]+)?\\s*\\{");
    /**
     * 成员方法签名抽取（T3-A 补齐抽象用）：
     * group(1)=修饰符串（public/protected/abstract/static/default/final/synchronized/native/strictfp 组合）
     * group(2)=返回类型（可含泛型/数组/点分名） group(3)=方法名 group(4)=参数原文 group(5)=";"（无体=抽象）或 "{"（有体）
     * 排除：局部变量/流程控制（return/if/new 等）由返回类型 token 形态过滤（调用方处理）。
     */
    static final Pattern MEMBER_METHOD_RE = Pattern.compile(
            "(?m)^[ \\t]*((?:(?:public|protected|private)\\s+)?(?:abstract\\s+|static\\s+|final\\s+|synchronized\\s+|default\\s+|native\\s+|strictfp\\s+)*)"
                    + "([\\w$.]+(?:\\s*<[^()]*>)?(?:\\[\\])*)\\s+([a-z][\\w$]*)\\s*\\(([^()]*)\\)\\s*"
                    + "(?:throws\\s+[\\w.,\\s]+)?\\s*(;|\\{)");

    static Path srcPath(String internalName) {
        return Paths.get(StubGenerator.SRC, internalName + ".java").normalize();
    }

    /**
     * --emit-root 与正式模式统一语义（T3-A 幂等修复）：带 AUTO-GENERATED 标记的
     * 生成态文件视为不存在（≡ 重放"删生成态再重生成"，无需预删除；手写/终清文件
     * 保留）。旧正式模式（EMIT_ROOT==null 恒 true）会让首轮生成产物在二次生成时
     * 被误判为手写 kept（RecipeChoice↔MaterialChoice 组合环实证）。
     */
    static boolean srcFileCounts(String internalName) {
        Path p = srcPath(internalName);
        if (!Files.isRegularFile(p)) {
            return false;
        }
        return !StubGenerator.hasAutoGeneratedMarker(p);
    }

    static SrcDecl parseSrcDecl(String internalName) {
        if (!srcFileCounts(internalName)) {
            return null;
        }
        String body;
        try {
            body = Files.readString(srcPath(internalName), StandardCharsets.UTF_8);
        } catch (IOException | OutOfMemoryError e) {
            return null;
        }
        SrcDecl d = new SrcDecl();
        Matcher pkg = PKG_RE.matcher(body);
        String pkgName = pkg.find() ? pkg.group(1) : "";
        Map<String, String> imports = new HashMap<>();
        Matcher im = IMPORT_RE.matcher(body);
        while (im.find()) {
            String fq = im.group(1);
            String simple = fq.substring(fq.lastIndexOf('.') + 1);
            imports.putIfAbsent(simple, fq);
        }
        // 主类型声明：取缩进最浅的首个匹配
        // 修复：不保存 Matcher 引用（循环退出的最后一次 find()=false 会重置其状态，
        // 后续 group() 抛 IllegalStateException "No match found"）——循环内直接提取 group 值
        Matcher tm = TYPE_RE.matcher(body);
        String bestKind = null;
        String bestName = null;
        int bestIndent = Integer.MAX_VALUE;
        int bestStart = Integer.MAX_VALUE;
        int bestNameEnd = -1;
        while (tm.find()) {
            int indent = 0;
            while (tm.start() + indent < body.length() && body.charAt(tm.start() + indent) == ' ') {
                indent++;
            }
            if (indent < bestIndent || (indent == bestIndent && tm.start() < bestStart)) {
                bestIndent = indent;
                bestStart = tm.start();
                bestKind = tm.group(1);
                bestName = tm.group(2);
                bestNameEnd = tm.end(2);
            }
        }
        if (bestKind == null) {
            return null;
        }
        String kindWord = bestKind;
        d.shape = "@interface".equals(kindWord) ? "interface" : kindWord;
        String simpleName = bestName;
        // 声明子句：从声明名结束扫描到首个未配对 '{'
        int i = bestNameEnd;
        int depth = 0;
        StringBuilder clause = new StringBuilder();
        boolean inString = false;
        for (; i < body.length(); i++) {
            char c = body.charAt(i);
            if (inString) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '{') {
                break;
            } else if (c == '\'' ) {
                // 字符字面量：跳到闭合（简单处理，不含转义探测）
                i = body.indexOf('\'', i + 1);
                if (i < 0) {
                    break;
                }
            } else if (c == '/' && i + 1 < body.length() && body.charAt(i + 1) == '/') {
                int nl = body.indexOf('\n', i);
                if (nl < 0) {
                    break;
                }
                i = nl - 1;
            } else if (c == '/' && i + 1 < body.length() && body.charAt(i + 1) == '*') {
                int end = body.indexOf("*/", i);
                i = (end < 0 ? body.length() : end + 1) - 1;
            } else {
                clause.append(c);
            }
        }
        parseClauseTokens(clause.toString(), d, imports, pkgName);
        // 构造器签名（任意可见性；含参数文本）
        Matcher cm = CTOR_ANY_RE.matcher(body);
        while (cm.find()) {
            if (!simpleName.equals(cm.group(2))) {
                continue;
            }
            String params = cm.group(3) == null ? "" : cm.group(3).trim();
            d.hasAnyCtor = true;
            List<String> ptypes = new ArrayList<>();
            if (!params.isEmpty()) {
                for (String one : splitTopLevel(params)) {
                    String t = one.trim();
                    if (t.isEmpty()) {
                        continue;
                    }
                    // 去掉参数名（最后一个空白token）；可变参数 ... → 数组语义
                    int sp = t.lastIndexOf(' ');
                    String ty = sp > 0 ? t.substring(0, sp).trim() : t;
                    ty = ty.replace("...", "[]");
                    ptypes.add(ty);
                }
            }
            if (ptypes.isEmpty()) {
                d.hasNoArgCtor = true;
            }
            d.ctorParams.add(ptypes);
        }
        // 成员方法签名（declared 有体 / abstract 无体——接口非 default 成员即抽象）+ import 块
        Matcher im2 = IMPORT_RE.matcher(body);
        while (im2.find()) {
            d.imports.add(im2.group(1));
        }
        Matcher ms = MEMBER_METHOD_RE.matcher(body);
        while (ms.find()) {
            String mods = ms.group(1) == null ? "" : ms.group(1);
            String ret = ms.group(2);
            String mname = ms.group(3);
            String params = ms.group(4) == null ? "" : ms.group(4);
            if (mname.equals(simpleName) || "static".contains(ret)) {
                // 构造器 / 奇形防御
                if (mname.equals(simpleName)) {
                    continue;
                }
            }
            if (ret == null || ret.isEmpty() || ret.equals("new") || ret.equals("return")) {
                continue;
            }
            String sig = ret + " " + mname + "(" + params.trim() + ")";
            boolean isAbstract = ms.group(5) != null && ms.group(5).equals(";")
                    && !mods.contains("static") && !mods.contains("default");
            if (isAbstract) {
                // 修复：abstract 成员只进 abstractSigs（进 methodSigs 会让 declared
                // 永远覆盖抽象面 → needImpl 永不加 → "not abstract" 补齐失效）
                d.abstractSigs.add(sig);
            } else {
                d.methodSigs.add(sig);
            }
        }
        return d;
    }

    /** extends/implements 子句 token 化（剥离泛型/注解），解析到 internal 名。 */
    static void parseClauseTokens(String clause, SrcDecl d, Map<String, String> imports, String pkgName) {
        String flat = eraseGenerics(clause);
        String mode = null;
        for (String tok : flat.split("[\\s,]+")) {
            if (tok.isEmpty()) {
                continue;
            }
            String low = tok.toLowerCase();
            if (low.equals("extends")) {
                mode = "extends";
                continue;
            }
            if (low.equals("implements")) {
                mode = "implements";
                continue;
            }
            if (mode == null || !tok.matches("[\\w.$]+")) {
                continue;
            }
            String internal = resolveTypeName(tok, imports, pkgName);
            if (internal == null) {
                continue;
            }
            if ("extends".equals(mode)) {
                if (!d.supers.contains(internal)) {
                    d.supers.add(internal);
                }
            } else if (!d.ifaces.contains(internal)) {
                d.ifaces.add(internal);
            }
        }
    }

    /** 剥离平衡的 <...> 泛型段。 */
    static String eraseGenerics(String s) {
        StringBuilder out = new StringBuilder();
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '<') {
                depth++;
            } else if (c == '>') {
                if (depth > 0) {
                    depth--;
                }
            } else if (depth == 0) {
                out.append(c);
            }
        }
        return out.toString();
    }

    static List<String> splitTopLevel(String params) {
        List<String> out = new ArrayList<>();
        int angle = 0;
        int last = 0;
        for (int i = 0; i < params.length(); i++) {
            char c = params.charAt(i);
            if (c == '<' || c == '[') {
                angle++;
            } else if (c == '>' || c == ']') {
                if (angle > 0) {
                    angle--;
                }
            } else if (c == ',' && angle == 0) {
                out.add(params.substring(last, i));
                last = i + 1;
            }
        }
        if (last < params.length()) {
            out.add(params.substring(last));
        }
        return out;
    }

    /** 类型名（简单/限定）-> internal；imports → 同包 → java.lang；含 Outer.Inner（$）解析。 */
    static String resolveTypeName(String tok, Map<String, String> imports, String pkgName) {
        String internal = null;
        if (tok.indexOf('.') >= 0) {
            // ① 全限定直读：a.b.C（.java 文件存在于 src 即认）
            String asPath = tok.replace('.', '/');
            if (fileExistsFor(asPath)) {
                internal = asPath;
            } else {
                // ② Outer.Inner：首段为已导入简单名 → FQCN$Inner
                String first = tok.substring(0, tok.indexOf('.'));
                String imp = imports.get(first);
                if (imp != null) {
                    String cand = imp.replace('.', '/') + "$"
                            + tok.substring(tok.indexOf('.') + 1).replace('.', '$');
                    if (fileExistsFor(cand)) {
                        internal = cand;
                    }
                }
                if (internal == null) {
                    // ③ 同包 Outer.Inner
                    String cand2 = (pkgName.isEmpty() ? "" : pkgName.replace('.', '/') + "/")
                            + tok.replace('.', '$');
                    if (fileExistsFor(cand2)) {
                        internal = cand2;
                    }
                }
            }
        } else {
            String imp = imports.get(tok);
            if (imp != null) {
                String cand = imp.replace('.', '/');
                if (fileExistsFor(cand)) {
                    internal = cand;
                }
            }
            if (internal == null && !pkgName.isEmpty()) {
                String cand = pkgName.replace('.', '/') + "/" + tok;
                if (fileExistsFor(cand)) {
                    internal = cand;
                }
            }
            if (internal == null) {
                String cand = "java/lang/" + tok;
                if (fileExistsFor(cand)) {
                    internal = cand; // Object/Enum/Runnable 等
                }
            }
        }
        return internal;
    }

    static final Set<String> FILE_EXIST_MEMO = new HashSet<>();
    static final Set<String> FILE_NOT_EXIST_MEMO = new HashSet<>();

    static boolean fileExistsFor(String internal) {
        if (FILE_EXIST_MEMO.contains(internal)) {
            return true;
        }
        if (FILE_NOT_EXIST_MEMO.contains(internal)) {
            return false;
        }
        boolean ok = Files.isRegularFile(srcPath(internal));
        if (ok) {
            FILE_EXIST_MEMO.add(internal);
        } else {
            FILE_NOT_EXIST_MEMO.add(internal);
        }
        return ok;
    }

    // ==================== gap 记录 ====================

    static void gap(String category, String detail) {
        gapLines.add("[" + category + "] " + detail);
        gapCategoryCounts.merge(category, 1L, Long::sum);
    }

    static String dotted(String internal) {
        return internal.replace('/', '.');
    }

    // ==================== 主入口 ====================

    @SuppressWarnings("unchecked")
    static void solve() {
        // T3-A 自动回退：排除集的 D 不注入任何继承边（深层冲突个案回退，记 gap）
        for (String ex : INHERIT_EXCLUDE) {
            gap("INHERIT_EXCLUDE", dotted(ex) + "（javac 冲突回退：该类不注入继承边）");
        }
        //（在候选收集前应用：步骤 3/5 的候选直接清空）
        // ---- 0) 推断层已判不可满足（X=enum）的原始对 ----
        for (String g : InheritanceInference.resolveGaps) {
            gap("ENUM_TARGET", g);
        }

        // ---- 1) 逐 D 消解（D 域：classNeeds ∪ ifaceNeeds 键）----
        TreeSet<String> ds = new TreeSet<>();
        ds.addAll(InheritanceInference.classNeeds.keySet());
        ds.addAll(InheritanceInference.ifaceNeeds.keySet());
        statClassNeeds = countPairs(InheritanceInference.classNeeds);
        statIfaceNeeds = countPairs(InheritanceInference.ifaceNeeds);

        Map<String, Map<String, Long>> classCand = new HashMap<>();  // D -> X -> ev
        Map<String, Map<String, Long>> ifaceCand = new HashMap<>();  // D -> I -> ev
        for (String d : ds) {
            classCand.put(d, flatten(InheritanceInference.classNeeds.get(d)));
            ifaceCand.put(d, flatten(InheritanceInference.ifaceNeeds.get(d)));
        }
        // T3-A 自动回退：排除集的 D 清空候选（不注入任何继承边）
        for (String ex : INHERIT_EXCLUDE) {
            classCand.computeIfPresent(ex, (k, v) -> new HashMap<>());
            ifaceCand.computeIfPresent(ex, (k, v) -> new HashMap<>());
            classCand.putIfAbsent(ex, new HashMap<>());
            ifaceCand.putIfAbsent(ex, new HashMap<>());
        }

        for (String d : ds) {
            int shape = shapeOf(d);
            // 防御重路由：classNeeds 中混入接口形态目标（形态判定与推断时点一致，理论不到达）
            Map<String, Long> cc = classCand.get(d);
            if (cc != null) {
                for (String x : new TreeSet<>(cc.keySet())) {
                    int xs = shapeOf(x);
                    if (xs == SHAPE_INTERFACE) {
                        Long ev = cc.remove(x);
                        ifaceCand.computeIfAbsent(d, k -> new HashMap<>()).put(x, ev);
                    } else if (xs == SHAPE_ENUM || xs == SHAPE_RECORD) {
                        gap(xs == SHAPE_ENUM ? "ENUM_TARGET" : "FINAL_TARGET",
                                dotted(d) + " -> " + dotted(x)
                                        + "（X 为 " + shapeWord(xs) + " 形态，不可作为超类型；evidence="
                                        + cc.remove(x) + "）");
                    }
                }
            }
            // ifaceNeeds 中混入类形态目标（同上）
            Map<String, Long> ic = ifaceCand.get(d);
            if (ic != null && shape == SHAPE_INTERFACE) {
                // 接口 D 的 extends 目标必须为接口：混入类形态 → IFACE_FORM gap
                for (String x : new TreeSet<>(ic.keySet())) {
                    int xs = shapeOf(x);
                    if (xs != SHAPE_INTERFACE) {
                        String origin = InheritanceInference.needOrigin(d, x);
                        gap("IFACE_FORM", dotted(d) + " 需 <: " + dotted(x)
                                + "（D=接口形态；X 保持 " + shapeWord(xs)
                                + " 形态：接口形态证据不足——无 implements 面、无 invokeinterface 面"
                                + (origin != null ? "；原始约束 W=" + origin : "")
                                + "；evidence=" + ic.remove(x) + "；建议 X 提升为 interface 后重生成）");
                    }
                }
            }
        }

        // ---- 2) src 真实存在（本模式语义）的 D：已声明→真值入 map；未声明→gap ----
        for (String d : ds) {
            SrcDecl decl = srcDeclOf(d);
            if (decl == null) {
                continue; // 本次将生成
            }
            MapEntry e = mapEntries.computeIfAbsent(dotted(d), k -> new MapEntry());
            e.shapeWord = decl.shape;
            Map<String, Long> cc = classCand.get(d);
            Map<String, Long> ic = ifaceCand.get(d);
            Set<String> declared = new HashSet<>();
            declared.addAll(decl.supers);
            declared.addAll(decl.ifaces);
            for (String s : decl.supers) {
                e.extendsFqcns.add(dotted(s));
                e.evidence.add("declared");
            }
            for (String i : decl.ifaces) {
                e.implementsFqcns.add(dotted(i));
                e.evidence.add("declared");
            }
            // 沿已声明闭包判满足
            Set<String> declaredClosure = declaredAncestorClosure(d);
            if (cc != null) {
                for (Map.Entry<String, Long> c : new TreeMap<>(cc).entrySet()) {
                    if (declared.contains(c.getKey()) || declaredClosure.contains(c.getKey())) {
                        statSatisfiedDeclared++;
                        continue;
                    }
                    String origin = InheritanceInference.needOrigin(d, c.getKey());
                    gap("HANDWRITTEN_SUPER", dotted(d) + "（src 已存在，未声明 extends "
                            + dotted(c.getKey()) + "）—— 需重放（删生成态再重生成）或手工补"
                            + "；evidence=" + c.getValue()
                            + (origin != null ? "；原始约束 W=" + origin : ""));
                }
                cc.clear();
            }
            if (ic != null) {
                for (Map.Entry<String, Long> c : new TreeMap<>(ic).entrySet()) {
                    if (declaredClosure.contains(c.getKey())) {
                        statSatisfiedDeclared++;
                        continue;
                    }
                    String origin = InheritanceInference.needOrigin(d, c.getKey());
                    gap("HANDWRITTEN_IFACE", dotted(d) + "（src 已存在，未声明 implements "
                            + dotted(c.getKey()) + "）—— 需重放或手工补"
                            + "；evidence=" + c.getValue()
                            + (origin != null ? "；原始约束 W=" + origin : ""));
                }
                ic.clear();
            }
        }

        // ---- 3) 生成面 D：类形态父选择 + 接口面（含 enum/接口语义）----
        Map<String, Long> chosenEv = new HashMap<>(); // D -> 选中父证据
        for (String d : ds) {
            int shape = shapeOf(d);
            if (srcDeclOf(d) != null) {
                continue; // 真实存在，已在步骤 2 处理
            }
            Map<String, Long> cc = classCand.get(d);
            Map<String, Long> ic = ifaceCand.get(d);
            if (cc == null || cc.isEmpty()) {
                continue;
            }
            if (shape == SHAPE_INTERFACE) {
                for (Map.Entry<String, Long> c : new TreeMap<>(cc).entrySet()) {
                    gap("IFACE_FORM", dotted(d) + " 需 <: " + dotted(c.getKey())
                            + "（D=接口形态；X 为 class 形态：接口形态证据不足"
                            + "；evidence=" + c.getValue() + "）");
                }
                continue;
            }
            if (shape == SHAPE_ENUM || shape == SHAPE_RECORD) {
                for (Map.Entry<String, Long> c : new TreeMap<>(cc).entrySet()) {
                    gap(shape == SHAPE_ENUM ? "ENUM_SUPER" : "FINAL_SUPER",
                            dotted(d) + " -> " + dotted(c.getKey())
                                    + "（D 为 " + shapeWord(shape) + " 形态，不可 extends；evidence="
                                    + c.getValue() + "）");
                }
                continue;
            }
            // 类 D：候选按证据降序，DIRECT_EV(1e6) 优先
            List<Map.Entry<String, Long>> cands = new ArrayList<>(cc.entrySet());
            cands.sort((a, b) -> {
                int c = Long.compare(b.getValue(), a.getValue());
                if (c != 0) {
                    return c;
                }
                return a.getKey().compareTo(b.getKey());
            });
            String parent = cands.get(0).getKey();
            parentOf.put(d, parent);
            chosenEv.put(d, cands.get(0).getValue());
            statDirectEdges += cands.get(0).getValue() >= InheritanceInference.DIRECT_EV ? 1 : 0;
        }

        // ---- 4) SCC 去环（emit 父边 + src 已声明 extends 边）----
        for (int round = 0; round < 8; round++) {
            List<List<String>> sccs = tarjanSCC();
            boolean any = false;
            for (List<String> scc : sccs) {
                if (scc.size() < 2) {
                    continue;
                }
                any = true;
                // 丢弃环中证据最低的 emit 边（父边只在 parentOf；已声明边不可动）
                String weakestD = null;
                long weakestEv = Long.MAX_VALUE;
                for (String n : scc) {
                    String p = parentOf.get(n);
                    if (p == null || !scc.contains(p)) {
                        continue;
                    }
                    long ev = chosenEv.getOrDefault(n, 0L);
                    if (ev < weakestEv) {
                        weakestEv = ev;
                        weakestD = n;
                    }
                }
                if (weakestD != null) {
                    String dropped = parentOf.remove(weakestD);
                    statDroppedEdges++;
                    gap("CYCLE", dotted(weakestD) + " -> " + dotted(dropped)
                            + "（版本偏差证据环，按证据数下采样丢弃；evidence=" + weakestEv
                            + "；环：" + scc.stream().limit(8)
                                    .map(InheritanceSolver::dotted)
                                    .reduce((a, b) -> a + " -> " + b).orElse("")
                            + "）");
                }
            }
            if (!any) {
                break;
            }
        }

        // ---- 5) 接口面 + 链式合并复检 ----
        for (String d : ds) {
            if (srcDeclOf(d) != null) {
                continue;
            }
            int shape = shapeOf(d);
            Map<String, Long> ic = ifaceCand.get(d);
            List<String> ifaces = new ArrayList<>();
            if (ic != null && !ic.isEmpty()) {
                List<Map.Entry<String, Long>> cands = new ArrayList<>(ic.entrySet());
                cands.sort((a, b) -> {
                    int c = Long.compare(b.getValue(), a.getValue());
                    return c != 0 ? c : a.getKey().compareTo(b.getKey());
                });
                for (Map.Entry<String, Long> c : cands) {
                    if (shapeOf(c.getKey()) != SHAPE_INTERFACE) {
                        continue; // 已在步骤 1/3 记 gap
                    }
                    ifaces.add(c.getKey());
                }
            }
            ifacesOf.put(d, ifaces);

            // 类候选链式合并：沿已 emit 超类链可达 → 满足；否则 SUPER_CONFLICT
            Map<String, Long> cc = classCand.get(d);
            if (cc != null && !cc.isEmpty()) {
                String parent = parentOf.get(d);
                Set<String> chain = parent == null ? Set.of() : emittedAncestorClosure(parent);
                for (Map.Entry<String, Long> c : new TreeMap<>(cc).entrySet()) {
                    String x = c.getKey();
                    if (parent != null && parent.equals(x)) {
                        continue;
                    }
                    if (chain.contains(x)) {
                        statChainMerged++;
                        continue;
                    }
                    // 接口形态可达性（implements 面含祖先 implements + 接口 extends 闭包）
                    if (ifaceReachable(d, x)) {
                        statChainMerged++;
                        continue;
                    }
                    String origin = InheritanceInference.needOrigin(d, x);
                    gap("SUPER_CONFLICT", dotted(d) + " 已选超类 "
                            + (parent == null ? "（无）" : dotted(parent))
                            + "，无法同时满足 extends " + dotted(x)
                            + "（emit 链上不可达；evidence=" + c.getValue()
                            + (origin != null ? "；原始约束 W=" + origin : "") + "）");
                }
            }
        }

        // ---- 5.5) 接口域 SCC 去环（接口间对称/传递 implements 环）----
        // class 域（parentOf）已在步骤 4 去环；接口域（ifacesOf）的环
        //（Recipe implements CraftingRecipe 且 CraftingRecipe implements Recipe——
        // 多 mod 语料版本交叉的对称接口约束）会让 javac cyclic inheritance。
        // 同 Tarjan 模式：环上丢证据最低边，迭代 ≤8 轮。
        for (int round = 0; round < 8; round++) {
            List<List<String>> sccs = ifaceTarjanSCC();
            boolean any = false;
            for (List<String> scc : sccs) {
                if (scc.size() < 2) {
                    continue;
                }
                any = true;
                String weakestA = null;
                String weakestB = null;
                long weakestEv = Long.MAX_VALUE;
                for (String a : scc) {
                    List<String> ifs = ifacesOf.get(a);
                    if (ifs == null) {
                        continue;
                    }
                    for (String b : ifs) {
                        if (!scc.contains(b)) {
                            continue;
                        }
                        long ev = ifaceCand.getOrDefault(a, Map.of()).getOrDefault(b, 0L);
                        if (ev < weakestEv) {
                            weakestEv = ev;
                            weakestA = a;
                            weakestB = b;
                        }
                    }
                }
                if (weakestA != null) {
                    List<String> ifs = ifacesOf.get(weakestA);
                    ifs.remove(weakestB);
                    statDroppedEdges++;
                    gap("CYCLE-IFACE", dotted(weakestA) + " -| " + dotted(weakestB)
                            + "（接口域版本偏差对称环，按证据数下采样丢弃；evidence=" + weakestEv
                            + "；环：" + scc.stream().limit(8)
                                    .map(InheritanceSolver::dotted)
                                    .reduce((x, y) -> x + " <-> " + y).orElse("")
                            + "）");
                }
            }
            if (!any) {
                break;
            }
        }

        // ---- 6) 方法/字段冲突 + 多接口 default 覆写 + 构造器 super 链（拓扑序两轮）----
        for (int iter = 0; iter < 2; iter++) {
            for (String d : topoOrder()) {
                resolveGenerationConflicts(d);
            }
        }

        // ---- 7) map 条目组装（生成面 D）----
        for (Map.Entry<String, String> e : parentOf.entrySet()) {
            MapEntry me = mapEntries.computeIfAbsent(dotted(e.getKey()), k -> new MapEntry());
            me.shapeWord = shapeWord(shapeOf(e.getKey()));
            if (!me.extendsFqcns.contains(dotted(e.getValue()))) {
                me.extendsFqcns.add(dotted(e.getValue()));
                me.evidence.add("evidence="
                        + evidenceText(e.getKey(), e.getValue(), InheritanceInference.classNeeds));
            }
        }
        for (Map.Entry<String, List<String>> e : ifacesOf.entrySet()) {
            if (e.getValue().isEmpty()) {
                continue;
            }
            MapEntry me = mapEntries.computeIfAbsent(dotted(e.getKey()), k -> new MapEntry());
            me.shapeWord = shapeWord(shapeOf(e.getKey()));
            for (String i : e.getValue()) {
                if (!me.implementsFqcns.contains(dotted(i))) {
                    me.implementsFqcns.add(dotted(i));
                    me.evidence.add("evidence="
                            + evidenceText(e.getKey(), i, InheritanceInference.ifaceNeeds));
                }
            }
        }
        // extends 目标补 kind 裸条目（inheritance_checker 的 in_map 解析契约）
        TreeSet<String> targets = new TreeSet<>();
        for (MapEntry me : mapEntries.values()) {
            for (String t : me.extendsFqcns) {
                targets.add(t.replace('.', '/'));
            }
        }
        for (String t : targets) {
            String fq = dotted(t);
            if (!mapEntries.containsKey(fq)) {
                MapEntry me = mapEntries.computeIfAbsent(fq, k -> new MapEntry());
                me.shapeWord = shapeWord(shapeOf(t));
            }
        }
    }

    static String evidenceText(String d, String x, Map<String, Map<String, long[]>> needs) {
        Map<String, long[]> sub = needs.get(d);
        if (sub != null && sub.containsKey(x)) {
            long ev = sub.get(x)[0];
            return ev >= InheritanceInference.DIRECT_EV ? "direct" : Long.toString(ev);
        }
        return "?";
    }

    static long countPairs(Map<String, Map<String, long[]>> m) {
        long n = 0;
        for (Map<String, long[]> v : m.values()) {
            n += v.size();
        }
        return n;
    }

    static Map<String, Long> flatten(Map<String, long[]> in) {
        if (in == null || in.isEmpty()) {
            return new HashMap<>();
        }
        Map<String, Long> out = new HashMap<>();
        for (Map.Entry<String, long[]> e : in.entrySet()) {
            out.put(e.getKey(), e.getValue()[0]);
        }
        return out;
    }

    // ==================== 已声明祖先闭包（src 解析递归）====================

    static final Map<String, Set<String>> DECL_CLOSURE_MEMO = new HashMap<>();

    static Set<String> declaredAncestorClosure(String internal) {
        Set<String> memo = DECL_CLOSURE_MEMO.get(internal);
        if (memo != null) {
            return memo;
        }
        Set<String> out = new HashSet<>();
        DECL_CLOSURE_MEMO.put(internal, out); // 先置防环
        ArrayDeque<String> q = new ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        SrcDecl d = srcDeclOf(internal);
        if (d != null) {
            q.addAll(d.supers);
            q.addAll(d.ifaces);
            seen.add(internal);
        }
        int budget = 256;
        while (!q.isEmpty() && budget-- > 0) {
            String c = q.poll();
            if (!seen.add(c)) {
                continue;
            }
            out.add(c);
            SrcDecl cd = srcDeclOf(c);
            if (cd != null) {
                q.addAll(cd.supers);
                q.addAll(cd.ifaces);
            }
        }
        return out;
    }

    // ==================== emit 祖先闭包 / 接口可达性 ====================

    static Set<String> emittedAncestorClosure(String start) {
        Set<String> out = new HashSet<>();
        String c = start;
        for (int i = 0; i < 128 && c != null; i++) {
            if (!out.add(c)) {
                break;
            }
            SrcDecl decl = srcDeclOf(c);
            if (decl != null) {
                out.addAll(declaredAncestorClosure(c));
                break; // 真实类的链由 src 决定
            }
            c = parentOf.get(c);
        }
        return out;
    }

    /** D 经已 emit 的 implements 面（含超类链 implements + 接口 extends 闭包）是否 <: x。 */
    static boolean ifaceReachable(String d, String x) {
        ArrayDeque<String> q = new ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        q.add(d);
        seen.add(d);
        int budget = 512;
        while (!q.isEmpty() && budget-- > 0) {
            String c = q.poll();
            if (c.equals(x)) {
                return true;
            }
            if (srcDeclOf(c) != null) {
                for (String t : declaredAncestorClosure(c)) {
                    if (t.equals(x)) {
                        return true;
                    }
                }
                // 真实类：其 implements 面由声明闭包判定，其超类也可能 emit 面未覆盖——继续走声明超类
                SrcDecl decl = srcDeclOf(c);
                if (decl != null) {
                    q.addAll(decl.supers);
                }
                continue;
            }
            List<String> ifs = ifacesOf.get(c);
            if (ifs != null) {
                for (String i : ifs) {
                    if (seen.add(i)) {
                        q.add(i);
                    }
                }
            }
            String p = parentOf.get(c);
            if (p != null && seen.add(p)) {
                q.add(p);
            }
        }
        return false;
    }

    // ==================== Tarjan SCC（parentOf ∪ 已声明 extends）====================

    /** 接口域 SCC：ifacesOf 的接口边（A implements B，双端接口形态）。 */
    static List<List<String>> ifaceTarjanSCC() {
        Map<String, List<String>> g = new HashMap<>();
        TreeSet<String> nodes = new TreeSet<>();
        for (Map.Entry<String, List<String>> e : ifacesOf.entrySet()) {
            String a = e.getKey();
            for (String b : e.getValue()) {
                if (a.equals(b)) {
                    continue; // 自环防御（理论上候选层已排除）
                }
                nodes.add(a);
                nodes.add(b);
                g.computeIfAbsent(a, k -> new ArrayList<>(2)).add(b);
            }
        }
        List<List<String>> sccs = new ArrayList<>();
        Map<String, Integer> idx = new HashMap<>();
        Map<String, Integer> low = new HashMap<>();
        Map<String, Boolean> onStack = new HashMap<>();
        java.util.Deque<String> stack = new ArrayDeque<>();
        int[] counter = {0};
        for (String start : nodes) {
            if (idx.containsKey(start)) {
                continue;
            }
            tarjan(start, g, idx, low, onStack, stack, counter, sccs);
        }
        return sccs;
    }

    static List<List<String>> tarjanSCC() {
        // 合并图：node -> 出边（extends 方向）
        Map<String, List<String>> g = new HashMap<>();
        TreeSet<String> nodes = new TreeSet<>();
        for (Map.Entry<String, String> e : parentOf.entrySet()) {
            nodes.add(e.getKey());
            nodes.add(e.getValue());
            g.computeIfAbsent(e.getKey(), k -> new ArrayList<>(2)).add(e.getValue());
        }
        for (Map.Entry<String, MapEntry> e : mapEntries.entrySet()) {
            for (String ext : e.getValue().extendsFqcns) {
                String from = e.getKey().replace('.', '/');
                String to = ext.replace('.', '/');
                nodes.add(from);
                nodes.add(to);
                if (parentOf.containsKey(from)) {
                    continue; // emit 边已计
                }
                g.computeIfAbsent(from, k -> new ArrayList<>(2)).add(to);
            }
        }
        // T3-A 修复：手写 src 声明边并入（RecipeChoice 案例：生成 RecipeChoice extends
        // $MaterialChoice（parentOf）+ 手写 MaterialChoice extends RecipeChoice（src 声明）
        // → 组合环在 SCC 不可见（步骤 7 前无声明边）→ checker 报 cycles=1）
        for (String n : new TreeSet<>(nodes)) {
            SrcDecl sd = srcDeclOf(n);
            if (sd != null) {
                for (String s : sd.supers) {
                    if (!n.equals(s)) {
                        nodes.add(s);
                        g.computeIfAbsent(n, k -> new ArrayList<>(2)).add(s);
                    }
                }
            }
        }
        List<List<String>> sccs = new ArrayList<>();
        Map<String, Integer> idx = new HashMap<>();
        Map<String, Integer> low = new HashMap<>();
        Map<String, Boolean> onStack = new HashMap<>();
        java.util.Deque<String> stack = new ArrayDeque<>();
        int[] counter = {0};
        for (String start : nodes) {
            if (idx.containsKey(start)) {
                continue;
            }
            tarjan(start, g, idx, low, onStack, stack, counter, sccs);
        }
        return sccs;
    }

    static void tarjan(String v, Map<String, List<String>> g, Map<String, Integer> idx,
            Map<String, Integer> low, Map<String, Boolean> onStack, java.util.Deque<String> stack,
            int[] counter, List<List<String>> sccs) {
        // 迭代版 Tarjan（递归深度防御：语料层次可达深链）
        class Frame0 {
            final String v;
            final List<String> outs;
            int i;

            Frame0(String v, List<String> outs) {
                this.v = v;
                this.outs = outs;
            }
        }
        ArrayDeque<Frame0> frames = new ArrayDeque<>();
        idx.put(v, counter[0]);
        low.put(v, counter[0]);
        counter[0]++;
        stack.push(v);
        onStack.put(v, true);
        frames.push(new Frame0(v, g.getOrDefault(v, List.of())));
        while (!frames.isEmpty()) {
            Frame0 f = frames.peek();
            if (f.i < f.outs.size()) {
                String w = f.outs.get(f.i++);
                if (!idx.containsKey(w)) {
                    idx.put(w, counter[0]);
                    low.put(w, counter[0]);
                    counter[0]++;
                    stack.push(w);
                    onStack.put(w, true);
                    frames.push(new Frame0(w, g.getOrDefault(w, List.of())));
                } else if (Boolean.TRUE.equals(onStack.get(w))) {
                    low.put(f.v, Math.min(low.get(f.v), idx.get(w)));
                }
            } else {
                frames.pop();
                if (!frames.isEmpty()) {
                    Frame0 p = frames.peek();
                    low.put(p.v, Math.min(low.get(p.v), low.get(f.v)));
                }
                if (low.get(f.v).equals(idx.get(f.v))) {
                    List<String> scc = new ArrayList<>();
                    String w;
                    do {
                        w = stack.pop();
                        onStack.put(w, false);
                        scc.add(w);
                    } while (!w.equals(f.v));
                    sccs.add(scc);
                }
            }
        }
    }

    // ==================== 生成面冲突消解（拓扑序）====================

    static List<String> topoOrder() {
        TreeSet<String> all = new TreeSet<>();
        all.addAll(parentOf.keySet());
        all.addAll(ifacesOf.keySet());
        Map<String, Integer> depth = new HashMap<>();
        List<String> order = new ArrayList<>(all.size());
        for (String d : all) {
            int dep = 0;
            String c = d;
            Set<String> seen = new HashSet<>();
            while (c != null && seen.add(c) && dep < 1000) {
                c = parentOf.get(c);
                dep++;
            }
            depth.put(d, dep);
        }
        order.addAll(all);
        order.sort(Comparator.<String>comparingInt(depth::get).thenComparing(s -> s));
        return order;
    }

    static void resolveGenerationConflicts(String d) {
        if (srcDeclOf(d) != null) {
            return; // 真实类不改写面（其子类消解只看超类链上的 EMIT 面，真实父面不参与删法）
        }
        String p = parentOf.get(d);
        Set<String> drops = dropMethods.computeIfAbsent(d, k -> new HashSet<>());

        // ---- 方法冲突（对超类链最近祖先）----
        Set<String> keys = StubGenerator.methodRefs.getOrDefault(d, Set.of());
        for (String key : new TreeSet<>(keys)) {
            if (drops.contains(key)) {
                continue;
            }
            int paren = key.indexOf('(');
            if (paren < 0) {
                continue;
            }
            String name = key.substring(0, paren);
            String desc = key.substring(paren);
            String ek = erasureKey(name, desc);
            if (ek == null) {
                continue;
            }
            String[] anc = nearestAncestorAny(d, ek);
            if (anc == null) {
                continue; // 链上无人声明 → 保留
            }
            String ancKey = anc[0];
            String ancRet = anc[1];
            String myRet = retOf(desc);
            if (myRet == null) {
                continue;
            }
            if (ancRet.equals(myRet)) {
                drops.add(key); // 返回同 → 删子类版（继承）
                continue;
            }
            // 返回不同 → 调用点计数高者保留
            long mine = callCount(d, key);
            long theirs = callCount(anc[2], ancKey);
            if (theirs >= mine) {
                drops.add(key);
            } else {
                dropMethods.computeIfAbsent(anc[2], k -> new HashSet<>()).add(ancKey);
            }
        }

        // ---- T3-A 修复：D 的直接接口面两两冲突消解（兄弟接口同 erasure 不同返回）----
        // World 案例：IBlockDisplayReader 与 IBlockReader 同为 World 的 extends 面，
        // 两者方法冲突（同 erasure 不同返回）→ javac "types A and B are incompatible"。
        // 消解：冲突方法对取调用点计数高的一方保留，弱侧接口的方法 drop。
        List<String> myIfs = ifacesOf.get(d);
        if ("net/minecraft/world/World".equals(d)) {
            System.err.println("[DBG-W] myIfs=" + myIfs
                    + " funcKeys(IBR)=" + effectiveMethods("net/minecraft/world/IBlockReader").stream()
                            .filter(k -> k.startsWith("func_175625_s")).toList()
                    + " funcKeys(IBDR)=" + effectiveMethods("net/minecraft/world/IBlockDisplayReader").stream()
                            .filter(k -> k.startsWith("func_175625_s")).toList());
        }
        if (myIfs != null && myIfs.size() >= 2) {
            for (int x = 0; x < myIfs.size(); x++) {
                for (int y = x + 1; y < myIfs.size(); y++) {
                    String ia = myIfs.get(x);
                    String ib = myIfs.get(y);
                    java.util.Set<String> ka = effectiveMethods(ia);
                    java.util.Set<String> kb = effectiveMethods(ib);
                    // ① 同 key 双接口（unrelated defaults——同签名 default 也必须消一侧）
                    for (String key : new HashSet<>(kb)) {
                        if (ka.contains(key)) {
                            dropMethods.computeIfAbsent(ib, k -> new HashSet<>()).add(key);
                            gap("IFACE_CLASH", dotted(d) + " 的接口 " + dotted(ib) + "." + key
                                    + " 与 " + dotted(ia) + " 同签名 default（unrelated defaults），丢后到侧");
                        }
                    }
                    // ② 同 erasure 不同 key（返回类型冲突）→ 计数高者保留
                    java.util.Map<String, String> bestOf = new HashMap<>(); // ek -> winner key
                    java.util.Map<String, String> winnerIface = new HashMap<>();
                    java.util.Map<String, Long> bestCnt = new HashMap<>();
                    for (String cur : new String[]{ia, ib}) {
                        for (String key : effectiveMethods(cur)) {
                            if (dropMethods.getOrDefault(cur, java.util.Set.of()).contains(key)) {
                                continue; // ① 已 drop
                            }
                            int paren = key.indexOf('(');
                            if (paren < 0) {
                                continue;
                            }
                            String ek = erasureKey(key.substring(0, paren), key.substring(paren));
                            if (ek == null) {
                                continue;
                            }
                            long c = callCount(cur, key);
                            String prev = bestOf.get(ek);
                            if (prev == null || c > bestCnt.getOrDefault(ek, 0L)) {
                                if (prev != null) {
                                    String prevOwner = winnerIface.get(ek);
                                    dropMethods.computeIfAbsent(prevOwner, k -> new HashSet<>()).add(prev);
                                }
                                bestOf.put(ek, key);
                                winnerIface.put(ek, cur);
                                bestCnt.put(ek, c);
                            } else {
                                dropMethods.computeIfAbsent(cur, k -> new HashSet<>()).add(key);
                                gap("IFACE_CLASH", dotted(d) + " 的接口 " + dotted(cur) + "."
                                        + key + " 败给 " + dotted(winnerIface.get(ek)) + "."
                                        + bestOf.get(ek) + "（兄弟接口同 erasure 返回冲突）");
                            }
                        }
                    }
                }
            }
        }

        // ---- T3-A 修复：手写祖先面冲突消解 + 抽象补齐闭包 ----
        // src 手写祖先（父链 + 接口链，BFS）的签名面与 D 的冲突（返回类型不同 → 删 D 侧）；
        // 手写抽象方法（abstract / 接口非 default）沿链传递，D 未声明 → 必须 override。
        // 生成祖先已声明面（methodRefs - drops）与已补面（abstractImpl）视为已满足。
        Map<String, String> needImpl = new LinkedHashMap<>();
        Map<String, String> myLooseKey = new HashMap<>(); // loose -> name+desc
        for (String key : keys) {
            int paren = key.indexOf('(');
            if (paren < 0) {
                continue;
            }
            String lk = looseErasure(key.substring(0, paren), key.substring(paren));
            if (lk != null) {
                myLooseKey.putIfAbsent(lk, key);
            }
        }
        {
            Set<String> seenA = new HashSet<>();
            java.util.Deque<String> q = new ArrayDeque<>();
            if (p != null && seenA.add(p)) {
                q.add(p);
            }
            if (myIfs != null) {
                for (String i : myIfs) {
                    if (seenA.add(i)) {
                        q.add(i);
                    }
                }
            }
            int steps = 0;
            while (!q.isEmpty() && steps++ < 512) {
                String a = q.poll();
                Set<String> declared = new HashSet<>();
                Map<String, String> abstracts = new LinkedHashMap<>();
                SrcDecl sd = srcDeclOf(a);
                if (sd != null) {
                    for (String sig : sd.methodSigs) {
                        String lk = looseSigKey(sig);
                        if (lk != null) {
                            declared.add(lk);
                        }
                    }
                    for (String sig : sd.abstractSigs) {
                        String lk = looseSigKey(sig);
                        if (lk != null) {
                            abstracts.putIfAbsent(lk, sig);
                        }
                    }
                } else {
                    // 生成祖先：声明面（未 drop + forcedOverride）+ 已补面均满足
                    for (String key : effectiveMethods(a)) {
                        int paren = key.indexOf('(');
                        if (paren < 0) {
                            continue;
                        }
                        String lk = looseErasure(key.substring(0, paren), key.substring(paren));
                        if (lk != null) {
                            declared.add(lk);
                        }
                    }
                    Map<String, String> ai = abstractImpl.get(a);
                    if (ai != null) {
                        for (String lk : ai.keySet()) {
                            declared.add(lk);
                        }
                    }
                }
                // 手写签名冲突：D 的方法 vs 手写祖先方法（有体 + 抽象）返回类型不同 → 删 D 侧
                // （抽象面也纳入：D 的声明无法 override 抽象（如 int vs Object）时同样必须让位）
                if (sd != null) {
                    List<String> allAncestorSigs = new ArrayList<>(sd.methodSigs);
                    allAncestorSigs.addAll(sd.abstractSigs);
                    for (String sig : allAncestorSigs) {
                        String lk = looseSigKey(sig);
                        String myKey = lk == null ? null : myLooseKey.get(lk);
                        if (myKey == null) {
                            continue;
                        }
                        int mp = myKey.indexOf('(');
                        String ancRet = looseType(sigRetOf(sig));
                        String myRet = looseType(StubGenerator.retOf(myKey.substring(mp)));
                        if (!ancRet.isEmpty() && !myRet.isEmpty() && !ancRet.equals(myRet)) {
                            drops.add(myKey);
                            gap("RET_CLASH", dotted(d) + "." + myKey + " vs "
                                    + dotted(a) + "." + lk + "（返回类型冲突 " + myRet
                                    + "/" + ancRet + "，删子类版继承祖先面）");
                        }
                    }
                }
                needImpl.keySet().removeAll(declared);
                for (Map.Entry<String, String> e2 : abstracts.entrySet()) {
                    if (!declared.contains(e2.getKey())) {
                        needImpl.putIfAbsent(e2.getKey(), e2.getValue());
                    }
                }
                // 沿链上推（父 + 接口）——抽象沿继承链传递
                // 修复：手写祖先的手写声明父（sd.supers/sd.ifaces，如 Player extends
                // CommandSender 的 isOp 抽象）也必须上推——原逻辑只走生成面
                // parentOf/ifacesOf，手写链的抽象全部漏收
                if (sd != null) {
                    for (String s2 : sd.supers) {
                        if (seenA.add(s2)) {
                            q.add(s2);
                        }
                    }
                    for (String s2 : sd.ifaces) {
                        if (seenA.add(s2)) {
                            q.add(s2);
                        }
                    }
                }
                String ap = parentOf.get(a);
                if (ap != null && seenA.add(ap)) {
                    q.add(ap);
                }
                List<String> aifs = ifacesOf.get(a);
                if (aifs != null) {
                    for (String i : aifs) {
                        if (seenA.add(i)) {
                            q.add(i);
                        }
                    }
                }
            }
        }
        // 排除 D 自身已声明面：仅当方法未被 drop 且返回类型与抽象 loose 相同
        // （协变不可靠地判定时保守补齐；被 drop 的声明不会 emit，抽象仍需补齐）
        {
            java.util.Iterator<String> it = needImpl.keySet().iterator();
            while (it.hasNext()) {
                String lk = it.next();
                String myKey = myLooseKey.get(lk);
                if (myKey == null) {
                    continue;
                }
                if (drops.contains(myKey)) {
                    continue; // 已 drop（RET_CLASH）→ 不排除，补齐
                }
                String absSig = needImpl.get(lk);
                int mp = myKey.indexOf('(');
                String myRetLk = looseType(StubGenerator.retOf(myKey.substring(mp)));
                String absRetLk = looseType(sigRetOf(absSig));
                if (myRetLk.equals(absRetLk)) {
                    it.remove(); // 合法 override → 抽象已满足
                } else {
                    drops.add(myKey); // D 侧无法 override 抽象 → drop，补齐接管（防 already defined）
                }
            }
        }
        // 排除多接口 default 冲突覆写面：仅当 forcedOverride 返回与抽象 loose 相同
        //（不兼容时 forcedOverride 让位——删除该覆写，保留补齐）
        Map<String, String> foEarly = forcedOverrides.get(d);
        if (foEarly != null) {
            java.util.Iterator<Map.Entry<String, String>> fit = foEarly.entrySet().iterator();
            while (fit.hasNext()) {
                Map.Entry<String, String> fe = fit.next();
                String foKey = fe.getValue();
                int fp = foKey.indexOf('(');
                if (fp < 0) {
                    continue;
                }
                String lk = looseErasure(foKey.substring(0, fp), foKey.substring(fp));
                String absSig = lk == null ? null : needImpl.get(lk);
                if (absSig == null) {
                    continue;
                }
                String foRetLk = looseType(StubGenerator.retOf(foKey.substring(fp)));
                String absRetLk = looseType(sigRetOf(absSig));
                if (foRetLk.equals(absRetLk)) {
                    needImpl.remove(lk); // 兼容 override → 抽象已满足
                } else {
                    fit.remove(); // 不兼容 → 覆写让位，保留补齐
                }
            }
        }
        if (!needImpl.isEmpty()) {
            abstractImpl.put(d, needImpl);
        }

        // ---- 多接口 default 冲突覆写 ----
        List<String> ifs = myIfs;
        if (ifs != null && ifs.size() >= 1) {
            Map<String, List<String[]>> byErasure = new HashMap<>();
            Set<String> ifaceSet = new HashSet<>();
            collectIfaceMethods(ifs, ifaceSet, byErasure, 0);
            for (Map.Entry<String, List<String[]>> en : byErasure.entrySet()) {
                Set<String> owners = new HashSet<>();
                for (String[] m : en.getValue()) {
                    owners.add(m[1]); // [0]=name+desc [1]=owner（长度 2；原 m[2] 越界）
                }
                if (owners.size() < 2) {
                    continue;
                }
                // D 已声明同 erasure → 已满足
                if (declaresErasure(d, en.getKey())) {
                    continue;
                }
                String[] winner = null;
                long best = -1;
                for (String[] m : en.getValue()) {
                    long c = callCount(m[1], m[0]); // owner, key
                    if (c > best || (c == best && (winner == null || m[0].compareTo(winner[0]) < 0))) {
                        best = c;
                        winner = m;
                    }
                }
                if (winner != null) {
                    forcedOverrides.computeIfAbsent(d, k -> new HashMap<>())
                            .put(en.getKey(), winner[0]);
                }
            }
        }

        // ---- 字段遮蔽 ----
        Set<String> fdrop = dropFields.computeIfAbsent(d, k -> new HashSet<>());
        Map<String, String> fields = StubGenerator.fieldRefs.getOrDefault(d, Map.of());
        for (Map.Entry<String, String> f : fields.entrySet()) {
            String c = p;
            Set<String> seen = new HashSet<>();
            for (int i = 0; i < 128 && c != null && seen.add(c); i++) {
                Map<String, String> af = StubGenerator.fieldRefs.getOrDefault(c, Map.of());
                String ad = af.get(f.getKey());
                if (ad != null) {
                    if (ad.equals(f.getValue())) {
                        fdrop.add(f.getKey()); // 同名同 desc → 删子类版
                    }
                    break; // 最近祖先定遮蔽语义
                }
                c = srcDeclOf(c) != null ? null : parentOf.get(c);
            }
        }

        // ---- 构造器 super 链：父为 src 真实类且无 ()V ----
        if (p != null && srcDeclOf(p) != null) {
            SrcDecl pd = srcDeclOf(p);
            if (pd != null && pd.hasAnyCtor && !pd.hasNoArgCtor) {
                List<List<String>> ctors = new ArrayList<>(pd.ctorParams);
                ctors.sort(Comparator.comparingInt(List::size));
                ctorSuperParams.put(d, ctors.get(0));
            }
        }
    }

    /** BFS 上推帮助：手写节点走声明链（sd.supers/ifaces），生成节点走 parentOf/ifacesOf。 */
    static void enqueueAncestors(String a, java.util.Set<String> seen, java.util.Deque<String> q) {
        SrcDecl sd = srcDeclOf(a);
        if (sd != null) {
            for (String s : sd.supers) {
                if (seen.add(s)) {
                    q.add(s);
                }
            }
            for (String s : sd.ifaces) {
                if (seen.add(s)) {
                    q.add(s);
                }
            }
            return;
        }
        String p = parentOf.get(a);
        if (p != null && seen.add(p)) {
            q.add(p);
        }
        List<String> ifs = ifacesOf.get(a);
        if (ifs != null) {
            for (String i : ifs) {
                if (seen.add(i)) {
                    q.add(i);
                }
            }
        }
    }

    /** 生成类的有效方法面 key 集（methodRefs - drops ∪ forcedOverrides）——冲突/抽象匹配统一用。 */
    static java.util.Set<String> effectiveMethods(String c) {
        java.util.Set<String> out = new HashSet<>();
        java.util.Set<String> drop = dropMethods.getOrDefault(c, Set.of());
        for (String key : StubGenerator.methodRefs.getOrDefault(c, Set.of())) {
            if (!drop.contains(key)) {
                out.add(key);
            }
        }
        Map<String, String> fo = forcedOverrides.get(c);
        if (fo != null) {
            out.addAll(fo.values());
        }
        return out;
    }

    /** 超类链最近同 erasure 方法：[name+desc, retDesc, ownerInternal]。 */
    static String[] nearestAncestorMethod(String start, String erasureKey) {
        String c = start;
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 128 && c != null && seen.add(c); i++) {
            String best = null;
            for (String key : effectiveMethods(c)) {
                int paren = key.indexOf('(');
                if (paren < 0) {
                    continue;
                }
                String ek = erasureKey(key.substring(0, paren), key.substring(paren));
                if (ek == null || !ek.equals(erasureKey)) {
                    continue;
                }
                // winner 语义（同 nearestAncestorAny 修复）
                if (best == null || callCount(c, key) > callCount(c, best)) {
                    best = key;
                }
            }
            if (best != null) {
                int bp = best.indexOf('(');
                String ret = retOf(best.substring(bp));
                if (ret != null) {
                    return new String[]{best, ret, c};
                }
            }
            if (srcDeclOf(c) != null) {
                return null; // 真实父面未知 → 不做删法（保守保留）
            }
            c = parentOf.get(c);
        }
        return null;
    }

    /**
     * T3-A 修复：全祖先同 erasure 搜索（父链 + 接口闭包）。
     * Sign 案例根因：D(class) implements I(interface) 的同 erasure 返回类型冲突
     * （Sign.getX()I vs InventoryHolder.getX()D——"getZ() in Sign cannot implement
     * getZ() in InventoryHolder"）——nearestAncestorMethod 只查父链，接口面
     * default 与 D 的冲突未消解。此处补接口闭包（沿 ifacesOf 上推）。
     */
    static String[] nearestAncestorAny(String d, String erasureKey) {
        String[] r = nearestAncestorMethod(parentOf.get(d), erasureKey);
        if (r != null) {
            return r;
        }
        List<String> ifs = ifacesOf.get(d);
        if (ifs == null) {
            return null;
        }
        Set<String> seen = new HashSet<>();
        java.util.Deque<String> q = new ArrayDeque<>();
        for (String i : ifs) {
            if (seen.add(i)) {
                q.add(i);
            }
        }
        while (!q.isEmpty()) {
            String c = q.poll();
            String best = null;
            for (String key : effectiveMethods(c)) {
                int paren = key.indexOf('(');
                if (paren < 0) {
                    continue;
                }
                String ek = erasureKey(key.substring(0, paren), key.substring(paren));
                if (ek == null || !ek.equals(erasureKey)) {
                    continue;
                }
                // winner 语义：同 erasure 多 desc（InventoryHolder 的 getX()D 与
                // getX()Ljava/lang/Object; 实证案例）——emit 只出计数高者，drop 必须
                // 打在 winner 版上，否则冲突残留（旧代码取首个匹配导致全案 clash）
                if (best == null || callCount(c, key) > callCount(c, best)) {
                    best = key;
                }
            }
            if (best != null) {
                int bp = best.indexOf('(');
                String ret = retOf(best.substring(bp));
                if (ret != null) {
                    return new String[]{best, ret, c};
                }
            }
            List<String> sif = ifacesOf.get(c);
            if (sif != null) {
                for (String i : sif) {
                    if (seen.add(i)) {
                        q.add(i);
                    }
                }
            }
            // 手写接口的声明父链（default 冲突沿手写 extends 传递）
            SrcDecl sd = srcDeclOf(c);
            if (sd != null) {
                for (String s2 : sd.supers) {
                    if (seen.add(s2)) {
                        q.add(s2);
                    }
                }
                for (String s2 : sd.ifaces) {
                    if (seen.add(s2)) {
                        q.add(s2);
                    }
                }
            }
        }
        return null;
    }

    static void collectIfaceMethods(List<String> ifs, Set<String> seen,
            Map<String, List<String[]>> byErasure, int depth) {
        if (depth > 16) {
            return;
        }
        for (String i : ifs) {
            if (!seen.add(i)) {
                continue;
            }
            for (String key : StubGenerator.methodRefs.getOrDefault(i, Set.of())) {
                int paren = key.indexOf('(');
                if (paren < 0) {
                    continue;
                }
                String ek = erasureKey(key.substring(0, paren), key.substring(paren));
                if (ek == null) {
                    continue;
                }
                byErasure.computeIfAbsent(ek, k -> new ArrayList<>())
                        .add(new String[]{key, i}); // [0]=name+desc [1]=owner
            }
            List<String> superIfs = ifacesOf.get(i);
            if (superIfs != null) {
                collectIfaceMethods(superIfs, seen, byErasure, depth + 1);
            }
        }
    }

    static boolean declaresErasure(String d, String erasureKey) {
        for (String key : StubGenerator.methodRefs.getOrDefault(d, Set.of())) {
            int paren = key.indexOf('(');
            if (paren < 0) {
                continue;
            }
            String ek = erasureKey(key.substring(0, paren), key.substring(paren));
            if (ek != null && ek.equals(erasureKey)) {
                return true;
            }
        }
        // T3-A：抽象补齐面也算已声明（多接口 default 覆写段不重复）
        Map<String, String> ai = abstractImpl.get(d);
        if (ai != null) {
            String ekLoose = looseFromErasureKey(erasureKey);
            if (ekLoose != null && ai.containsKey(ekLoose)) {
                return true;
            }
        }
        return false;
    }

    /** 生成面 erasureKey（fq 参数）-> loose 键（末段参数），与 looseSigKey 同构。 */
    static String looseFromErasureKey(String ek) {
        int op = ek.indexOf('(');
        if (op < 0) {
            return null;
        }
        String name = ek.substring(0, op);
        String params = ek.substring(op + 1, ek.lastIndexOf(')'));
        StringBuilder sbk = new StringBuilder(name).append('(');
        if (!params.isEmpty()) {
            for (String one : params.split(",", -1)) {
                if (one.isEmpty()) {
                    continue;
                }
                sbk.append(looseType(one.trim())).append(',');
            }
        }
        return sbk.append(')').toString();
    }

    // ==================== T3-A loose 键（手写签名 ↔ 生成面 erasure 归一）====================

    /** 类型文本归一：剥泛型/空白，变参转数组；点分取末段；【保留数组维度】（跨域签名比较用）。 */
    static String looseType(String t) {
        if (t == null) {
            return "";
        }
        String s = t.trim();
        while (s.contains("<") && s.contains(">")) {
            String next = s.replaceAll("<[^<>]*>", "");
            if (next.equals(s)) {
                break;
            }
            s = next;
        }
        s = s.replace("...", "[]").trim();
        int dot = s.lastIndexOf('.');
        // 点分取末段（保留 [] 后缀：先取维度计数）
        int dims = 0;
        String core = s;
        while (core.endsWith("[]")) {
            dims++;
            core = core.substring(0, core.length() - 2);
        }
        int d2 = core.lastIndexOf('.');
        if (d2 >= 0) {
            core = core.substring(d2 + 1);
        }
        StringBuilder out = new StringBuilder(core.trim());
        for (int i = 0; i < dims; i++) {
            out.append("[]");
        }
        return out.toString();
    }

    /** 手写签名 "RET NAME(PARAMS)" -> loose 键 "name(looseParam,...)"；无参 = name()。 */
    static String looseSigKey(String sig) {
        int op = sig.indexOf('(');
        int cl = sig.lastIndexOf(')');
        if (op < 0 || cl < op) {
            return null;
        }
        String head = sig.substring(0, op).trim();
        int sp = head.lastIndexOf(' ');
        if (sp < 0) {
            return null; // 只有方法名无返回类型——奇形，交由迭代修复
        }
        String name = head.substring(sp + 1);
        String params = sig.substring(op + 1, cl).trim();
        StringBuilder sbk = new StringBuilder(name).append('(');
        if (!params.isEmpty()) {
            for (String one : splitTopLevel(params)) {
                String t = one.trim();
                int s2 = t.lastIndexOf(' ');
                String ty = s2 > 0 ? t.substring(0, s2).trim() : t;
                if (ty.startsWith("final ")) {
                    ty = ty.substring(6).trim();
                }
                sbk.append(looseType(ty)).append(',');
            }
        }
        return sbk.append(')').toString();
    }

    /** 生成面 name+desc -> loose 键（与 looseSigKey 同构比较）。 */
    static String looseErasure(String name, String desc) {
        List<String> params = StubGenerator.paramsOf(desc);
        if (params == null) {
            return null;
        }
        StringBuilder sbk = new StringBuilder(StubGenerator.javaMethodName(name)).append('(');
        for (String pp : params) {
            int s2 = pp.lastIndexOf(' ');
            sbk.append(looseType(s2 > 0 ? pp.substring(0, s2) : pp)).append(',');
        }
        return sbk.append(')').toString();
    }

    /** 手写签名的返回类型原文。 */
    static String sigRetOf(String sig) {
        int op = sig.indexOf('(');
        if (op < 0) {
            return "";
        }
        String head = sig.substring(0, op).trim();
        int sp = head.lastIndexOf(' ');
        return sp > 0 ? head.substring(0, sp) : head;
    }

    /**
     * T3-A 修复（跨包类型解析）：祖先类型解析映射 简单名 -> FQCN。
     * 手写抽象签名原文用简单名（在其源文件上下文可解析——同包类无需 import），
     * 但补齐发生在子类（不同包）——同包类收集（手写祖先包下的非 AUTO-GENERATED
     * 类型）+ 祖先 import 表。同名冲突：先到先得（BFS 顺序稳定）。
     */
    static java.util.Map<String, String> ancestorTypeMap(String internalName) {
        java.util.Map<String, String> out = new HashMap<>();
        java.util.Set<String> seen = new HashSet<>();
        java.util.Deque<String> q = new ArrayDeque<>();
        String p0 = parentOf.get(internalName);
        if (p0 != null && seen.add(p0)) {
            q.add(p0);
        }
        List<String> ifs0 = ifacesOf.get(internalName);
        if (ifs0 != null) {
            for (String i : ifs0) {
                if (seen.add(i)) {
                    q.add(i);
                }
            }
        }
        int steps = 0;
        while (!q.isEmpty() && steps++ < 256) {
            String a = q.poll();
            SrcDecl sd = srcDeclOf(a);
            if (sd != null) {
                for (String imp : sd.imports) {
                    String simple = imp.substring(imp.lastIndexOf('.') + 1);
                    if (!imp.contains(".Injector") && !imp.contains("*")) {
                        out.putIfAbsent(simple, imp);
                    }
                }
                // 手写祖先同包类型（src/<pkg>/ 下非生成态 .java）
                String pkgDir = a.contains("/") ? a.substring(0, a.lastIndexOf('/')) : "";
                if (!pkgDir.isEmpty()) {
                    java.io.File dir = new java.io.File(StubGenerator.SRC, pkgDir);
                    java.io.File[] fs = dir.listFiles();
                    if (fs != null) {
                        for (java.io.File f : fs) {
                            String n = f.getName();
                            if (n.endsWith(".java") && f.isFile()
                                    && !n.equals("module-info.java")) {
                                try {
                                    if (!StubGenerator.hasAutoGeneratedMarker(f.toPath())) {
                                        String simple = n.substring(0, n.length() - 5);
                                        String fq = pkgDir.replace('/', '.') + '.' + simple;
                                        out.putIfAbsent(simple, fq);
                                    }
                                } catch (Exception ignore) {
                                    // 读失败跳过该类型
                                }
                            }
                        }
                    }
                }
            }
            String ap = parentOf.get(a);
            if (ap != null && seen.add(ap)) {
                q.add(ap);
            }
            List<String> aifs = ifacesOf.get(a);
            if (aifs != null) {
                for (String i : aifs) {
                    if (seen.add(i)) {
                        q.add(i);
                    }
                }
            }
            // 手写节点的声明父链（同 needImpl BFS 的手写链上推修复）
            if (sd != null) {
                for (String s2 : sd.supers) {
                    if (seen.add(s2)) {
                        q.add(s2);
                    }
                }
                for (String s2 : sd.ifaces) {
                    if (seen.add(s2)) {
                        q.add(s2);
                    }
                }
            }
        }
        return out;
    }

    static String erasureKey(String name, String desc) {
        try {
            List<String> params = StubGenerator.paramsOf(desc);
            if (params == null) {
                return null;
            }
            StringBuilder sb = new StringBuilder(StubGenerator.javaMethodName(name)).append('(');
            for (String p : params) {
                int sp = p.lastIndexOf(' ');
                sb.append(sp > 0 ? p.substring(0, sp) : p).append(',');
            }
            return sb.append(')').toString();
        } catch (Exception e) {
            return null;
        }
    }

    static String retOf(String desc) {
        try {
            return StubGenerator.retOf(desc);
        } catch (Exception e) {
            return null;
        }
    }

    static long callCount(String owner, String key) {
        Map<String, int[]> m = StubGenerator.methodCallStats.get(owner);
        if (m == null) {
            return 0;
        }
        int[] st = m.get(key);
        return st == null ? 0 : st[0];
    }

    // ==================== 产物落盘 ====================

    static void writeArtifacts(Path buildDir) throws IOException {
        // T3-P：正式模式（无 EMIT_ROOT）双写 docs/inheritance/（沙箱对 build/ 有
        // 异步清理——生成后秒级消失实证；docs/ 入库持久 + 门禁 6 优先读 docs 副本）。
        // 冒烟（--emit-root）模式只写临时目录。
        if (StubGenerator.EMIT_ROOT == null) {
            Path docsDir = Paths.get("docs", "inheritance");
            try {
                Files.createDirectories(docsDir);
                writeArtifactsTo(docsDir);
            } catch (Exception e) {
                System.err.println("docs dual-write fail: " + e);
            }
        }
        writeArtifactsTo(buildDir);
    }

    static void writeArtifactsTo(Path buildDir) throws IOException {
        Files.createDirectories(buildDir);

        // ---- map.properties ----
        StringBuilder map = new StringBuilder();
        map.append("# v9.1 inheritance map —— 由 tools/StubGenerator（InheritanceInference + InheritanceSolver）生成\n");
        map.append("# 行格式：FQCN=kind extends X1 (evidence=N) implements I1 (evidence=M), I2 (evidence=K)\n");
        map.append("# kind 裸条目 = extends 目标的存在性锚点（inheritance_checker 的 in_map 解析契约）\n");
        for (Map.Entry<String, MapEntry> e : mapEntries.entrySet()) {
            MapEntry me = e.getValue();
            StringBuilder line = new StringBuilder(e.getKey()).append('=').append(me.shapeWord);
            if (!me.extendsFqcns.isEmpty()) {
                line.append(" extends ").append(String.join(", ", me.extendsFqcns));
            }
            if (!me.implementsFqcns.isEmpty()) {
                line.append(" implements ").append(String.join(", ", me.implementsFqcns));
            }
            if (!me.evidence.isEmpty()) {
                line.append(" (").append(String.join("; ", me.evidence)).append(')');
            }
            map.append(line).append('\n');
        }
        Files.writeString(buildDir.resolve("inheritance-map.properties"), map.toString(),
                StandardCharsets.UTF_8);

        // ---- gaps.txt ----
        StringBuilder gaps = new StringBuilder();
        gaps.append("# v9.1 inheritance gaps —— 未解继承清单（只统计不判失败；inheritance_checker 口径）\n");
        gaps.append("# 分类：ENUM_TARGET/FINAL_TARGET（X 形态不可为超类型）、ENUM_SUPER/FINAL_SUPER（D 不可 extends）、\n");
        gaps.append("# HANDWRITTEN_SUPER/HANDWRITTEN_IFACE（src 已存在未声明——重放后消除）、IFACE_FORM（接口形态证据不足）、\n");
        gaps.append("# SUPER_CONFLICT（多类超类链上不可达）、CYCLE（版本偏差环丢弃）、JDK_TARGET（JDK 域目标）\n");
        for (String g : gapLines) {
            gaps.append(g).append('\n');
        }
        Files.writeString(buildDir.resolve("inheritance-gaps.txt"), gaps.toString(),
                StandardCharsets.UTF_8);

        // ---- stats.txt（与 inheritance_checker --stats-out 同口径的 4 契约键 + 生成侧明细）----
        int nExtends = 0;
        int nImpl = 0;
        for (MapEntry me : mapEntries.values()) {
            nExtends += me.extendsFqcns.size();
            nImpl += me.implementsFqcns.size();
        }
        StringBuilder st = new StringBuilder();
        st.append("{\n");
        st.append(" \"generated_by\": \"tools/StubGenerator v9.1 inheritance face\"");
        if (StubGenerator.EMIT_ROOT != null) {
            st.append(",\n \"emit_root\": \"").append(StubGenerator.EMIT_ROOT.toString()
                    .replace("\\", "\\\\")).append("\"");
        }
        st.append(",\n \"classes\": ").append(mapEntries.size());
        st.append(",\n \"extends\": ").append(nExtends);
        st.append(",\n \"implements\": ").append(nImpl);
        st.append(",\n \"gaps\": ").append(gapLines.size());
        st.append(",\n \"gap_categories\": {");
        boolean first = true;
        for (Map.Entry<String, Long> c : gapCategoryCounts.entrySet()) {
            st.append(first ? "" : ",").append("\n  \"").append(c.getKey()).append("\": ")
                    .append(c.getValue());
            first = false;
        }
        st.append("\n }");
        st.append(",\n \"evidence\": {\n  \"class_need_pairs\": ").append(statClassNeeds);
        st.append(",\n  \"iface_need_pairs\": ").append(statIfaceNeeds);
        st.append(",\n  \"raw_records\": ").append(InheritanceInference.rawRecordTotal);
        st.append(",\n  \"raw_distinct_owners\": ").append(InheritanceInference.rawDistinctPairs);
        st.append(",\n  \"drop_no_stub_ancestor\": ").append(InheritanceInference.statDropNoStubAncestor);
        st.append(",\n  \"drop_trivial\": ").append(InheritanceInference.statDropTrivial);
        st.append(",\n  \"drop_enum_x\": ").append(InheritanceInference.statDropEnumX);
        st.append(",\n  \"valid_class\": ").append(InheritanceInference.statValidClass);
        st.append(",\n  \"valid_iface\": ").append(InheritanceInference.statValidIface);
        st.append(",\n  \"chain_merged\": ").append(statChainMerged);
        st.append(",\n  \"satisfied_declared\": ").append(statSatisfiedDeclared);
        st.append(",\n  \"cycle_dropped\": ").append(statDroppedEdges);
        st.append("\n }");
        st.append(",\n \"conflict_resolution\": {\n  \"drop_methods\": ").append(countSets(dropMethods));
        st.append(",\n  \"drop_fields\": ").append(countSets(dropFields));
        st.append(",\n  \"forced_overrides\": ").append(countMaps(forcedOverrides));
        st.append(",\n  \"ctor_super\": ").append(ctorSuperParams.size());
        st.append("\n }");
        st.append(",\n \"emitted\": {\n  \"extends_edges\": ").append(parentOf.size());
        st.append(",\n  \"classes_with_ifaces\": ").append(ifacesOf.size());
        st.append("\n }");
        st.append("\n}\n");
        Files.writeString(buildDir.resolve("inheritance-stats.txt"), st.toString(),
                StandardCharsets.UTF_8);
    }

    static int countSets(Map<String, Set<String>> m) {
        int n = 0;
        for (Set<String> s : m.values()) {
            n += s.size();
        }
        return n;
    }

    static int countMaps(Map<String, Map<String, String>> m) {
        int n = 0;
        for (Map<String, String> s : m.values()) {
            n += s.size();
        }
        return n;
    }
}
