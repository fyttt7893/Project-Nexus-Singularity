package nexus.core;

/** 单个 jar 在一轮混沌测试中的最终处置结果。 */
public enum CompatVerdict {
    /** 委托宿主加载器原生加载（版本匹配的 Fabric mod，留在 mods/ 由 fabric-loader 真实初始化）。 */
    HOST_DELEGATED("HOST_LOADED"),
    /** 隔离舱加载成功：入口点在 Nexus 隔离类加载器中真实执行完成，无异常。 */
    NEXUS_LOADED("NEXUS_LOADED"),
    /** NEXUS_LOADED + 预期功能点被真实触发并核验（命令经宿主 Brigadier 真实分发 /
     *  跨版本 API 调用得到符合旧版语义的正确返回值）。 */
    FUNCTIONAL_VERIFIED("FUNCTIONAL_VERIFIED"),
    /** 真实失败：完整异常链 + 缺失 API/类清单（不掩盖、不降级措辞）。 */
    FAILED_DIAGNOSED("FAILED_DIAGNOSED"),
    /** 隔离舱探测执行：入口点被真实调用但抛出跨版本诊断异常（NoSuchMethodError 等），已捕获，宿主无恙。 */
    ISOLATED_PROBED("ISOLATED_PROBED"),
    /** 已识别但无入口点可执行（纯库 jar / 无 main 的 Forge mod 等），仅元数据隔离。 */
    RECOGNIZED_ISOLATED("RECOGNIZED_ISOLATED"),
    /** jar 无法解析（非 zip / 元数据全缺失）。 */
    UNREADABLE("UNREADABLE"),
    /** 探测看门狗超时。 */
    TIMEOUT("ISOLATED_TIMEOUT");

    public final String label;

    CompatVerdict(String label) {
        this.label = label;
    }

    public boolean isLoadedOk() {
        return this == HOST_DELEGATED || this == NEXUS_LOADED || this == FUNCTIONAL_VERIFIED;
    }

    @Override
    public String toString() {
        return label;
    }
}
