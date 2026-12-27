package nexus.load;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;

/**
 * R-03 修复 + v6 字节级改造：加载器感知的 ClassWriter。
 *
 * v5 及之前：getCommonSuperClass 经目标加载器 Class.forName 解析层级 ——
 * COMPUTE_FRAMES 在 defineClass 进行中递归 loadClass（尚未定义的类）：
 *  - 递归 define 同名类 -> LinkageError duplicate definition（v6 冒烟真实案例：
 *    WorldEdit piston FailedConversion）；
 *  - ClassCircularityError（热修复 #28 案例）。
 *
 * v6：公共父类解析改为纯字节级（目标加载器资源流 + ClassReader 头部超类链），
 * 绝不触发类定义；任一类不可见 -> 保守 java/lang/Object（校验器合法）。
 */
public class LoaderAwareClassWriter extends ClassWriter {

    private static final Map<String, String> COMMON_SUPER_CACHE = new ConcurrentHashMap<>();

    private final ClassLoader targetLoader;

    public LoaderAwareClassWriter(ClassReader reader, ClassLoader targetLoader, int flags) {
        super(reader, flags);
        this.targetLoader = targetLoader;
    }

    public LoaderAwareClassWriter(int flags, ClassLoader targetLoader) {
        super(flags);
        this.targetLoader = targetLoader;
    }

    @Override
    protected String getCommonSuperClass(String type1, String type2) {
        String key = type1 + "|" + type2;
        String cached = COMMON_SUPER_CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        String resolved = computeCommonSuper(type1, type2);
        COMMON_SUPER_CACHE.put(key, resolved);
        return resolved;
    }

    /**
     * 纯字节级公共父类：两条超类链的最近公共祖先（类链）。
     * 接口参与或任一链不可见 -> java/lang/Object（保守合法）。
     */
    private String computeCommonSuper(String type1, String type2) {
        if (type1.equals(type2)) {
            return type1;
        }
        if ("java/lang/Object".equals(type1) || "java/lang/Object".equals(type2)) {
            return "java/lang/Object";
        }
        Set<String> chain2 = superChain(type2);
        if (chain2 == null) {
            return "java/lang/Object";
        }
        LinkedHashSet<String> chain1 = superChainLinked(type1);
        if (chain1 == null) {
            return "java/lang/Object";
        }
        for (String cur : chain1) {
            if (chain2.contains(cur)) {
                return cur;
            }
        }
        return "java/lang/Object";
    }

    /** 超类链（含自身，不含 Object；接口或字节不可见返回 null）。 */
    private Set<String> superChain(String internalName) {
        LinkedHashSet<String> out = superChainLinked(internalName);
        return out;
    }

    private LinkedHashSet<String> superChainLinked(String internalName) {
        LinkedHashSet<String> chain = new LinkedHashSet<>();
        String cur = internalName;
        for (int depth = 0; depth < 64 && cur != null; depth++) {
            if ("java/lang/Object".equals(cur)) {
                return chain;
            }
            if (!chain.add(cur)) {
                return null; // 环：防御（字节损坏）
            }
            ClassInfo info = readClassInfo(cur);
            if (info == null) {
                return null; // 字节不可见：无法精确推导
            }
            if (info.interfaceFlag) {
                return null; // 接口参与：保守 Object
            }
            cur = info.superName;
        }
        return null; // 过深：防御
    }

    /** 读取类头部（超类 + 接口标记），不定义、不链接。 */
    private ClassInfo readClassInfo(String internalName) {
        try {
            URL url = targetLoader != null
                    ? targetLoader.getResource(internalName + ".class")
                    : ClassLoader.getSystemResource(internalName + ".class");
            if (url == null) {
                return null;
            }
            byte[] bytes;
            try (InputStream in = url.openStream(); ByteArrayOutputStream out =
                    new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
                bytes = out.toByteArray();
            }
            ClassReader reader = new ClassReader(bytes);
            return new ClassInfo(reader.getSuperName(),
                    (reader.getAccess() & 0x0200 /* ACC_INTERFACE */) != 0);
        } catch (Throwable t) {
            return null;
        }
    }

    private static final class ClassInfo {
        final String superName;
        final boolean interfaceFlag;

        ClassInfo(String superName, boolean interfaceFlag) {
            this.superName = superName;
            this.interfaceFlag = interfaceFlag;
        }
    }
}
