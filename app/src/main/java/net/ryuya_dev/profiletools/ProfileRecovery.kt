package net.ryuya_dev.profiletools

import android.app.job.JobParameters
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean

class ProfileBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            (context.applicationContext as ProfileToolsApp).profiles.scheduleRecovery()
        }
    }
}

class ProfileRecoveryJob : JobService() {
    private var current: AtomicBoolean? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val profiles = (application as ProfileToolsApp).profiles
        if (!profiles.hasRequestedProfiles()) return false
        val active = AtomicBoolean(true)
        current = active
        ProfileState.commands.execute {
            if (!active.get()) return@execute
            val retry = runCatching {
                profiles.readState(true, SystemClock.elapsedRealtime() + 12_000L).error != null
            }.getOrDefault(true)
            if (active.getAndSet(false)) jobFinished(params, retry && profiles.hasRequestedProfiles())
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        current?.set(false)
        return (application as ProfileToolsApp).profiles.hasRequestedProfiles()
    }
}
