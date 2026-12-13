package me.rerere.rikkahub.ui.components.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Edit03
import me.rerere.hugeicons.stroke.Image01
import me.rerere.hugeicons.stroke.Link01
import me.rerere.hugeicons.stroke.Undo
import me.rerere.hugeicons.stroke.Video01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.model.Avatar
import me.rerere.rikkahub.data.model.ImageCrop
import me.rerere.rikkahub.ui.components.ai.useCropLauncher
import me.rerere.rikkahub.ui.components.ui.shadow.Button
import me.rerere.rikkahub.ui.hooks.rememberAvatarShape
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.components.SaltModalSheet
import me.rerere.ui.crop.NormalizedCrop
import org.koin.compose.koinInject
import java.security.MessageDigest
import kotlin.math.abs

@Composable
private fun RowScope.AvatarActionButton(label: Int, icon: ImageVector?, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.weight(1f),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
            } else {
                Text("\u263A", fontSize = 22.sp, lineHeight = 24.sp)
            }
            Text(
                text = stringResource(label),
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
                minLines = 2,
            )
        }
    }
}

@Composable
fun TextAvatar(
    text: String,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    color: Color = MaterialTheme.colorScheme.secondaryContainer
) {
    Box(
        modifier = modifier
            .then(Modifier.size(32.dp))
            .clip(shape = rememberAvatarShape(loading))
            .background(color),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text.take(1).uppercase(),
            color = LocalContentColor.current,
            maxLines = 1,
            overflow = TextOverflow.Clip,
            autoSize = TextAutoSize.StepBased(
                minFontSize = 8.sp,
                maxFontSize = 32.sp,
                stepSize = 1.sp
            ),
            lineHeight = 0.8.em
        )
    }
}

@Composable
fun UIAvatar(
    name: String,
    value: Avatar,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    shape: Shape = rememberAvatarShape(loading),
    avatarSize: Dp = 32.dp,
    // 小于 72dp 的位置默认只显示封面；抽屉顶部这类主头像可以显式打开播放
    videoPlayback: Boolean = false,
    onUpdate: ((Avatar) -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    val filesManager: FilesManager = koinInject()
    val scope = rememberCoroutineScope()
    var showPickOption by remember { mutableStateOf(false) }
    var showEmojiPicker by remember { mutableStateOf(false) }
    var showUrlInput by remember { mutableStateOf(false) }
    var urlInput by remember { mutableStateOf("") }

    fun saveAvatarImage(uri: Uri) {
        val localUris = filesManager.createChatFilesByContents(listOf(uri))
        localUris.firstOrNull()?.let { localUri ->
            onUpdate?.invoke(Avatar.Image(localUri.toString()))
        }
    }

    val launchImageCrop = useCropLauncher(
        onCroppedImageReady = { croppedUri ->
            saveAvatarImage(croppedUri)
        },
        onCroppedAnimated = { sourceUri, crop ->
            // 动图不压成静态图：源文件存下来，裁剪区域跟着头像一起保存，显示时再按区域裁切
            val localUri = withContext(Dispatchers.IO) {
                filesManager.createChatFilesByContents(listOf(sourceUri)).firstOrNull()
            }
            localUri?.let {
                onUpdate?.invoke(Avatar.Image(it.toString(), crop.toImageCrop()))
            }
        },
        aspectRatio = 1f,
    )

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let(launchImageCrop)
    }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { source ->
            scope.launch {
                val localUri = withContext(Dispatchers.IO) {
                    filesManager.createChatFilesByContents(listOf(source)).firstOrNull()
                }
                localUri?.let {
                    onUpdate?.invoke(Avatar.Video(it.toString()))
                }
            }
        }
    }

    Box(modifier = modifier.then(Modifier.size(avatarSize))) {
        Surface(
            shape = shape,
            modifier = Modifier.fillMaxSize(),
            onClick = {
                onClick?.invoke()
                if (onUpdate != null) showPickOption = true
            },
            tonalElevation = 4.dp,
            color = MaterialTheme.colorScheme.secondaryContainer,
        ) {
            AvatarContent(name, value, videoPlayback)
        }

        // Show edit icon when editable
        if (onUpdate != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    // 角标跟着头像一起变大，小头像保底 14dp
                    .sizeIn(minWidth = 14.dp, minHeight = 14.dp)
                    .fillMaxSize(0.3f)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.tertiaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = HugeIcons.Edit03,
                    contentDescription = stringResource(R.string.edit),
                    modifier = Modifier.fillMaxSize(0.6f),
                    tint = MaterialTheme.colorScheme.onTertiaryContainer
                )
            }
        }
    }

    SaltModalSheet(
        visible = showPickOption,
        onDismissRequest = { showPickOption = false },
        title = stringResource(R.string.avatar_change_avatar),
        closeButton = false,
    ) {
        Column(
            modifier = Modifier
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AvatarActionButton(R.string.avatar_pick_image, HugeIcons.Image01) {
                    showPickOption = false
                    imagePickerLauncher.launch("image/*")
                }
                AvatarActionButton(R.string.avatar_pick_video, HugeIcons.Video01) {
                    showPickOption = false
                    videoPickerLauncher.launch("video/*")
                }
                AvatarActionButton(R.string.avatar_pick_emoji, null) {
                    showPickOption = false
                    showEmojiPicker = true
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AvatarActionButton(R.string.avatar_input_url, HugeIcons.Link01) {
                    showPickOption = false
                    urlInput = ""
                    showUrlInput = true
                }
                AvatarActionButton(R.string.avatar_reset, HugeIcons.Undo) {
                    showPickOption = false
                    onUpdate?.invoke(Avatar.Dummy)
                }
                AvatarActionButton(R.string.avatar_cancel, HugeIcons.Cancel01) {
                    showPickOption = false
                }
            }
        }
    }

    SaltModalSheet(
        visible = showEmojiPicker,
        onDismissRequest = {
            showEmojiPicker = false
        },
        title = stringResource(R.string.avatar_pick_emoji),
    ) {
        EmojiPicker(
            onEmojiSelected = { emoji ->
                onUpdate?.invoke(Avatar.Emoji(content = emoji.emoji))
                showEmojiPicker = false
            },
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight()
                .padding(16.dp)
        )
    }

    if (showUrlInput) {
        AnimatedAlertDialog(
            onDismissRequest = {
                showUrlInput = false
            },
            title = {
                Text(text = stringResource(id = R.string.avatar_url_dialog_title))
            },
            text = {
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text(stringResource(id = R.string.avatar_url_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (urlInput.isNotBlank()) {
                            onUpdate?.invoke(Avatar.Image(urlInput.trim()))
                            showUrlInput = false
                        }
                    }
                ) {
                    Text(stringResource(id = R.string.avatar_url_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showUrlInput = false
                    }
                ) {
                    Text(stringResource(id = R.string.avatar_cancel))
                }
            }
        )
    }
}

