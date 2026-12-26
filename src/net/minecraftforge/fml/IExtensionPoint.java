package net.minecraftforge.fml;

import java.util.function.Supplier;

/** Forge IExtensionPoint（内核 API 面，热修复 #20：spark 真实引用）。 */
public interface IExtensionPoint {

    /** 兼容性显示测试（spark 经 @Mod(... displayTest ...) 引用）。 */
    interface DisplayTest extends IExtensionPoint {

        String compatTest();

        Supplier<String> suppliedVersion();

        Status getStatus();
    }

    enum Status {
        OK,
        WARNING,
        ERROR
    }
}
