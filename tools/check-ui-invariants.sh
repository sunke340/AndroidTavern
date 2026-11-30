#!/usr/bin/env bash
# 校验 docs/ui-invariants.md 里那些"能自动查"的不变量。
#
# 为什么要有：这些坑每一条都真机上坏过（页头材质/间距、超高气泡按不到正文、选字拖动列表…），
# 而本机编不了 :app、也没有模拟器 —— 只能靠**结构级/文本级**的检查兜底。
# 判据不成立的条目**不许**写进表里（见 docs/ui-invariants.md 的验收规则）。
#
# 已完成：INV-01 … INV-08 + INV-11（菜单宿主）+ INV-12（揭示节奏结构）
# 待做：无（INV-09 / INV-10 分别由 tools/test-core.sh 与 tools/check-ui-map.sh 管）
#
# 本机可跑：bash tools/check-ui-invariants.sh
# 自测（判据会不会红）：把被测目录指到一份改坏的副本，例如
#   cp -r app /tmp/selftest && <改坏> && \
#   UI_INVARIANTS_APP=/tmp/selftest/src/main/kotlin/app/tavern bash tools/check-ui-invariants.sh
set -euo pipefail
cd "$(dirname "$0")/.."

python3 - <<'PY'
import os, re, sys, pathlib

APP = pathlib.Path(os.environ.get('UI_INVARIANTS_APP', 'app/src/main/kotlin/app/tavern'))
problems = []

def blank_comments(text):
    """把注释内容替换成空格（保留换行与偏移），否则注释里提到 `Surface(...)` 会误报。"""
    out = list(text)
    i, n = 0, len(text)
    while i < n:
        if text.startswith('//', i):
            while i < n and text[i] != '\n':
                out[i] = ' '
                i += 1
        elif text.startswith('/*', i):
            while i < n and not text.startswith('*/', i):
                if text[i] != '\n':
                    out[i] = ' '
                i += 1
            for k in range(i, min(i + 2, n)):
                out[k] = ' '
            i += 2
        else:
            i += 1
    return ''.join(out)

def read_code(path):
    return blank_comments(path.read_text(encoding='utf-8'))

def line_of(code, token):
    return code.count('\n', 0, code.index(token)) + 1

# ---- INV-01：页头材质与首项让位只由骨架决定 ----
# 骨架把最终 top 交出来（状态栏 + 页头 + contentSpacing），页面只写 padding.calculateTopPadding()。
# 页头自己加一笔 = 两次事故（首项多 12dp / 世界书列表少 64dp）；headerMode 吃默认值 =
# 页面在判据里变盲区（6f4dd53 的卡配置分发就是这么静默坏掉的）。
SCAFFOLD = 'GlassDetailScaffold('
for p in sorted(APP.glob('*.kt')):
    full = read_code(p)
    if SCAFFOLD not in full or p.name == 'DetailPage.kt':   # 骨架自己合法地用这些名字
        continue
    for token in ('contentTopInset', 'frostedHeader', 'DetailScrollUnderTop',
                  'DetailHeaderHeight', 'statusBarTop('):
        if token in full:
            problems.append(
                f'INV-01: {p.name}:{line_of(full, token)} 用了 {token}'
                f'（页头与首项让位只能由骨架给，页面不许自己算）'
            )
    if 'calculateTopPadding() +' in full:
        problems.append(
            f'INV-01: {p.name}:{line_of(full, "calculateTopPadding() +")} 在 padding 上自己加了一笔'
            f'（只能写 padding.calculateTopPadding()，额外留白走 contentSpacing）'
        )
    calls, modes = full.count(SCAFFOLD), full.count('headerMode =')
    if modes < calls:
        problems.append(
            f'INV-01: {p.name} 有 {calls} 处 GlassDetailScaffold 调用，只有 {modes} 处显式传 headerMode'
            f'（不许吃默认值：默认值会让页面在判据里变盲区）'
        )

