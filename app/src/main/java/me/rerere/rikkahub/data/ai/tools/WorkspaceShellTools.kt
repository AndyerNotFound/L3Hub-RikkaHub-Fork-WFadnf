package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.core.ToolInboxMode
import me.rerere.ai.core.ToolResultType
import me.rerere.ai.ui.ToolExecutionStatus
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.withManagedTaskHandle
import me.rerere.ai.ui.withToolErrorMarker
import me.rerere.ai.ui.withToolExecutionStatus
import me.rerere.rikkahub.data.model.ExecutionPermission
import me.rerere.rikkahub.data.model.WorkspaceCwd
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.service.BackgroundShellManager
import me.rerere.rikkahub.service.BackgroundShellTask
import me.rerere.workspace.WorkspaceCommandBlockedException
import me.rerere.workspace.WorkspaceManager
import kotlin.uuid.Uuid

internal const val SHELL_TIMEOUT_MAX_SECONDS = 600L
internal const val WORKSPACE_SHELL_TOOL_NAME = "workspace_shell"

/** Dangerous commands still need approval in APPROVAL mode even if Shell is set to AUTO. */
internal fun WorkspaceTarget.requiresShellApproval(command: String): Boolean =
    executionPermission == ExecutionPermission.APPROVAL &&
        (needsApproval(WORKSPACE_SHELL_TOOL_NAME) || WorkspaceCommandPolicy.classify(command) == WorkspaceCommandPolicy.Risk.DANGEROUS)

/** 命令被工作区规则拦下：按工具结果回给模型，带命中的规则和片段，不把异常栈塞进工具输出。 */
internal fun blockedCommandResult(
    error: WorkspaceCommandBlockedException,
    command: String,
    workspaceName: String,
): List<UIMessagePart> = listOf(
    UIMessagePart.Text(
        buildJsonObject {
            put(
                "error",
                "Command blocked by workspace rule at line ${error.match.line}: ${error.match.rule}. " +
                    "This is a user-configured rule, not a command failure to work around."
            )
            put("blockedSegment", error.match.segment)
            put("command", command)
            put("workspace", workspaceName)
        }.toString()
    ).withToolErrorMarker()
)

internal class BackgroundShell(
    val manager: BackgroundShellManager,
    val conversationId: Uuid,
    val targets: List<WorkspaceTarget>,
    private val workspaceRepository: WorkspaceRepository,
) {
    private fun task(taskId: String): BackgroundShellTask? =
        manager.tasks.value[taskId]?.takeIf { it.conversationId == conversationId }

    fun targetFor(task: BackgroundShellTask): WorkspaceTarget? =
        targets.firstOrNull { it.id == task.workspaceId }

    fun needsApproval(args: JsonElement): Boolean {
        val taskId = (args as? JsonObject)?.string("task_id") ?: return false
        val task = task(taskId) ?: return false
        return targets.firstOrNull { it.id == task.workspaceId }?.needsApproval(WORKSPACE_SHELL_TOOL_NAME) == true
    }

    suspend fun requireTaskAccess(taskId: String) {
        val task = task(taskId) ?: error("Unknown background command: $taskId.")
        check(targets.any { it.id == task.workspaceId }) { "Shell is unavailable in this background command's workspace." }
        val workspace = workspaceRepository.getById(task.workspaceId)
            ?: error("The background command's workspace no longer exists.")
        workspace.requireToolEnabled(WORKSPACE_SHELL_TOOL_NAME)
        check(workspace.capabilities().backgroundShell) {
            "Workspace '${workspace.name}' does not support background commands."
        }
    }
}

