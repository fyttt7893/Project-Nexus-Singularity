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
 *   - Login 阶段全量翻译（v6 F8 扩展，ViaVersion 参考式实现）：
 *     Login Start (C->S 0x00) 透传（旧式 name-only 形态对 1.20.2+ 服务端合法）；
 *     Set Compression (S->C 0x03) 阈值协商 + 双向压缩帧接管（zlib 解压/重帧）；
 *     Login Success (S->C 0x02) 格式转换（1.20.2+/764+ 的 UUID byte[16] 形态
 *     -> 旧客户端的 UUID 字符串形态，含 dashed 还原）；
 *     Disconnect (S->C 0x00) / Encryption Request (S->C 0x01) 透传。
 *   - Login 成功后进入 Play 阶段：帧级双向透传（压缩感知，包 ID 不翻译 ——
 *     Play 阶段全量翻译是 ViaVersion 级大型工程，此处如实标注不伪造）。
 */
public final class ProtocolGateway {

    public static final int PACKET_HANDSHAKE = 0x00;
    public static final int PACKET_STATUS = 0x00;
    public static final int PACKET_PING = 0x01;

    private static volatile ServerSocket listener;
    private static volatile int boundPort = -1;
    private static final AtomicInteger SESSIONS = new AtomicInteger();
    private static final AtomicInteger TRANSLATED_HANDSHAKES = new AtomicInteger();
    /** v6 F8：Login 阶段翻译成功计数（Login Success 送达旧客户端）。 */
    private static final AtomicInteger LOGIN_TRANSLATED = new AtomicInteger();

    /** Login 阶段包 ID（两代一致：0x00 Disconnect/LoginStart、0x01 Encryption、0x02 Success、0x03 SetCompression）。 */
    public static final int LOGIN_DISCONNECT = 0x00;
    public static final int LOGIN_ENCRYPTION_REQUEST = 0x01;
    public static final int LOGIN_SUCCESS = 0x02;
    public static final int LOGIN_SET_COMPRESSION = 0x03;
    /** 1.20.2 (764) 起 Login Success 的 UUID 由字符串改为 byte[16]。 */
    public static final int PROTOCOL_LOGIN_SUCCESS_UUID_BYTES = 764;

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
                // R4-13 修复：port=0（OS 随机端口）时 getLocalPort() 才是真实绑定端口；
                // 旧实现记 requested port，HeadlessClient --selftest 因此拿到 0 连不上。
                boundPort = ss.getLocalPort();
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

