# NexusLoader 设计参考（Phase 1 源码逆向分析结论）

> 本文档全部结论来自真实克隆并阅读的四个上游仓库（`git clone --depth 1`，克隆于 2026-12-21）：
>
> | 仓库 | 本地路径 | 分析目标 |
> |---|---|---|
> | FabricMC/fabric-loader | `reference_src/fabric-loader` | Mixin 引导 + Knot 类加载机制 |
> | SpongePowered/Mixin | `reference_src/Mixin` | Mixin 核心：服务发现、ClassNode 织入管线 |
> | MinecraftForge/ModLauncher | `reference_src/ModLauncher` | ASM ClassNode 字节码变换与投票机制 |
> | PaperMC/Paperclip | `reference_src/Paperclip` | 运行时下载/补丁 + 动态 URLClassLoader 引导 |
>
> **编码铁律：NexusLoader 中出现的每个 Mixin/ASM/Fabric API 必须能在本文档引用的真实源码中找到。**

---

## 1. Fabric Loader —— Mixin 引导与类加载

### 1.1 MixinBootstrap 初始化序列（真实源码）

`reference_src/fabric-loader/src/main/java/net/fabricmc/loader/impl/launch/FabricMixinBootstrap.java`（第 46–98 行，逐字摘录）：

```java
public final class FabricMixinBootstrap {
        private static boolean initialized = false;

        public static void init(EnvType side, FabricLoaderImpl loader) {
                if (initialized) {
                        throw new RuntimeException("FabricMixinBootstrap has already been initialized!");
                }

                System.setProperty("mixin.bootstrapService", MixinServiceKnotBootstrap.class.getName());
                System.setProperty("mixin.service", MixinServiceKnot.class.getName());

                MixinBootstrap.init();
                // ...（开发环境映射重映射，见 1.3）

                Map<String, ModContainerImpl> configToModMap = new HashMap<>();
                for (ModContainerImpl mod : loader.getModsInternal()) {
                        for (String config : mod.getMetadata().getMixinConfigs(side)) {
                                ModContainerImpl prev = configToModMap.putIfAbsent(config, mod);
                                if (prev != null) throw new RuntimeException(...);
                                try {
                                        Mixins.addConfiguration(config);
                                } catch (Throwable t) {
                                        throw new RuntimeException(..., t);
                                }
                        }
                }
                initialized = true;
        }
}
```

**提取的关键机制**：
1. 引导顺序 = 先设 `mixin.bootstrapService` / `mixin.service` 系统属性 → `MixinBootstrap.init()` → 逐 mod `Mixins.addConfiguration(config)`（config 为 mod 元数据中声明的 mixin json 路径）。
2. mixin 配置名必须全局唯一（`putIfAbsent` 冲突即抛异常）。
3. 真实 import：`org.spongepowered.asm.launch.MixinBootstrap`、`org.spongepowered.asm.mixin.Mixins`、`org.spongepowered.asm.mixin.MixinEnvironment`、`org.spongepowered.asm.mixin.transformer.Config`。

### 1.2 MixinServiceKnot —— 宿主向 Mixin 提供的服务契约

`.../fabric-loader/src/main/java/net/fabricmc/loader/impl/launch/knot/MixinServiceKnot.java`（第 49–110 行摘录）：

```java
public class MixinServiceKnot implements IMixinService, IClassProvider,
        IClassBytecodeProvider, ITransformerProvider, IClassTracker {
    static IMixinTransformer transformer;
    private final ReEntranceLock lock;

    public byte[] getClassBytes(String name, String transformedName) throws IOException {
        return FabricLauncherBase.getLauncher().getClassByteArray(name, true);
    }

    public ClassNode getClassNode(String name, boolean runTransformers, int readerFlags)
            throws ClassNotFoundException, IOException {
        ClassReader reader = new ClassReader(getClassBytes(name, runTransformers));
        ClassNode node = new ClassNode();
        reader.accept(node, readerFlags);
        return node;
    }

    public Class<?> findClass(String name, boolean initialize) throws ClassNotFoundException {
        return Class.forName(name, initialize, FabricLauncherBase.getLauncher().getTargetClassLoader());
    }

    public MixinEnvironment.Phase getInitialPhase() { return MixinEnvironment.Phase.PREINIT; }
}
```

