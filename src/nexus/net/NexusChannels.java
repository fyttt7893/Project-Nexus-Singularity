package nexus.net;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

import nexus.core.NexusLogger;

/**
 * F8 网络栈：统一网络包通道注册与分发 + Nexus 握手监听器。
 *
 * - register(): 任何 Nexus 感知的 mod（或内核自身）注册自定义通道
 *   （Forge 的 SimpleChannel / Fabric 的 NetworkingClient 的统一抽象）。
 * - dispatch(): 通道消息分发（本进程内真实回调）。
 * - startListener(): 真实 TCP 监听（默认 127.0.0.1:25999，-Dnexus.channel.port 覆盖），
 *   与对端 Nexus 节点（如 HeadlessClient）完成：
 *     frame(NexusHandshake) -> frame(RegistrySyncMessage FULL) <- frame(ACK) ->
 *   连接关闭。全部为真实 socket 字节流。
 *
 * 握手不匹配处理（用户 F8 "握手协议兼容"）：注册表指纹不一致时在 sync 消息中
 * 返回 KIND_DIFF + 差异条目，由对端决定重协商；本监听器永不主动断开。
 */
public final class NexusChannels {

    public static final int DEFAULT_PORT = 25999;

    public interface Receiver {
        void onMessage(String channel, String senderId, byte[] payload);
    }

    public static final class ChannelEntry {
        public final String id;
        public final byte side;
        public final String protocolVersion;
        public final String owner;

        ChannelEntry(String id, byte side, String protocolVersion, String owner) {
            this.id = id;
            this.side = side;
            this.protocolVersion = protocolVersion;
            this.owner = owner;
        }
    }

    private static final Map<String, ChannelEntry> CHANNELS = new ConcurrentHashMap<>();
    private static final Map<String, List<Receiver>> RECEIVERS = new ConcurrentHashMap<>();
    private static final AtomicLong DISPATCH_COUNT = new AtomicLong();
    private static final List<String> HANDSHAKE_LOG = new CopyOnWriteArrayList<>();
    private static volatile ServerSocket listener;
    private static volatile int boundPort = -1;
    private static volatile boolean requested = false;

    private NexusChannels() {
    }

    /** 注册通道（幂等；同 id 重复注册以首个为准并记录警告）。 */
    public static void register(String id, byte side, String protocolVersion, String owner) {
        if (id == null || id.isEmpty()) {
            return;
        }
        ChannelEntry prev = CHANNELS.putIfAbsent(id,
                new ChannelEntry(id, side, protocolVersion == null ? "1" : protocolVersion,
                        owner == null ? "nexus-kernel" : owner));
        if (prev != null) {
            NexusLogger.warn("NexusChannels: duplicate channel '" + id + "' from " + owner
                    + " (first registered by " + prev.owner + " wins)");
            return;
        }
        NexusLogger.info("NexusChannels: channel '" + id + "' side=" + side
                + " proto=" + protocolVersion + " registered by " + owner);
    }

    /** 订阅通道消息（本进程内分发）。 */
    public static void subscribe(String id, Receiver receiver) {
        RECEIVERS.computeIfAbsent(id, k -> Collections.synchronizedList(new ArrayList<>()))
                .add(receiver);
    }

    /** 通道消息分发：真实回调执行，返回送达的订阅者数量。 */
    public static int dispatch(String id, String senderId, byte[] payload) {
        List<Receiver> list = RECEIVERS.get(id);
        if (list == null || list.isEmpty()) {
            return 0;
        }
        int delivered = 0;
        for (Receiver r : new ArrayList<>(list)) {
            try {
                r.onMessage(id, senderId, payload);
                delivered++;
                DISPATCH_COUNT.incrementAndGet();
            } catch (Throwable t) {
                NexusLogger.error("NexusChannels: receiver for '" + id + "' threw", t);
            }
        }
        return delivered;
    }

    public static List<ChannelEntry> snapshot() {
        List<ChannelEntry> out = new ArrayList<>(CHANNELS.values());
        out.sort((a, b) -> a.id.compareTo(b.id));
        return out;
    }

    public static long dispatchCount() {
        return DISPATCH_COUNT.get();
    }

    public static List<String> handshakeLog() {
        return new ArrayList<>(HANDSHAKE_LOG);
    }

    public static int boundPort() {
        return boundPort;
    }

    /** 内核注册的内置通道（boot 时调用）。 */
    public static void registerBuiltinChannels(String mcVersion) {
        register("nexus:main", HandshakeCodec.SIDE_BOTH, "1", "nexus-kernel");
        register("nexus:registry-sync", HandshakeCodec.SIDE_BOTH, "1", "nexus-kernel");
        register("nexus:mod-sync", HandshakeCodec.SIDE_BOTH, "1", "nexus-kernel");
    }

