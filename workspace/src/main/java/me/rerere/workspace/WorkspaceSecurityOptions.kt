package me.rerere.workspace

/**
 * 单个本地工作区的安全配置。默认值保持旧工作区行为, 不影响 SSH 的连接与远端权限。
 *
 * 网络关闭由子进程继承的内核过滤器实施, 不是 DNS 或命令名黑名单。
 * 路径屏蔽只收窄 PRoot 的路径入口, 不把 PRoot 变成可运行恶意代码的安全沙箱。
 * 这两项都在启动时应用, 已有进程需要由用户停止并重新启动。
 */
data class WorkspaceSecurityOptions(
    val allowNetwork: Boolean = true,
    val pathShieldEnabled: Boolean = false,
)
