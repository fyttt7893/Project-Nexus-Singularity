package nexus.render.opengl;

/**
 * F12/R2-2: LWJGL2 API 垫片类标记接口。
 *
 * src/org/lwjgl/opengl/GL11/GL13/GL20 垫片实现本接口。GLDispatch 宿主解析
 * 的兜底候选链（GL11C → GL11 等）在垫片类落到 mod 舱类路径后可能解析到
 * 自家垫片（如 org.lwjgl.opengl.GL11）——此时垫片即"宿主"会形成
 * 垫片 → 桥 → GLDispatch → 垫片 的自转发死循环（StackOverflowError）。
 *
 * GLDispatch 据本标记跳过自家垫片类：解析到实现者一律按"无宿主"处理，
 * 走统一降级路径（每方法一次 F12-GL-DEGRADE），真正的宿主类（LWJGL3
 * GLxxC/GLxx、远古 LWJGL2 原生面）不实现本接口，不受影响。
 */
public interface LWJGL2Shim {

}
