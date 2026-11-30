package app.tavern

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp

/**
 * 编辑角色卡（写回 PNG）。
 *
 * 只开放六个文本字段：名字 / 简介 / 人格 / 场景 / 开场白 / 示例对话。
 * **内嵌世界书、扩展字段、图片数据原样保留** —— 写回由 `PngCard.write` 只替换卡片 JSON，
 * `IDAT` 逐字节不动（P0-3 有单测）；写回是 temp + rename（原子），不留备份。
 *
 * 为什么不做成"什么都能改"：`raw` 里有大量我们不认识的字段，露出来改错一个键就是废卡。
 */
@Composable
fun CardEditScreen(state: UiState, viewModel: ChatViewModel) {
    val detail = state.detail
    val glass = state.visualEffects.effective() == VisualEffects.Glass
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    if (detail == null) {
        GlassDetailScaffold(
            title = "编辑角色卡",
            onBack = viewModel::closeCardEditor,
            glass = glass,
            headerMode = DetailHeaderMode.Translucent,
        ) { padding ->
            Text("读取中…", modifier = Modifier.padding(padding).padding(Space.l))
        }
        return
    }

    // 草稿只在进入时取一次：用户正在改的字不该被别的状态刷新冲掉
    var name by remember(detail.id) { mutableStateOf(detail.name) }
    var description by remember(detail.id) { mutableStateOf(detail.description) }
    var personality by remember(detail.id) { mutableStateOf(detail.personality) }
    var scenario by remember(detail.id) { mutableStateOf(detail.scenario) }
    var firstMessage by remember(detail.id) { mutableStateOf(detail.firstMessage) }
    var messageExample by remember(detail.id) { mutableStateOf(detail.messageExample) }
    var systemPrompt by remember(detail.id) { mutableStateOf(detail.systemPrompt) }
    var postHistoryInstructions by remember(detail.id) {
        mutableStateOf(detail.postHistoryInstructions)
    }
    // 备选开场白：可增删改。空串在保存时会被剔掉（界面上"加一条"先塞占位）
    var greetings by remember(detail.id) { mutableStateOf(detail.alternateGreetings.toList()) }

    // 保存要走一个选择：覆盖原卡 / 新建一张 / 取消（用户 2026-11-25 第 9 条）。
    // 用**和删除确认同一个玻璃框**（第 7 条：不要抽屉），控制器由本页创建再传进骨架。
    // 例外：这张卡是刚从零建出来的 —— 没有"原卡"可覆盖，问三选没有意义，直接写回
    //（用户 2026-12-01 真机回执第 6 条：新建卡点保存弹了「另存」弹窗）。
    val confirm = remember { ConfirmController() }
    var showSaveChoice by remember { mutableStateOf(false) }
    val justCreated = state.edit.cardJustCreated

    fun save(asNew: Boolean) {
        viewModel.saveCardFields(
            name = name,
            description = description,
            personality = personality,
            scenario = scenario,
            firstMessage = firstMessage,
            messageExample = messageExample,
            alternateGreetings = greetings,
            systemPrompt = systemPrompt,
            postHistoryInstructions = postHistoryInstructions,
            asNew = asNew,
        )
    }

    GlassDetailScaffold(
        title = "编辑角色卡",
        onBack = viewModel::closeCardEditor,
        glass = glass,
        confirmController = confirm,
        headerMode = DetailHeaderMode.Translucent,
        actions = {
            // 右上角用 ✓ 而不是"保存"两个字（用户 2026-11-25 第 19 条）
            CapsuleIcon(
                icon = Icons.Filled.Check,
                contentDescription = "保存",
                onClick = {
                    // 弹窗是独立浮层，输入框的焦点不会自己让出来 —— 先收键盘再决定下一步
                    focusManager.clearFocus()
                    keyboard?.hide()
                    if (justCreated) save(asNew = false) else showSaveChoice = true
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                // 让位拆两半：底部留在外面，顶部挪进滚动层（内容从页头底下穿过去）
                .padding(bottom = padding.calculateBottomPadding())
                .rubberOverscroll(rememberRubberOverscroll())
                .verticalScroll(rememberScrollState())
                .padding(top = padding.calculateTopPadding())
                .padding(horizontal = Space.l, vertical = Space.l),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            Text(
                "改动会写进这张卡的 PNG 文件本身；内嵌世界书与图片数据不会被碰。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Field("名字", name, singleLine = true) { name = it }
            Field("简介（description）", description, minLines = 5) { description = it }
            Field("人格（personality）", personality, minLines = 2) { personality = it }
            Field("场景（scenario）", scenario, minLines = 2) { scenario = it }
            Field("开场白（first_mes）", firstMessage, minLines = 4) { firstMessage = it }
            Field("示例对话（mes_example）", messageExample, minLines = 4) { messageExample = it }
            Field("系统提示（system_prompt）", systemPrompt, minLines = 2) { systemPrompt = it }
            Field("历史后指令（post_history_instructions）", postHistoryInstructions, minLines = 2) {
                postHistoryInstructions = it
            }

            Text(
                "备选开场白（${greetings.count { it.isNotBlank() }} 条）",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            greetings.forEachIndexed { index, text ->
                Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { next ->
                            greetings = greetings.toMutableList().also { it[index] = next }
                        },
                        label = { Text("备选 ${index + 1}") },
                        minLines = 3,
                        textStyle = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                    )
                    TextButton(
                        onClick = {
                            greetings = greetings.toMutableList().also { it.removeAt(index) }
                        },
                    ) { Text("删除这一条", color = MaterialTheme.colorScheme.error) }
                }
            }
            TextButton(onClick = { greetings = greetings + "" }) { Text("＋ 加一条备选开场白") }
        }
    }

    if (showSaveChoice) {
        ConfirmChoiceDialog(
            controller = confirm,
            title = "保存角色卡？",
            message = "覆盖原卡会直接替换当前文件；新建会以这张卡的图另存一张新卡（原卡不动）。",
            confirmLabel = "覆盖原卡",
            onConfirm = {
                showSaveChoice = false
                save(asNew = false)
            },
            secondaryLabel = "新建一张",
            onSecondary = {
                showSaveChoice = false
                save(asNew = true)
            },
            onDismiss = { showSaveChoice = false },
        )
    }
}

/** 一个带标签的多行输入。 */
@Composable
private fun Field(
    label: String,
    value: String,
    singleLine: Boolean = false,
    minLines: Int = 1,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = singleLine,
        minLines = minLines,
        textStyle = MaterialTheme.typography.bodySmall,
        modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
    )
}
