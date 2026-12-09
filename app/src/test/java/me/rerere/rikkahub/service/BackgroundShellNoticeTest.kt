package me.rerere.rikkahub.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class BackgroundShellNoticeTest {
    private fun task(status: BackgroundShellStatus, exitCode: Int?) = BackgroundShellTask(
        id = "a1b2c3d4",
        conversationId = Uuid.random(),
        workspaceId = "workspace-1",
        command = "echo private-command",
        logPath = "/tmp/private-output.log",
        startedAt = 1,
        status = status,
        exitCode = exitCode,
    )

    @Test
    fun `completion notice contains only the task handle and status`() {
        val text = backgroundShellNoticeText(task(BackgroundShellStatus.EXITED, 0))

        assertTrue(text.contains("task_id=a1b2c3d4"))
        assertTrue(text.contains("status=exited"))
        assertTrue(text.contains("exit_code=0"))
        assertFalse(text.contains("private-command"))
        assertFalse(text.contains("private-output.log"))
    }

    @Test
    fun `user stop notice omits the command and log path`() {
        val text = backgroundShellNoticeText(task(BackgroundShellStatus.KILLED, 143), stoppedByUser = true)

        assertTrue(text.contains("status=stopped"))
        assertTrue(text.contains("exit_code=143"))
        assertFalse(text.contains("private-command"))
        assertFalse(text.contains("private-output.log"))
    }
}
