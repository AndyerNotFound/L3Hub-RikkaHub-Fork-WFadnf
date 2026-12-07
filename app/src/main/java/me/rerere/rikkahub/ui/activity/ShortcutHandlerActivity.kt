package me.rerere.rikkahub.ui.activity

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import me.rerere.rikkahub.BuildConfig
import me.rerere.rikkahub.RouteActivity
import me.rerere.rikkahub.data.datastore.AppLockStateStore
import java.io.File

/**
 * 桌面快捷方式里的「拍照」入口。
 *
 * 这个 activity 是 `exported="true"` 的，任何应用都能用 `rikkahub://shortcut` 把它拉起来。
 * 应用锁原来只拦 RouteActivity，锁屏状态下这条路径照样能拍照落盘——所以这里自己判一次锁。
 *
 * 判锁只读 [AppLockStateStore]，不去读设置：`appLockEnabled` 与超时都要等 DataStore 读完，
 * 主线程同步等它有 ANR 风险；而离开前台时 deadline 已经落盘，冷启动时这份状态是准的。
 * 剩下的缺口是「刚启用应用锁且从未离开前台」，此时两个标记都为空——那条路要求用户自己从桌面
 * 点快捷方式，拍到的照片也只落在本应用 cache 里，不经过任何导出。
 */
class ShortcutHandlerActivity : ComponentActivity() {
    private var photoURI: Uri? = null

    private val appLockState by lazy { AppLockStateStore(this) }

    private val requestPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            if (isGranted) {
                launchCamera()
            } else {
                finish()
            }
        }

    private val takePictureLauncher =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
            if (success) {
                photoURI?.let {
                    val intent = Intent(this, RouteActivity::class.java).apply {
                        action = Intent.ACTION_SEND
                        putExtra(Intent.EXTRA_STREAM, it.toString())
                    }
                    startActivity(intent)
                }
            }
            finish()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 锁着就直接结束，连相机权限都不去要：弹窗本身也会泄露这台机器上装着什么
        if (appLockState.shouldLock()) {
            finish()
            return
        }
        requestPermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    private fun launchCamera() {
        val imageFile = File(cacheDir, "shortcut_camera_image.jpg")
        photoURI = FileProvider.getUriForFile(this, "${BuildConfig.APPLICATION_ID}.fileprovider", imageFile)
        photoURI?.let {
            takePictureLauncher.launch(it)
        } ?: finish()
    }
}
