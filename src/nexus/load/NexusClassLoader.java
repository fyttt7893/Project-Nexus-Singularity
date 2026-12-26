package nexus.load;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import nexus.mixin.MixinSupport;
import nexus.translate.TranslationEngine;

/**
 * NexusClassLoader（v3：原 IsolatedModClassLoader 重命名，用户指定交付名）：
 * 隔离舱类加载器（R-02/R-05 修复版）。
 *
 * 结构与 Fabric KnotClassLoader 同构（nexus-design-reference.md §1.3）：
 *  - 子优先（child-first）加载本 jar 内的类
 *  - 平台类与共享 API（nexus.api / nexus.core.NexusLogger / nexus.translate /
 *    nexus.hooks / org.bukkit.* / net.minecraftforge.* / net.neoforged.* /
 *    org.quiltmc.* 由内核 jar 提供）强制委派父加载器
 *  - parallelCapable + 单次资源定位（R-05：三次 findResource 修复为一次）
 *
 * 织入管线（defineClass 前）：
 *   ExitGuard（System.exit 防护，LoaderAwareClassWriter 修复帧计算 R-03）
 *   -> Mixin（白名单目标）
 *   -> TranslationEngine.rewrite（配方拦截 + 命名空间重映射，跨版本功能转换）
 *
 * 卸载支持（R-02）：unload() 反注册 EventBus 订阅、关闭句柄；所有生成的类
 * （NxAdapters / 旧版 Material 面）按本加载器记账，不污染宿主。
 */
