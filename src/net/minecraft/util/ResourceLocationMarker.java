package net.minecraft.util;

/**
 * 内核内部占位类型（ForgeRegistries.BLOCKS 的泛型形参，编译期用途；
 * mod 字节码对此类无引用——真实引用经 SRG 链重映射到宿主 obf 类）。
 */
public final class ResourceLocationMarker {

    private ResourceLocationMarker() {
    }
}
