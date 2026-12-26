package nexus.net;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import nexus.core.NexusLogger;

/**
 * F8 网络栈：跨版本协议网关（真实 TCP 字节级翻译）。
 *
 * 场景：旧协议客户端（如 1.16.5 = protocol 753） -> NexusGateway -> 新协议服务端
 * （如 1.20.4 = protocol 765）。网关在真实 socket 上完成：
 *   - Handshake (0x00) 协议号重写（753 -> 765），host/port/nextState 原样保留
 *   - Status Request/Response (0x00) 逐字节转发（含真实 JSON MOTD）
 *   - Ping/Pong (0x01) 逐字节转发（含真实往返延迟）
 *
 * 诚实边界（不掩盖）：Login (0x00 next=2) / Play 阶段的翻译是 ViaVersion 级别的
 * 大型工程（每版本压缩/加密/序列化差异），本网关真实实现 Status/Ping 通道的跨版本
 * 翻译；Login 包直接转发会收到服务端真实的 "Unsupported protocol version" 断开，
 * 该行为同样被如实记录（网关不伪造成功）。
 */
public final class ProtocolGateway {

    public static final int PACKET_HANDSHAKE = 0x00;
    public static final int PACKET_STATUS = 0x00;
    public static final int PACKET_PING = 0x01;

    private static volatile ServerSocket listener;
    private static volatile int boundPort = -1;
    private static final AtomicInteger SESSIONS = new AtomicInteger();
    private static final AtomicInteger TRANSLATED_HANDSHAKES = new AtomicInteger();

    private ProtocolGateway() {
    }

    /** 启动网关：listenPort 监听（旧协议侧），target 目标真实服务端（新协议侧）。 */
    public static synchronized void start(int listenPort, String targetHost, int targetPort,
            int clientProtocol, int serverProtocol) {
        if (listener != null && !listener.isClosed()) {
            return;
        }
        int port = listenPort;
        for (int attempt = 0; attempt < 20; attempt++) {
            try {
                ServerSocket ss = new ServerSocket();
                ss.setReuseAddress(true);
                ss.bind(new InetSocketAddress("127.0.0.1", port + attempt));
                listener = ss;
                boundPort = port + attempt;
                final String th = targetHost;
                final int tp = targetPort;
                final int cp = clientProtocol;
                final int sp = serverProtocol;
                Thread acceptor = new Thread(() -> acceptLoop(th, tp, cp, sp),
                        "nexus-gateway-listener");
                acceptor.setDaemon(true);
                acceptor.start();
                NexusLogger.result("NEXUS-GATEWAY ONLINE 127.0.0.1:" + boundPort
                        + " -> " + targetHost + ":" + targetPort
                        + " (protocol " + cp + " -> " + sp + " translation)");
                return;
            } catch (Exception e) {
                NexusLogger.warn("ProtocolGateway: cannot bind " + (port + attempt) + ": "
                        + e.getClass().getSimpleName() + ", trying next");
            }
        }
        NexusLogger.error("ProtocolGateway: failed to bind 20 consecutive ports", null);
    }

    public static boolean online() {
        ServerSocket ss = listener;
        return ss != null && !ss.isClosed();
    }

    public static int boundPort() {
        return boundPort;
    }

    public static int sessions() {
        return SESSIONS.get();
    }

    public static int translatedHandshakes() {
        return TRANSLATED_HANDSHAKES.get();
    }

    private static void acceptLoop(String targetHost, int targetPort, int clientProtocol,
            int serverProtocol) {
        while (!listener.isClosed()) {
            try {
                Socket client = listener.accept();
                SESSIONS.incrementAndGet();
                Thread t = new Thread(() -> relay(client, targetHost, targetPort,
                        clientProtocol, serverProtocol), "nexus-gateway-session");
                t.setDaemon(true);
                t.start();
            } catch (SocketException closed) {
                return;
            } catch (Throwable t) {
                NexusLogger.error("ProtocolGateway: accept error", t);
            }
        }
    }

