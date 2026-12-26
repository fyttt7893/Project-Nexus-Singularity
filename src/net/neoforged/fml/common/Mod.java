package net.neoforged.fml.common;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * NeoForge @Mod 注解（内核 API 面）。
 * NeoForge 1.20.2+ 生产 mod 均为 mojmap 命名空间，类/方法引用经引擎
 * NamespaceRemapper（mojmap -> 宿主 obf）重映射后真实执行。
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface Mod {

    String value();

    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE)
    @interface EventBusSubscriber {

        Bus[] value() default {Bus.GAME};

        String modid() default "";

        enum Bus {
            GAME, MOD
        }
    }
}
