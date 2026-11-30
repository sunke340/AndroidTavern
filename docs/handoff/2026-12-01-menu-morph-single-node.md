# 接手卡 · 2026-12-01（二）· 页头胶囊形变：已回退到 `apk-m260`，亮线贴边**仍未解决**

> **本页是最新那份**（上一张 [2026-12-01-menu-glass-artifacts.md](2026-12-01-menu-glass-artifacts.md) 只作历史读）。
> 规则 → [AGENTS.md](../../AGENTS.md) + [app/AGENTS.md](../../app/AGENTS.md)｜
> 现状 → [status.md](../dev/status.md)｜需求批与回执 → [plan-req-2026-11-30.md](../plan-req-2026-11-30.md)

## 30 秒

- **代码**：HEAD `debd0c8`（`main` = `origin/main`，工作区干净）＝ `apk-m260` 的代码 + 一次整包回退。
- **最新可用包**：**`apk-m260`**（commit `a86eb72`，本地 `artifacts/app-v211-a86eb72.apk`，
  sha256 `cb629962…767a44`）。`apk-m261`（诊断包）已删干净：两次 CI 都没编过，没有产物。
- **这一轮做完的**：① `apk-m259` 把"页头一颗圆 + 宿主一块面板"合成**一个** `GlassSurface` 节点真形变；
  ② `apk-m260` 把着色器几何改成按**本帧 layout 尺寸**建（原来用 `onSizeChanged` 的 state，慢一帧）。
- **卡住的**：**放大过程中面板的亮线仍然不在面板边上**（用户 2026-12-01 第三次指出）。
  两次归因（`expandForBlur` 溢出未裁、投影、慢一帧）都被否掉或不够。
- **下一件事**：重放诊断包（代码在 `87c8dcf`+`408421c`，已修过编译错），用日志判定
  "着色器几何到底跟不跟着面板长"。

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
- 形变：`Motion.Morph=360ms`，实测 **44 帧 / 369–371ms**；起点 = 页头空槽 `(1064,175 140x140)`，
  终点 `(476,175 728x483)`；右沿与顶边钉住，只向左下长。
- **每帧尺寸增量峰值 ≈ 7dp**（120Hz）→ 任何"慢一帧"都肉眼可见。这条是排障的尺子。
- `:app` 本机**编不了**；CI 失败日志在 release **`ci-log-android` / `ci-log-jvm`** 的
  `build-<sha>.log`（Actions 日志 API 403，这台机器没有 PAT）。
- 这轮两次 CI 红的真实原因（都属"本机发现不了"的低级错，值得入库前自查）：
  1. `Glass.kt` 用了 `ComposeRenderEffect` 这个别名，但别名只 import 在 `LiquidGlass.kt`；
  2. `CapsuleMenu.kt` 里 `padPx` 声明在用到它的诊断日志**之后**（Kotlin 局部变量顺序）。

## 未解决：亮线不在面板边上（唯一待办）

**已排除**：

- 两节点交接（`apk-m259` 已合成一个节点：按钮和菜单是同一个 `GlassSurface`）。
- 投影当"更大的板"（`apk-m258` 去掉后用户说还是不对；`apk-m259` 又按拍板加回来）。
- 录屏触摸环（就是系统/录屏器画的，不是 bug）。

**未验证、目前最可疑的两条**：

1. **`Modifier.graphicsLayer` 块在这次改动后是否每帧都跑**。若它不跑（图层没失效），
   即使尺寸取对了，着色器仍会**冻结在早期尺寸** —— 诊断包原本就是为了验这条，但没能出包。
2. **坐标系不同源**：宿主用"锚点（窗口坐标）− `contentOrigin()`"得到本地坐标。如果宿主所在的
   帧和 `contentOrigin()` 指的那个 Box 不是同一层（例如 Scaffold 的 insets 只加在内容上），
   整体会偏一个 insets 的量 —— 用户问的"是不是位置计算的问题"就是这个候选。

**下一步（按顺序）**：

1. `git cherry-pick 87c8dcf 408421c`（诊断三件套：洋红标尺 / 每次绘制强制重建 /
   `glass 着色器几何 层=WxH 形状=WxH` + `ui 胶囊菜单 诊断 半程 …`），出一版，让用户点一次菜单。
2. 日志若显示几何**跟随**而画面仍不贴 → 查坐标系：宿主自己 `onGloballyPositioned`
   量自己的原点，别再用 `contentOrigin()`（改两行）。
3. 日志若显示几何**不**跟随 → 把效果构造从 draw 期挪回**组合期**，但尺寸由宿主按 `p`
   算好传进来（给 `GlassSurface` 加 `sizeHint: IntSize?`），彻底不依赖图层失效。
4. 紧贴之后再做**曲线 #2**（目标：强减速、无过冲；参考实测前 2–3 帧走完大半、≈350ms）。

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

- **`apk-m260`**（`a86eb72`）＝当前可用基线。
- `apk-m259`（`69bea12`）＝单节点形变第一版（着色器慢一帧）。
- `apk-m258`（`08ed992`）＝去投影版（两节点）。
- 每包三验：`tools/verify-apk.sh`、sha256、`BUILD_ID`（`classes17.dex` 里 grep 提交 sha）。
  下载用 `curl -4` + 分片，见 [memory] 里那条"GitHub 资产走 IPv6 会卡 45 秒"。

## 不要重蹈的覆辙

- **不要在录屏截图上找证据**（本轮最大教训，见上）。
- **不要再回到"两个节点拼一个形变"**：任何一帧都可能两层都在（双 rim/双影/重叠）或都不在。
  推论：也不要用 `SharedTransitionLayout` / 缩放图层 —— 着色器按**布局尺寸**算 SDF。
- **不要用 state 给着色器喂"当前尺寸"**（`onSizeChanged` 下一帧才生效）。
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
