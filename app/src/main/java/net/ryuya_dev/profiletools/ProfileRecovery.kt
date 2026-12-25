package net.ryuya_dev.profiletools

import android.app.job.JobParameters
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.Executors

class ProfileBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext as ProfileToolsApp
        val pending = goAsync()
        registrations.execute {
            try {
                if (!app.profiles.scheduleRecovery()) Log.w("ProfileTools", "復旧ジョブを登録できません")
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val registrations = Executors.newSingleThreadExecutor()
    }
}

class ProfileRecoveryJob : JobService() {
    private class Run(val params: JobParameters) {
        val cancellation = CommandCancellation()
        @Volatile var retry = true
    }

    private var current: Run? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as ProfileToolsApp
        val active = Run(params)
        current = active
        ProfileState.commands.execute {
            if (active.cancellation.isStopped) return@execute
            active.retry = runCatching {
                val profiles = app.profiles
                if (!profiles.hasRequestedProfiles()) false else {
                    val result = profiles.readState(true, SystemClock.elapsedRealtime() + 12_000L, active.cancellation)
                    result.shouldRetry && profiles.hasRequestedProfiles()
                }
            }.getOrDefault(true)
            // 完了と停止は同じメインスレッドで直列化する。
            mainExecutor.execute {
                if (current === active) {
                    current = null
                    jobFinished(params, active.retry)
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        val active = current?.takeIf { it.params.jobId == params.jobId } ?: return false
        current = null
        active.cancellation.stop()
        return active.retry
    }
}
