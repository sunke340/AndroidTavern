# 接手卡 · 2026-12-01（晚）· 玻璃三条症状全修完；性能批只差「预热取舍」这一拍

> **本页是最新那份**（上一张 [2026-12-01-menu-morph-single-node.md](2026-12-01-menu-morph-single-node.md) 只作历史读）。
> 规则 → [AGENTS.md](../../AGENTS.md) + [app/AGENTS.md](../../app/AGENTS.md)｜
> 现状 → [status.md](../dev/status.md)｜坑 → [pitfalls.md](../dev/pitfalls.md)

## 30 秒

- **代码**：`apk-m265` 的代码（`68a3515`）；HEAD 在它之后还有几条**未推**的 docs 提交
  （`main` 比 `origin/main` ahead 若干 —— 按"不出 APK 不推 GitHub"，下次出包时一起推）。
- **最新可用包**：**`apk-m264`**（`8b39249`）—— 用户肉眼确认复验三点全过。
- **HEAD 是诊断包**：`apk-m265`（`68a3515`）在 `PageStack.kt` / `DetailPage.kt` 里留着
  `perf 预热 …` 四行探针，**出正式包前必须删掉**。
- **这一轮修完的**：亮线不贴边（m262）、切后台页头多一条线（m263）、首次展开掉帧/瞬移（m264）。
  三条都已真机确认。
- **唯一没拍板的**：P2 预热的取舍（停在 m264 / 只做 A / A+B），见下「待决策」。

## 这一轮做完的（按包）

| 包 | commit | 做了什么 | 状态 |
|---|---|---|---|
| `apk-m262` | `5e81967` | 面板轮廓交给着色器 alpha 裁：亮线和面板边来自同一次绘制 | ✅ 用户确认 |
| `apk-m263` | `b4159d0` | 尺寸变化推进 `generation`，修「切后台回来页头多一条线」 | ✅ 用户确认（且确认**与菜单无关**） |
| `apk-m264` | `8b39249` | P0：`generation` 改在图层块里读（不再每帧多一轮重组）；P1：着色器每面只编译一次、只改 uniform | ✅ 用户肉眼确认 |
| `apk-m265` | `68a3515` | 预热首帧拆段探针（**只加计时，不改行为**） | 📊 数据已拿到 |

## 三条定因（别再重新猜）

1. **亮线不贴边（m262）**：几何没算错，是「同一帧里两个来源」——面板的**可见边**来自祖先
   `clip(shape)`（当帧布局），**亮线**来自 `RenderEffect` 输出（渲染管线晚一帧）。修法：AGSL 按
   SDF 输出**预乘 alpha**（形状外透明），四角一致时不再套 `clip`；四角不一致的（只圆上两角的
   弹层/样张）继续走 clip（`uMask=0`）。`cornerRadiusOf` 同时把半径夹到短边一半。
2. **切后台回来页头多一条线（m263）**：`graphicsLayer{}` 的块**不会**因为布局尺寸变了自己重跑。
   切后台回来时 insets 先给 0 → 页头带按 56dp 建着色器；之后布局回到 98dp，但 `GlassSurface`
   参数一个没变、组合被跳过 → 着色器永远停在 56dp（那条线正好在 `DetailHeaderHeight`=56dp 处）。
   修法：尺寸变化推进 `generation` state，**在图层块里**读它（块内读状态只更新图层、不重组）。
3. **首次展开 2mm 瞬移（m264）**：原来尺寸一变就 `new RuntimeShader(LIQUID_AGSL)`，形变 44 帧
   = 44 次同步 AGSL 重编译，首次（驱动没缓存）那几帧必超预算。改成每面只建一次
   （`LiquidShaderHandle`）、之后只 `setFloatUniform`，再包一层轻量 effect wrapper。

## P2 预热：已经量到的事实

m265 日志（2026-12-01 19:27 那份）的拆解：

| 页面 | 组合 | 首帧主体（组合+测量） | 绘制（含录图层） | 预热总 |
|---|---|---|---|---|
| 聊天页（首次） | 17ms | **111ms** | 9ms（录图层 5） | 166ms |
| 聊天页（再进） | 7ms | **55ms** | 8ms | 91ms |
| 关于页 | 6ms | **40ms** | 4ms | 58ms |
| 返回 tabs | 7ms | **148ms** | 14ms | 215ms |

- `Scaffold` 用 `SubcomposeLayout`：**页面主体是在「测量阶段」组合的**，所以「首帧主体」那一列
  其实是「页面主体的组合 + 布局」，不只是测量。
- **玻璃已排除**：`glass 着色器首建` 全程 0–1ms（驱动按源码缓存）。
- **返回比进入慢**：离场聊天页 `key(selectionEpoch)` 整列表重建落在同一个预热帧里。
- 结论：预热 ≈「这个页面第一帧本身」（聊天页主要是消息文本排版），**没有改参数就减半的空间**；
  剩下能抠的是 10–25ms 量级。

## 待决策（就这一个）

用户在三种里还没选：

