package net.minecraftforge.fml.common;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Forge ObfuscationReflectionHelper（内核 API 面）：SRG 名反射。
 * SRG 名经 ForgeSrgRemapper 链可映射至宿主成员名——此处按名称链查询，
 * 未命中抛真实异常（不静默返回 null）。
 */
public final class ObfuscationReflectionHelper {

    private ObfuscationReflectionHelper() {
    }

    public static <T, E> T getPrivateValue(Class<? super E> classToAccess, E instance, String name) {
        try {
            Field f = findField(classToAccess, name);
            f.setAccessible(true);
            return (T) f.get(instance);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("ObfuscationReflectionHelper: field '" + name
                    + "' not found on " + classToAccess.getName(), e);
        }
    }

    public static <T, E> void setPrivateValue(Class<? super E> classToAccess, E instance,
            T value, String name) {
        try {
            Field f = findField(classToAccess, name);
            f.setAccessible(true);
            f.set(instance, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("ObfuscationReflectionHelper: field '" + name
                    + "' not found on " + classToAccess.getName(), e);
        }
    }

    private static Field findField(Class<?> clazz, String name) throws NoSuchFieldException {
        for (Class<?> c = clazz; c != null; c = c.getSuperclass()) {
            try {
                return c.getDeclaredField(name);
            } catch (NoSuchFieldException notHere) {
                // 沿父类链继续
            }
        }
        throw new NoSuchFieldException(name);
    }

    /** 方法名存在性检查（Clumps 网络注册路径使用）。 */
    public static boolean methodExists(Class<?> clazz, String name) {
        for (Class<?> c = clazz; c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(name)) {
                    return true;
                }
            }
        }
        return false;
    }
}
