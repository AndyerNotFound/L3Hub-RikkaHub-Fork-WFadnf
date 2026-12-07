package me.rerere.rikkahub.ssh

import android.content.Context
import android.util.Log
import org.apache.sshd.common.util.OsUtils
import org.apache.sshd.common.util.io.PathUtils
import java.io.File

private const val TAG = "SshAndroidEnvironment"

/**
 * 把 sshd 在 Android 上缺的那几个环境兜住。
 *
 * 这几件事都必须在 [org.apache.sshd.server.SshServer.setUpDefaultServer] **之前**做完：默认组件在
 * 构造时就会解析 `user.home` 与 `user.dir`，而 Android 上这两个系统属性都不存在。晚做的结果是
 * 初始化阶段就抛路径异常，用户只看到一句「启动失败」。
 *
 * 幂等：sshd 的 resolver 是进程级静态字段，重复设置没有副作用，但没必要每次都走一遍。
 */
internal object SshAndroidEnvironment {
    @Volatile
    private var applied = false

    fun ensure(context: Context) {
        if (applied) return
        synchronized(this) {
            if (applied) return
            val home = context.filesDir.absolutePath
            runCatching {
                // 别信自动探测：它在部分 ROM 上会判成 false，之后 ExceptionUtils 去加载
                // javax.management 就 NoClassDefFoundError
                OsUtils.setAndroid(true)
                OsUtils.setCurrentWorkingDirectoryResolver { File(home).toPath() }
                PathUtils.setUserHomeFolderResolver { File(home).toPath() }
                // 有些反射路径仍直接读系统属性，补上作为兜底；设不上也不影响上面两个 resolver
                System.setProperty("user.home", home)
                System.setProperty("user.dir", home)
            }.onFailure { Log.w(TAG, "Failed to apply the Android sshd environment", it) }
            applied = true
        }
    }
}
