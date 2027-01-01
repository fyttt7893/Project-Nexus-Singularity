# Round 4 Agent 11 (SA-4.11) — R4-11: GL11Bridge 扩面（R3-3 GAP 清单 15 项）

STATUS: DONE

任务：
- A: GL11Bridge 补 R3-3 GAP 清单 15 项 ✅（+111 方法，全部经 GLDispatch 转发宿主 GL11C，无宿主降级日志+安全默认值）
- B: GL11 垫片同步补一行委托方法 ✅（+111，只加不动既有；GL13/GL20/GLListBridge/GLDispatch/GLConstants 零改动）
- C: Bridge 方法数 = 垫片方法数双向零缺口 ✅（192→303 = 303，脚本集合差 0）
- D: 纯 JVM 自测 ✅（R4-11-GAP-CHECK PASS exit 0；F12-GL-MATRIX 回归 PASS exit 0）
- E: 编译验证 org/lwjgl/opengl + nexus/render/opengl ✅（javac exit 0，仅既有 mixin note + implicit-compile warning 基线）

## 名下改动

| 文件 | 改动 |
|------|------|
| src/nexus/render/opengl/GL11Bridge.java | +111 方法（123→234）：GAP 15 项全落地，尾部 R4-11 扩面 15 小节；异名宿主按既有 glGetInteger→glGetIntegerv 双名兜底模式 |
| src/org/lwjgl/opengl/GL11.java | +111 方法（135→246）：一行委托 GL11Bridge 同名同签名，只加不动既有 |
| GL13Bridge/GL20Bridge/GLListBridge/GLDispatch/GLConstants | 零改动（名下但无需变更） |

## GAP 15 项落面明细（LWJGL2 同签名，+111）

| # | GAP 项 | 新增方法（数） | 宿主名映射 |
|---|--------|--------------|-----------|
| 1 | 模板面 | glStencilOp/glStencilFunc/glStencilMask（3） | 同名直转 |
| 2 | glRect 族 | 4 标量 + 4 缓冲形态（8） | 缓冲形态宿主 glRectdv/fv/iv/sv → LWJGL2 名兜底 |
| 3 | glNormal3 详面 | 3b/3s/3i（3） | 同名直转 |
| 4 | glRasterPos 详面 | 2d/2s、3d/3f/3i/3s、4d/4f/4i/4s（10） | 同名直转 |
| 5 | glTexCoord 详面 | 1d/1f/1i/1s、2i/2s、3d/3i/3s、4d/4i/4s（12） | 同名直转 |
| 6 | 双精度矩阵族 | glRotated/glScaled/glTranslated/glLoadMatrixd/glMultMatrixd（5） | 同名直转（LWJGL3 同名） |
| 7 | glTexParameter 补面 | glTexParameterf + glTexParameter(FloatBuffer)（2） | 向量形态宿主 glTexParameterfv → glTexParameter |
| 8 | glTexGen 族 | glTexGeni/glTexGenf + glTexGen(Float/IntBuffer)（4） | 向量形态宿主 glTexGenfv/iv → glTexGen |
| 9 | 逐元/复制/交叉数组 | glLogicOp/glCopyPixels/glArrayElement + glInterleavedArrays×2（5） | 同名直转 |
| 10 | 求值器族 | glMap1d/f、glMap2d/f、glEvalCoord1d/f、glEvalCoord2d/f、glMapGrid1d/f、glMapGrid2d/f（12） | 同名直转 |
| 11 | 拾取名族 | glRenderMode:int、glSelectBuffer(IntBuffer)、glInitNames/glLoadName/glPushName/glPopName、glFeedbackBuffer、glPassThrough（8） | 同名直转；glRenderMode 降级缺省 0（无命中） |
| 12 | 查询补面 | glGetBoolean(ByteBuffer)/glGetDouble(DoubleBuffer)/glGetClipPlane（3） | 宿主 glGetBooleanv/glGetDoublev → LWJGL2 名兜底 |
| 13 | 像素传输 | glPixelTransferf/i、glPixelZoom、glPixelMap(Float/Int/ShortBuffer)（6） | 映射宿主 glPixelMapfv/uiv/usv → glPixelMap |
| 14 | 边缘/索引时代 | glEdgeFlag、glIndexMask、glIndexd/f/i/s、glClearIndex、glAccum（8） | 同名直转 |
| 15 | 缓冲变体 | glDrawElements(Short/Int/FloatBuffer)、glReadPixels(Int/Short/Float/DoubleBuffer)、glGetTexImage(Int/Short/Float/DoubleBuffer)、glVertex2s/3s/4s、glColor3b/3s/3ui/3us/4b/4s/4ui/4us（22） | 同名直转 |

