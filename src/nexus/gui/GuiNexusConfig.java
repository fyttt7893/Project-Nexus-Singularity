package nexus.gui;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import nexus.core.ModArtifact;
import nexus.core.NexusLogger;
import nexus.core.VersionDetector;
import nexus.net.MiniJson;
import nexus.runtime.BehaviorProbe;

/**
 * F3 真实模组菜单（无头渲染形态）：四标签页 GUI。
 *
 * <p>标签页与数据源（全部真实接线，无硬编码假数据）：</p>
 * <ol>
 *   <li><b>Mod List</b> —— 本进程真实装载的模组：优先
 *       {@code nexus.core.ModArtifact.BY_MODID}（ModScanner.scanDeep 构建每个
 *       ModArtifact 时登记的 modId 索引，内核依赖挂载同源）；为空时回退
 *       {@code nexus-report.json} 的 artifacts（NexusMenu「mods」命令同源）。
 *       两源皆空时如实渲染空列表。</li>
 *   <li><b>Resource Porting</b> —— 资源移植引擎
 *       {@code nexus.translate.ContentInjector} 的真实状态（注入键/移植文件/
 *       donor），开关组持久化到真实配置文件 {@code config/nexus-mods.json}
 *       （NexusMenu「toggle」命令的同一载体、同一 Map&lt;modId,Boolean&gt;
 *       格式，下次启动生效）。</li>
 *   <li><b>Diagnostics</b> —— {@code nexus.core.VersionDetector} 的
 *       detect/detectedFrom/diagnostics 真实输出 + {@code nexus.runtime.
 *       BehaviorProbe} 的 recordedCount/tail 真实留痕 + 本进程真实类加载器树
 *       （context/GUI 双链 parent 上溯）+ {@code nexus.net.NexusChannels}
 *       的真实网络通道注册表（通道数/分发计数/监听器状态）。</li>
 *   <li><b>Mixin Conflicts</b> —— {@code nexus.conflict.ConflictResolver}
 *       的 pending/persistedSnapshot 真实冲突与决策 + {@code nexus.mixin.
 *       MixinConflictGuard} 的多租户矩阵；每项启用/禁用复选框接线到
 *       ConflictResolver.disableMixin/enableMixin 真实持久化 API。</li>
 * </ol>
 *
 * <p><b>反射桥说明</b>：ConflictResolver、MixinConflictGuard 与
 * ContentInjector 的源文件直接 import com.google.gson 或 org.objectweb.asm，
 * 而本 GUI 套件的独立编译验证命令不带依赖 classpath（gson/asm 仅为二进制
 * jar，不在 src 源码树）。为保证 GUI 包可独立编译，对这三家 API 采用反射
 * 调用（运行时调用的是加载器内核里的真实类、真实数据；类不在场时如实
 * 渲染「不可用」行，绝不伪造）。</p>
 */
public class GuiNexusConfig extends Screen {

    /** 帧宽（像素）。 */
    public static final int WIDTH = 480;
    /** 帧高（像素）。 */
    public static final int HEIGHT = 300;

    /** 标签页索引：模组列表。 */
    public static final int TAB_MOD_LIST = 0;
    /** 标签页索引：资源移植。 */
    public static final int TAB_RESOURCE_PORTING = 1;
    /** 标签页索引：诊断。 */
    public static final int TAB_DIAGNOSTICS = 2;
    /** 标签页索引：Mixin 冲突。 */
    public static final int TAB_MIXIN_CONFLICTS = 3;

    /** 标签标题（顺序即索引）。 */
    public static final List<String> TAB_TITLES = List.of(
            "Mod List", "Resource Porting", "Diagnostics", "Mixin Conflicts");

    /** renderEachTab 输出文件名（顺序对应标签索引）。 */
    public static final List<String> TAB_PNG_NAMES = List.of(
            "nexus-f3-mod-list.png", "nexus-f3-resource-porting.png",
            "nexus-f3-diagnostics.png", "nexus-f3-mixin-conflicts.png");

    /** 标签栏高度。 */
    private static final int TAB_BAR_HEIGHT = 24;
    /** 内容区左边距。 */
    private static final int CONTENT_X = 6;
    /** 内容区顶边距（标签栏下方）。 */
    private static final int CONTENT_Y = 28;
    /** 内容区宽。 */
    private static final int CONTENT_W = WIDTH - CONTENT_X * 2;

    /** 资源移植页开关组最多展示的开关数（余量显示计数行）。 */
    private static final int MAX_PORTING_SWITCHES = 8;
    /** Mixin 冲突页最多展示的启用/禁用开关数。 */
    private static final int MAX_MIXIN_SWITCHES = 4;

