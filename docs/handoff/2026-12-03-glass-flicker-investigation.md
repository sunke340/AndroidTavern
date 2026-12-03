# 接手卡 · 2026-12-03 下午 · 玻璃折射「轻微闪烁」查到哪一步了

> **本页是最新那份**。转场那条线已经结案，见
> [2026-12-03-release-build-and-transition-closeout.md](2026-12-03-release-build-and-transition-closeout.md)
> （那张卡里"装 release 包、别拿 debug 包量性能"的结论仍然有效，是这一轮的前提）。
> 规则 → [AGENTS.md](../../AGENTS.md) + [app/AGENTS.md](../../app/AGENTS.md)｜
> 现状 → [status.md](../dev/status.md)｜坑 → [pitfalls.md](../dev/pitfalls.md)

## 30 秒

- **问题**：液态玻璃（聊天页**输入胶囊**）下方有消息滑过时，折射会**轻微闪烁**。
- **代码 / 最新包**：`apk-m295`（= 回滚 m294 的冻结实验，回到 m293 状态：`FrostScale = 4f` + 探针在）。
- **已经排除的**（都有真机数据）：
  1. **不是逐帧交替**：120Hz 逐帧探针（74/74 帧、步长 1）在**慢速**滑动下测得
     `交替比 1.59 / 反相关 +0.22` —— 相邻帧变化**同向**，是平滑推进。
     （快滚时出现的 `反相关 −0.33` 是图像去相关造成的假象，别再用它当证据。）
  2. **不是放大网格**：磨砂区差分图的自相关在 lag 8 / lag 4 都没有峰（只有平滑衰减）。
  3. **不是降采样走样（至少不是主因）**：`FrostScale` 8→4（`apk-m288`）让离线残差降了 26%，
     但用户观感**没有改善**。
- **还没做的一步**：把磨砂层换成**位图拷贝冻结**再看。`apk-m294` 试的是"图层冻结"，
  结果玻璃**直接变黑** —— 因为录好的图层里引用的页面节点被回收后就是空的，空底片会被染黑
  （和 `apk-m279` 的"滑走页空白"是同一个根因，见 pitfalls）。
- **下一步最可能是**：如果位图冻结能让闪烁消失，就确认来自**磨砂层每帧重录**，
  然后做"降低更新频率 / 时间维混合"；如果消失不了，就去查 `Modifier.blur` 与着色器那一层。

## 这一轮试过什么（按包，别重复走）

| 包 | 做了什么 | 结果 |
|---|---|---|
| `apk-m288` | `FrostScale` 8 → 4（磨砂层 157×350 → 315×700） | 离线残差 −26%，**用户看不出改善**；磨砂填充成本 ×4 |
| `apk-m289` | 抓显示帧的探针（`PixelCopy`，玻璃区中间 60%×70%） | 编译红（缺 `LocalView` import） |
| `apk-m291` | 同上修好 | 首个数据点：74/74 帧、**步长 1**（真追上了 120Hz），交替比 0.93 |
| `apk-m292` | 探针加「反相关 + 位移序列」，取像素搬后台线程 | 快滚：反相关 −0.33、位移被 ±12 搜索边界夹住 |
| `apk-m293` | 加「静止对照」（滑动结束再抓 24 帧）、位移搜索放宽到 ±40px、抓帧挪到页面级 scope | 慢滚：交替比 1.59 / 反相关 +0.22 / 位移≈0 → **平滑，不是交替** |
| `apk-m294` | 磨砂层冻住（只在第一次录） | ❌ **玻璃变黑**（空图层 ⇒ 黑）。实验方式本身无效，已回退 |
| `apk-m295` | 回滚 m294 | 当前基线 |

## 测量工具（这一轮建的，能复用）

### 1. 应用内探针 `GlassProbe`

`app/src/main/kotlin/app/tavern/GlassProbe.kt`，`Enabled = true`。

