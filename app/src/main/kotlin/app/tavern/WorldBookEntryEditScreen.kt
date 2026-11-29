package app.tavern

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/**
 * 世界书条目编辑（R7）：正文 / 关键字 / 顺序 / 开关，新增与修改共用。
 *
 * 只对**全局书**开放：卡内嵌书写在 PNG 里，改它要动卡文件，不在这条流程里。
 * 保存写回原始 `.json`：只替换这几个字段，不认识的键原样保留（见 `WorldBookPatch`）。
 */
@Composable
fun WorldBookEntryEditScreen(state: UiState, viewModel: ChatViewModel) {
    val draft = state.edit.worldBookEntryDraft ?: return
    val confirm = remember { ConfirmController() }
    var askDelete by remember { mutableStateOf(false) }

    GlassDetailScaffold(
        title = if (draft.uid == null) "新增条目" else "编辑条目",
        subtitle = draft.bookName,
        onBack = viewModel.worldBookEditor::close,
        glass = state.visualEffects.effective() == VisualEffects.Glass,
        headerMode = DetailHeaderMode.Translucent,
        confirmController = confirm,
        actions = {
            CapsuleIcon(
                icon = Icons.Filled.Check,
                contentDescription = "保存",
            ) { viewModel.worldBookEditor.save() }
        },
    ) { padding ->
        val overscroll = rememberRubberOverscroll()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = padding.calculateBottomPadding())
                .rubberOverscroll(overscroll)
                .verticalScroll(rememberScrollState())
                .padding(top = padding.calculateTopPadding())
                .padding(horizontal = Space.l, vertical = Space.l),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            OutlinedTextField(
                value = draft.keysText,
                onValueChange = { value -> viewModel.worldBookEditor.edit { it.copy(keysText = value) } },
                label = { Text("关键字（逗号或换行分隔）") },
                minLines = 1,
                maxLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = draft.orderText,
                onValueChange = { value ->
                    if (value.all { it.isDigit() } && value.length <= 6) {
                        viewModel.worldBookEditor.edit { it.copy(orderText = value) }
                    }
                },
                label = { Text("顺序（越大越靠前）") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("这一条参与扫描", style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = draft.enabled,
                    onCheckedChange = { enabled ->
                        viewModel.worldBookEditor.edit { it.copy(enabled = enabled) }
                    },
                )
            }
            OutlinedTextField(
                value = draft.content,
                onValueChange = { value -> viewModel.worldBookEditor.edit { it.copy(content = value) } },
                label = { Text("正文") },
                minLines = 8,
                maxLines = 20,
                modifier = Modifier.fillMaxWidth(),
            )
            if (draft.uid != null) {
                TextButton(onClick = { askDelete = true }) {
                    Text("删除这一条", color = MaterialTheme.colorScheme.error)
                }
            }
        }

        if (askDelete) {
            ConfirmDeleteDialog(
                title = "删除这一条？",
                message = "删除后这本书的条目会少一条，不能撤销（书文件会立刻写回）。",
                onConfirm = {
                    askDelete = false
                    viewModel.worldBookEditor.delete()
                },
                onDismiss = { askDelete = false },
                controller = confirm,
            )
        }
    }
}