    /** ConflictResolver 类名（反射桥）。 */
    static final String CLASS_CONFLICT_RESOLVER = "nexus.conflict.ConflictResolver";
    /** MixinConflictGuard 类名（反射桥）。 */
    static final String CLASS_MIXIN_GUARD = "nexus.mixin.MixinConflictGuard";
    /** ContentInjector 类名（反射桥，见类 javadoc 说明）。 */
    static final String CLASS_CONTENT_INJECTOR = "nexus.translate.ContentInjector";
    /**
     * NexusChannels 类名（反射桥）：直接 import 会经其方法体对
     * {@code nexus.core.NexusKernel.baseVersionSafe()} 的引用级联隐式编译整个内核面
     * （translate/scan/conflict 均依赖 gson/asm 源外 jar），破坏本包零依赖独立
     * 编译不变量；snapshot/dispatchCount/listenerOnline/boundPort 四个只读 API
     * 不触碰 NexusKernel（引用仅在握手路径），反射调用运行时零副作用。
     */
    static final String CLASS_NEXUS_CHANNELS = "nexus.net.NexusChannels";

    /** 标题文字色（亮蓝强调）。 */
    private static final int COLOR_TITLE = 0x7EC8E3;
    /** 说明文字色。 */
    private static final int COLOR_MUTE = 0xAAB2BE;
    /** 正文文字色。 */
    private static final int COLOR_BODY = 0xD8DCE3;

    private TabBar tabBar;
    private final List<List<Widget>> tabContents = new ArrayList<>();

    /** 私有构造：组装逻辑在 build()。 */
    private GuiNexusConfig() {
        super();
    }

    /**
     * 组装 F3 菜单：标签栏 + 四页内容（数据源就地取真实数据）。
     *
     * @return 组装完成的屏幕
     */
    public static GuiNexusConfig build() {
        GuiNexusConfig screen = new GuiNexusConfig();
        screen.tabBar = new TabBar(0, 0, WIDTH, TAB_BAR_HEIGHT, TAB_TITLES,
                TAB_MOD_LIST, screen::applyTabVisibility);
        screen.addWidget(screen.tabBar);
        for (int i = 0; i < TAB_TITLES.size(); i++) {
            screen.tabContents.add(new ArrayList<>());
        }
        screen.buildModListTab();
        screen.buildResourcePortingTab();
        screen.buildDiagnosticsTab();
        screen.buildMixinConflictsTab();
        for (List<Widget> page : screen.tabContents) {
            for (Widget widget : page) {
                screen.addWidget(widget);
            }
        }
        screen.applyTabVisibility(TAB_MOD_LIST);
        return screen;
    }

    /** 标签栏控件（外部驱动切页用）。 */
    public TabBar tabBar() {
        return tabBar;
    }

    /** 当前选中标签索引。 */
    public int selectedTab() {
        return tabBar.selectedIndex();
    }

    /**
     * 程序化切页（与点击标签同一条回调链，触发内容可见性切换）。
     *
     * @param index 目标标签索引（越界自动 clamp）
     */
    public void selectTab(int index) {
        tabBar.select(index);
    }

    /**
     * 逐标签页渲染为 480x300 PNG 落盘到 outDir（文件名见 {@link #TAB_PNG_NAMES}）。
     *
     * @param outDir 输出目录（不存在则自动创建）
     * @return 4 个已落盘 PNG 路径（顺序对应标签索引）
     */
    public List<Path> renderEachTab(Path outDir) {
        List<Path> out = new ArrayList<>();
        for (int i = 0; i < TAB_TITLES.size(); i++) {
            tabBar.select(i);
            AwtGuiRenderer renderer = new AwtGuiRenderer();
            renderer.begin(WIDTH, HEIGHT);
            renderAll(renderer);
            renderer.end();
            Path png = outDir.resolve(TAB_PNG_NAMES.get(i));
            renderer.savePng(png);
            out.add(png);
        }
        return out;
    }

    /** 标签切换：仅目标页内容可见（可见性即页归属，渲染与命中共用）。 */
    private void applyTabVisibility(int tabIndex) {
        for (int i = 0; i < tabContents.size(); i++) {
            for (Widget widget : tabContents.get(i)) {
                widget.visible = i == tabIndex;
            }
        }
    }

    // ==================== 标签页 0：Mod List ====================

