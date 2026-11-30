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

## 已定 #1：面板外那圈"更大的板" = **菜单的投影**（12-01 已修，等复验）

**用户现像**：面板右侧/外侧有一层比面板更大的东西，亮线（rim）因此像在面板内部。

**两次误判（都写在这里，别再走回去）**：

1. 先归因"底片云 / 折射白晕"——用户否掉（右侧那块比面板大）。
2. 再归因"`expandForBlur(pad)` 的 12dp 溢出没被 `clip(shape)` 剪掉"——**错**。
   反证：动作单（`LiquidGlassSpec.Sheet`，faceWhite 0.66，同一套着色器）外侧干干净净。
   如果 pad 圈会漏出来，面更实的动作单只会更明显。→ 着色器那圈确实被裁剪挡住了。
   （`LIQUID_AGSL` 的 `return half4(half3(rgb), 1.0)` 仍然写得不干净：形状外也铺 face/tint。
   留着当清理项，**不是**这个症状的原因。）

**真因**：菜单是唯一 `shadow = true` 的**面板**（动作单 `shadow = false`，[ActionSheet.kt:226](../../app/src/main/kotlin/app/tavern/ActionSheet.kt)）。
`ShadowAlpha = 0.10`、`ShadowBlur = 14dp` 的投影贴着面板，最暗处（≈5%）**正好落在面板边缘**，
向外缓慢衰减 → 眼睛读成"玻璃背后还有一块更大的板"，亮线自然显得内缩。

**证据（差分法，比单帧靠谱）**：同一段录屏里取"菜单关着"和"菜单开着"两帧逐像素相减，
页面自身的明暗被减掉，面板外唯一新增的东西是**变暗**：

| x（面板右沿≈1010，4.28px/dp） | 1012 | 1016 | 1024 | 1036 | 1044 | 1052 | 1060 | 1068 | 1072 |
|---|---|---|---|---|---|---|---|---|---|
| 开 − 关 | **−11** | −9 | −7 | −6 | −3 | −4 | −3 | −2 | −1 |

跨度 1012→1072 = 60px ÷ 4.28 = **正好 14dp = `ShadowBlur`**；边缘 −11 级 ≈ 0.10 模糊后的一半。
之前量的"硬外沿"是**页面自己的暗边**（关着的那帧同位置也是 250→230），单帧下结论被它骗过一次。

**修法（已进 `apk-m258`）**：菜单 `shadow = false`，和动作单一致 —— 靠"玻璃面 + 亮线"分层。
若复验后觉得"浮不起来"，下一刀再给一档**更紧**的投影（6dp 量级，需要给 `GlassSurface` 加模糊倍数参数），
别把"去掉"和"收紧"混在一个包里验。

**复验口径**：打开菜单，面板外侧应**一点边都没有**（连 1dp 的灰边都不该有）。
日志里有对照：`胶囊菜单 面板=728x483 玻璃外扩=42px 投影=关（原先 60px/10%）`。
若还有边：量它是 ~42px（→ 玻璃外扩，下一个嫌疑）还是 ~60px（→ 投影没生效）。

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

1. **等 `apk-m258` 的真机复验**：#1（面板外那圈）应消失。看日志
   `胶囊菜单 面板=… 玻璃外扩=42px 投影=关（原先 60px/10%）` 确认跑的是这一版。
2. 若还有边：量宽度 —— ~42px = 玻璃外扩（下一个嫌疑是 `expandForBlur`），
   ~60px = 投影没生效（检查 `shadow = false` 有没有被别处覆盖）。
3. 单独改 #2 曲线（强减速 / spring），单独出包验收，别和 #1 混。
4. 出包用**新号**（`apk-m257`/`apk-m258` 的 release 已存在，别复用 tag）；每包三验：
   `tools/verify-apk.sh`、sha256、BUILD_ID（`classes17.dex` 里 grep 提交 sha）。
5. 真机复验项：形变起点（`DetailActionHeight` = 154px）、`完成 帧=N`（360ms 正常 ~20 帧）、
   面板外无灰边、收回动画、其它页面的玻璃面没被带坏。

## 不要重蹈的覆辙

- 不要把"内部阴影/光圈内缩"再归因为"底片云 / 折射白晕"——用户已用右侧更大的面板否掉。
- **不要再用单帧（尤其录屏裁图）下"这层是谁"的结论**。正确做法：同一段录屏取
  "面板关/开"两帧**逐像素相减**（页面自身的明暗会被减掉），或者要一张原生分辨率截图。
  HEVC 录屏 4 级以内的差异全是压缩噪声；"硬外沿"也可能是页面自己的暗边。
- 怀疑"面越实越明显"之前，先量一个**面更实**的表面（动作单 0.66，且 `shadow = false`）：
  它干净 → 说明不是着色器那圈。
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
