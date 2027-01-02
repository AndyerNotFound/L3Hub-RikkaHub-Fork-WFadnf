package me.rerere.rikkahub.ui.pages.setting.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlin.reflect.KClass
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.splitApiKeys
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.FileImport
import me.rerere.hugeicons.stroke.Refresh03
import me.rerere.hugeicons.stroke.View
import me.rerere.hugeicons.stroke.ViewOff
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.DEFAULT_PROVIDERS
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupScope
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.modifier.MotionExpandCollapse
import me.rerere.rikkahub.ui.style.IconButton
import me.rerere.rikkahub.ui.theme.JetbrainsMono
import me.rerere.ui.toast.ToastType
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Composable
fun ProviderConfigure(
    provider: ProviderSetting,
    modifier: Modifier = Modifier,
    allowTypeSwitch: Boolean = false,
    baseUrlLeadingIcon: (@Composable () -> Unit)? = null,
    onEdit: (provider: ProviderSetting) -> Unit,
    // 账号操作会立即落盘，先保存配置页的名称、启用状态等草稿。
    onCommit: (provider: ProviderSetting) -> Unit = onEdit,
) {
    val toaster = LocalToaster.current
    val responseApiWarning = stringResource(R.string.setting_provider_page_response_api_warning)
    var typeMenuExpanded by remember(provider.id) { mutableStateOf(false) }

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier
    ) {
        provider.description()

        CardGroup {
            // 账号类提供商的接口由登录方式决定，换成自填地址的类型会丢掉凭据
            val typeSwitchable = if (allowTypeSwitch) provider as? ProviderSetting.ApiKey else null
            if (typeSwitchable != null) {
                providerTypeItem(
                    options = ProviderEditorType.entries,
                    selected = typeSwitchable.editorType,
                    expanded = typeMenuExpanded,
                    onExpandedChange = { typeMenuExpanded = it },
                    onSelect = { type ->
                        val converted = typeSwitchable.withEditorType(type)
                        onEdit(converted)
                        if (type == ProviderEditorType.RESPONSE &&
                            converted.baseUrl.toHttpUrlOrNull()?.host != OPENAI_OFFICIAL_HOST
                        ) {
                            toaster.show(message = responseApiWarning, type = ToastType.Warning)
                        }
                    },
                )
            }
            switchItem(
                checked = provider.guard.defaultContentFilter,
                onCheckedChange = { enabled ->
                    onEdit(provider.copyProvider(guard = provider.guard.copy(defaultContentFilter = enabled)))
                },
                headlineContent = { Text(stringResource(R.string.setting_provider_default_content_filter)) },
                supportingContent = { Text(stringResource(R.string.setting_provider_default_content_filter_desc)) },
            )
            switchItem(
                checked = provider.enabled,
                onCheckedChange = { onEdit(provider.copyProvider(enabled = it)) },
                headlineContent = { Text(stringResource(R.string.setting_provider_page_enable)) },
            )
        }

        when (provider) {
            is ProviderSetting.ApiKey -> {
                ProviderOptions(provider, onEdit)
                ProviderConnectionFields(provider, onEdit, baseUrlLeadingIcon)
                if (provider is ProviderSetting.Google) GoogleServiceAccount(provider, onEdit)
            }
            is ProviderSetting.ChatGPT -> ProviderConfigureAccount(
                provider = provider,
                onEdit = onEdit,
                onCommit = onCommit,
                serviceName = "ChatGPT",
                plan = provider.credential?.plan?.let { "ChatGPT $it" },
                disclaimer = stringResource(R.string.setting_provider_page_chatgpt_disclaimer),
            )

            is ProviderSetting.Grok -> ProviderConfigureAccount(
                provider = provider,
                onEdit = onEdit,
                onCommit = onCommit,
                serviceName = "Grok",
                plan = null,
                disclaimer = stringResource(R.string.setting_provider_page_grok_disclaimer),
            )

            is ProviderSetting.DeepSeekAccount -> ProviderConfigureAccount(
                provider = provider,
                onEdit = onEdit,
                onCommit = onCommit,
                serviceName = "DeepSeek",
                plan = null,
                disclaimer = stringResource(R.string.setting_provider_page_deepseek_disclaimer),
            )

        }
    }
}