# ---- INV-04：玻璃三铁律（文本近似） ----
# ① 只有 Glass.kt 能碰模糊/折射；② 录图层只许 DrawScope.record(size) 扩展（四参数成员版会把内容
# 照旧画到主画布，图层是空的）；③ renderEffect 挂节点上，不许在 draw 时"设了再清"。
GLASS_FILE = 'Glass.kt'
for p in sorted(APP.glob('*.kt')):
    full = read_code(p)
    if p.name != GLASS_FILE:
        if '.blur(' in full:
            problems.append(
                f'INV-04: {p.name}:{line_of(full, ".blur(")} 直接用了 Modifier.blur'
                f'（玻璃只能走 GlassSurface，入口在 Glass.kt）'
            )
        if re.search(r'\bhaze\w*', full, re.I):
            problems.append(f'INV-04: {p.name} 出现 haze（Haze 已弃用，见 ADR 0005）')
    if 'renderEffect = null' in full:
        problems.append(
            f'INV-04: {p.name}:{line_of(full, "renderEffect = null")} 在绘制时清 renderEffect'
            f'（等于没设；要挂到 graphicsLayer 节点上）'
        )
    for m in re.finditer(r'\.record\(', full):
        i, depth, start = m.end(), 1, m.end()
        while i < len(full) and depth:
            if full[i] == '(':
                depth += 1
            elif full[i] == ')':
                depth -= 1
            i += 1
        args = full[start:i - 1]
        # 只数**顶层**逗号：record(size = IntSize(w, h)) 里那两个逗号在嵌套括号里，不算多参数
        depth, commas = 0, 0
        for ch in args:
            if ch in '([{':
                depth += 1
            elif ch in ')]}':
                depth -= 1
            elif ch == ',' and depth == 0:
                commas += 1
        if 'density' in args or 'layoutDirection' in args or commas >= 2:
            problems.append(
                f'INV-04: {p.name}:{line_of(full, m.group())} 用了四参数的 GraphicsLayer.record'
                f'（内容会照旧画到主画布、图层是空的；要用 layer.record(size) 那个扩展）'
            )

# ---- INV-02：聊天页气泡底板不是 Material3 Surface ----
# Surface 的 clip(shape) 会让超高气泡的子树在约 8k px 之后收不到触摸（选字完全无反应、画面正常）。
chat = APP / 'ChatScreen.kt'
src = chat.read_text(encoding='utf-8')
code = blank_comments(src)

# 函数区间：以行首 `private fun X(` 为界
bounds = [(m.start(), m.group(1)) for m in re.finditer(r'^private fun (\w+)\(', src, re.M)]
bounds.append((len(src), '<eof>'))
def enclosing(pos):
    for (start, name), (end, _) in zip(bounds, bounds[1:]):
        if start <= pos < end:
            return name
    return '?'
for m in re.finditer(r'(?<![A-Za-z])Surface\(', code):
    owner = enclosing(m.start())
    if owner != 'RequestDialog':
        line = code.count('\n', 0, m.start()) + 1
        problems.append(
            f'INV-02: ChatScreen.kt:{line} 在 {owner} 里用了 Material3 Surface（消息底板必须是 MessagePanel）'
        )

# ---- INV-03：选字不许拖动列表 ----
if 'LocalBringIntoViewSpec provides NoFocusScrollSpec' not in src:
    problems.append('INV-03: ChatScreen.kt 没把 LocalBringIntoViewSpec 换成 NoFocusScrollSpec（选字会拖动列表）')

# ---- INV-05：弹层只能用抽屉宿主，不许 ModalBottomSheet / 页面内 composed ----
modal = sorted(str(p) for p in APP.glob('*.kt') if 'ModalBottomSheet' in p.read_text(encoding='utf-8'))
if modal:
    problems.append('INV-05: 出现了 ModalBottomSheet（采不到内容层，只能走 SheetController）：' + ', '.join(modal))
# GlassSheetScaffold 只允许出现在抽屉宿主与一级页里
allowed = {'ActionSheet.kt', 'MainScreen.kt'}
for p in APP.glob('*.kt'):
    if 'GlassSheetScaffold(' in p.read_text(encoding='utf-8') and p.name not in allowed:
        problems.append(f'INV-05: {p.name} 直接画了 GlassSheetScaffold（页面只该 sheet.show(...)）')

