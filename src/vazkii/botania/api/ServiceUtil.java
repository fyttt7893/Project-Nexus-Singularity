// SA-4.4（Round 4）：形态照抄真实字节码 —— `public class vazkii.botania.api.ServiceUtil`
// 唯一公共成员：`public static <T> T findService(Class<T>, Supplier<T>)`。
// 真实语义：ServiceLoader.load(clazz, clazz.getClassLoader()) 首个 provider；无 provider 则 fallback.get()。
package vazkii.botania.api;

import java.util.ServiceLoader;
import java.util.function.Supplier;

public class ServiceUtil {

    private ServiceUtil() {
    }

    public static <T> T findService(Class<T> clazz, Supplier<T> fallback) {
        if (fallback == null) {
            throw new IllegalArgumentException("fallback must not be null");
        }
        try {
            for (T provider : ServiceLoader.load(clazz, clazz.getClassLoader())) {
                if (provider != null) {
                    return provider;
                }
            }
        } catch (Throwable ignored) {
            // 行为级：ServiceLoader 配置异常（Duplicate/SyntaxError）时退回 fallback，与真实语义一致
        }
        return fallback.get();
    }
}