fun ProviderSetting.convertTo(type: KClass<out ProviderSetting>): ProviderSetting {
    if (this::class == type) return this

    // 账号凭据不能带到可以自填地址的类型上，从账号类转过来时 key、地址和额度查询都用目标类型的默认值
    val source = this as? ProviderSetting.ApiKey
    val apiKey = source?.apiKey.orEmpty()
    val disabledApiKeys = source?.disabledApiKeys.orEmpty()
    val apiKeyLabels = source?.apiKeyLabels.orEmpty()
    val targetDefaultBaseUrl = when (type) {
        ProviderSetting.OpenAI::class -> ProviderSetting.OpenAI().baseUrl
        ProviderSetting.Google::class -> ProviderSetting.Google().baseUrl
        ProviderSetting.Claude::class -> ProviderSetting.Claude().baseUrl
        else -> error("Unsupported provider type: $type")
    }
    val convertedBaseUrl = source?.baseUrl?.convertToTargetBaseUrl(targetDefaultBaseUrl) ?: targetDefaultBaseUrl

    val converted: ProviderSetting.ApiKey = when (type) {
        ProviderSetting.OpenAI::class -> ProviderSetting.OpenAI(
            id = this.id, enabled = this.enabled, name = this.name, models = this.models,
            customHeaders = this.customHeaders, builtIn = this.builtIn,
            description = this.description, shortDescription = this.shortDescription,
            guard = this.guard,
            apiKey = apiKey,
            disabledApiKeys = disabledApiKeys,
            apiKeyLabels = apiKeyLabels,
            baseUrl = convertedBaseUrl
        )
        ProviderSetting.Google::class -> ProviderSetting.Google(
            id = this.id, enabled = this.enabled, name = this.name, models = this.models,
            customHeaders = this.customHeaders, builtIn = this.builtIn,
            description = this.description, shortDescription = this.shortDescription,
            guard = this.guard,
            apiKey = apiKey,
            disabledApiKeys = disabledApiKeys,
            apiKeyLabels = apiKeyLabels,
            baseUrl = convertedBaseUrl
        )
        ProviderSetting.Claude::class -> ProviderSetting.Claude(
            id = this.id, enabled = this.enabled, name = this.name, models = this.models,
            customHeaders = this.customHeaders, builtIn = this.builtIn,
            description = this.description, shortDescription = this.shortDescription,
            guard = this.guard,
            apiKey = apiKey,
            disabledApiKeys = disabledApiKeys,
            apiKeyLabels = apiKeyLabels,
            baseUrl = convertedBaseUrl
        )
        else -> error("Unsupported provider type: $type")
    }
    // 沿用用户配的额度查询
    return source?.let { converted.withQuotaQuery(it.quotaQuery) } ?: converted
}

internal fun ProviderSetting.ApiKey.defaultBaseUrlForReset(): String {
    val defaultProvider = DEFAULT_PROVIDERS.find { it.id == id }
    if (defaultProvider is ProviderSetting.ApiKey && defaultProvider::class == this::class) {
        return defaultProvider.baseUrl
    }
    return when (this) {
        is ProviderSetting.OpenAI -> ProviderSetting.OpenAI().baseUrl
        is ProviderSetting.Google -> ProviderSetting.Google().baseUrl
        is ProviderSetting.Claude -> ProviderSetting.Claude().baseUrl
    }
}

internal fun ProviderSetting.ApiKey.isUsingDefaultBaseUrl(): Boolean = baseUrl == defaultBaseUrlForReset()

// 地址不是默认值时，输入框右侧出现的恢复默认按钮
private fun resetBaseUrlButton(
    provider: ProviderSetting.ApiKey,
    onReset: () -> Unit,
): (@Composable () -> Unit)? {
    if (provider.isUsingDefaultBaseUrl()) return null
    return {
        IconButton(onClick = onReset) {
            Icon(
                imageVector = HugeIcons.Refresh03,
                contentDescription = stringResource(R.string.setting_model_page_reset_to_default),
            )
        }
    }
}