    private void buildModListTab() {
        List<Widget> page = tabContents.get(TAB_MOD_LIST);
        List<String> lines = modListLines();
        String source = liveArtifacts().isEmpty()
                ? "nexus-report.json (回退源)" : "nexus.core.ModArtifact.BY_MODID (活索引)";
        page.add(new TextPanel(CONTENT_X, CONTENT_Y, CONTENT_W, 32, List.of(
                "NexusLoader F3 · Mod List",
                "来源: " + source + " · 共 " + lines.size() + " 行"),
                COLOR_TITLE, COLOR_MUTE));
        page.add(new ScrollList(CONTENT_X, CONTENT_Y + 36, CONTENT_W,
                HEIGHT - (CONTENT_Y + 36) - 6, lines));
    }

    /**
     * 真实模组列表行：活索引优先，报告回退，两源皆空时如实渲染空态。
     */
    static List<String> modListLines() {
        List<String> lines = new ArrayList<>();
        List<ModArtifact> live = liveArtifacts();
        if (!live.isEmpty()) {
            for (ModArtifact a : live) {
                lines.add(String.format("%-18s %-8s [%s] %s%s",
                        text(a.modId, "?"), text(a.version, ""),
                        a.ecosystem == null ? "?" : a.ecosystem.modrinthId,
                        text(a.name, ""), a.isDropIn() ? "  (drop-in)" : ""));
            }
            return lines;
        }
        List<String> report = reportArtifactLines();
        if (!report.isEmpty()) {
            lines.add("(活索引为空，以下来自上次运行报告 nexus-report.json)");
            lines.addAll(report);
            return lines;
        }
        lines.add("(空列表 · 真实数据源 nexus.core.ModArtifact.BY_MODID 本进程无登记)");
        lines.add("(回退源 nexus-report.json 不存在或无 artifacts —— 空列表即真实状态)");
        return lines;
    }

    /**
     * 本进程真实装载的模组（BY_MODID 值并集，按 modId 排序）。
     * BY_MODID 为 synchronizedMap，按契约迭代期间持锁快照。
     */
    static List<ModArtifact> liveArtifacts() {
        List<ModArtifact> out = new ArrayList<>();
        synchronized (ModArtifact.BY_MODID) {
            for (List<ModArtifact> group : ModArtifact.BY_MODID.values()) {
                if (group != null) {
                    out.addAll(group);
                }
            }
        }
        out.sort(Comparator.comparing(a -> a.modId == null ? "" : a.modId));
        return out;
    }

    /** nexus-report.json 的 artifacts 行（NexusMenu「mods」同源字段）。 */
    static List<String> reportArtifactLines() {
        List<String> lines = new ArrayList<>();
        Path report = home().resolve("nexus-report.json");
        if (!Files.isRegularFile(report)) {
            return lines;
        }
        try {
            Object root = MiniJson.parse(
                    new String(Files.readAllBytes(report), StandardCharsets.UTF_8));
            Object artifacts = root instanceof Map ? ((Map<?, ?>) root).get("artifacts") : null;
            if (artifacts instanceof List) {
                for (Object entry : (List<?>) artifacts) {
                    if (entry instanceof Map) {
                        Map<?, ?> m = (Map<?, ?>) entry;
                        lines.add(String.format("%-18s %-8s [%s] %s",
                                mapStr(m, "modId"), mapStr(m, "version"),
                                mapStr(m, "ecosystem"), mapStr(m, "file")));
                    }
                }
            }
        } catch (RuntimeException | java.io.IOException e) {
            lines.add("(nexus-report.json 读取/解析失败: " + e.getClass().getSimpleName() + ")");
        }
        return lines;
    }

    // ==================== 标签页 1：Resource Porting ====================

    private void buildResourcePortingTab() {
        List<Widget> page = tabContents.get(TAB_RESOURCE_PORTING);
        page.add(new TextPanel(CONTENT_X, CONTENT_Y, CONTENT_W, 92,
                portingInfoLines(), COLOR_TITLE, COLOR_BODY));
        List<String> modIds = knownModIds();
        Map<String, Boolean> toggles = readModToggleState();
        if (modIds.isEmpty()) {
            page.add(new TextPanel(CONTENT_X, CONTENT_Y + 98, CONTENT_W, 32,
                    List.of("(无可开关组件: 模组列表为空 —— 开关组随数据源空态隐藏)"),
                    COLOR_MUTE, COLOR_MUTE));
            return;
        }
        int y = CONTENT_Y + 98;
        int shown = Math.min(modIds.size(), MAX_PORTING_SWITCHES);
        for (int i = 0; i < shown; i++) {
            String modId = modIds.get(i);
            boolean enabled = !Boolean.FALSE.equals(toggles.get(modId));
            page.add(new CheckboxWidget(CONTENT_X, y, CONTENT_W,
                    CheckboxWidget.ROW_HEIGHT, modId + " — 内容/资源装载", enabled,
                    checked -> persistModToggle(modId, checked)));
            y += CheckboxWidget.ROW_HEIGHT;
        }
        if (modIds.size() > shown) {
            page.add(new TextPanel(CONTENT_X, y, CONTENT_W, 16,
                    List.of("(另有 " + (modIds.size() - shown)
                            + " 个组件，配置见 config/nexus-mods.json)"),
                    COLOR_MUTE, COLOR_MUTE));
        }
    }

