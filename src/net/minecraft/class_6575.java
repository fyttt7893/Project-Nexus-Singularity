package net.minecraft;

import nexus.runtime.BehaviorProbe;

/** class_6575 = LegacyRandom（1.18.2+ 随机抽象家族）。V9.5：保持目标版本真实
 *  层次 class_6575 &lt;: class_5819——宿主 &lt;1.18.2 缺整个家族时由桩域兜底，
 *  缺边即 c2me lambda$consistencyTest$0 VerifyError（R2-6 根因）。 */
public class class_6575 extends net.minecraft.class_5819 {

    public class_6575(long p0) {
        BehaviorProbe.record("net.minecraft.class_6575.<init>", "<init>(long)");
    }

    public class_6575() {
        BehaviorProbe.record("net.minecraft.class_6575.<init>", "<init>()");
    }

    @Override
    public int method_43047(int bound) {
        BehaviorProbe.record("net.minecraft.class_6575.method_43047", "method_43047(int)");
        return 0;
    }

    @Override
    public double method_33190() {
        BehaviorProbe.record("net.minecraft.class_6575.method_33190", "method_33190()");
        return 0.0d;
    }
}