private fun String.convertToTargetBaseUrl(targetDefaultBaseUrl: String): String {
    val sourceUrl = this.toHttpUrlOrNull() ?: return this
    val sourceHost = sourceUrl.host.lowercase()
    if (sourceHost in OFFICIAL_PROVIDER_HOSTS) return targetDefaultBaseUrl
    val targetUrl = targetDefaultBaseUrl.toHttpUrlOrNull() ?: return this
    val convertedPath = sourceUrl.encodedPath.convertToTargetPath(targetUrl.encodedPath)
    return sourceUrl.newBuilder().encodedPath(convertedPath).build().toString()
}

private fun String.convertToTargetPath(targetPath: String): String {
    val source = this.normalizePath()
    val target = targetPath.normalizePath()
    val replaced = when {
        source.lowercase().endsWith(V1_BETA_SUFFIX) -> source.dropLast(V1_BETA_SUFFIX.length) + target
        source.lowercase().endsWith(V1_SUFFIX) -> source.dropLast(V1_SUFFIX.length) + target
        source.isBlank() -> target
        else -> source + target
    }
    return replaced.normalizePath()
}

private fun String.normalizePath(): String {
    val value = this.trim()
    if (value.isEmpty() || value == "/") return ""
    val path = if (value.startsWith("/")) value else "/$value"
    return path.trimEnd('/')
}

private fun String.isValidBaseUrl(): Boolean = this.toHttpUrlOrNull() != null

private const val OPENAI_OFFICIAL_HOST = "api.openai.com"
private const val GOOGLE_OFFICIAL_HOST = "generativelanguage.googleapis.com"
private const val CLAUDE_OFFICIAL_HOST = "api.anthropic.com"
private const val V1_SUFFIX = "/v1"
private const val V1_BETA_SUFFIX = "/v1beta"
private val OFFICIAL_PROVIDER_HOSTS = setOf(
    OPENAI_OFFICIAL_HOST,
    GOOGLE_OFFICIAL_HOST,
    CLAUDE_OFFICIAL_HOST
)

// 标题在上、输入框在下的表单项；secret 为 true 时默认遮住内容，右侧是显示/隐藏按钮
private fun CardGroupScope.textFieldItem(
    @StringRes label: Int,
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean = true,
    isError: Boolean = false,
    secret: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = Int.MAX_VALUE,
    monospace: Boolean = false,
    supportingText: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    visible: Boolean = true,
) {
    if (visible) {
        formItem(
            headlineContent = { Text(stringResource(label)) },
        ) {
            var showValue by remember { mutableStateOf(false) }
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled,
                isError = isError,
                minLines = minLines,
                maxLines = maxLines,
                textStyle = if (monospace) {
                    MaterialTheme.typography.bodySmall.copy(fontFamily = JetbrainsMono)
                } else LocalTextStyle.current,
                supportingText = supportingText,
                visualTransformation = if (secret && !showValue) PasswordVisualTransformation() else VisualTransformation.None,
                leadingIcon = leadingIcon,
                trailingIcon = if (secret) {
                    {
                        IconButton(onClick = { showValue = !showValue }) {
                            Icon(if (showValue) HugeIcons.ViewOff else HugeIcons.View, contentDescription = null)
                        }
                    }
                } else trailingIcon,
            )
        }
    }
}

internal fun CardGroupScope.nameItem(
    provider: ProviderSetting,
    onEdit: (ProviderSetting) -> Unit,
) = textFieldItem(
    label = R.string.setting_provider_page_name,
    value = provider.name,
    onValueChange = { onEdit(provider.copyProvider(name = it)) },
)

