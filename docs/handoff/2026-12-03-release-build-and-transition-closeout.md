# 接手卡 · 2026-12-03 · 转场掉帧结案：**装 release 包**；剩下的只是"动画前的等待"

> ⚠️ **本页不是最新**：最新是 [2026-12-03-glass-flicker-investigation.md](2026-12-03-glass-flicker-investigation.md)
> （转场/构建类型那部分结论仍然有效，是它的前提）。
>
> **本页是最新那份**（上一张 [2026-12-02-transition-snapshot-and-glass.md](2026-12-02-transition-snapshot-and-glass.md) 只作历史读）。
> 规则 → [AGENTS.md](../../AGENTS.md) + [app/AGENTS.md](../../app/AGENTS.md)｜
> 现状 → [status.md](../dev/status.md)｜坑 → [pitfalls.md](../dev/pitfalls.md)

## 30 秒

- **代码 / 最新包**：`apk-m287`（收尾包：关掉测量打点）。真正的结论包是 **`apk-m286`**。
- **一句话结论**：转场掉帧的根因**不是代码**，是**我们一直在给 debug 包做优化**。
  debug 包在真机上是"解释执行 + JIT"（系统不做 AOT 编译），还多装一个
  `androidx.compose.ui:ui-tooling`（组合检查器）—— 组合/测量慢 **8–15 倍**。
- **换 release 包之后**（同一份代码，只换构建类型）：

  | 指标 | debug | **release** |
  |---|---|---|
  | 转场帧数 | 31–35，最长帧 8–33ms | **8/8 次 35 帧 / 最长帧 8ms** |
  | `页面布局 chat`（首次进聊天） | 45–149ms | **11–19ms** |
  | `列表布局` | 11–85ms | **9–12ms** |
  | 7 条气泡组合合计 | 30ms | **2ms** |
  | 进聊天：预热 | 74–215ms | **24–41ms（等 43–98ms）** |
  | 返回：预热 | 16–24ms | **7–8ms（等 11–14ms）** |

- **还剩什么**（都是"动画开始前的等待"，不是掉帧）：
  1. **拍图 44–87ms**（录 6–11 + 读回 12–26 + **上传 21–51**）—— 现在最大的一笔；
  2. 进聊天静止期合计 ~110–165ms；返回 ~55–80ms；
  3. 非转场（滚动/日常）的 `gpu` 每帧成本**还没在 release 包上量过**。

## 这一轮做了什么（按包，全是 debug 包的账，别当成现在的问题）

| 包 | 改了什么 | 结果 |
|---|---|---|
| `apk-m274` | **转场快照**：预热期拍两张**硬件位图**，动画期间只贴图 | gpu 12–22ms → **1.9ms**，35 帧 ✅ |
| `apk-m275` | 修"新页闪一下"：`warming` 保持到拍完快照 | ✅ |
| `apk-m277` | 回滚 m276（玻璃去模糊→透明），保留探针常开 | ✅ 当时的基线 |
| `apk-m278` | 只加测量：页面组合/布局、拍图拆"录/读回/上传" | 拿到三笔账 |
| `apk-m279` | 离场页贴**图层**（想省一半往返） | ❌ **滑走页空白**（图层引用的子节点随内容释放）+ 没省钱 + 掉帧 |
| `apk-m280` | 回滚图层，两页都拍位图；离场页拍完快照后**扔内容**（杀选字手柄） | ✅ 空白解决，静止期 119→60–90ms |
| `apk-m281` | 把"扔内容"挪进静止期（它掉进动画第一帧 → 少 1–4 帧） | 帧数回来一部分 |
| `apk-m283`–`m285` | 只加测量：气泡组合/布局、正文行/动作行、选字容器/markup、`列表布局` | 排除气泡（只占 29/116ms） |
| **`apk-m286`** | **加不可调试的 `release` 构建类型**（同包名同签名、不 minify） | ✅ **掉帧结案** |
| `apk-m287` | 关掉两处成本打点（`PageCostWatch` / `ChatCostWatch` = false） | 收尾 |

## 三条已经拍板的决定（别再重新提）

1. **交付/测试一律用 `app-release.apk`**。debug 包只用于需要开发者工具时，
   **绝不能拿它量性能**（差 8–15 倍，见 pitfalls「debug 包的性能不是真实性能」）。
2. **离场页不能靠"录好的图层"当快照**：它的内容一旦扔掉（为了杀选字手柄），
   图层里引用的子节点会被释放 → 画不出东西。**位图是拷贝，图层不是。**
3. **`copy(HARDWARE)` 的上传比 `toImageBitmap` 的读回贵**（21–51 vs 12–26ms）。
   所以"换 `PixelCopy`"这条不用试 —— 方向错了。

## 现在的账（release 包，`apk-m286` 真机）

**转场**：8 次全部 **35 帧 / 最长帧 8ms**。动画本身没有问题了，别再动它。