**真实接口清单**（Mixin 0.8.x，来自 `reference_src/Mixin/src/main/java/org/spongepowered/asm/service/`）：
`IMixinService` + `IClassProvider` + `IClassBytecodeProvider` + `ITransformerProvider` + `IClassTracker`；核心方法 `getName()/isValid()/prepare()/getInitialPhase()/getClassBytes()/getClassNode()/findClass()/findAgentClass()/getClassPath()`。基类 `MixinServiceAbstract`（`service/MixinServiceAbstract.java`，真实存在，可继承）。

### 1.3 KnotClassLoader —— 双层类加载

`.../launch/knot/KnotClassLoader.java`（第 33–120 行摘录）：

```java
final class KnotClassLoader extends AbstractSecureClassLoader implements ClassLoaderAccess {
        private static final class DynamicURLClassLoader extends URLClassLoader {
                private DynamicURLClassLoader(URL[] urls) { super(urls, new DummyClassLoader()); }
                @Override public void addURL(URL url) { super.addURL(url); }
                static { registerAsParallelCapable(); }
        }
        private final DynamicURLClassLoader urlLoader;
        private final ClassLoader originalLoader;      // 原 app loader，做资源兜底
        private final KnotClassDelegate<KnotClassLoader> delegate;

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                return delegate.loadClass(name, resolve);   // 委派模式：变换/隔离逻辑全在 delegate
        }
}
```

**提取的关键机制**：mod 类由子 URLClassLoader 承载（可运行时 `addURL`），`getResource*` 先查 urlLoader、失败回退 originalLoader；`registerAsParallelCapable()` 保证并行类加载安全。

---

## 2. Sponge Mixin —— 织入核心与服务发现

### 2.1 服务发现：ServiceLoader

`reference_src/Mixin/src/main/java/org/spongepowered/asm/service/MixinService.java`（第 120–162 行逐字摘录）：

```java
private ServiceLoader<IMixinServiceBootstrap> bootstrapServiceLoader;

private void runBootServices() {
    this.bootstrapServiceLoader = ServiceLoader.<IMixinServiceBootstrap>load(
            IMixinServiceBootstrap.class, this.getClass().getClassLoader());
    Iterator<IMixinServiceBootstrap> iter = this.bootstrapServiceLoader.iterator();
    while (iter.hasNext()) {
        try {
            IMixinServiceBootstrap bootService = iter.next();
            bootService.bootstrap();
            this.bootedServices.add(bootService.getServiceClassName());
        } catch (ServiceInitialisationException ex) {
            // Expected if service cannot start
            ...
        }
    }
}
```

**提取的关键机制**：Mixin 通过 JDK `ServiceLoader` 发现 `IMixinServiceBootstrap`（`getServiceClassName()` 返回的类随后作为 `IMixinService` 实例化）。Fabric 用系统属性 `mixin.bootstrapService` 指向 `MixinServiceKnotBootstrap`。**NexusLoader 的自有服务必须走同一机制：jar 内 `META-INF/services/org.spongepowered.asm.service.IMixinServiceBootstrap` 声明 + `IMixinServiceBootstrap` 实现 + 对应 `IMixinService`（继承 `MixinServiceAbstract`）。**

### 2.2 织入管线：MixinApplicatorStandard

`.../Mixin/src/main/java/org/spongepowered/asm/mixin/transformer/MixinApplicatorStandard.java`（第 194–212 行摘录）：

```java
final void apply(SortedSet<MixinInfo> mixins) {
    List<MixinTargetContext> mixinContexts = new ArrayList<MixinTargetContext>();
    for (Iterator<MixinInfo> iter = mixins.iterator(); iter.hasNext();) {
        MixinInfo mixin = iter.next();
        try {
            this.logger.log(mixin.getLoggingLevel(), "Mixing {} from {} into {}",
                    mixin.getName(), mixin.getParent(), this.targetName);
            mixinContexts.add(mixin.createContextFor(this.context));
            ...
        } catch (InvalidMixinException ex) {
            if (mixin.isRequired()) throw ex;
            this.context.addSuppressed(ex);
            iter.remove(); // Do not process this mixin further
        }
    }
    for (MixinTargetContext context : mixinContexts) {
        (current = context).preApply(this.targetName, this.targetClass);
    }
    for (ApplicatorPass pass : ApplicatorPass.values()) { ... }
}
```

