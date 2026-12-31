package net.minecraftforge.fml.network.simple;

import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

import nexus.runtime.BehaviorProbe;

import net.minecraftforge.fml.network.NetworkDirection;
import net.minecraftforge.fml.network.NetworkEvent$Context;

/**
 * Forge SimpleChannel（V9.1 行为级——UOE 消灭三连之 3，历史空壳）。
 *
 * 行为化契约（全链 no-throw）：
 *  - 真实状态：registerMessage 与 messageBuilder(...).add() 登记进
 *    {@code __nexus_handlers}（LinkedHashMap，index 到 handler，保登记顺序），
 *    {@code __nexus_handlerCount()} 暴露真实计数；
 *  - registerMessage：存 map + BehaviorProbe.record 留痕；签名对齐真实 Forge
 *    擦除后描述符（模组已编译字节码直调不 NoSuchMethodError）；
 *  - sendToServer / sendToAll / send：留痕 no-throw（真实 API 返回 void，无
 *    返回值即无可编造返回）；isRemotePresent 返回 false（行为层无真实远端
 *    对端——诚实语义而非乱编）；
 *  - messageBuilder：返回真实内部类 MessageBuilder（真实收集
 *    encoder/decoder/consumer/consumerNetworkThread，add() 回写信道登记）。
 */
public class SimpleChannel {

    /** 已登记消息处理器（index 到 handler；真实状态，LinkedHashMap 保登记顺序）。 */
    private final java.util.Map<Integer, Object> __nexus_handlers = new java.util.LinkedHashMap<>();

    /** 信道名（诊断用）。 */
    private final String __nexus_name;

    public SimpleChannel() {
        this(null);
    }

    public SimpleChannel(Object name) {
        this.__nexus_name = (name instanceof String s) ? s
                : (name == null ? "" : name.getClass().getName());
        BehaviorProbe.record("net.minecraftforge.fml.network.simple.SimpleChannel.<init>",
                "name=" + (__nexus_name.isEmpty() ? "<unnamed>" : __nexus_name));
    }

    /** 行为级自检：已登记处理器数（真实状态读取，供冒烟/诊断观察计数递增）。 */
    public int __nexus_handlerCount() {
        return __nexus_handlers.size();
    }

    /** 行为级自检：信道名。 */
    public String __nexus_channelName() {
        return __nexus_name;
    }

    /**
     * 登记消息（真实入 map + 留痕）。handler 为空时以消息类型为登记物
     * （类型即该 index 的登记事实），保证计数真实递增。
     */
    public <MSG> void registerMessage(int index, Class<MSG> type,
            BiConsumer<MSG, Supplier<NetworkEvent$Context>> encoder,
            BiFunction<Supplier<NetworkEvent$Context>, MSG, MSG> decoder,
            BiConsumer<MSG, Supplier<NetworkEvent$Context>> handler) {
        registerMessage(index, type, encoder, decoder, handler, null);
    }

    /** 登记消息（带方向；真实 Forge 同名重载的擦除后描述符）。 */
    public <MSG> void registerMessage(int index, Class<MSG> type,
            BiConsumer<MSG, Supplier<NetworkEvent$Context>> encoder,
            BiFunction<Supplier<NetworkEvent$Context>, MSG, MSG> decoder,
            BiConsumer<MSG, Supplier<NetworkEvent$Context>> handler,
            NetworkDirection direction) {
        Object entry = handler != null ? handler
                : (type != null ? (Object) type : ("message#" + index));
        __nexus_handlers.put(Integer.valueOf(index), entry);
        BehaviorProbe.record("net.minecraftforge.fml.network.simple.SimpleChannel.registerMessage",
                "index=" + index
                + ", type=" + (type == null ? "null" : type.getName())
                + ", direction=" + (direction == null ? "null" : direction.__nexus_name())
                + ", handlers=" + __nexus_handlers.size());
    }

    /** 真实 Builder（内部类；真实收集，add() 回写信道登记）。 */
    public <MSG> MessageBuilder<MSG> messageBuilder(Class<MSG> type, int index) {
        return messageBuilder(type, index, null);
    }

    /** 真实 Builder（带方向）。 */
    public <MSG> MessageBuilder<MSG> messageBuilder(Class<MSG> type, int index, NetworkDirection direction) {
        BehaviorProbe.record("net.minecraftforge.fml.network.simple.SimpleChannel.messageBuilder",
                "(Ljava/lang/Class;ILnet/minecraftforge/fml/network/NetworkDirection;)"
                + "Lnet/minecraftforge/fml/network/simple/SimpleChannel$MessageBuilder;"
                + " :: type=" + (type == null ? "null" : type.getName()) + ", index=" + index);
        return new MessageBuilder<MSG>(this, type, index, direction);
    }

    /** 发往服务端。留痕 no-throw（真实 API 返回 void）。 */
    public <MSG> void sendToServer(MSG message) {
        BehaviorProbe.record("net.minecraftforge.fml.network.simple.SimpleChannel.sendToServer",
                "(Ljava/lang/Object;)V :: message=" + __nexus_summary(message)
                + ", handlers=" + __nexus_handlers.size());
    }

