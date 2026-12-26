package net.neoforged.neoforge.event;

import net.neoforged.bus.api.Event;

/**
 * NeoForge RegisterCommandsEvent（内核 API 面）。
 * getDispatcher() 返回宿主真实 Brigadier dispatcher（brigadier 类经
 * agent jar system classpath 单副本加载，内核/宿主/mod 三方同一 Class）。
 */
public final class RegisterCommandsEvent extends Event {

    private final Object dispatcher;

    public RegisterCommandsEvent(Object dispatcher) {
        this.dispatcher = dispatcher;
    }

    public com.mojang.brigadier.CommandDispatcher<?> getDispatcher() {
        return (com.mojang.brigadier.CommandDispatcher<?>) dispatcher;
    }
}
