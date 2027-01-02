package me.rerere.rikkahub.ui.pages.assistant.detail

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.Image02
import me.rerere.hugeicons.stroke.Link01
import me.rerere.hugeicons.stroke.Video01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.model.ImageCrop
import me.rerere.rikkahub.ui.components.ai.useCropLauncher
import me.rerere.rikkahub.ui.components.ui.ActionMenuItem
import me.rerere.rikkahub.ui.components.ui.AnchoredActionMenu
import me.rerere.rikkahub.ui.components.ui.CroppedImage
import me.rerere.rikkahub.ui.components.ui.VideoThumbnail
import me.rerere.rikkahub.ui.components.ui.shadow.FilledTonalButton
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.components.rememberDialogDismiss
import me.rerere.ui.crop.NormalizedCrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@Composable
fun BackgroundPicker(
    modifier: Modifier = Modifier,
    background: String?,
    backgroundCrop: ImageCrop? = null,
    backgroundIsVideo: Boolean = false,
    backgroundOpacity: Float = 1.0f,
    onUpdate: (String?, ImageCrop?, Boolean) -> Unit,
) {
    val filesManager: FilesManager = koinInject()
    val focus = LocalFocusManager.current
    var showPickOption by remember { mutableStateOf(false) }
    var showUrlInput by remember { mutableStateOf(false) }
    var urlInput by remember { mutableStateOf("") }

    fun saveImage(uri: Uri, crop: ImageCrop?) {
        filesManager.createChatFilesByContents(listOf(uri)).firstOrNull()?.let { localUri ->
            onUpdate(localUri.toString(), crop, false)
        }
    }

    val launchImageCrop = useCropLauncher(
        onCroppedImageReady = { croppedUri ->
            saveImage(croppedUri, null)
        },
        onCroppedAnimated = { sourceUri, crop ->
            // 动图背景保留源文件，裁剪区域随助手一起保存，聊天页按区域裁切后仍然会动
            val localUri = withContext(Dispatchers.IO) {
                filesManager.createChatFilesByContents(listOf(sourceUri)).firstOrNull()
            }
            localUri?.let {
                onUpdate(it.toString(), crop.toImageCrop(), false)
            }
        },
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
            filesManager.createChatFilesByContents(listOf(source)).firstOrNull()?.let { localUri ->
                onUpdate(localUri.toString(), null, true)
            }
        }
    }

    val previewOpacity = backgroundOpacity.coerceIn(0f, 1f)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (background != null) {
            val previewModifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(MaterialTheme.shapes.large)
                .alpha(previewOpacity)
            when {
                backgroundIsVideo -> VideoThumbnail(
                    model = background,
                    modifier = previewModifier,
                )

                backgroundCrop != null -> CroppedImage(
                    model = background,
                    crop = backgroundCrop,
                    modifier = previewModifier,
                    cover = true,
                    requestSize = 1280,
                )

                else -> AsyncImage(
                    model = background,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.large)
                        .alpha(previewOpacity)
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                FilledTonalButton(
                    onClick = {
                        focus.clearFocus()
                        showPickOption = true
                    },
                ) {
                    Icon(
                        imageVector = HugeIcons.Image02,
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.IconSize),
                    )
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(
                        text = if (background != null) {
                            stringResource(R.string.assistant_page_change_background)
                        } else {
                            stringResource(R.string.assistant_page_select_background)
                        }
                    )
                }
                if (showPickOption) {
                    AnchoredActionMenu(onDismissRequest = { showPickOption = false }) { runAfterDismiss ->
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            ActionMenuItem(
                                label = stringResource(R.string.assistant_page_select_from_gallery),
                                icon = HugeIcons.Image02,
                            ) {
                                runAfterDismiss { imagePickerLauncher.launch("image/*") }
                            }
                            ActionMenuItem(
                                label = stringResource(R.string.assistant_page_select_video),
                                icon = HugeIcons.Video01,
                            ) {
                                runAfterDismiss { videoPickerLauncher.launch("video/*") }
                            }
                            ActionMenuItem(
                                label = stringResource(R.string.assistant_page_enter_image_url),
                                icon = HugeIcons.Link01,
                            ) {
                                runAfterDismiss {
                                    urlInput = ""
                                    showUrlInput = true
                                }
                            }
                            if (background != null) {
                                ActionMenuItem(
                                    label = stringResource(R.string.assistant_page_remove_background),
                                    icon = HugeIcons.Delete01,
                                    destructive = true,
                                ) {
                                    runAfterDismiss { onUpdate(null, null, false) }
                                }
                            }
                        }
                    }
                }
            }
            if (background != null) {
                TextButton(
                    onClick = {
                        onUpdate(null, null, false)
                    }
                ) {
                    Text(stringResource(R.string.assistant_page_remove))
                }
            }
        }
    }

    if (showUrlInput) {
        AnimatedAlertDialog(
            onDismissRequest = {
                showUrlInput = false
            },
            title = {
                Text(stringResource(R.string.assistant_page_enter_image_url))
            },
            text = {
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text(stringResource(R.string.assistant_page_image_url)) },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("https://example.com/image.jpg") },
                    singleLine = true
                )
            },
            confirmButton = {
                val dismissThen = rememberDialogDismiss()
                TextButton(
                    onClick = {
                        if (urlInput.isNotBlank()) {
                            dismissThen {
                                onUpdate(urlInput.trim(), null, false)
                                showUrlInput = false
                            }
                        }
                    }
                ) {
                    Text(stringResource(R.string.assistant_page_confirm))
                }
            },
            dismissButton = {
                val dismissThen = rememberDialogDismiss()
                TextButton(
                    onClick = {
                        dismissThen { showUrlInput = false }
                    }
                ) {
                    Text(stringResource(R.string.assistant_page_cancel))
                }
            }
        )
    }
}

private fun NormalizedCrop.toImageCrop(): ImageCrop = ImageCrop(
    left = left,
    top = top,
    width = width,
    height = height,
    rotation = rotation,
)
