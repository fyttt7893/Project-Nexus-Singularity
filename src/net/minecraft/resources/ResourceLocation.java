package net.minecraft.resources;

/**
 * ResourceLocation（内核桥接面，最后手段兜底类）。
 *
 * 解析顺序（NexusClassLoader）：mod 舱 -> 宿主 -> 内核。宿主存在真实
 * ResourceLocation（未混淆宿主）时永远使用宿主类；本桥仅在宿主缺失
 * （混淆宿主上重映射链外引用 / 1.19.3+ 新类）时被解析。
 * 方法体对宿主实例保持不透明语义（Object 级操作，不触发跨加载器成员解析）。
 *
 * SA-7.1（Round 7）成员补齐 #7（SA-6.15 诊断清单 #7/#8）。真实 1.21.1（javap akr + mappings）引用面，
 * Jade 308 类字节码扫描中本桩缺失而 mod 直接引用的成员（NSME/NSFE 首错）：
 *   withDefaultNamespace(String)×10、withPath(String)×3、tryParse(String)×3、toLanguageKey×3、toShortLanguageKey、
 *   CODEC（Codec）×5、STREAM_CODEC（StreamCodec）×3；另按真实补齐 isValidPath/isValidNamespace/isAllowedInResourceLocation/
 * withPrefix/withSuffix/bySeparator/read/Comparable。
 * 行为级：CODEC 为真 DataFixerUpper RecordCodecBuilder（namespace/path 两字段，与真实同形）；STREAM_CODEC 为
 * 自洽的 ByteBuf 编解码实现（lib/netty.jar 为裁剪版，无 writeVarInt/writeUtf，故长度前缀用 int + UTF-8 字节）。
 * 保留既有桥接语义：构造器不校验（parse 恒返回实例），equals 对非本类对象按字符串比较。
 */
public class ResourceLocation implements java.lang.Comparable<ResourceLocation> {

    public static final char NAMESPACE_SEPARATOR = ':';
    public static final String DEFAULT_NAMESPACE = "minecraft";
    public static final String REALMS_NAMESPACE = "realms";

    /** 真实 akr.a：RecordCodecBuilder[namespace: String, path: String] → ResourceLocation(String,String)。 */
    public static final com.mojang.serialization.Codec<ResourceLocation> CODEC = com.mojang.serialization.codecs.RecordCodecBuilder.create(
            (com.mojang.serialization.codecs.RecordCodecBuilder.Instance<ResourceLocation> p_286479_) -> p_286479_.group(
                    com.mojang.serialization.Codec.STRING.fieldOf("namespace").forGetter((ResourceLocation p_286480_) -> p_286480_.namespace),
                    com.mojang.serialization.Codec.STRING.fieldOf("path").forGetter((ResourceLocation p_286481_) -> p_286481_.path)
            ).apply(p_286479_, ResourceLocation::new));

    /** 真实 akr.b：ByteBufCodecs.STRING_UTF8.map(ResourceLocation::new, ResourceLocation::toString)。 */
    public static final net.minecraft.network.codec.StreamCodec STREAM_CODEC = new net.minecraft.network.codec.StreamCodec() {
        @Override
        public java.lang.Object decode(java.lang.Object p0) {
            io.netty.buffer.ByteBuf bytebuf = (io.netty.buffer.ByteBuf) p0;
            int i = bytebuf.readInt();
            byte[] abyte = new byte[i];
            bytebuf.readBytes(abyte);
            return new ResourceLocation(new java.lang.String(abyte, java.nio.charset.StandardCharsets.UTF_8));
        }

        @Override
        public void encode(java.lang.Object p0, java.lang.Object p1) {
            io.netty.buffer.ByteBuf bytebuf = (io.netty.buffer.ByteBuf) p1;
            byte[] abyte = String.valueOf(p0).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            bytebuf.writeInt(abyte.length);
            bytebuf.writeBytes(abyte);
        }
    };

    private final String namespace;
    private final String path;

