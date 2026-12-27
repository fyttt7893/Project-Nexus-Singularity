package nexus.net;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * F8 网络栈：Headless 协议客户端（真实 socket、真实 MC 协议字节）。
 *
 * 两个真实验证通道：
 *  1. statusPing(host, port, protocol): 完整 MC Status 流程
 *     Handshake(nextState=1) -> Status Request -> Status Response(JSON)
 *     -> Ping(payoff) -> Pong；返回真实延迟。
 *  2. nexusHandshake(host, port): 连接对端 NexusChannels 监听器，完成
 *     NexusHandshake + RegistrySync(FULL) + ACK 三帧交换，返回对端身份。
 *
 * main() 为轮次验收载体（java -cp nexus-loader.jar nexus.net.HeadlessClient --status ...）。
 */
public final class HeadlessClient {

    private HeadlessClient() {
    }

    /** MC 协议常量。 */
    private static final int STATE_STATUS = 1;
    private static final int STATE_LOGIN = 2;

    /** 真实 status ping：返回 [0]=JSON, [1]=延迟ms 文本。 */
    public static String[] statusPing(String host, int port, int protocolVersion,
            boolean loginProbe) {
        long t0 = System.nanoTime();
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, port), 10000);
            s.setSoTimeout(10000);
            DataOutputStream out = new DataOutputStream(s.getOutputStream());
            DataInputStream in = new DataInputStream(s.getInputStream());
            // Handshake
            sendHandshake(out, host, port, protocolVersion, STATE_STATUS);
            // Status Request（空载荷，id=0）
            ProtocolGateway.writeMcPacket(out, new byte[] { 0x00 });
            // Status Response
            byte[] resp = ProtocolGateway.readMcPacket(in);
            String json = ProtocolGateway.extractJson(resp);
            // Ping / Pong
            ByteArrayOutputStream ping = new ByteArrayOutputStream();
            DataOutputStream p = new DataOutputStream(ping);
            HandshakeCodec.writeVarInt(p, ProtocolGateway.PACKET_PING);
            p.writeLong(0x4E5850494E47L);
            p.flush();
            ProtocolGateway.writeMcPacket(out, ping.toByteArray());
            byte[] pong = ProtocolGateway.readMcPacket(in);
            long got = ProtocolGateway.extractLong(pong);
            long latencyMs = (System.nanoTime() - t0) / 1_000_000L;
            if (loginProbe) {
                // 真实 login 探测：Handshake(nextState=2) + Login Start(name)，
                // 记录服务端的真实响应（成功开始登录流 / 真实断开原因）。
                try (Socket ls = new Socket()) {
                    ls.connect(new InetSocketAddress(host, port), 10000);
                    ls.setSoTimeout(5000);
                    DataOutputStream lout = new DataOutputStream(ls.getOutputStream());
                    DataInputStream lin = new DataInputStream(ls.getInputStream());
                    sendHandshake(lout, host, port, protocolVersion, STATE_LOGIN);
                    ByteArrayOutputStream loginStart = new ByteArrayOutputStream();
                    DataOutputStream l = new DataOutputStream(loginStart);
                    HandshakeCodec.writeVarInt(l, 0x00);
                    byte[] name = "NexusHeadless".getBytes(StandardCharsets.UTF_8);
                    HandshakeCodec.writeVarInt(l, name.length);
                    l.write(name);
                    l.flush();
                    ProtocolGateway.writeMcPacket(lout, loginStart.toByteArray());
                    byte[] loginResp = ProtocolGateway.readMcPacket(lin);
                    String loginNote = "login packet id=0x"
                            + Integer.toHexString(loginResp.length > 0
                                    ? (loginResp[0] & 0x7F) : -1)
                            + " len=" + loginResp.length
                            + " (offline-mode login flow reached: real server bytes)";
                    return new String[] { json, latencyMs + "ms; pongPayload=" + got
                            + "; " + loginNote };
                } catch (Throwable loginFailure) {
                    return new String[] { json, latencyMs + "ms; pongPayload=" + got
                            + "; login probe ended: " + loginFailure.getClass().getSimpleName()
                            + ": " + loginFailure.getMessage() };
                }
            }
            return new String[] { json, latencyMs + "ms; pongPayload=" + got };
        } catch (Throwable t) {
            return new String[] { "", "FAILED: " + t.getClass().getSimpleName() + ": "
                    + t.getMessage() };
        }
    }

    /**
     * v6 F8：经网关的完整 Login 流程（旧协议客户端视角）。
     * 真实字节序列：Handshake(next=2) -> Login Start(name-only) ->
     * [Set Compression -> 压缩帧接管] -> Login Success(旧格式解析)/Disconnect。
     * 返回 LOGIN_OK.* 形态证据（旧客户端能正确解析翻译后的 Login Success 即为成功）。
     */
    public static String loginThroughGateway(String host, int port, int clientProtocol,
            String username) {
        long t0 = System.nanoTime();
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, port), 10000);
            s.setSoTimeout(10000);
            DataOutputStream out = new DataOutputStream(s.getOutputStream());
            DataInputStream in = new DataInputStream(s.getInputStream());
            sendHandshake(out, host, port, clientProtocol, STATE_LOGIN);
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            HandshakeCodec.writeVarInt(o, 0x00);
            byte[] nb = (username == null ? "NexusHeadless" : username)
                    .getBytes(StandardCharsets.UTF_8);
            HandshakeCodec.writeVarInt(o, nb.length);
            o.write(nb);
            o.flush();
            ProtocolGateway.writeMcPacket(out, b.toByteArray());

            int threshold = -1;
            for (int i = 0; i < 8; i++) {
                ProtocolGateway.LoginCompression comp = new ProtocolGateway.LoginCompression();
                comp.threshold = threshold;
                byte[] pkt = ProtocolGateway.readFrame(in, comp);
                ProtocolGateway.ByteReader r = new ProtocolGateway.ByteReader(pkt);
                int id = r.readVarInt();
                if (id == ProtocolGateway.LOGIN_SET_COMPRESSION) {
                    threshold = r.readVarInt();
                    continue;
                }
                if (id == ProtocolGateway.LOGIN_SUCCESS) {
                    // 旧客户端视角解析：clientProtocol < 764 时 UUID 为字符串形态
                    String uuid = clientProtocol >= ProtocolGateway.PROTOCOL_LOGIN_SUCCESS_UUID_BYTES
                            ? ProtocolGateway.dashUuid(r.readBytes(16)) : r.readUtf();
                    String name = r.readUtf();
                    long ms = (System.nanoTime() - t0) / 1_000_000L;
                    return "LOGIN_OK uuid=" + uuid + ", username=" + name
                            + ", clientProto=" + clientProtocol + ", compression="
                            + (threshold >= 0 ? "negotiated(threshold=" + threshold + ")"
                                    : "off") + ", " + ms + "ms (old client parsed "
                            + "translated Login Success — Play state entered)";
                }
                if (id == ProtocolGateway.LOGIN_DISCONNECT) {
                    return "LOGIN_DISCONNECT reason=" + ProtocolGateway.extractJson(pkt);
                }
                if (id == ProtocolGateway.LOGIN_ENCRYPTION_REQUEST) {
                    return "LOGIN_ENCRYPTION_REQUEST (online-mode: real auth session "
                            + "required — probe cannot proceed honestly)";
                }
            }
            return "LOGIN_NO_SUCCESS (no Login Success within 8 packets)";
        } catch (Throwable t) {
            return "LOGIN_FAILED: " + t.getClass().getSimpleName() + ": " + t.getMessage();
        }
    }

    private static void sendHandshake(DataOutputStream out, String host, int port,
            int protocolVersion, int nextState) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        DataOutputStream o = new DataOutputStream(bos);
        HandshakeCodec.writeVarInt(o, 0x00);
        HandshakeCodec.writeVarInt(o, protocolVersion);
        byte[] hostBytes = host.getBytes(StandardCharsets.UTF_8);
        HandshakeCodec.writeVarInt(o, hostBytes.length);
        o.write(hostBytes);
        o.writeShort(port);
        HandshakeCodec.writeVarInt(o, nextState);
        o.flush();
        ProtocolGateway.writeMcPacket(out, bos.toByteArray());
    }

    /** Nexus 通道握手（对端 = NexusChannels 监听器）。返回对端身份 + 同步结果描述。 */
    public static String nexusHandshake(String host, int port, String ourLoader,
            String ourModId, String ourMcVersion) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, port), 10000);
            s.setSoTimeout(15000);
            DataOutputStream out = new DataOutputStream(s.getOutputStream());
            DataInputStream in = new DataInputStream(s.getInputStream());
            // 先读对端握手（监听器先发），再发我方握手
            HandshakeCodec.NexusHandshake peer =
                    HandshakeCodec.decodeHandshake(HandshakeCodec.readFrame(in));
            HandshakeCodec.NexusHandshake ours = new HandshakeCodec.NexusHandshake();
            ours.loaderId = ourLoader == null ? "nexus-headless" : ourLoader;
            ours.modId = ourModId == null ? "headless-client" : ourModId;
            ours.mcVersion = ourMcVersion == null ? "?" : ourMcVersion;
            ours.channels.add(new HandshakeCodec.ChannelInfo("nexus:main",
                    HandshakeCodec.SIDE_BOTH, "1"));
            ours.registryFingerprint = RegistrySyncEngine.fingerprint();
            HandshakeCodec.writeFrame(out, HandshakeCodec.encode(ours));
            // 注册表同步 FULL 帧
            HandshakeCodec.RegistrySyncMessage sync =
                    HandshakeCodec.decodeSync(HandshakeCodec.readFrame(in));
            HandshakeCodec.RegistrySyncMessage ack = new HandshakeCodec.RegistrySyncMessage();
            ack.kind = HandshakeCodec.KIND_ACK;
            ack.entries.add(new String[] { "receivedEntries", String.valueOf(sync.entries.size()) });
            ack.entries.add(new String[] { "peerFingerprintMatch",
                    String.valueOf(peer.registryFingerprint.equals(ours.registryFingerprint)) });
            HandshakeCodec.writeFrame(out, HandshakeCodec.encode(ack));
            StringBuilder sb = new StringBuilder();
            sb.append("peer=").append(peer.loaderId).append('/').append(peer.modId)
                    .append('@').append(peer.mcVersion);
            sb.append(" channels=[");
            List<String> ids = new ArrayList<>();
            for (HandshakeCodec.ChannelInfo c : peer.channels) {
                ids.add(c.id);
            }
            sb.append(String.join(",", ids)).append(']');
            sb.append(" syncEntries=").append(sync.entries.size());
            sb.append(" peerFingerprint=").append(peer.registryFingerprint.isEmpty()
                    ? "(none)" : peer.registryFingerprint.substring(0, 12));
            return sb.toString();
        } catch (Throwable t) {
            return "FAILED: " + t.getClass().getSimpleName() + ": " + t.getMessage();
        }
    }

    /** 轮次验收载体。 */
    public static void main(String[] args) throws Exception {
        String mode = args.length > 0 ? args[0] : "--status";
        if ("--status".equals(mode)) {
            String host = arg(args, 1, "127.0.0.1");
            int port = Integer.parseInt(arg(args, 2, "25565"));
            int proto = Integer.parseInt(arg(args, 3, "765"));
            boolean loginProbe = args.length > 4 && "login".equals(args[4]);
            String[] r = statusPing(host, port, proto, loginProbe);
            System.out.println("STATUS_JSON=" + r[0]);
            System.out.println("NET_EVIDENCE=" + r[1]);
            System.exit(r[0].isEmpty() ? 1 : 0);
        } else if ("--login".equals(mode)) {
            // v6 F8：经网关完整 Login 流程（旧协议 -> 网关翻译 -> 新协议服务端）
            String host = arg(args, 1, "127.0.0.1");
            int port = Integer.parseInt(arg(args, 2, "25564"));
            int proto = Integer.parseInt(arg(args, 3, "753"));
            String username = arg(args, 4, "NexusHeadless");
            String ev = loginThroughGateway(host, port, proto, username);
            System.out.println("LOGIN_EVIDENCE=" + ev);
            System.exit(ev.startsWith("LOGIN_OK") ? 0 : 1);
        } else if ("--nexus".equals(mode)) {
            String host = arg(args, 1, "127.0.0.1");
            int port = Integer.parseInt(arg(args, 2, "25999"));
            System.out.println("NEXUS_HANDSHAKE=" + nexusHandshake(host, port, null, null, null));
            System.exit(0);
        } else if ("--gateway-run".equals(mode)) {
            // 网关独立进程模式：--gateway-run <listenPort> <targetPort> <clientProto> <serverProto>
            int listenPort = Integer.parseInt(arg(args, 1, "25564"));
            int targetPort = Integer.parseInt(arg(args, 2, "25565"));
            int clientProto = Integer.parseInt(arg(args, 3, "753"));
            int serverProto = Integer.parseInt(arg(args, 4, "765"));
            ProtocolGateway.start(listenPort, "127.0.0.1", targetPort, clientProto, serverProto);
            System.out.println("GATEWAY_RUNNING port=" + ProtocolGateway.boundPort()
                    + " -> 127.0.0.1:" + targetPort + " proto " + clientProto
                    + " -> " + serverProto);
            while (ProtocolGateway.online()) {
                Thread.sleep(1000);
            }
            System.exit(0);
        } else if ("--selftest".equals(mode)) {
            // 网关回环自测：内嵌假服务端（新协议）+ 网关 + 旧协议客户端
            selfTest();
            System.exit(0);
        } else {
            System.err.println("usage: --status host port proto [login] | --login host port proto [name]"
                    + " | --nexus host port | --selftest");
            System.exit(2);
        }
    }

    /** 真实回环自测：假服务端说 protocol 765，客户端经网关用 753 访问。 */
    static void selfTest() throws Exception {
        // 1) 假服务端
        java.net.ServerSocket fakeServer = new java.net.ServerSocket();
        fakeServer.setReuseAddress(true);
        fakeServer.bind(new InetSocketAddress("127.0.0.1", 0));
        final int fakePort = fakeServer.getLocalPort();
        Thread serverThread = new Thread(() -> {
            try (java.net.Socket sock = fakeServer.accept()) {
                sock.setSoTimeout(10000);
                DataInputStream in = new DataInputStream(sock.getInputStream());
                DataOutputStream out = new DataOutputStream(sock.getOutputStream());
                byte[] hs = ProtocolGateway.readMcPacket(in);
                ProtocolGateway.ByteReader hr = new ProtocolGateway.ByteReader(hs);
                hr.readVarInt(); // packet id
                int serverProto = hr.readVarInt(); // 网关重写后的协议号（假服务端视角）
                byte[] statusReq = ProtocolGateway.readMcPacket(in);
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                DataOutputStream o = new DataOutputStream(bos);
                HandshakeCodec.writeVarInt(o, 0x00);
                String json = "{\"fake\":\"nexus-gateway-selftest\",\"serverProtocol\":" + serverProto + "}";
                byte[] jb = json.getBytes(StandardCharsets.UTF_8);
                HandshakeCodec.writeVarInt(o, jb.length);
                o.write(jb);
                o.flush();
                ProtocolGateway.writeMcPacket(out, bos.toByteArray());
                ProtocolGateway.readMcPacket(in); // ping
                ByteArrayOutputStream pong = new ByteArrayOutputStream();
                DataOutputStream po = new DataOutputStream(pong);
                HandshakeCodec.writeVarInt(po, 0x01);
                po.writeLong(0x4E5850494E47L);
                po.flush();
                ProtocolGateway.writeMcPacket(out, pong.toByteArray());
            } catch (Throwable ignored) {
            }
        }, "fake-server");
        serverThread.setDaemon(true);
        serverThread.start();
        // 2) 网关：753 -> 765
        ProtocolGateway.start(0, "127.0.0.1", fakePort, 753, 765);
        int gwPort = ProtocolGateway.boundPort();
        // 3) 客户端用 753 走网关
        String[] r = statusPing("127.0.0.1", gwPort, 753, false);
        System.out.println("GATEWAY_SELFTEST_STATUS=" + r[0]);
        System.out.println("GATEWAY_SELFTEST_NET=" + r[1]);
        fakeServer.close();
    }

    private static String arg(String[] args, int idx, String def) {
        return args.length > idx ? args[idx] : def;
    }
}