**提取的关键机制**：
- 目标类在织入前已被 ASM 解析为 `ClassNode`（`TargetClassContext`）。
- `MixinInfo.isRequired() == false` 的 mixin 失败时**降级为 suppressed 并继续**（`iter.remove()`），只有 required mixin 失败才致命——这正是 NexusLoader 隔离舱「失败不击穿宿主」的官方依据。
- `MixinEnvironment.Phase.PREINIT` 是真实枚举（`org.spongepowered.asm.mixin.MixinEnvironment.Phase`）。

### 2.3 Bootstrap 入口

`.../Mixin/src/main/java/org/spongepowered/asm/launch/MixinBootstrap.java`（第 127–138 行）：

```java
public static void init() {
    if (!MixinBootstrap.start()) { ... }
}
static boolean start() { ... }
```

---

## 3. ModLauncher (Forge) —— ASM ClassNode 变换管线

`reference_src/ModLauncher/src/main/java/cpw/mods/modlauncher/ClassTransformer.java`（第 45–122 行逐字摘录核心）：

```java
byte[] transform(byte[] inputClass, String className, final String reason) {
    final String internalName = className.replace('.', '/');
    final Type classDesc = Type.getObjectType(internalName);
    final boolean needsTransforming = transformers.needsTransforming(internalName);
    if (!needsTransforming && launchPluginTransformerSet.isEmpty()) return inputClass;

    ClassNode clazz = new ClassNode(Opcodes.ASM9);
    if (inputClass.length > 0) {
        final ClassReader classReader = new ClassReader(inputClass);
        classReader.accept(clazz, 0);
        digest = () -> getSha256().digest(inputClass);
    }

    // BEFORE 插件阶段 → PRE_CLASS transformer 投票 → 逐 FieldNode/MethodNode 投票 → CLASS 投票 → AFTER 插件阶段
    List<ITransformer<ClassNode>> preClassTransformers = new ArrayList<>(
            transformers.getTransformersFor(className, TransformTargetLabel.LabelType.PRE_CLASS));
    clazz = this.performVote(preClassTransformers, clazz, context);

    for (FieldNode field : clazz.fields) {
        List<ITransformer<FieldNode>> fieldTransformers = transformers.getTransformersFor(className, field);
        fieldList.add(this.performVote(fieldTransformers, field, context));
    }
    for (MethodNode method : clazz.methods) {
        List<ITransformer<MethodNode>> methodTransformers = transformers.getTransformersFor(className, method);
        methodList.add(this.performVote(methodTransformers, method, context));
    }

    final ClassWriter cw = TransformerClassWriter.createClassWriter(mergedFlags, this, clazz);
    clazz.accept(cw);
    return cw.toByteArray();
}
```

**提取的关键机制**：
- 真实 ASM API：`org.objectweb.asm.ClassReader/ClassWriter/tree.ClassNode/tree.FieldNode/tree.MethodNode/Type`，`Opcodes.ASM9`。
- 通用变换 API：`cpw.mods.modlauncher.api.ITransformer<T>`（T ∈ ClassNode/FieldNode/MethodNode），`VotingContext` + SHA-256 摘要做审计。
- NexusLoader 的 `JarIntrospector`（ASM 静态扫描引用的 MC 类）沿用该模式：`ClassReader.accept(visitor, ClassReader.SKIP_CODE)` 收集常量池引用。

---

## 4. Paperclip —— 运行时下载/补丁 + 引导

`reference_src/Paperclip/java17/src/main/java/io/papermc/paperclip/Paperclip.java`（第 25–94 行摘录）：

```java
public static void main(final String[] args) {
    final URL[] classpathUrls = setupClasspath();
    final ClassLoader parentClassLoader = Paperclip.class.getClassLoader().getParent();
    final URLClassLoader classLoader = new URLClassLoader(classpathUrls, parentClassLoader);

    final String mainClassName = findMainClass();
    final Thread runThread = new Thread(() -> {
        final Class<?> mainClass = Class.forName(mainClassName, true, classLoader);
        final MethodHandle mainHandle = MethodHandles.lookup()
            .findStatic(mainClass, "main", MethodType.methodType(void.class, String[].class))
            .asFixedArity();
        mainHandle.invoke((Object) args);
    }, "ServerMain");
    runThread.setContextClassLoader(classLoader);
    runThread.start();
}

private static URL[] setupClasspath() {
    final DownloadContext downloadContext = findDownloadContext();
    downloadContext.download(repoDir);                      // 运行时真实下载原版 jar
    final Map<String, Map<String, URL>> classpathUrls = extractAndApplyPatches(baseFile, patches, repoDir);
    ...
}
```

