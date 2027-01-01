package net.neoforged.fml.common;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import net.neoforged.api.distmarker.Dist;

/**
 * R3-8 SA-3.8：NCDFE 缺口 #4 补桩（component_pool 全量常量池扫描：6 mod jar、129 处 +
 * {@code $Bus} 3 mod jar、38 处引用）。
 *
 * <p>NeoForge 1.21 将 Forge 的 {@code @Mod.EventBusSubscriber} 提升为顶级注解
 * {@code net.neoforged.fml.common.EventBusSubscriber}（1.21.1 语料：FD/IE/Mekanism/
 * AE2/create/ironchest 已全部迁移到新 FQN）。本仓库 JarIntrospector 目前只识别
 * {@code Lnet/neoforged/fml/common/Mod$EventBusSubscriber;} 旧描述符——见 REQUESTS
 * （需要同步补内省与 ForgeKernel.readBusValue 分支）。</p>
 *
 * <p>Bus 枚举取跨代超集 {FORGE, GAME, MOD}：1.20.5+ 实际为 FORGE/GAME，
 * 旧版 Mod$EventBusSubscriber.Bus 为 FORGE/MOD——超集不破坏 mod 侧枚举常量解析。</p>
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface EventBusSubscriber {

    Dist[] value() default {};

    String modid() default "";

    Bus bus() default Bus.FORGE;

    enum Bus {
        FORGE, GAME, MOD
    }
}