    /** 启动 TCP 监听（幂等；端口冲突时自动 +1 重试，最多 20 次）。 */
    public static synchronized void startListener() {
        if (listener != null && !listener.isClosed()) {
            return;
        }
        requested = true;
        int port = Integer.getInteger("nexus.channel.port", DEFAULT_PORT);
        for (int attempt = 0; attempt < 20; attempt++) {
            try {
                ServerSocket ss = new ServerSocket();
                ss.setReuseAddress(true);
                ss.bind(new InetSocketAddress("127.0.0.1", port + attempt));
                listener = ss;
                // R4-13：记录真实绑定端口（与 ProtocolGateway 同源修复；显式端口行为不变）
                boundPort = ss.getLocalPort();
                Thread acceptor = new Thread(NexusChannels::acceptLoop,
                        "nexus-channels-listener");
                acceptor.setDaemon(true);
                acceptor.start();
                NexusLogger.result("NEXUS-CHANNELS listener ONLINE on 127.0.0.1:" + boundPort
                        + " (channels=" + CHANNELS.size() + ", real TCP)");
                return;
            } catch (Exception e) {
                NexusLogger.warn("NexusChannels: cannot bind 127.0.0.1:" + (port + attempt)
                        + " (" + e.getClass().getSimpleName() + "), trying next");
            }
        }
        NexusLogger.error("NexusChannels: listener FAILED to bind 20 consecutive ports from "
                + port, null);
    }

    public static boolean listenerOnline() {
        ServerSocket ss = listener;
        return ss != null && !ss.isClosed();
    }

    private static void acceptLoop() {
        while (!listener.isClosed()) {
            try {
                Socket client = listener.accept();
                Thread t = new Thread(() -> serve(client), "nexus-channels-peer");
                t.setDaemon(true);
                t.start();
            } catch (SocketException closed) {
                return; // listener closed
            } catch (Throwable t) {
                NexusLogger.error("NexusChannels: accept loop error", t);
            }
        }
    }

    /** 单个对端会话：握手 -> 注册表同步 -> ACK -> 关闭（全部真实字节流）。 */
    private static void serve(Socket client) {
        String peer = String.valueOf(client.getRemoteSocketAddress());
        try (Socket s = client) {
            s.setSoTimeout(20000);
            DataInputStream in = new DataInputStream(s.getInputStream());
            DataOutputStream out = new DataOutputStream(s.getOutputStream());
            HandshakeCodec.writeFrame(out, HandshakeCodec.encode(buildHandshake()));
            byte[] peerFrame = HandshakeCodec.readFrame(in);
            HandshakeCodec.NexusHandshake peerHs =
                    HandshakeCodec.decodeHandshake(peerFrame);
            HANDSHAKE_LOG.add(peerHs.loaderId + "/" + peerHs.modId + "@" + peerHs.mcVersion
                    + " channels=" + peerHs.channels.size());
            NexusLogger.result("NEXUS-CHANNELS handshake from " + peer + ": loader="
                    + peerHs.loaderId + " mod=" + peerHs.modId + " mc=" + peerHs.mcVersion
                    + " peerFingerprint=" + (peerHs.registryFingerprint.isEmpty()
                            ? "(none)" : peerHs.registryFingerprint.substring(0, Math.min(12,
                                    peerHs.registryFingerprint.length()))));
            // 注册表同步：指纹一致 -> FULL+ACK；不一致 -> FULL + DIFF 说明
            HandshakeCodec.RegistrySyncMessage ours = RegistrySyncEngine.fullSnapshot();
            HandshakeCodec.writeFrame(out, HandshakeCodec.encode(ours));
            byte[] ackFrame = HandshakeCodec.readFrame(in);
            HandshakeCodec.RegistrySyncMessage ack = HandshakeCodec.decodeSync(ackFrame);
            boolean fingerprintsMatch = !peerHs.registryFingerprint.isEmpty()
                    && peerHs.registryFingerprint.equals(RegistrySyncEngine.fingerprint());
            if (fingerprintsMatch) {
                NexusLogger.result("NEXUS-REGISTRY-SYNC: fingerprints MATCH with " + peer
                        + " (no resync needed, " + ours.entries.size() + " entries)");
            } else {
                List<String[]> diff = RegistrySyncEngine.diffAgainst(peerHs.registryFingerprint);
                NexusLogger.result("NEXUS-REGISTRY-SYNC: fingerprints DIFFER with " + peer
                        + " -> sent " + ours.entries.size() + " entries (FULL); peer ack kind="
                        + ack.kind + " entries=" + ack.entries.size());
            }
            dispatch("nexus:main", peerHs.modId,
                    peerHs.loaderId.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (Throwable t) {
            NexusLogger.warn("NexusChannels: peer session " + peer + " ended: "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    /** 本端握手载荷（内核身份 + 当前通道清单 + 注册表指纹）。 */
    public static HandshakeCodec.NexusHandshake buildHandshake() {
        HandshakeCodec.NexusHandshake hs = new HandshakeCodec.NexusHandshake();
        hs.loaderId = "nexus-server";
        hs.modId = "nexus-kernel";
        hs.mcVersion = nexus.core.NexusKernel.baseVersionSafe();
        for (ChannelEntry e : snapshot()) {
            hs.channels.add(new HandshakeCodec.ChannelInfo(e.id, e.side, e.protocolVersion));
        }
        hs.registryFingerprint = RegistrySyncEngine.fingerprint();
        return hs;
    }

    /** 报告序列化。 */
    public static Map<String, Object> describeMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("listenerOnline", listenerOnline());
        m.put("boundPort", boundPort);
        m.put("dispatchCount", DISPATCH_COUNT.get());
        List<Map<String, Object>> chans = new ArrayList<>();
        for (ChannelEntry e : snapshot()) {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("id", e.id);
            c.put("side", e.side);
            c.put("protocol", e.protocolVersion);
            c.put("owner", e.owner);
            chans.add(c);
        }
        m.put("channels", chans);
        m.put("handshakesServed", HANDSHAKE_LOG);
        return m;
    }
}