# ---- INV-11：胶囊菜单只能由骨架画，页面不许再回 DropdownMenu ----
# 为什么：DropdownMenu 是独立窗口，采不到页面内容层 —— 一回去就是纯色板，玻璃白做。
# 2026-12-01 起菜单不再是"第二个节点"：`CapsuleMorphHost` 画的是**按钮本身**，
# 打开时同一个节点长成面板。所以宿主只许在 CapsuleMenu.kt（定义）与 DetailPage.kt（骨架）出现。
allowed_menu = {'CapsuleMenu.kt', 'DetailPage.kt'}
for p in APP.glob('*.kt'):
    text = blank_comments(p.read_text(encoding='utf-8'))
    if 'CapsuleMorphHost(' in text and p.name not in allowed_menu:
        problems.append(f'INV-11: {p.name} 自己画了 CapsuleMorphHost（只有骨架能画）')
    # 「两个节点交接」那套不许回来：LocalCapsuleAnchor 是给"页头画一颗、宿住再画一块"用的，
    # actionAlpha 是页头那颗圆的淡出。它们一出现就说明又劈成两个表面了（必然重叠/双影）。
    if 'LocalCapsuleAnchor' in text:
        problems.append(f'INV-11: {p.name} 又用了 LocalCapsuleAnchor（胶囊必须是同一个节点，不做两层面交接）')
    if p.name == 'DetailPage.kt' and 'actionAlpha' in text:
        problems.append('INV-11: DetailPage 又给页头胶囊加了淡出（按钮不许淡出，它就是菜单本体）')
    # 页头胶囊的菜单一律走 CapsuleMenuController；DropdownMenu 只留给"列表页右上导入"这类
    # 非玻璃场景（世界书/正则/预设），聊天页与卡详情不许再出现。
    if p.name in {'ChatScreen.kt', 'CharacterDetailScreen.kt'} and 'DropdownMenu(' in text:
        problems.append(f'INV-11: {p.name} 又用了 DropdownMenu（应改走胶囊菜单）')

# INV-11b：骨架里喂给页头 `actions` 的那个 CompositionLocalProvider，必须也提供胶囊菜单。
# 为什么：聊天页 / 卡详情的 ⋮ 就在 actions 里读 `LocalCapsuleMenu.current` —— 少了这一行，
# 读到的就是"没有宿主"的默认实例，`show()` 只留一行日志、屏幕上什么都不弹。
# 2026-11-27 真机 v181「右上角菜单点不动」就是这条（当时只有内容区与输入区两个 provider 有它）。
detail_page = (APP / 'DetailPage.kt')
if detail_page.exists():
    text = blank_comments(detail_page.read_text(encoding='utf-8'))

    def provider_before(anchor_token):
        r"""紧贴在 `anchor_token` 前面那个 CompositionLocalProvider 的实参文本。

        **不能**用正则一把梭：`[\s\S]*?` 会从文件里第一个 provider 一路吞到锚点，
        中间的输入区 provider 也带着同一行，于是"删掉了也判绿"（自测时抓到过）。
        """
        anchor = text.find(anchor_token)
        if anchor <= 0:
            return None
        open_at = text.rfind('CompositionLocalProvider(', 0, anchor)
        if open_at < 0:
            return None
        depth = 0
        for k in range(open_at + len('CompositionLocalProvider'), len(text)):
            if text[k] == '(':
                depth += 1
            elif text[k] == ')':
                depth -= 1
                if depth == 0:
                    return text[open_at:k]
        return None

    for token, why in (
        ('DetailHeader(', '页头'),
        # `actions()` 现在是在宿主的 provider 里渲染的 —— 那一层少了这一行，⋮ 拿到孤儿实例，
        # `open()` 只留一行日志、屏幕上什么都不弹。
        ('CapsuleMorphHost(', '胶囊宿主'),
    ):
        args = provider_before(token)
        if args is not None and 'LocalCapsuleMenu provides' not in args:
            problems.append(
                f'INV-11: GlassDetailScaffold 的{why} provider 没提供 LocalCapsuleMenu'
                '（⋮ 会静默点不动）',
            )