    public ResourceLocation(String namespace, String path) {
        this.namespace = namespace == null ? DEFAULT_NAMESPACE : namespace;
        this.path = path;
    }

    public ResourceLocation(String combined) {
        int colon = combined == null ? -1 : combined.indexOf(NAMESPACE_SEPARATOR);
        if (colon >= 0) {
            this.namespace = combined.substring(0, colon);
            this.path = combined.substring(colon + 1);
        } else {
            this.namespace = DEFAULT_NAMESPACE;
            this.path = combined;
        }
    }

    public static ResourceLocation fromNamespaceAndPath(String namespace, String path) {
        return new ResourceLocation(namespace, path);
    }

    /** 真实 akr.b(String)：withDefaultNamespace(path) = fromNamespaceAndPath("minecraft", path)。 */
    public static ResourceLocation withDefaultNamespace(String path) {
        return fromNamespaceAndPath(DEFAULT_NAMESPACE, path);
    }

    /**
     * v9.6 R9-6 补充：真实 MC 1.21.1 API 面（moonlight ConfigBuilder.inferFeatureIcon
     * 等真实调用面）。语义：非法分量返回 null；本桥构造器不校验——恒返回实例。
     * SA-7.1：按真实 tryBuild 语义补校验（isValidNamespace && isValidPath）。
     */
    public static ResourceLocation tryBuild(String namespace, String path) {
        if (namespace == null || path == null) {
            return null;
        }
        if (!isValidNamespace(namespace) || !isValidPath(path)) {
            return null;
        }
        return new ResourceLocation(namespace, path);
    }

    public static ResourceLocation parse(String combined) {
        return new ResourceLocation(combined);
    }

    /** 真实 akr.c(String)：非法字符 / 缺少 namespace 时返回 null（parse 抛 ResourceLocationException）。 */
    public static ResourceLocation tryParse(String combined) {
        if (combined == null) {
            return null;
        }
        int i = combined.indexOf(NAMESPACE_SEPARATOR);
        if (i < 0) {
            return isValidPath(combined) ? new ResourceLocation(DEFAULT_NAMESPACE, combined) : null;
        }
        String s = combined.substring(0, i);
        String s1 = combined.substring(i + 1);
        return isValidNamespace(s) && isValidPath(s1) ? new ResourceLocation(s, s1) : null;
    }

    /** 真实 akr.a(String, char)：按分隔符切分，两段均非空才构造（否则抛 ResourceLocationException，本桥为 IllegalArgumentException）。 */
    public static ResourceLocation bySeparator(String combined, char separator) {
        int i = combined.indexOf(separator);
        if (i < 0) {
            throw new IllegalArgumentException("Non [namespace" + separator + "]path: " + combined);
        }
        String s = combined.substring(0, i);
        String s1 = combined.substring(i + 1);
        if (s.isEmpty() || s1.isEmpty()) {
            throw new IllegalArgumentException("Non [namespace" + separator + "]path: " + combined);
        }
        return new ResourceLocation(s, s1);
    }

    /** 真实 akr.b(String, char)：tryParse 的分隔符版本。 */
    public static ResourceLocation tryBySeparator(String combined, char separator) {
        try {
            return bySeparator(combined, separator);
        } catch (IllegalArgumentException illegalargumentexception) {
            return null;
        }
    }

    /** 真实 akr.d(String)：Codec 用的 DataResult 形态解析。 */
    public static com.mojang.serialization.DataResult<ResourceLocation> read(String combined) {
        ResourceLocation resourcelocation = tryParse(combined);
        return resourcelocation == null
                ? com.mojang.serialization.DataResult.error(() -> "Not a valid resource location: " + combined + " (must be [a-z0-9_.-]+:[a-z0-9_./-]+)")
                : com.mojang.serialization.DataResult.success(resourcelocation);
    }

    /** 真实 akr.a(char)：路径与命名空间字符合法（含 '/' 与 ':'）。 */
    public static boolean isAllowedInResourceLocation(char p0) {
        return validPathChar(p0) || p0 == NAMESPACE_SEPARATOR;
    }

