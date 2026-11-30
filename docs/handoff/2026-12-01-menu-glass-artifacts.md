# 接手卡 · 2026-12-01 · 页头胶囊菜单：形变已做出，玻璃边缘有一层"更大的面板"没解释掉

> 给下一次会话 / 换人接手用。**本页是最新那份**（旧卡只作历史读）。
> 规则 → [AGENTS.md](../../AGENTS.md) + [app/AGENTS.md](../../app/AGENTS.md)｜
> 需求批与回执 → [plan-req-2026-11-30.md](../plan-req-2026-11-30.md)｜
> 现状 → [status.md](../dev/status.md)（**停在 apk-m255，比本卡旧**）

## 30 秒

- **代码**：HEAD `c858474`（`main` = `origin/main`，工作区干净）。
- **最新包**：`apk-m257`（commit `c858474`），本地 `artifacts/app-v208-c858474.apk`
  （sha256 `a2229839…d6bc`，BUILD_ID `c858474…`，签名 `55:E0:C6:…:0B:E7`）。
- **做完了**：菜单从页头 40dp 胶囊圆**真实形变**展开（方案 C：顶边与圆的上顶点相切）、
  **收回动画**（240ms）、材质用 `fillColor` 做浓度渐变、锚点由页头提供、诊断日志三行。
- **卡住的**：菜单面板**外侧**有一圈比面板更大的、看起来不透明的层（用户截图右侧可见），
  所以"高光圈"看着像在面板内部。上一轮"底片云/折射白晕"的解释被用户否掉。
- **下一件事**：先把那圈 `≈12dp` 的层定位并修掉，再谈曲线。

## 用户两次更正（务必记住）

1. **"光晕"解释不成立**：截图里菜单面板**右侧**能明显看出有**一层不透明的面板比玻璃面板更大**。
2. **参考不是实心卡**：系统相册的菜单**也是液态玻璃**，不是纯色白卡。

## 已经拍板 / 已实现（别再重提）

| 项 | 结论 |
|---|---|
| 形变几何 | 方案 C：菜单**顶边 = 胶囊圆顶边**（`targetTopPx = anchor.top`），形变时顶边不插值；右沿对齐圆右沿；宽度/高度/左沿插值 |
| 锚点 | `DetailHeader` 在缩放层**外**量 40dp 圆（`positionInWindow` + 布局尺寸），经 `LocalCapsuleAnchor` 给页面；页面不再自己量（`boundsInWindow` 会带按压缩放） |
| 页头胶囊 | 菜单开着时整颗圆淡出（120ms）；`closing` 一开始就淡回来，面板缩到 40dp 时正好接上 |
| 收回 | `dismiss()` 只置 `closing`；宿主把 p 1→0（`MorphRetract=240ms` + `Decelerate`），完事 `finishDismiss()` 才清 spec；收回期间条目不可点 |
| 材质 | 面板全程用**共享的** `LiquidGlassSpec.Default`；面浓度用 `fillColor = surface.copy(alpha = 0→0.487)`（等价 faceWhite 0.22→0.60）。**不能**每帧新建 spec（`LiquidGlass.kt` 明确警告会每帧重建着色器） |
| 曲线 | `Motion.Morph=360` + `MorphCurve=FastOutSlowIn`（**待换**，见 #2） |
| 日志 | `ui 胶囊菜单形变 起点=(…) 终点=(…) 360ms`、`ui 胶囊菜单形变 完成 帧=N`、`ui 胶囊菜单收回 240ms`、锚点为空时一行警告 |

## 未解决 #1：面板外那圈"更大的面板"（第一优先）

**用户现像**：面板右侧/外侧有一层不透明的、比面板更大的东西；亮线（rim）因此像在面板内部。

**我从用户截图量的（1152×2560 的截图，面板右沿 x≈1077）**：

