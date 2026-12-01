# 接手卡 · 2026-12-01（三）· 胶囊菜单形变：亮线贴边**已定因并修**（`apk-m262` 待真机复验）

> **本页是最新那份**（上一张 [2026-12-01-menu-glass-artifacts.md](2026-12-01-menu-glass-artifacts.md) 只作历史读）。
> 规则 → [AGENTS.md](../../AGENTS.md) + [app/AGENTS.md](../../app/AGENTS.md)｜
> 现状 → [status.md](../dev/status.md)｜需求批与回执 → [plan-req-2026-11-30.md](../plan-req-2026-11-30.md)

## 30 秒

- **代码**：HEAD `7b2dd6d`（`apk-m262` 的修复）。
- **最新包**：`apk-m262`（commit `7b2dd6d`）；可回退基线仍是 `apk-m260`（`a86eb72`）。
- **定因（m261 日志 + 用户 12-01 回执）**：Compose 侧**每帧都是对的** —— 着色器按当帧 layout
  重建、`层/形状` 与宿主 `节点` 逐帧一致、耗时 0~1ms。错位出在**渲染管线**：同一帧里
  "面板的可见边"来自祖先 `clip(shape)`（当帧），"亮线"来自 `RenderEffect` 的输出（**晚一帧**）。
  两个来源，差一帧就露 2~3mm —— 和用户观察完全对上（左/上贴合、右/下差、最大差 = 一帧增量）。
- **修法**：去掉第二个来源。AGSL 按 SDF 输出**预乘 alpha**（形状外透明），`GlassSurface` 在
  "液态档 + 四角一致"时不再套 `clip(shape)`，形状由着色器一个人定义；四角不一致的形状
  （只圆上两角的弹层/样张）继续走 clip（`uMask=0`）；`cornerRadiusOf` 把半径夹到短边一半。
- **下一件事**：装 m262 复验（清单见「已修待验」）。

## m261 诊断结果（判读表留着查，别再重跑）

探针是**三路计数**，都在 `AppLog` 里（`#` 后面是第几次）：

| 日志 | 位置 | 含义 |
|---|---|---|
| `ui 胶囊菜单形变 起点=(…) 终点=(…)` | `CapsuleMenu.kt` | 起点/终点矩形，形变开始一行 |
| `ui 胶囊菜单 诊断 帧=n p=… 节点=(…) 上层=WxH` | 同上 | 每 8 帧一行；`上层` = 面板 + 每边 `GlassBlur`(12dp) |
| `glass 布局尺寸 #n 层=WxH` | `Glass.kt` `noteLayerSize` | 本帧 layout 实际测到的节点尺寸（每 4 次变化一行） |
| `glass 着色器重建 #n 层= 形状= 耗时=ms` | `Glass.kt` `effectFor` | 每 2 次重建一行；`形状` = 层 − 2×`pad`，应该等于宿主 `节点` |

**判读结论**（2026-12-01 15:26 那份日志）：`布局尺寸`/`着色器重建` 的 `#n` 全程同步增长，
`形状` 逐帧等于宿主 `节点`（如终帧 `812x567 / 728x483` ↔ `上层 812x567 / 节点 728x483`），
耗时全部 0ms。三条候选（几何不跟 / `graphicsLayer` 块不跑 / 每帧重编译太贵）**全部排除**。

用户报的错位量 = **一帧**：日志里相邻重建的宽度差峰值 92px（两帧），即 ~46px/帧 ≈ **2.3mm**，
正好是他说的 2~3mm。（诊断包逐帧写日志把形变从 120Hz 拖到 ~58fps / 39 帧 / 380ms，
所以比 m260 时更容易看见 —— 这也是"为什么这次差 2~3mm、以前约 1.2mm"的解释。）

## 用户拍板的三条（已实现，别再重提）