/** 仅绘制头像。只读列表不需要图片选择器，也不能让头像截走整行的点击或长按。 */
@Composable
internal fun AvatarContent(name: String, value: Avatar, videoPlayback: Boolean = false) {
    val density = LocalDensity.current
    BoxWithConstraints(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxSize()
    ) {
        when (value) {
            is Avatar.Image -> {
                if (value.crop != null) {
                    CroppedImage(
                        model = value.url,
                        crop = value.crop,
                        modifier = Modifier.fillMaxSize(),
                        // 头像通常只有几十 dp，按实际像素解码就够；4K 动图按原尺寸解会白吃内存
                        requestSize = with(density) { maxWidth.roundToPx() }
                            .coerceIn(96, 1024),
                    )
                } else {
                    AsyncImage(
                        model = value.url,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
            }

            is Avatar.Video -> {
                // 列表里几十个小头像各挂一个解码器会非常耗电：够大的头像才真正播放，
                // 其余位置显示一帧封面
                if (videoPlayback || maxWidth >= 72.dp) {
                    VideoSurface(
                        model = value.url,
                        modifier = Modifier.fillMaxSize(),
                        maxVideoSize = 512,
                    )
                } else {
                    VideoThumbnail(
                        model = value.url,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            is Avatar.Emoji -> {
                Text(
                    text = value.content,
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = 15.sp,
                        // 大头像里表情跟着放大，小头像保持原来的 30sp 上限
                        maxFontSize = maxOf(30f, maxWidth.value * 0.45f).sp,
                    ),
                    lineHeight = 0.8.em,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(5.dp)
                )
            }

            is Avatar.Dummy -> {
                ProceduralAvatar(
                    name = name,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

private fun NormalizedCrop.toImageCrop(): ImageCrop = ImageCrop(
    left = left,
    top = top,
    width = width,
    height = height,
    rotation = rotation,
)

@Composable
private fun ProceduralAvatar(name: String, modifier: Modifier = Modifier) {
    val (fromColor, toColor) = remember(name) {
        vercelAvatarColors(name.ifBlank { "?" })
    }
    Canvas(modifier = modifier) {
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(fromColor, toColor),
                start = Offset(0f, 0f),
                end = Offset(size.width, size.height)
            )
        )
    }
}

private fun vercelAvatarColors(name: String): Pair<Color, Color> {
    val bytes = MessageDigest.getInstance("SHA-1").digest(name.toByteArray(Charsets.UTF_8))
    val sum = bytes.fold(0) { acc, b -> acc + (b.toInt() and 0xFF) }
    val hue = (sum % 360).toFloat()
    return Pair(
        hslToColor(hue, 0.65f, 0.55f),
        hslToColor((hue + 120f) % 360f, 0.65f, 0.55f)
    )
}

private fun hslToColor(h: Float, s: Float, l: Float): Color {
    val c = (1f - abs(2f * l - 1f)) * s
    val hPrime = h / 60f
    val x = c * (1f - abs(hPrime % 2f - 1f))
    val (r1, g1, b1) = when {
        hPrime < 1f -> Triple(c, x, 0f)
        hPrime < 2f -> Triple(x, c, 0f)
        hPrime < 3f -> Triple(0f, c, x)
        hPrime < 4f -> Triple(0f, x, c)
        hPrime < 5f -> Triple(x, 0f, c)
        else        -> Triple(c, 0f, x)
    }
    val m = l - c / 2f
    return Color(r1 + m, g1 + m, b1 + m)
}

@Preview(showBackground = true)
@Composable
private fun PreviewUIAvatar() {
    var loading by remember { mutableStateOf(true) }
    Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        UIAvatar(
            name = "John Doe",
            value = Avatar.Dummy,
            loading = false
        )

        UIAvatar(
            name = "John Doe",
            value = Avatar.Dummy,
            loading = loading,
        )

        Button(
            onClick = {
                loading = !loading
            }
        ) {
            Text("Toggle Loading")
        }
    }
}