    /** v6 F8：Login 阶段翻译成功计数（报告证据面）。 */
    public static int loginsTranslated() {
        return LOGIN_TRANSLATED.get();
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

            // 1) 客户端握手包：读出并重写协议号后转发（nextState 决定后续翻译路径）
            byte[] hs = readMcPacket(cin);
            int nextState = peekHandshakeNextState(hs);
            byte[] rewritten = rewriteHandshakeProtocol(hs, serverProtocol);
            if (rewritten == null) {
                NexusLogger.warn("ProtocolGateway: first packet from client is not a "
                        + "Handshake, dropping session");
                return;
            }
            writeMcPacket(sout, rewritten);
            TRANSLATED_HANDSHAKES.incrementAndGet();
            NexusLogger.info("ProtocolGateway: handshake translated protocol "
                    + clientProtocol + " -> " + serverProtocol + " (nextState="
                    + nextState + ", " + hs.length + "B -> " + rewritten.length + "B)");

            if (nextState == 2) {
                // v6 F8：Login 阶段全量翻译路径（Set Compression 帧协商 + Login Success 格式转换）
                translateLoginSession(c, server, cin, cout, sin, sout,
                        clientProtocol, serverProtocol);
                return;
            }

            // 2) Status Request（客户端 -> 服务端）
            byte[] statusReq = readMcPacket(cin);
            writeMcPacket(sout, statusReq);
            // 3) Status Response（服务端 -> 客户端，真实 JSON MOTD）
            //    v8 F10：启用伪装时经 ProtocolSpoofingHandler 改写 version.name/protocol
            //    （MOTD/players/favicon 原样透传），未启用零开销直通
            byte[] statusResp = readMcPacket(sin);
            byte[] statusToClient =
                    ProtocolSpoofingHandler.rewriteStatusForClient(statusResp, clientProtocol);
            writeMcPacket(cout, statusToClient);
            String json = extractJson(statusToClient);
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

    // ==================== v6 F8: Login 阶段翻译 ====================

    /** Login 会话压缩状态（服务端 Set Compression 后双方同步阈值；包内共享给 HeadlessClient --login）。 */
    static final class LoginCompression {
        volatile int threshold = -1;

        boolean enabled() {
            return threshold >= 0;
        }
    }

    /**
     * Login 阶段全量翻译会话（v6 F8）。
     *
     * 流程（真实字节级）：
     *   C->S Login Start(0x00) 透传（旧式 name-only 对 764+ 服务端合法）
     *   S->C Set Compression(0x03)：读阈值 -> 透传给客户端 -> 双方后续帧为压缩帧
     *   S->C Login Success(0x02)：764+ UUID byte[16] -> 旧客户端 UUID 字符串转换
     *   S->C Disconnect(0x00)/Encryption Request(0x01)：透传（online-mode 不伪造成功）
     *   Login Success 后：Play 阶段帧级双向透传（压缩感知、包 ID 不翻译——如实标注）
     */
    private static void translateLoginSession(Socket c, Socket server,
            DataInputStream cin, DataOutputStream cout,
            DataInputStream sin, DataOutputStream sout,
            int clientProtocol, int serverProtocol) {
        try {
            LoginCompression comp = new LoginCompression();
            // 1) Login Start（客户端 -> 服务端）：透传
            byte[] loginStart = readFrame(cin, comp);
            writeFrame(sout, loginStart, comp);
            NexusLogger.result("NEXUS-GATEWAY-LOGIN LoginStart forwarded ("
                    + loginStart.length + "B, client proto " + clientProtocol
                    + " -> server proto " + serverProtocol + ")");

            // 2) 服务端 Login 响应序列（至 Login Success / Disconnect / 超时）
            boolean success = false;
            for (int i = 0; i < 8 && !success; i++) {
                byte[] serverPacket = readFrame(sin, comp);
                ByteReader r = new ByteReader(serverPacket);
                int packetId = r.readVarInt();
                switch (packetId) {
                    case LOGIN_SET_COMPRESSION: {
                        comp.threshold = r.readVarInt();
                        // 透传（旧客户端同样理解 Set Compression；此后网关接管压缩帧）
                        writeFrame(cout, serverPacket, comp);
                        NexusLogger.result("NEXUS-GATEWAY-LOGIN SetCompression relayed "
                                + "(threshold=" + comp.threshold + ", zlib framing engaged)");
                        break;
                    }
                    case LOGIN_SUCCESS: {
                        byte[] translated = translateLoginSuccess(serverPacket,
                                clientProtocol, serverProtocol);
                        writeFrame(cout, translated, comp);
                        LOGIN_TRANSLATED.incrementAndGet();
                        success = true;
                        String identity = extractLoginIdentity(translated, clientProtocol);
                        NexusLogger.result("NEXUS-GATEWAY-LOGIN LoginSuccess translated "
                                + "(proto " + serverProtocol + " -> " + clientProtocol
                                + ", UUID format "
                                + (serverProtocol >= PROTOCOL_LOGIN_SUCCESS_UUID_BYTES
                                        ? "bytes16->string" : "passthrough")
                                + (identity.isEmpty() ? "" : ", " + identity)
                                + ") — old client now enters Play state");
                        break;
                    }
                    case LOGIN_DISCONNECT: {
                        writeFrame(cout, serverPacket, comp);
                        String reason = extractJson(serverPacket);
                        NexusLogger.result("NEXUS-GATEWAY-LOGIN Disconnect relayed (real "
                                + "server reason: "
                                + (reason.length() > 160 ? reason.substring(0, 160) : reason)
                                + ")");
                        return;
                    }
                    case LOGIN_ENCRYPTION_REQUEST: {
                        writeFrame(cout, serverPacket, comp);
                        NexusLogger.result("NEXUS-GATEWAY-LOGIN EncryptionRequest relayed "
                                + "(online-mode host: client without real auth session will "
                                + "fail here — no success is faked)");
                        break;
                    }
                    default: {
                        writeFrame(cout, serverPacket, comp);
                        NexusLogger.info("NEXUS-GATEWAY-LOGIN unknown login packet id=0x"
                                + Integer.toHexString(packetId) + " relayed ("
                                + serverPacket.length + "B)");
                        break;
                    }
                }
            }
            if (!success) {
                NexusLogger.warn("NEXUS-GATEWAY-LOGIN session ended before Login Success");
                return;
            }
            // 3) Play 阶段：帧级双向透传（压缩感知）。包 ID 翻译为 ViaVersion 级
            // 大型工程——此处不伪造，透传字节保真实（连接由任一端自然关闭）。
            pumpBidirectional(c, server, cin, cout, sin, sout, comp);
        } catch (Throwable t) {
            NexusLogger.warn("NEXUS-GATEWAY-LOGIN session ended: "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    /** Login Success 格式转换：764+ UUID byte[16] + name -> 旧客户端 UUID 字符串 + name。 */
    static byte[] translateLoginSuccess(byte[] serverPacket, int clientProtocol,
            int serverProtocol) {
        boolean serverBytes = serverProtocol >= PROTOCOL_LOGIN_SUCCESS_UUID_BYTES;
        boolean clientBytes = clientProtocol >= PROTOCOL_LOGIN_SUCCESS_UUID_BYTES;
        if (serverBytes == clientBytes) {
            return serverPacket; // 两代同形态：透传
        }
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bos);
        try {
            ByteReader r = new ByteReader(serverPacket);
            int packetId = r.readVarInt();
            HandshakeCodec.writeVarInt(out, packetId);
            if (serverBytes) {
                // byte[16] -> 带连字符 UUID 字符串
                byte[] uuid = r.readBytes(16);
                String name = r.readUtf();
                String uuidStr = dashUuid(uuid);
                byte[] nameBytes = name.getBytes(StandardCharsets.UTF_8);
                if (clientBytes) {
                    out.write(uuid);
                    HandshakeCodec.writeVarInt(out, nameBytes.length);
                    out.write(nameBytes);
                } else {
                    byte[] uuidBytes = uuidStr.getBytes(StandardCharsets.UTF_8);
                    HandshakeCodec.writeVarInt(out, uuidBytes.length);
                    out.write(uuidBytes);
                    HandshakeCodec.writeVarInt(out, nameBytes.length);
                    out.write(nameBytes);
                }
            } else {
                // 字符串 -> byte[16]（未来方向转换：新客户端对旧服务端）
                String uuidStr = r.readUtf();
                String name = r.readUtf();
                byte[] uuid = undashUuid(uuidStr);
                byte[] nameBytes = name.getBytes(StandardCharsets.UTF_8);
                out.write(uuid);
                HandshakeCodec.writeVarInt(out, nameBytes.length);
                out.write(nameBytes);
            }
            out.flush();
            return bos.toByteArray();
        } catch (Exception e) {
            NexusLogger.warn("NEXUS-GATEWAY-LOGIN LoginSuccess translation failed ("
                    + e + "), relaying original bytes");
            return serverPacket;
        }
    }

    /** 从（已翻译为客户端形态的）Login Success 提取身份证据串。 */
    static String extractLoginIdentity(byte[] packet, int clientProtocol) {
        try {
            ByteReader r = new ByteReader(packet);
            r.readVarInt();
            String uuid = clientProtocol >= PROTOCOL_LOGIN_SUCCESS_UUID_BYTES
                    ? dashUuid(r.readBytes(16)) : r.readUtf();
            String name = r.readUtf();
            return "uuid=" + uuid + ", username=" + name;
        } catch (Exception e) {
            return "";
        }
    }

    /** Play 阶段帧级双向泵（压缩感知透传；任一端关闭即结束）。 */
    private static void pumpBidirectional(Socket c, Socket server,
            DataInputStream cin, DataOutputStream cout,
            DataInputStream sin, DataOutputStream sout, LoginCompression comp) {
        long clientBytes = 0;
        long serverBytes = 0;
        NexusLogger.info("NEXUS-GATEWAY-PLAY passthrough engaged (frame-level, "
                + "packet IDs untranslated — full Play translation is ViaVersion-scale "
                + "engineering, honestly out of scope here)");
        try {
            c.setSoTimeout(12000);
            server.setSoTimeout(12000);
            while (!c.isClosed() && !server.isClosed()) {
                if (cin.available() > 0) {
                    byte[] up = readFrame(cin, comp);
                    writeFrame(sout, up, comp);
                    clientBytes += up.length;
                }
                if (sin.available() > 0) {
                    byte[] down = readFrame(sin, comp);
                    writeFrame(cout, down, comp);
                    serverBytes += down.length;
                }
                if (cin.available() == 0 && sin.available() == 0) {
                    Thread.sleep(25);
                }
            }
        } catch (Throwable ended) {
            // 任一端断开：正常结束
        }
        NexusLogger.result("NEXUS-GATEWAY-PLAY session closed (client->server "
                + clientBytes + "B, server->client " + serverBytes + "B relayed)");
    }

    /** 读一帧（感知压缩：threshold>=0 时 data-length+    zlib 解压）。R4-13：帧长上限防护。 */
    static byte[] readFrame(DataInputStream in, LoginCompression comp) throws IOException {
        int len = HandshakeCodec.readVarInt(in);
        if (len < 0 || len > HandshakeCodec.MAX_FRAME_BYTES) {
            throw new IOException("bad frame length " + len);
        }
        byte[] frame = new byte[len];
        in.readFully(frame);
        if (comp == null || !comp.enabled()) {
            return frame;
        }
        ByteReader r = new ByteReader(frame);
        int dataLen = r.readVarInt();
        byte[] payload = r.remaining();
        if (dataLen == 0) {
            return payload; // 未压缩帧（小于阈值）
        }
        java.util.zip.Inflater inflater = new java.util.zip.Inflater();
        inflater.setInput(payload);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        try {
            while (!inflater.finished() && out.size() < 64 * 1024 * 1024) {
                int n;
                try {
                    n = inflater.inflate(buf);
                } catch (java.util.zip.DataFormatException bad) {
                    throw new IOException("bad zlib frame", bad);
                }
                if (n == 0 && inflater.needsInput()) {
                    break;
                }
                out.write(buf, 0, n);
            }
        } finally {
            inflater.end();
        }
        return out.toByteArray();
    }

    /** 写一帧（感知压缩：payload>=threshold 时 zlib 压缩，否则 data-length=0 形态）。 */
    static void writeFrame(DataOutputStream out, byte[] payload, LoginCompression comp)
            throws IOException {
        if (comp == null || !comp.enabled()) {
            HandshakeCodec.writeVarInt(out, payload.length);
            out.write(payload);
            out.flush();
            return;
        }
        boolean compress = payload.length >= comp.threshold;
        byte[] body;
        ByteArrayOutputStream lenBuf = new ByteArrayOutputStream();
        HandshakeCodec.writeVarInt(new DataOutputStream(lenBuf),
                compress ? payload.length : 0);
        byte[] prefix = lenBuf.toByteArray();
        if (compress) {
            java.util.zip.Deflater deflater = new java.util.zip.Deflater();
            deflater.setInput(payload);
            deflater.finish();
            ByteArrayOutputStream z = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            while (!deflater.finished()) {
                int n = deflater.deflate(buf);
                z.write(buf, 0, n);
            }
            deflater.end();
            body = z.toByteArray();
        } else {
            body = payload;
        }
        int total = prefix.length + body.length;
        HandshakeCodec.writeVarInt(out, total);
        out.write(prefix);
        out.write(body);
        out.flush();
    }

    /** byte[16] -> "xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx"。 */
    static String dashUuid(byte[] raw) {
        StringBuilder sb = new StringBuilder(36);
        for (int i = 0; i < 16; i++) {
            if (i == 4 || i == 6 || i == 8 || i == 10) {
                sb.append('-');
            }
            sb.append(String.format("%02x", raw[i] & 0xFF));
        }
        return sb.toString();
    }

    /** "xxxxxxxx-xxxx-..." -> byte[16]（非严格容错：去连字符按 hex 解析）。 */
    static byte[] undashUuid(String uuid) {
        String hex = uuid.replace("-", "").trim();
        if (hex.length() != 32) {
            throw new IllegalArgumentException("bad uuid: " + uuid);
        }
        byte[] out = new byte[16];
        for (int i = 0; i < 16; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    /** 握手包 nextState 解析（不重写，仅读）。 */
    static int peekHandshakeNextState(byte[] packet) {
        try {
            ByteReader r = new ByteReader(packet);
            if (r.readVarInt() != PACKET_HANDSHAKE) {
                return 1;
            }
            r.readVarInt(); // protocol
            r.readUtf();    // host
            r.readUShort(); // port
            return r.readVarInt();
        } catch (Exception e) {
            return 1;
        }
    }

    /** MC 帧读取：varint(length) + payload。R4-13：帧长上限防护（对齐 vanilla 8 MiB 上限）。 */
    public static byte[] readMcPacket(DataInputStream in) throws IOException {
        int len = HandshakeCodec.readVarInt(in);
        if (len < 0 || len > HandshakeCodec.MAX_FRAME_BYTES) {
            throw new IOException("bad frame length " + len);
        }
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

        /** v6 F8：读固定长度字节（Login Success UUID byte[16] 解析用）。 */
        public byte[] readBytes(int n) throws IOException {
            if (pos + n > buf.length) {
                throw new IOException("bytes underflow: need " + n + " have "
                        + (buf.length - pos));
            }
            byte[] out = new byte[n];
            System.arraycopy(buf, pos, out, 0, n);
            pos += n;
            return out;
        }

        /** v6 F8：剩余全部字节（压缩帧 payload 提取用）。 */
        public byte[] remaining() {
            int n = buf.length - pos;
            byte[] out = new byte[n];
            System.arraycopy(buf, pos, out, 0, n);
            pos = buf.length;
            return out;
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