    /**
     * 资源移植真实状态行（ContentInjector 公共 API 反射 + donor 系统属性）。
     */
    static List<String> portingInfoLines() {
        List<String> lines = new ArrayList<>();
        ReflectionBridge injector = new ReflectionBridge(CLASS_CONTENT_INJECTOR);
        List<String> injected = stringList(injector.call("injectedKeys"));
        List<String> assets = stringList(injector.call("assetFiles"));
        String donor = System.getProperty("nexus.content.donor", "");
        lines.add("NexusLoader F3 · Resource Porting");
        lines.add("移植引擎: nexus.translate.ContentInjector (F1 自动内容补全)");
        lines.add("内容库 donor: " + (donor.isEmpty()
                ? "auto (versions/ 下最高版本)" : donor));
        lines.add("已注入注册表键: " + injected.size()
                + (injected.isEmpty() ? "" : "  如 " + injected.get(0)));
        lines.add("已移植资源文件: " + assets.size());
        lines.add("开关组 → config/nexus-mods.json (NexusMenu「toggle」同一真实载体)");
        return lines;
    }

    /** 开关组数据源：已知组件 modId（活索引优先，报告回退，去重保序）。 */
    static List<String> knownModIds() {
        List<String> ids = new ArrayList<>();
        for (ModArtifact a : liveArtifacts()) {
            if (a.modId != null && !a.modId.isEmpty() && !ids.contains(a.modId)) {
                ids.add(a.modId);
            }
        }
        if (ids.isEmpty()) {
            Path report = home().resolve("nexus-report.json");
            if (Files.isRegularFile(report)) {
                try {
                    Object root = MiniJson.parse(new String(
                            Files.readAllBytes(report), StandardCharsets.UTF_8));
                    Object artifacts = root instanceof Map
                            ? ((Map<?, ?>) root).get("artifacts") : null;
                    if (artifacts instanceof List) {
                        for (Object entry : (List<?>) artifacts) {
                            String id = entry instanceof Map
                                    ? mapStr((Map<?, ?>) entry, "modId") : "";
                            if (!"?".equals(id) && !ids.contains(id)) {
                                ids.add(id);
                            }
                        }
                    }
                } catch (RuntimeException | java.io.IOException ignored) {
                    // 报告不可读时开关组走空态（活索引同为空），不伪造组件
                }
            }
        }
        return ids;
    }

    /** 读真实开关状态（config/nexus-mods.json；缺省=启用，与 NexusMenu.toggle 一致）。 */
    static Map<String, Boolean> readModToggleState() {
        Map<String, Boolean> state = new LinkedHashMap<>();
        Path cfg = modToggleConfigPath();
        if (!Files.isRegularFile(cfg)) {
            return state;
        }
        try {
            Object parsed = MiniJson.parse(
                    new String(Files.readAllBytes(cfg), StandardCharsets.UTF_8));
            if (parsed instanceof Map) {
                for (Map.Entry<?, ?> e : ((Map<?, ?>) parsed).entrySet()) {
                    if (e.getKey() != null && e.getValue() instanceof Boolean) {
                        state.put(String.valueOf(e.getKey()), (Boolean) e.getValue());
                    }
                }
            }
        } catch (RuntimeException | java.io.IOException e) {
            NexusLogger.warn("GuiNexusConfig: nexus-mods.json 读取失败（按缺省态处理）: "
                    + e.getClass().getSimpleName());
        }
        return state;
    }

