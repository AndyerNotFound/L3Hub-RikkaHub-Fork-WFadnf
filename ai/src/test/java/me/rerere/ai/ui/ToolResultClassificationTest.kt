package me.rerere.ai.ui

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.ToolResultType
import org.junit.Assert.assertEquals
import org.junit.Test

class ToolResultClassificationTest {
    private fun args(vararg pairs: Pair<String, String>): JsonObject =
        buildJsonObject { pairs.forEach { (key, value) -> put(key, JsonPrimitive(value)) } }

    @Test
    fun `known read tools stay read`() {
        listOf(
            "read_file",
            "workspace_read_file",
            "workspace_grep",
            "workspace_repo_map",
            "workspace_shell_output",
            "workspace_test",
            "search_web",
            "get_time_info",
            "inspect",
            "list_agents",
            "review_subagent",
        ).forEach { name ->
            assertEquals(name, ToolResultType.READ, knownToolResultType(name))
        }
    }

    @Test
    fun `unknown tools default to write`() {
        assertEquals(ToolResultType.WRITE, knownToolResultType("mcp__server__unknown"))
        assertEquals(ToolResultType.WRITE, knownToolResultType("write_file"))
        assertEquals(ToolResultType.WRITE, knownToolResultType("workspace_write_file"))
        assertEquals(ToolResultType.WRITE, knownToolResultType("calendar_create"))
        assertEquals(ToolResultType.WRITE, knownToolResultType("send_subagent"))
        assertEquals(ToolResultType.WRITE, knownToolResultType("stop_subagent"))
        assertEquals(ToolResultType.WRITE, knownToolResultType("patch_subagent"))
        assertEquals(ToolResultType.READ, knownToolResultType("review_subagent"))
    }

    @Test
    fun `read only shell commands are read`() {
        listOf(
            "git status --short",
            "git log --oneline -5",
            "ls -la",
            "cat a.txt",
            "grep -rn TODO app/src",
            "rg -n \"fun main\" --glob '*.kt'",
            "/usr/bin/wc -l README.md",
            "FOO=1 cat a.txt",
            "cat a | head -20",
            "find . -name '*.kt' -type f",
        ).forEach { command ->
            assertEquals(command, ToolResultType.READ, knownToolResultType("workspace_shell", args("command" to command)))
        }
    }

    @Test
    fun `mutating shell commands are write`() {
        listOf(
            "rm -rf build",
            "echo hi > out.txt",
            "cat a | tee b",
            "ls && git commit -m x",
            "git push origin main",
            "sh -c 'make'",
            "cat \$(whoami)",
            "./gradlew test",
            "cat a & rm -rf build",
            "find . -name '*.tmp' -delete",
            "find . -name x -exec rm {} \\;",
        ).forEach { command ->
            assertEquals(command, ToolResultType.WRITE, knownToolResultType("workspace_shell", args("command" to command)))
        }
    }

    @Test
    fun `shell without a command is write`() {
        assertEquals(ToolResultType.WRITE, knownToolResultType("workspace_shell"))
        assertEquals(ToolResultType.WRITE, knownToolResultType("workspace_shell", args("cwd" to "src")))
    }

    @Test
    fun `phone use is classified per action`() {
        listOf("observe", "screenshot", "list_apps").forEach { action ->
            assertEquals(action, ToolResultType.READ, knownToolResultType("phone_use", args("action" to action)))
        }
        listOf("tap", "type", "open_app").forEach { action ->
            assertEquals(action, ToolResultType.WRITE, knownToolResultType("phone_use", args("action" to action)))
        }
        // 参数缺失时不猜：按写入处理，宁可少回传
        assertEquals(ToolResultType.WRITE, knownToolResultType("phone_use"))
    }

    @Test
    fun `lll run_command is classified from program and args`() {
        val read = buildJsonObject {
            put("program", JsonPrimitive("git"))
            put("args", JsonArray(listOf(JsonPrimitive("status"))))
        }
        val write = buildJsonObject {
            put("program", JsonPrimitive("git"))
            put("args", JsonArray(listOf(JsonPrimitive("commit"), JsonPrimitive("-m"), JsonPrimitive("x"))))
        }
        val unknown = buildJsonObject { put("program", JsonPrimitive("make")) }

        assertEquals(ToolResultType.READ, knownToolResultType("run_command", read))
        assertEquals(ToolResultType.WRITE, knownToolResultType("run_command", write))
        assertEquals(ToolResultType.WRITE, knownToolResultType("run_command", unknown))
    }
}
