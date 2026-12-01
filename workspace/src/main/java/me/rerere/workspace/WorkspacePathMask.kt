package me.rerere.workspace

/**
 * 把绑定工作区的文件区根目录对外表示为 `~/`。
 *
 * 这只改变提示词、界面和结构化工具结果里的路径。执行时仍使用真实根目录；工具参数里的
 * `~` / `~/...` 会在这里还原。文件正文不能走 [maskText]，否则读回来再写入会破坏内容。
 */
object WorkspacePathMask {
    const val ROOT = "~/"

    fun displayRoot(workspaceDir: String, enabled: Boolean): String {
        val root = WorkspacePaths.normalize(workspaceDir) ?: return workspaceDir
        return if (enabled) ROOT else root
    }

    /** 解析工具传入的真实绝对路径，或启用掩盖后的 `~` / `~/...` 别名。 */
    fun resolve(workspaceDir: String, raw: String, enabled: Boolean): String {
        val root = WorkspacePaths.normalize(workspaceDir)
            ?: throw IllegalArgumentException("Invalid workspace root: $workspaceDir")
        val cleaned = raw.replace('\\', '/').trim()
        require(cleaned.isNotEmpty()) { "path is required" }
        require(!cleaned.contains('\u0000')) { "path contains an invalid character" }
        if (enabled) {
            if (cleaned == "~" || cleaned == "~/") return root
            if (cleaned.startsWith("~/")) {
                return WorkspacePaths.join(root, cleaned.substring(2))
                    ?: throw IllegalArgumentException("path escapes the workspace root: $raw")
            }
        }
        return WorkspacePaths.normalize(cleaned)
            ?: throw IllegalArgumentException("path must be an absolute path inside Rootfs: $raw")
    }

    /** 根目录本身显示为 `~/`，子路径显示为 `~/...`；根目录之外的路径原样保留。 */
    fun displayPath(workspaceDir: String, path: String, enabled: Boolean): String {
        if (!enabled) return path
        val root = WorkspacePaths.normalize(workspaceDir) ?: return path
        val normalized = WorkspacePaths.normalize(path) ?: return maskText(workspaceDir, path, enabled)
        val relative = WorkspacePaths.relativeTo(root, normalized) ?: return path
        return if (relative.isEmpty()) ROOT else ROOT + relative
    }

    /**
     * 遮盖命令输出等自由文本里的真实根路径，不按普通字符串粗暴替换相似目录名。
     * 根为 `/` 时不做自由文本替换：把每个斜杠都换成 `~` 会破坏输出；结构化路径仍由
     * [displayPath] 正常处理。
     */
    fun maskText(workspaceDir: String, text: String, enabled: Boolean): String {
        if (!enabled || text.isEmpty()) return text
        val root = WorkspacePaths.normalize(workspaceDir) ?: return text
        if (root == "/") return text

        // 有子路径时只替换根那一段，保留原来的 '/': /root/a -> ~/a。
        val withChildren = Regex(Regex.escape(root) + "(?=/)").replace(text, "~")
        // 根目录单独出现时补成 '~/'; 下一段是路径字符则不匹配，避免误伤 /root-old。
        return Regex(Regex.escape(root) + "(?=$|[^\\p{L}\\p{N}._/\\-])")
            .replace(withChildren, ROOT)
    }
}
