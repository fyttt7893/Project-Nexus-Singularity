# Round 5 Agent 11 (SA-5.11) — R5-11: GL 求值器族按需评估 + Bridge 面收口

STATUS: DONE

任务：
- A: 求值器配套 glEvalMesh/glEvalPoint 真需求确证 ✅（零语料引用，不补）
- B: GL11/GL13/GL20/GLListBridge 四桥签名对照 LWJGL2 官方 javadoc ✅（15 方法抽样 + 452 签名全量提取；修 26 方法）
- C: F12-GL-MATRIX 计数面与 acceptance 行联动复核 ✅（计数面与 R4-11 逐字节一致）
- D: 编译验证 + 纯 JVM 自测 ✅（javac exit 0；R5-11-AUDIT-CHECK PASS exit 0；F12-GL-MATRIX 回归 PASS exit 0）

## A. 求值器真需求确证（评估结论：零语料引用，不补）

常量池扫描（python 正则 glEvalMesh\w*|glEvalPoint\w*|glMap1\w*|glMap2\w*|glEvalCoord\w*|glMapGrid\w* + 弱证据 GL_MAP1_*/GL_MAP2_*/GL_AUTO_NORMAL，/tmp/r5a11/evalscan.py + evalscan2.py 嵌套归档递归 3 层）：

| 语料根 | 容器 | class 条目 | 可读性 |
|---|---|---|---|
| data/component_pool | 66 | 68,795 | 0 损坏 |
| data/components | 75 | 61,364 | 0 损坏 |
| data/external | 11 | 11,197 | 0 损坏 |
| data/heavy_pool | 8 | 8,196 | 0 损坏 |
| /tmp/nexus_modpack（两批次 extracted/merged/slots） | 185（初扫时） | — | 0 损坏 |
| /home/z/my-project/upload 遗 mods（Morph/PortalGun/SRParasites/slimefun/BTWMod4/MITE/file.zip/崩溃包） | 15 | 13,250 | 0 损坏 |

- 初扫（13:00，/tmp/nexus_modpack 尚在）：360 容器 + 976 嵌套归档 → **零命中**；事后 runner 回收了 /tmp/nexus_modpack（仅剩 LATEST+runner.lock），复扫 175 容器仍零命中（两次独立取证一致）。
- upload 的 mods.7z.001-007 分卷（~354MB）无 7z 工具链不可解压；raw 字节扫描零命中（LZMA 压缩下仅 store 模式可见——弱证据，已注明）。
- **评估结论：glEvalMesh1/2、glEvalPoint1/2 零语料引用，不补**；R4-11 已落的 12 求值器方法（glMap1*/glMap2*/glEvalCoord*/glMapGrid*）保留为超集保险（同样零引用）。双向零缺口声明（Bridge=垫片）不变。

## B. Bridge 面收口审计（LWJGL2 官方 javadoc 对照）

证据源：legacy.lwjgl.org 官方 javadoc（GL11/GL13/GL20.html 抓取至 /tmp/r5a11/），提取 452 条签名（GL11 317 / GL13 34 / GL20 98）+ javadoc.lwjgl.org（LWJGL3 宿主形态核对）。全量 diff（/tmp/r5a11/diff.py）+ 15 方法抽样：

