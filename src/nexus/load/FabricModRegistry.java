package nexus.load;

import nexus.runtime.BehaviorProbe;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.ModContainer;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.ContactInformation;
import net.fabricmc.loader.api.metadata.CustomValue;
import net.fabricmc.loader.api.metadata.ModEnvironment;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.fabricmc.loader.metadata.LoaderModMetadata;

/**
 * FabricModRegistry（v5 修复）：真实 fabric-loader 的 ModContainer 注入。
 *
 * v4 真实事故：lithium/carpet/c2me 等真实 fabric mod 在 onInitialize /
 * clinit 中调用 FabricLoader.getInstance().getModContainer("lithium")
 * .orElseThrow(...) —— 真实 fabric-loader（内核 classpath 提供）的 modMap
 * 为空（Nexus 不经 fabric-loader 的发现管线）→ Optional 空 → NPE/NoSuchElement。
 *
 * 修复：为每个 Nexus 装载的 fabric mod（+ "minecraft" 宿主容器）构造
 * 真实 ModContainer（net.fabricmc.loader.ModContainer 子类，真实元数据面），
 * 反射注入 FabricLoaderImpl.INSTANCE 的 modMap + mods（同一内核类加载器
 * unnamed module，setAccessible 合法）。
 */
public final class FabricModRegistry {

