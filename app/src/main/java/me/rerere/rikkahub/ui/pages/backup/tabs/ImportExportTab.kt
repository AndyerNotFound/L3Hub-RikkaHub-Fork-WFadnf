package me.rerere.rikkahub.ui.pages.backup.tabs

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import me.rerere.ui.toast.ToastType
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.FileExport
import me.rerere.hugeicons.stroke.FileImport
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.WebDavConfig
import me.rerere.rikkahub.data.sync.RestoreOptions
import me.rerere.rikkahub.data.sync.RestoreStageResult
import me.rerere.rikkahub.data.sync.UpstreamCompat
import me.rerere.rikkahub.data.sync.importer.DeepSeekImportResult
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.pages.backup.BACKUP_FORMAT_FULL
import me.rerere.rikkahub.ui.pages.backup.BackupVM
import me.rerere.rikkahub.ui.pages.backup.components.BackupActionRow
import me.rerere.rikkahub.ui.pages.backup.components.RestoreOptionsDialog
import me.rerere.rikkahub.ui.pages.backup.components.backupContentItem
import me.rerere.rikkahub.ui.pages.backup.components.restoreSkippedMessage
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.components.rememberDialogDismiss
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@Composable
fun ImportExportTab(
    vm: BackupVM,
    onShowRestartDialog: () -> Unit
) {
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val selectedBackupItems by vm.localBackupItems.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    // 增量（.l3b）是默认格式；切到全量仍按旧的整份 zip 打包
    val incremental = settings.backupFormat != BACKUP_FORMAT_FULL
    var isExporting by remember { mutableStateOf(false) }
    var isRestoring by remember { mutableStateOf(false) }
    var showRestoreOptions by remember { mutableStateOf(false) }
    // 恢复选项在选文件之前确定，文件选择器的回调里要用
    var pendingRestoreOptions by remember { mutableStateOf(RestoreOptions()) }
    var deepSeekImportResult by remember { mutableStateOf<DeepSeekImportResult?>(null) }

    // 导入类型：local、chatbox、cherry、deepseek
    var importType by remember { mutableStateOf("local") }

    // 创建文件保存的launcher
    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(
            if (settings.backupFormat != BACKUP_FORMAT_FULL) "application/octet-stream" else "application/zip"
        )
    ) { uri ->
        uri?.let { targetUri ->
            scope.launch {
                isExporting = true
                runCatching {
                    // 导出文件
                    val exportFile = vm.exportToFile()

                    // 复制到用户选择的位置
                    context.contentResolver.openOutputStream(targetUri)?.use { outputStream ->
                        FileInputStream(exportFile).use { inputStream ->
                            inputStream.copyTo(outputStream)
                        }
                    }

                    // 清理临时文件
                    exportFile.delete()

                    toaster.show(
                        context.getString(R.string.backup_page_backup_success),
                        type = ToastType.Success
                    )
                }.onFailure { e ->
                    e.printStackTrace()
                    toaster.show(
                        context.getString(R.string.backup_page_export_failed, e.message ?: ""),
                        type = ToastType.Error
                    )
                }
                isExporting = false
            }
        }
    }

    // 原版兼容包单独一个 launcher：内容按原版的取值降级，与上面的备份格式设置无关
    val upstreamCompatLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        uri?.let { targetUri ->
            scope.launch {
                isExporting = true
                runCatching {
                    val exportFile = vm.exportUpstreamCompat()
                    context.contentResolver.openOutputStream(targetUri)?.use { outputStream ->
                        FileInputStream(exportFile).use { inputStream ->
                            inputStream.copyTo(outputStream)
                        }
                    }
                    exportFile.delete()
                    toaster.show(
                        context.getString(R.string.backup_page_backup_success),
                        type = ToastType.Success
                    )
                }.onFailure { e ->
                    e.printStackTrace()
                    toaster.show(
                        context.getString(R.string.backup_page_export_failed, e.message ?: ""),
                        type = ToastType.Error
                    )
                }
                isExporting = false
            }
        }
    }

    // Kelivo 兼容备份包单独一个 launcher：产出 Kelivo 能直接恢复的 zip
    val kelivoCompatLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        uri?.let { targetUri ->
            scope.launch {
                isExporting = true
                runCatching {
                    val exportFile = vm.exportKelivoCompat()
                    context.contentResolver.openOutputStream(targetUri)?.use { outputStream ->
                        FileInputStream(exportFile).use { inputStream ->
                            inputStream.copyTo(outputStream)
                        }
                    }
                    exportFile.delete()
                    toaster.show(
                        context.getString(R.string.backup_page_backup_success),
                        type = ToastType.Success
                    )
                }.onFailure { e ->
                    e.printStackTrace()
                    toaster.show(
                        context.getString(R.string.backup_page_export_failed, e.message ?: ""),
                        type = ToastType.Error
                    )
                }
                isExporting = false
            }
        }
    }

    // 创建文件选择的launcher
    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { sourceUri ->
            scope.launch {
                isRestoring = true
                if (importType == "markdown") {
                    runCatching {
                        val text = context.contentResolver
                            .openInputStream(sourceUri)
                            ?.bufferedReader()
                            ?.use { it.readText() }
                            ?: error("Cannot read file")
                        val result = vm.importMarkdown(text)
                        toaster.show(
                            context.getString(
                                R.string.backup_page_markdown_import_success,
                                result.title,
                                result.count,
                            ),
                            type = ToastType.Success
                        )
                    }.onFailure { e ->
                        e.printStackTrace()
                        toaster.show(
                            context.getString(R.string.backup_page_restore_failed, e.message ?: ""),
                            type = ToastType.Error
                        )
                    }
                    isRestoring = false
                    return@launch
                }
                if (importType == "xml") {
                    runCatching {
                        val text = context.contentResolver
                            .openInputStream(sourceUri)
                            ?.bufferedReader()
                            ?.use { it.readText() }
                            ?: error("Cannot read file")
                        val result = vm.importXml(text)
                        toaster.show(
                            context.getString(
                                R.string.backup_page_xml_import_success,
                                result.title,
                                result.count,
                                result.conversations,
                            ),
                            type = ToastType.Success
                        )
                    }.onFailure { e ->
                        e.printStackTrace()
                        toaster.show(
                            context.getString(R.string.backup_page_restore_failed, e.message ?: ""),
                            type = ToastType.Error
                        )
                    }
                    isRestoring = false
                    return@launch
                }
                var stagedResult: RestoreStageResult? = null
                runCatching {
                    when (importType) {
                        "local" -> {
                            // 本地备份导入：处理zip文件
                            val tempFile =
                                File(context.cacheDir, "temp_restore_${System.currentTimeMillis()}.zip")

                            context.contentResolver.openInputStream(sourceUri)?.use { inputStream ->
                                FileOutputStream(tempFile).use { outputStream ->
                                    inputStream.copyTo(outputStream)
                                }
                            }

                            // 从临时文件恢复
                            stagedResult = vm.restoreFromLocalFile(tempFile, pendingRestoreOptions)

                            // 清理临时文件
                            tempFile.delete()
                        }

                        "chatbox" -> {
                            // Chatbox Backup v2：处理 ZIP 文件
                            val tempFile =
                                File(context.cacheDir, "temp_chatbox_${System.currentTimeMillis()}.zip")

                            try {
                                context.contentResolver.openInputStream(sourceUri)?.use { inputStream ->
                                    FileOutputStream(tempFile).use { outputStream ->
                                        inputStream.copyTo(outputStream)
                                    }
                                }

                                vm.restoreFromChatBox(tempFile)
                            } finally {
                                tempFile.delete()
                            }
                        }

                        "deepseek" -> {
                            deepSeekImportResult = vm.restoreFromDeepSeek(sourceUri)
                        }

                        "cherry" -> {
                            // Cherry Studio导入：处理zip文件
                            val tempFile =
                                File(context.cacheDir, "temp_cherry_${System.currentTimeMillis()}.zip")

                            context.contentResolver.openInputStream(sourceUri)?.use { inputStream ->
                                FileOutputStream(tempFile).use { outputStream ->
                                    inputStream.copyTo(outputStream)
                                }
                            }

                            // 从Cherry Studio备份恢复
                            vm.restoreFromCherryStudio(tempFile)

                            // 清理临时文件
                            tempFile.delete()
                        }
                    }

                    if (importType != "deepseek") {
                        toaster.show(
                            context.getString(R.string.backup_page_restore_success),
                            type = ToastType.Success
                        )
                        stagedResult?.let { result ->
                            restoreSkippedMessage(context, result)?.let { message ->
                                toaster.show(message, type = ToastType.Warning)
                            }
                        }
                        onShowRestartDialog()
                    }
                }.onFailure { e ->
                    e.printStackTrace()
                    toaster.show(
                        context.getString(R.string.backup_page_restore_failed, e.message ?: ""),
                        type = ToastType.Error
                    )
                }
                isRestoring = false
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        CardGroup(title = { Text(stringResource(R.string.backup_page_local_backup_export)) }) {
            backupContentItem(
                options = WebDavConfig.BackupItem.entries,
                selected = selectedBackupItems,
                onChange = { vm.updateLocalBackupItems(it) },
            ) { item ->
                when (item) {
                    WebDavConfig.BackupItem.DATABASE -> stringResource(R.string.backup_page_chat_records)
                    WebDavConfig.BackupItem.FILES -> stringResource(R.string.backup_page_files)
                }
            }
            BackupActionRow(
                icon = HugeIcons.FileExport,
                loading = isExporting,
                headlineContent = { Text(stringResource(R.string.backup_page_local_backup_export)) },
                supportingContent = { Text(if (isExporting) {
                    stringResource(R.string.backup_page_exporting)
                } else {
                    stringResource(R.string.backup_page_export_desc)
                }) },
                onClick = if (!isExporting) {
                    {
                        val timestamp = LocalDateTime.now()
                            .format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
                        val extension = if (incremental) "l3b" else "zip"
                        createDocumentLauncher.launch("rikkahub_backup_$timestamp.$extension")
                    }
                } else null,
            )

            BackupActionRow(
                icon = HugeIcons.FileImport,
                loading = isRestoring && importType == "local",
                headlineContent = { Text(stringResource(R.string.backup_page_local_backup_import)) },
                supportingContent = { Text(if (isRestoring && importType == "local") {
                    stringResource(R.string.backup_page_importing)
                } else {
                    stringResource(R.string.backup_page_import_desc)
                }) },
                onClick = if (!isRestoring) {
                    {
                        showRestoreOptions = true
                    }
                } else null,
            )

            BackupActionRow(
                icon = HugeIcons.FileExport,
                loading = isExporting,
                headlineContent = { Text(stringResource(R.string.backup_page_upstream_export)) },
                supportingContent = {
                    Text(stringResource(R.string.backup_page_upstream_export_desc, UpstreamCompat.TARGET_VERSION))
                },
                onClick = if (!isExporting) {
                    {
                        val timestamp = LocalDateTime.now()
                            .format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
                        upstreamCompatLauncher.launch("rikkahub_upstream_$timestamp.zip")
                    }
                } else null,
            )

            BackupActionRow(
                icon = HugeIcons.FileExport,
                loading = isExporting,
                headlineContent = { Text(stringResource(R.string.backup_page_kelivo_export)) },
                supportingContent = { Text(stringResource(R.string.backup_page_kelivo_export_desc)) },
                onClick = if (!isExporting) {
                    {
                        val timestamp = LocalDateTime.now()
                            .format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
                        kelivoCompatLauncher.launch("kelivo_backup_$timestamp.zip")
                    }
                } else null,
            )
        }

        CardGroup(title = { Text(stringResource(R.string.backup_page_format)) }) {
            BackupActionRow(
                icon = HugeIcons.FileExport,
                headlineContent = { Text(stringResource(
                    if (incremental) R.string.backup_page_format_incremental
                    else R.string.backup_page_format_full
                )) },
                supportingContent = { Text(stringResource(
                    if (incremental) R.string.backup_page_format_incremental_desc
                    else R.string.backup_page_format_full_desc
                )) },
                onClick = {
                    vm.updateSettings {
                        it.copy(
                            backupFormat = if (incremental) BACKUP_FORMAT_FULL else "INCREMENTAL",
                        )
                    }
                },
            )
        }

        CardGroup(title = { Text(stringResource(R.string.backup_page_import_from_other_app)) }) {
            BackupActionRow(
                icon = HugeIcons.FileImport,
                loading = isRestoring && importType == "markdown",
                headlineContent = { Text(stringResource(R.string.backup_page_import_from_markdown)) },
                supportingContent = { Text(stringResource(R.string.backup_page_import_markdown_desc)) },
                onClick = if (!isRestoring) {
                    {
                        importType = "markdown"
                        openDocumentLauncher.launch(arrayOf("*/*"))
                    }
                } else null,
            )

            BackupActionRow(
                icon = HugeIcons.FileImport,
                loading = isRestoring && importType == "xml",
                headlineContent = { Text(stringResource(R.string.backup_page_import_from_xml)) },
                supportingContent = { Text(stringResource(R.string.backup_page_import_xml_desc)) },
                onClick = if (!isRestoring) {
                    {
                        importType = "xml"
                        openDocumentLauncher.launch(arrayOf("*/*"))
                    }
                } else null,
            )

            BackupActionRow(
                icon = HugeIcons.FileImport,
                loading = isRestoring && importType == "deepseek",
                headlineContent = { Text(stringResource(R.string.backup_page_import_from_deepseek)) },
                supportingContent = { Text(stringResource(R.string.backup_page_import_deepseek_desc)) },
                onClick = if (!isRestoring) {
                    {
                        importType = "deepseek"
                        openDocumentLauncher.launch(arrayOf("application/zip"))
                    }
                } else null,
            )

            BackupActionRow(
                icon = HugeIcons.FileImport,
                loading = isRestoring && importType == "chatbox",
                headlineContent = { Text(stringResource(R.string.backup_page_import_from_chatbox)) },
                supportingContent = { Text(stringResource(R.string.backup_page_import_chatbox_desc)) },
                onClick = if (!isRestoring) {
                    {
                        importType = "chatbox"
                        openDocumentLauncher.launch(arrayOf("application/zip"))
                    }
                } else null,
            )

            BackupActionRow(
                icon = HugeIcons.FileImport,
                loading = isRestoring && importType == "cherry",
                headlineContent = { Text(stringResource(R.string.backup_page_import_from_cherry_studio)) },
                supportingContent = { Text(stringResource(R.string.backup_page_import_cherry_studio_desc)) },
                onClick = if (!isRestoring) {
                    {
                        importType = "cherry"
                        openDocumentLauncher.launch(arrayOf("application/zip"))
                    }
                } else null,
            )
        }
    }

    deepSeekImportResult?.let { result ->
        AnimatedAlertDialog(
            onDismissRequest = { deepSeekImportResult = null },
            title = { Text(stringResource(R.string.backup_page_import_deepseek_complete)) },
            text = {
                Text(
                    stringResource(
                        R.string.backup_page_import_deepseek_summary,
                        result.importedConversations,
                        result.skippedExistingConversations,
                        result.skippedEmptyConversations,
                        result.missingAttachments,
                    )
                )
            },
            confirmButton = {
                val dismissThen = rememberDialogDismiss()
                TextButton(onClick = { dismissThen { deepSeekImportResult = null } }) {
                    Text(stringResource(R.string.confirm))
                }
            },
        )
    }

    if (showRestoreOptions) {
        RestoreOptionsDialog(
            onDismissRequest = { showRestoreOptions = false },
            onConfirm = { options ->
                showRestoreOptions = false
                pendingRestoreOptions = options
                importType = "local"
                openDocumentLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
            },
        )
    }
}
