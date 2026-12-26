package net.minecraft;

/**
 * class_5819（内核桥接面，最后手段兜底）：intermediary 名 RandomSource
 * （1.19+；c2me 在旧宿主上的跨版本缺类，v4 轮真实 NCDFE）。
 * Fabric 重映射链（TinyRemapper intermediary→host）优先；本桥兜底链接。
 */
public abstract class class_5819 {

    private static final class_5819 SHARED = new Impl();

    public static class_5819 method_32750() {
        return SHARED;
    }

    /** nextInt（真实语义：随机整数；兜底实现用 JDK 随机源）。 */
    public abstract int method_43047(int bound);

    public abstract double method_33190();

    static final class Impl extends class_5819 {

        private final java.util.Random random = new java.util.Random();

        @Override
        public int method_43047(int bound) {
            return random.nextInt(Math.max(1, bound));
        }

        @Override
        public double method_33190() {
            return random.nextDouble();
        }
    }
}