- **触发**：每个进程**第一次滑动聊天列表**时自动跑；要再测就杀掉应用重开。
- **抓什么**：`PixelCopy` 取**窗口合成后的画面**（不经过相机），玻璃区中间那块 756×158，
  连续 ~74 帧（真机实测步长全是 1，即 120Hz 追得上）。
- **日志**（`tag=glass`）：
  ```
  闪烁探针[运动] 区域=756x158 采集 74/74 帧（步长中位 1，连续对 72 / 隔两帧对 72）：
    相邻差 X 同奇偶差 Y 交替比 R 反相关 C（…） 位移=[…]
  ```
- **判读**：
  | 指标 | 平滑运动 | 逐帧交替 |
  |---|---|---|
  | 交替比 `R = mean|f[i]-f[i-2]| / mean|f[i]-f[i-1]|` | **≈2** | **≈0**（1.41 = 互不相关） |
  | 反相关 `mean(sign(d[i])·sign(d[i-1]))` | **+0.3…+0.8** | **−0.5…−1** |
  | 位移序列（相邻帧垂直位移） | 同号、量级相近 | 正负交替 |
- ⚠️ 两个已知坑：
  - **必须慢慢拖**。滚太快图像本身就去了相关，反相关会被拉负（m292 就是这么误判的）；
  - **静止对照要留在聊天页**：`apk-m293` 那次的静止段没跑成，因为用户滑完就退页，
    抓帧协程随 `rememberCoroutineScope` 一起被取消了。要补这一项，得把抓帧放到**进程级 scope**
    （并且不能用 `withFrameNanos`，它要 `MonotonicFrameClock`；用 `Choreographer` 取帧）。
- 出结论后把 `Enabled` 置 false。

### 2. 离线录屏分析（30fps，只能做粗筛）

**先说结论：30fps 录屏对 120Hz 的现象是欠采样**，会把逐帧交替伪装成平滑变化。
所以它只能用来量"整体变化量/空间分布"，不能用来判"是否交替"。

- 环境（`/tmp` 重启会没，PyPI 约 1.4MB/s）：
  ```bash
  python3 -m pip install --target /tmp/pylibs imageio imageio-ffmpeg numpy pillow
  FF=/tmp/pylibs/imageio_ffmpeg/binaries/ffmpeg-linux-x86_64-v9.0.2
  ```
- 分析口径（脚本在这一轮的会话里，思路记下来更保险）：
  1. 取**纯磨砂区**（避开占位文字 `x<620` 和发送钮 `x>1640`），x 分三段；
  2. 用行均值剖面的互相关估出逐帧整体位移，**扣掉平移**再算残差；
  3. 静止段的帧间差是噪声底（实测 0.055–0.078），运动段要跟它比。
- 两次录屏的实测（纯磨砂区，对齐后残差）：

  | | 左 1/3 | 中 1/3 | 右 1/3 |
  |---|---|---|---|
  | `FrostScale=8` | 1.20 | **1.52** | 1.28 |
  | `FrostScale=4` | 0.87 | **1.12** | 0.94 |

  **中间最高，和用户观感一致**。（更早那版"两端 3.17/2.76"是错的：两个子带里混进了
  高对比度的静态 UI —— 占位文字和发送钮 —— 把它俩的边缘抖动算进去了。）

## 已经排除的判断（别再走一遍）

- **30fps 录屏能定位这个 bug**：不能，欠采样。
- **"两端圆角最严重"**：错，见上：是静态 UI 污染了分带。
- **快滚时反相关 −0.33 = 逐帧交替**：错，是图像去相关。
- **磨砂层可以用"录好的图层"冻住做对照**：不行，节点被回收后图层为空 ⇒ 玻璃变黑
  （同 `apk-m279`）。要冻必须冻**位图拷贝**。
- **`FrostScale` 是主因**：降到 4 之后观感没变，最多算次要成分。

## 下一步（按顺序，都还没做）

