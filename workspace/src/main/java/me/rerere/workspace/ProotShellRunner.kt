package me.rerere.workspace

import java.io.File
import java.util.UUID

data class WorkspaceBindMount(
    val source: File,
    val target: String,
    /** AI 写入该目录时免强制审批 */
    val writable: Boolean = false,
    /**
     * 这个挂载源就落在应用私有目录里, 且是有意给工作区用的 (技能、内置技能、
     * 工具输出、上传)。路径屏蔽开启时, 没有这个标记的私有目录挂载会被拒绝。
     */
    val allowFromAppData: Boolean = false,
) {
    init {
        require(target.startsWith("/")) { "Bind mount target must be absolute: $target" }
    }
}

class ProotShellRunner(
    private val nativeLibraryDir: File,
    private val patcher: RootfsPatcher = RootfsPatcher(),
    /** 应用私有目录, 用来判定挂载源是否落在里面; 只有路径屏蔽需要 */
    private val appDataDir: File? = null,
) : WorkspaceShellRunner {
    /** PRoot 能按进程树阻断网络, 所以这里支持「允许联网」开关 */
    override val supportsNetworkIsolation: Boolean = true

    override fun execute(context: WorkspaceShellContext): WorkspaceCommandResult {
        unavailableReason(context)?.let { reason ->
            return WorkspaceCommandResult(
                exitCode = 127,
                stdout = "",
                stderr = reason,
            )
        }
        requirePathShield(context)
        val pidFile = File(context.linuxDir, "${EXEC_DIR.trimStart('/')}/${UUID.randomUUID()}.pid")
        pidFile.parentFile?.mkdirs()
        val process = processBuilder(context, buildCommand(context, TRACKED_SCRIPT, "$EXEC_DIR/${pidFile.name}"))
            .redirectErrorStream(false)
            .start()
        return try {
            // 超时或取消时直接结束, 不留宽限期: 调用方已经不再等这条命令
            process.readResult(context.timeoutMillis, context.stdin) { terminateProot(this, pidFile) }
        } finally {
            pidFile.delete()
        }
    }

    override fun startBackground(context: WorkspaceShellContext, id: String): WorkspaceBackgroundCommand {
        unavailableReason(context)?.let { error(it) }
        requirePathShield(context)
        // 日志放在 Rootfs 的 /tmp 下, 模型可以用 shell 直接 tail/grep; 应用启动时随 /tmp 一起清理
        val dir = File(context.linuxDir, BACKGROUND_DIR.trimStart('/')).apply { mkdirs() }
        val logFile = File(dir, "$id.log")
        val pidFile = File(dir, "$id.pid")
        val process = processBuilder(context, buildCommand(context, TRACKED_SCRIPT, "$BACKGROUND_DIR/$id.pid"))
            .redirectErrorStream(true)
            .redirectOutput(logFile)
            .redirectInput(File("/dev/null"))
            .start()
        return ProotBackgroundCommand(process, logFile, "$BACKGROUND_DIR/$id.log", pidFile)
    }

    private fun unavailableReason(context: WorkspaceShellContext): String? = when {
        !WorkspaceManager.isUsableRootfs(context.linuxDir) -> "Rootfs is not installed"
        !File(nativeLibraryDir, PROOT_EXEC).isFile ->
            "proot executable not found: ${File(nativeLibraryDir, PROOT_EXEC).absolutePath}"
        !File(nativeLibraryDir, PROOT_LOADER).isFile ->
            "proot loader not found: ${File(nativeLibraryDir, PROOT_LOADER).absolutePath}"
        // 关掉联网就要装过滤器; 启动器缺失时宁可拒绝执行, 也不能静默放行
        !context.security.allowNetwork && !launcherFile().isFile ->
            "Network isolation helper not found: ${launcherFile().absolutePath}. " +
                "Turn \"allow workspace network\" back on for this workspace."
        else -> null
    }

    private fun launcherFile(): File = File(nativeLibraryDir, WORKSPACE_EXEC)

    private fun requirePathShield(context: WorkspaceShellContext) {
        if (!context.security.pathShieldEnabled) return
        val appData = appDataDir ?: return
        WorkspacePathShield.requireMountsOutsideAppData(appData, context.bindMounts)
    }

    private fun processBuilder(context: WorkspaceShellContext, command: List<String>): ProcessBuilder {
        context.tempDir.mkdirs()
        // 关掉联网时不要把公网 DNS 写进 Rootfs: 过滤器已经拦掉 socket(), 这里再留一份
        // 1.1.1.1 只会让人以为网络还通。改成只指向本机, 并强制覆盖已有配置。
        patcher.patch(
            context.linuxDir,
            if (context.security.allowNetwork) {
                RootfsPatchOptions()
            } else {
                RootfsPatchOptions(nameservers = listOf(LOOPBACK_RESOLVER), replaceDns = true)
            },
        )
        return ProcessBuilder(command)
            .directory(context.filesDir)
            .apply {
                if (context.shellCompatibilityMode) {
                    environment()["PROOT_NO_SECCOMP"] = "1"
                } else {
                    environment().remove("PROOT_NO_SECCOMP")
                }
                environment()["PROOT_LOADER"] = File(nativeLibraryDir, PROOT_LOADER).absolutePath
                environment()["PROOT_TMP_DIR"] = context.tempDir.absolutePath
                environment()["TMPDIR"] = context.tempDir.absolutePath
            }
    }

    override fun terminalLaunch(context: WorkspaceTerminalContext): WorkspaceTerminalLaunch {
        requirePathShield(context)
        // 终端不经 unavailableReason, 这里单独兜住「关掉联网却没有启动器」
        if (!context.security.allowNetwork) {
            check(launcherFile().isFile) {
                "Network isolation helper not found: ${launcherFile().absolutePath}. " +
                    "Turn \"allow workspace network\" back on for this workspace."
            }
        }
        val shell = WorkspaceManager.rootfsShell(context.linuxDir)
        val args = launchPrefix(context.security)
        args += prootArgs(context.linuxDir, context.filesDir, WORKSPACE_DIR, context.bindMounts, context.security)
        args += ROOTFS_ENV
        args += listOf(
            "USER=root",
            "SHELL=$shell",
            shell,
        )

        val env = mutableListOf(
            "PROOT_LOADER=${File(nativeLibraryDir, PROOT_LOADER).absolutePath}",
            "PROOT_TMP_DIR=${context.tempDir.absolutePath}",
            "TMPDIR=${context.tempDir.absolutePath}",
        )
        if (context.shellCompatibilityMode) {
            env += "PROOT_NO_SECCOMP=1"
        }

        return WorkspaceTerminalLaunch(
            executable = executableFor(context.security),
            cwd = context.filesDir.absolutePath,
            args = args,
            env = env,
        )
    }

    /**
     * 关掉联网时先跑启动器, 由它装好 seccomp 过滤器再 exec proot。
     * 启动器用 execv 换掉自己, 所以 pid、`$PPID`、ptrace 关系都不变,
     * terminateProot 依赖的 TracerPid 也照旧。
     */
    private fun executableFor(security: WorkspaceSecurityOptions): String =
        if (security.allowNetwork) {
            File(nativeLibraryDir, PROOT_EXEC).absolutePath
        } else {
            launcherFile().absolutePath
        }

    private fun launchPrefix(security: WorkspaceSecurityOptions): MutableList<String> =
        if (security.allowNetwork) {
            mutableListOf()
        } else {
            mutableListOf(DENY_NETWORK_FLAG, File(nativeLibraryDir, PROOT_EXEC).absolutePath)
        }

    private fun requirePathShield(context: WorkspaceTerminalContext) {
        if (!context.security.pathShieldEnabled) return
        val appData = appDataDir ?: return
        WorkspacePathShield.requireMountsOutsideAppData(appData, context.bindMounts)
    }

    private fun buildCommand(
        context: WorkspaceShellContext,
        script: String,
        vararg extraArgs: String,
    ): List<String> {
        val command = mutableListOf<String>()
        if (!context.security.allowNetwork) {
            command += launcherFile().absolutePath
            command += DENY_NETWORK_FLAG
        }
        command += File(nativeLibraryDir, PROOT_EXEC).absolutePath
        command += prootArgs(context.linuxDir, context.filesDir, context.prootCwd(), context.bindMounts, context.security)
        command += ROOTFS_ENV
        command += listOf(
            // 非交互执行约定, 抑制各类 CLI 的交互行为 (确认提示/分页器/颜色转义)
            "CI=true",
            "NO_COLOR=1",
            "PAGER=cat",
            WorkspaceManager.rootfsShell(context.linuxDir),
            "-l",
            "-c",
            script,
            "rikkahub",
            context.prootCwd(),
            context.command,
        )
        command += extraArgs
        return command
    }

    /** PRoot 自身的参数: Rootfs、工作目录与挂载表, 命令执行和交互式终端共用 */
    private fun prootArgs(
        linuxDir: File,
        filesDir: File,
        cwd: String,
        bindMounts: List<WorkspaceBindMount>,
        security: WorkspaceSecurityOptions = WorkspaceSecurityOptions(),
    ): MutableList<String> {
        val args = mutableListOf(
            "--root-id",
            "--link2symlink",
            "--kill-on-exit",
            "-r",
            linuxDir.absolutePath,
            "-w",
            cwd,
            "-b",
            "${filesDir.absolutePath}:$WORKSPACE_DIR",
        )

        bindMounts.forEach { mount ->
            if (mount.source.exists()) {
                args += "-b"
                args += "${mount.source.absolutePath}:${mount.target.trimEnd('/')}"
            }
        }

        // 路径屏蔽时不再整体透传 /proc 与 /sys: /proc/<pid>/fd 是 PRoot 故意不翻译的路径,
        // 不 bind /proc 是消掉它的唯一彻底办法。默认关闭, 所以旧行为不变。
        WorkspacePathShield.kernelMountPaths(security.pathShieldEnabled).forEach { path ->
            args += "-b"
            args += path
        }
        return args
    }

    private fun WorkspaceShellContext.prootCwd(): String {
        val normalized = cwd.trim().trim('/')
        return if (normalized.isBlank()) {
            WORKSPACE_DIR
        } else {
            "$WORKSPACE_DIR/$normalized"
        }
    }

    private companion object {
        private const val PROOT_EXEC = "libproot_exec.so"
        private const val PROOT_LOADER = "libproot_loader.so"

        /** 装 seccomp 过滤器再 exec proot 的启动器, 见 src/main/cpp/workspace_exec.c */
        private const val WORKSPACE_EXEC = "libworkspace_exec.so"

        /** 传给启动器的开关; 没有它启动器直接拒绝执行, 免得有人当普通 proot 用 */
        private const val DENY_NETWORK_FLAG = "--deny-network"

        /** 关掉联网时写进 Rootfs 的 DNS: 只指向本机, 不留公网解析器 */
        private const val LOOPBACK_RESOLVER = "127.0.0.1"

        private val WORKSPACE_DIR = WorkspaceManager.ROOTFS_WORKSPACE_DIR

        // 命令通过位置参数传入, 避免任何转义; eval "$2" 对命令文本只求值一次, 等价于 bash -c "$cmd"
        private const val EXEC_SCRIPT = "cd -- \"\$1\" && eval \"\$2\""

        // 先把 shell 与 PRoot 的进程号写入 $3, 终止时据此给整组进程发信号, 见 terminateProot
        private const val TRACKED_SCRIPT = "echo \"\$\$ \$PPID\" > \"\$3\"; $EXEC_SCRIPT"

        /** Rootfs 内存放后台命令日志与进程号的目录 */
        private const val BACKGROUND_DIR = "/tmp/rikkahub/background"

        /** Rootfs 内存放前台命令进程号的目录 */
        private const val EXEC_DIR = "/tmp/rikkahub/exec"

        /** 清空宿主机环境变量后 Rootfs 内的基础环境 */
        private val ROOTFS_ENV = listOf(
            "/usr/bin/env",
            "-i",
            "HOME=${WorkspaceManager.ROOTFS_HOME_DIR}",
            "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "TERM=xterm-256color",
            "LANG=C.UTF-8",
            "LC_ALL=C.UTF-8",
        )
    }
}
