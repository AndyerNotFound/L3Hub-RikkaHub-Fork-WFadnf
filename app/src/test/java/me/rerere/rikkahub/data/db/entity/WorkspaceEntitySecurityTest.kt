package me.rerere.rikkahub.data.db.entity

import me.rerere.workspace.WorkspaceSecurityOptions
import me.rerere.workspace.WorkspaceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * workspaces 两个本地安全开关的默认值与映射。
 *
 * 默认值决定升级后旧工作区的行为: 允许联网 (保持原样)、不屏蔽路径 (保持原样)。
 * securityOptions() 是交给 workspace 模块的唯一入口, 两个开关必须各自独立传递,
 * 否则关掉联网会把路径屏蔽一起打开 (或反之)。
 */
class WorkspaceEntitySecurityTest {
    private fun workspace(
        type: WorkspaceType = WorkspaceType.LOCAL,
        allowNetwork: Boolean = true,
        pathShieldEnabled: Boolean = false,
        pathMaskEnabled: Boolean = false,
        commandInterceptEnabled: Boolean = false,
        commandInterceptRules: String = "",
    ) = WorkspaceEntity(
        id = "ws",
        name = "ws",
        root = "ws",
        createdAt = 0L,
        updatedAt = 0L,
        type = type.name,
        allowNetwork = allowNetwork,
        pathShieldEnabled = pathShieldEnabled,
        pathMaskEnabled = pathMaskEnabled,
        commandInterceptEnabled = commandInterceptEnabled,
        commandInterceptRules = commandInterceptRules,
    )

    @Test
    fun `new workspace allows network and leaves path shield off`() {
        val entity = workspace()

        assertTrue(entity.allowNetwork)
        assertFalse(entity.pathShieldEnabled)
        assertFalse(entity.pathMaskEnabled)
        assertEquals(
            WorkspaceSecurityOptions(allowNetwork = true, pathShieldEnabled = false),
            entity.securityOptions(),
        )
    }

    @Test
    fun `security options carry both switches`() {
        assertEquals(
            WorkspaceSecurityOptions(allowNetwork = false, pathShieldEnabled = false),
            workspace(allowNetwork = false).securityOptions(),
        )
        assertEquals(
            WorkspaceSecurityOptions(allowNetwork = true, pathShieldEnabled = true),
            workspace(pathShieldEnabled = true).securityOptions(),
        )
        assertEquals(
            WorkspaceSecurityOptions(allowNetwork = false, pathShieldEnabled = true),
            workspace(allowNetwork = false, pathShieldEnabled = true).securityOptions(),
        )
    }

    @Test
    fun `toggling one switch leaves the other untouched`() {
        // 与 DAO 的单列更新对应: 两次写入各动一列, 结果必须是两个改动都在
        val networkOff = workspace().copy(allowNetwork = false)
        assertEquals(
            WorkspaceSecurityOptions(allowNetwork = false, pathShieldEnabled = false),
            networkOff.securityOptions(),
        )

        val shieldOn = networkOff.copy(pathShieldEnabled = true)
        assertEquals(
            WorkspaceSecurityOptions(allowNetwork = false, pathShieldEnabled = true),
            shieldOn.securityOptions(),
        )

        // 反方向: 先开屏蔽再关联网, 结果同样是两个都在
        val shieldFirst = workspace(pathShieldEnabled = true).copy(allowNetwork = false)
        assertEquals(shieldOn.securityOptions(), shieldFirst.securityOptions())
    }

    @Test
    fun `ssh workspace keeps local defaults because the switches do not apply to it`() {
        val ssh = workspace(type = WorkspaceType.SSH)

        assertTrue(ssh.isSsh())
        // SSH 工作区不显示也不应用这两个执行开关: 记录里保持默认值, 后端也不会拿到它们
        assertTrue(ssh.allowNetwork)
        assertFalse(ssh.pathShieldEnabled)
        // 路径掩盖是展示层行为, SSH 工作区同样可用
        assertFalse(ssh.pathMaskEnabled)
        assertTrue(workspace(type = WorkspaceType.SSH, pathMaskEnabled = true).pathMaskEnabled)
    }

    @Test
    fun `command interception settings stay on the entity`() {
        val entity = workspace(
            commandInterceptEnabled = true,
            commandInterceptRules = "glob:rm -rf *",
        )

        assertTrue(entity.commandInterceptEnabled)
        assertEquals("glob:rm -rf *", entity.commandInterceptRules)
    }

    @Test
    fun `path mask is independent from process security switches`() {
        val masked = workspace(pathMaskEnabled = true)

        assertEquals(
            WorkspaceSecurityOptions(allowNetwork = true, pathShieldEnabled = false),
            masked.securityOptions(),
        )
        assertEquals("~/", masked.displayWorkspaceDir())
    }
}