| 位置 | 数值 |
|---|---|
| y=760，面板内 | 250–254 |
| y=760，x=1074–1080 | 掉到 243–247（边缘） |
| y=760，x=1082–1116 | **平坦 245–246（约 35px ≈ 10dp）** |
| y=900，面板内 | 251 |
| y=900，x=1080–1118 | **平坦 241–243（约 38px ≈ 11dp）** |
| 顶部 | 面板顶边 y≈720；y=664–716 是一条 234–244 的带 |

要点：**那圈东西是"平的"**——不是模糊投影的渐变，而是一层有硬外沿的表面。宽度 ≈ **12dp**，
正好等于 `GlassBlur`（`pad`）。

**头号嫌疑**（下一步就查它）：`GlassSurface` 的结构是

```
Box(modifier)                                  // 外层，不裁
  ├─ shadow: matchParentSize().blur(14dp)      // 面板大小
  ├─ Box(matchParentSize().clip(shape))        // 裁到面板形状
  │    └─ Box(matchParentSize().expandForBlur(pad) + graphicsLayer{renderEffect})
  │         └─ Canvas(fillMaxSize().blur(GlassBlur)) { drawLayer(frost) }
  ├─ rim: matchParentSize().clip(shape)
  └─ content()                                 // 不裁；我们加的 Box 只 clipToBounds
```

`expandForBlur(pad)` 把子节点量成**面板 + 2×pad**、放在 (-pad,-pad)，再挂 `renderEffect`。
如果这个外扩节点**有 12dp 溢出没被父级 `clip(shape)` 剪掉**，就会露出：
**未加面（没混 `faceWhite`）的 frost** —— 颜色接近页面、外沿是硬的、宽度正好 pad。
这既像"另一块不透明面板"，又把视觉上的"表面"撑大 12dp，于是 rim（在面板边上）看起来内缩。

**待验证 / 修法**（按成本从低到高）：
1. 在 `GlassSurface` 里临时把 `clip` 轮廓画成 1px 红线（或把 `pad` 临时设 0、把 frost 换成纯色），
   一帧截图即可区分"外扩节点溢出未剪" vs "别的层"。
2. 若确认为溢出：给外扩节点的父级加 `clipToBounds()`，或把 `expandForBlur` 的方向改成
   "节点保持面板大小、往里扩"（把 `place(-pad,-pad)` 换成让内容居中但仍在面板内裁），
   或对 `Modifier.blur` 显式指定 `BlurredEdgeTreatment.Rectangle` 后自己补 `clip`。
3. 修完再复验：rim 是否贴边、外侧那层是否消失、**其它所有玻璃面**（按钮/输入区/页头带/底栏）
   有没有被这项改动连带影响。

注意：这层如果真是 12dp 外扩溢出，那它同时解释了上一轮"内部云/白晕"的一部分——泄漏区没有
`faceWhite` 混合，亮度天然比面高。

## 未解决 #2：曲线不够"灵"

实测（我们的左沿位移 px/40ms，360ms `FastOutSlowIn`）：

```
6  24  47  40  24  14  8  4  1      ← 峰值在 120ms，前 80ms 几乎不动
```

参考（系统相册，30fps 逐帧量菜单面积）：`69% → 81% → 89% → 92% → 95% → 98% → 100%`，
前 2–3 帧（≈66–100ms）走完大半，总时长 ≈350ms，**无过冲**。

结论：参考是**强减速**（一上来就走完大半、再慢慢收），我们是 S 形（慢起—快中—慢收）。
建议换 `CubicBezier(0.18, 0.89, 0.32, 1)` 300ms，或 `spring(dampingRatio≈0.9, stiffness≈450)`
（不要明显回弹）；收回同步改 200ms ease-in。**曲线改动与 #1 分开验收**，不要混在一个包里看。

## 参考视频里还有一条可借鉴的

相册菜单是从 ⋮ **长出来**的：展开中顶部有一条"尾巴"（凹角）连着按钮，随后收成圆角。
我们方案 C 是"顶边直线相切"，没有尾巴；要不要跟是另一个设计选择，先不做。

## 本机工具（这次新装出来的，能复用）

本机**没有** ffmpeg / cv2 / PIL / numpy。可用的绕法：

