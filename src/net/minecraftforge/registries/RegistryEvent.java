package net.minecraftforge.registries;

import net.minecraftforge.eventbus.api.Event;

/**
 * Forge RegistryEvent（内核 API 面）：
 * Register 事件的注册表携带 + getRegistry() 真实返回。
 * ForgeKernel 在 mod 构造完成后于 MOD 总线真实分发——
 * mod 的 DeferredRegister 监听器真实执行其注册代码。
 */
public class RegistryEvent<T> extends Event {

    private final IForgeRegistry<T> registry;

    protected RegistryEvent(IForgeRegistry<T> registry) {
        this.registry = registry;
    }

    public IForgeRegistry<T> getRegistry() {
        return registry;
    }

    public static class Register<T> extends RegistryEvent<T> {

        public Register(IForgeRegistry<T> registry) {
            super(registry);
        }
    }
}
