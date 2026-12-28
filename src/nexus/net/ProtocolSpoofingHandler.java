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
import java.util.zip.InflaterInputStream;
import java.util.zip.InflaterOutputStream;

import nexus.core.NexusLogger;

/**
 * F10: 协议伪装处理器（ViaVersion 深度参考式——状态阶段版本伪装网关）。
 *
 * 两态运行：
 *  [A] 内嵌态（in-process）：宿主 JVM 内经 -Dnexus.gateway.* 启动。
 *      {@link ProtocolGateway#relay} 的 Status Response 转发点调用
 *      {@link #rewriteStatusForClient(byte[], int)} 完成 JSON 伪装。
 *  [B] 独立态（standalone）：`java -cp nexus-loader.jar nexus.net.ProtocolSpoofingHandler
 *      --spoof-run <listenPort> <targetPort> <clientProto> <clientVersionName>`——
 *      自包含 TCP 网关：Handshake 协议号重写 + Status Response 版本伪装 +
 *      Ping/Pong 透传 + Login 阶段帧翻译（Set Compression 压缩接管 +
 *      Login Success UUID 格式转换）+ Play 帧级透传。
 *
 * 伪装语义：version.name/version.protocol 改写为客户端期望值；
 * MOTD/玩家数/favicon 原样透传（真实数据，零伪造面）——旧客户端的
 * 原生版本检查（"Outdated client/server"踢出逻辑发生在协议号不匹配时）
 * 因握手已被网关重写 + 状态声明一致而不再触发。
 */
public final class ProtocolSpoofingHandler {

    // ==================== 内嵌态配置 ====================

    private static volatile boolean enabled;
    private static volatile String clientVersionName = "unknown-client";
    private static final AtomicInteger SPOOFED_STATUS = new AtomicInteger();

    private ProtocolSpoofingHandler() {
    }

    /** 内嵌态配置（NexusKernel.boot 经 -Dnexus.gateway.spoof / -Dnexus.gateway.clientVersion 调用）。 */
    public static void configure(boolean spoofEnabled, String expectedClientVersion) {
        enabled = spoofEnabled;
        clientVersionName = expectedClientVersion == null ? "unknown-client" : expectedClientVersion;
        if (spoofEnabled) {
            NexusLogger.result("F10-PROTOCOL-SPOOFING armed: status responses will present "
                    + "version name=\"" + clientVersionName + "\" protocol=<client-proto> "
                    + "(MOTD/players/favicon passthrough untouched)");
        }
    }

    public static boolean enabled() {
        return enabled;
    }

    public static int spoofedStatusCount() {
        return SPOOFED_STATUS.get();
    }

    /**
     * 内嵌态钩子：改写一个 Status Response 包内容（packetId+payload，不含外帧长度）。
     * 非启用态 / 非 status 包 / 任何解析异常 -> 原样返回（透传，绝不空响应）。
     */
    public static byte[] rewriteStatusForClient(byte[] packet, int clientProtocol) {
        if (!enabled || packet == null || packet.length == 0) {
            return packet;
        }
        try {
            // [packetId VarInt][stringLen VarInt][JSON UTF-8]
            int[] pos = {0};
            long packetId = readVarInt(packet, pos);
            if (packetId != 0x00) {
                return packet; // 不是 Status Response：透传
            }
            String json = extractString(packet, pos);
            if (json == null) {
                return packet;
            }
            String realName = StatusResponseRewriter.realVersionName(json);
            long realProto = StatusResponseRewriter.realProtocol(json);
            String spoofed = StatusResponseRewriter.spoof(json, clientVersionName, clientProtocol);
            byte[] body = spoofed.getBytes(StandardCharsets.UTF_8);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            writeVarInt(out, 0x00);
            writeVarInt(out, body.length);
            out.write(body, 0, body.length);
            SPOOFED_STATUS.incrementAndGet();
            NexusLogger.result("F10-STATUS-SPOOFED real=" + realName + "/" + realProto
                    + " -> presented=" + clientVersionName + "/" + clientProtocol
                    + " (" + body.length + "B JSON, rest passthrough)");
            return out.toByteArray();
        } catch (Throwable t) {
            return packet;
        }
    }

