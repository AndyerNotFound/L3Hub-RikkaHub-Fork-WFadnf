package me.rerere.rikkahub.ui.components.message

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.moriafly.salt.ui.sheet.SheetDisplayMode
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.ui.SheetSharedAxisX
import me.rerere.ui.components.SaltModalSheet

/**
 * ask_user 问答抽屉：逐题作答。
 *
 * - 问题与选项在滚动区里，自由输入框固定在底部、不随表单滚动；
 * - 选项纵向排列：单选 RadioButton / 多选 Checkbox；
 * - 每题可跳过（跳过 = 清空该题答案，提交后模型收到空 selected、无 custom，与 DeepSeek
 *   Harness 的 skip 语义一致）；全部跳过也允许提交，生成继续；
 * - 上一题 / 下一题逐题导航，底部栏的「提交」常驻可用；
 * - 题号、题干、选项与输入框在固定视口内做 X 同轴转场，Sheet 与导航栏保持原位；
 * - 关闭抽屉不提交：调用方显示「需回答的问题」提示，点击重新打开。
 */
@Composable
fun AskUserSheet(
    tool: UIMessagePart.Tool?,
    onDismissRequest: () -> Unit,
    onSubmit: (toolCallId: String, answerJson: String) -> Unit,
) {
    val questions = remember(tool) { tool?.parseAskUserQuestions() ?: emptyList() }

    // 作答状态按调用 id 记忆：换一个调用就重置，同一个调用重开抽屉草稿还在
    var currentIndex by remember(tool?.toolCallId) { mutableIntStateOf(0) }
    val selected = remember(tool?.toolCallId) { mutableStateMapOf<String, Set<String>>() }
    val custom = remember(tool?.toolCallId) { mutableStateMapOf<String, String>() }
    val skipped = remember(tool?.toolCallId) { mutableStateMapOf<String, Boolean>() }

    fun submit() {
        val t = tool ?: return
        val answers = questions.map { q ->
            buildJsonObject {
                put("id", q.id)
                put(
                    "selected",
                    buildJsonArray {
                        selected[q.id].orEmpty().forEach { add(JsonPrimitive(it)) }
                    }
                )
                custom[q.id]?.trim()?.takeIf { it.isNotEmpty() }
                    ?.let { put("custom", JsonPrimitive(it)) }
            }
        }
        onSubmit(
            t.toolCallId,
            buildJsonObject {
                put(
                    "answers",
                    buildJsonArray { answers.forEach { add(it) } }
                )
            }.toString(),
        )
    }

    SaltModalSheet(
        visible = tool != null,
        onDismissRequest = onDismissRequest,
        // 宽屏下 Auto 会把提问抽屉换成居中浮层；这条由工具调用拉起，固定贴底保持来源可追溯。
        displayMode = SheetDisplayMode.Bottom,
        title = stringResource(R.string.ask_user_question_title),
        actions = {
            TextButton(onClick = ::submit, enabled = tool != null && questions.isNotEmpty()) {
                Text(stringResource(R.string.ask_user_question_submit))
            }
        },
    ) {
        val current = questions.getOrNull(currentIndex) ?: return@SaltModalSheet
        // Sheet 是独立窗口，必须取它自己的焦点管理器，而不是聊天窗口的。
        val focusManager = LocalFocusManager.current

        fun showQuestion(index: Int) {
            if (index !in questions.indices || index == currentIndex) return
            focusManager.clearFocus(force = true)
            currentIndex = index
        }

        fun skipCurrent() {
            val q = questions.getOrNull(currentIndex) ?: return
            if (skipped[q.id] == true) {
                // 取消跳过：恢复作答。
                skipped.remove(q.id)
                return
            }
            selected.remove(q.id)
            custom.remove(q.id)
            skipped[q.id] = true
            showQuestion(currentIndex + 1)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            key(tool?.toolCallId) {
                SheetSharedAxisX(
                    page = currentIndex,
                    indexOf = { it },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) { pageIndex ->
                    val question = questions.getOrNull(pageIndex) ?: return@SheetSharedAxisX
                    AskUserQuestionPage(
                        question = question,
                        index = pageIndex,
                        questionCount = questions.size,
                        selected = selected[question.id].orEmpty(),
                        custom = custom[question.id].orEmpty(),
                        skipped = skipped[question.id] == true,
                        active = pageIndex == currentIndex,
                        onOptionClick = { option ->
                            if (pageIndex == currentIndex) {
                                val currentSelected = selected[question.id].orEmpty()
                                selected[question.id] = if (question.multiSelect) {
                                    if (option.label in currentSelected) {
                                        currentSelected - option.label
                                    } else {
                                        currentSelected + option.label
                                    }
                                } else {
                                    setOf(option.label)
                                }
                                skipped.remove(question.id)
                            }
                        },
                        onCustomChange = { text ->
                            if (pageIndex == currentIndex) {
                                custom[question.id] = text
                                skipped.remove(question.id)
                            }
                        },
                    )
                }
            }

            // 底部固定：跳过 / 上一题 / 下一题
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = ::skipCurrent) {
                    Text(
                        stringResource(
                            if (skipped[current.id] == true) {
                                R.string.ask_user_question_unskip
                            } else {
                                R.string.ask_user_question_skip
                            }
                        )
                    )
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = { showQuestion(currentIndex - 1) },
                    enabled = currentIndex > 0,
                ) {
                    Text(stringResource(R.string.ask_user_question_previous))
                }
                TextButton(
                    onClick = { showQuestion(currentIndex + 1) },
                    enabled = currentIndex < questions.lastIndex,
                ) {
                    Text(stringResource(R.string.ask_user_question_next))
                }
            }
        }
    }
}
