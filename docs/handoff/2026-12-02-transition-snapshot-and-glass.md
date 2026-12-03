# 接手卡 · 2026-12-02 · 转场快照已落地；剩下的是「组合成本」和「玻璃每帧成本」

> ⚠️ **已被 [2026-12-03-release-build-and-transition-closeout.md](2026-12-03-release-build-and-transition-closeout.md) 取代**。
> 本卡里的组合/测量数字**全部是 debug 包的账**（比 release 慢 8–15 倍），别再拿它当现状。

> **本页是最新那份**（上一张 [2026-12-01-glass-and-prewarm.md](2026-12-01-glass-and-prewarm.md) 只作历史读）。
> 规则 → [AGENTS.md](../../AGENTS.md) + [app/AGENTS.md](../../app/AGENTS.md)｜
> 现状 → [status.md](../dev/status.md)｜坑 → [pitfalls.md](../dev/pitfalls.md)

## 30 秒

- **代码 / 最新包**：HEAD `7b93dad` = **`apk-m283`**（已推 origin）：只加测量 —— 把每条气泡的
  3.6ms 拆成「正文行 / 动作行 / 其余」。等真机日志。
- **已经成立的一件事**：**转场快照**（硬件位图）。转场从「每帧重画两页、gpu 12–22ms、30 帧」
  变成「每帧两次纹理合成、**gpu 1.9ms**、**35 帧/300ms**（120Hz 满帧）」。
- **重新拆过 trace 之后，优先级变了**（2026-12-02 中午，推翻本卡原来那条）：
  1. **进聊天 95–187ms 静止期** —— 聊天页每次从零组合（重组 32–68ms / 测量最大 41–124ms），最大的一笔；
  2. **返回时拍快照 60–90ms** —— `toImageBitmap()` 是 GPU→CPU 同步读回，返回那"卡一下"就是它；
     返回的**组合只有 2.8–6.1ms**（根页常驻生效了，本卡原来写的"47ms 整页组合"是**没有快照那版**的数字）；
  3. 重新生成并打断后，气泡长回来会闪一下（收缩窗口与"打印补齐"叠在一起）；
  4. **玻璃每帧成本**：非转场（滚动/日常）`gpu` p50 **6.8–8.1ms**、p90 9–18ms。
- **`apk-m278` 的日志已经回来了**（见下"逐次转场"里那张表），三笔钱都点清了：
  离场页重建 29ms、快照往返 31ms（**上传 19 > 读回 12**）、录制帧 draw 42ms。
  `apk-m279` 就是按这三笔下的刀。
- **下一步**：`apk-m283` 真机日志 —— 看 `首屏气泡 … 组合合计 Xms（正文行 Yms / 动作行 Zms）`
  这三格谁大，按它砍。已知：23 条气泡组合 83ms（3.6ms/条）、布局 21ms、玻璃着色器 0–1ms；
  **进聊天 182ms 那一帧就是它**，返回已经到 55–85ms / 7 成满帧。

## 这一轮做完的（按包）

| 包 | commit | 做了什么 | 结果 |
|---|---|---|---|
| `apk-m266` | `4001dc3` | A：列表让位初值 80dp→48dp；B：磨砂直接从内容按 1/8 录（去掉全屏中间层） | 转场帧数无变化，观感正常 |
| `apk-m267` | `0d6bf1f` | 预热帧把入场页**真的画出来**（alpha=1/255）+ 自适应预热 + 转场期间不重录磨砂 + 慢帧探针 | nav 帧数回到 35，但 `total` 仍 14.8ms |
| `apk-m268` | `b131bef` | `progress.value` 读进 `graphicsLayer{}`（不再每帧重组） | ui 3.5ms，仍超预算 |
| `apk-m269` | `d16ea2c` | 转场冻结（`toImageBitmap` 贴图） | **反效果**：软件位图每帧上传 28MB，ui 22.6ms / draw 6.0ms / 单帧 807ms。已撤 |
| `apk-m270` | `3ab35ea` | 转场期间玻璃降档（关模糊/着色器/投影） | **反效果**：玻璃变透明、丢阴影，帧数也没变好。已撤 |
| `apk-m271` | `f1908e2` | 根页（tabs）常驻组合树，返回不再重建 | 引入闪烁（见下） |
| `apk-m272` | `2569fdd` | 修闪烁：判据换成稳定的 `shown`，入场页等转场真的开始才画 | ✅ |
| `apk-m273` | `c105ca2` | 气泡正文 `remember(内容, displayText, 颜色)`（不再每次重组跑正则+解析）；加 4 段 trace | ✅ |
| `apk-m274` | `70ff79c` | **转场快照**：预热期拍两张**硬件位图**，动画期间只贴图 | gpu 1.9ms、35 帧 ✅ |
| `apk-m275` | `59c4dc0` | 修「新页闪一下」：`warming` 保持到拍完快照 | ✅ |
| `apk-m276` | `6bd526f` | 探针常开 + 删磨砂层高斯 + 液态档不建亮线节点 | **观感回归**（玻璃透明），已回滚 |
| `apk-m277` | `ec25cb6` | 回滚 m276 的玻璃改动，保留探针常开 | ✅ 当前基线 |

