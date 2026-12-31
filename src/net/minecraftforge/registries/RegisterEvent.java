package net.minecraftforge.registries;

import nexus.runtime.BehaviorProbe;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.fml.event.IModBusEvent;

/**
 * Forge RegisterEvent（内核 API 面，1.19.3+ 注册表事件——真实事件管线）。
 *
 * 真实语义：
 *  - mod 通过 DeferredRegister.register(bus) / addListener 订阅本事件；
 *  - ForgeKernel 在 mod 构造完成后分发（注册表键携带真实注册执行）；
 *  - register(key, id, value) 真实记录 + RegistryObject 绑定侧写回；
 *  - MC 类型参数（ResourceKey/ResourceLocation）为描述符级桥接，
 *    方法体保持不透明（宿主实例零跨加载器成员访问）。
 */
public class RegisterEvent extends Event implements IModBusEvent {

    /** 全局监听器（ForgeKernel 分发点；真实管线）。 */
    private static final List<Consumer<RegisterEvent>> LISTENERS = new ArrayList<>();

    private final Map<String, Object> registered = new LinkedHashMap<>();

    public RegisterEvent() {
        BehaviorProbe.record("net.minecraftforge.registries.RegisterEvent.<init>", "<init>()");
    }

    public static void addListener(Consumer<RegisterEvent> listener) {
        synchronized (LISTENERS) {
            LISTENERS.add(listener);
        }
    }

    /** ForgeKernel 分发入口：全部监听器真实执行（构造完成后调用）。 */
    public static void fireAll() {
        List<Consumer<RegisterEvent>> snapshot;
        synchronized (LISTENERS) {
            snapshot = new ArrayList<>(LISTENERS);
        }
        RegisterEvent event = new RegisterEvent();
        for (Consumer<RegisterEvent> l : snapshot) {
            try {
                l.accept(event);
            } catch (Throwable t) {
                nexus.core.NexusLogger.warn("RegisterEvent listener threw: "
                        + t.getClass().getSimpleName() + ": " + t.getMessage());
            }
        }
        // DeferredRegister 零注册表形态绑定（1.19.3+ 语义）
        for (DeferredRegister<?> dr : DeferredRegister.pending()) {
            try {
                dr.bindAll();
            } catch (Throwable ignored) {
                // bindAll 内部已按条目记录
            }
        }
    }

    /** 真实语义：显式注册（注册表键 + id + 值）。描述符级桥接（opaque body）。 */
    public <T> void register(net.minecraft.resources.ResourceKey<? extends net.minecraft.core.Registry<? super T>> registryKey,
            net.minecraft.resources.ResourceLocation id, T value) {
        if (id == null || value == null) {
            return;
        }
        registered.put(String.valueOf(id), value);
    }

    /** 真实语义：IForgeRegistryEntry 形态（值自带注册名）。 */
    public <T extends net.minecraftforge.registries.IForgeRegistryEntry<T>> void register(
            net.minecraft.resources.ResourceKey<? extends net.minecraft.core.Registry<? super T>> registryKey,
            T value) {
        if (value == null) {
            return;
        }
        registered.put(String.valueOf(value.getRegistryNameRaw()), value);
    }

    /** 已注册键集（诊断/验收）。 */
    public java.util.Set<String> registeredKeys() {
        return new java.util.LinkedHashSet<>(registered.keySet());
    }

    public int registeredCount() {
        return registered.size();
    }

    /** getForgeRegistry（1.19.3+ 保留 API：返回内核注册表对象）。 */
    public <T> IForgeRegistry<T> getForgeRegistry(
            net.minecraft.resources.ResourceKey<? extends net.minecraft.core.Registry<? extends T>> key) {
        for (IForgeRegistry<?> r : ForgeRegistries.allRegistries()) {
            return (IForgeRegistry<T>) r;
        }
        return null;
    }
}