**提取的关键机制**：启动器不修改原 jar，而是「运行时下载 → 打补丁/重映射 → 组 URLClassLoader → 专线程设置 contextClassLoader 后反射调用 main」。NexusLoader 的 `HostInjector`（把隔离 mod 的入口反射调用放进带超时的专用线程）沿用此模式。

---

## 5. → NexusLoader 架构映射

| 上游真实实现 | NexusLoader 对应组件 | 承袭的关键点 |
|---|---|---|
| `FabricMixinBootstrap.init`（§1.1） | `nexus.core.NexusKernel.boot()` | 属性指向自有 bootstrapService → `MixinBootstrap.init()` → `Mixins.addConfiguration` |
| Mixin `ServiceLoader<IMixinServiceBootstrap>`（§2.1） | `nexus.mixin.NexusServiceBootstrap` + `NexusMixinService extends MixinServiceAbstract` | META-INF/services 声明；`getServiceClassName()` 返回服务类 |
| `MixinServiceKnot`（§1.2） | `NexusMixinService`（同构实现） | `getClassNode` 用 ClassReader/ClassNode；`getInitialPhase()=PREINIT`；`ReEntranceLock(1)` |
| `KnotClassLoader` 双层结构（§1.3） | `nexus.load.IsolatedModClassLoader` | 子 URLClassLoader + 运行时 addURL + parallelCapable + 原生 loader 兜底 |
| `MixinApplicatorStandard.apply` required 降级（§2.2） | `CompatibilityMatrix`：非致命 mixin 冲突 → isolate 而非 crash | 失败 suppressed、进程存活 |
| ModLauncher `ClassTransformer`（§3） | `nexus.scan.JarIntrospector`（ASM 扫描）+ `NexusTransformer implements ITransformer<ClassNode>`（审计用） | ClassNode/FieldNode/MethodNode + ClassWriter 回写 |
| Paperclip 专线程反射调 main（§4） | `nexus.load.EntrypointInvoker`（带 10s 超时看门狗的专用线程） | `setContextClassLoader` + `MethodHandles.findStatic` |

## 6. 真实依赖坐标（构建时以 Maven metadata 实测为准）

| 组件 | 坐标 | 仓库 |
|---|---|---|
| ASM | `org.ow2.asm:asm / asm-tree / asm-commons / asm-util:9.7.1` | Maven Central |
| Mixin | `net.fabricmc:sponge-mixin:<实测>` | maven.fabricmc.net |
| Fabric Loader（运行时舱内参考实现） | `net.fabricmc:fabric-loader:<实测>` | maven.fabricmc.net |
| Gson（元数据解析） | `com.google.code.gson:gson:<实测>` | Maven Central |

## 7. 已知硬约束（诚实记录）

1. **映射断层**：Fabric mod 编译期引用 intermediary 命名（`class_1234`）；原版服务端 jar 为官方混淆名。Fabric 官方通过服务端 install 时的 intermediary 重映射解决——因此「基准环境为 Fabric 服务端时版本匹配 mod 可真加载」，原版 vanilla 环境下跨命名空间的 mod 只能进隔离舱（与 Sponge Mixin 的降级语义一致，§2.2）。
2. **Forge/Bukkit 运行时缺失**：任意版本 Forge mod 需要 FML/ModLauncher 完整运行时，Bukkit plugin 需要 Bukkit API——第三方 jar 在无这些运行时下只能做到「识别 + 隔离类加载 + 入口探测」，不能宣称功能性运行。
3. **愚人节版本**（20w14∞、3D Shareware v1.34 等）绝大多数无官方服务端 jar（`downloads.server` 缺失），只能作为客户端版本被随机抽到 mod 目标版本，不能作为基准服务端。