| # | 桥侧（抽样方法） | LWJGL2 官方 | 结论/动作 |
|---|---|---|---|
| 1 | GL11Bridge.glDrawElements(int,int,int,ByteBuffer) | 同签名 | ✅ 一致 |
| 2 | （缺）glDrawElements(int,IntBuffer) | glDrawElements(int,Byte/Int/ShortBuffer) | 🔧 补 +3（MC 1.7-1.8 Tessellator 热路径） |
| 3 | GL11Bridge.glVertexPointer(int,int,int,ByteBuffer) | 同签名 | ✅ 一致 |
| 4 | GL11Bridge.glVertexPointer(int,int,int,FloatBuffer)（超集形） | glVertexPointer(int,int,FloatBuffer)（无 type 参） | 🔧 补 +4（Float/Double/Int/Short） |
| 5 | GL11Bridge.glColorPointer(int,int,int,FloatBuffer)（超集形） | glColorPointer(int,int,Float/DoubleBuffer) | 🔧 补 +2 |
| 6 | GL11Bridge.glNormalPointer(int,int,FloatBuffer)（超集形） | glNormalPointer(int,Byte/Float/Double/IntBuffer) | 🔧 补 +4 |
| 7 | GL11Bridge.glTexCoordPointer(int,int,int,FloatBuffer)（超集形） | glTexCoordPointer(int,int,Float/Double/Int/ShortBuffer) | 🔧 补 +4 |
| 8 | GLListBridge.glCallLists(int,int,XBuffer)（超集形） | glCallLists(Byte/Int/ShortBuffer)（单缓冲参） | 🔧 补 +3（GLListBridge，宿主 GL11C 同名直转） |
| 9 | GL11Bridge.glPixelMap(int,Int/ShortBuffer)（名偏差） | glPixelMapu(int,Int/ShortBuffer) | 🔧 补 +2（官方名，宿主 glPixelMapuiv/usv 双名兜底） |
| 10 | GLListBridge.glGenLists(int)→int | 同签名 | ✅ 一致 |
| 11 | GLListBridge.glIsList(int)→boolean | 同签名 | ✅ 一致 |
| 12 | GL13Bridge.glCompressedTexImage2D(8 参含 imageSize) | glCompressedTexImage2D(7 参 ByteBuffer) | 🔧 补 +1（+SubImage2D 8 参同修） |
| 13 | GL13Bridge.glActiveTexture(int) | 同签名 | ✅ 一致 |
| 14 | GL20Bridge.glVertexAttribPointer(显式 type 形) | glVertexAttribPointer(int,int,boolean,int,Float/DoubleBuffer) | 🔧 补 +2（type 按缓冲推断） |
| 15 | GL20Bridge.glShaderSource(int,CharSequence) | 同签名 | ✅ 一致 |

全量对照面（修复前 → 修复后）：GL11 匹配 192→214（+22）、GL13 5→7（+2）、GL20 40→42（+2），合计 +26。
关键发现：LWJGL2 真实面并非全 GL1.1 标量族（glVertex2s/3s/4s、glColor3i/s/ui/us、glIndex*、glRasterPos*s、glTexCoord*i/s、glLoadMatrixd 等 LWJGL2 官方面**不存在**——R4-11 的这类加面是超集，零冲突保留）。既有 (n,type,buffer) 形 glCallLists、(count,type,buffer) 形 glDrawElements 同为超集保留（只加不改既有纪律）。

### 名下改动（只加不改既有）

| 文件 | 改动 |
|---|---|
| src/nexus/render/opengl/GL11Bridge.java | +19（R5-11 尾节：glDrawElements 单整参缓冲 ×3、glVertexPointer/ColorPointer/NormalPointer/TexCoordPointer 类型推断形 ×14、glPixelMapu ×2） |
| src/nexus/render/opengl/GLListBridge.java | +3（glCallLists 官方单缓冲形） |
| src/nexus/render/opengl/GL13Bridge.java | +2（glCompressedTexImage2D 7 参 / glCompressedTexSubImage2D 8 参，imageSize 由缓冲推断） |
| src/nexus/render/opengl/GL20Bridge.java | +2（glVertexAttribPointer Float/Double 无 type 形） |
| src/org/lwjgl/opengl/GL11.java | +22（一行委托同名桥方法，含 glCallLists ×3 经 GLListBridge） |
| src/org/lwjgl/opengl/GL13.java | +2 |
| src/org/lwjgl/opengl/GL20.java | +2 |

## 覆盖矩阵（双向零缺口，/tmp/r5a11/parity.py）

| Bridge 侧 | 方法数 | 垫片侧 | 状态 |
|---|---|---|---|
| GL11Bridge + GLListBridge | 253 + 15 = 268 | GL11 268 | ✅ 零缺口（onlyBridge=0 onlyShim=0） |
| GL13Bridge | 9 | GL13 9 | ✅ 零缺口 |
| GL20Bridge | 52 | GL20 52 | ✅ 零缺口 |
| **合计** | **329**（303→329） | **329** | **双向零缺口**（R4-11 声明保持） |