## 三条已经拍板的决定（别再重新提）

1. **转场快照保留**。`GraphicsLayer.toImageBitmap()` 给的是**软件位图**，必须
   `copy(Bitmap.Config.HARDWARE, false)` 落到显存再画，否则就是 m269。
   日志 `转场快照 … config=HARDWARE` 是硬证据。
2. **玻璃不能"降档"**（m270 的教训）：液态档的面色、镜面、亮线、投影全由那两样给，
   关掉就是"透明 + 没阴影"。要省只能省**每帧必付的离屏/模糊**，不能省效果本身。
3. **判"画谁"必须用稳定且永远指向真页的值**（m271→m272 的教训）：`shown`（屏幕上底下那页）
   + 入场页只在 `running || warming || snapshotting` 时画。别用协程里才设的临时值。

## 已经量到的事实（trace 分析，别再猜）

**转场期间**（`apk-m277` 真机日志，去重后）：
- `转场` 慢帧 17 个：`total` p50 9.5、`gpu` p50 **2.5**（快照生效）；尖峰来自拍图那一帧（ui 60–95ms）。
- `nav 转场 Slide 用时 284–292ms，帧 34–35，最长帧 8–15ms`。

**非转场**（滚动/日常，375–396 帧）：`total` p50 14–19、`ui` p50 5.3、`render` p50 2.8、
**`gpu` p50 6.8–8.1 / p90 9–18 / max 30**。

**Perfetto trace 拆解**（`/tmp/traces/*.perfetto-trace`，工具见文末）：
- `Record View#draw()` 的**最长子项不是绘制**，而是 `AndroidOwner:measureAndLayout`
  （906ms / 最坏 **138.5ms**）；真正的 `AndroidOwner:draw` 只有 5.5ms。
- `measureAndLayout` 的子项：**`Compose:recompose` 最坏 27.3ms**、`Compose:applyChanges` 8ms、
  `TextLayout:initLayout` 3.4ms。
- **结论：那 47ms 是「组合 + 测量」，不是「绘制」。组合可以提前做**（预热/按下手指/数据就绪）。
- 玻璃档 vs 轻量档（同一台机器、同一份代码）：转场每帧 `RT Drawing` 2.1→5.6ms、
  `GPU 完成等待` 3.2→9.2ms、300ms 里 35 帧→30 帧。**玻璃是公共成本**。

**逐次转场**（把两条 trace 按 `nav.warm` 拆开，六次，两条 trace 结论一致）：

| 转场 | 预热静止期 | 其中的重组 | 测量最大值 |
|---|---|---|---|
| **进聊天**（push） | **95–187ms** | 32–68ms | 41–124ms |
| **返回 tabs**（pop） | **9.6–17.4ms** | 2.8–6.1ms | 没有一次 >11ms |

**`apk-m278` 真机日志（返回 tabs，点击 → 动画开始 ≈150ms）**：

| 时刻 | 事件 | 数字 |
|---|---|---|
| 44.246 | `页面布局 chat(离场)` | **29ms**（`key(selectionEpoch)` 重建整棵消息列表） |
| 44.278 | `转场预热 新页首帧` | 58ms（4 帧，等 **77ms**） |
| 44.289 | 快照录制帧 | `draw=42.2ms`（两页各画一遍 + 磨砂再各录一遍） |
| 44.320 | `转场快照 捕捉` | 42ms = 录 11 + 读回 12 + **上传 19** |
| 44.607 | `转场 Slide` | **287ms，35 帧，最长帧 8ms** |

