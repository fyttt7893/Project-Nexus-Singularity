package net.minecraft.core;

/**
 * Registry（内核桥接面，最后手段兜底类；宿主优先解析）。
 * 不透明标记接口：真实注册行为由宿主（宿主加载器命中时）或
 * nexus.translate.ContentInjector（F1 注入）承担。
 */
public interface Registry<T> extends net.minecraft.core.RegistryLoaderMarker {
}