```bash
python3 -m pip download --no-deps --only-binary=:all: -d /tmp/dl imageio-ffmpeg
# 68MB wheel，里面就是静态 ffmpeg；解包后：
FF=/tmp/ff/imageio_ffmpeg/binaries/ffmpeg-linux-x86_64-v9.0.2   # 能解 HEVC
# 精确抽第 N 帧（新版 ffmpeg 没有 -vsync，要用 -fps_mode）：
$FF -i in.mp4 -vf "select=eq(n\,$N)" -fps_mode passthrough -frames:v 1 f.png
# 转原始像素做统计（没有 PIL/numpy，用纯 Python 读 W*H*3）：
$FF -i f.png -f rawvideo -pix_fmt rgb24 f.raw
```

用户的录屏/截图在 `~/.dsh/attachments/...`（只读），需要就拷到 `/tmp`。

## 代码位置

| 文件 | 内容 |
|---|---|
| `app/src/main/kotlin/app/tavern/CapsuleMenu.kt` | 控制器（`spec`/`closing`/`isOpen`/`isClosing`/`finishDismiss`）、`LocalCapsuleAnchor`、`GlassCapsuleMenuHost`（形变/材质/内容裁剪/日志） |
| `app/src/main/kotlin/app/tavern/DetailPage.kt` | `DetailHeader` 量 40dp 圆、`LocalCapsuleAnchor`、`actionAlpha`（开着时淡出、closing 时淡回） |
| `app/src/main/kotlin/app/tavern/ChatScreen.kt`、`CharacterDetailScreen.kt` | 两处入口：`menu.show(anchor = LocalCapsuleAnchor.current, …)` |
| `app/src/main/kotlin/app/tavern/Motion.kt` | `Morph=360`、`MorphCurve=FastOutSlowIn`、`MorphRetract=240` |
| `app/src/main/kotlin/app/tavern/Glass.kt` | `GlassSurface`、`expandForBlur`、`ShadowAlpha=0.10`、`ShadowBlur=14dp`、`GlassBlur=12dp`、`FrostScale=8f`、`GlassFillAlpha=0.34` |
| `app/src/main/kotlin/app/tavern/LiquidGlass.kt` | AGSL（rim/halo/sideShadow；`uInnerShadow` 恒 0）、`Default 0.22 / Menu 0.60 / Sheet 0.66` |

## 下一步（按顺序）

1. 定位并修 #1 那圈 12dp 溢出；一帧截图复验"rim 贴边"。
2. 单独改 #2 曲线（强减速 / spring），单独出包验收。
3. 出包用**新号**（`apk-m257` 的 release 已存在，别复用 tag）；每包三验：
   `tools/verify-apk.sh`、sha256、BUILD_ID（`classes17.dex` 里 grep 提交 sha）。
4. 真机复验项：形变起点 `140×140`、`完成 帧=N`（360ms 正常 ~20 帧）、
   rim 是否贴边、收回动画、其它页面的玻璃面没被带坏。

## 不要重蹈的覆辙

- 不要把"内部阴影/光圈内缩"再归因为"底片云 / 折射白晕"——用户已用右侧更大的面板否掉。
- 不要把参考说成"实心白卡"——它也是液态玻璃。
- 不要每帧新建 `LiquidGlassSpec`（着色器会每帧重建）；不要改共享的面档去"修菜单"。
- 本机 `:app` 编不了（无 Android SDK / kotlinc，`assembleDebug` 会 OOM）；CI 失败先看
  `ci-log-android` / `ci-log-jvm` release 里的 `build-<sha>.log`（不是 apk 的 release）。

## 建议的 skills

| skill | 为什么 |
|---|---|
| `diagnosing-bugs` | 这类裁剪/层级问题必须先做出可观测证据（截图像素扫描、红线调试），不能靠猜 |
| `verification-before-completion` | 本机编不了 `:app`，任何"好了"都得 CI + 真机截图 |
| `handoff` | 下次交接照它写一页 |