- **上传（`copy(HARDWARE)`）比读回贵** —— 所以"换 `PixelCopy`"这条不用再试了，方向错了。
- `页面组合` 一条都没记到：页面函数体不慢，钱全在测量期的子组合里。

- 那条 27.3ms 的 `Compose:recompose` 落在**进聊天**的 `nav.warm`（176.9ms）里面，
  采样到的方法栈是 `ChatScreenKt`（91 次）/`DetailPageKt`（26 次）—— **不是返回**。
- 它的父链是 `Record View#draw()` → `AndroidOwner:measureAndLayout` → `Compose:recompose`，
  也就是 **`LazyColumn` 在测量期做的子组合**。所以"只量页面组合"量不到它，
  `apk-m278` 才在内容最内层加了一个 `Modifier.layout` 单独量测量。
- 两条 trace 都是 `m271–m273`（有 `nav.warm`/`nav.anim`、没有 `nav.snapshot`）。

## 未解问题（按优先级）

1. **进聊天 95–187ms**（现在最大的一笔，`apk-m279` 没碰它）：聊天页每次从零组合。
   方向：让首帧便宜，或者像根页一样常驻。**`apk-m279` 已经删掉了 `key(selectionEpoch)` 那套
   离场重建**（改成 `PageStack` 拍完快照后扔内容），所以"常驻聊天页"这条路不再被它挡着 ——
   但常驻就要处理"离场期间串流还在长"的情况，先拿 `apk-m279` 的 `页面组合/页面布局 chat` 数据。
2. ~~**拍图阻塞 60–93ms**~~ → 试过"只拍一张 + 另一页贴图层"，**失败了**（`apk-m279`：
   滑走页空白 + 没省钱 + 掉帧）。现在两页都拍位图（42–47ms）。
   **`PixelCopy` 不用试**：上传（19ms）比读回（12ms）贵，它不是读回的问题。
   **图层不能当快照**：离场页的内容一旦扔掉，录好的图层里引用的子节点会被释放，图层就画不出
   东西了 —— 这是位图和图层的关键区别（位图是拷贝）。
   若还要再省，只剩"降半分辨率"（会牺牲滑动中的清晰度，没用户点头不做）。
3. **气泡闪一下**（重新生成 + 打断）：看 `collapseKey` / `collapseHeight` / `clampSize` 那段，
   怀疑是收缩窗口结束那一帧「裁剪态 → 自然态」走了两套绘制路径。
4. **玻璃每帧 8ms**（不降质感的优化方向）：
   - A. **整页一次预模糊**：现在每个面各自 `Modifier.blur(12dp)`，改成在 1/8 底片层上模糊一次；
   - B. **阴影改渐变**：去掉每面一次的 14dp 高斯；
   - C. **着色器解析梯度**：`sdfNormal` 现在算 4 次 SDF，改成 1 次（数学等价）。
   已否决：整体删模糊（m276 玻璃透明）；转场降档（m270）。
5. **预热静止期 66–180ms**（点下去到动）：快照缓存（离开时留图、回来先贴）能把它消掉，
   但要先解决 1/2，否则只是把 47ms 挪到换回活页那一刻。

## 已被否决 / 别再提

- **SurfaceControl / TextureView / 独立转场层**：我们转场每帧已经 1.9ms GPU、35 帧满帧，
  没有收益；页面是两页整屏平移，玻璃在页面内部，不是转场特效。
- **`Modifier.blur` / Haze 做玻璃**（ADR 0006 的旧账）：这台机器上不出模糊。
- **让隐藏页保持每帧绘制**：那是拿 2–3ms/帧的持续成本换一次 47ms 尖峰，不划算。
- **"Android 不支持异步所以只能挪位置"**：这句话不准确 —— 47ms 主要是**组合**，
  组合可以提前（预热/按下手指），只有"同一棵 View 树的绘制记录"受 UI 线程约束。
