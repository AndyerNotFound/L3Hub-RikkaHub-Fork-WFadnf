package me.rerere.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 两个工作区安全开关的执行层行为。
 *
 * 这里不验证「seccomp 真的拦住了 socket」——那要真机跑 native 启动器; 单测覆盖的是
 * Kotlin 侧必须成立的三件事: 默认值不改旧行为、关掉联网一定经过启动器 (缺了就拒绝执行)、
 * 路径屏蔽只收窄入口且不碰已有的越界校验。
 */
class WorkspaceSecurityTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val root = "test-workspace"

    private fun nativeDir(): File = tempFolder.newFolder("native").apply {
        // proot 与 loader 是执行的前提; 启动器按需创建
        File(this, "libproot_exec.so").writeText("")
        File(this, "libproot_loader.so").writeText("")
    }

    private fun managerWithProot(native: File, appData: File? = null): WorkspaceManager =
        WorkspaceManager(
            baseDir = tempFolder.newFolder("workspaces"),
            shellRunner = ProotShellRunner(nativeLibraryDir = native, appDataDir = appData),
        ).also { manager ->
            manager.ensureWorkspace(root)
            // 让 isUsableRootfs 成立: 只要 bin/sh 存在
            File(manager.linuxDir(root), "bin").mkdirs()
            File(manager.linuxDir(root), "bin/sh").writeText("#!/bin/sh\n")
        }

    @Test
    fun `defaults keep the old behaviour`() {
        val security = WorkspaceSecurityOptions()

        assertTrue(security.allowNetwork)
        assertFalse(security.pathShieldEnabled)
    }

    @Test
    fun `terminal goes through the launcher only when network is denied`() {
        val native = nativeDir()
        File(native, "libworkspace_exec.so").writeText("")
        val manager = managerWithProot(native)

        val allowed = manager.terminalLaunch(root, shellCompatibilityMode = false)!!
        assertEquals(File(native, "libproot_exec.so").absolutePath, allowed.executable)
        assertEquals("--root-id", allowed.args.first())

        val denied = manager.terminalLaunch(
            root = root,
            shellCompatibilityMode = false,
            security = WorkspaceSecurityOptions(allowNetwork = false),
        )!!
        // 先跑启动器, 由它装好过滤器再 exec proot
        assertEquals(File(native, "libworkspace_exec.so").absolutePath, denied.executable)
        assertEquals(listOf("--deny-network", File(native, "libproot_exec.so").absolutePath), denied.args.take(2))
        assertEquals("--root-id", denied.args[2])
    }

    @Test
    fun `denied network refuses to run when the launcher is missing`() {
        val native = nativeDir()
        val manager = managerWithProot(native)

        val result = manager.executeCommand(
            root = root,
            command = "true",
            security = WorkspaceSecurityOptions(allowNetwork = false),
        )

        // fail closed: 没有启动器就不执行, 而不是静默放行
        assertEquals(127, result.exitCode)
        assertTrue(result.stderr.contains("Network isolation helper not found"))
        // 后台任务没有退出码可用, 直接抛给调用方
        assertThrows(IllegalStateException::class.java) {
            manager.startBackgroundCommand(
                root = root,
                command = "true",
                cwd = "",
                id = "bg",
                security = WorkspaceSecurityOptions(allowNetwork = false),
            )
        }
    }

    @Test
    fun `host shell cannot claim network isolation`() {
        val manager = WorkspaceManager(baseDir = tempFolder.newFolder("host-workspaces"))
        manager.ensureWorkspace(root)

        // 宿主 shell 没有可用的进程树隔离: 关掉联网就必须拒绝, 不能静默执行
        assertThrows(IllegalArgumentException::class.java) {
            manager.executeCommand(
                root = root,
                command = "true",
                security = WorkspaceSecurityOptions(allowNetwork = false),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            manager.terminalLaunch(
                root = root,
                shellCompatibilityMode = false,
                security = WorkspaceSecurityOptions(allowNetwork = false),
            )
        }
        // 开着联网时行为不变
        assertEquals(0, manager.executeCommand(root, "true").exitCode)
    }

    @Test
    fun `path shield drops kernel pseudo filesystems but keeps devices`() {
        val exists: (String) -> Boolean = { true }

        assertEquals(
            listOf("/dev", "/proc", "/sys"),
            WorkspacePathShield.kernelMountPaths(shielded = false, exists = exists),
        )

        val shielded = WorkspacePathShield.kernelMountPaths(shielded = true, exists = exists)
        // /proc 与 /sys 不再整体透传: /proc/<pid>/fd 是 PRoot 故意不翻译的路径
        assertFalse(shielded.contains("/proc"))
        assertFalse(shielded.contains("/sys"))
        assertTrue(shielded.contains("/dev/null"))
        assertTrue(shielded.contains("/dev/pts"))
    }

    @Test
    fun `path shield rejects mounts into app data unless explicitly shared`() {
        val appData = tempFolder.newFolder("app-data")
        val privateDir = File(appData, "files/databases").apply { mkdirs() }
        val sharedDir = File(appData, "files/skills").apply { mkdirs() }
        val externalDir = tempFolder.newFolder("external")

        val blocked = listOf(WorkspaceBindMount(source = privateDir, target = "/private"))
        val error = assertThrows(WorkspacePathShieldException::class.java) {
            WorkspacePathShield.requireMountsOutsideAppData(appData, blocked)
        }
        assertEquals(listOf("/private"), error.targets)

        // 有意共享的四个目录带 allowFromAppData, 放行
        WorkspacePathShield.requireMountsOutsideAppData(
            appData,
            listOf(WorkspaceBindMount(source = sharedDir, target = "/skills", allowFromAppData = true)),
        )
        // 应用私有目录之外的挂载不受影响
        WorkspacePathShield.requireMountsOutsideAppData(
            appData,
            listOf(WorkspaceBindMount(source = externalDir, target = "/storage/emulated/0/Documents")),
        )
    }

    @Test
    fun `path shield refuses to start a command with a private mount`() {
        val appData = tempFolder.newFolder("app-data-2")
        val privateDir = File(appData, "files/databases").apply { mkdirs() }
        val manager = managerWithProot(nativeDir(), appData = appData)
        val mounts = listOf(WorkspaceBindMount(source = privateDir, target = "/private"))

        assertThrows(WorkspacePathShieldException::class.java) {
            manager.executeCommand(
                root = root,
                command = "true",
                extraMounts = mounts,
                security = WorkspaceSecurityOptions(pathShieldEnabled = true),
            )
        }
        assertThrows(WorkspacePathShieldException::class.java) {
            manager.terminalLaunch(
                root = root,
                shellCompatibilityMode = false,
                extraMounts = mounts,
                security = WorkspaceSecurityOptions(pathShieldEnabled = true),
            )
        }
    }

    @Test
    fun `path shield refuses to read files inside app data`() {
        val appData = tempFolder.newFolder("app-data-3")
        val databases = File(appData, "files/databases").apply { mkdirs() }
        val secret = File(databases, "app.db").apply { writeText("secret") }
        val workspaceDir = File(appData, "files/workspaces/ws").apply { mkdirs() }
        val sharedSkills = File(appData, "files/skills").apply { mkdirs() }

        val blocked = assertThrows(WorkspacePathShieldException::class.java) {
            WorkspacePathShield.requireOutsideAppData(
                appDataDir = appData,
                file = secret,
                allowedRoots = listOf(workspaceDir, sharedSkills),
                path = "/data/user/0/pkg/files/databases/app.db",
            )
        }
        assertEquals(listOf("/data/user/0/pkg/files/databases/app.db"), blocked.targets)

        // 工作区自己的目录与有意共享的挂载仍然可读
        WorkspacePathShield.requireOutsideAppData(
            appDataDir = appData,
            file = File(workspaceDir, "notes.txt").apply { writeText("hi") },
            allowedRoots = listOf(workspaceDir, sharedSkills),
            path = "/workspace/notes.txt",
        )
        WorkspacePathShield.requireOutsideAppData(
            appDataDir = appData,
            file = File(sharedSkills, "a/SKILL.md"),
            allowedRoots = listOf(workspaceDir, sharedSkills),
            path = "/skills/a/SKILL.md",
        )
    }
}