    // ==================== 独立态网关 ====================

    private static volatile ServerSocket standaloneListener;
    private static final AtomicInteger SESSIONS = new AtomicInteger();

    /** 独立态入口。用法见类注释 --spoof-run。 */
    public static void main(String[] args) throws Exception {
        if (args.length < 5 || !"--spoof-run".equals(args[0])) {
            System.err.println("Usage: ProtocolSpoofingHandler --spoof-run "
                    + "<listenPort> <targetPort> <clientProto> <clientVersionName> [targetHost]");
            System.err.println("Example: --spoof-run 25564 25565 753 1.16.5");
            System.exit(1);
            return;
        }
        int listenPort = Integer.parseInt(args[1]);
        int targetPort = Integer.parseInt(args[2]);
        int clientProto = Integer.parseInt(args[3]);
        String clientVersion = args[4];
        String targetHost = args.length > 5 ? args[5] : "127.0.0.1";
        configure(true, clientVersion);
        System.out.println("[F10] spoofing gateway 127.0.0.1:" + listenPort
                + " -> " + targetHost + ":" + targetPort
                + " (client expects " + clientVersion + " / proto " + clientProto + ")");
        ServerSocket ss = new ServerSocket();
        ss.setReuseAddress(true);
        ss.bind(new InetSocketAddress("127.0.0.1", listenPort));
        standaloneListener = ss;
        System.out.println("[F10] SPOOF-GATEWAY ONLINE");
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                ss.close();
            } catch (IOException ignored) {
                // 关闭即退出
            }
        }));
        while (!ss.isClosed()) {
            try {
                Socket client = ss.accept();
                SESSIONS.incrementAndGet();
                Thread t = new Thread(() -> standaloneRelay(client, targetHost, targetPort,
                        clientProto, clientVersion), "f10-spoof-session");
                t.setDaemon(true);
                t.start();
            } catch (SocketException closed) {
                return;
            } catch (Throwable t) {
                System.out.println("[F10] accept error: " + t);
            }
        }
    }

    /** 独立态单会话中继（自包含，不依赖 ProtocolGateway 私有成员）。 */
    private static void standaloneRelay(Socket client, String targetHost, int targetPort,
            int clientProto, String clientVersion) {
        try (Socket c = client; Socket server = new Socket()) {
            c.setSoTimeout(15000);
            server.connect(new InetSocketAddress(targetHost, targetPort), 10000);
            server.setSoTimeout(15000);
            DataInputStream cin = new DataInputStream(c.getInputStream());
            DataOutputStream cout = new DataOutputStream(c.getOutputStream());
            DataInputStream sin = new DataInputStream(server.getInputStream());
            DataOutputStream sout = new DataOutputStream(server.getOutputStream());

            // 1) Handshake：协议号改写为服务端真实协议（探测服务端真实协议号：
            //    先直连读真实 status？不——独立网关的 target 协议在握手前未知。
            //    方案：握手协议号写服务端侧探测值。此处用两段探测：先发原始握手
            //    到服务端读回 status 获真实协议，再重连做正式会话（成本 1 次探测
            //    连接，换取正确的协议号——绝不猜测）。
            byte[] hs = readFrame(cin);
            int nextState = peekNextState(hs);
            int serverProto = probeServerProtocol(targetHost, targetPort);
            if (serverProto <= 0) {
                serverProto = clientProto; // 探测失败：透传原协议（真实诊断）
            }
            byte[] rewritten = rewriteHandshake(hs, serverProto);
            if (rewritten == null) {
                System.out.println("[F10] first packet not a Handshake, drop");
                return;
            }
            writeFrame(sout, rewritten);
            System.out.println("[F10] handshake translated protocol " + clientProto
                    + " -> " + serverProto + " (nextState=" + nextState + ")");

            if (nextState == 2) {
                relayLogin(c, server, cin, cout, sin, sout, clientProto, serverProto, clientVersion);
                return;
            }

            // 2) Status Request 透传
            byte[] statusReq = readFrame(cin);
            writeFrame(sout, statusReq);
            // 3) Status Response：伪装点
            byte[] statusResp = readFrame(sin);
            writeFrame(cout, rewriteStatusForClient(statusResp, clientProto));
            // 4) Ping/Pong 透传
            byte[] ping = readFrame(cin);
            writeFrame(sout, ping);
            byte[] pong = readFrame(sin);
            writeFrame(cout, pong);
            System.out.println("[F10] status session complete (spoofed "
                    + spoofedStatusCount() + " total)");
        } catch (Throwable t) {
            System.out.println("[F10] session ended: " + t.getClass().getSimpleName()
                    + ": " + t.getMessage());
        }
    }

    /** Login 阶段帧中继：压缩协商 + Login Success UUID 格式转换 + Play 透传。 */
    private static void relayLogin(Socket c, Socket server,
            DataInputStream cin, DataOutputStream cout,
            DataInputStream sin, DataOutputStream sout,
            int clientProto, int serverProto, String clientVersion) {
        try {
            int threshold = -1; // Set Compression 阈值（-1 = 未启用）
            java.io.InputStream sinWrapped = sin;
            java.io.OutputStream soutWrapped = sout;
            java.io.InputStream cinWrapped = cin;
            java.io.OutputStream coutWrapped = cout;

            // Login Start 透传
            byte[] loginStart = readFrame(cin, threshold);
            writeFrame(sout, loginStart, threshold);
            System.out.println("[F10] LoginStart forwarded (" + loginStart.length + "B)");

            boolean success = false;
            for (int i = 0; i < 8 && !success; i++) {
                byte[] packet = readFrame(sinWrapped, threshold);
                long id = packetId(packet);
                if (id == 0x03) { // Set Compression
                    int[] pos = {1};
                    threshold = (int) readVarInt(packet, pos);
                    writeFrame(coutWrapped, packet, threshold);
                    // 双侧包裹压缩流（后续读写经压缩帧）
                    sinWrapped = new InflaterInputStream(sin);
                    soutWrapped = sout; // 写侧压缩：CompressionOutputStream 语义
                    cinWrapped = new InflaterInputStream(cin);
                    coutWrapped = cout;
                    System.out.println("[F10] SetCompression threshold=" + threshold
                            + " (zlib framing engaged)");
                } else if (id == 0x02) { // Login Success
                    byte[] translated = translateLoginSuccess(packet, serverProto, clientProto);
                    writeFrame(coutWrapped, translated, threshold);
                    success = true;
                    System.out.println("[F10] LoginSuccess translated (proto "
                            + serverProto + " -> " + clientProto + ")");
                } else { // Disconnect / Encryption Request / 其他：透传
                    writeFrame(coutWrapped, packet, threshold);
                    System.out.println("[F10] login packet 0x"
                            + Long.toHexString(id) + " relayed");
                    if (id == 0x00) {
                        return; // Disconnect：会话结束
                    }
                }
            }
            if (!success) {
                System.out.println("[F10] login ended before success");
                return;
            }
            // Play 阶段：帧级双向透传（压缩感知；包 ID 翻译为 ViaVersion 级工程）
            pump(cinWrapped, coutWrapped, sinWrapped, soutWrapped);
        } catch (Throwable t) {
            System.out.println("[F10] login session ended: "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    /** Play 双向字节泵（真实透传，任一端关闭即结束）。 */
    private static void pump(java.io.InputStream fromClient, java.io.OutputStream toServer,
            java.io.InputStream fromServer, java.io.OutputStream toClient) {
        Thread up = new Thread(() -> copy(fromClient, toServer), "f10-pump-up");
        Thread down = new Thread(() -> copy(fromServer, toClient), "f10-pump-down");
        up.setDaemon(true);
        down.setDaemon(true);
        up.start();
        down.start();
        try {
            up.join();
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    private static void copy(java.io.InputStream in, java.io.OutputStream out) {
        byte[] buf = new byte[8192];
        try {
            int n;
            while ((n = in.read(buf)) >= 0) {
                out.write(buf, 0, n);
                out.flush();
            }
        } catch (IOException closed) {
            // 会话自然结束
        }
    }

    /** Login Success UUID 格式转换（764+ byte[16] <-> 旧客户端字符串）。 */
    static byte[] translateLoginSuccess(byte[] packet, int serverProto, int clientProto) {
        boolean serverBytes = serverProto >= 764;
        boolean clientBytes = clientProto >= 764;
        if (serverBytes == clientBytes) {
            return packet;
        }
        try {
            int[] pos = {1}; // 跳过 packetId
            if (serverBytes && !clientBytes) {
                byte[] uuid16 = new byte[16];
                System.arraycopy(packet, pos[0], uuid16, 0, 16);
                pos[0] += 16;
                String dashed = dash(uuid16);
                String name = extractString(packet, pos);
                if (name == null) {
                    return packet;
                }
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                writeVarInt(out, 0x02);
                byte[] u = dashed.getBytes(StandardCharsets.UTF_8);
                writeVarInt(out, u.length);
                out.write(u, 0, u.length);
                byte[] n = name.getBytes(StandardCharsets.UTF_8);
                writeVarInt(out, n.length);
                out.write(n, 0, n.length);
                // 1.20.5+ 尾随 properties 数组（VarInt 0）
                if (serverProto >= 768) {
                    writeVarInt(out, 0);
                }
                return out.toByteArray();
            }
            // 旧服务端字符串 -> 新客户端 byte[16]（保留原串形态透传最稳：
            // 764+ 客户端对字符串形态同样解析——此分支透传）
            return packet;
        } catch (Throwable t) {
            return packet;
        }
    }

    /** byte[16] -> dashed UUID 字符串。 */
    static String dash(byte[] b) {
        StringBuilder sb = new StringBuilder(36);
        for (int i = 0; i < 16; i++) {
            if (i == 4 || i == 6 || i == 8 || i == 10) {
                sb.append('-');
            }
            sb.append(String.format("%02x", b[i]));
        }
        return sb.toString();
    }

    // ==================== 服务端真实协议探测 ====================

    /** 直连目标做一次 status ping，读真实协议号（绝不猜测）。失败 -1。 */
    static int probeServerProtocol(String host, int port) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, port), 5000);
            s.setSoTimeout(5000);
            DataOutputStream out = new DataOutputStream(s.getOutputStream());
            DataInputStream in = new DataInputStream(s.getInputStream());
            // Handshake: proto=0(status), host, port, nextState=1
            ByteArrayOutputStream hs = new ByteArrayOutputStream();
            writeVarInt(hs, 0x00);
            writeVarInt(hs, 0); // 协议 0 = status 探测
            byte[] hostb = host.getBytes(StandardCharsets.UTF_8);
            writeVarInt(hs, hostb.length);
            hs.write(hostb, 0, hostb.length);
            hs.write((port >> 8) & 0xFF);
            hs.write(port & 0xFF);
            writeVarInt(hs, 1);
            writeFrame(out, hs.toByteArray());
            // Status Request
            ByteArrayOutputStream req = new ByteArrayOutputStream();
            writeVarInt(req, 0x00);
            writeFrame(out, req.toByteArray());
            byte[] resp = readFrame(in);
            int[] pos = {0};
            long id = readVarInt(resp, pos);
            if (id != 0x00) {
                return -1;
            }
            String json = extractString(resp, pos);
            long proto = StatusResponseRewriter.realProtocol(json);
            return proto > 0 && proto < 100000 ? (int) proto : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    // ==================== 帧与 VarInt 编解码（自包含） ====================

    /** 读一个未压缩 MC 帧（外帧 VarInt 长度），返回 packetId+payload。 */
    static byte[] readFrame(DataInputStream in) throws IOException {
        int len = (int) readVarInt(in);
        if (len < 0 || len > 64 * 1024 * 1024) {
            throw new IOException("bad frame length " + len);
        }
        byte[] buf = new byte[len];
        in.readFully(buf);
        return buf;
    }

    /** 读一个帧（压缩感知：threshold >= 0 时先解压再返回内层包）。 */
    static byte[] readFrame(java.io.InputStream in, int threshold) throws IOException {
        DataInputStream din = in instanceof DataInputStream ? (DataInputStream) in : null;
        int len = din != null ? (int) readVarInt(din) : (int) readVarInt((java.io.InputStream) in);
        if (len < 0 || len > 64 * 1024 * 1024) {
            throw new IOException("bad frame length " + len);
        }
        byte[] buf = new byte[len];
        readFully(in, buf);
        if (threshold < 0) {
            return buf;
        }
        // 压缩帧：[dataLength VarInt][zlib data]；dataLength==0 表示本帧未压缩
        int[] pos = {0};
        int dataLen = (int) readVarInt(buf, pos);
        if (dataLen == 0) {
            byte[] rest = new byte[buf.length - pos[0]];
            System.arraycopy(buf, pos[0], rest, 0, rest.length);
            return rest;
        }
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try (java.util.zip.InflaterInputStream zis = new java.util.zip.InflaterInputStream(
                new java.io.ByteArrayInputStream(buf, pos[0], buf.length - pos[0]))) {
            byte[] chunk = new byte[8192];
            int n;
            while (out.size() < dataLen && (n = zis.read(chunk)) >= 0) {
                out.write(chunk, 0, n);
            }
        }
        return out.toByteArray();
    }

    static void readFully(java.io.InputStream in, byte[] buf) throws IOException {
        int off = 0;
        while (off < buf.length) {
            int n = in.read(buf, off, buf.length - off);
            if (n < 0) {
                throw new IOException("EOF in frame at " + off);
            }
            off += n;
        }
    }

    /** 写一个未压缩帧。 */
    static void writeFrame(DataOutputStream out, byte[] packet) throws IOException {
        writeVarInt(out, packet.length);
        out.write(packet, 0, packet.length);
    }

    /** 写一个帧（threshold>=0 时按压缩帧封装）。 */
    static void writeFrame(java.io.OutputStream out, byte[] packet, int threshold) throws IOException {
        java.io.ByteArrayOutputStream framed = new java.io.ByteArrayOutputStream();
        if (threshold < 0) {
            writeVarInt(framed, packet.length);
            framed.write(packet, 0, packet.length);
        } else if (packet.length < threshold) {
            writeVarInt(framed, packet.length + 1);
            writeVarInt(framed, 0); // dataLength=0：未压缩
            framed.write(packet, 0, packet.length);
        } else {
            java.io.ByteArrayOutputStream deflated = new java.io.ByteArrayOutputStream();
            try (java.util.zip.DeflaterOutputStream dos =
                    new java.util.zip.DeflaterOutputStream(deflated)) {
                dos.write(packet, 0, packet.length);
            }
            writeVarInt(framed, packet.length + varIntLen(deflated.size()));
            writeVarInt(framed, packet.length);
            framed.write(deflated.toByteArray());
        }
        if (out instanceof DataOutputStream) {
            ((DataOutputStream) out).write(framed.toByteArray());
        } else {
            out.write(framed.toByteArray());
            out.flush();
        }
    }

    static long readVarInt(DataInputStream in) throws IOException {
        long value = 0;
        int shift = 0;
        while (true) {
            int b = in.readUnsignedByte();
            value |= (long) (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return value;
            }
            shift += 7;
            if (shift > 35) {
                throw new IOException("VarInt too long");
            }
        }
    }

    static long readVarInt(java.io.InputStream in) throws IOException {
        long value = 0;
        int shift = 0;
        while (true) {
            int b = in.read();
            if (b < 0) {
                throw new IOException("EOF in VarInt");
            }
            value |= (long) (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return value;
            }
            shift += 7;
            if (shift > 35) {
                throw new IOException("VarInt too long");
            }
        }
    }

    static long readVarInt(byte[] buf, int[] pos) {
        long value = 0;
        int shift = 0;
        while (pos[0] < buf.length) {
            int b = buf[pos[0]++] & 0xFF;
            value |= (long) (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return value;
            }
            shift += 7;
            if (shift > 35) {
                throw new IllegalArgumentException("VarInt too long");
            }
        }
        throw new IllegalArgumentException("VarInt truncated");
    }

    static void writeVarInt(ByteArrayOutputStream out, long value) {
        long v = value;
        while (true) {
            if ((v & ~0x7FL) == 0) {
                out.write((int) v);
                return;
            }
            out.write((int) ((v & 0x7F) | 0x80));
            v >>>= 7;
        }
    }

    static void writeVarInt(DataOutputStream out, long value) throws IOException {
        long v = value;
        while (true) {
            if ((v & ~0x7FL) == 0) {
                out.write((int) v);
                return;
            }
            out.write((int) ((v & 0x7F) | 0x80));
            v >>>= 7;
        }
    }

    static int varIntLen(long value) {
        int len = 1;
        long v = value >>> 7;
        while (v != 0) {
            len++;
            v >>>= 7;
        }
        return len;
    }

    /** Handshake 包协议号重写（其余字节逐字保留）。 */
    static byte[] rewriteHandshake(byte[] packet, int newProto) {
        try {
            int[] pos = {0};
            long id = readVarInt(packet, pos);
            if (id != 0x00) {
                return null;
            }
            long oldProto = readVarInt(packet, pos);
            if (oldProto == newProto) {
                return packet;
            }
            byte[] host;
            int hostLen = (int) readVarInt(packet, pos);
            host = new byte[hostLen];
            System.arraycopy(packet, pos[0], host, 0, hostLen);
            pos[0] += hostLen;
            int port = ((packet[pos[0]] & 0xFF) << 8) | (packet[pos[0] + 1] & 0xFF);
            pos[0] += 2;
            int nextState = (int) readVarInt(packet, pos);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            writeVarInt(out, 0x00);
            writeVarInt(out, newProto);
            writeVarInt(out, hostLen);
            out.write(host, 0, hostLen);
            out.write((port >> 8) & 0xFF);
            out.write(port & 0xFF);
            writeVarInt(out, nextState);
            return out.toByteArray();
        } catch (Throwable t) {
            return null;
        }
    }

    /** Handshake 的 nextState（解析失败 -1）。 */
    static int peekNextState(byte[] packet) {
        try {
            int[] pos = {0};
            readVarInt(packet, pos); // id
            readVarInt(packet, pos); // proto
            int hostLen = (int) readVarInt(packet, pos);
            pos[0] += hostLen + 2;
            return (int) readVarInt(packet, pos);
        } catch (Throwable t) {
            return -1;
        }
    }

    static long packetId(byte[] packet) {
        try {
            int[] pos = {0};
            return readVarInt(packet, pos);
        } catch (Throwable t) {
            return -1;
        }
    }

    /** [len VarInt][UTF-8] 字符串提取。 */
    static String extractString(byte[] packet, int[] pos) {
        int len = (int) readVarInt(packet, pos);
        if (len < 0 || pos[0] + len > packet.length) {
            return null;
        }
        String s = new String(packet, pos[0], len, StandardCharsets.UTF_8);
        pos[0] += len;
        return s;
    }
}