    /** 开关持久化：读-改-写 config/nexus-mods.json（与 NexusMenu.toggle 同格式）。 */
    static void persistModToggle(String modId, boolean enabled) {
        Map<String, Boolean> state = readModToggleState();
        state.put(modId, enabled);
        try {
            Path cfg = modToggleConfigPath();
            Files.createDirectories(cfg.getParent());
            Map<String, Object> out = new LinkedHashMap<>();
            out.putAll(state);
            Files.write(cfg, MiniJson.write(out).getBytes(StandardCharsets.UTF_8));
            NexusLogger.result("F3-GUI-TOGGLE: " + modId + " "
                    + (enabled ? "ENABLED" : "DISABLED")
                    + " (persisted to " + cfg.getFileName() + ", applied on next boot)");
        } catch (Exception e) {
            NexusLogger.error("GuiNexusConfig: persist nexus-mods.json failed", e);
        }
    }

    /** 真实开关配置文件路径（home 与 NexusKernel.resolveHome 属性分支同源）。 */
    static Path modToggleConfigPath() {
        return home().resolve("config").resolve("nexus-mods.json");
    }

    // ==================== 标签页 2：Diagnostics ====================

    private void buildDiagnosticsTab() {
        List<Widget> page = tabContents.get(TAB_DIAGNOSTICS);
        page.add(new ScrollList(CONTENT_X, CONTENT_Y, CONTENT_W,
                HEIGHT - CONTENT_Y - 6, diagnosticsLines()));
    }

    /**
     * 诊断真实输出：VersionDetector（8 级回退版本检测）+ BehaviorProbe（行为留痕）
     * + 本进程真实类加载器树 + NexusChannels 网络通道注册表。
     */
    static List<String> diagnosticsLines() {
        List<String> lines = new ArrayList<>();
        lines.add("NexusLoader F3 · Diagnostics");
        lines.add("");
        lines.add("— 版本检测 nexus.core.VersionDetector —");
        String detected = text(VersionDetector.detect(), VersionDetector.UNRESOLVED);
        lines.add("detect()       = " + detected);
        lines.add("detectedFrom() = " + text(VersionDetector.detectedFrom(), "?"));
        lines.add("resolved       = "
                + (!VersionDetector.UNRESOLVED.equals(detected) ? "yes" : "no (UNRESOLVED)"));
        for (String raw : safeLines(VersionDetector.diagnostics())) {
            lines.add("  " + (raw == null ? "" : raw));
        }
        lines.add("");
        lines.add("— 行为探针 nexus.runtime.BehaviorProbe —");
        lines.add("recordedCount() = " + BehaviorProbe.recordedCount());
        List<String> tail = safeLines(BehaviorProbe.tail(12));
        for (String entry : tail) {
            lines.add("  " + entry);
        }
        if (tail.isEmpty()) {
            lines.add("  (探针留痕为空: 本进程尚无行为记录 —— 空即真实状态)");
        }
        lines.add("");
        lines.add("— 类加载器树 (runtime real chain) —");
        lines.addAll(classLoaderTreeLines());
        lines.add("");
        lines.add("— 网络通道 nexus.net.NexusChannels —");
        lines.addAll(channelLines());
        return lines;
    }

    /**
     * 本进程真实类加载器树：context loader 与 GUI 类加载器两条 parent 链。
     * 每个节点渲染「运行时类名@identityHash」；链尽头的 bootstrap 记为 null。
     */
    static List<String> classLoaderTreeLines() {
        List<String> lines = new ArrayList<>();
        lines.add("ctx : " + loaderChain(Thread.currentThread().getContextClassLoader()));
        lines.add("gui : " + loaderChain(GuiNexusConfig.class.getClassLoader()));
        return lines;
    }

    /** 单链文本化（parent 上溯，自环/深链防御性截断在 16 层）。 */
    static String loaderChain(ClassLoader start) {
        StringBuilder sb = new StringBuilder();
        ClassLoader cl = start;
        int depth = 0;
        while (cl != null && depth++ < 16) {
            if (sb.length() > 0) {
                sb.append(" -> ");
            }
            sb.append(cl.getClass().getName())
                    .append('@')
                    .append(Integer.toHexString(System.identityHashCode(cl)));
            cl = cl.getParent();
        }
        if (sb.length() == 0) {
            sb.append("(null —— 直接委派 bootstrap)");
        } else {
            sb.append(" -> bootstrap(null)");
        }
        return sb.toString();
    }

