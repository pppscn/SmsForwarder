package cn.ppps.forwarder.utils

import android.app.job.JobScheduler
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.WorkManager
import com.gyf.cactus.service.CactusJobService
import com.gyf.cactus.service.LocalService
import com.gyf.cactus.service.RemoteService
import com.gyf.cactus.workmanager.CactusWorker

/**
 * 彻底停止 Cactus
 *
 * Cactus 启用后会注册周期性 WorkManager 任务（15分钟）和重启后仍有效的 JobScheduler 任务，
 * 仅把开关设为 false 并不会取消它们，Cactus 会用上次保存的配置（含无声音乐）自行复活。
 */
object CactusCleaner {

    private const val TAG = "CactusCleaner"

    //与 Cactus 内部常量 CACTUS_FLAG_STOP 一致（库内为 internal，无法直接引用）
    private const val ACTION_STOP_PREFIX = "com.gyf.cactus.flag.stop"

    fun stop(context: Context) {
        val appContext = context.applicationContext

        //先取消会拉起 Cactus 的定时任务
        runStep("cancel worker") {
            WorkManager.getInstance(appContext).cancelUniqueWork(CactusWorker::class.java.name)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            runStep("cancel job") {
                val scheduler = appContext.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
                scheduler.allPendingJobs
                    .filter { it.service.className == CactusJobService::class.java.name }
                    .forEach { scheduler.cancel(it.id) }
            }
        }

        //通知两个进程内的 Cactus 服务停止，避免它们互相拉起
        runStep("send stop broadcast") {
            appContext.sendBroadcast(Intent("$ACTION_STOP_PREFIX.${appContext.packageName}").setPackage(appContext.packageName))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            runStep("stop job service") { appContext.stopService(Intent(appContext, CactusJobService::class.java)) }
        }
        runStep("stop remote service") { appContext.stopService(Intent(appContext, RemoteService::class.java)) }
        runStep("stop local service") { appContext.stopService(Intent(appContext, LocalService::class.java)) }
    }

    private fun runStep(name: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            Log.e(TAG, "$name failed: ${e.message}")
        }
    }
}
