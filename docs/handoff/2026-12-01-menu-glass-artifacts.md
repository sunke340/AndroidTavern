# 接手卡 · 2026-12-01 · 页头胶囊菜单：改成"一个节点真形变"（apk-m259 等复验）

> ⚠️ **已被取代**：最新的是 [2026-12-01-menu-morph-single-node.md](2026-12-01-menu-morph-single-node.md)。
> 本页只作历史读 —— 它记录了两轮误判（把「更深的一层板」归因投影、把着色器的 pad 圈当归因）。
>
> 给下一次会话 / 换人接手用。
> 规则 → [AGENTS.md](../../AGENTS.md) + [app/AGENTS.md](../../app/AGENTS.md)｜
> 需求批与回执 → [plan-req-2026-11-30.md](../plan-req-2026-11-30.md)｜
> 现状 → [status.md](../dev/status.md)

## 30 秒

- **代码**：HEAD 见 `git log -1`（本卡随 `apk-m259` 提交）。
- **最新包**：`apk-m259`（本地 `artifacts/` 下对应 `app-v…-<sha>.apk`）。
- **这轮做了什么**：把她点的那颗按钮和长出来的菜单合成**同一个 `GlassSurface` 节点**
  （`CapsuleMorphHost`）：尺寸/位置/圆角/面浓度/投影全部由**一个** `p: 0→1` 驱动，
  收回是同一个节点缩回 40dp。**不再有"页头圆淡出 + 面板长出来"的两节点交接。**
- **为什么必须这么改**（用户 2026-12-01 原话："实际上是两个组件，按钮消失，然后菜单从那个位置
  长出来，中间就可能会出现各种不适配，包括重叠、绘制阴影"）：两个节点 = 两条生命周期，
  任何一帧都可能两层都在（双 rim/双影/重叠）或都不在（闪）；图标属于页头那颗圆，
  面板里没有图标 → 屏幕上会短暂剩一颗空白玻璃圆。**不是参数问题，是结构问题。**
- **`apk-m260` 又修了一处**：着色器原来按 `onSizeChanged` 的**上一帧**尺寸画 SDF → 形变时
  亮线缩在面板边缘里面约 7dp（120Hz 一帧的位移量）。现在 layout 阶段写字段、draw 阶段读它
  （`layerSizeInto` + `LiquidEffectCache`），SDF 与面板永远同帧同尺寸。
- **下一件事**：真机复验"亮线贴边" + 曲线（`Motion.Morph` 仍是 360ms `FastOutSlowIn`）。

## 现在的实现（不要退回两节点）

```
GlassDetailScaffold
  ├─ 内容（录图层）
  ├─ DetailHeader   标题/返回；动作位只是**空 40dp 空槽**（onActionSlot 报矩形，不画不点）
  ├─ CapsuleMorphHost   唯一那颗玻璃，永远在
  │    ├─ scrim（items != null 才有；点空白收起）
  │    └─ GlassSurface(尺寸/圆角/fillColor/shadow 全随 p)
  │         ├─ 图标层 actions()  alpha 1→0（p 0→0.25，缩到 0.9）
  │         └─ 条目层  按最终宽度排版、贴右上角，alpha 0→1（p 0.35→1）
  ├─ GlassActionSheetHost
  └─ GlassConfirmHost
```

| 项 | 结论（2026-12-01 用户拍板） |
|---|---|
| 图标 | 菜单打开后 **⋮ 淡出**（不做"收起"钮、不做参考那种尾巴） |
| 投影 | **跟着一起变形**：`shadow = true`，画在 `matchParentSize` 上、圆角从 shape 读 → 面板长多少影子变多少。**不要**再做开关式（`shadowScale 1→0`） |
| 条目 | **淡入**（p≥0.35），不滚动卷出 |
| 几何 | 右沿/顶边钉在按钮上，只向左、向下长 |
| 形变方式 | **改布局尺寸**，不许缩放图层：着色器按布局尺寸算 SDF，缩放会把 rim/折射带/圆角一起拉伸 |
| 材质 | 全程共享 `LiquidGlassSpec.Default`；面浓度靠 `fillColor alpha = 0→0.487` |
| 收回 | 同一个 `Animatable` 反向（`MorphRetract=240ms`），落地后才 `finishClose()` 清 items |
| 日志 | `胶囊菜单形变 起点/终点 … 节点=同一个 投影=跟随`、`完成 帧=N 实耗=…ms`（**真帧计数**，不是重组次数）、`收回 240ms` |

**着色器几何的唯一入口**：`GlassSurface` 里的 `layerSizeInto(...)` + `LiquidEffectCache`。
尺寸**不许**再从 `onSizeChanged` 的 state 拿（那会慢一帧，形变/键盘展开时都看得出来）；
重建条件 = 尺寸 / `shape` / `tint` / `spec` 任一变化，静止时一次都不建。

**入口守卫**：[docs/ui-invariants.md](../ui-invariants.md) 的 INV-11 现在盯四条 ——
`CapsuleMorphHost(` 只许出现在 `CapsuleMenu.kt`/`DetailPage.kt`；两个 `CompositionLocalProvider`
都要提供 `LocalCapsuleMenu`；全模块**不许再出现 `LocalCapsuleAnchor`**；`DetailPage.kt`
**不许再出现 `actionAlpha`**（出现 = 又劈回两个表面）。`tools/check-ui-invariants.sh` 已自测会红。

## 用户两次更正（务必记住）

