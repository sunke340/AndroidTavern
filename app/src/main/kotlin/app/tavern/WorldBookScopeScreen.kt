package app.tavern

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/**
 * 会话 / 角色卡层级的**世界书书单**（R3，2026-11-30）。
 *
 * 和设置 → 世界书同一套结构：每本书一行（右侧开关），点进去逐条开关。
 * 区别是这一层的选择写在 `ConfigOverride.bookOverrides` 里，按 会话 > 卡 > 全局/文件 生效。
 *
 * 开关显示的是**这一层的生效值**（会话页：会话 > 卡 > 文件；卡页：卡 > 文件），
 * 用户点了写的是**当前层**；要回到"跟随"用页头菜单「恢复跟随」。
 */
@Composable
fun WorldBookScopeScreen(state: UiState, viewModel: ChatViewModel) {
    val scope = state.nav.worldBookScope ?: return
    val rows = viewModel.scopedBooks.rows(scope)

    GlassDetailScaffold(
        title = "世界书",
        subtitle = if (scope == ConfigScope.Session) "本条会话" else "这张卡",
        onBack = viewModel.scopedBooks::closeScope,
        glass = state.visualEffects.effective() == VisualEffects.Glass,
        headerMode = DetailHeaderMode.Translucent,
        contentSpacing = Space.l,
        actions = {
            CapsuleIcon(
                icon = Icons.Filled.Refresh,
                contentDescription = "恢复跟随",
            ) { viewModel.scopedBooks.resetScope() }
        },
    ) { padding ->
        if (rows.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "还没有世界书：先在设置里导入，或给角色卡加内嵌书。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@GlassDetailScaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().rubberOverscroll(rememberRubberOverscroll()),
            contentPadding = PaddingValues(
                start = Space.l,
                end = Space.l,
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + Space.l,
            ),
        ) {
            itemsIndexed(rows, key = { _, row -> row.key }) { index, row ->
                GroupPiece(piece = rowPieceAt(index, rows.size)) {
                    ListRow(
                        title = row.title,
                        subtitle = if (row.embedded) {
                            "卡内嵌 · ${row.entryCount} 条"
                        } else {
                            "${row.entryCount} 条"
                        },
                        onClick = { viewModel.scopedBooks.openBook(row.key) },
                        trailing = {
                            Switch(
                                checked = row.enabled,
                                onCheckedChange = { viewModel.scopedBooks.setRowEnabled(row.key, it) },
                            )
                        },
                    )
                }
            }
        }
    }
}

/**
 * 某一本书在会话/卡层的**条目页**：逐条开关写当前层，点行暂不提供全文页
 * （这一层的页面栈已经比全局条目页深一层，全文页等以后需要再挂）。
 */
@Composable
fun ScopedBookEntriesScreen(state: UiState, viewModel: ChatViewModel) {
    val book = state.nav.scopedBook ?: return

    GlassDetailScaffold(
        title = book.title,
        subtitle = "${book.entries.size} 条",
        onBack = viewModel.scopedBooks::closeBook,
        glass = state.visualEffects.effective() == VisualEffects.Glass,
        headerMode = DetailHeaderMode.Translucent,
        contentSpacing = Space.l,
        actions = {
            CapsuleIcon(
                icon = Icons.Filled.Refresh,
                contentDescription = "这一本恢复跟随",
            ) { viewModel.scopedBooks.resetBook() }
        },
    ) { padding ->
        if (book.entries.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "这本书里没有条目。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@GlassDetailScaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().rubberOverscroll(rememberRubberOverscroll()),
            contentPadding = PaddingValues(
                start = Space.l,
                end = Space.l,
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + Space.l,
            ),
        ) {
            if (book.entries.any { it.forcedOn }) {
                item(key = "forced-hint") {
                    WorldBookForcedHint(
                        modifier = Modifier.padding(
                            start = RowToken.padH,
                            top = Space.xs,
                            bottom = Space.xs,
                        ),
                    )
                }
            }
            itemsIndexed(book.entries, key = { _, entry -> entry.uid }) { index, entry ->
                GroupPiece(piece = rowPieceAt(index, book.entries.size)) {
                    WorldBookEntryRow(
                        title = entry.title,
                        content = entry.preview,
                        checked = entry.enabled,
                        forcedOn = entry.forcedOn,
                        onToggle = { enabled ->
                            viewModel.scopedBooks.setEntryEnabled(entry.uid, enabled)
                        },
                    )
                }
            }
        }
    }
}
