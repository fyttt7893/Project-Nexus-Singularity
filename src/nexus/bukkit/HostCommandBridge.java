package nexus.bukkit;

import nexus.runtime.BehaviorProbe;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.PluginCommand;

import nexus.core.NexusLogger;
import nexus.translate.HostBridge;
import nexus.translate.LegacyApiBridge;
import nexus.translate.TranslationEngine;

/**
 * 宿主命令桥：把 Bukkit 插件命令真实注册进宿主 vanilla Brigadier 分发器。
 *
 * 真实链路（无任何伪分发）：
 *   服务端控制台输入 -> DedicatedServer 控制台线程 -> Brigadier dispatcher
 *   -> 本桥注册的 literal 节点 -> SimplePluginManager.dispatch
 *   -> PluginCommand.execute -> 插件 onCommand（真实插件代码）
 *   -> ConsoleSender.sendMessage -> CommandSourceStack.sendSystemMessage
 *      (Component.literal) -> 宿主真实控制台输出 + latest.log
 *
 * 全部宿主类/方法经官方映射解析（Component.literal -> b、sendSystemMessage -> a、
 * createCommandSourceStack -> aF 等均逐条核实），无硬编码混淆名。
 */
public final class HostCommandBridge {

    private final BukkitKernel kernel;
    private final List<PluginCommand> pending = new CopyOnWriteArrayList<>();
    private int diag;
    private volatile boolean brigadierReady;
    private volatile ClassLoader hostLoader;
    private volatile Object dispatcher;
    private final Map<Object, ConsoleSenderImpl> senders = new ConcurrentHashMap<>();
    private final ConsoleSenderImpl fallbackConsole = new ConsoleSenderImpl(null);

    HostCommandBridge(BukkitKernel kernel) {
        this.kernel = kernel;
        Thread waiter = new Thread(this::awaitServer, "nexus-cmd-bridge");
        waiter.setDaemon(true);
        waiter.start();
    }

