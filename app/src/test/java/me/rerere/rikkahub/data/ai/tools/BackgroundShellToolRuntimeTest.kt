package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.ResultQueryMode
import me.rerere.ai.core.Tool
import me.rerere.ai.core.ToolResultType
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.hasToolError
import me.rerere.ai.ui.projectToolResultsForModel
import me.rerere.ai.ui.withToolErrorMarker
import me.rerere.rikkahub.utils.JsonInstant as json
import me.rerere.rikkahub.data.model.ToolRuntimeSetting
import me.rerere.rikkahub.service.BackgroundShellTask
import me.rerere.workspace.WorkspaceLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class BackgroundShellToolRuntimeTest {
    private val conversationId = Uuid.parse("00000000-0000-0000-0000-000000000001")
    private val toolNames = listOf("workspace_shell_output", "workspace_shell_kill")
    private val body = "background result body"

    private fun target(id: String, details: Boolean? = null, rounds: Int = 1) = WorkspaceTarget(
        id = id,
        name = id,
        readyLayout = WorkspaceLayout(workspaceDir = "/workspace", writableRoots = listOf("/workspace")),
        toolModes = emptyMap(),
        supportsFileWrite = true,
        supportsBackgroundShell = true,
        toolRuntime = mapOf(WORKSPACE_SHELL_TOOL_NAME to ToolRuntimeSetting(returnDetails = details, minRounds = rounds)),
    )

    private fun task(workspaceId: String = "B", id: String = "task-1", owner: Uuid = conversationId) = BackgroundShellTask(
        id = id, conversationId = owner, workspaceId = workspaceId,
        command = "echo output", logPath = "/tmp/task.log", startedAt = 0,
    )

    private fun args(taskId: String = "task-1", workspace: String? = null, selector: Boolean = false) = buildJsonObject {
        put("task_id", taskId)
        if (workspace != null) put("workspace", workspace)
        if (selector) put("result_selector", buildJsonObject {
            put("mode", "line_range"); put("start_line", 1); put("end_line", 1)
        })
    }

    private fun runtime(
        targets: List<WorkspaceTarget>,
        name: String = toolNames.first(),
        lookup: (String) -> BackgroundShellTask? = { task() },
    ) = Tool(
        name = name,
        description = name,
        resultType = ToolResultType.READ,
        execute = { error("These tests must not start or stop shell commands") },
    ).withBackgroundShellRuntime(targets, conversationId, lookup)

    private fun output(task: BackgroundShellTask = task()) = listOf(
        UIMessagePart.Text(body).withBackgroundTaskIdentity(task),
    )

    private fun project(tool: Tool, args: JsonObject = args(), output: List<UIMessagePart> = output()): UIMessagePart.Tool {
        val original = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Tool("call", tool.name, args.toString(), output = output)),
        )
        val projected = projectToolResultsForModel(listOf(original), listOf(tool), includeDetails = true)
            .single().getTools().single()
        assertEquals(output, original.getTools().single().output)
        assertEquals(args.toString(), projected.input)
        return projected
    }

    private fun UIMessagePart.Tool.text() = output.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }

    @Test
    fun `non-default task return off wins over default workspace return on for output and kill`() {
        val targets = listOf(target("A", true), target("B", false))
        for (name in toolNames) {
            val tool = runtime(targets, name)
            assertEquals(false, tool.returnDetailsForArguments(args()))
            assertFalse(project(tool).text().contains(body))
        }
    }

    @Test
    fun `non-default task return on is not hidden by default workspace return off`() {
        val targets = listOf(target("A", false), target("B", true))
        for (name in toolNames) {
            val tool = runtime(targets, name)
            assertEquals(true, tool.returnDetailsForArguments(args()))
            assertEquals(body, project(tool).text())
        }
    }

    @Test
    fun `caller workspace parameters cannot change the task's return policy`() {
        for (workspace in listOf("A", "unknown", "B")) {
            val tool = runtime(listOf(target("A", true), target("B", false)))
            assertEquals(false, tool.returnDetailsForArguments(args(workspace = workspace)))
            assertFalse(project(tool, args(workspace = workspace)).text().contains(body))
        }
    }

    @Test
    fun `child settings override shell parent settings only for the actual task workspace`() {
        val b = target("B", false, rounds = 4).copy(toolRuntime = mapOf(
            WORKSPACE_SHELL_TOOL_NAME to ToolRuntimeSetting(returnDetails = false, minRounds = 4),
            toolNames.first() to ToolRuntimeSetting(returnDetails = true, minRounds = 2),
        ))
        val targets = listOf(target("A", true, rounds = 9), b)
        val read = runtime(targets)
        val kill = runtime(targets, toolNames.last())
        assertEquals(body, project(read).text())
        assertFalse(project(kill).text().contains(body))
        assertEquals(2, read.minRoundsForArguments(args()))
        assertEquals(4, kill.minRoundsForArguments(args()))
    }

    @Test
    fun `argument-time rate limits use task ownership rather than a workspace selector`() {
        val targets = listOf(target("A", true, rounds = 2), target("B", false, rounds = 7))
        for (name in toolNames) {
            val tool = runtime(targets, name)
            assertEquals(7, tool.minRoundsForArguments(args(workspace = "A")))
        }
    }

    @Test
    fun `removed live tasks do not change the identity of saved results`() {
        val live = mutableMapOf("task-1" to task())
        for (details in listOf(false, true)) {
            live["task-1"] = task()
            val tool = runtime(listOf(target("A", !details), target("B", details)), lookup = live::get)
            live.clear()
            assertEquals(false, tool.returnDetailsForArguments(args()))
            assertEquals(details, project(tool).text().contains(body))
        }
    }

    @Test
    fun `reused task ids do not rebind historical results to a new workspace`() {
        for (details in listOf(false, true)) {
            val tool = runtime(
                listOf(target("A", !details), target("B", details)),
                lookup = { task(workspaceId = "A") },
            )
            assertEquals(!details, tool.returnDetailsForArguments(args()))
            assertEquals(details, project(tool, output = output(task("B"))).text().contains(body))
        }
    }

    @Test
    fun `rebuilding tools applies current settings to the saved workspace not the live task map`() {
        val saved = output()
        val lookup: (String) -> BackgroundShellTask? = { error("Saved-result projection must not query live tasks") }
        val before = runtime(listOf(target("A", true), target("B", false)), lookup = lookup)
        val after = runtime(listOf(target("A", false), target("B", true)), lookup = lookup)
        assertFalse(project(before, output = saved).text().contains(body))
        assertEquals(body, project(after, output = saved).text())
    }

    @Test
    fun `missing and mismatched identities never fall back to a workspace default`() {
        val tool = runtime(listOf(target("A", true), target("B", true)))
        val foreignOwner = Uuid.parse("00000000-0000-0000-0000-000000000002")
        val results = listOf(
            listOf(UIMessagePart.Text(body)),
            output(task(owner = foreignOwner)),
            output(task(id = "another-task")),
            output(task(workspaceId = "unbound")),
        )
        for (result in results) assertFalse(project(tool, output = result).text().contains(body))
    }

    @Test
    fun `unknown foreign or mismapped live tasks are not assigned to the default workspace`() {
        val targets = listOf(target("A", true), target("B", true))
        val foreignOwner = Uuid.parse("00000000-0000-0000-0000-000000000002")
        for (live in listOf(null, task(owner = foreignOwner), task(id = "wrong"), task(workspaceId = "unbound"))) {
            val tool = runtime(targets, lookup = { live })
            assertEquals(false, tool.returnDetailsForArguments(args()))
            assertEquals(ToolRuntimeSetting.MIN_ROUNDS, tool.minRoundsForArguments(args()))
        }
    }

    @Test
    fun `default settings still install ownership-aware projection and do not bypass the policy`() {
        val tool = runtime(listOf(target("A"), target("B")))
        assertTrue(tool.hasReturnDetailsOverride)
        assertNull(tool.returnDetailsForArguments(args()))
        assertEquals(body, project(tool).text())
        assertFalse(project(tool, output = listOf(UIMessagePart.Text(body))).text().contains(body))
    }

    @Test
    fun `return off for the actual task workspace beats result selection`() {
        val tool = runtime(listOf(target("A", true), target("B", false)))
        val projected = project(tool, args(selector = true))
        assertFalse(projected.text().contains(body))
        assertFalse(projected.text().contains("result_selection"))
    }

    @Test
    fun `return on for the actual workspace permits selection even when default workspace is off`() {
        val tool = runtime(listOf(target("A", false), target("B", true)))
        val saved = listOf(UIMessagePart.Text("wanted\nprivate tail").withBackgroundTaskIdentity(task()))
        val view = json.parseToJsonElement(project(tool, args(selector = true), saved).text()).jsonObject
        assertEquals("selected", view["status"]?.jsonPrimitive?.content)
        assertEquals("1: wanted\n", view["content"]?.jsonPrimitive?.content)
        assertFalse(view.toString().contains("private tail"))
    }

    @Test
    fun `unavailable background workspaces do not affect the published query modes`() {
        val supported = target("B", true).copy(toolRuntime = mapOf(
            WORKSPACE_SHELL_TOOL_NAME to ToolRuntimeSetting(resultModes = setOf(ResultQueryMode.LINE_RANGE)),
        ))
        val unsupported = target("A", false).copy(supportsBackgroundShell = false, toolRuntime = mapOf(
            WORKSPACE_SHELL_TOOL_NAME to ToolRuntimeSetting(resultModes = setOf(ResultQueryMode.REGEX_MATCH)),
        ))
        val tool = runtime(listOf(unsupported, supported))
        assertEquals(setOf(ResultQueryMode.LINE_RANGE), tool.resultSelectorModes)
        assertEquals(body, project(tool).text())
        assertFalse(project(tool, output = output(task("A"))).text().contains(body))
    }

    @Test
    fun `errors without a task identity retain their reason when ownership is unresolved`() {
        val tool = runtime(listOf(target("A", true), target("B", false)))
        val failure = listOf(UIMessagePart.Text("unknown background command").withToolErrorMarker())
        val projected = project(tool, output = failure)
        assertEquals("unknown background command", projected.text())
        assertTrue(hasToolError(projected.output))
    }

    @Test
    fun `malformed task arguments fail closed without throwing`() {
        val tool = runtime(listOf(target("A", true), target("B", true)))
        for (raw in listOf("null", "[]", "{}", """{"task_id":[]}""", """{"task_id":1}""")) {
            val args: JsonElement = json.parseToJsonElement(raw)
            assertEquals(false, tool.returnDetailsForArguments(args))
            assertEquals(false, tool.returnDetailsForResult?.invoke(args, output()))
        }
    }
}