| 项 | 结论 |
|---|---|
| ⋮ 图标 | 菜单打开后**淡出**（不做"收起"钮、不做参考那种尾巴） |
| 外圈投影 | **跟着一起变形**（同一个 shadow，不开关式淡出） |
| 条目 | **淡入**（p≥0.35），不滚动卷出 |

## 这一轮最重要的一条教训

**不要用录屏截图当像素证据。** 我围绕截图里一圈"约 36dp、柔和边、带一点投影"的蓝灰圆环做了
两轮像素取证（关/开两帧差分、放大、对比拉伸），把它当成"亮线不贴边"的铁证 —— 结果用户说：
**那是录屏器画的"手指点按位置"**，不是界面元素。

判据：用户一边录屏一边操作时，截图里的"小圆环/小白点"先问一句"这是不是你手指的位置"，
再决定要不要查。真要取证就用**原生分辨率的静态截图**（不要录屏帧），并且**先问用户
"这一张是哪个时刻"**。

## 这一轮确定的事实（别再重新测）

- 设备：vivo V2405A，**1260×2800**，density **3.5**px/dp，**120Hz**。
- 形变：`Motion.Morph=360ms`，实测 **44 帧 / 369–371ms**（120Hz）；起点 = 页头空槽
  `(1064,175 140x140)`，终点 `(476,175 728x483)`；右沿与顶边钉住，只向左下长。
- **每帧尺寸增量峰值 ≈ 7dp**（120Hz）→ 任何"慢一帧"都肉眼可见。这条是排障的尺子。
- 诊断包逐帧写日志时会掉到 **39 帧 / 380ms（≈58fps）**，峰值增量变成 ~46px ≈ 2.3mm ——
  所以"差多少"要先问"这一包有没有诊断日志"，否则会把帧率差当成修复效果。
- `:app` 本机**编不了**；CI 失败日志在 release **`ci-log-android` / `ci-log-jvm`** 的
  `build-<sha>.log`（Actions 日志 API 403，这台机器没有 PAT）。
- 这轮两次 CI 红的真实原因（都属"本机发现不了"的低级错，值得入库前自查）：
  1. `Glass.kt` 用了 `ComposeRenderEffect` 这个别名，但别名只 import 在 `LiquidGlass.kt`；
  2. `CapsuleMenu.kt` 里 `padPx` 声明在用到它的诊断日志**之后**（Kotlin 局部变量顺序）。

## 已修待验：`apk-m262` 的复验清单

**改动**（`app/src/main/kotlin/app/tavern/Glass.kt` / `LiquidGlass.kt`）：

1. `LIQUID_AGSL` 返回 `half4(half3(rgb) * a, a)`（预乘），`a = mix(1.0, inside, uMask)`：
   形状外 alpha=0 —— 顺手清掉了"face/tint 铺到形状外"的老债。
2. `GlassSurface`：`liquidOn && uniformCorners` 时**不套祖先 `clip(shape)`**。四角是否一致由
   `shape.createOutline` 的四个 `CornerRadius` 比较得出；不一致的形状继续走 clip + `uMask=0`。
3. `cornerRadiusOf` 把半径夹到 `min(w,h)/2`（和 Skia 的 rrect 一致）：否则 `Radius.pill`(26dp)
   套在 40~44dp 胶囊上时半径大于半高，SDF 的直边会往里缩（以前被 clip 盖住了）。

**复验要看**：

- 放大途中亮线是否**始终贴边**（左/上/右/下）；"右/下差 2~3mm"应该消失；
- 静态时四角、描边、面浓度有没有变化（液态档现在由着色器 alpha 裁形状）；
- 动作单 / 选卡弹层（只圆上两角）的四角仍是**方的**（走旧 clip 路径）；
- `ui 胶囊菜单形变 完成 帧=… 实耗=…`：探针已删，应回到 120Hz 的 ~44 帧 / 370ms。

**若仍不贴**：说明"晚一帧"的假设错了。下一步在 `GlassSurface` 的 content 里画一条 Kotlin
直边（和 clip 同源）当参照，一张原生静态截图就能定位；不要再靠猜参数。

