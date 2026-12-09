package me.rerere.workspace

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

interface WorkspaceShellRunner {
    /** 能否在执行层拒绝网络; 宿主与远程后端做不到, 必须为 false */
    val supportsNetworkIsolation: Boolean get() = false

    fun execute(context: WorkspaceShellContext): WorkspaceCommandResult

    /** 在后台启动命令并立即返回, [id] 用来命名日志文件; [WorkspaceShellContext.timeoutMillis] 不起作用 */
    fun startBackground(context: WorkspaceShellContext, id: String): WorkspaceBackgroundCommand =
        throw UnsupportedOperationException("Background commands are not supported by this shell")

    /** 交互式终端的启动参数, 不支持交互式终端时返回 null */
    fun terminalLaunch(context: WorkspaceTerminalContext): WorkspaceTerminalLaunch? = null
}

data class WorkspaceTerminalContext(
    val filesDir: File,
    val linuxDir: File,
    val tempDir: File,
    val bindMounts: List<WorkspaceBindMount> = emptyList(),
    val shellCompatibilityMode: Boolean = false,
    val security: WorkspaceSecurityOptions = WorkspaceSecurityOptions(),
)

/** 交给终端模拟器拉起的本地进程 */
data class WorkspaceTerminalLaunch(
    val executable: String,
    val cwd: String,
    val args: List<String>,
    val env: List<String>,
)

data class WorkspaceShellContext(
    val root: String,
    val command: String,
    val cwd: String,
    val filesDir: File,
    val linuxDir: File,
    val tempDir: File,
    val workingDir: File,
    val timeoutMillis: Long,
    val stdin: ByteArray? = null,
    val bindMounts: List<WorkspaceBindMount> = emptyList(),
    val shellCompatibilityMode: Boolean = false,
    val security: WorkspaceSecurityOptions = WorkspaceSecurityOptions(),
)

class HostShellRunner : WorkspaceShellRunner {
    override fun execute(context: WorkspaceShellContext): WorkspaceCommandResult {
        // 宿主 shell 没有可用的进程树网络隔离; 开关关掉时宁可拒绝, 也不能静默放行
        if (!context.security.allowNetwork) {
            return WorkspaceCommandResult(
                exitCode = 127,
                stdout = "",
                stderr = "Network isolation is not supported by this shell",
            )
        }
        val process = ProcessBuilder(defaultShell(), "-c", context.command)
            .directory(context.workingDir)
            .redirectErrorStream(false)
            .start()
        return process.readResult(context.timeoutMillis, context.stdin)
    }

    private fun defaultShell(): String =
        if (File("/system/bin/sh").exists()) "/system/bin/sh" else "/bin/sh"
}

// 单个流保留的最大字符数, 防止命令疯狂输出导致 OOM 或撑爆 LLM 上下文
const val MAX_OUTPUT_CHARS = 128 * 1024

/**
 * proot 在宿主不允許 bind `/dev/full` 時, 每條命令都會往 stderr 寫這一行。
 *
 * 它跟命令本身無關, 卻讓模型每次都要判斷一次「這是不是出錯了」, 也是 `workspace_git` 把
 * stderr 拼進 porcelain 記錄的燃料。只認這一個前綴, 不做寬鬆的正則清洗。
 */
private const val PROOT_BINDING_WARNING_PREFIX =
    "proot warning: can't sanitize binding \"/dev/full\""

/** 去掉已知的 proot 綁定警告行; 其餘 stderr 原樣保留。 */
internal fun String.withoutProotBindingWarning(): String {
    if (!contains(PROOT_BINDING_WARNING_PREFIX)) return this
    var removed = false
    val kept = lineSequence()
        .filterNot { line ->
            line.trim().startsWith(PROOT_BINDING_WARNING_PREFIX).also { drop -> removed = removed || drop }
        }
        .toList()
    return if (removed) kept.joinToString("\n") else this
}

// 进程退出后等采集线程读完管道的时间。父进程退出但管道还被孙进程持有时读不到 EOF,
// 这里不能无限等; 但也不能等不到就当读完了——没读完时把 truncated 置上, 让调用方知道
// 这份输出可能是不完整的。
private const val OUTPUT_DRAIN_TIMEOUT_MS = 5_000L

// 超时被强杀时孙进程可能还攥着管道, 这时只短暂收一下残留输出, 不为它多等
private const val KILLED_DRAIN_TIMEOUT_MS = 500L