@Composable
private fun ProviderConnectionFields(
    provider: ProviderSetting.ApiKey,
    onEdit: (ProviderSetting) -> Unit,
    baseUrlLeadingIcon: (@Composable () -> Unit)?,
) {
    val google = provider as? ProviderSetting.Google
    val vertex = google?.vertexAI == true
    val unexpectedPath = google != null && !provider.baseUrl.endsWith(V1_BETA_SUFFIX)
    var editingKeys by remember(provider.id) { mutableStateOf(false) }
    fun updateBaseUrl(url: String) {
        onEdit(
            when (provider) {
                is ProviderSetting.OpenAI -> provider.copy(baseUrl = url)
                is ProviderSetting.Google -> provider.copy(baseUrl = url)
                is ProviderSetting.Claude -> provider.copy(baseUrl = url)
            }
        )
    }

    CardGroup {
        nameItem(provider, onEdit)
        textFieldItem(
            visible = !vertex,
            label = R.string.setting_provider_page_api_base_url,
            value = provider.baseUrl,
            onValueChange = { updateBaseUrl(it.trim()) },
            isError = provider.baseUrl.isNotBlank() && (!provider.baseUrl.isValidBaseUrl() || unexpectedPath),
            supportingText = if (unexpectedPath) {
                { Text("The base URL usually ends with `/v1beta`") }
            } else null,
            leadingIcon = baseUrlLeadingIcon,
            trailingIcon = resetBaseUrlButton(provider) { updateBaseUrl(provider.defaultBaseUrlForReset()) },
        )
        if (!vertex || google?.useServiceAccount != true) {
            item(
                onClick = { editingKeys = true },
                headlineContent = { Text(stringResource(R.string.setting_provider_page_api_keys_title)) },
                supportingContent = {
                    val keys = remember(provider.apiKey) { provider.apiKey.splitApiKeys() }
                    val enabled = keys.count { it !in provider.disabledApiKeys }
                    Text(stringResource(R.string.setting_provider_page_api_keys_count, enabled, keys.size))
                },
                trailingContent = { Icon(HugeIcons.ArrowRight01, null) },
            )
        }
        if (provider is ProviderSetting.OpenAI) {
            textFieldItem(
                label = R.string.setting_provider_page_api_path,
                value = if (provider.useResponseApi) provider.responsesPath else provider.chatCompletionsPath,
                onValueChange = {
                    onEdit(
                        if (provider.useResponseApi) {
                            provider.copy(responsesPath = it.trim())
                        } else {
                            provider.copy(chatCompletionsPath = it.trim())
                        }
                    )
                },
                enabled = !provider.builtIn,
            )
        }
    }
    ProviderApiKeysSheet(
        visible = editingKeys,
        provider = provider,
        onDismiss = { editingKeys = false },
        onEdit = onEdit,
    )
}

@Composable
private fun GoogleServiceAccount(
    provider: ProviderSetting.Google,
    onEdit: (provider: ProviderSetting) -> Unit
) {
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val serviceAccountJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        try {
            val content = context.contentResolver.openInputStream(uri)
                ?.bufferedReader()
                ?.readText()
                ?: return@rememberLauncherForActivityResult
            val json = Json.parseToJsonElement(content).jsonObject
            onEdit(
                provider.copy(
                    projectId = json["project_id"]?.jsonPrimitive?.contentOrNull?.ifEmpty { null } ?: provider.projectId,
                    serviceAccountEmail = json["client_email"]?.jsonPrimitive?.contentOrNull?.ifEmpty { null } ?: provider.serviceAccountEmail,
                    privateKey = json["private_key"]?.jsonPrimitive?.contentOrNull?.ifEmpty { null } ?: provider.privateKey,
                )
            )
            toaster.show("Service account imported", type = ToastType.Success)
        } catch (e: Exception) {
            toaster.show("Failed to import: ${e.message}", type = ToastType.Error)
        }
    }
    val useServiceAccount = provider.vertexAI && provider.useServiceAccount

    MotionExpandCollapse(visible = useServiceAccount) {
        CardGroup {
            item(
                onClick = { serviceAccountJsonLauncher.launch(arrayOf("application/json", "*/*")) },
                headlineContent = { Text(stringResource(R.string.setting_provider_page_import_service_account_json)) },
                trailingContent = { Icon(HugeIcons.FileImport, contentDescription = null) },
            )
            textFieldItem(
                label = R.string.setting_provider_page_service_account_email,
                value = provider.serviceAccountEmail,
                onValueChange = { onEdit(provider.copy(serviceAccountEmail = it.trim())) },
            )
            textFieldItem(
                label = R.string.setting_provider_page_private_key,
                value = provider.privateKey,
                onValueChange = { onEdit(provider.copy(privateKey = it.trim())) },
                secret = true,
                minLines = 3,
                maxLines = 6,
                monospace = true,
            )
            textFieldItem(
                label = R.string.setting_provider_page_location,
                value = provider.location,
                onValueChange = { onEdit(provider.copy(location = it.trim())) },
            )
            textFieldItem(
                label = R.string.setting_provider_page_project_id,
                value = provider.projectId,
                onValueChange = { onEdit(provider.copy(projectId = it.trim())) },
            )
        }
    }
}
