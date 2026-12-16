package com.zangu.ledger.data.notify

import android.app.job.JobParameters
import android.app.job.JobService
import com.zangu.ledger.App
import kotlinx.coroutines.*

/** 系统按电量和休眠状态调度。停止时取消后续请求，交给下次周期继续。 */
class ReminderJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val scheduler = App.instance.scheduler
        if (params.jobId != PeriodicCheck.JOB_ID || !scheduler.canCheck()) return false
        running?.cancel()
        running = scope.launch {
            try {
                scheduler.checkBackground()
            } finally {
                if (isActive) jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        running = null
        return false
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
