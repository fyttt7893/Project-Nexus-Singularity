// T3-Q 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
// 根因实证（jei 1.20.1 双端槽）：Configs.forMod 桩返回 null → ServerConfig.register
// 链式调用 createServerSchemaBuilder 触发 NPE → ITE 装载失败。静态工厂必须返回
// 行为单例（真实 JEI 语义：forMod 返回该 mod 的注册器实例）。
package net.mezzdev.config.api;

import nexus.runtime.BehaviorProbe;

public class Configs {

    /** forMod 共享单例（真实语义：每 mod 的 IConfigRegistration；桩宇宙取共享实例）。 */
    private static volatile IConfigRegistration shared;

    public static net.mezzdev.config.api.IConfigRegistration forMod(java.lang.String modId) {
        BehaviorProbe.record("net.mezzdev.config.api.Configs.forMod", "forMod(java.lang.String)");
        BehaviorProbe.granted("net.mezzdev.config.api.Configs.forMod");
        IConfigRegistration r = shared;
        if (r == null) {
            synchronized (Configs.class) {
                r = shared;
                if (r == null) {
                    r = new RegistrationImpl();
                    shared = r;
                }
            }
        }
        return r;
    }

    /** 行为级 IConfigRegistration 实现（无空壳：全方法真实返回值——builder 链非 null）。 */
    static final class RegistrationImpl implements IConfigRegistration {
        @Override
        public net.mezzdev.config.api.schema.builder.IConfigSchemaBuilder createServerSchemaBuilder(
                java.lang.String a, java.lang.String b) {
            BehaviorProbe.record("net.mezzdev.config.api.IConfigRegistration.createServerSchemaBuilder",
                    "createServerSchemaBuilder(java.lang.String,java.lang.String)");
            return new SchemaBuilderImpl();
        }

        @Override
        public net.mezzdev.config.api.schema.builder.IConfigSchemaBuilder createClientSchemaBuilder(
                java.lang.String a, java.lang.String b) {
            BehaviorProbe.record("net.mezzdev.config.api.IConfigRegistration.createClientSchemaBuilder",
                    "createClientSchemaBuilder(java.lang.String,java.lang.String)");
            return new SchemaBuilderImpl();
        }

        @Override
        public net.mezzdev.config.api.sorting.ISortingConfig createSortingConfig(
                java.lang.String a, java.util.Comparator b, boolean c) {
            BehaviorProbe.record("net.mezzdev.config.api.IConfigRegistration.createSortingConfig",
                    "createSortingConfig(java.lang.String,java.util.Comparator,boolean)");
            return new net.mezzdev.config.api.sorting.ISortingConfig();
        }
    }

    /**
     * builder 链行为实现（NPE 预防：jei 的 builder.addCategory(...)...build() 链每步
     * 返回可用对象）。接口形态的目标（IConfigCategoryBuilder/IConfigSchema 等）
     * 用动态代理兜底（方法调用记录 + 语义默认值返回）。
     */
    static final class SchemaBuilderImpl
            implements net.mezzdev.config.api.schema.builder.IConfigSchemaBuilder {
        @Override
        public net.mezzdev.config.api.schema.builder.IConfigCategoryBuilder addCategory(java.lang.String id) {
            BehaviorProbe.record("mezzdev.SchemaBuilderImpl.addCategory", "addCategory(java.lang.String)");
            return proxy(net.mezzdev.config.api.schema.builder.IConfigCategoryBuilder.class);
        }

        @Override
        public net.mezzdev.config.api.schema.builder.IConfigEditorCategoryBuilder addEditorCategory(java.lang.String id) {
            BehaviorProbe.record("mezzdev.SchemaBuilderImpl.addEditorCategory",
                    "addEditorCategory(java.lang.String)");
            return new net.mezzdev.config.api.schema.builder.IConfigEditorCategoryBuilder();
        }

        @Override
        public net.mezzdev.config.api.schema.IConfigSchema build() {
            BehaviorProbe.record("mezzdev.SchemaBuilderImpl.build", "build()");
            return proxy(net.mezzdev.config.api.schema.IConfigSchema.class);
        }
    }

    /** 行为级动态代理：接口方法的每次调用留痕并返回语义默认值（null/0/false/自身链）。 */
    @SuppressWarnings("unchecked")
    static <T> T proxy(Class<T> iface) {
        return (T) java.lang.reflect.Proxy.newProxyInstance(
                Configs.class.getClassLoader(), new Class<?>[]{iface},
                (p, m, args) -> {
                    BehaviorProbe.record("mezzdev.proxy." + iface.getSimpleName() + "." + m.getName(),
                            m.getName() + "(" + (args == null ? 0 : args.length) + " args)");
                    Class<?> rt = m.getReturnType();
                    if (rt == boolean.class) return false;
                    if (rt == int.class) return 0;
                    if (rt == long.class) return 0L;
                    if (rt == double.class) return 0.0d;
                    if (rt == float.class) return 0.0f;
                    if (rt == short.class) return (short) 0;
                    if (rt == byte.class) return (byte) 0;
                    if (rt == char.class) return (char) 0;
                    if (rt == void.class) return null;
                    if (rt.isInterface()) return proxy((Class<?>) rt);
                    return null;
                });
    }
}
