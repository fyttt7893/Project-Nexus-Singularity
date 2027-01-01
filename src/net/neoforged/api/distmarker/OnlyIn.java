package net.neoforged.api.distmarker;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * R3-8 SA-3.8：NCDFE 缺口 #3 补桩（component_pool 全量常量池扫描：5 mod jar、300 处引用——
 * 全部为注解类型引用，1.21.1 NeoForge 语料：IE/AE2/create/ironchest/sophisticatedcore）。
 *
 * <p>NeoForge {@code @OnlyIn}（镜像 Forge 同名注解，{@code net/minecraftforge/api/distmarker/OnlyIn}
 * 桩已有）。加载期注解，CLASS 保留——SideDetector 按描述符字符串消费
 * （{@code net/neoforged/api/distmarker/OnlyIn} 目前未被内核识别，见 REQUESTS）。</p>
 */
@Retention(RetentionPolicy.CLASS)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface OnlyIn {

    Dist value();
}