- **`androidx.compose.runtime:runtime-tracing`**（2026-12-02 试过又撤）：1.7.6 的 tracer 走
  **Perfetto SDK**（`PerfettoSdkTrace` → `nativeTraceEventBegin`），SDK 没握手时直接空转、
  **不回落 atrace**；而真机抓 trace 用的是系统「系统跟踪」（atrace 类别），没有 SDK data source，
  装了也看不到任何 composable 名字。要组合级归因就用自打点（`apk-m278` 那两笔），别装它。

## 出包与验证流程（这一轮验证过）

- 本机编不了 `:app`：`git tag apk-mNNN && git push origin main apk-mNNN` 触发 CI。
- 三验：`sha256`（GitHub release asset 的 `digest` 字段可直接对）、`BUILD_ID`
  （`classes17.dex` 里 grep 提交 sha）、`tools/verify-apk.sh <apk> 55:E0:C6:…:0B:E7`。
- **下载必须带 `-L`**：`releases/download/...` 是 302 跳 `objects.githubusercontent.com`，
  不加 `-L` 只拿到 0 字节（踩过）。
- **tag 失败的两种情况**：release 没建成 → 可以删 tag 重打；release 已存在 → 必须换新号。
- **trace 分析**（`/tmp` 重启会没，命令留在这里）：
  ```bash
  # 工具：Perfetto 的 trace_processor（Google 的存储在这台机器上连不通，用 GitHub release）
  curl -4 -sSL -o /tmp/tp.zip \
    https://github.com/google/perfetto/releases/download/v59.1/linux-amd64.zip
  python3 -c "import zipfile;zipfile.ZipFile('/tmp/tp.zip').extractall('/tmp/perfetto-bin')"
  /tmp/perfetto-bin/linux-amd64/trace_processor_shell query --format markdown \
    <trace> "select name, count(*), round(sum(dur)/1e6,1) from slice group by name order by 3 desc limit 20;"
  ```
  常用查询：`slice`（名字/父子：`parent_id`）、`actual_frame_timeline_slice`（真实呈现帧）、
  `expected_frame_timeline_slice`、`process`/`thread`/`thread_track`（按进程/线程归因）。

## 代码位置

| 文件 | 内容 |
|---|---|
| `app/src/main/kotlin/app/tavern/PageStack.kt` | 转场：预热 → 拍快照（硬件位图）→ 动画贴图；`shown` 判据；`SlowFrameProbe`（常开）；`LocalPageAnimating` |
| `app/src/main/kotlin/app/tavern/DetailPage.kt` | `GlassDetailScaffold`：内容直接上屏 + 磨砂 `recordFrostOf` 1/8；`glass.frost` trace 段 |
| `app/src/main/kotlin/app/tavern/Glass.kt` | `GlassSurface`：磨砂层（`blur(12dp)` + 1/8 底片）、投影、亮线、`recordFrostOf` |
| `app/src/main/kotlin/app/tavern/LiquidGlass.kt` | AGSL 着色器（`sdfNormal` 算 4 次 SDF，是 C 项优化目标） |
| `app/src/main/kotlin/app/tavern/ChatScreen.kt` | 气泡正文 `remember(…markupText)`、揭示节奏、收缩窗口（气泡闪的嫌疑区） |
| `docs/dev/pitfalls.md` | 这一轮的坑都记了：截图法反效果、玻璃不能降档、判"画谁"要稳定、FrameMetrics 没有那两个常量 |

## 回退点

- **`apk-m278`**（`f413402`）＝当前基线（= `apk-m277` + 测量打点；真机日志要它）。
- **`apk-m277`**（`ec25cb6`）＝不带打点的干净基线（转场快照 + 观感正常 + 探针常开）。
- `apk-m275`（`59c4dc0`）＝快照 + 闪烁修复（m277 只多了"探针常开"）。
- `apk-m272`（`2569fdd`）＝没有快照的稳定版（转场 35 帧 callbacks、但每帧 gpu 6–16ms）。
- `apk-m264`（`8b39249`）＝玻璃三条全修好、用户确认过的老基线。

## 建议的 skills

| skill | 为什么 |
|---|---|
| `diagnosing-bugs` | 这一轮四次"猜错方向"（m269/m270/m276）都是没先造出可观测证据；先量再改 |
| `verification-before-completion` | 本机编不了 `:app`，任何"好了"都要 CI 绿 + 真机数据 |
| `handoff` | 下次交接照它写 |
