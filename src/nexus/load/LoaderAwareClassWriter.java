package nexus.load;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;

/**
 * R-03 修复：加载器感知的 ClassWriter。
 *
 * ASM 默认 getCommonSuperClass 用「当前类（nexus-kernel 加载器）」的类路径
 * Class.forName 解析两个待合并类型的公共父类——mod 隔离类路径上的类型
 * （net.minecraft.* / org.bukkit.* / mod 自有类）不可见 -> ClassNotFoundException
 * -> ExitGuard 把完全合法的类误判为"unparsable"拒绝定义（Review 报告 R-03）。
 *
 * 修复：优先经目标类自己的加载器解析真实层级；不可见类型退回保守安全表
 * （Object —— 校验器可接受，仅影响帧合并点的声明类型）。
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
        String cached = COMMON_SUPER_CACHE.get(type1 + "|" + type2);
        if (cached != null) {
            return cached;
        }
        String resolved = computeCommonSuper(type1, type2);
        COMMON_SUPER_CACHE.put(type1 + "|" + type2, resolved);
        return resolved;
    }

    private String computeCommonSuper(String type1, String type2) {
        if (type1.equals(type2)) {
            return type1;
        }
        Class<?> c1 = load(type1);
        Class<?> c2 = load(type2);
        if (c1 == null || c2 == null) {
            // 任一类型在目标加载器不可见（尚未定义的 mod 类 / 引擎生成类）：
            // 无法精确推导 -> Object 是校验器合法的保守结果
            return "java/lang/Object";
        }
        if (c1.isAssignableFrom(c2)) {
            return type1;
        }
        if (c2.isAssignableFrom(c1)) {
            return type2;
        }
        // 沿 c1 超类链上溯找 c2 的祖先
        Class<?> sup = c1.getSuperclass();
        while (sup != null) {
            if (sup.isAssignableFrom(c2)) {
                return sup.getName().replace('.', '/');
            }
            sup = sup.getSuperclass();
        }
        // 接口族无公共类父类：Object
        return "java/lang/Object";
    }

    private Class<?> load(String internalName) {
        try {
            return Class.forName(internalName.replace('/', '.'), false,
                    targetLoader != null ? targetLoader : ClassLoader.getSystemClassLoader());
        } catch (Throwable t) {
            return null;
        }
    }
}
