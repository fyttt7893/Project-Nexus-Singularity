package nexus.net;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * F8 网络栈：Nexus 握手与注册表同步消息的二进制编解码器。
 *
 * 线格式（真实 TCP 字节流，Minecraft VarInt 风格变长整数）：
 *
 *  NexusHandshake:
 *    int32  magic = 0x4E584853 ('NXHS')
 *    byte   protocolVersion = 1
 *    varint loaderIdLen + utf8   (nexus-fabric / nexus-forge / nexus-headless ...)
 *    varint modIdLen + utf8
 *    varint mcVersionLen + utf8
 *    varint channelCount
 *      每通道: varint idLen + utf8, byte side(1=client 2=server 3=both),
 *              varint protoLen + utf8
 *    varint fingerprintLen + utf8 (注册表指纹 sha256 hex; 空 = 尚未计算)
 *
 *  RegistrySyncMessage:
 *    byte   kind (1=FULL, 2=DIFF, 3=ACK)
 *    varint entryCount
 *      每条: varint keyLen + utf8, varint valueLen + utf8
 */
public final class HandshakeCodec {

    public static final int MAGIC = 0x4E584853;
    public static final byte PROTOCOL_VERSION = 1;

    /**
     * R4-13 强化：帧长度上限（8 MiB）。真实 FULL 同步 ≤2048 条远小于此；
     * 防止恶意/损坏的 varint 帧头触发超大数组分配（原实现会按 len 直接 new byte[len]）。
     */
    public static final int MAX_FRAME_BYTES = 8 * 1024 * 1024;

    /** 单个字符串字段上限（1 MiB）：readUtf 的 varint 长度同源防护。 */
    public static final int MAX_STRING_BYTES = 1024 * 1024;

    public static final byte SIDE_CLIENT = 1;
    public static final byte SIDE_SERVER = 2;
    public static final byte SIDE_BOTH = 3;

    public static final byte KIND_FULL = 1;
    public static final byte KIND_DIFF = 2;
    public static final byte KIND_ACK = 3;

    /** 网络通道声明。 */
    public static final class ChannelInfo {
        public final String id;
        public final byte side;
        public final String protocolVersion;

        public ChannelInfo(String id, byte side, String protocolVersion) {
            this.id = id;
            this.side = side;
            this.protocolVersion = protocolVersion;
        }
    }

    /** Nexus 握手载荷。 */
    public static final class NexusHandshake {
        public String loaderId = "";
        public String modId = "";
        public String mcVersion = "";
        public List<ChannelInfo> channels = new ArrayList<>();
        public String registryFingerprint = "";
    }

    /** 注册表同步消息。 */
    public static final class RegistrySyncMessage {
        public byte kind;
        public List<String[]> entries = new ArrayList<>();
    }

    private HandshakeCodec() {
    }

    // ---------- VarInt（Minecraft 协议风格） ----------

    public static void writeVarInt(DataOutputStream out, int value) throws IOException {
        while (true) {
            if ((value & ~0x7F) == 0) {
                out.writeByte(value);
                return;
            }
            out.writeByte((value & 0x7F) | 0x80);
            value >>>= 7;
        }
    }

    public static int readVarInt(DataInputStream in) throws IOException {
        int value = 0;
        int position = 0;
        byte current;
        while (true) {
            current = in.readByte();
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

    private static void writeUtf(DataOutputStream out, String s) throws IOException {
        writeVarInt(out, s.getBytes(StandardCharsets.UTF_8).length);
        out.write(s.getBytes(StandardCharsets.UTF_8));
    }

    private static String readUtf(DataInputStream in) throws IOException {
        int len = readVarInt(in);
        if (len < 0 || len > MAX_STRING_BYTES) {
            throw new IOException("string too long: " + len);
        }
        byte[] buf = new byte[len];
        in.readFully(buf);
        return new String(buf, StandardCharsets.UTF_8);
    }

    // ---------- NexusHandshake ----------

    public static byte[] encode(NexusHandshake hs) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bos);
        out.writeInt(MAGIC);
        out.writeByte(PROTOCOL_VERSION);
        writeUtf(out, hs.loaderId);
        writeUtf(out, hs.modId);
        writeUtf(out, hs.mcVersion);
        writeVarInt(out, hs.channels.size());
        for (ChannelInfo ch : hs.channels) {
            writeUtf(out, ch.id);
            out.writeByte(ch.side);
            writeUtf(out, ch.protocolVersion);
        }
        writeUtf(out, hs.registryFingerprint);
        out.flush();
        return bos.toByteArray();
    }

    public static NexusHandshake decodeHandshake(byte[] bytes) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
        NexusHandshake hs = new NexusHandshake();
        int magic = in.readInt();
        if (magic != MAGIC) {
            throw new IOException("bad magic 0x" + Integer.toHexString(magic));
        }
        byte ver = in.readByte();
        if (ver != PROTOCOL_VERSION) {
            throw new IOException("unsupported handshake protocol " + ver);
        }
        hs.loaderId = readUtf(in);
        hs.modId = readUtf(in);
        hs.mcVersion = readUtf(in);
        int count = readVarInt(in);
        for (int i = 0; i < count; i++) {
            String id = readUtf(in);
            byte side = in.readByte();
            String proto = readUtf(in);
            hs.channels.add(new ChannelInfo(id, side, proto));
        }
        hs.registryFingerprint = readUtf(in);
        return hs;
    }

    // ---------- RegistrySyncMessage ----------

    public static byte[] encode(RegistrySyncMessage msg) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bos);
        out.writeByte(msg.kind);
        writeVarInt(out, msg.entries.size());
        for (String[] e : msg.entries) {
            writeUtf(out, e[0]);
            writeUtf(out, e.length > 1 ? e[1] : "");
        }
        out.flush();
        return bos.toByteArray();
    }

    public static RegistrySyncMessage decodeSync(byte[] bytes) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
        RegistrySyncMessage msg = new RegistrySyncMessage();
        msg.kind = in.readByte();
        int count = readVarInt(in);
        for (int i = 0; i < count; i++) {
            msg.entries.add(new String[] { readUtf(in), readUtf(in) });
        }
        return msg;
    }

    /** 帧封装：varint(len) + payload（TCP 消息边界）。 */
    public static void writeFrame(DataOutputStream out, byte[] payload) throws IOException {
        writeVarInt(out, payload.length);
        out.write(payload);
        out.flush();
    }

    public static byte[] readFrame(DataInputStream in) throws IOException {
        int len = readVarInt(in);
        if (len < 0 || len > MAX_FRAME_BYTES) {
            throw new IOException("frame too large: " + len + " (max " + MAX_FRAME_BYTES + ")");
        }
        byte[] buf = new byte[len];
        in.readFully(buf);
        return buf;
    }
}
