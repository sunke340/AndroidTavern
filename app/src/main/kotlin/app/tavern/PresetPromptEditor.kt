package app.tavern

import app.tavern.data.log.AppLog
import app.tavern.data.presets.PresetRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 预设提示词编辑（R7，2026-11-30）：正文修改、新增、删除。
 *
 * 写回是"原始 JSON 打补丁"：只动 `prompts` 与 `prompt_order`，预设里另外几十个键原样保留
 * （见 `core/preset/PresetPatch.kt`）。保存后要让界面读到的 prompt 内容/顺序同步刷新，
 * 所以调用方传进来的 [reload] 会 `refreshPresets()` + `loadPresetIntoState(name)`。
 */
class PresetPromptEditor(
    private val state: () -> UiState,
    private val update: ((UiState) -> UiState) -> Unit,
    private val presets: PresetRepository,
    private val reload: suspend (String) -> Unit,
    private val coroutineScope: CoroutineScope,
    private val onNotice: (String) -> Unit,
) {

    /** [identifier] 为 null = 新增。 */
    fun open(identifier: String?) {
        val name = state().edit.presetEditName ?: return
        val draft = PresetPromptDraft(
            presetName = name,
            identifier = identifier,
            displayName = identifier.orEmpty(),
            content = identifier?.let { state().presetPrompts[it] }.orEmpty(),
        )
        update { it.copy(edit = it.edit.copy(presetPromptDraft = draft)) }
        AppLog.i("preset", "编辑提示词 $name#${identifier ?: "新"}")
    }

    fun close() {
        update { it.copy(edit = it.edit.copy(presetPromptDraft = null)) }
    }

    fun edit(transform: (PresetPromptDraft) -> PresetPromptDraft) {
        update { current ->
            current.copy(edit = current.edit.copy(presetPromptDraft = current.edit.presetPromptDraft?.let(transform)))
        }
    }

    fun save() {
        val draft = state().edit.presetPromptDraft ?: return
        coroutineScope.launch {
            val identifier = draft.identifier ?: "custom-${System.currentTimeMillis()}"
            val ok = withContext(Dispatchers.IO) {
                if (draft.identifier == null) {
                    presets.addPrompt(
                        draft.presetName,
                        identifier,
                        draft.displayName.ifBlank { identifier },
                        draft.content,
                    )
                } else {
                    presets.savePromptContent(draft.presetName, identifier, draft.content)
                }
            }
            if (!ok) {
                onNotice("保存失败：预设文件写不进去")
                return@launch
            }
            reload(draft.presetName)
            close()
            onNotice(if (draft.identifier == null) "已新增提示词" else "已保存提示词")
            AppLog.i("preset", "保存提示词 ${draft.presetName}#${draft.identifier ?: "新"}")
        }
    }

    fun delete() {
        val draft = state().edit.presetPromptDraft ?: return
        val identifier = draft.identifier ?: return
        coroutineScope.launch {
            val ok = withContext(Dispatchers.IO) { presets.deletePrompt(draft.presetName, identifier) }
            if (!ok) {
                onNotice("删除失败：这条提示词可能已经不在了")
                return@launch
            }
            reload(draft.presetName)
            close()
            onNotice("已删除提示词")
            AppLog.i("preset", "删除提示词 ${draft.presetName}#$identifier")
        }
    }
}
