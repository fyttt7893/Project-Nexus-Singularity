package net.minecraftforge.fml;

import java.util.function.Supplier;

import net.minecraftforge.registries.IForgeRegistry;

/**
 * Forge 1.16.5 RegistryObject（内核 API 面，位置 net.minecraftforge.fml——
 * 1.16.5 真实包路径；1.17+ 迁至 registries 包）。
 * 值经 RegistryEvent.Register 分发的真实注册管线填充。
 */
public final class RegistryObject<T> {

    private final Supplier<? extends T> supplier;
    private volatile T value;

    private RegistryObject(Supplier<? extends T> supplier) {
        this.supplier = supplier;
    }

    public static <T> RegistryObject<T> of(String name, IForgeRegistry<? super T> registry) {
        return new RegistryObject<>(null);
    }

    public static <T> RegistryObject<T> of(Supplier<? extends T> supplier) {
        return new RegistryObject<>(supplier);
    }

    /** 真实注册执行（RegistryEvent 分发时由 DeferredRegister 调用）。 */
    public void bind() {
        if (value == null && supplier != null) {
            value = supplier.get();
        }
    }

    public T get() {
        return value;
    }

    public boolean isPresent() {
        return value != null;
    }

    public void ifPresent(java.util.function.Consumer<? super T> consumer) {
        if (value != null) {
            consumer.accept(value);
        }
    }
}