## 代码位置

| 文件 | 内容 |
|---|---|
| `app/src/main/kotlin/app/tavern/CapsuleMenu.kt` | 控制器（`items`/`anchor`/`closing`）+ `CapsuleMorphHost`（**唯一那颗节点**：几何、内容分层、动画、日志） |
| `app/src/main/kotlin/app/tavern/DetailPage.kt` | `GlassDetailScaffold`（`actionAnchor` → `onActionSlot` 写进 controller）+ `DetailHeader`（动作位只是 40dp **空槽**） |
| `app/src/main/kotlin/app/tavern/Glass.kt` | `GlassSurface`、`expandForBlur`、`layerSizeInto` + `LiquidEffectCache`（**着色器几何的唯一入口**） |
| `app/src/main/kotlin/app/tavern/LiquidGlass.kt` | AGSL（SDF/折射/rim/halo/sideShadow）、`Default 0.22 / Menu 0.60 / Sheet 0.66 / HeaderBand` |
| `app/src/main/kotlin/app/tavern/MainScreen.kt` | `TabsRoot` 已**没有**胶囊菜单（一级页只有直接动作），别为对称塞回去 |
| `docs/ui-invariants.md` | INV-11 四条：宿主只许两处、两个 provider 都要 `LocalCapsuleMenu`、不许 `LocalCapsuleAnchor`/`actionAlpha` |

## 回退点

- **`apk-m262`**（`5e81967`）＝当前包（sha256 `4943ccc4…ebda52`、`BUILD_ID 5e81967…5fa48`、
  签名一致；本地 `artifacts/app-v213-5e81967.apk`）。
- **`apk-m260`**（`a86eb72`）＝上一个可用基线。
- `apk-m259`（`69bea12`）＝单节点形变第一版（着色器慢一帧）。
- `apk-m258`（`08ed992`）＝去投影版（两节点）。
- 每包三验：`tools/verify-apk.sh`、sha256、`BUILD_ID`（`classes17.dex` 里 grep 提交 sha）。
  下载用 `curl -4` + 分片，见 [memory] 里那条"GitHub 资产走 IPv6 会卡 45 秒"。

## 不要重蹈的覆辙

- **不要在录屏截图上找证据**（本轮最大教训，见上）。
- **不要再回到"两个节点拼一个形变"**：任何一帧都可能两层都在（双 rim/双影/重叠）或都不在。
  推论：也不要用 `SharedTransitionLayout` / 缩放图层 —— 着色器按**布局尺寸**算 SDF。
- **不要用 state 给着色器喂"当前尺寸"**（`onSizeChanged` 下一帧才生效）。
- **不要让"面板的可见边"和"亮线"来自两个来源**：一个来自布局 `clip`、一个来自 `RenderEffect`
  输出，两者天然可能差一帧（2026-12-01 的 2~3mm 就是这么来的）。要贴边就只有一个来源 ——
  液态档现在由 AGSL 的 alpha 定义形状（见 `uMask` / `uniformCorners`）。
- 不要在单帧 JPEG 上判 4 级以内的差异（面板面与页面只差约 10 级，压缩噪声同量级）。
- 不要把参考说成"实心白卡"——系统相册的菜单也是液态玻璃。
- 不要把"面更实的表面也有这圈"当论据前先量一个面更实的表面（动作单 `shadow = false`）。
- 改完 Kotlin、推 CI 前，至少自查一次"符号存在 + 声明顺序"（本轮两次红都栽在这）。

## 建议的 skills

| skill | 为什么 |
|---|---|
| `diagnosing-bugs` | 这类"SDF 与节点几何对不上"必须先造可观测证据（日志里两侧的几何数字），不能再靠截图像素猜 |
| `verification-before-completion` | 本机编不了 `:app`，任何"好了"都得 CI 绿 + 用户一张原生截图 |
| `handoff` | 下次交接照它写一页 |
