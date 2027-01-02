# Round 3 Agent SA-3.3 (R3-3) — GL 列表族垫片接线（R2-14 REQUEST #2）+ 全垫片方法覆盖复核

STATUS: DONE

任务:
- A: GL11 垫片列表族 6 方法接线复核（R2-14 REQUEST #2；若缺补齐）✅（R2-2 已接线，签名复核一致，零改动）
- B: 全垫片覆盖复核 + 补缺 ✅（补 5 方法：GL11 垫片 +4 glCallLists 缓冲族、GL20 垫片 +1 glUniformMatrix4fv；Bridge 192=垫片 192 零缺口）
- C: 纯 JVM 无宿主自测 ✅（14 代表方法 => PASS, exit 0）
- D: org/lwjgl + nexus/render/opengl 全量编译 ✅（exit 0，仅既有 mixin note/warning）

## 名下改动

| 文件 | 改动 |
|------|------|
| src/org/lwjgl/opengl/GL11.java | +4 方法（131→135）：glCallLists(Short/Int/Float/DoubleBuffer)——LWJGL2 GL11 同签名缓冲族变体，一行委托 GLListBridge 对应变体 |
| src/org/lwjgl/opengl/GL20.java | +1 方法（49→50）：glUniformMatrix4fv(int,boolean,FloatBuffer)——B 项覆盖复核唯一 Bridge→垫片缺口，一行委托 GL20Bridge 同名（LWJGL2 名 glUniformMatrix4 原已齐备，宿主名形态为超集） |
| src/org/lwjgl/opengl/GL13.java | 零改动（7 方法 vs GL13Bridge 7 全覆盖，复核通过） |
| src/nexus/render/opengl/GLListBridge.java | +4 方法（8→12）：glCallLists 缓冲族变体（Short/Int/Float/DoubleBuffer），同 ByteBuffer 形态走 GLDispatch PROFILE_GL11；降级键按方法名共用 → 第二变体调用静默降级（计数照记） |

## 任务 A：列表族接线复核（R2-14 REQUEST #2）

GL11 垫片（R2-2 落地）列表族 8 方法已在位且签名与 LWJGL2 一致：glNewList(int,int)/glEndList()/glCallList(int)/glGenLists(int):int/glDeleteLists(int,int)/glIsList(int):boolean + glCallLists(…,ByteBuffer)/glListBase(int)——全部一行委托 GLListBridge。本轮仅补 glCallLists 其余 4 缓冲变体（见上表）。**REQUEST #2 闭环。**

## 覆盖矩阵（B 项，以 R2-2 矩阵为基准 + 本轮补齐后）

| Bridge 侧 | 方法数 | 垫片侧 | 状态 |
|-----------|-------|--------|------|
| GL11Bridge | 123 | GL11 全委托（矩阵/立即/状态/纹理/光照雾/查询/像素/客户端数组） | ✅ 零缺口 |
| GL13Bridge | 7 | GL13 7 方法（多重纹理 4 + 压缩纹理 2 + clientActive 1） | ✅ 零缺口 |
| GL20Bridge | 50 | GL20 49→50（R3-3 补 glUniformMatrix4fv） | ✅ 零缺口 |
| GLListBridge | 8→12 | GL11 列表族 8→12（R3-3 补 4 缓冲变体） | ✅ 零缺口 |
| **合计** | **192** | GL11 135 + GL13 7 + GL20 50 = **192** | **双向零缺口** |

复核方法：脚本正则提取 4 桥 + 3 垫片全静态签名（参数类型归一化 java.nio. 前缀），集合差比对（/tmp/r3a3/cmp 思路）。返型不匹配 0。

## GAP 清单（LWJGL2 GL11 常用面，Bridge 侧亦缺 → 非本轮领地，待 GL11Bridge 扩面后垫片同构补一行）

1. **模板面**（任务点名）: glStencilOp(int,int,int) / glStencilFunc(int,int,int) / glStencilMask(int)
2. **glRect 族**（任务点名）: glRectd/f/s/i（4 标量 + 2 缓冲形态）
3. glNormal3 部分缺: glNormal3i/3b/3s（已有 3d/3f）
4. glRasterPos 部分缺: 2d/2s、3d/3f/3i/3s、4d/4f/4i/4s（已有 2f/2i）
5. glTexCoord 部分缺: 1d/1f/1i/1s、2i/2s、3d/3i/3s、4d/4i/4s（已有 2d/2f/3f/4f）
6. 双精度矩阵族: glRotated/glScaled/glTranslated/glLoadMatrixd/glMultMatrixd
7. glTexParameterf / glTexParameter(FloatBuffer)
8. glTexGen* 纹理坐标生成族（旧动画路径）
9. glLogicOp / glCopyPixels / glArrayElement / glInterleavedArrays
10. 求值器族 glMap1*/glMap2*/glEvalCoord*/glMapGrid*（GLU NURBS）
11. 拾取名族 glRenderMode/glSelectBuffer/glInitNames/glLoadName/glPushName/glPopName/glFeedbackBuffer/glPassThrough
12. 查询: glGetBoolean/glGetDouble/glGetClipPlane
13. 像素传输: glPixelTransferf/i/glPixelZoom/glPixelMap*
14. 边缘/索引时代: glEdgeFlag/glIndexMask/glIndex*/glClearIndex/glAccum
15. 缓冲变体: glDrawElements(Short/Int/FloatBuffer)、glReadPixels(非 ByteBuffer)、glGetTexImage(非 ByteBuffer)、glVertex/glColor s/b/ui/us 标量变体

