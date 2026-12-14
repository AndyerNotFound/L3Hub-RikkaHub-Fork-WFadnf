package me.rerere.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.moriafly.salt.ui.sheet.SheetDetent
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.ProviderManager
import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.ai.ModelSelector
import me.rerere.rikkahub.ui.components.ai.ReasoningButton
import me.rerere.rikkahub.ui.theme.extendColors
import me.rerere.ui.components.SaltModalSheet
import org.koin.compose.koinInject

@Composable
fun ProviderConnectionTestSheet(
    visible: Boolean,
    internalProvider: ProviderSetting,
    initialModel: Model? = null,
    onDismissRequest: () -> Unit,
) {
    var model by remember(internalProvider, initialModel?.id, visible && initialModel != null) {
        mutableStateOf(initialModel ?: internalProvider.models.firstOrNull { it.type == ModelType.CHAT })
    }
    var level by remember(internalProvider) { mutableStateOf(ReasoningLevel.AUTO) }
    SaltModalSheet(
        visible = visible,
        onDismissRequest = onDismissRequest,
        title = stringResource(R.string.setting_provider_page_test_connection),
        detents = listOf(SheetDetent.Large),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ModelSelector(
                modelId = model?.id,
                providers = listOf(internalProvider),
                type = ModelType.CHAT,
                modifier = Modifier.weight(1f),
            ) { model = it }
            ReasoningButton(
                reasoningLevel = level,
                onUpdateReasoningLevel = { level = it },
                useL3HubStyle = true,
            )
        }
        // Salt retains its content while hidden. Dispose the request scope on dismissal as well.
        key(visible, internalProvider, model, level) {
            val manager = koinInject<ProviderManager>()
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            val jobs = remember { mutableStateMapOf<ProviderTest, Job>() }
            val results = remember { mutableStateMapOf<ProviderTest, ProbeResult>() }
            var preview by remember { mutableStateOf("") }

            fun start(test: ProviderTest) {
                val selected = model ?: return
                if (!visible || test in jobs) return
                results.remove(test)
                if (test == ProviderTest.STREAM) preview = ""
                val job = scope.launch(start = CoroutineStart.LAZY) {
                    try {
                        val result = runProviderTest(context, manager, internalProvider, selected, level, test) {
                            ensureActive()
                            preview = it
                        }
                        ensureActive()
                        results[test] = result
                    } finally {
                        jobs.remove(test)
                    }
                }
                jobs[test] = job
                job.start()
            }

            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                ProviderTest.entries.forEach { test ->
                    HorizontalDivider()
                    val running = test in jobs
                    TestRow(
                        label = stringResource(test.label),
                        enabled = model != null && visible,
                        running = running,
                        result = results[test],
                        preview = if (running && test == ProviderTest.STREAM) preview else "",
                        onClick = { jobs[test]?.cancel() ?: start(test) },
                    )
                }
            }
            Button(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                enabled = model != null && visible,
                onClick = {
                    if (jobs.isEmpty()) ProviderTest.entries.forEach { start(it) }
                    else jobs.values.toList().forEach { it.cancel() }
                },
            ) {
                Text(stringResource(if (jobs.isEmpty()) R.string.provider_test_all else R.string.cancel))
            }
        }
    }
}

@Composable
private fun TestRow(
    label: String,
    enabled: Boolean,
    running: Boolean,
    result: ProbeResult?,
    preview: String,
    onClick: () -> Unit,
) {
    val error = result?.error
    val metrics = result?.metrics
    var details by remember(error) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            if (running) {
                LinearWavyProgressIndicator(Modifier.weight(0.5f))
            } else if (result != null) {
                Text(
                    stringResource(if (error == null) R.string.provider_test_pass else R.string.provider_test_fail),
                    color = if (error == null) MaterialTheme.extendColors.green6 else colors.error,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = if (error != null) Modifier.clickable { details = true } else Modifier,
                )
            }
            TextButton(onClick = onClick, enabled = enabled) {
                Text(stringResource(if (running) R.string.cancel else R.string.setting_provider_page_test))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Metric("TTFT", metrics?.ttft?.let { "$it ms" }, Modifier.weight(1f))
            Metric("TPS", metrics?.tps?.let { "%.1f".format(it) }, Modifier.weight(1f))
            Metric("Latency", metrics?.latency?.let { "$it ms" }, Modifier.weight(1f))
        }
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Metric(stringResource(R.string.provider_test_input), metrics?.input?.toString(), Modifier.weight(1f))
            Metric(stringResource(R.string.provider_test_output), metrics?.output?.toString(), Modifier.weight(1f))
            Metric(
                stringResource(R.string.provider_test_interval),
                metrics?.interval?.let { "%.1f ms".format(it) },
                Modifier.weight(1f),
            )
        }
        val text = result?.text ?: preview
        if (text.isNotBlank()) {
            Text(
                text,
                modifier = Modifier.fillMaxWidth().clickable { details = true }.padding(top = 6.dp),
                color = if (error != null) colors.error else colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (result != null) {
            SaltModalSheet(visible = details, onDismissRequest = { details = false }, title = label) {
                SelectionContainer {
                    Text(
                        remember(result) { error?.stackTraceToString() ?: result.text },
                        Modifier.fillMaxWidth().fillMaxHeight(0.8f).verticalScroll(rememberScrollState()).padding(16.dp),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    )
                }
            }
        }
    }
}

@Composable
private fun Metric(label: String, value: String?, modifier: Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value ?: "—", style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
    }
}