    /**
     * 网络通道真实状态：注册数/分发计数/监听器端口 + 逐通道明细（至多 6 行）。
     * 经反射桥调用 NexusChannels 只读 API（snapshot/dispatchCount/listenerOnline/
     * boundPort）；类不可用时如实标注，绝不伪造。
     */
    static List<String> channelLines() {
        List<String> lines = new ArrayList<>();
        ReflectionBridge channels = new ReflectionBridge(CLASS_NEXUS_CHANNELS);
        Object snapshot = channels.call("snapshot");
        if (!(snapshot instanceof List)) {
            lines.add("  (NexusChannels 不可用: " + channels.unavailableReason() + ")");
            return lines;
        }
        List<?> entries = (List<?>) snapshot;
        Object dispatchCount = channels.call("dispatchCount");
        Object port = channels.call("boundPort");
        boolean online = Boolean.TRUE.equals(channels.call("listenerOnline"));
        lines.add("registered=" + entries.size()
                + ", dispatchCount=" + (dispatchCount instanceof Number
                        ? ((Number) dispatchCount).longValue() : "?")
                + ", listener=" + (online
                        ? "online @ port " + (port instanceof Number
                                ? ((Number) port).intValue() : "?")
                        : "offline"));
        int shown = 0;
        for (Object entry : entries) {
            if (shown++ >= 6) {
                lines.add("  ...");
                break;
            }
            lines.add("  " + field(entry, "id") + "  side=" + field(entry, "side")
                    + "  proto=" + field(entry, "protocolVersion")
                    + "  owner=" + field(entry, "owner"));
        }
        if (entries.isEmpty()) {
            lines.add("  (无注册通道 —— 内核未启动/无 mod 注册，空即真实状态)");
        }
        return lines;
    }

    // ==================== 标签页 3：Mixin Conflicts ====================

    private void buildMixinConflictsTab() {
        List<Widget> page = tabContents.get(TAB_MIXIN_CONFLICTS);
        page.add(new TextPanel(CONTENT_X, CONTENT_Y, CONTENT_W, 30, List.of(
                "NexusLoader F3 · Mixin Conflicts",
                "来源: ConflictResolver + MixinConflictGuard (反射桥接真实 API)"),
                COLOR_TITLE, COLOR_MUTE));
        page.add(new ScrollList(CONTENT_X, CONTENT_Y + 34, CONTENT_W, 140,
                mixinConflictLines()));
        List<MixinTenant> tenants = conflictingMixinTenants();
        int y = CONTENT_Y + 178;
        if (tenants.isEmpty()) {
            page.add(new TextPanel(CONTENT_X, y, CONTENT_W, 32, List.of(
                    "(无跨组件冲突 mixin —— 多租户矩阵为空即真实状态)",
                    "(每项启用/禁用开关随冲突数据出现，接线 ConflictResolver 持久化)"),
                    COLOR_MUTE, COLOR_MUTE));
            return;
        }
        int shown = Math.min(tenants.size(), MAX_MIXIN_SWITCHES);
        for (int i = 0; i < shown; i++) {
            MixinTenant tenant = tenants.get(i);
            page.add(new CheckboxWidget(CONTENT_X, y, CONTENT_W,
                    CheckboxWidget.ROW_HEIGHT,
                    tenant.modId + " :: " + tenant.configName + " — 启用该 mixin",
                    !tenant.disabled,
                    checked -> setMixinEnabled(tenant.modId, tenant.configName, checked)));
            y += CheckboxWidget.ROW_HEIGHT;
        }
        if (tenants.size() > shown) {
            page.add(new TextPanel(CONTENT_X, y, CONTENT_W, 16,
                    List.of("(另有 " + (tenants.size() - shown) + " 项，见 nexus-conflicts.json)"),
                    COLOR_MUTE, COLOR_MUTE));
        }
    }

