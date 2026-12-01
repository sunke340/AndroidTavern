# 接手卡 · 2026-12-01（三）· 胶囊菜单形变：亮线贴边**已定因并修**（已被下一张取代）

> ⚠️ **本页已被 [2026-12-01-glass-and-prewarm.md](2026-12-01-glass-and-prewarm.md) 取代**，只作历史读
> （里面的 m262 复验结论仍然有效）。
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

## m262 已复验：亮线跟随修好了（用户 12-01 确认）

下面这段留作记录 —— 它解释了为什么 `apk-m262` 的改法有效，别再退回"两个来源"。

**改动**（`app/src/main/kotlin/app/tavern/Glass.kt` / `LiquidGlass.kt`）：

1. `LIQUID_AGSL` 返回 `half4(half3(rgb) * a, a)`（预乘），`a = mix(1.0, inside, uMask)`：
   形状外 alpha=0 —— 顺手清掉了"face/tint 铺到形状外"的老债。
2. `GlassSurface`：`liquidOn && uniformCorners` 时**不套祖先 `clip(shape)`**。四角是否一致由
   `shape.createOutline` 的四个 `CornerRadius` 比较得出；不一致的形状继续走 clip + `uMask=0`。
3. `cornerRadiusOf` 把半径夹到 `min(w,h)/2`（和 Skia 的 rrect 一致）：否则 `Radius.pill`(26dp)
   套在 40~44dp 胶囊上时半径大于半高，SDF 的直边会往里缩（以前被 clip 盖住了）。

## 新问题（12-01 第二次复验报的）：菜单开着切后台，页头多一条亮线 → `apk-m263`

**症状**：菜单展开时切到后台再回来，页头带中间多一条 1.6dp、全宽的亮线。
（截图量过：真正的下沿亮线仍在 98dp，多出来那条在 **55dp**，正好是 `DetailHeaderHeight`。）

**根因**：`graphicsLayer{}` 的块**不会**因为"布局尺寸变了"就自己重跑 —— 只有元素更新
（重组）或图层失效才会。切后台回来时窗口 insets 会先给一次 0：页头带按 0dp 状态栏量成
56dp、着色器也按 56dp 建好；insets 到位后布局长回 98dp，但 `GlassSurface` 的参数一个没变
（`shape`/`spec`/`modifier` 都相等）→ 组合被跳过 → 块不跑 → 着色器永远停在 56dp。
`apk-m262` 之后形状由着色器 alpha 定义，这个陈旧形状（连同亮线）就直接可见了。

**修法（`apk-m263`，`b4159d0`）**：`LiquidEffectCache` 在尺寸变化时推进一个 `generation`
state；`GlassSurface` 在**组合期**读它 → 尺寸一变就重组一次 → 块拿新尺寸重建。尺寸本身仍是
普通字段（形变期间不靠 state 传值，不会把 SDF 拖后一帧）。

**复验要看**：

- 菜单开着 → 切后台 → 回来：页头带中间**不再**有那条线；正常的下沿亮线还在 98dp；
- 日志（新增一条低频诊断 `glass 布局尺寸 层=WxH`，≥64px 且 500ms 内一条）：切后台回来那次
  重新量应该是 `层=1344x427`（122dp），不是 `…x280`（80dp）；
- 别的玻璃面（底栏 / 输入区 / 圆钮）没有变形或边缘异常。

## 性能批：`apk-m264`（P0 + P1）

- **P0（修 m263 的回归）**：`generation` 原来在**组合期**读 —— 形变每帧尺寸变、每帧多一轮
  重组，展开从 44 帧（120fps）掉到 32–36 帧。现在改在 `graphicsLayer{}` 的**块里**读：
  块内读状态只更新图层、不重组（Compose 的约定），尺寸变了图层照样重画、块照样重跑。
- **P1（首次展开 2mm 瞬移）**：原来尺寸一变就 `new RuntimeShader(LIQUID_AGSL)`，形变 44 帧
  = 44 次 AGSL 重编译；首次展开（驱动没缓存）那几帧超预算。现在每个玻璃面只建一次
  （`LiquidShaderHandle`，API 33 类型仍隔离在 `LiquidGlass.kt`），之后只 `setFloatUniform`，
  再包一层轻量 effect wrapper 让渲染节点取到新 effect。
- 新增日志 `glass 着色器首建 Xms 面=WxH`（每面一次）：这就是预热里"玻璃那一份"的耗时。
- 包：`apk-m264`（`8b39249`，sha256 `673df05f…b1bfa`，`BUILD_ID 8b39249…`，签名一致；
  本地 `artifacts/app-v215-8b39249.apk`）。

**待验**：形变帧数应回到 ~44；首次展开不再有 2mm 跳；日志里看首建耗时。

## P2 已出诊断包 `apk-m265`（只加计时）

`perf` tag 的四行：
- `预热 组合开始` / `预热 组合完 Xms`：PageStack 包住新页，SideEffect 落在组合应用之后；
- `预热 页面绘制 Xms`：整页 draw 总时长；
- `预热 录图层 Xms 贴回+磨砂 Yms`：`GlassDetailScaffold` 里 `layer.record` 与
  `drawLayer + recordFrost` 各多少。
配上 `nav 转场预热 … Xms` 就知道：组合 / 测量 / 绘制各占多少。

已排除：`glass 着色器首建` 0–1ms（驱动按源码缓存），所以预热与玻璃无关。
最可疑：每帧"整页录全屏图层 + 1/8 磨砂"的离屏 pass（首帧还要分配 ~14MB 纹理）。
若证实，改法是去掉中间全屏图层、磨砂直接从内容按 1/8 录。

## 下一步（P2，未做）：预热拆解

用户 12-01 问"预热能不能优化"。现在只有总数（74–240ms）。第一步是把新页首帧拆成
组合 / 布局 / 绘制（录图层）/ 着色器首建 四段各一行（着色器那一份已经能拿到），
再决定改哪个。候选（先量再动）：玻璃着色器提前预建；聊天页首帧文本排版；
**不要**把预热砍短让动画首帧掉帧 —— 那只是把卡顿挪进动画。

## 另一个问题：进聊天页动画"掉帧"（用户报，怀疑变形组件）

日志里 `nav 转场 Slide` 一直是 **34–35 帧 / 279–289ms**（120Hz，等于没掉帧），`最长帧` 8–16ms；
m260/m261 的同一行数字一样 → **不是变形组件的回归**。真正的大头是转场前的
**预热首帧 58–166ms**（新页组合 + 录图层 + 第一帧玻璃）。如果用户说的卡在"滑动过程中"，
那要补 FrameMetrics（RenderThread/呈现侧）才能定位，现有 `帧` 只数组合帧。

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

- **`apk-m263`**（`b4159d0`）＝当前包（sha256 `ab5bfb05…0e7ed9`、`BUILD_ID b4159d0…`、
  签名一致；本地 `artifacts/app-v214-b4159d0.apk`）。
- **`apk-m262`**（`5e81967`）＝亮线跟随那版（sha256 `4943ccc4…ebda52`、`BUILD_ID 5e81967…5fa48`、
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