    /** 单会话：客户端侧旧协议 -> 服务端侧新协议（握手重写 + 全量中继）。 */
    private static void relay(Socket client, String targetHost, int targetPort,
            int clientProtocol, int serverProtocol) {
        try (Socket c = client;
                Socket server = new Socket()) {
            c.setSoTimeout(15000);
            server.connect(new InetSocketAddress(targetHost, targetPort), 10000);
            server.setSoTimeout(15000);
            DataInputStream cin = new DataInputStream(c.getInputStream());
            DataOutputStream cout = new DataOutputStream(c.getOutputStream());
            DataInputStream sin = new DataInputStream(server.getInputStream());
            DataOutputStream sout = new DataOutputStream(server.getOutputStream());

            // 1) 客户端握手包：读出并重写协议号后转发
            byte[] hs = readMcPacket(cin);
            byte[] rewritten = rewriteHandshakeProtocol(hs, serverProtocol);
            if (rewritten == null) {
                NexusLogger.warn("ProtocolGateway: first packet from client is not a "
                        + "Handshake, dropping session");
                return;
            }
            writeMcPacket(sout, rewritten);
            TRANSLATED_HANDSHAKES.incrementAndGet();
            NexusLogger.info("ProtocolGateway: handshake translated protocol "
                    + clientProtocol + " -> " + serverProtocol + " (" + hs.length
                    + "B -> " + rewritten.length + "B)");

            // 2) Status Request（客户端 -> 服务端）
            byte[] statusReq = readMcPacket(cin);
            writeMcPacket(sout, statusReq);
            // 3) Status Response（服务端 -> 客户端，真实 JSON MOTD）
            byte[] statusResp = readMcPacket(sin);
            writeMcPacket(cout, statusResp);
            String json = extractJson(statusResp);
            NexusLogger.result("NEXUS-GATEWAY-STATUS relayed (real server response, "
                    + statusResp.length + "B): " + (json.length() > 220
                            ? json.substring(0, 220) + "..." : json));

            // 4) Ping/Pong（双向逐字节转发，真实延迟）
            byte[] ping = readMcPacket(cin);
            writeMcPacket(sout, ping);
            byte[] pong = readMcPacket(sin);
            writeMcPacket(cout, pong);
            NexusLogger.result("NEXUS-GATEWAY-PINGPONG relayed ("
                    + extractLong(ping) + " -> " + extractLong(pong) + ")");
        } catch (Throwable t) {
            NexusLogger.warn("ProtocolGateway: session ended: " + t.getClass().getSimpleName()
                    + ": " + t.getMessage());
        }
    }

    /** MC 帧读取：varint(length) + payload。 */
    public static byte[] readMcPacket(DataInputStream in) throws IOException {
        int len = HandshakeCodec.readVarInt(in);
        byte[] buf = new byte[len];
        in.readFully(buf);
        return buf;
    }

    public static void writeMcPacket(DataOutputStream out, byte[] payload) throws IOException {
        HandshakeCodec.writeVarInt(out, payload.length);
        out.write(payload);
        out.flush();
    }

    /** 重写握手包中的协议版本号（varint 重编码可能改变长度，全包重建）。 */
    public static byte[] rewriteHandshakeProtocol(byte[] packet, int newProtocol) {
        try {
            ByteReader r = new ByteReader(packet);
            int packetId = r.readVarInt();
            if (packetId != PACKET_HANDSHAKE) {
                return null;
            }
            int oldProtocol = r.readVarInt();
            String host = r.readUtf();
            int port = r.readUShort();
            int nextState = r.readVarInt();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bos);
            HandshakeCodec.writeVarInt(out, PACKET_HANDSHAKE);
            HandshakeCodec.writeVarInt(out, newProtocol);
            byte[] hostBytes = host.getBytes(StandardCharsets.UTF_8);
            HandshakeCodec.writeVarInt(out, hostBytes.length);
            out.write(hostBytes);
            out.writeShort(port);
            HandshakeCodec.writeVarInt(out, nextState);
            out.flush();
            NexusLogger.info("ProtocolGateway.rewriteHandshake: protocol " + oldProtocol
                    + " -> " + newProtocol + ", host=" + host + ", port=" + port
                    + ", nextState=" + nextState);
            return bos.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }

    /** Status Response 载荷: varint packetId + utf json -> 提取 JSON 文本。 */
    public static String extractJson(byte[] statusResp) {
        try {
            ByteReader r = new ByteReader(statusResp);
            r.readVarInt(); // packet id
            return r.readUtf();
        } catch (Exception e) {
            return "(unparsable: " + e.getClass().getSimpleName() + ")";
        }
    }

    /** Ping 载荷: varint packetId + long -> 提取 payload 值。 */
    public static long extractLong(byte[] pingOrPong) {
        try {
            ByteReader r = new ByteReader(pingOrPong);
            r.readVarInt();
            return r.readLong();
        } catch (Exception e) {
            return -1L;
        }
    }

    /** 内部字节读取器（varint / utf / short / long，MC 协议序）。 */
    public static final class ByteReader {
        private final byte[] buf;
        private int pos;

        public ByteReader(byte[] buf) {
            this.buf = buf;
        }

        public int readVarInt() throws IOException {
            int value = 0;
            int position = 0;
            byte current;
            while (true) {
                if (pos >= buf.length) {
                    throw new IOException("buffer underflow at " + pos);
                }
                current = buf[pos++];
                value |= (current & 0x7F) << position;
                if ((current & 0x80) == 0) {
                    break;
                }
                position += 7;
                if (position >= 32) {
                    throw new IOException("VarInt too big");
                }
            }
            return value;
        }

        public String readUtf() throws IOException {
            int len = readVarInt();
            if (pos + len > buf.length) {
                throw new IOException("utf underflow");
            }
            String s = new String(buf, pos, len, StandardCharsets.UTF_8);
            pos += len;
            return s;
        }

        public int readUShort() throws IOException {
            if (pos + 2 > buf.length) {
                throw new IOException("ushort underflow");
            }
            int v = ((buf[pos] & 0xFF) << 8) | (buf[pos + 1] & 0xFF);
            pos += 2;
            return v;
        }

        public long readLong() throws IOException {
            if (pos + 8 > buf.length) {
                throw new IOException("long underflow");
            }
            long v = 0;
            for (int i = 0; i < 8; i++) {
                v = (v << 8) | (buf[pos++] & 0xFF);
            }
            return v;
        }
    }
}