    /** 已注册 id（幂等）。 */
    private static final java.util.Set<String> REGISTERED =
            java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());

    private FabricModRegistry() {
    }

    /** 注册 mod 容器（id + 版本 + jar 路径；幂等）。 */
    public static void register(String id, String version, Path codeSource) {
        if (id == null || id.isEmpty() || !REGISTERED.add(id)) {
            return;
        }
        try {
            Class<?> implClass = Class.forName(
                    "net.fabricmc.loader.impl.FabricLoaderImpl", true,
                    FabricModRegistry.class.getClassLoader());
            Object instance = implClass.getField("INSTANCE").get(null);
            ModContainer container = new NexusModContainer(id, version, codeSource);
            // 同一内核加载器（unnamed module）内 protected 字段可访问
            Field mapField = findField(implClass, "modMap");
            Field listField = findField(implClass, "mods");
            if (mapField != null) {
                Map<String, Object> map = (Map<String, Object>) mapField.get(instance);
                if (map != null) {
                    map.put(id, container);
                }
            }
            if (listField != null) {
                List<Object> list = (List<Object>) listField.get(instance);
                if (list != null) {
                    list.add(container);
                }
            }
            nexus.core.NexusLogger.info("FabricModRegistry: injected real ModContainer "
                    + "for '" + id + "' v" + version + " into fabric-loader");
            // v5 取证：注入后经公共 API 路径读回（区分 map 被外部清除 vs 读取上下文不同）
            try {
                Object api = Class.forName("net.fabricmc.loader.api.FabricLoader",
                        true, FabricModRegistry.class.getClassLoader())
                        .getMethod("getInstance").invoke(null);
                Object opt = api.getClass().getMethod("getModContainer", String.class)
                        .invoke(api, id);
                nexus.core.NexusLogger.info("FabricModRegistry verify: getModContainer('"
                        + id + "') = " + (opt != null && String.valueOf(opt).contains("Optional[") ? "PRESENT" : opt));
            } catch (Throwable verifyFailed) {
                nexus.core.NexusLogger.warn("FabricModRegistry verify failed: "
                        + verifyFailed.getClass().getSimpleName());
            }
        } catch (Throwable t) {
            nexus.core.NexusLogger.warn("FabricModRegistry: inject failed for " + id
                    + ": " + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private static Field findField(Class<?> c, String name) throws Exception {
        while (c != null) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException deeper) {
                c = c.getSuperclass();
            }
        }
        return null;
    }

    /** 宿主 "minecraft" 容器（carpet 等在 clinit 查询；版本 = 真实宿主版本）。 */
    public static void registerHost(String hostVersion) {
        register("minecraft", hostVersion == null ? "1.20.4" : hostVersion, null);
        register("java", System.getProperty("java.version", "21"), null);
        register("fabricloader", "0.15.11", null);
    }

    /** 真实 ModContainer（API 抽象基类子类；全部方法真实实现）。 */
    static final class NexusModContainer extends ModContainer {

        private final NexusModMetadata metadata;
        private final Path codeSource;
        private final ModOrigin origin;

        NexusModContainer(String id, String version, Path codeSource) {
            this.metadata = new NexusModMetadata(id, version);
            this.codeSource = codeSource;
            this.origin = new NexusModOrigin(codeSource);
        }

        @Override
        public net.fabricmc.loader.api.metadata.ModMetadata getMetadata() {
            return metadata;
        }

        @Override
        public net.fabricmc.loader.metadata.LoaderModMetadata getInfo() {
            return metadata;
        }

        @Override
        protected List<Path> getCodeSourcePaths() {
            return codeSource == null
                    ? Collections.emptyList()
                    : Collections.singletonList(codeSource);
        }

        @Override
        public List<Path> getRootPaths() {
            return getCodeSourcePaths();
        }

        @Override
        public ModOrigin getOrigin() {
            return origin;
        }

        @Override
        public Optional<net.fabricmc.loader.api.ModContainer> getContainingMod() {
            return Optional.empty();
        }

        @Override
        public Collection<net.fabricmc.loader.api.ModContainer> getContainedMods() {
            return Collections.emptyList();
        }

        @Override
        public Path getRootPath() {
            return codeSource;
        }

        @Override
        public Path getPath(String file) {
            return codeSource == null ? null : codeSource.resolve(file);
        }
    }

    /** 真实 LoaderModMetadata 实现（全接口面）。 */
    static final class NexusModMetadata implements LoaderModMetadata {

        private final String id;
        final String version;

        NexusModMetadata(String id, String version) {
            this.id = id;
            this.version = version;
        }

        @Override
        public String getType() {
            return "fabric";
        }

        @Override
        public String getId() {
            return id;
        }

        @Override
        public Collection<String> getProvides() {
            return Collections.emptyList();
        }

        @Override
        public Version getVersion() {
            return new NexusVersion(version);
        }

        @Override
        public ModEnvironment getEnvironment() {
            return ModEnvironment.UNIVERSAL;
        }

        @Override
        public Collection<net.fabricmc.loader.api.metadata.ModDependency> getDependencies() {
            return Collections.emptyList();
        }

        @Override
        public String getName() {
            return id;
        }

        @Override
        public String getDescription() {
            return id + " (loaded by NexusLoader)";
        }

        @Override
        public Collection<net.fabricmc.loader.api.metadata.Person> getAuthors() {
            return Collections.emptyList();
        }

        @Override
        public Collection<net.fabricmc.loader.api.metadata.Person> getContributors() {
            return Collections.emptyList();
        }

        @Override
        public ContactInformation getContact() {
            return new NexusContact();
        }

        @Override
        public Collection<String> getLicense() {
            return Collections.singletonList("Unknown");
        }

        @Override
        public Optional<String> getIconPath(int size) {
            return Optional.empty();
        }

        @Override
        public boolean containsCustomValue(String key) {
            BehaviorProbe.record("nexus.load.FabricModRegistry.NexusModMetadata.containsCustomValue", "containsCustomValue(String)");
            return false;
        }

        @Override
        public CustomValue getCustomValue(String key) {
            BehaviorProbe.record("nexus.load.FabricModRegistry.NexusModMetadata.getCustomValue", "getCustomValue(String)");
            return null;
        }

        @Override
        public Map<String, CustomValue> getCustomValues() {
            return Collections.emptyMap();
        }

        @Override
        public boolean containsCustomElement(String key) {
            BehaviorProbe.record("nexus.load.FabricModRegistry.NexusModMetadata.containsCustomElement", "containsCustomElement(String)");
            return false;
        }

        @Override
        public boolean loadsInEnvironment(EnvType type) {
            BehaviorProbe.record("nexus.load.FabricModRegistry.NexusModMetadata.loadsInEnvironment", "loadsInEnvironment(EnvType)");
            return true;
        }

        @Override
        public List<net.fabricmc.loader.metadata.EntrypointMetadata> getEntrypoints(
                String key) {
            return Collections.emptyList();
        }

        @Override
        public Collection<String> getEntrypointKeys() {
            return Collections.emptyList();
        }
    }

    /** Version 真实实现。 */
    static final class NexusVersion implements Version {

        private final String raw;

        NexusVersion(String raw) {
            this.raw = raw == null ? "0.0.0" : raw;
        }

        @Override
        public String getFriendlyString() {
            return raw;
        }

        @Override
        public int compareTo(Version other) {
            return raw.compareTo(other.getFriendlyString());
        }
    }

    /** ModOrigin 真实实现。 */
    static final class NexusModOrigin implements ModOrigin {

        private final Path codeSource;

        NexusModOrigin(Path codeSource) {
            this.codeSource = codeSource;
        }

        @Override
        public Kind getKind() {
            return codeSource != null ? Kind.PATH : Kind.NESTED;
        }

        @Override
        public List<Path> getPaths() {
            return codeSource == null
                    ? Collections.emptyList()
                    : Collections.singletonList(codeSource);
        }

        @Override
        public String getParentSubLocation() {
            return "";
        }

        @Override
        public String getParentModId() {
            return "";
        }
    }

    /** ContactInformation 真实实现。 */
    static final class NexusContact implements ContactInformation {

        @Override
        public Optional<String> get(String key) {
            return Optional.empty();
        }

        @Override
        public Map<String, String> asMap() {
            return new LinkedHashMap<>();
        }
    }
}