1. **"光晕"解释不成立**：截图里菜单面板**右侧**能明显看出有**一层不透明的面板比玻璃面板更大**。
2. **参考不是实心卡**：系统相册的菜单**也是液态玻璃**，不是纯色白卡。

## 已经拍板 / 已实现（别再重提）

| 项 | 结论 |
|---|---|
| 形变几何 | 方案 C：菜单**顶边 = 胶囊圆顶边**（`targetTopPx = anchor.top`），形变时顶边不插值；右沿对齐圆右沿；宽度/高度/左沿插值 |
| 锚点 | `DetailHeader` 的空槽量矩形（`positionInWindow` + 布局尺寸）写进 `controller.anchor`；~~`LocalCapsuleAnchor`~~ 已删（那是两节点时代的产物） |
| 页头胶囊 | ~~菜单开着时整颗圆淡出~~ **已作废**：按钮就是菜单本体，不淡出（12-01 改单节点） |
| 收回 | `close()` 只置 `closing`；宿主把 p 1→0（`MorphRetract=240ms` + `Decelerate`），落地后 `finishClose()` 才清 items；p<0.97 时条目不可点 |
| 材质 | 面板全程用**共享的** `LiquidGlassSpec.Default`；面浓度用 `fillColor = surface.copy(alpha = 0→0.487)`（等价 faceWhite 0.22→0.60）。**不能**每帧新建 spec（`LiquidGlass.kt` 明确警告会每帧重建着色器） |
| 曲线 | `Motion.Morph=360` + `MorphCurve=FastOutSlowIn`（**待换**，见 #2） |
| 日志 | `ui 胶囊菜单形变 起点=(…) 终点=(…) 360ms`、`ui 胶囊菜单形变 完成 帧=N`、`ui 胶囊菜单收回 240ms`、锚点为空时一行警告 |

## 历史 #1：面板外那圈"更大的板" = 菜单的投影（12-01 先这么修；真正的问题是结构，见上）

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

1. **等 `apk-m259` 的真机复验**（单节点形变）。看日志确认跑的是这一版：
   `胶囊菜单形变 … 节点=同一个 投影=跟随` + `完成 帧=N 实耗=Mms`（真帧计数）。
2. 复验项：① 全程只有**一块**玻璃（再也看不到两层叠着）；② ⋮ 是先淡出、不出现在面板里；
   ③ 收回是"缩回按钮"，结尾没有淡入；④ 投影从头到尾跟着形状走（没有突变）；
   ⑤ 其它页面的页头动作钮（保存 ✓ / 编辑…）位置和按压**跟以前一样**（它们现在也由宿主画）。
3. 有问题先看是"结构"还是"曲线"：结构问题（重叠/闪/位置偏）看 `CapsuleMorphHost` 的
   `p` 与 `anchor`；曲线问题（快慢/不灵动）是 `Motion.Morph`，**单独一包**。
4. 曲线（#2）目标：强减速、无过冲（参考实测：前 2–3 帧走完大半、≈350ms）。改完用同一套
   帧测法对齐（左沿位移 / 面板面积）。
5. 出包用**新号**（`apk-m258` 已存在，别复用 tag）；每包三验：`tools/verify-apk.sh`、
   sha256、BUILD_ID（`classes17.dex` 里 grep 提交 sha）。

## 不要重蹈的覆辙

- 不要把"内部阴影/光圈内缩"再归因为"底片云 / 折射白晕"——用户已用右侧更大的面板否掉。
- **不要再用单帧（尤其录屏裁图）下"这层是谁"的结论**。正确做法：同一段录屏取
  "面板关/开"两帧**逐像素相减**（页面自身的明暗会被减掉），或者要一张原生分辨率截图。
  HEVC 录屏 4 级以内的差异全是压缩噪声；"硬外沿"也可能是页面自己的暗边。
- 怀疑"面越实越明显"之前，先量一个**面更实**的表面（动作单 0.66，且 `shadow = false`）：
  它干净 → 说明不是着色器那圈。
- 不要把参考说成"实心白卡"——它也是液态玻璃。
- **不要用 state 给着色器喂"当前尺寸"**：`onSizeChanged` 在 layout 里写 state、下一帧才生效。
  形变/键盘动画每帧都在改尺寸，差一帧就是"高光比面板慢 7dp"（2026-12-01，`apk-m259` 的复验）。
  正确做法见 `Glass.kt` 的 `layerSizeInto`：layout 写普通字段 → 同一帧 draw 读。
- **不要再回到"两个节点拼一个形变"**：哪怕几何算得再准，交接那几帧必然出现
  "两层玻璃 / 一层都没有 / 图标归属不明"。按钮和菜单必须是同一个节点（INV-11 守着）。
  推论：也不要试图用 `SharedTransitionLayout` / 缩放图层来做这个形变 —— 着色器按**布局尺寸**
  算 SDF，缩放会把 rim、折射带、圆角一起拉伸。
- 不要每帧新建 `LiquidGlassSpec`（着色器会每帧重建）；不要改共享的面档去"修菜单"。
- 本机 `:app` 编不了（无 Android SDK / kotlinc，`assembleDebug` 会 OOM）；CI 失败先看
  `ci-log-android` / `ci-log-jvm` release 里的 `build-<sha>.log`（不是 apk 的 release）。

## 建议的 skills

| skill | 为什么 |
|---|---|
| `diagnosing-bugs` | 这类裁剪/层级问题必须先做出可观测证据（截图像素扫描、红线调试），不能靠猜 |
| `verification-before-completion` | 本机编不了 `:app`，任何"好了"都得 CI + 真机截图 |
| `handoff` | 下次交接照它写一页 |