1. **位图冻结对照**（最省事、最关键）：`recordFrostOf` 改成"第一次录 → `toImageBitmap()`
   → `copy(HARDWARE)` → 之后每帧只画那张位图"。这样背景是**静止**的磨砂图，不会黑。
   - 闪烁消失 → 确认是**磨砂层每帧重录**造成的；
   - 闪烁还在 → 与磨砂无关，进第 3 步。
2. **若确认来自重录**：做「降低更新频率 / 时间维混合」。
   ⚠️ 不能直接混两个 `GraphicsLayer`（都会因节点回收失效），要么混位图（每帧回读，贵），
   要么先把磨砂改成"位图管线"再混。
3. **若与磨砂无关**：下一个对照关 `Modifier.blur`（`GlassBlur` 12dp），再下一个把着色器换成
   纯色面 —— 二分到底。
4. **`FrostScale` 定稿**：4 还是 8。4 的离线残差低 26% 但用户看不出改善，而磨砂填充成本 ×4；
   除非第 1 步证明重录是主因，否则倾向**退回 8**。
5. 玻璃 C 项优化（`sdfNormal` 现在算 4 次 SDF → 改成 1 次，数学等价）一直没做。

## 出包与验证

- `git tag apk-mNNN && git push origin main apk-mNNN`：tag 一次出 **两个包**
  （`app-debug.apk` 与 **`app-release.apk`**）。**性能/观感只看 release 包**。
- **三验不用下载**：CI 把 `sha256` / `BUILD_ID 所在 dex` / 签名写进 release 说明，
  读一次公开 API 即可：
  ```bash
  curl -sS "https://api.github.com/repos/sunke340/AndroidTavern/releases/tags/apk-mNNN" -o /tmp/rel.json
  # 对 digest、回执里的两项 sha256、dex 名、两个签名指纹
  ```
- 硬证据补充：**能覆盖安装就说明签名一致**（系统会拒绝不匹配的）。
- 本机编不了 `:app`；这一轮又吃了两次低级编译红（缺 import、在协程里读 `LocalView.current`），
  新文件提交前把 import 和"@Composable 读"再核一遍值得。

## 代码位置（当前状态）

| 文件 | 内容 |
|---|---|
| `app/src/main/kotlin/app/tavern/Glass.kt` | `FrostScale = 4f`（**m288 的 A/B，待定稿**）；`recordFrostOf` 1/8→1/4；`GlassSurface` 的磨砂放大 + `blur(12dp)` + 着色器 |
| `app/src/main/kotlin/app/tavern/LiquidGlass.kt` | AGSL 着色器：`uContent` = **放大后的磨砂**（不是实时内容！）、`sdfNormal` 算 4 次 SDF |
| `app/src/main/kotlin/app/tavern/DetailPage.kt` | `GlassDetailScaffold`：内容直接上屏 + `recordFrostOf` |
| `app/src/main/kotlin/app/tavern/GlassProbe.kt` | **这一轮新加的探针**（`Enabled = true`，出结论后关掉） |
| `app/src/main/kotlin/app/tavern/ChatScreen.kt` | 输入区上报玻璃区窗口坐标 + 滑动触发探针；`ChatCostWatch = false` |
| `app/build.gradle.kts` | `release` 构建类型（不 minify、`isDebuggable=false`、沿用 `.debug` 包名后缀） |

## 回退点

- **`apk-m295`**（回滚 m294）＝当前基线：`FrostScale=4` + 探针在 + 玻璃观感正常。
- `apk-m293` = 同一份代码（m295 只是它的回滚提交）。
- `apk-m287` = 关掉测量打点的收尾包（`FrostScale=8`、无探针）。
- `apk-m286` = 掉帧结案（加 release 构建类型）。

## 建议的 skills

| skill | 为什么 |
|---|---|
| `diagnosing-bugs` | 这一轮的价值全在"先造回路再猜"：30fps 回路不红 → 换成 120Hz 探针 → 才排除"逐帧交替" |
| `verification-before-completion` | 本机编不了 `:app`，"好了"必须是 release 包 + 真机数据 |
| `handoff` | 下次交接照它写 |