    /** 等待 DedicatedServer 捕获（版本化 server Mixin ctor 捕获链）+ Commands 就绪后真实注册。 */
    private void awaitServer() {
        for (int i = 0; i < 600 && !brigadierReady; i++) { // 最多 600s
            try {
                tryRegisterPending();
            } catch (Throwable t) {
                NexusLogger.warn("HostCommandBridge registration attempt failed: " + t);
            }
            if (!brigadierReady) {
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }
    }

    void register(PluginCommand cmd) {
        pending.add(cmd);
        tryRegisterPending();
    }

    private synchronized void tryRegisterPending() {
        if (brigadierReady && pending.isEmpty()) {
            return;
        }
        TranslationEngine engine = TranslationEngine.get();
        if (engine == null) {
            if (pending.isEmpty()) {
                return;
            }
            NexusLogger.warn("HostCommandBridge: engine unavailable, " + pending.size() + " commands pending");
            return;
        }
        HostBridge bridge = engine.bridge();
        Object server = bridge.dedicatedServer();
        if (server == null) {
            return; // 宿主 DedicatedServer 尚未构造
        }
        Object disp = bridge.dispatcher();
        if (disp == null) {
            if (diag++ % 15 == 0) {
                NexusLogger.warn("HostCommandBridge: dispatcher not ready yet (poll #" + diag + ")");
            }
            return; // Commands 尚未初始化
        }
        if (dispatcher == null) {
            dispatcher = disp;
            hostLoader = bridge.hostLoader();
            brigadierReady = true;
            NexusLogger.info("HostCommandBridge: host Brigadier dispatcher ONLINE ("
                    + disp.getClass().getName() + ")");
            registerNexusVerify();
            registerNexusMenu(); // v4 F3：/nexus 菜单命令面（mods/toggle/override/diag/mixin/channels/conflicts）
        }
        for (PluginCommand cmd : pending) {
            registerLiteral(cmd.getName(), true);
            pending.remove(cmd);
        }
    }

    /**
     * 在宿主 Brigadier dispatcher 注册 literal 节点。
     * 全部方法经运行时发现（方法名 + 参数数 + 运行时可赋值性），
     * 免疫跨类加载器类型身份问题（Round 1 真实案例：
     * NoSuchMethodException: register(CommandNode) —— forName 解析的 CommandNode
     * 与 dispatcher 声明参数的 CommandNode 来自不同加载器副本）。
     */
    private void registerLiteral(String label, boolean pluginCommand) {
        try {
            Class<?> labClass = Class.forName(
                    "com.mojang.brigadier.builder.LiteralArgumentBuilder", true, hostLoader);
            Object builder = labClass.getMethod("literal", String.class).invoke(null, label);
            // executes(Command)：运行时发现真实参数类型，代理以该类型自己的加载器创建
            Method executes = null;
            for (Method m : labClass.getMethods()) {
                if (m.getName().equals("executes") && m.getParameterCount() == 1) {
                    executes = m;
                    break;
                }
            }
            if (executes == null) {
                throw new IllegalStateException("LiteralArgumentBuilder.executes(Command) not found");
            }
            Class<?> commandClass = executes.getParameterTypes()[0];
            Object command = Proxy.newProxyInstance(commandClass.getClassLoader(),
                    new Class[] {commandClass}, new CommandHandler(label));
            executes.invoke(builder, command);
            // brigadier 真实 API：dispatcher.register(LiteralArgumentBuilder)（不是 node！）
            // 运行时发现参数可赋值的 register 重载
            Class<?> dispatcherClass = dispatcher.getClass();
            Method register = null;
            for (Method m : dispatcherClass.getMethods()) {
                if (m.getName().equals("register") && m.getParameterCount() == 1
                        && m.getParameterTypes()[0].isAssignableFrom(builder.getClass())) {
                    register = m;
                    break;
                }
            }
            if (register == null) {
                throw new IllegalStateException("CommandDispatcher.register(builder) not found for "
                        + builder.getClass());
            }
            register.invoke(dispatcher, builder);
            NexusLogger.info("HostCommandBridge: '/" + label + "' registered into host Brigadier dispatcher"
                    + (pluginCommand ? " (plugin command)" : ""));
        } catch (Throwable t) {
            NexusLogger.error("HostCommandBridge: failed to register '/" + label + "'", t);
        }
    }

    /** 命令回调：宿主真实分发链进入本桥 -> Bukkit 插件 onCommand。 */
    private final class CommandHandler implements InvocationHandler {
        private final String label;

        CommandHandler(String label) {
            this.label = label;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (method.getDeclaringClass() == Object.class) {
                return method.getName().equals("hashCode") ? System.identityHashCode(proxy) : null;
            }
            if (!"run".equals(method.getName()) || args == null || args.length != 1) {
                return null;
            }
            Object context = args[0];
            Object source = context.getClass().getMethod("getSource").invoke(context);
            String input = String.valueOf(context.getClass().getMethod("getInput").invoke(context));
            ConsoleSenderImpl sender = senderFor(source);
            String commandLine = input.startsWith("/") ? input.substring(1) : input;
            NexusLogger.info("HostCommandBridge: console dispatched '" + commandLine + "'");
            boolean ok;
            if (label.equals("nexus-verify")) {
                ok = runNexusVerify(sender);
            } else {
                ok = kernel.pluginManager().dispatch(sender, commandLine);
            }
            return ok ? 1 : 0;
        }
    }

    // ================= nexus-verify（跨版本翻译功能验收命令） =================

    private void registerNexusVerify() {
        registerLiteral("nexus-verify", false);
    }

    /** v4 F3：/nexus 命令面 -> NexusMenu.handleCommand（控制台/RCON 均可达）。 */
    private void registerNexusMenu() {
        try {
            Class<?> labClass = Class.forName(
                    "com.mojang.brigadier.builder.LiteralArgumentBuilder", true, hostLoader);
            Object builder = labClass.getMethod("literal", String.class).invoke(null, "nexus");
            Method executes = null;
            for (Method m : labClass.getMethods()) {
                if (m.getName().equals("executes") && m.getParameterCount() == 1) {
                    executes = m;
                    break;
                }
            }
            Class<?> commandClass = executes.getParameterTypes()[0];
            Object command = Proxy.newProxyInstance(commandClass.getClassLoader(),
                    new Class[] {commandClass}, new InvocationHandler() {
                        @Override
                        public Object invoke(Object proxy, Method method, Object[] args)
                                throws Throwable {
                            if ("run".equals(method.getName())
                                    || "execute".equals(method.getName())) {
                                Object ctx = args != null && args.length > 0 ? args[0] : null;
                                String sub = "mods";
                                try {
                                    // 尽力提取命令上下文输入（真实 Brigadier CommandContext.getInput）
                                    if (ctx != null) {
                                        Method getInput = null;
                                        for (Method m2 : ctx.getClass().getMethods()) {
                                            if (m2.getName().equals("getInput")
                                                    && m2.getParameterCount() == 0) {
                                                getInput = m2;
                                                break;
                                            }
                                        }
                                        if (getInput != null) {
                                            String input = String.valueOf(getInput.invoke(ctx));
                                            // R4-13：同时剥离 "/nexus" 与 RCON 无斜杠 "nexus" 前缀
                                            String body = input;
                                            if (input.startsWith("/nexus")
                                                    && (input.length() == 6
                                                            || input.charAt(6) == ' ')) {
                                                body = input.substring(6);
                                            } else if (input.startsWith("nexus")
                                                    && (input.length() == 5
                                                            || input.charAt(5) == ' ')) {
                                                body = input.substring(5);
                                            }
                                            sub = body.trim();
                                        }
                                    }
                                } catch (Throwable ignoredCtx) {
                                    // 无输入上下文：默认子命令
                                }
                                String result = nexus.ui.NexusMenu.handleCommand(sub);
                                // R4-13：与 /nexus-verify 一致——结果回送真实命令源
                                // （ConsoleSenderImpl -> CommandSourceStack.sendSystemMessage），
                                // RCON/控制台不再拿到空 response，仅 latest.log 可见。
                                Object menuSource = null;
                                try {
                                    if (ctx != null) {
                                        menuSource = ctx.getClass()
                                                .getMethod("getSource").invoke(ctx);
                                    }
                                } catch (Throwable ignoredSource) {
                                    // 无源上下文：退化为仅日志输出
                                }
                                ConsoleSenderImpl menuSender = senderFor(menuSource);
                                String menuResult = result == null ? "(no output)" : result;
                                for (String line : menuResult.split("\\n")) {
                                    menuSender.sendMessage(line);
                                }
                                NexusLogger.result("NEXUS-MENU-COMMAND '/nexus " + sub
                                        + "' ->\n" + menuResult);
                                return 1; // Command.SINGLE_SUCCESS = 1
                            }
                            if (method.getReturnType() == int.class) {
                                return 0;
                            }
                            return null;
                        }
                    });
            executes.invoke(builder, command);
            Method register = null;
            for (Method m : dispatcher.getClass().getMethods()) {
                if (m.getName().equals("register") && m.getParameterCount() == 1
                        && m.getParameterTypes()[0].isInstance(builder)) {
                    register = m;
                    break;
                }
            }
            register.invoke(dispatcher, builder);
            NexusLogger.info("HostCommandBridge: '/nexus' menu command registered into host "
                    + "Brigadier dispatcher (subcommands: mods toggle override diag gui "
                    + "mixin channels conflicts help)");
        } catch (Throwable t) {
            NexusLogger.error("HostCommandBridge: failed to register '/nexus'", t);
        }
    }

    private volatile ClassLoader verifierLoader;

    public void setVerifierLoader(ClassLoader loader) {
        this.verifierLoader = loader;
    }

    private boolean runNexusVerify(ConsoleSenderImpl sender) {
        ClassLoader loader = verifierLoader;
        if (loader == null) {
            sender.sendMessage("[NexusLoader] nexus-verifier mod not loaded: translation check unavailable");
            return false;
        }
        List<String> lines = LegacyApiBridge.runVerification(loader);
        int pass = 0;
        int fail = 0;
        for (String line : lines) {
            sender.sendMessage("[NexusVerify] " + line);
            if (line.contains(" OK")) {
                pass++;
            } else if (line.contains(" MISMATCH") || line.contains("failed")) {
                fail++;
            }
        }
        sender.sendMessage("[NexusVerify] RESULT: " + pass + " pass / " + fail + " fail");
        return fail == 0 && pass > 0;
    }

    // ================= 控制台发送者（真实宿主输出链） =================

    ConsoleSenderImpl senderFor(Object commandSourceStack) {
        if (commandSourceStack == null) {
            return fallbackConsole;
        }
        return senders.computeIfAbsent(commandSourceStack, ConsoleSenderImpl::new);
    }

    ConsoleSenderImpl consoleSender() {
        TranslationEngine engine = TranslationEngine.get();
        if (engine != null) {
            Object server = engine.bridge().dedicatedServer();
            if (server != null) {
                try {
                    Object source = engine.bridge().mcMethod(
                            "net.minecraft.server.MinecraftServer", "createCommandSourceStack", "")
                            .invoke(server);
                    if (source != null) {
                        return senderFor(source);
                    }
                } catch (Throwable t) {
                    // 退化：fallback 控制台
                }
            }
        }
        return fallbackConsole;
    }

    int broadcast(String message) {
        ConsoleSenderImpl console = consoleSender();
        console.sendMessage(message);
        return 1;
    }

    final class ConsoleSenderImpl implements ConsoleCommandSender {
        private final Object source; // 宿主 CommandSourceStack（null = fallback System.out）

        ConsoleSenderImpl(Object source) {
            this.source = source;
        }

        @Override
        public void sendMessage(String message) {
            if (source != null) {
                TranslationEngine engine = TranslationEngine.get();
                if (engine != null) {
                    try {
                        HostBridge bridge = engine.bridge();
                        // 现代面（1.19+）：Component.literal(String) + sendSystemMessage(Component)
                        Method literal = bridge.mcMethod(
                                "net.minecraft.network.chat.Component", "literal", "java.lang.String");
                        Method send = bridge.mcMethod(
                                "net.minecraft.commands.CommandSourceStack", "sendSystemMessage",
                                "net.minecraft.network.chat.Component");
                        if (literal != null && send != null) {
                            Object component = literal.invoke(null, message);
                            send.invoke(source, component);
                            return;
                        }
                        // R8-14 legacy 分支（1.16.5/1.18.2）：Component.literal /
                        // sendSystemMessage 均为 1.19+ API，在 1.16.5 映射面不存在 →
                        // 原实现直接落 System.out.println，宿主 RCON 响应面拿不到任何
                        // 输出（R03 nexus-verify/chunky/serverredirect 全空响应根因）。
                        // 1.16.5/1.18.2 等价面（官方映射 + obf jar 实证）：
                        //   字面量组件 = new TextComponent(String)（1.16.5 obf oe 类
                        //   有 public oe(String) 构造器；Component.nullToEmpty 在
                        //   obf nr 接口上无真实方法面，不可用）
                        //   发送 = CommandSource.sendMessage(Component, UUID)
                        //   （接口 da.a(nr, UUID)，CommandSourceStack 经 db->dd->da
                        //   层级真实实现；RCON CommandSource 回收到响应缓冲）
                        Class<?> textComponent = bridge.mcClass(
                                "net.minecraft.network.chat.TextComponent");
                        Method legacySend = bridge.mcMethod(
                                "net.minecraft.commands.CommandSource", "sendMessage",
                                "net.minecraft.network.chat.Component,java.util.UUID");
                        if (textComponent != null && legacySend != null) {
                            Object component = textComponent
                                    .getConstructor(String.class).newInstance(message);
                            legacySend.invoke(source, component, (Object) null);
                            return;
                        }
                    } catch (Throwable t) {
                        NexusLogger.warn("ConsoleSender host pipeline failed, fallback stdout: " + t);
                    }
                }
            }
            System.out.println(message);
        }

        @Override
        public void sendMessage(String[] messages) {
            for (String m : messages) {
                sendMessage(m);
            }
        }

        @Override
        public boolean hasPermission(String permission) {
            BehaviorProbe.record("nexus.bukkit.HostCommandBridge.ConsoleSenderImpl.hasPermission", "hasPermission(String)");
            return false;
        }

        @Override
        public boolean isOp() {
            BehaviorProbe.record("nexus.bukkit.HostCommandBridge.ConsoleSenderImpl.isOp", "isOp()");
            return true;
        }

        @Override
        public String getName() {
            return "Console";
        }
    }

    // ================= 工具：按 mojmap 类型找宿主实例字段 =================

    static Object fieldByType(Object serverObj, String mojmapType) {
        TranslationEngine engine = TranslationEngine.get();
        if (engine == null) {
            return null;
        }
        Class<?> typeClass = engine.bridge().mcClass(mojmapType);
        if (typeClass == null) {
            return null;
        }
        Class<?> c = serverObj.getClass();
        while (c != null) {
            for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                if (typeClass.isAssignableFrom(f.getType())) {
                    try {
                        f.setAccessible(true);
                        return f.get(serverObj);
                    } catch (Exception ignored) {
                        return null;
                    }
                }
            }
            c = c.getSuperclass();
        }
        return null;
    }
}
