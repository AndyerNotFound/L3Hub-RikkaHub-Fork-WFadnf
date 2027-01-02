package me.rerere.rikkahub

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.Composer
import androidx.compose.runtime.tooling.ComposeStackTraceMode
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import me.rerere.common.android.Logging
import me.rerere.common.android.appTempFolder
import me.rerere.rikkahub.data.ai.MemoryConsolidationScheduler
import me.rerere.rikkahub.data.ai.heartbeat.HeartbeatScheduler
import me.rerere.rikkahub.data.ai.heartbeat.HeartbeatWorker
import me.rerere.rikkahub.data.chat.DraftStore
import me.rerere.rikkahub.data.datastore.LogPreferences
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.files.ChatDraftStore
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.files.ToolOutputStore
import me.rerere.rikkahub.data.files.cleanRetiredFeatures
import me.rerere.rikkahub.data.files.collectToolOutputGarbage
import me.rerere.rikkahub.data.remote.ModelsDevUpdater
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.data.skills.SkillManager
import me.rerere.rikkahub.data.sync.BackupManager
import me.rerere.rikkahub.data.sync.PendingDelta
import me.rerere.rikkahub.data.sync.PendingRestore
import me.rerere.rikkahub.data.sync.RestoreFailedException
import me.rerere.rikkahub.di.appModule
import me.rerere.rikkahub.di.dataSourceModule
import me.rerere.rikkahub.di.repositoryModule
import me.rerere.rikkahub.di.viewModelModule
import me.rerere.rikkahub.service.MediaCreationService
import me.rerere.rikkahub.service.WebServerService
import me.rerere.rikkahub.utils.AppLanguage
import me.rerere.rikkahub.utils.CrashHandler
import me.rerere.rikkahub.utils.DatabaseUtil
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.workspace.WorkspaceManager
import me.rerere.workspace.deleteRecursivelyNoFollow
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.androidx.workmanager.koin.workManagerFactory
import org.koin.core.context.startKoin

private const val TAG = "RikkaHubApp"

const val CHAT_COMPLETED_NOTIFICATION_CHANNEL_ID = "chat_completed"
const val CHAT_LIVE_UPDATE_NOTIFICATION_CHANNEL_ID = "chat_live_update"
const val WEB_SERVER_NOTIFICATION_CHANNEL_ID = "web_server"
const val MEDIA_CREATION_NOTIFICATION_CHANNEL_ID = "media_creation"
const val MEMORY_DREAM_NOTIFICATION_CHANNEL_ID = "memory_dream"
const val HEARTBEAT_NOTIFICATION_CHANNEL_ID = "heartbeat"