# ---- INV-12：揭示节奏的两个结构性约束（改回去就等于把"抽搐"放回来）----
chat = (APP / 'ChatScreen.kt')
if chat.exists():
    text = blank_comments(chat.read_text(encoding='utf-8'))
    # 1) 打印期不许桥接：`followBridgePx()` 里必须有 `revealKey != null -> 0f` 这一支
    if 'fun followBridgePx(): Float = when {' in text:
        head = text.split('fun followBridgePx(): Float = when {', 1)[1][:600]
        if 'revealKey != null -> 0f' not in head:
            problems.append(
                'INV-12: followBridgePx() 少了"打印期恒 0"那一支 —— 打印中的气泡不许桥接（见 plan-reveal-pacing §3.12）',
            )
    else:
        problems.append('INV-12: ChatScreen 里找不到 followBridgePx()（跟随的唯一判定点）')
    # 2) 推进数学只许来自 core 的 RevealPacer，不许在页面里再手写一份
    if 'reveal.pacer.step(' not in text:
        problems.append('INV-12: 推进没用 core/model 的 RevealPacer.step()（那段数学有单测，别在页面里重写）')
    if 'reveal.pending' in text or 'reveal.lastTickNanos' in text:
        problems.append('INV-12: 页面里又出现了 pending / lastTickNanos —— 那属于 RevealPacer')

# ---- INV-06：每个可滚动面都要挂橡皮筋 ----
# 顺序（rubberOverscroll 要排在 verticalScroll/LazyColumn 之前）没法可靠地用文本判，这里只判"有没有"。
SCROLL_WHITELIST = {
    # 弹层宿主：内容区高度被限制在 62% 屏高、把手拖拽在另一个节点上（拖位移会连带整个弹层），
    # 现在没挂橡皮筋；要加先真机验证手势不打架（别顺手加）
    'ActionSheet.kt',
}
for p in sorted(APP.glob('*.kt')):
    if p.name in SCROLL_WHITELIST:
        continue
    full = read_code(p)
    scrolls = full.count('verticalScroll(') + full.count('LazyColumn(')
    if scrolls and 'rubberOverscroll' not in full:
        problems.append(
            f'INV-06: {p.name} 有 {scrolls} 处可滚动面但没挂 rubberOverscroll（拉到头没有回弹）'
        )

# ---- INV-08：颜色只从 Theme.kt / Style.kt 取 ----
COLOR_WHITELIST = {
    'Theme.kt',          # 调色板本身
    'GalleryScreen.kt',  # 组件预览页的"色带底图"，是演示内容不是主题色
}
for p in sorted(APP.glob('*.kt')):
    if p.name in COLOR_WHITELIST:
        continue
    full = read_code(p)
    m = re.search(r'Color\(0x|0xFF[0-9A-Fa-f]{6}', full)
    if m:
        problems.append(
            f'INV-08: {p.name}:{line_of(full, m.group())} 写了字面色值'
            f'（只从 Theme.kt / Style.kt 取；深色模式会发灰）'
        )

# ---- INV-07：底部让位取并集，不许相加 ----
for p in APP.glob('*.kt'):
    text = p.read_text(encoding='utf-8')
    for bad in ('navBottom + imeBottom', 'imeBottom + navBottom'):
        if bad in text:
            problems.append(f'INV-07: {p.name} 把导航栏与键盘相加了（应取 max）：{bad}')

if problems:
    print('FAIL: 不变量被破坏：')
    for p in problems:
        print('  -', p)
    print()
    print('别硬改检查：先看 docs/ui-invariants.md 里这条的"为什么"，再决定是实现错了还是判据该调整。')
    sys.exit(1)

print('OK: 已实现的不变量都成立（INV-01 页头入口 / INV-02 消息底板 / INV-03 选字不拖列表 / '
      'INV-04 玻璃三铁律 / INV-05 弹层 / INV-06 橡皮筋 / INV-07 让位并集 / INV-08 颜色来源 / '
      'INV-11 菜单宿主 / INV-12 揭示节奏结构）')
PY
