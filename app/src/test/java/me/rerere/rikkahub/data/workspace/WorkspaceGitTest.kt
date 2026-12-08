package me.rerere.rikkahub.data.workspace

import kotlinx.coroutines.test.runTest
import me.rerere.workspace.WorkspaceCommandResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceGitTest {
    private val prootWarning = "proot warning: can't sanitize binding \"/dev/full\": Permission denied"

    @Test
    fun `stderr warning does not become a file in a clean status`() = runTest {
        val git = WorkspaceGit(WorkspaceGitCommandRunner { _, _, _, _, _ ->
            WorkspaceCommandResult(
                exitCode = 0,
                stdout = "## master...origin/master",
                stderr = prootWarning,
            )
        })

        val status = git.status("workspace")

        assertEquals("master", status.branch)
        assertTrue(status.clean)
        assertTrue(status.files.isEmpty())
    }

    @Test
    fun `stderr warning does not hide a real status entry`() = runTest {
        val git = WorkspaceGit(WorkspaceGitCommandRunner { _, _, _, _, _ ->
            WorkspaceCommandResult(
                exitCode = 0,
                stdout = "## master...origin/master\u0000 M .gitignore",
                stderr = prootWarning,
            )
        })

        val status = git.status("workspace")

        assertFalse(status.clean)
        assertEquals(1, status.files.size)
        assertEquals(".gitignore", status.files.single().path)
        assertEquals("M", status.files.single().statusLabel)
    }

    @Test
    fun `status failure is reported instead of parsed as a file`() = runTest {
        val git = WorkspaceGit(WorkspaceGitCommandRunner { _, _, _, _, _ ->
            WorkspaceCommandResult(
                exitCode = 128,
                stdout = "",
                stderr = "fatal: not a git repository",
            )
        })

        val failure = runCatching { git.status("workspace") }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertEquals("git status failed: fatal: not a git repository", failure?.message)
    }

    @Test
    fun `numstat parses stdout without stderr noise`() = runTest {
        val git = WorkspaceGit(WorkspaceGitCommandRunner { _, command, _, _, _ ->
            if (command.startsWith("git --no-pager diff --numstat")) {
                WorkspaceCommandResult(
                    exitCode = 0,
                    stdout = "4\t2\tfile.txt",
                    stderr = prootWarning,
                )
            } else {
                error("Unexpected command: $command")
            }
        })

        val stats = git.numstat(
            workspaceId = "workspace",
            status = GitStatus(branch = "master", ahead = 0, behind = 0, files = emptyList()),
        )

        assertEquals(1, stats.size)
        assertEquals(GitFileStat(path = "file.txt", added = 4, removed = 2), stats.single())
    }
}