    /** 发往全体玩家。留痕 no-throw（真实 API 返回 void）。 */
    public <MSG> void sendToAll(MSG message) {
        BehaviorProbe.record("net.minecraftforge.fml.network.simple.SimpleChannel.sendToAll",
                "(Ljava/lang/Object;)V :: message=" + __nexus_summary(message)
                + ", handlers=" + __nexus_handlers.size());
    }

    /** 按分发目标发送。留痕 no-throw；target 可为 null（不留痕信息如实标注）。 */
    public <MSG> void send(net.minecraftforge.fml.network.PacketDistributor$PacketTarget target, MSG message) {
        BehaviorProbe.record("net.minecraftforge.fml.network.simple.SimpleChannel.send",
                "(Lnet/minecraftforge/fml/network/PacketDistributor$PacketTarget;Ljava/lang/Object;)V"
                + " :: target=" + (target == null ? "null" : target.getClass().getName())
                + ", message=" + __nexus_summary(message));
    }

    /** 远端对端是否在线。行为层无真实网络会话，诚实返回 false（语义默认值）。 */
    public boolean isRemotePresent() {
        BehaviorProbe.record("net.minecraftforge.fml.network.simple.SimpleChannel.isRemotePresent",
                "()Z :: no real remote peer in behavior layer");
        return false;
    }

    /** MessageBuilder.add() 的回写登记（真实入 map + 留痕）。 */
    private void __nexus_register(int index, Class<?> type, Object entry, NetworkDirection direction) {
        __nexus_handlers.put(Integer.valueOf(index), entry != null ? entry : ("message#" + index));
        BehaviorProbe.record("net.minecraftforge.fml.network.simple.SimpleChannel$MessageBuilder.add",
                "()V :: index=" + index
                + ", type=" + (type == null ? "null" : type.getName())
                + ", handlers=" + __nexus_handlers.size());
    }

    /** 安全摘要（绝不调用用户 toString——全链 no-throw）。 */
    private static String __nexus_summary(Object v) {
        return v == null ? "null" : v.getClass().getName() + "@" + Integer.toHexString(System.identityHashCode(v));
    }

    /**
     * 真实 Builder（内部类，非空壳）：encoder / decoder / consumer /
     * consumerNetworkThread 真实收集于字段；add() 将登记物回写信道
     * {@code __nexus_handlers}（计数真实递增）。方法签名对齐真实 Forge
     * MessageBuilder 的擦除后描述符（链式调用返回 this）。
     */
    public static final class MessageBuilder<MSG> {

        private final SimpleChannel __nexus_channel;
        private final Class<MSG> __nexus_type;
        private final int __nexus_index;
        private final NetworkDirection __nexus_direction;
        private Object __nexus_encoder;
        private Object __nexus_decoder;
        private Object __nexus_consumer;
        private Object __nexus_consumerNetworkThread;

        MessageBuilder(SimpleChannel channel, Class<MSG> type, int index, NetworkDirection direction) {
            this.__nexus_channel = channel;
            this.__nexus_type = type;
            this.__nexus_index = index;
            this.__nexus_direction = direction;
        }

        public MessageBuilder<MSG> encoder(BiConsumer<MSG, Object> encoder) {
            this.__nexus_encoder = encoder;
            BehaviorProbe.record(
                    "net.minecraftforge.fml.network.simple.SimpleChannel$MessageBuilder.encoder",
                    "(Ljava/util/function/BiConsumer;)...Builder :: index=" + __nexus_index);
            return this;
        }

        public MessageBuilder<MSG> decoder(Function<Object, MSG> decoder) {
            this.__nexus_decoder = decoder;
            BehaviorProbe.record(
                    "net.minecraftforge.fml.network.simple.SimpleChannel$MessageBuilder.decoder",
                    "(Ljava/util/function/Function;)...Builder :: index=" + __nexus_index);
            return this;
        }

        public MessageBuilder<MSG> consumer(BiConsumer<MSG, Supplier<NetworkEvent$Context>> consumer) {
            this.__nexus_consumer = consumer;
            BehaviorProbe.record(
                    "net.minecraftforge.fml.network.simple.SimpleChannel$MessageBuilder.consumer",
                    "(Ljava/util/function/BiConsumer;)...Builder :: index=" + __nexus_index);
            return this;
        }

        public MessageBuilder<MSG> consumerNetworkThread(
                BiConsumer<MSG, Supplier<NetworkEvent$Context>> consumer) {
            this.__nexus_consumerNetworkThread = consumer;
            BehaviorProbe.record(
                    "net.minecraftforge.fml.network.simple.SimpleChannel$MessageBuilder.consumerNetworkThread",
                    "(Ljava/util/function/BiConsumer;)...Builder :: index=" + __nexus_index);
            return this;
        }

        /** 完成登记：回写信道（网络线程消费者优先，其次普通消费者，再次消息类型）。 */
        public void add() {
            Object entry = __nexus_consumerNetworkThread != null ? __nexus_consumerNetworkThread
                    : (__nexus_consumer != null ? __nexus_consumer
                    : (__nexus_type != null ? (Object) __nexus_type
                    : ("message#" + __nexus_index)));
            __nexus_channel.__nexus_register(__nexus_index, __nexus_type, entry, __nexus_direction);
        }
    }
}