public final class NexusClassLoader extends URLClassLoader
        implements TranslationEngine.IsolatedLoaderApi {

    static {
        registerAsParallelCapable();
    }

    /** 必须由父加载器提供的共享前缀（Mixin 单实例 / Bukkit API / 翻译桥 / 日志共享内存
     *  / Forge / NeoForge / Quilt 内核 API 面——v3 生态补全）。 */
    private static final String[] PARENT_FIRST_PREFIXES = {
            "java.", "javax.", "jdk.", "sun.", "com.sun.",
            "org.spongepowered.asm.",
            "org.bukkit.",
            "nexus.api.",
            "nexus.core.NexusLogger",
            "nexus.translate.",
            "nexus.hooks.",
            "net.minecraftforge.",
            "net.neoforged.",
            "org.quiltmc.",
            "com.google.gson.",
            "org.slf4j.",
            "org.apache.logging.log4j.",
            "com.mojang.logging.",
            "com.google.common.", // guava：宿主服务端真实提供（热修复 #18：ViaVersion NCDFE）
            "com.mojang.brigadier.",
    };

    /** 引擎生成类：定义在本加载器（绝不能被父优先委派吞掉）。 */
    private static final String[] SELF_DEFINED_PREFIXES = {
            "nexus.translate.generated.",
            "net.minecraft.world.level.material.Material",
    };

    private final TranslationEngine.TranslationSession session;
    /** 翻译会话激活标记（TRUE = 启用宿主回退；null = 禁用）。 */
    private final Boolean hostFallback;
    /** v4 F6：drop-in 沙箱模式（net.minecraft.* 替换类重定向到宿主，永不舱内 define）。 */
    private final boolean dropInSandbox;
    private volatile ClassLoader resolvedHostLoader;
    /** 本加载器定义的生成类（internal name -> bytes）。 */
    private final Map<String, byte[]> generatedClasses = new ConcurrentHashMap<>();
    private volatile boolean closed;
    /** 已记录过的 defineClass 失败（避免重复刷屏）。 */
    private final java.util.Set<String> defineFailureLog =
            java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());
    /** v4 F6：沙箱重定向记录（每类一次）。 */
    private final java.util.Set<String> sandboxRedirectLog =
            java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());

    public NexusClassLoader(Path jar, Path... extraJars) {
        this("nexus-isolated", jar, null, extraJars);
    }

    public NexusClassLoader(String name, Path jar, TranslationEngine.TranslationSession session,
            Path... extraJars) {
        this(name, jar, session, false, extraJars);
    }

    /** v4 F6：drop-in 沙箱构造器（替换类重定向宿主，附加类隔离加载）。 */
    public NexusClassLoader(String name, Path jar, TranslationEngine.TranslationSession session,
            boolean dropInSandbox, Path... extraJars) {
        super(name, toUrls(jar, extraJars), NexusClassLoader.class.getClassLoader());
        this.session = session;
        this.hostFallback = session != null && session.active ? Boolean.TRUE : null;
        this.dropInSandbox = dropInSandbox;
    }

    /**
     * 宿主回退加载器：每次动态解析（绝不缓存！Round 1 真实案例：会话挂接时的
     * rewriteGenerated 在 DedicatedServer 捕获前触发了首次解析，把系统加载器
     * 缓存住，此后 cws/Blocks 等宿主类永远查错加载器 -> NoClassDefFoundError: cws。
     * 桥的 hostLoader 在捕获 DedicatedServer 后自动切换为宿主（bundler）加载器）。
     */
    private ClassLoader hostFallback() {
        if (hostFallback == null) {
            return null;
        }
        TranslationEngine engine = TranslationEngine.get();
        return engine != null && engine.bridge() != null
                ? engine.bridge().hostLoader() : ClassLoader.getSystemClassLoader();
    }

    private static URL[] toUrls(Path jar, Path... extra) {
        try {
            URL[] urls = new URL[1 + (extra == null ? 0 : extra.length)];
            urls[0] = jar.toUri().toURL();
            for (int i = 0; extra != null && i < extra.length; i++) {
                urls[1 + i] = extra[i].toUri().toURL();
            }
            return urls;
        } catch (IOException e) {
            throw new IllegalStateException("bad jar url", e);
        }
    }

    private static boolean isSelfDefined(String name) {
        for (String p : SELF_DEFINED_PREFIXES) {
            if (name.equals(p) || name.startsWith(p.endsWith(".") ? p : p + "$")) {
                return true;
            }
            if (p.endsWith(".") && name.startsWith(p)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isParentFirst(String name) {
        if (isSelfDefined(name)) {
            return false;
        }
        for (String prefix : PARENT_FIRST_PREFIXES) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public ClassLoader asClassLoader() {
        return this;
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
            Class<?> c = findLoadedClass(name);
            if (c != null) {
                return resolve ? resolveAndReturn(c) : c;
            }
            // 引擎生成类（NxAdapters / 旧版 API 面）
            byte[] generated = generatedClasses.get(name.replace('.', '/'));
            if (generated != null) {
                Class<?> defined = defineClass(name, generated, 0, generated.length,
                        codeSourceForSelf(name));
                return resolve ? resolveAndReturn(defined) : defined;
            }
            if (!isParentFirst(name)) {
                boolean sandboxRedirect = dropInSandbox && name.startsWith("net.minecraft.");
                if (sandboxRedirect && sandboxRedirectLog.add(name)) {
                    nexus.core.NexusLogger.result("SANDBOX-REDIRECT: " + name
                            + " (drop-in replacement class NOT defined in bay; "
                            + "host original preserved)");
                }
                String resource = sandboxRedirect ? null : name.replace('.', '/') + ".class";
                // R-05：单次定位（旧版三次 findResource 的修复）
                byte[] bytes = resource == null ? null : readResource(resource);
                if (bytes != null) {
                    // 织入管线：ExitGuard -> Mixin（v4 F4：永不崩溃包装） -> Translation
                    bytes = nexus.load.ExitGuardTransformer.transform(name, bytes, this);
                    if (bytes == null) {
                        throw new ClassNotFoundException(name
                                + " (Nexus ExitGuard refused: bytecode unparsable or too new)");
                    }
                    bytes = nexus.mixin.MixinConflictGuard.safeTransform(name, bytes,
                            getName());
                    if (session != null && session.active) {
                        TranslationEngine engine = TranslationEngine.get();
                        if (engine != null) {
                            bytes = engine.rewrite(name, bytes, session);
                        }
                    }
                    Class<?> defined;
                    try {
                        defined = defineClass(name, bytes, 0, bytes.length, codeSource(resource));
                    } catch (Throwable defineFailure) {
                        // 热修复 #27（Round 7 真实案例：ViaVersion 的 fastutil 类首次 define
                        // 失败被 mod 内部 catch 吞掉，重试变 duplicate definition 掩盖首因）：
                        // 首因必须落日志。
                        if (defineFailureLog.add(name)) {
                            nexus.core.NexusLogger.error("defineClass FAILED (first cause) for "
                                    + name + " [bytes=" + bytes.length + "B]: " + defineFailure, defineFailure);
                        }
                        throw defineFailure;
                    }
                    return resolve ? resolveAndReturn(defined) : defined;
                }
            }
            // 宿主类回退：翻译会话激活时，重映射后的宿主 obf 类
            // （如 Blocks->bup、BlockBehaviour$BlockStateBase->djg$a）解析到宿主加载器。
            // 共享前缀（nexus.* / org.bukkit.* / org.spongepowered.*）必须走 super.loadClass
            // 绝不能落到宿主加载器（否则产生第二类拷贝 -> isAssignableFrom 全部失配，
            // Round 1 真实案例：verifier 被 bundler 加载器的 nexus.api.NexusMod 劫持）。
            if (hostFallback() != null && !isParentFirst(name)) {
                try {
                    Class<?> hostClass = Class.forName(name, false, hostFallback());
                    if (hostClass != null && hostClass.getClassLoader() == hostFallback()) {
                        return resolve ? resolveAndReturn(hostClass) : hostClass;
                    }
                } catch (ClassNotFoundException expectedInHost) {
                    // 宿主也没有：落入父链（保持原诊断路径）
                }
            }
            try {
                return super.loadClass(name, resolve);
            } catch (ClassNotFoundException missingInKernelChain) {
                // v5 架构：parent-first 名（MC 类型 API 类已下沉 nexus-api.jar——bay 本地
                // 重映射副本与 mod 同命名空间）回落舱内字节（同一织入/重映射管线）。
                if (!isSelfDefined(name)) {
                    byte[] bytes = readResource(name.replace('.', '/') + ".class");
                    if (bytes != null) {
                        bytes = nexus.load.ExitGuardTransformer.transform(name, bytes, this);
                        if (bytes == null) {
                            throw missingInKernelChain;
                        }
                        bytes = nexus.mixin.MixinConflictGuard.safeTransform(name, bytes,
                                getName());
                        if (session != null && session.active) {
                            TranslationEngine engine = TranslationEngine.get();
                            if (engine != null) {
                                bytes = engine.rewrite(name, bytes, session);
                            }
                        }
                        Class<?> defined = defineClass(name, bytes, 0, bytes.length,
                                codeSource(name.replace('.', '/') + ".class"));
                        return resolve ? resolveAndReturn(defined) : defined;
                    }
                }
                // 热修复 #23（Round 5 真实案例：guava 等"宿主提供"库标记 parent-first，
                // 但内核链（system/agent + kernel libs）没有 guava —— parent-first 名字
                // 此前永远到不了 hostFallback -> ViaVersion NCDFE Preconditions）：
                // 内核链缺失时的最后手段：宿主加载器解析（com.google.common / 宿主自带库）。
                if (hostFallback() != null) {
                    try {
                        Class<?> hostClass = Class.forName(name, false, hostFallback());
                        if (hostClass != null && hostClass.getClassLoader() == hostFallback()) {
                            return resolve ? resolveAndReturn(hostClass) : hostClass;
                        }
                    } catch (ClassNotFoundException alsoMissingInHost) {
                        // 宿主同样没有：抛原始缺失（真实诊断）
                    }
                }
                throw missingInKernelChain;
            }
        }
    }

    /**
     * v4 F6：drop-in 沙箱 —— URLClassLoader 的 super.loadClass 回退会在自定义
     * loadClass 跳过舱内字节后仍从本 jar 的 URL 定义 net.minecraft.* 类。
     * 本重载把替换类槽位在 findClass 层一并封死（vanilla 类只能来自宿主/父链）。
     */
    @Override
    protected Class<?> findClass(String name) throws ClassNotFoundException {
        if (dropInSandbox && name.startsWith("net.minecraft.")) {
            throw new ClassNotFoundException(name
                    + " (drop-in sandbox: vanilla replacement slots never defined in bay)");
        }
        return super.findClass(name);
    }

    /** 引擎生成类注册（defineGenerated 首次被请求时定义）。 */
    @Override
    public void defineGenerated(String internalName, byte[] bytes) throws Exception {
        String binary = internalName.replace('/', '.');
        synchronized (getClassLoadingLock(binary)) {
            if (findLoadedClass(binary) != null) {
                return;
            }
            generatedClasses.put(internalName, bytes);
            defineClass(binary, bytes, 0, bytes.length, codeSourceForSelf(binary));
        }
    }

    /**
     * R-02 修复：真实卸载序。调用方（NexusKernel.runProbes 的 finally / BukkitKernel
     * 卸载路径）负责保证此后不再有类请求。
     */
    public void unload() {
        closed = true;
        // 1) 反注册本加载器在共享 EventBus 的全部订阅（R-02 泄漏链 A 的根治）
        try {
            Class.forName("nexus.api.NexusEventBus", true, getParent())
                    .getMethod("unregisterAll", ClassLoader.class)
                    .invoke(null, this);
        } catch (Throwable ignored) {
            // EventBus 不可达（极早期卸载）：无可反注册
        }
        // 2) 释放 jar 句柄
        try {
            close();
        } catch (Exception ignored) {
            // close 失败不阻断卸载
        }
    }

    public boolean isClosed() {
        return closed;
    }

    public TranslationEngine.TranslationSession session() {
        return session;
    }

    private Class<?> resolveAndReturn(Class<?> c) {
        resolveClass(c);
        return c;
    }

    private byte[] readResource(String resource) {
        URL url = findResource(resource);
        if (url == null) {
            return null;
        }
        try (InputStream in = url.openStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } catch (IOException e) {
            return null;
        }
    }

    private CodeSource codeSource(String resource) {
        // R-05：复用 readResource 已定位的 url 语义（codeSource 仅描述来源，不重复扫 jar）
        URL url = findResource(resource);
        try {
            return url == null ? null : new CodeSource(url, (java.security.CodeSigner[]) null);
        } catch (Exception e) {
            return null;
        }
    }

    private CodeSource codeSourceForSelf(String className) {
        try {
            URL self = NexusClassLoader.class.getProtectionDomain().getCodeSource().getLocation();
            return new CodeSource(self, (java.security.CodeSigner[]) null);
        } catch (Exception e) {
            return null;
        }
    }
}
