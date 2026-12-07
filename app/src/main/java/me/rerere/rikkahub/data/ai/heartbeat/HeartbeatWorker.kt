package me.rerere.rikkahub.data.ai.heartbeat

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.TimeUnit

private const val TAG = "HeartbeatWorker"
private const val WORK_NAME = "heartbeat-tick"

/**
 * 心跳的后台兜底。
 *
 * [HeartbeatScheduler] 原本只在进程里跑 `while (isActive) { tick(); delay(30s) }`。
 * 应用退到后台几十秒后会被系统放进 Cached Apps Freezer（或直接回收），内存里的协程随之
 * 冻结——跨夜的心跳与纯通知闹钟都不会按时触发。
 *
 * 这里的定位是**兜底，不是替代**：进程内循环仍在跑（前台时响应最及时），WorkManager 只在
 * 进程被冻结时把进程重新拉起来跑一轮。两者共用 [HeartbeatScheduler.tickNow]，内部按
 * `lastFiredAt` 判重并加了互斥锁，重复执行不会重复触发。
 *
 * 构造签名保持 `(Context, WorkerParameters)`：WorkManager 的默认反射工厂就能直接建它，
 * 不依赖 Koin 的 WorkerFactory 有没有挂上。依赖在 [doWork] 里用 `by inject()` 现取，
 * 那时 Koin 一定已经启动（Worker 只在进程起来之后才会跑）。
 *
 * 为什么是 15 分钟：`PeriodicWorkRequest` 的最小间隔是系统硬限制（`MIN_PERIODIC_INTERVAL_MILLIS`），
 * 更短的间隔会被静默抬到 15 分钟。要精确到分钟只能走 `AlarmManager` + `SCHEDULE_EXACT_ALARM`，
 * 那是另一种权限成本，不在这一处顺手引入。
 */
class HeartbeatWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params), KoinComponent {
    private val scheduler: HeartbeatScheduler by inject()

    override suspend fun doWork(): Result = runCatching {
        scheduler.tickNow()
        Result.success()
    }.getOrElse {
        // 不 retry：心跳是周期性任务，这一轮失败下一轮自然会再来，
        // 退避重试只会在同一分钟内反复撞同一个失败
        Log.w(TAG, "Heartbeat tick failed", it)
        Result.success()
    }

    companion object {
        /**
         * 登记兜底任务。`KEEP` 保证重复调用不会叠出多条；
         * 关掉所有助手心跳后这里仍然登记，由 `tick` 内部判断没有候选就什么都不做——
         * 反复注册/注销的收益不足以抵消它带来的时序复杂度。
         */
        fun schedule(context: Context) {
            runCatching {
                val request = PeriodicWorkRequestBuilder<HeartbeatWorker>(
                    MIN_INTERVAL_MINUTES,
                    TimeUnit.MINUTES,
                ).build()
                WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                    WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request,
                )
            }.onFailure {
                Log.w(TAG, "Cannot schedule the heartbeat worker", it)
            }
        }

        private const val MIN_INTERVAL_MINUTES = 15L
    }
}