    /**
     * 冲突真实数据行：待决冲突（pending）+ 多租户矩阵 + 已持久化决策计数。
     * 反射调用 ConflictResolver / MixinConflictGuard；类不可用时如实标注。
     */
    static List<String> mixinConflictLines() {
        List<String> lines = new ArrayList<>();
        ReflectionBridge resolver = new ReflectionBridge(CLASS_CONFLICT_RESOLVER);
        ReflectionBridge guard = new ReflectionBridge(CLASS_MIXIN_GUARD);
        lines.add("— 待决冲突 ConflictResolver.pending —");
        Object pending = resolver.call("pending");
        if (pending instanceof List) {
            List<?> conflicts = (List<?>) pending;
            if (conflicts.isEmpty()) {
                lines.add("  (无待决冲突)");
            }
            for (Object conflict : conflicts) {
                lines.add("  [" + field(conflict, "type") + "] "
                        + field(conflict, "key")
                        + "  parties=" + field(conflict, "parties"));
                String detail = field(conflict, "detail");
                if (!detail.isEmpty() && !"?".equals(detail)) {
                    lines.add("      " + detail);
                }
            }
        } else {
            lines.add("  (ConflictResolver 不可用: " + resolver.unavailableReason() + ")");
        }
        lines.add("");
        lines.add("— 多租户矩阵 MixinConflictGuard.matrixSnapshot —");
        Object matrix = guard.call("matrixSnapshot");
        if (matrix instanceof Map) {
            int targets = 0;
            int multiTenant = 0;
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) matrix).entrySet()) {
                targets++;
                List<?> tenants = entry.getValue() instanceof List ? (List<?>) entry.getValue()
                        : java.util.Collections.emptyList();
                if (tenants.size() >= 2) {
                    multiTenant++;
                    StringBuilder sb = new StringBuilder("  ").append(entry.getKey())
                            .append(" <- ");
                    for (Object tenant : tenants) {
                        sb.append(field(tenant, "modId")).append(':')
                                .append(field(tenant, "configName"))
                                .append('(').append(field(tenant, "priority")).append(") ");
                    }
                    lines.add(sb.toString());
                }
            }
            lines.add("  (targets=" + targets + ", multi-tenant(冲突)=" + multiTenant + ")");
        } else {
            lines.add("  (MixinConflictGuard 不可用: " + guard.unavailableReason() + ")");
        }
        lines.add("");
        lines.add("— 已持久化决策 ConflictResolver.persistedSnapshot —");
        Object persisted = resolver.call("persistedSnapshot");
        if (persisted instanceof Map) {
            Map<?, ?> decisions = (Map<?, ?>) persisted;
            lines.add("  (决策数=" + decisions.size() + ")");
            int shown = 0;
            for (Map.Entry<?, ?> entry : decisions.entrySet()) {
                if (shown++ >= 6) {
                    lines.add("  ...");
                    break;
                }
                lines.add("  " + entry.getKey() + " -> " + field(entry.getValue(), "action")
                        + " (" + field(entry.getValue(), "decidedBy") + ")");
            }
        } else {
            lines.add("  (persistedSnapshot 不可用)");
        }
        return lines;
    }

    /** 冲突 mixin 租户（多租户目标中的每个配置；禁用态来自真实持久化决策）。 */
    static List<MixinTenant> conflictingMixinTenants() {
        List<MixinTenant> out = new ArrayList<>();
        ReflectionBridge guard = new ReflectionBridge(CLASS_MIXIN_GUARD);
        Object matrix = guard.call("matrixSnapshot");
        if (!(matrix instanceof Map)) {
            return out;
        }
        for (Map.Entry<?, ?> entry : ((Map<?, ?>) matrix).entrySet()) {
            List<?> tenants = entry.getValue() instanceof List ? (List<?>) entry.getValue()
                    : java.util.Collections.emptyList();
            if (tenants.size() < 2) {
                continue;
            }
            for (Object tenant : tenants) {
                String modId = field(tenant, "modId");
                String configName = field(tenant, "configName");
                if ("?".equals(modId) || "?".equals(configName)) {
                    continue;
                }
                out.add(new MixinTenant(modId, configName, mixinDisabled(modId, configName)));
            }
        }
        return out;
    }

    /** 查询真实禁用态（ConflictResolver.mixinDisabled 反射）。 */
    static boolean mixinDisabled(String modId, String configName) {
        ReflectionBridge resolver = new ReflectionBridge(CLASS_CONFLICT_RESOLVER);
        Object result = resolver.call("mixinDisabled", modId, configName);
        return Boolean.TRUE.equals(result);
    }

    /**
     * 切换 mixin 启用态并立即持久化（ConflictResolver.enableMixin/disableMixin
     * 反射 + MixinConflictGuard.refreshDisabled 缓存刷新）。
     */
    static void setMixinEnabled(String modId, String configName, boolean enable) {
        ReflectionBridge resolver = new ReflectionBridge(CLASS_CONFLICT_RESOLVER);
        boolean done = resolver.callVoid(enable ? "enableMixin" : "disableMixin",
                modId, configName);
        if (done) {
            new ReflectionBridge(CLASS_MIXIN_GUARD).callVoid("refreshDisabled");
            NexusLogger.result("F3-GUI-MIXIN-" + (enable ? "ENABLED" : "DISABLED")
                    + ": " + modId + " :: " + configName + " (persisted)");
        }
    }

    // ==================== 反射桥与工具 ====================

    /** 单个冲突 mixin 租户（modId + 配置名 + 禁用态）。 */
    static final class MixinTenant {
        final String modId;
        final String configName;
        final boolean disabled;

        MixinTenant(String modId, String configName, boolean disabled) {
            this.modId = modId;
            this.configName = configName;
            this.disabled = disabled;
        }
    }

    /**
     * 无参/双 String 参静态方法反射桥：类加载失败或调用失败时返回 null，
     * 由调用方按「不可用」如实渲染。
     */
    static final class ReflectionBridge {
        private final Class<?> clazz;
        private final Throwable loadError;

        ReflectionBridge(String className) {
            Class<?> loaded = null;
            Throwable error = null;
            try {
                loaded = Class.forName(className);
            } catch (Throwable t) {
                error = t;
            }
            this.clazz = loaded;
            this.loadError = error;
        }

        /** 调用无参静态方法；失败返回 null。 */
        Object call(String method) {
            try {
                Method m = clazz.getMethod(method);
                return m.invoke(null);
            } catch (Throwable t) {
                return null;
            }
        }

        /** 调用 (String,String) 静态方法；失败返回 null。 */
        Object call(String method, String a, String b) {
            try {
                Method m = clazz.getMethod(method, String.class, String.class);
                return m.invoke(null, a, b);
            } catch (Throwable t) {
                return null;
            }
        }

        /** 调用 (String,String) 无返回值静态方法；成功返回 true。 */
        boolean callVoid(String method, String a, String b) {
            if (clazz == null) {
                return false;
            }
            try {
                clazz.getMethod(method, String.class, String.class).invoke(null, a, b);
                return true;
            } catch (Throwable t) {
                return false;
            }
        }

        /** 调用无参无返回值静态方法；成功返回 true。 */
        boolean callVoid(String method) {
            if (clazz == null) {
                return false;
            }
            try {
                clazz.getMethod(method).invoke(null);
                return true;
            } catch (Throwable t) {
                return false;
            }
        }

        /** 不可用原因（类名 + 异常简名，供界面如实标注）。 */
        String unavailableReason() {
            return loadError == null ? "call failed"
                    : loadError.getClass().getSimpleName();
        }
    }

    /** 读对象 public 字段（Conflict/Decision/MixinConfig 公开字段面）；失败返回 "?"。 */
    static String field(Object target, String name) {
        try {
            Field f = target.getClass().getField(name);
            Object value = f.get(target);
            return value == null ? "" : String.valueOf(value);
        } catch (Throwable t) {
            return "?";
        }
    }

    /** home 目录（-Dnexus.home，缺省当前目录；与内核 resolveHome 属性分支一致）。 */
    static Path home() {
        String prop = System.getProperty("nexus.home");
        if (prop != null && !prop.isEmpty()) {
            return Paths.get(prop).toAbsolutePath();
        }
        return Paths.get("").toAbsolutePath();
    }

    /** null 安全文本（null → dflt）。 */
    static String text(String value, String dflt) {
        return value == null ? dflt : value;
    }

    /** Map 取字符串字段（缺 → "?"）。 */
    static String mapStr(Map<?, ?> map, String key) {
        Object v = map.get(key);
        return v == null ? "?" : String.valueOf(v);
    }

    /** null 安全列表。 */
    static List<String> safeLines(List<String> list) {
        return list == null ? new ArrayList<>() : list;
    }

    /** 反射返回值转 List&lt;String&gt;（非 List 或含非串元素时取 String.valueOf）。 */
    static List<String> stringList(Object reflectiveResult) {
        List<String> out = new ArrayList<>();
        if (reflectiveResult instanceof List) {
            for (Object item : (List<?>) reflectiveResult) {
                out.add(item == null ? "" : String.valueOf(item));
            }
        }
        return out;
    }

    /** 简易静态文本面板：按行距 14px 逐行绘制（首行标题色、余行正文色）。 */
    static final class TextPanel extends Widget {

        private static final int LINE_HEIGHT = 14;
        private final List<String> lines;
        private final int titleColor;
        private final int bodyColor;

        TextPanel(int x, int y, int w, int h, List<String> lines,
                int titleColor, int bodyColor) {
            super(x, y, w, h, "");
            this.lines = new ArrayList<>(lines == null ? List.of() : lines);
            this.titleColor = titleColor;
            this.bodyColor = bodyColor;
        }

        @Override
        public void render(GuiRenderer renderer) {
            for (int i = 0; i < lines.size(); i++) {
                int lineY = y + 12 + i * LINE_HEIGHT;
                if (lineY > y + h) {
                    break;
                }
                String line = lines.get(i) == null ? "" : lines.get(i);
                renderer.drawText(x + 2, lineY,
                        Button.clip(renderer, line, w - 4),
                        i == 0 ? titleColor : bodyColor);
            }
        }
    }
}
