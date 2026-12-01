package me.rerere.workspace

import java.io.File

/**
 * 路径屏蔽: 收窄 PRoot 能看到的应用私有目录入口。
 *
 * 只做两件能说清楚的事, 不假装是系统沙箱:
 * 1. 工作区的每个挂载源都不许落在应用私有目录里 —— 除非它显式标了
 *    [WorkspaceBindMount.allowFromAppData] (技能、内置技能、工具输出、上传这四个
 *    本来就要给工作区用的目录)。用户自己挂的共享存储也走这条检查。
 * 2. 内核伪文件系统只留最小集合: `/proc` 与 `/sys` 不再整体透传, `/dev` 只给
 *    终端和随机数需要的节点。`/proc/<pid>/fd` 是 PRoot 故意不翻译的路径,
 *    不 bind `/proc` 是消掉它的唯一彻底办法。
 *
 * 关掉这个开关就是旧行为, 什么都不改; 已有的路径越界与软链逃逸校验不在这里,
 * 也不会被这个开关关掉。
 */
object WorkspacePathShield {

    /** `/dev` 下终端与常见工具真正需要的节点; 目录项存在才绑定 */
    val DEVICE_NODES = listOf(
        "/dev/null",
        "/dev/zero",
        "/dev/full",
        "/dev/random",
        "/dev/urandom",
        "/dev/tty",
        "/dev/ptmx",
        "/dev/pts",
        "/dev/shm",
    )

    /** 屏蔽时仍然透传的内核目录 (整体 bind 的 `/proc` `/sys` 不在此列) */
    val KERNEL_DIRS = listOf("/dev")

    /**
     * 检查挂载表; 有源目录落在 [appDataDir] 里且没有显式放行时抛
     * [WorkspacePathShieldException], 而不是悄悄跳过 —— 静默跳过会让
     * 用户以为目录还在, 实际读到的却是 Rootfs 里的空挂载点。
     */
    fun requireMountsOutsideAppData(
        appDataDir: File,
        mounts: List<WorkspaceBindMount>,
    ) {
        val appData = HostPaths.canonical(appDataDir) ?: return
        val offenders = mounts.filter { mount ->
            if (mount.allowFromAppData) return@filter false
            val source = HostPaths.canonical(mount.source) ?: return@filter false
            HostPaths.relativeToCanonical(appData, source) != null
        }
        if (offenders.isNotEmpty()) {
            throw WorkspacePathShieldException(offenders.map { it.target })
        }
    }

    /** 实际要透传的内核路径: 屏蔽时 `/dev` 逐节点给, 其余目录整体给 */
    fun kernelMountPaths(shielded: Boolean, exists: (String) -> Boolean = { File(it).exists() }): List<String> {
        if (!shielded) return WorkspaceManager.KERNEL_FS_MOUNTS.filter(exists)
        return KERNEL_DIRS.flatMap { dir ->
            if (!exists(dir)) emptyList() else DEVICE_NODES.filter(exists)
        }
    }

    /**
     * 按绝对路径读文件时的检查: 落点不许在应用私有目录里。
     *
     * [allowedRoots] 是这一层有意放行的落点 —— 工作区自己的目录, 以及标了
     * [WorkspaceBindMount.allowFromAppData] 的共享挂载。其余私有目录一律拒绝,
     * 因为文件工具按路径直接读宿主机文件, 不经过 PRoot 的路径翻译。
     */
    fun requireOutsideAppData(
        appDataDir: File,
        file: File,
        allowedRoots: List<File>,
        path: String,
    ) {
        val appData = HostPaths.canonical(appDataDir) ?: return
        val target = HostPaths.canonical(file) ?: return
        if (HostPaths.relativeToCanonical(appData, target) == null) return
        val allowed = allowedRoots.any { root ->
            val canonical = HostPaths.canonical(root) ?: return@any false
            HostPaths.relativeToCanonical(canonical, target) != null
        }
        if (allowed) return
        throw WorkspacePathShieldException(listOf(path))
    }
}

/** 路径屏蔽拦下的路径入口: 挂载源, 或按绝对路径读到的应用私有目录 */
class WorkspacePathShieldException(
    val targets: List<String>,
) : IllegalArgumentException(
    "The path shield blocked these entries into the app's private data: " +
        targets.joinToString() + ". Remove them in the workspace settings, or turn the path shield off."
)
