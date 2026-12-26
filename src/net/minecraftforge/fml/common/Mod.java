package net.minecraftforge.fml.common;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Forge @Mod 注解（内核 API 面）：标注 mod 主类，value = modId。
 * 真实 Forge 语义：FML 在加载期实例化被标注类（优先无参构造，
 * 其次 (FMLJavaModLoadingContext) 构造——ForgeKernel 照实实现）。
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface Mod {

    String value();

    /**
     * 类级静态订阅自动注册：Forge 在加载期把该类的静态 @SubscribeEvent
     * 方法注册到 value 指定的总线（MOD / FORGE）。ForgeKernel 照实实现。
     */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE)
    @interface EventBusSubscriber {

        Bus[] value() default {Bus.FORGE};

        String modid() default "";

        enum Bus {
            FORGE, MOD
        }
    }
}
