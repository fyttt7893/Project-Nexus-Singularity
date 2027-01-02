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
 *
 * <h2>SA-6.8（Round 6）：adventure Component 输出桥 + RCON 迟到输出收集</h2>
 * 真实 Paper 的 {@code ConsoleCommandSender} 实现 {@code Audience}：
 * {@code sendMessage(Component)} 经 LegacyComponentSerializer 降级为 legacy 文本后
 * 送控制台，RCON 会话可见。本桥此前只实现 {@code sendMessage(String)}，
 * Component 面落到 {@code org.bukkit.command.CommandSender} 的 API 桩默认实现
 * （仅记 BehaviorProbe，不写任何输出通道）→ adventure 插件（LuckPerms 等）
 * RCON 响应恒空。现补：
 * <ol>
 *   <li>{@link ConsoleSenderImpl#sendMessage(net.kyori.adventure.text.Component)} /
 *       {@link ConsoleSenderImpl#sendMessage(net.kyori.adventure.text.ComponentLike)}：
 *       legacy（§）序列化 → 复用 String 面 → 宿主 CommandSourceStack.sendSystemMessage
 *       （RCON source 的响应缓冲与 latest.log 同源）；</li>
 *   <li>{@link #awaitLateOutput(Object)}：LuckPerms 的 onCommand 只提交 CompletableFuture
 *       就返回 true（真实字节码：pop 后 iconst_1），输出落在 luckperms-command-executor
 *       线程——宿主在 Brigadier 回调返回后立即组装 RCON 响应，异步行永远赶不上。
 *       故对带 getBuffer() 的 RCON 源在回调返回前做有界轮询收集，确保响应非空。</li>
 * </ol>
 *
 * <h2>SA-8.7（Round 8）：插件命令子命令参数注册（SA-7.8 REQUEST #1）</h2>
 * 旧桥只注册 bare literal：{@code <cmd> <args>} 在 Brigadier 下抛
 * {@code Incorrect argument for command}，executor 不被调用（{@code chunky version} /
 * {@code lp info} 等子命令形态必 SYNTAX）。现 {@link #registerLiteral} 在 bare executes 之外
 * 再挂 {@code then(argument("args", greedyString()).executes(同一代理))}：参数不解析、整行经
 * {@code CommandContext.getInput()} 交 Bukkit dispatch 按空格拆分（真实 Bukkit PluginCommand
 * 的 Brigadier 面同构）。bare 形态行为不变；日志以 {@code args-node=greedyString|ABSENT} 标记。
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
            // SA-8.7（SA-7.8 REQUEST #1）：bare literal 只覆盖 `<label>` 空参形态——Brigadier
            // 对带尾随输入的 bare 节点抛 Incorrect argument for command，executor 根本不被调用
            // （`chunky version` / `lp info` 等子命令形态在旧桥下必 SYNTAX）。真实 Bukkit 的
            // PluginCommand Brigadier 面同样挂 greedy string 参数节点透传尾随输入。现补
            // `args` = StringArgumentType.greedyString() 子节点 + 同一 CommandHandler 代理
            // （空执行器：不解析参数，只让 `<label> <任意尾随输入>` 可达 executor；参数由
            // CommandHandler 取 CommandContext.getInput() 整行后交 BukkitKernel.dispatch
            // 按空格拆分 -> PluginCommand.execute(sender, label, String[] args)）。
            // 挂接失败只降级为 bare（不阻断 bare 注册），日志以 args-node=ABSENT 标记。
            boolean argsAttached = false;
            try {
                attachGreedyArgs(builder, command);
                argsAttached = true;
            } catch (Throwable attachFailed) {
                NexusLogger.error("HostCommandBridge: greedy args node attach failed for '/" + label
                        + "' (subcommand forms will SYNTAX; bare form unaffected)", attachFailed);
            }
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
                    + (pluginCommand ? " (plugin command)" : "")
                    + " args-node=" + (argsAttached ? "greedyString" : "ABSENT"));
        } catch (Throwable t) {
            NexusLogger.error("HostCommandBridge: failed to register '/" + label + "'", t);
        }
    }

    /**
     * SA-8.7：给 literal builder 挂 {@code then(argument("args", greedyString()).executes(command))}。
     *
     * <p>全部经 hostLoader 运行时发现（与 {@link #registerLiteral} 同一原则：按方法名 + 参数数 +
     * 可赋值性匹配，免疫跨类加载器 brigadier 类型身份分裂）。{@code then} 有
     * {@code then(ArgumentBuilder)} / {@code then(CommandNode)} 两个单参重载，用参数类型
     * {@code isInstance(argsBuilder)} 选前者；{@code executes(Command)} 直接复用 literal 节点的
     * 同一代理，bare 与带参形态走同一条 CommandHandler -> Bukkit dispatch 链。</p>
     *
     * @param literalBuilder 已挂 bare executes 的 LiteralArgumentBuilder（hostLoader 副本）
     * @param command        与 bare 节点相同的 Command 代理（透传整行）
     * @throws Exception 任一反射步骤失败（调用方降级为 bare）
     */
    private void attachGreedyArgs(Object literalBuilder, Object command) throws Exception {
        Class<?> argBuilderClass = Class.forName(
                "com.mojang.brigadier.builder.RequiredArgumentBuilder", true, hostLoader);
        Object greedyString = Class.forName("com.mojang.brigadier.arguments.StringArgumentType",
                true, hostLoader).getMethod("greedyString").invoke(null);
        Method argument = null;
        for (Method m : argBuilderClass.getMethods()) {
            if (m.getName().equals("argument") && m.getParameterCount() == 2
                    && m.getParameterTypes()[0] == String.class) {
                argument = m;
                break;
            }
        }
        if (argument == null) {
            throw new IllegalStateException(
                    "RequiredArgumentBuilder.argument(String, ArgumentType) not found");
        }
        Object argsBuilder = argument.invoke(null, "args", greedyString);
        boolean executed = false;
        for (Method m : argsBuilder.getClass().getMethods()) {
            if (m.getName().equals("executes") && m.getParameterCount() == 1) {
                m.invoke(argsBuilder, command);
                executed = true;
                break;
            }
        }
        boolean attached = false;
        for (Method m : literalBuilder.getClass().getMethods()) {
            if (m.getName().equals("then") && m.getParameterCount() == 1
                    && m.getParameterTypes()[0].isInstance(argsBuilder)) {
                m.invoke(literalBuilder, argsBuilder);
                attached = true;
                break;
            }
        }
        if (!executed || !attached) {
            throw new IllegalStateException("greedy args node attach failed (executes=" + executed
                    + ", then=" + attached + ")");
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
            // SA-6.8：插件把输出交给异步线程时（LuckPerms onCommand 真实行为：提交
            // CompletableFuture 后立即 return true），宿主在本回调返回后立刻组装
            // RCON 响应 → 异步行丢失、响应恒空。返回前对 RCON 源做有界迟到输出收集
            //（非 RCON 源 / 已有同步输出：零等待）。
            awaitLateOutput(source);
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

        // ================= SA-6.8：adventure Component 输出面 =================

        /**
         * adventure 组件输出桥（SA-6.8）：真实 Paper 语义——ConsoleCommandSender 实现
         * Audience，Component 消息经 legacy 序列化后与 String 面同通道下发
         * （RCON source 响应缓冲 / 宿主控制台 / latest.log 三者同源）。
         * 此前落到 {@code CommandSender.sendMessage(Component)} 的 API 桩默认实现，
         * 只记 BehaviorProbe、不产生任何输出 → adventure 插件 RCON 响应恒空。
         */
        @Override
        public void sendMessage(net.kyori.adventure.text.Component message) {
            BehaviorProbe.record("nexus.bukkit.HostCommandBridge.ConsoleSenderImpl.sendMessage",
                    "sendMessage(Component)");
            String text = componentToLegacy(message);
            if (text != null) {
                sendMessage(text);
            }
        }

        /**
         * 同 {@link #sendMessage(net.kyori.adventure.text.Component)}，ComponentLike 门面。
         * 注：{@code org.bukkit.command.CommandSender} 桩面尚未声明该重载（REQUESTS #2），
         * 此处按 ConsoleSenderImpl 具体类型补全；接口面补齐后即自动成为覆写。
         */
        public void sendMessage(net.kyori.adventure.text.ComponentLike message) {
            BehaviorProbe.record("nexus.bukkit.HostCommandBridge.ConsoleSenderImpl.sendMessage",
                    "sendMessage(ComponentLike)");
            sendMessage(message == null ? null : message.asComponent());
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

    // ================= SA-6.8：组件序列化 + RCON 迟到输出收集 =================

    /** RCON 迟到输出收集窗口上限（毫秒）：覆盖 LuckPerms 异步 executor 的首个输出行。 */
    private static final long LATE_OUTPUT_WINDOW_MS = 1200L;
    /** 轮询间隔（毫秒）。 */
    private static final long LATE_OUTPUT_POLL_MS = 20L;
    /** 捕获到首行后的宽限窗口（毫秒）：收齐同批次后续行。 */
    private static final long LATE_OUTPUT_GRACE_MS = 60L;
    /** duck-typing 文本抽取的递归深度上限（防病态组件环）。 */
    private static final int RAW_TEXT_MAX_DEPTH = 16;

    /**
     * adventure Component → legacy（§）文本。真实 Paper 控制台路径等价：
     * {@code LegacyComponentSerializer.legacySection()}；序列化不可用则降级 plain，
     * 再降级 null（调用方跳过，不写空行）。
     *
     * <p>接受任意对象：插件 shade/relocate 过的组件（如
     * {@code me.lucko.luckperms.lib.adventure.text.Component}）走 duck-typing 反射序列化，
     * 避免跨舱 Class 身份分裂导致的 NoSuchMethodError。供 Bukkit 侧其它 console 包装
     * （如 BukkitKernel 的 OpConsoleSender）直接复用。</p>
     *
     * @param component adventure 组件（或任意 duck-typed 组件对象）
     * @return legacy 文本；无法序列化时 null
     */
    public static String componentToLegacy(Object component) {
        if (component == null) {
            return null;
        }
        if (component instanceof net.kyori.adventure.text.Component) {
            net.kyori.adventure.text.Component c = (net.kyori.adventure.text.Component) component;
            try {
                return net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
                        .legacySection().serialize(c);
            } catch (Throwable legacyUnavailable) {
                try {
                    return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
                            .plainText().serialize(c);
                } catch (Throwable plainUnavailable) {
                    NexusLogger.warn("ConsoleSender adventure serialize failed: "
                            + legacyUnavailable + " / " + plainUnavailable);
                    return null;
                }
            }
        }
        return reflectiveComponentText(component);
    }

    /**
     * 把 adventure 组件经任意 Bukkit 发送者下发（供其它 console 包装一次调用完成桥接）。
     * 等价 {@code sender.sendMessage(HostCommandBridge.componentToLegacy(component))}。
     */
    public static void sendComponent(org.bukkit.command.CommandSender sender, Object component) {
        if (sender == null) {
            return;
        }
        String text = componentToLegacy(component);
        if (text != null) {
            sender.sendMessage(text);
        }
    }

    /**
     * 异构（shade/relocate）组件的 duck-typing 序列化：按组件自身接口名推导 relocate 前缀，
     * 在同一 ClassLoader 内找 legacy / plain 序列化器；都缺则按 content()/children()
     * 递归抽取纯文本（丢格式、不丢消息）。
     */
    private static String reflectiveComponentText(Object component) {
        Class<?> c = component.getClass();
        String componentSuffix = ".text.Component";
        String prefix = null;
        for (Class<?> k = c; k != null && prefix == null; k = k.getSuperclass()) {
            for (Class<?> i : k.getInterfaces()) {
                String n = i.getName();
                if (n.endsWith(componentSuffix) && n.length() > componentSuffix.length()) {
                    prefix = n.substring(0, n.length() - componentSuffix.length());
                    break;
                }
            }
        }
        if (prefix != null) {
            String[][] candidates = {
                {".text.serializer.legacy.LegacyComponentSerializer", "legacySection"},
                {".text.serializer.plain.PlainTextComponentSerializer", "plainText"}};
            for (String[] candidate : candidates) {
                try {
                    Class<?> serializer = Class.forName(
                            prefix + candidate[0], true, c.getClassLoader());
                    Object instance = serializer.getMethod(candidate[1]).invoke(null);
                    Object text = serializer.getMethod("serialize", Class.forName(
                            prefix + componentSuffix, true, c.getClassLoader()))
                            .invoke(instance, component);
                    if (text != null) {
                        return String.valueOf(text);
                    }
                } catch (Throwable ignoredSerializer) {
                    // 该 relocate 前缀下无此序列化器 → 试下一个
                }
            }
        }
        StringBuilder out = new StringBuilder();
        appendRawComponentText(component, out, 0);
        return out.length() == 0 ? null : out.toString();
    }

    /** 兜底递归抽取：content() + children()（无序列化器可用时不丢消息）。 */
    private static void appendRawComponentText(Object component, StringBuilder out, int depth) {
        if (component == null || depth > RAW_TEXT_MAX_DEPTH) {
            return;
        }
        try {
            Object content = component.getClass().getMethod("content").invoke(component);
            if (content != null) {
                out.append(content);
            }
        } catch (Throwable noContent) {
            // 非 TextComponent（如 translatable）：无 content 面
        }
        try {
            Object children = component.getClass().getMethod("children").invoke(component);
            if (children instanceof Iterable) {
                for (Object child : (Iterable<?>) children) {
                    appendRawComponentText(child, out, depth + 1);
                }
            }
        } catch (Throwable noChildren) {
            // 无 children 面
        }
    }

    /**
     * RCON 迟到输出收集（SA-6.8 EMPTY 根因修复）：仅当命令源链上存在
     * {@code getBuffer()}（vanilla {@code RconConsoleSource} 面）且同步执行后缓冲仍为空时，
     * 在 Brigadier 回调返回前有界轮询，等异步线程（如 {@code luckperms-command-executor}）
     * 把行写进同一 source —— 宿主随后组装的 RCON 响应即为非空文本。
     *
     * <p>注意宿主传入的是 {@code CommandSourceStack}，缓冲在其内层 {@code source}
     * （{@code RconConsoleSource}）上——故按「公开字段 / 无参 getter 一跳」搜索访问器，
     * 不依赖混淆名（mojmap {@code source} 字段在运行期已改名）。</p>
     *
     * <p>非 RCON 源 / 反射异常 / 已有同步输出：零等待直接返回。</p>
     *
     * @param source 宿主 CommandSourceStack（或任意命令源，可为 null）
     */
    static void awaitLateOutput(Object source) {
        RconBuffer buffer = RconBuffer.of(source);
        if (buffer == null) {
            return; // 非 RCON 源（控制台/玩家等）：无需收集
        }
        try {
            if (!buffer.isEmpty()) {
                return; // 同步输出已就位：不引入额外延迟
            }
        } catch (Throwable probeFailed) {
            return;
        }
        long deadline = System.currentTimeMillis() + LATE_OUTPUT_WINDOW_MS;
        while (System.currentTimeMillis() < deadline) {
            if (!buffer.isEmpty()) {
                sleepQuietly(LATE_OUTPUT_GRACE_MS); // 收齐同批次后续行
                NexusLogger.info("HostCommandBridge: captured late async output for RCON source "
                        + buffer.target.getClass().getName());
                return;
            }
            sleepQuietly(LATE_OUTPUT_POLL_MS);
        }
    }

    /** RCON 响应缓冲访问器（target + getBuffer），找不到即 null（= 非 RCON 源）。 */
    private static final class RconBuffer {
        private final Object target;
        private final Method getBuffer;

        private RconBuffer(Object target, Method getBuffer) {
            this.target = target;
            this.getBuffer = getBuffer;
        }

        static RconBuffer of(Object node) {
            if (node == null) {
                return null;
            }
            Method own = findGetBuffer(node.getClass());
            if (own != null) {
                return new RconBuffer(node, own);
            }
            // CommandSourceStack 内层 source：公开字段优先（vanilla public final），再试无参 getter
            try {
                for (java.lang.reflect.Field f : node.getClass().getFields()) {
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                        continue;
                    }
                    Object value;
                    try {
                        value = f.get(node);
                    } catch (Throwable unreadable) {
                        continue;
                    }
                    if (value == null || value == node) {
                        continue;
                    }
                    Method inner = findGetBuffer(value.getClass());
                    if (inner != null) {
                        return new RconBuffer(value, inner);
                    }
                }
            } catch (Throwable noFields) {
                // 无公开字段面：继续试 getter
            }
            try {
                for (Method m : node.getClass().getMethods()) {
                    if (m.getParameterCount() != 0 || m.getReturnType().isPrimitive()
                            || m.getReturnType() == node.getClass() || m.getName().equals("hashCode")) {
                        continue;
                    }
                    Object value;
                    try {
                        value = m.invoke(node);
                    } catch (Throwable unreadable) {
                        continue;
                    }
                    if (value == null || value == node) {
                        continue;
                    }
                    Method inner = findGetBuffer(value.getClass());
                    if (inner != null) {
                        return new RconBuffer(value, inner);
                    }
                }
            } catch (Throwable noGetters) {
                // 无可用 getter 面
            }
            return null;
        }

        boolean isEmpty() {
            Object buffer;
            try {
                buffer = getBuffer.invoke(target);
            } catch (Throwable t) {
                return false; // 探测失败：视为已有内容，停止等待
            }
            return buffer == null || buffer.toString().trim().isEmpty();
        }

        private static Method findGetBuffer(Class<?> type) {
            for (Method m : type.getMethods()) {
                if (m.getName().equals("getBuffer") && m.getParameterCount() == 0
                        && !m.getReturnType().isPrimitive()) {
                    return m;
                }
            }
            return null;
        }
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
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