class RikkaHubApp : Application() {
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(AppLanguage.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        // 请求日志的开关和上限存在本地偏好里，网络层只认 Logging 里的内存值，起任何服务之前先灌进去
        applyRequestLogPreferences()

        // Restore files and settings before eager Koin singletons or workers can access them.
        // 没有待安装任务时不要进 runBlocking：正常启动占绝大多数，白等一次线程调度没意义。
        if (PendingRestore.hasPending(this)) {
            try {
                val restored = runBlocking(Dispatchers.IO) {
                    BackupManager.applyPendingRestore(this@RikkaHubApp, JsonInstant)
                }
                if (restored) {
                    Toast.makeText(this, R.string.backup_page_restore_success, Toast.LENGTH_LONG).show()
                }
            } catch (e: RestoreFailedException) {
                Log.e(TAG, "Backup restore rolled back", e)
                Toast.makeText(this, "备份恢复失败，已保留原数据，请重新导入备份。", Toast.LENGTH_LONG).show()
            }
        }

        // 增量同步的安装点在整份恢复之后：它代表更新的那一部分，失败只记日志，不拦启动
        if (PendingDelta.hasPending(this)) {
            try {
                runBlocking(Dispatchers.IO) {
                    PendingDelta.applyPending(this@RikkaHubApp, JsonInstant)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Delta sync failed", e)
            }
        }
        startKoin {
            androidLogger()
            androidContext(this@RikkaHubApp)
            workManagerFactory()
            modules(appModule, viewModelModule, dataSourceModule, repositoryModule)
        }
        this.createNotificationChannel()

        // set cursor window size to 32MB
        DatabaseUtil.setCursorWindowSize(32 * 1024 * 1024)

        // install crash handler
        CrashHandler.install(this)

        // delete temp files
        deleteTempFiles()

        // Reference-aware archive GC; legacy shell copies must not be blanket-deleted.
        cleanupToolOutputs()

        // cleanup workspace temp dirs (proot + rootfs /tmp)
        cleanupWorkspaceTempDirs()

        // check workspace integrity (mark workspaces with missing files as broken after backup restore)
        checkWorkspaceIntegrity()

        cleanupRetiredFeatures()

        // sync upload files to DB
        syncManagedFiles()

        // 清理回不去的新会话留下的输入草稿
        pruneChatDrafts()

        // Extract builtin skills from assets after install/update
        extractBuiltinSkills()

        // Load models.dev data for model capability matching, then refresh it in background
        updateModelsDev()

        // Start WebServer if enabled in settings
        startWebServerIfEnabled()

        // Resume media generations interrupted by the last process death
        resumeMediaCreations()
        resumeMemoryConsolidation()

        startHeartbeat()

        // 恢复 / 同步的残留目录在后台清，别放在启动路径上
        sweepSyncLeftovers()

        // Increment launch count
        incrementLaunchCount()

        // Composer.setDiagnosticStackTraceMode(ComposeStackTraceMode.Auto)
    }

    private fun resumeMediaCreations() {
        get<AppScope>().launch(Dispatchers.IO) {
            runCatching {
                get<MediaCreationService>().resumePending()
            }.onFailure {
                Log.e(TAG, "resumeMediaCreations failed", it)
            }
        }
    }

    private fun resumeMemoryConsolidation() {
        // 应用被切走后进程随时可能被冻结，等不到空闲计时结束，这时直接开始整理
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) get<MemoryConsolidationScheduler>().onAppHidden()
            }
        )
        get<AppScope>().launch(Dispatchers.IO) {
            runCatching {
                get<MemoryConsolidationScheduler>().resumePending()
            }.onFailure {
                Log.e(TAG, "resumeMemoryConsolidation failed", it)
            }
        }
    }

    private fun startHeartbeat() {
        get<AppScope>().launch(Dispatchers.IO) {
            runCatching {
                get<HeartbeatScheduler>().start()
            }.onFailure {
                Log.e(TAG, "startHeartbeat failed", it)
            }
            // 进程内循环管前台，WorkManager 管被冻结时的兜底；两者共用同一套判重
            runCatching {
                HeartbeatWorker.schedule(this@RikkaHubApp)
            }.onFailure {
                Log.e(TAG, "scheduleHeartbeatWorker failed", it)
            }
        }
    }

    /**
     * 清掉恢复 / 同步留下的残留目录。
     *
     * 原来是同步删在安装流程里，失败一次留下上 GB 的 failed-* 之后，每次冷启动都要在
     * Application.onCreate 里重删一遍。它与安装没有顺序依赖，挪到 Room 打开之后跑。
     */
    private fun sweepSyncLeftovers() {
        get<AppScope>().launch(Dispatchers.IO) {
            runCatching {
                PendingRestore.sweepLeftovers(this@RikkaHubApp)
                PendingDelta.sweepLeftovers(this@RikkaHubApp)
            }.onFailure {
                Log.w(TAG, "sweepSyncLeftovers failed", it)
            }
        }
    }

    private fun incrementLaunchCount() {
        get<AppScope>().launch {
            runCatching {
                val count = get<SettingsStore>().incrementLaunchCount()
                Log.i(TAG, "incrementLaunchCount: $count")
            }.onFailure {
                Log.e(TAG, "incrementLaunchCount failed", it)
            }
        }
    }

    private fun cleanupWorkspaceTempDirs() {
        get<AppScope>().launch(Dispatchers.IO) {
            runCatching {
                get<WorkspaceManager>().cleanupAllTempDirs()
            }.onFailure {
                Log.e(TAG, "cleanupWorkspaceTempDirs failed", it)
            }
        }
    }

    private fun checkWorkspaceIntegrity() {
        get<AppScope>().launch(Dispatchers.IO) {
            runCatching {
                get<WorkspaceRepository>().checkIntegrity()
            }.onFailure {
                Log.e(TAG, "checkWorkspaceIntegrity failed", it)
            }
        }
    }

    private fun deleteTempFiles() {
        get<AppScope>().launch(Dispatchers.IO) {
            val dir = appTempFolder
            if (dir.exists()) {
                dir.deleteRecursivelyNoFollow()
            }
        }
    }

    private fun cleanupRetiredFeatures() {
        get<AppScope>().launch(Dispatchers.IO) {
            runCatching {
                cleanRetiredFeatures(this@RikkaHubApp, get<SettingsStore>(), get<AppDatabase>())
            }.onFailure { Log.w(TAG, "Retired feature cleanup deferred; existing files retained", it) }
        }
    }

    private fun cleanupToolOutputs() {
        // Take the reference snapshot before UI sessions can start. Recent and live archives are retained.
        runBlocking(Dispatchers.IO) {
            runCatching {
                val store = get<ToolOutputStore>()
                val repository = get<ConversationRepository>()
                collectToolOutputGarbage(
                    store = store,
                    olderThan = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000,
                    draftReferences = { get<DraftStore>().referencedToolOutputs() },
                    // Covers all branches, without decoding or skipping malformed message rows.
                    hasPersistedReference = repository::hasFileReference,
                )
            }.onFailure { Log.w(TAG, "Tool output GC skipped; references could not be verified", it) }
        }
    }

    private fun pruneChatDrafts() {
        get<AppScope>().launch(Dispatchers.IO) {
            runCatching {
                val conversationRepo = get<ConversationRepository>()
                get<ChatDraftStore>().pruneUnsaved { conversationRepo.existsConversationById(it) }
            }.onFailure {
                Log.e(TAG, "pruneChatDrafts failed", it)
            }
        }
    }

    private fun extractBuiltinSkills() {
        get<AppScope>().launch(Dispatchers.IO) {
            get<SkillManager>().ensureBuiltinSkillsExtracted()
        }
    }

    private fun updateModelsDev() {
        get<AppScope>().launch {
            get<ModelsDevUpdater>().start()
        }
    }

    private fun syncManagedFiles() {
        get<AppScope>().launch(Dispatchers.IO) {
            runCatching {
                get<FilesManager>().syncFolder()
            }.onFailure {
                Log.e(TAG, "syncManagedFiles failed", it)
            }
        }
    }

    private fun startWebServerIfEnabled() {
        get<AppScope>().launch {
            runCatching {
                delay(500)
                val settings = get<SettingsStore>().awaitLoaded()
                // 只有用户自己打开过开关才会恢复，不会无条件起前台服务
                if (settings.webServerEnabled || settings.sshServerEnabled) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(
                            this@RikkaHubApp,
                            android.Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        Log.w(TAG, "startWebServerIfEnabled: notification permission not granted, skipping")
                        return@launch
                    }
                    val needsLocalNetwork = (settings.webServerEnabled && !settings.webServerLocalhostOnly) ||
                        (settings.sshServerEnabled && settings.sshServerAllowLan)
                    if (Build.VERSION.SDK_INT >= 37 &&
                        needsLocalNetwork &&
                        ContextCompat.checkSelfPermission(
                            this@RikkaHubApp,
                            android.Manifest.permission.ACCESS_LOCAL_NETWORK
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        Log.w(TAG, "startWebServerIfEnabled: local network permission not granted, skipping")
                        return@launch
                    }
                    val intent = Intent(this@RikkaHubApp, WebServerService::class.java).apply {
                        action = WebServerService.ACTION_START
                        putExtra(WebServerService.EXTRA_PORT, settings.webServerPort)
                        putExtra(WebServerService.EXTRA_LOCALHOST_ONLY, settings.webServerLocalhostOnly)
                        putExtra(WebServerService.EXTRA_WEB_ENABLED, settings.webServerEnabled)
                    }
                    startForegroundService(intent)
                }
            }.onFailure {
                Log.e(TAG, "startWebServerIfEnabled failed", it)
            }
        }
    }

    private fun applyRequestLogPreferences() {
        runCatching {
            val preferences = LogPreferences(this)
            Logging.setRequestLoggingEnabled(preferences.requestLoggingEnabled)
            Logging.setMaxLogBytes(preferences.maxBytes)
        }.onFailure {
            Log.e(TAG, "applyRequestLogPreferences failed", it)
        }
    }

    private fun createNotificationChannel() {
        val notificationManager = NotificationManagerCompat.from(this)
        val chatCompletedChannel = NotificationChannelCompat
            .Builder(
                CHAT_COMPLETED_NOTIFICATION_CHANNEL_ID,
                NotificationManagerCompat.IMPORTANCE_HIGH
            )
            .setName(getString(R.string.notification_channel_chat_completed))
            .setVibrationEnabled(true)
            .build()
        notificationManager.createNotificationChannel(chatCompletedChannel)

        val chatLiveUpdateChannel = NotificationChannelCompat
            .Builder(
                CHAT_LIVE_UPDATE_NOTIFICATION_CHANNEL_ID,
                NotificationManagerCompat.IMPORTANCE_LOW
            )
            .setName(getString(R.string.notification_channel_chat_live_update))
            .setVibrationEnabled(false)
            .build()
        notificationManager.createNotificationChannel(chatLiveUpdateChannel)

        val webServerChannel = NotificationChannelCompat
            .Builder(WEB_SERVER_NOTIFICATION_CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
            .setName(getString(R.string.notification_channel_web_server))
            .setVibrationEnabled(false)
            .setShowBadge(false)
            .build()
        notificationManager.createNotificationChannel(webServerChannel)

        val mediaCreationChannel = NotificationChannelCompat
            .Builder(MEDIA_CREATION_NOTIFICATION_CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_DEFAULT)
            .setName(getString(R.string.media_creation_title))
            .build()
        notificationManager.createNotificationChannel(mediaCreationChannel)

        val memoryDreamChannel = NotificationChannelCompat
            .Builder(MEMORY_DREAM_NOTIFICATION_CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
            .setName(getString(R.string.memory_dream_title))
            .setVibrationEnabled(false)
            .setShowBadge(false)
            .build()
        notificationManager.createNotificationChannel(memoryDreamChannel)

        val heartbeatChannel = NotificationChannelCompat
            .Builder(HEARTBEAT_NOTIFICATION_CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_DEFAULT)
            .setName(getString(R.string.notification_channel_heartbeat))
            .build()
        notificationManager.createNotificationChannel(heartbeatChannel)
    }

    override fun onTerminate() {
        super.onTerminate()
        get<AppScope>().cancel()
        stopService(Intent(this, WebServerService::class.java))
    }
}

class AppScope : CoroutineScope by CoroutineScope(
    SupervisorJob() +
        Dispatchers.Main +
        CoroutineName("AppScope") +
        CoroutineExceptionHandler { _, e ->
            Log.e(TAG, "AppScope exception", e)
        }
)
