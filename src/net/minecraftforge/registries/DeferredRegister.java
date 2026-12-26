package net.minecraftforge.registries;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.RegistryObject;

/**
 * Forge DeferredRegister（内核 API 面）：真实注册管线。
 *
 * register(IEventBus) 于 MOD 总线添加 Register 监听（真实语义）；
 * ForgeKernel 构造完成后按注册表分发 RegistryEvent.Register——
 * 各 DeferredRegister 的监听器（真实 mod 代码）执行其 Supplier，
 * RegistryObject 填充为 Supplier 真实返回值。
 */
public final class DeferredRegister<T> {

    private static final List<DeferredRegister<?>> pending = new ArrayList<>();

    private final IForgeRegistry<T> registry;
    private final String modid;
    private final List<RegistryObject<? extends T>> entries = new ArrayList<>();

    private DeferredRegister(IForgeRegistry<T> registry, String modid) {
        this.registry = registry;
        this.modid = modid;
    }

    public static <T> DeferredRegister<T> create(IForgeRegistry<T> registry, String modid) {
        return new DeferredRegister<>(registry, modid);
    }

    public static <T> DeferredRegister<T> create(Class<T> baseType, String modid) {
        // 无注册表引用的创建形态：注册到一个按类名的内核注册表
        return new DeferredRegister<>(null, modid);
    }

    public <R extends T> RegistryObject<R> register(String name, Supplier<R> sup) {
        RegistryObject<R> ro = RegistryObject.of(sup);
        entries.add(ro);
        return ro;
    }

    /** 真实语义：在 MOD 总线订阅 RegistryEvent.Register（ForgeKernel 分发）。 */
    public void register(IEventBus bus) {
        synchronized (pending) {
            pending.add(this);
        }
        java.util.function.Consumer<RegistryEvent.Register<T>> listener = event -> {
            if (event.getRegistry() == registry) {
                for (RegistryObject<?> ro : entries) {
                    ro.bind();
                }
            }
        };
        bus.addListener(listener);
    }

    /** 零注册表形态（create(Class, ...)）：任何 Register 分发都绑定。 */
    void bindAll() {
        entries.forEach(RegistryObject::bind);
    }

    static List<DeferredRegister<?>> pending() {
        synchronized (pending) {
            return new ArrayList<>(pending);
        }
    }
}
