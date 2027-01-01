package org.bukkit.persistence;

/**
 * org.bukkit.persistence.PersistentDataType（R2-7 行为化重写，原生成面 12 静态字段全 null 假值）。
 *
 * 真实 Bukkit 契约：泛型标签类型接口（T = NBT 原始层，Z = 插件友好层），
 * 12 个标准单例常量 + 4 个转换/自省方法。本实现：
 *   - 常量为真实单例（{@link DataType}），非 null——插件直接读 PersistentDataType.STRING 等不再 NPE；
 *   - toPrimitive/fromPrimitive 真实转换（布尔 ↔ 0/1 字节；装箱数组 ↔ 原始数组；其余恒等）；
 *   - 泛型签名与真实 API 一致（原始层/友好层经 getPrimitiveType/getComplexType 暴露）。
 */
public interface PersistentDataType<T, Z> {

    /** 原始（NBT 层）类型。 */
    Class<T> getPrimitiveType();

    /** 复杂（插件友好层）类型。 */
    Class<Z> getComplexType();

    /** Z → T（写入路径）。 */
    T toPrimitive(Z complex, PersistentDataAdapterContext context);

    /** T → Z（读取路径）。 */
    Z fromPrimitive(T primitive, PersistentDataAdapterContext context);

    // ================= 标准 12 单例（真实 Bukkit 常量面） =================

    PersistentDataType<Byte, Byte> BYTE = new DataType<>(Byte.class, Byte.class);
    PersistentDataType<Byte, Boolean> BOOLEAN = new DataType<>(Byte.class, Boolean.class) {
        @Override
        public Byte toPrimitive(Boolean complex, PersistentDataAdapterContext context) {
            return (byte) (complex ? 1 : 0);
        }

        @Override
        public Boolean fromPrimitive(Byte primitive, PersistentDataAdapterContext context) {
            return primitive != null && primitive != 0;
        }
    };
    PersistentDataType<Byte[], byte[]> BYTE_ARRAY =
            new DataType<>(Byte[].class, byte[].class) {
                @Override
                public Byte[] toPrimitive(byte[] complex, PersistentDataAdapterContext context) {
                    Byte[] out = new Byte[complex.length];
                    for (int i = 0; i < complex.length; i++) {
                        out[i] = complex[i];
                    }
                    return out;
                }

                @Override
                public byte[] fromPrimitive(Byte[] primitive, PersistentDataAdapterContext context) {
                    byte[] out = new byte[primitive.length];
                    for (int i = 0; i < primitive.length; i++) {
                        out[i] = primitive[i];
                    }
                    return out;
                }
            };
    PersistentDataType<Short, Short> SHORT = new DataType<>(Short.class, Short.class);
    PersistentDataType<Integer, Integer> INTEGER = new DataType<>(Integer.class, Integer.class);
    PersistentDataType<Integer[], int[]> INTEGER_ARRAY =
            new DataType<>(Integer[].class, int[].class) {
                @Override
                public Integer[] toPrimitive(int[] complex, PersistentDataAdapterContext context) {
                    Integer[] out = new Integer[complex.length];
                    for (int i = 0; i < complex.length; i++) {
                        out[i] = complex[i];
                    }
                    return out;
                }

                @Override
                public int[] fromPrimitive(Integer[] primitive, PersistentDataAdapterContext context) {
                    int[] out = new int[primitive.length];
                    for (int i = 0; i < primitive.length; i++) {
                        out[i] = primitive[i];
                    }
                    return out;
                }
            };
    PersistentDataType<Long, Long> LONG = new DataType<>(Long.class, Long.class);
    PersistentDataType<Long[], long[]> LONG_ARRAY =
            new DataType<>(Long[].class, long[].class) {
                @Override
                public Long[] toPrimitive(long[] complex, PersistentDataAdapterContext context) {
                    Long[] out = new Long[complex.length];
                    for (int i = 0; i < complex.length; i++) {
                        out[i] = complex[i];
                    }
                    return out;
                }

                @Override
                public long[] fromPrimitive(Long[] primitive, PersistentDataAdapterContext context) {
                    long[] out = new long[primitive.length];
                    for (int i = 0; i < primitive.length; i++) {
                        out[i] = primitive[i];
                    }
                    return out;
                }
            };
    PersistentDataType<Float, Float> FLOAT = new DataType<>(Float.class, Float.class);
    PersistentDataType<Double, Double> DOUBLE = new DataType<>(Double.class, Double.class);
    PersistentDataType<String, String> STRING = new DataType<>(String.class, String.class);
    PersistentDataType<PersistentDataContainer, PersistentDataContainer> TAG_CONTAINER =
            new DataType<>(PersistentDataContainer.class, PersistentDataContainer.class);

    /**
     * 标准标签类型实现（真实 Bukkit 同构：包内单例载体，恒等转换族）。
     * 装箱数组/布尔两条转换线由常量处匿名子类覆盖（故非 final）。
     */
    class DataType<T, Z> implements PersistentDataType<T, Z> {

        private final Class<T> primitiveType;
        private final Class<Z> complexType;

        DataType(Class<T> primitiveType, Class<Z> complexType) {
            this.primitiveType = primitiveType;
            this.complexType = complexType;
        }

        @Override
        public Class<T> getPrimitiveType() {
            return primitiveType;
        }

        @Override
        public Class<Z> getComplexType() {
            return complexType;
        }

        @Override
        @SuppressWarnings("unchecked")
        public T toPrimitive(Z complex, PersistentDataAdapterContext context) {
            return (T) complex; // 恒等转换族：T == Z（装箱数组/布尔由匿名子类覆盖）
        }

        @Override
        @SuppressWarnings("unchecked")
        public Z fromPrimitive(T primitive, PersistentDataAdapterContext context) {
            return (Z) primitive; // 同上
        }

        @Override
        public String toString() {
            return "PersistentDataType." + complexType.getSimpleName();
        }
    }
}