    /** 真实 akr.i(String)：路径非空且每字符 validPathChar。 */
    public static boolean isValidPath(String p0) {
        if (p0 == null) {
            return false;
        }
        for (int i = 0; i < p0.length(); i++) {
            if (!validPathChar(p0.charAt(i))) {
                return false;
            }
        }
        return !p0.isEmpty();
    }

    /** 真实 akr.j(String)：命名空间非空且每字符 validNamespaceChar（不含 '/'）。 */
    public static boolean isValidNamespace(String p0) {
        if (p0 == null) {
            return false;
        }
        for (int i = 0; i < p0.length(); i++) {
            if (!validNamespaceChar(p0.charAt(i))) {
                return false;
            }
        }
        return !p0.isEmpty();
    }

    /** 真实 akr.c(char)：[a-z0-9_.-]。 */
    private static boolean validNamespaceChar(char p0) {
        return p0 == '_' || p0 == '-' || p0 >= 'a' && p0 <= 'z' || p0 >= '0' && p0 <= '9' || p0 == '.';
    }

    /** 真实 akr.b(char)：validNamespaceChar 或 '/'。 */
    private static boolean validPathChar(char p0) {
        return validNamespaceChar(p0) || p0 == '/';
    }

    public String getNamespace() {
        return namespace;
    }

    public String getPath() {
        return path;
    }

    /** 真实 akr.e(String)：withPath(path)。 */
    public ResourceLocation withPath(String p0) {
        return new ResourceLocation(this.namespace, p0);
    }

    /** 真实 akr.a(UnaryOperator)：withPath(pathOperator.apply(path))。 */
    public ResourceLocation withPath(java.util.function.UnaryOperator<String> p0) {
        return withPath(p0.apply(this.path));
    }

    /** 真实 akr.f(String)：withPath(prefix + path)。 */
    public ResourceLocation withPrefix(String p0) {
        return withPath(p0 + this.path);
    }

    /** 真实 akr.g(String)：withPath(path + suffix)。 */
    public ResourceLocation withSuffix(String p0) {
        return withPath(this.path + p0);
    }

    /** 真实 akr.d()：namespace + "." + path（如 minecraft.stone）。 */
    public String toLanguageKey() {
        return this.namespace + "." + this.path;
    }

    /** 真实 akr.e()：namespace == minecraft ? path : namespace + "." + path。 */
    public String toShortLanguageKey() {
        return DEFAULT_NAMESPACE.equals(this.namespace) ? this.path : this.namespace + "." + this.path;
    }

    /** 真实 akr.h(String)：namespace + "." + path（如 minecraft.block.stone 对应 suffix=block.stone）。 */
    public String toLanguageKey(String p0) {
        return this.namespace + "." + p0;
    }

    /** 真实 akr.c(String, String)：prefix + "." + namespace + "." + suffix。 */
    public String toLanguageKey(String p0, String p1) {
        return p0 + "." + this.namespace + "." + p1;
    }

    /** 真实 akr.c()：调试文件名（替换非法文件名字符）。 */
    public String toDebugFileName() {
        return this.toString().replace('/', '_').replace(':', '_');
    }

    @Override
    public int compareTo(ResourceLocation p0) {
        int i = this.namespace.compareTo(p0.namespace);
        return i != 0 ? i : this.path.compareTo(p0.path);
    }

    @Override
    public String toString() {
        return namespace + ":" + path;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof ResourceLocation other)) {
            return String.valueOf(o).equals(toString());
        }
        return namespace.equals(other.namespace) && path.equals(other.path);
    }

    @Override
    public int hashCode() {
        // 保留桥接语义：equals 对字符串形态宽容，hashCode 与 toString() 一致以维持 equals/hashCode 契约（真实为 31*ns.hashCode()+path.hashCode()）。
        return toString().hashCode();
    }
}