internal fun createShellTool(
    targets: WorkspaceToolTargets,
    workspaceRepository: WorkspaceRepository,
    workspaceCwds: Map<String, String> = emptyMap(),
    readOnly: Boolean = false,
    background: BackgroundShell? = null,
) = Tool(
    name = WORKSPACE_SHELL_TOOL_NAME,
    inboxModeForArguments = { args ->
        // 仅托管任务有后续回传。普通前台和只返回 pid/log 的 detached 仍然直接交回工具结果。
        val params = args as? JsonObject
        if (background != null && params != null && params.string("run_in_background")?.toBooleanStrictOrNull() == true &&
            targets.resolve(params).supportsBackgroundShell
        ) ToolInboxMode.BYPASS else ToolInboxMode.BLOCKING
    },
    description = buildString {
        append(
            "Run a shell command in the selected workspace. The workspace files area is at ${targets.workspaceDirHint}. "
        )
        append("Use cwd for a path relative to the workspace files root. ")
        if (workspaceCwds.isNotEmpty()) {
            append("Defaults to the directory picked for each workspace. ")
        }
        append("Set background=true for long-running commands (dev servers, watchers): it returns a pid and a log file immediately.")
        if (background != null) {
            append(
                " On supported workspaces prefer run_in_background: it returns a task ID and sends a completion notice. " +
                    "Use workspace_shell_output to read its output."
            )
            if (!readOnly) append(" Use workspace_shell_kill to stop it.")
        }
        append("Requires Rootfs to be installed and ready.")
        if (targets.acceptsMaskedPaths) {
            append(
                " Path masking may show the files root as ~/ in results; it is a display alias, not shell expansion, " +
                    "so use `cwd` and relative paths in commands instead of typing ~/."
            )
        }
        if (readOnly) {
            append(
                " Only read-only commands are allowed in this mode: anything that writes files, installs packages" +
                    " or changes state is rejected."
            )
        }
        append(targets.workspaceNote())
    },
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                putWorkspaceProperty(targets)
                put("command", buildJsonObject {
                    put("type", "string")
                    put("description", "Shell command to run")
                })
                put("cwd", buildJsonObject {
                    put("type", "string")
                    put(
                        "description",
                        "Working directory relative to the workspace files root. " +
                            "Defaults to the directory picked for that workspace, or root."
                    )
                })
                put("timeout", buildJsonObject {
                    put("type", "integer")
                    put(
                        "description",
                        buildString {
                            append("Command timeout in seconds. Defaults to 30, max $SHELL_TIMEOUT_MAX_SECONDS.")
                            append(" Ignored when running in the background.")
                        }
                    )
                })
                put("background", buildJsonObject {
                    put("type", "boolean")
                    put(
                        "description",
                        "Run the command detached and return at once with a pid and a log path. " +
                            "Read the log with `tail -n 100 <log>`. " +
                            (if (readOnly) "" else "Stop it with `kill -- -<pid>`. ") +
                            "On local Rootfs workspaces the job may end when the container exits; SSH workspaces keep it running."
                    )
                })
                if (background != null) {
                    put("run_in_background", buildJsonObject {
                        put("type", "boolean")
                        put(
                            "description",
                            "Start the command in the background and return a task id immediately instead of waiting for it. " +
                                "You will be notified of its final status and exit code. Use workspace_shell_output for logs. " +
                                "Use workspace_shell_output to check on it earlier. Defaults to false."
                        )
                    })
                }
            },
            required = targets.required("command"),
        )
    },
    needsApproval = { args ->
        targets.needsApproval(args) { target, params -> target.requiresShellApproval(params.string("command").orEmpty()) }
    },
    // 一条命令是读还是写要看它自己：`git status` 的输出模型必须看见，`sed -i` 改了什么则不必回传
    resultTypeForArguments = { args ->
        val command = (args as? JsonObject)?.string("command").orEmpty()
        if (command.isNotBlank() && WorkspaceCommandPolicy.isReadOnly(command)) {
            ToolResultType.READ
        } else {
            ToolResultType.WRITE
        }
    },
    execute = {
        val params = it.jsonObject
        val target = targets.resolveForExecution(params)
        val command = params.string("command") ?: error("command is required")
        checkAgentMdCommand(command)
        // 命令拦截统一在 repository 层做（每次读库，开关和规则都是最新的）；这里只把拦下的
        // 结果按工具 JSON 回给模型，不让异常栈进工具输出
        // 会话里存的是相对路径（旧数据可能是绝对路径），归一化后再交给 shell
        val fallbackCwd = WorkspaceCwd.normalize(target.layout.workspaceDir, workspaceCwds[target.id]).orEmpty()
        val cwd = params.string("cwd")?.let { target.layout.relativeToWorkspace(it) } ?: fallbackCwd
        val timeoutMillis = params.string("timeout")?.toLongOrNull()
            ?.coerceIn(1L, SHELL_TIMEOUT_MAX_SECONDS)
            ?.times(1_000L)
            ?: WorkspaceManager.DEFAULT_COMMAND_TIMEOUT_MS
        val runInBackground = params.string("run_in_background")?.toBooleanStrictOrNull() ?: false
        val detached = params.string("background")?.toBooleanStrictOrNull() ?: false
        if (readOnly && !WorkspaceCommandPolicy.isReadOnly(command)) {
            return@Tool listOf(
                UIMessagePart.Text(
                    buildJsonObject {
                        put(
                            "error",
                            "This assistant has read-only workspace access. Change the workspace permission " +
                                "in the assistant settings to run non-read-only commands."
                        )
                        put("command", command)
                    }.toString()
                ).withToolErrorMarker()
            )
        }
        // 本地 Rootfs 的后台任务交给管理器：有任务 id、结束通知和输出/终止工具
        if (runInBackground && background != null && target.supportsBackgroundShell) {
            val task = try {
                background.manager.start(background.conversationId, target.id, command, cwd)
            } catch (e: WorkspaceCommandBlockedException) {
                return@Tool blockedCommandResult(e, command, target.name)
            }
            return@Tool listOf(
                UIMessagePart.Text(task.toJson(target).toString())
                    .withManagedTaskHandle(task.id, task.status.name.lowercase(), task.exitCode)
                    .withToolExecutionStatus(ToolExecutionStatus(exitCode = task.exitCode))
            )
        }
        if (detached || runInBackground) {
            // 日志目录沿用 $TMPDIR / $HOME/tmp 展开规则：Termux 上 /tmp 属于 shell 用户且被
            // SELinux 挡住，应用硬写会让整条命令在重定向那一步就失败，而且失败是静默的。
            val log = "\${TMPDIR:-\$HOME/tmp}/l3hub-job-${System.currentTimeMillis()}.log"
            val quoted = command.replace("'", "'\\''")
            // 有 setsid 就脱离会话，没有就退回 nohup；整段放子 shell 里后台执行，$! 就是实际进程号
            val wrapped = "mkdir -p \"\$(dirname \"$log\")\" 2>/dev/null || true; " +
                // 先探一下日志路径可不可写: 起没起来要能判出来, 不能等子进程去开重定向
                "if ! : > \"$log\" 2>/dev/null; then echo no-log; exit 1; fi; " +
                "if command -v setsid >/dev/null 2>&1; then " +
                "exec setsid nohup sh -c '$quoted' > \"$log\" 2>&1; " +
                "else exec nohup sh -c '$quoted' > \"$log\" 2>&1; fi & " +
                // 第一行是 pid，第二行是 shell 展开后的真实日志路径（模板里的 $TMPDIR 只有
                // shell 才知道），模型拿到的是可以直接 tail 的绝对路径
                "echo \$!; printf '%s\\n' \"$log\""
            // 规则只匹配用户写的那条命令：wrapper 里的 mkdir / nohup 是我们加的脚手架，不该被用户规则误拦
            val started = try {
                workspaceRepository.executeCommand(target.id, wrapped, cwd, 15_000, commandForRules = command)
            } catch (e: WorkspaceCommandBlockedException) {
                return@Tool blockedCommandResult(e, command, target.name)
            }
            val lines = started.stdout.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            val pid = lines.firstOrNull().orEmpty()
            val reportedLog = lines.getOrNull(1).orEmpty()
            val logReady = reportedLog.startsWith("/")
            val pidReady = pid.isNotEmpty() && pid.all { it.isDigit() }
            listOf(
                UIMessagePart.Text(
                    buildJsonObject {
                        put("background", true)
                        put("log", if (logReady) target.maskText(reportedLog) else target.maskText(log))
                        put("workspace", target.name)
                        if (pidReady && logReady) {
                            put("pid", pid)
                            put(
                                "hint", "Read output with workspace_shell + `tail -n 100 ${target.maskText(reportedLog)}`." +
                                    if (readOnly) "" else " Stop with `kill -- -$pid`."
                            )
                        } else {
                            // 起不来时不能只回一个看起来正常的 pid，把 shell 的说法原样带回去
                            put("error", "Failed to start the background job: the log file was not created")
                            if (started.exitCode != 0) put("exitCode", started.exitCode)
                            if (started.stderr.isNotBlank()) put("stderr", started.stderr)
                        }
                    }.toString()
                ).withToolExecutionStatus(
                    ToolExecutionStatus(
                        failed = !pidReady || !logReady,
                        exitCode = started.exitCode,
                        timedOut = started.timedOut,
                        message = if (pidReady && logReady) null else
                            "Failed to start the background job: the log file was not created",
                        stderr = started.stderr,
                    )
                )
            )
        } else {
            val result = try {
                workspaceRepository.executeCommand(
                    target.id,
                    command,
                    cwd,
                    timeoutMillis,
                )
            } catch (e: WorkspaceCommandBlockedException) {
                return@Tool blockedCommandResult(e, command, target.name)
            }
            listOf(result.toToolOutput(target.name))
        }
    },
)