**进聊天**（首次）：`转场预热 24–41ms（5 帧，等 43–98ms）` + `拍图 44–67ms`。
**返回**：`转场预热 7–8ms（2 帧，等 11–14ms）` + `拍图 44–67ms`。

**拍图拆项**（release）：录 6–11ms、读回 12–26ms、**上传 21–51ms**。

## 未做 / 可做

1. **拍图 44–87ms**（现在最大的一笔）。可选方向：
   - 降半分辨率（读回+上传各降到 1/4，约省 30ms）—— **用户否过，观感优先**；
   - 上传异步化（`Bitmap.copyAsync`，API 33+）—— 只是把 UI 线程让出来，静止期不变；
   - 干脆不要快照、两页实时画 —— release 包可能够快，但**离场页内容就不能扔**，
     选字手柄会在转场那 280ms 里浮着（用户报过）。要试先问。
2. **预热参数**：现在 `WarmMinFrames=2` + 连续 2 帧 ≤12ms 才算稳，进聊天 5 帧/98ms。
   想再省 20–30ms 可以放宽到 1 帧，但那是"UI 闲了、GPU 还没画完"的风险区。
3. **非转场 `gpu` 成本没在 release 上量过**：玻璃那 4 个面每帧的离屏/模糊还没重新量。
   探针是常开的（`帧统计 非转场 N 帧 …`），滚动一下就有一行。
4. 玻璃的 C 项优化（`sdfNormal` 现在算 4 次 SDF，改成 1 次，数学等价）一直没做。

## 已被否决 / 别再提

- **拿 debug 包量性能**（这一整轮的最大教训）。
- **`androidx.compose.runtime:runtime-tracing`**：1.7.6 的 tracer 走 Perfetto SDK，
  SDK 没握手时空转、**不回落 atrace**；系统「系统跟踪」抓不到 composable 名字。
- **离场页贴图层当快照**（`apk-m279`：滑走页空白）。
- **换 `PixelCopy`**：上传才是大头，不是读回。
- **SurfaceControl / TextureView / 独立转场层**：转场已经满帧。
- **让隐藏页保持每帧绘制**。

## 出包与验证（这一轮改过了）

- `git tag apk-mNNN && git push origin main apk-mNNN` 触发 CI；**tag 会同时出两个包**：
  `app-debug.apk` 与 **`app-release.apk`**。
- **三验不用再下载 15MB**：CI 在 runner 上算好 `sha256` / `BUILD_ID 所在 dex` / 签名，
  写进 release 说明。本地读一次公开 API 就能核对（`/tmp/check_receipt.py` 那次用的脚本思路）：
  ```bash
  curl -sS "https://api.github.com/repos/sunke340/AndroidTavern/releases/tags/apk-mNNN" -o /tmp/rel.json
  # 对 digest、回执里的 sha256、dex 名、签名指纹
  ```
  签名还有一条硬证据：**能覆盖安装就说明签名一致**（系统会拒绝不匹配的）。
- 本机仍然编不了 `:app`（`assembleDebug` 会 OOM），只能靠 CI。
- ⚠️ `apk-m279` 那次的教训：**release 步骤挂在 `success()` 上**，所以新加的构建步骤
  一律 `continue-on-error` + `set +e`，别让它连累发版。

## 代码位置

| 文件 | 内容 |
|---|---|
| `app/build.gradle.kts` | `release` 构建类型：不 minify、`isDebuggable=false`、**沿用 `.debug` 包名后缀**（否则覆盖安装 = 数据全丢） |
| `app/src/main/kotlin/app/tavern/PageStack.kt` | 转场：预热 → 拍快照（两张硬件位图）→ 动画贴图；`shown` 判据；扔离场页内容；`PageCostWatch`（现关） |
| `app/src/main/kotlin/app/tavern/ChatScreen.kt` | 气泡正文 `remember(…markupText)`、揭示节奏、`ChatCostWatch`（现关，含气泡/列表/输入区打点） |
| `.github/workflows/ci.yml` | 出 debug + release 两个包；**三验回执**写进 release 说明；失败时公开日志 |
| `app/src/main/kotlin/app/tavern/DetailPage.kt` · `Glass.kt` · `LiquidGlass.kt` | 玻璃：磨砂 1/8 底片、投影、AGSLL 着色器 |

## 回退点

- **`apk-m287`**（收尾：关打点）＝当前基线。
- **`apk-m286`**（加 release 包）＝掉帧结案的那一版。
- `apk-m277`（`ec25cb6`）＝玻璃/快照都正常的最后一个 debug 基线。
- `apk-m264`（`8b39249`）＝更早的玻璃稳定版。

## 建议的 skills

| skill | 为什么 |
|---|---|
| `diagnosing-bugs` | 这一轮先造证据再改：先拆账（组合/测量/拍图），再换构建类型，才把 8–15 倍找出来 |
| `verification-before-completion` | 本机编不了 `:app`；"好了"必须是 release 包真机数据 |
| `handoff` | 下次交接照它写 |