/** 等待命令结束并收集输出; 超时或线程被中断时用 [terminate] 结束进程 */
fun Process.readResult(
    timeoutMillis: Long,
    stdin: ByteArray? = null,
    terminate: Process.() -> Unit = { destroyForcibly() },
): WorkspaceCommandResult {
    val stdout = StreamCollector(inputStream)
    val stderr = StreamCollector(errorStream)
    val stdinWriter = stdin?.let { bytes -> StreamWriter(outputStream, bytes) }
    if (stdinWriter == null) {
        // 没有 stdin 输入时立即关闭管道, 让子进程读到 EOF;
        // 否则 cat/gh/kubectl 等按 isatty 判断的工具会把这根永不写入的管道当成待输入流而永久阻塞
        try {
            outputStream.close()
        } catch (_: IOException) {
            // 子进程已提前退出导致管道关闭, 忽略
        }
    }
    try {
        val finished = waitFor(timeoutMillis, TimeUnit.MILLISECONDS)
        if (!finished) {
            terminate()
        }
        stdinWriter?.join(1_000)
        // 两个流共用一个总预算: 分别各等 5s 的话, 孙进程攥着管道时每条命令要多花 10s
        val drainMillis = if (finished) OUTPUT_DRAIN_TIMEOUT_MS else KILLED_DRAIN_TIMEOUT_MS
        val deadline = System.nanoTime() + drainMillis * 1_000_000
        fun remainingMs(): Long = ((deadline - System.nanoTime()) / 1_000_000).coerceAtLeast(0)
        val stdoutDrained = stdout.awaitEnd(remainingMs())
        val stderrDrained = stderr.awaitEnd(remainingMs())
        return WorkspaceCommandResult(
            exitCode = if (finished) exitValue() else -1,
            stdout = stdout.text(),
            stderr = stderr.text().withoutProotBindingWarning(),
            timedOut = !finished,
            truncated = stdout.truncated || stderr.truncated || !stdoutDrained || !stderrDrained,
        )
    } catch (e: InterruptedException) {
        // 调用方线程被中断（如协程取消时的 runInterruptible），杀掉进程避免命令继续执行
        terminate()
        // 进程被杀后 stdout/stderr 会关闭, 这里 join 回收两个采集线程, 避免每次取消泄漏一对线程
        stdinWriter?.join(1_000)
        stdout.join(1_000)
        stderr.join(1_000)
        throw e
    }
}

internal class StreamWriter(
    private val stream: java.io.OutputStream,
    private val bytes: ByteArray,
) {
    private val thread = Thread {
        try {
            stream.use { output ->
                output.write(bytes)
                output.flush()
            }
        } catch (_: IOException) {
            // 子进程提前退出或被强杀时 stdin 可能关闭, 忽略即可, 退出状态会由进程本身返回
        }
    }.apply {
        isDaemon = true
        start()
    }

    fun join(millis: Long) = thread.join(millis)
}

internal class StreamCollector(
    stream: InputStream,
    private val maxChars: Int = MAX_OUTPUT_CHARS,
) {
    private val builder = StringBuilder()

    @Volatile
    var truncated = false
        private set

    private val thread = Thread {
        try {
            stream.bufferedReader().use { reader ->
                val buffer = CharArray(4096)
                while (true) {
                    val read = reader.read(buffer)
                    if (read < 0) break
                    // 超出上限后继续读到 EOF 并丢弃，否则管道写满会阻塞子进程导致其无法退出
                    synchronized(builder) {
                        val remaining = maxChars - builder.length
                        if (remaining > 0) {
                            builder.append(buffer, 0, minOf(read, remaining))
                        }
                        if (read > remaining) {
                            truncated = true
                        }
                    }
                }
            }
        } catch (_: IOException) {
            // 进程被强杀（超时/取消）时流会被关闭，阻塞中的 read 会抛 InterruptedIOException 等，
            // 保留已读取的内容即可；不能让异常逃逸，否则会触发线程默认异常处理导致应用崩溃
        }
    }.apply {
        // 设为 daemon: 即使 proot grandchild 残留 fd 导致 read() 永久阻塞, 也不会阻止 JVM 退出
        isDaemon = true
        start()
    }

    fun join(millis: Long) = thread.join(millis)

    fun text(): String = synchronized(builder) { builder.toString() }

    /** 等采集线程结束; 返回 false 表示超时, 输出可能还没读完 */
    fun awaitEnd(millis: Long): Boolean {
        thread.join(millis)
        return !thread.isAlive
    }
}

/** POSIX shell 单引号转义 */
internal fun String.shellQuote(): String =
    "'" + replace("'", "'\"'\"'") + "'"