## C. F12-GL-MATRIX 计数面 ↔ acceptance 行联动复核

- OpenGLRendererBridge.acceptanceLine() 输出 `[F12-GL-MATRIX] forwarded=N degraded=M`（GLDispatch 公共计数器）。
- scripts/gate_literals.sh:58 `LIT_F12_GL_MATRIX='[F12-GL-MATRIX]'`（方括号=正则元字符，grep -qF 固定串）；scripts/acceptance_v8.sh:150-156 独立 JVM 跑 main → logs/f12_gl_matrix.out → check 第 3 参附加 grep 目标，java/类缺失输出无证据行判 FAILED 不 SKIP。
- 新增方法不进 acceptance 序列 → 计数面与 R4-11 逐字节一致：`[F12-GL-MATRIX] forwarded=0 degraded=61`（loggedMethods=51 silentAfterLog=10），`[F12-ACCEPTANCE] ... glMatrix=true glConst=true glEvidence=true => PASS`。联动完好，无漂移。

## D. 编译验证 + 纯 JVM 自测

编译（tools/jdk21/bin/javac，org/lwjgl/opengl 7 + input 2 + util/vector 3 + nexus/render/opengl 9）：exit 0，仅既有 mixin 处理器 note + implicit-compile warning 基线（与 R2-2/R3-3/R4-11 一致）。

新增方法降级语义自测（/tmp/r5a11/main/R5AuditCheck.java，26 方法全经垫片反射调用 = 二进制兼容面直接证据）：
```
[R5-11-AUDIT-CHECK] noThrow=true calls=26 degradedDelta=26 loggedMethodDelta=10 forwardedDelta=0
  bridgeMirror=true noSelfForward=true profiles[GL11=absent GL13=absent GL20=absent] => PASS   (exit 0)
```
- degradedDelta=26：26 调全部降级一次；loggedMethodDelta=10：新方法名键（10 个名）各落一条 F12-GL-DEGRADE，共键变体静默降级（既有语义）。
- F12-GL-MATRIX 回归（独立 JVM，OpenGLRendererBridge main）：exit 0，计数面见 C 节（零漂移）。

## 决策记录

1. glDrawElements/glCallLists 单缓冲形直转宿主同名（LWJGL3 GL11C 实测有 (int,ByteBuffer)/(int,IntBuffer)/(int,ShortBuffer)/单缓冲 glCallLists 形，类型由缓冲推断——与 LWJGL2 语义同构）。
2. Pointer 族类型推断形在桥侧推断 GL_FLOAT/GL_DOUBLE/GL_INT/GL_SHORT/GL_UNSIGNED_BYTE 后按既有 4 参形转发；glNormalPointer(DoubleBuffer) 宿主 LWJGL3 无形 → 降级吞掉（不崩溃）。
3. glPixelMapu 沿用既有双名兜底模式（宿主 glPixelMapuiv/glPixelMapusv → LWJGL2 原生名 glPixelMapu）。
4. 抽样外的 LWJGL2 低频面（glAreTexturesResident/glBitmap/glColorMaterial/glClearAccum/glEdgeFlagPointer/GL13 转置矩阵族/GL20 unsigned-boolean 顶点属性形等）零语料引用，不扩面（见 REQUESTS）。

## REQUESTS

1. → GL11Bridge 领地代理（后续轮）: 抽样外 LWJGL2 官方面存量仍有 ~99 缺口（GL11 89 / GL13 25 / GL20 48，多为低频 long 偏移形态与 1D/3D 变体），全部零语料引用；真 mod 需求出现时同构扩面即可（优先级：glColorMaterial > glEdgeFlagPointer > GL20 unsigned-boolean glVertexAttribPointer 形）。
2. → 主代理: R4-11 REQUEST #1 求值器配套评估闭环：glEvalMesh1/2、glEvalPoint1/2 全语料零引用（360+175 容器两次独立扫描），不补；R4-11 的 12 求值器方法保留超集。本轮 +26 方法后双向零缺口 329=329 保持，F12 计数面/acceptance 联动零漂移。