internal fun createShellOutputTool(background: BackgroundShell) = Tool(
    name = "workspace_shell_output",
    description = """
        Read the output of a background command started by workspace_shell with run_in_background.
        Returns the combined stdout and stderr produced since the previous read, the command status,
        and the exit code once it has finished. You are notified automatically when a background command
        finishes. Reading logs does not consume the completion notice.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("task_id", buildJsonObject {
                    put("type", "string")
                    put("description", "Task id returned by workspace_shell")
                })
                put("wait", buildJsonObject {
                    put("type", "integer")
                    put(
                        "description",
                        "Seconds to wait for the command to finish before returning. Defaults to 0 (return immediately), max $SHELL_TIMEOUT_MAX_SECONDS."
                    )
                })
            },
            required = listOf("task_id"),
        )
    },
    needsApproval = background::needsApproval,
    resultType = ToolResultType.READ,
    // 只读：读输出可以和别的只读调用一起跑
    isReadOnly = true,
    // 带 wait 时只是等命令结束，不占发件箱名额，否则并行上限为 1 时会把自己等死
    waitsForExternalResultForArguments = { args ->
        val wait = (args as? JsonObject)?.string("wait")?.toLongOrNull() ?: 0L
        wait > 0
    },
    execute = {
        val params = it.jsonObject
        val taskId = params.string("task_id") ?: error("task_id is required")
        val waitMillis = (params.string("wait")?.toLongOrNull() ?: 0L)
            .coerceIn(0L, SHELL_TIMEOUT_MAX_SECONDS) * 1_000L
        background.requireTaskAccess(taskId)
        val result = background.manager.readOutput(background.conversationId, taskId, waitMillis)
        val target = background.targetFor(result.task)
        listOf(
            UIMessagePart.Text(
                result.task.toJson(target) {
                    // 同上：读回来的命令输出是用户数据，遮罩只会制造 shell 展开不了的路径
                    put("output", result.output)
                    if (result.skippedBytes > 0) {
                        put("skippedBytes", result.skippedBytes)
                        put("note", "Earlier output was omitted. The full log is at ${target?.maskText(result.task.logPath) ?: result.task.logPath}.")
                    }
                }.toString()
            ).withToolExecutionStatus(ToolExecutionStatus(exitCode = result.task.exitCode))
                .withBackgroundTaskIdentity(result.task)
        )
    },
)
internal fun createShellKillTool(background: BackgroundShell) = Tool(
    name = "workspace_shell_kill",
    // 回执是任务状态（stopped / exitCode），模型要拿它确认停掉了
    resultType = ToolResultType.READ,
    description = "Stop a background command started by workspace_shell with run_in_background, together with every process it started.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("task_id", buildJsonObject {
                    put("type", "string")
                    put("description", "Task id returned by workspace_shell")
                })
            },
            required = listOf("task_id"),
        )
    },
    needsApproval = background::needsApproval,
    execute = {
        val taskId = it.jsonObject.string("task_id") ?: error("task_id is required")
        background.requireTaskAccess(taskId)
        val task = background.manager.kill(background.conversationId, taskId)
        val target = background.targetFor(task)
        listOf(
            UIMessagePart.Text(task.toJson(target).toString())
                .withToolExecutionStatus(ToolExecutionStatus(exitCode = task.exitCode))
                .withBackgroundTaskIdentity(task)
        )
    },
)

internal fun BackgroundShellTask.toJson(
    target: WorkspaceTarget? = null,
    extra: JsonObjectBuilder.() -> Unit = {},
) = buildJsonObject {
    put("taskId", id)
    put("status", status.name.lowercase())
    exitCode?.let { put("exitCode", it) }
    put("logPath", target?.maskText(logPath) ?: logPath)
    extra()
}
