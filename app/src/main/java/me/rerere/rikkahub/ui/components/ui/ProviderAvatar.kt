package me.rerere.rikkahub.ui.components.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import me.rerere.ai.provider.ProviderSetting
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Edit03
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.model.Avatar
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.style.IconButton
import org.koin.compose.koinInject

/** 列表只绘制头像，不截走卡片的点击、长按或拖动。详情页可传入尚未保存的头像。 */
@Composable
internal fun ProviderAvatar(
    provider: ProviderSetting,
    modifier: Modifier,
    value: Avatar = LocalSettings.current.providerAvatars[provider.id.toString()] ?: Avatar.Dummy,
    // 提供商 Logo 不垫色块，直接落在卡片或栏底上
    color: Color = Color.Transparent,
) {
    val resolved = if (value is Avatar.Image && value.url.isRemoteHttpUrl()) {
        rememberCachedRemoteProviderAvatar(value)
    } else {
        value
    }
    ProviderAvatarContent(provider, modifier, resolved, color)
}

@Composable
private fun ProviderAvatarContent(
    provider: ProviderSetting,
    modifier: Modifier,
    value: Avatar,
    color: Color,
) {
    if (value == Avatar.Dummy) {
        AutoAIIcon(name = provider.name, modifier = modifier, color = color)
    } else {
        Surface(modifier = modifier, shape = CircleShape, color = color) {
            AvatarContent(provider.name, value)
        }
    }
}

/** 链接头像只下载一次，之后一直读本地缓存；换头像时旧缓存由设置页回收。 */
@Composable
private fun rememberCachedRemoteProviderAvatar(value: Avatar.Image): Avatar {
    val filesManager: FilesManager = koinInject()
    var cachedUrl by remember(value.url) {
        mutableStateOf(filesManager.cachedProviderAvatarUrl(value.url))
    }
    LaunchedEffect(value.url) {
        if (cachedUrl == null) {
            cachedUrl = filesManager.cacheProviderAvatarFromUrl(value.url)
        }
    }
    return cachedUrl?.let { value.copy(url = it) } ?: value
}

private fun String.isRemoteHttpUrl(): Boolean =
    startsWith("http://", ignoreCase = true) || startsWith("https://", ignoreCase = true)

@Composable
internal fun ProviderAvatarButton(provider: ProviderSetting, value: Avatar, onUpdate: (Avatar) -> Unit) {
    var expanded by remember(provider.id) { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val filesManager: FilesManager = koinInject()
    Box {
        IconButton(onClick = {
            focus.clearFocus()
            expanded = true
        }) {
            Box {
                ProviderAvatar(provider, Modifier.size(36.dp).clearAndSetSemantics {}, value)
                Icon(
                    imageVector = HugeIcons.Edit03,
                    contentDescription = stringResource(R.string.avatar_change_avatar),
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .size(14.dp)
                        .background(MaterialTheme.colorScheme.tertiaryContainer, CircleShape)
                        .padding(2.dp),
                )
            }
        }
        AvatarPicker(
            visible = expanded,
            onDismissRequest = { expanded = false },
            onUpdate = onUpdate,
            importMedia = filesManager::importProviderAvatar,
        )
    }
}