1. **停在 `apk-m264` 的观感，删探针**（若 60–130ms 的进入停顿可接受）——推荐；
2. **只做 A**（低风险）：聊天列表底部让位初值 `ChatInputAreaHeight=80dp`，实测输入区 **48dp**，
   首帧列表多让 32dp 后被 `onSizeChanged` 纠正 → 同帧重排一次。改成初值即省掉这次重排（5–15ms）；
3. **A+B**：B = 去掉「整页录进全屏图层」那一步，磨砂直接从内容按 1/8 录，省一次全屏离屏 pass
   （首帧 4–9ms，且每帧都省）。代价是内容显示列表录两遍，需要真机 A/B 对比才敢说净收益（中等风险）。

**已否决 / 不建议**：把预热砍短让动画首帧承担（只是把卡顿挪进动画）；「按手指就开始预热目标页」
（真能藏掉停顿，但那是导航流程改造，单独排期）。

## 接下来第一步（按上面决策二选一）

- 选 1：删掉 m265 探针 —— `PageStack.kt` 的 `LocalPageWarming` / `warmProbe` / `预热 组合开始` /
  `预热 组合完` / `预热 页面绘制`，`DetailPage.kt` 的 `warming` 与 `预热 录图层 …` —— 出 m266，
  复验一次「形变帧数 ~44 + 切后台那条线不回归 + 首开不瞬移」；同步 status/pitfalls。
- 选 2/3：先按上面做，再出包，预期 5–25ms，别宣称数量级提升。

## 出包与验证流程（这一轮验证过）

- 本机编不了 `:app`；`git tag apk-mXXX && git push origin main apk-mXXX` 触发 CI（main 出
  `apk-latest`，tag 出固定包）。
- 三验：`sha256`（GitHub release asset 的 `digest` 字段可直接对）、`BUILD_ID`（`classes17.dex` 里
  grep 提交 sha）、`tools/verify-apk.sh <apk> 55:E0:C6:E2:19:20:61:92:51:12:04:E8:F8:AC:80:C6:19:44:91:54:26:5B:50:FA:D3:3A:B4:72:8B:96:0B:E7`。
- **下载**：GitHub 资产走 IPv6 会零字节卡死，用 `curl -4 --http1.1` + 6 段 Range 并行；每段字节范围
  要按实际 APK 大小算（写死会少一字节，sha256 直接对不上）。
- tag release 上传偶发 "Too many retries"（GitHub API 抖动）：**重推同一个 tag** 就好，`apk-latest`
  通常不受影响。

## 踩坑与事实（这一轮新增）

- `graphicsLayer{}` 块内读状态**只更新图层、不重组**（Compose 约定）——「叫醒块」的正解是
  尺寸写 state、块内读；写在组合期会让形变每帧多一轮重组（实测 44 帧 → 32–36 帧）。
- **别在尺寸变化路径上 `new RuntimeShader`**：同步编译，首次必超预算。
- AppLog 写文件是同步的：诊断期逐帧打日志会把 120Hz 形变拖到 ~86fps —— **量性能时别开逐帧探针**。
- 判断玻璃几何对不对，看 `glass 布局尺寸 层=WxH` 与 `着色器首建 Xms 面=WxH` 两行日志，
  不要去截图上量像素（上一张卡的血泪教训）。

## 代码位置

| 文件 | 内容 |
|---|---|
| `app/src/main/kotlin/app/tavern/Glass.kt` | `GlassSurface`、`uniformCorners`、`layerSizeInto`、`LiquidEffectCache`（generation / uniform / 首建日志） |
| `app/src/main/kotlin/app/tavern/LiquidGlass.kt` | AGSL、`LiquidShaderHandle`、`applyLiquidGlassUniforms`、`liquidGlassEffect`、`cornerRadiusOf`（夹半径） |
| `app/src/main/kotlin/app/tavern/CapsuleMenu.kt` | 胶囊 ⇄ 菜单的**唯一**形变节点 |
| `app/src/main/kotlin/app/tavern/PageStack.kt` | 转场与预热；**m265 探针在这里** |
| `app/src/main/kotlin/app/tavern/DetailPage.kt` | `GlassDetailScaffold`（录图层）；**m265 探针在这里** |
| `docs/dev/pitfalls.md` | 「面板的边和亮线不能来自两个来源」「尺寸变了不等于图层失效」 |
| `docs/dev/status.md` | 现状快照 |

## 回退点

- **`apk-m264`**（`8b39249`）＝最新可用包（形变 44 帧、两条亮线都修好）。
- `apk-m263`（`b4159d0`）＝尺寸重生那一版（形变掉帧，已被 m264 取代）。
- `apk-m262`（`5e81967`）＝亮线跟随第一版。
- 更早：`apk-m260`（`a86eb72`）是 m262 之前的稳定基线。
- 本地验过的包在 `artifacts/`（gitignore，不进库）：`app-v215-8b39249.apk`（m264）、
  `app-v216-68a3515.apk`（m265 诊断）。

## 建议的 skills

| skill | 为什么 |
|---|---|
| `diagnosing-bugs` | 这类「两个渲染来源差一帧」「块没有重跑」必须先造可观测证据再改，别再猜参数 |
| `verification-before-completion` | 本机编不了 `:app`，任何「好了」都要 CI 绿 + 真机确认 + 三验 |
| `handoff` | 下次交接照它写 |
