# 接手卡 · 2026-12-01（二）· 页头胶囊形变：已回退到 `apk-m260`，亮线贴边**仍未解决**

> **本页是最新那份**（上一张 [2026-12-01-menu-glass-artifacts.md](2026-12-01-menu-glass-artifacts.md) 只作历史读）。
> 规则 → [AGENTS.md](../../AGENTS.md) + [app/AGENTS.md](../../app/AGENTS.md)｜
> 现状 → [status.md](../dev/status.md)｜需求批与回执 → [plan-req-2026-11-30.md](../plan-req-2026-11-30.md)

## 30 秒

- **代码**：HEAD `d9750d6`（`main` = `origin/main`）＝ `apk-m260` 的代码 + 诊断探针 v2。
- **最新可用包**：**`apk-m261`（诊断包）**（commit `d9750d6`）。⚠️ tag release 上传连续两次
  失败（GitHub API "Too many retries"，`apk-m261` 的 release 是空壳）；**APK 从 `apk-latest` 下**，
  同一个 commit。上一版 `apk-m260`（`a86eb72`）仍是可回退基线。
- **这一轮做完的**：① `apk-m259` 把"页头一颗圆 + 宿主一块面板"合成**一个** `GlassSurface` 节点真形变；
  ② `apk-m260` 把着色器几何改成按**本帧 layout 尺寸**建（原来用 `onSizeChanged` 的 state，慢一帧）；
  ③ `apk-m261` 诊断探针 v2（上一版诊断包两次 CI 红、没出包，已撤）。
- **卡住的**：**放大过程中面板的亮线仍然不在面板边上**（用户 2026-12-01 第三次指出）。
  两次归因（`expandForBlur` 溢出未裁、投影、慢一帧）都被否掉或不够。
- **下一件事**：装 m261 → 清日志 → 点一次 ⋮ → 导出日志；按下面「m261 判读」分诊。

## 2026-11-30 23:15 更新：m261 诊断包（怎么判读日志）

探针是**三路计数**，都在 `AppLog` 里（`#` 后面是第几次）：

| 日志 | 位置 | 含义 |
|---|---|---|
| `ui 胶囊菜单形变 起点=(…) 终点=(…)` | `CapsuleMenu.kt` | 起点/终点矩形，形变开始一行 |
| `ui 胶囊菜单 诊断 帧=n p=… 节点=(…) 上层=WxH` | 同上 | 每 8 帧一行；`上层` = 面板 + 每边 `GlassBlur`(12dp) |
| `glass 布局尺寸 #n 层=WxH` | `Glass.kt` `noteLayerSize` | 本帧 layout 实际测到的节点尺寸（每 4 次变化一行） |
| `glass 着色器重建 #n 层= 形状= 耗时=ms` | `Glass.kt` `effectFor` | 每 2 次重建一行；`形状` = 层 − 2×`pad`，应该等于宿主 `节点` |

包装验过（2026-11-30 23:25，`apk-latest` 那份，同一 commit）：sha256 `6fe065b7…53dd17`、
`BUILD_ID = d9750d66866764f917605fe1be625244a70ea3ed`（`classes17.dex`）、签名 `55:E0:C6:…:0B:E7`
（`verified=true v2=true`）；两个探针字符串都在 `classes17.dex` 里。本地 `artifacts/app-v212-d9750d6.apk`。

判读（一次展开正常应有约 44 帧）：
1. **`布局尺寸` 与 `着色器重建` 的 `#n` 同步涨、`形状` 跟 `节点` 对得上（±1px）**
   → 几何**跟了**。缺陷不在 SDF 几何，看两件事：
   a. `耗时` 是不是普遍 ≥8ms（形变 44 帧 × 重编译 AGSL）——是的话，卡顿/管线滞后才是"看着没贴边"的来源，
   下一步是**别每帧重建着色器**（固定层 + 只改 uniform，或把重建挪回组合期并传 `sizeHint`）；
   b. 若耗时很小而画面仍不贴，下一步量坐标系：宿主自己 `onGloballyPositioned` 量原点，
   别再用 `contentOrigin()`。
2. **`布局尺寸` 在涨、`着色器重建` 只有一两次**（`#1/#3` 之后没了）
   → `graphicsLayer{}` 的块没有每帧跑，效果冻结在早期尺寸。修法：别依赖图层失效 ——
   在**组合期**按 `p` 算好效果塞进一个 `State`，`graphicsLayer { renderEffect = thatState.value }`。
3. **`布局尺寸` 只有 `#1`** → `layerSizeInto` 的 measure 没跑（不太可能；那时面板也不会动）。
4. **一条 `着色器重建` 都没有** → `liquidOn=false`（检查 `液态档 … 着色器=false` 与 `AppLog.e` 的失败行）。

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

1. ~~重放诊断包~~ **已出 `apk-m261`（`d9750d6`）**：等用户装、清日志、点一次 ⋮、导出日志；
   判读表见上面「m261 诊断包」那一节。
2. 几何**跟随**而画面仍不贴 → 先看 `耗时` 是不是每帧重编译（是 → 别每帧重建着色器），
   再看坐标系（宿主自己 `onGloballyPositioned` 量原点，别用 `contentOrigin()`）。
3. 几何**不**跟随 → 把效果构造从 draw 期挪回**组合期**（按 `p` 算好传进 `GlassSurface`，
   给个 `sizeHint`），彻底不依赖图层失效。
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
