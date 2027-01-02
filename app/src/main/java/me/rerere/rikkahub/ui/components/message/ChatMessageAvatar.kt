package me.rerere.rikkahub.ui.components.message

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.isEmptyUIMessage
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Avatar
import me.rerere.rikkahub.ui.components.ui.AutoAIIcon
import me.rerere.rikkahub.ui.components.ui.UIAvatar
import me.rerere.rikkahub.ui.context.LocalSettings
import kotlin.uuid.Uuid

internal fun avatarDestination(role: MessageRole, assistantId: Uuid?, enabled: Boolean): Screen? {
    if (!enabled) return null
    return when (role) {
        MessageRole.USER -> Screen.Profile
        MessageRole.ASSISTANT -> assistantId?.let { Screen.AssistantSettings(id = it.toString()) }
        else -> null
    }
}

@Composable
fun ChatMessageUserAvatar(
    message: UIMessage,
    avatar: Avatar,
    nickname: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val settings = LocalSettings.current
    if (message.role == MessageRole.USER && !message.parts.isEmptyUIMessage() && settings.displaySetting.showUserAvatar) {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = nickname.ifEmpty { stringResource(R.string.user_default_name) },
                style = MaterialTheme.typography.labelLargeEmphasized,
                maxLines = 1,
            )
            UIAvatar(
                name = nickname,
                modifier = Modifier.size(28.dp),
                value = avatar,
                onClick = onClick,
                loading = false,
            )
        }
    }
}

@Composable
fun ChatMessageAssistantAvatar(
    message: UIMessage,
    loading: Boolean,
    model: Model?,
    assistant: Assistant?,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    afterIcon: (@Composable () -> Unit)? = null,
) {
    if (message.role != MessageRole.ASSISTANT) return
    val display = LocalSettings.current.displaySetting
    val namedAssistant = assistant?.takeIf { it.useAssistantAvatar }
    if (model == null && namedAssistant == null && afterIcon == null) return
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier,
    ) {
        if (display.showModelIcon) {
            if (namedAssistant != null) {
                UIAvatar(
                    name = namedAssistant.name,
                    modifier = Modifier.size(28.dp),
                    value = namedAssistant.avatar,
                    onClick = onClick,
                    loading = loading,
                )
            } else if (model != null) {
                AutoAIIcon(
                    name = model.modelId,
                    modifier = Modifier.size(28.dp).then(
                        if (onClick == null) Modifier else Modifier.clickable(
                            onClickLabel = stringResource(R.string.assistant_page_title),
                            onClick = onClick,
                        ),
                    ),
                    loading = loading,
                    color = Color.Transparent,
                )
            }
        }
        // 头像与收放各自响应点击；即使关闭图标或模型已经删除，开关也能单独显示。
        afterIcon?.invoke()
        if (display.showModelName && (namedAssistant != null || model != null)) {
            Text(
                text = namedAssistant?.name?.ifEmpty { stringResource(R.string.assistant_page_default_assistant) }
                    ?: model?.displayName.orEmpty(),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLargeEmphasized,
                maxLines = if (namedAssistant != null) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