## 覆盖矩阵（C 项，脚本集合差比对 /tmp/r4a11/cmp.py，参数类型归一化）

| Bridge 侧 | 方法数 | 垫片侧 | 状态 |
|-----------|-------|--------|------|
| GL11Bridge | 123→234 | GL11（经 GL11Bridge 全量 + GLListBridge 列表族）135→246 | ✅ 零缺口 |
| GL13Bridge | 7 | GL13 7 | ✅ 零改动零缺口 |
| GL20Bridge | 50 | GL20 50 | ✅ 零改动零缺口 |
| GLListBridge | 12 | （并入 GL11 行） | ✅ 零改动零缺口 |
| **合计** | **192→303** | GL11 246 + GL13 7 + GL20 50 = **303** | **双向零缺口**（onlyBridge=0 onlyShim=0 retMismatch=0） |

## 纯 JVM 自测（D 项，无宿主 /tmp/r4a11/main/R4GapCheck.java）

111 新方法全量经 GL11 垫片→桥→GLDispatch 调用 + glRenderMode 语义复查，断言零异常、降级日志落面、计数记账、缺省语义、无自转发：
```
[R4-11-GAP-CHECK] noThrow=true calls=112 degradeLines=95 semantic(renderMode=0)=true names=true accounting=true probeNoSelfShadow=true dispatch profiles[GL11=absent GL13=absent GL20=absent] forwarded=0 degraded=112 (loggedMethods=95 silentAfterLog=17) => PASS   (exit 0)
```
- degradeLines=95 = 111 新调用按方法名共键后的一次性 F12-GL-DEGRADE 行数（16 次共键变体静默降级，与 glCallLists 先例同语义）。
- 安全缺省：glRenderMode→0（拾取分支走"无命中"）；其余新方法均 void 吞掉。
- F12-GL-MATRIX 计数面回归（独立 JVM，nexus.render.opengl.OpenGLRendererBridge main，exit 0）：
```
[F12-GL-MATRIX] survived=true constOk=true ... forwarded=0 degraded=61 (loggedMethods=51 silentAfterLog=10)
[F12-GL-MATRIX] forwarded=0 degraded=61
[F12-ACCEPTANCE] ... glMatrix=true glConst=true glEvidence=true => PASS
```

## 编译验证（E 项）

`tools/jdk21/bin/javac -encoding UTF-8 -cp "lib/*" -sourcepath src -d /tmp/r4a11/classes`（org/lwjgl/opengl 全 7 + org/lwjgl/input 2 + org/lwjgl/util/vector 3 + nexus/render/opengl 全 9）→ exit 0，仅既有 mixin 处理器 note + implicit-compile warning（R2-2/R3-3 基线一致）。

## 决策记录

1. glRect 缓冲形态按 LWJGL2 全族 4 变体落地（GAP 文本"2 缓冲形态"记少）：glRectd(DoubleBuffer)/glRectf(FloatBuffer)/glRecti(IntBuffer)/glRects(ShortBuffer) 皆 LWJGL2 真实签名，超集零冲突。
2. 异名宿主沿用既有双名兜底模式（glGetIntegerv→glGetInteger 同构）：glRectdv→glRectd、glTexParameterfv→glTexParameter、glTexGenfv/iv→glTexGen、glGetBooleanv→glGetBoolean、glGetDoublev→glGetDouble、glPixelMapfv/uiv/usv→glPixelMap；无宿主时只落一条 LWJGL2 名键降级日志。
3. glLoadMatrixd/glMultMatrixd 单名直转：LWJGL3 GL11C 同名同签名，无需兜底；LWJGL2 原生宿主若缺名走降级不崩溃。
4. glSelectBuffer 取单参 IntBuffer 形态：LWJGL2/MC 1.8-1.12 旧拾取路径（EntityRenderer.getMouseOver）实测字形。
5. 求值器族只落 GAP 点名的 glMap1*/glMap2*/glEvalCoord*/glMapGrid* 12 方法；glEvalMesh*/glEvalPoint* 非 GAP 范围未加（超集候选，见 REQUESTS）。

## REQUESTS

1. → GL11Bridge 领地代理（后续轮）: 求值器配套 glEvalMesh1/2、glEvalPoint1/2 与 glEdgeFlagPointer/glIndexPointer 客户端数组仍未入面（非 R3-3 GAP 点名范围）；真 mod 需求出现时同构扩面即可。
2. → 主代理: R3-3 REQUEST #1/#2 全部闭环（GAP 15 项 111 方法双向零缺口落面），无遗留阻塞。