## 纯 JVM 自测（C 项，无宿主，/tmp/r3a3_main/R3ShimListCheck.java）

14 代表方法：列表族全 6 + glCallLists(Byte/IntBuffer) + glListBase + glDeleteLists + glBegin(GL_TRIANGLES)/glVertex3f/glEnd + glBlendFunc + glFogf + glColor4f + glUniformMatrix4fv(R3-3 新增)。
- 断言：零异常（Throwable 全捕获）；降级日志落面（捕获 stdout 计 F12-GL-DEGRADE 行数=15，9 方法名含于断言）；降级缺省语义 glGenLists→0、glIsList→false；常量抽查 10 个（GL_POINTS=0x0000、GL_TRIANGLES=0x0004、GL_QUADS=0x0007、GL_COMPILE=0x1300、GL_COMPILE_AND_EXECUTE=0x1301、GL_LIST_BIT=0x00020000、GL_UNSIGNED_INT=0x1405、GL_SRC_ALPHA=0x0302、GL13.GL_TEXTURE1=0x84C1、GL20.GL_CURRENT_PROGRAM=0x8B8D）；无自转发递归 probeAndDescribe()=全 absent。
- 输出（exit 0）：
```
[R3-3-LIST-CHECK] listFamily=true degradeLines=15 semantics=true const=true probeNoSelfShadow=true forwarded=0 degraded=16 dispatch profiles[GL11=absent GL13=absent GL20=absent] forwarded=0 degraded=16 (loggedMethods=15 silentAfterLog=1) => PASS
```
- 降级日志证据（/tmp/r3a3_main/R3ShimListEvidence.java 直打印）：
```
[WARN] [NexusLoader] F12-GL-DEGRADE GL11#glNewList: host carries no LWJGL GL class; legacy fixed-pipeline call is a no-op (render mod degrades, not crashes)
[WARN] … GL11#glEndList / GL11#glCallList / GL11#glGenLists / GL11#glIsList / GL11#glCallLists / GL11#glListBase / GL11#glDeleteLists / GL20#glUniformMatrix4fv …（同句式）
[R3-3-EVIDENCE] dispatch profiles[GL11=absent GL13=absent GL20=absent] forwarded=0 degraded=10 (loggedMethods=9 silentAfterLog=1)
```
（silentAfterLog：glCallLists 第二缓冲变体按方法名共键，首记后静默降级——计数 16>15 证实两变体均落降级。）

## 编译验证（D 项）

`/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -cp "lib/*" -sourcepath src -d /tmp/r3a3/classes <org/lwjgl 全 10 文件 + nexus/render/opengl 全 9 文件>` → exit 0（仅既有 mixin 处理器 note + implicit-compile warning，与 R2-2 基线一致）。

## 决策记录

1. 列表族 6 方法不加重复接线：R2-2 已按 R2-14 REQUEST #2 落地，本轮复核签名后仅记档，不重复改写（避免无意义 churn）。
2. glUniformMatrix4fv 入 GL20 垫片：B 项复核唯一 Bridge→垫片缺口；非 LWJGL2 原名（LWJGL2 用 glUniformMatrix4，两名齐备）但为宿主名超集，零冲突风险。
3. glCallLists 缓冲族 4 变体入 GLListBridge+GL11 垫片：两文件均名下，LWJGL2 同签名字形批次形态；GLDispatch 按方法名记账故变体间共享一次性日志，行为与既有 ByteBuffer 形态一致。
4. GL11Bridge/GL13Bridge/GL20Bridge/GLConstants 非名下，GAP 清单只记不实现。

## REQUESTS

1. → GL11Bridge 领地代理（R1-13/R2-2 后续轮）: GAP 清单 #1/#2（模板面 glStencilOp/glStencilFunc/glStencilMask、glRect* 族）为任务点名的 LWJGL2 常用面，建议优先扩面；桥侧落地后 GL11 垫片可同构一行委托补齐（本轮矩阵已留位）。
2. → GL11Bridge 领地代理: 双精度矩阵族/glTexGen*/拾取名族等次级 GAP 按真 mod 需求排期（GAP 清单 #3-#15）。
3. → 主代理: R2-14 REQUEST #2 已闭环（列表族接线复核通过 + 缓冲族补面），无遗留阻塞。
