package net.ryuya_dev.profiletools

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal class ProfileState internal constructor(
    private val prefs: SharedPreferences,
    private val cancelRecoveryJob: () -> Unit,
    private val scheduleRecoveryJob: () -> Unit,
    private val setOemOverride: (Boolean) -> Boolean,
    private val runRoot: (action: String, deadlineMs: Long) -> Result,
) {
    constructor(app: ProfileToolsApp) : this(
        prefs = app.getSharedPreferences("requested_profiles", Context.MODE_PRIVATE),
        cancelRecoveryJob = { app.getSystemService(JobScheduler::class.java).cancel(RECOVERY_JOB_ID) },
        scheduleRecoveryJob = { enqueueRecovery(app) },
        setOemOverride = app::setOemOverride,
        runRoot = { action, deadlineMs -> executeRoot(app, action, deadlineMs) },
    )

    private val keys = listOf("work", "private", "regular")

    data class Result(val fields: Map<String, String>, val error: String? = null)

    fun execute(action: String, deadlineMs: Long): Result {
        if (action == "status") return readState(restoreAllowed = false, deadlineMs)
        if (action == "resume") return readState(restoreAllowed = true, deadlineMs)
        val key = action.substringBefore('_')
        require(key in keys && action in listOf("${key}_enable", "${key}_restore"))
        val enable = action.endsWith("_enable")
        val result = runRoot(action, deadlineMs)
        if (result.error != null) {
            val latest = runRoot("status", deadlineMs)
            return Result(latest.fields, result.error)
        }

        // 復元に失敗しても次回起動時に再適用できるよう、成功後にだけ要求を更新する。
        save(key, enable)
        if (key == "private") {
            if (!enable) {
                setOemOverride(false)
            } else if (result.fields["private_oem"] == "false" && setOemOverride(true)) {
                return readState(restoreAllowed = false, deadlineMs)
            }
        }
        return result
    }

    fun readState(restoreAllowed: Boolean, deadlineMs: Long): Result {
        var result = runRoot("status", deadlineMs)
        if (!restoreAllowed || result.error != null) return result
        for (key in keys.filter { prefs.getBoolean(it, false) }) {
            val fields = result.fields
            val needsApply = fields[key] == "true" ||
                (key in listOf("private", "regular") && (fields["max"]?.toIntOrNull() ?: 0) < 2) ||
                (key == "regular" && (fields["switchable"] != "true" || fields["switch"] != "1"))
            if (needsApply) {
                val applied = runRoot("${key}_enable", deadlineMs)
                if (applied.error != null) return Result(fields, applied.error)
                result = applied
            }
            if (key == "private" && fields["private_oem"] == "false") {
                setOemOverride(true)
            }
        }
        return result
    }

    fun wantsPrivate() = prefs.getBoolean("private", false)

    fun hasRequestedProfiles() = keys.any { prefs.getBoolean(it, false) }

    private fun save(key: String, allowed: Boolean) {
        prefs.edit().putBoolean(key, allowed).commit()
        if (!hasRequestedProfiles()) cancelRecoveryJob()
    }

    fun scheduleRecovery() {
        if (!hasRequestedProfiles()) return
        scheduleRecoveryJob()
    }

    companion object {
        const val RECOVERY_JOB_ID = 1
        val commands = Executors.newSingleThreadExecutor()

        private fun enqueueRecovery(app: ProfileToolsApp) {
            val scheduler = app.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(RECOVERY_JOB_ID) != null) return
            scheduler.schedule(
                JobInfo.Builder(RECOVERY_JOB_ID, ComponentName(app, ProfileRecoveryJob::class.java))
                    .setMinimumLatency(2_000L)
                    .setBackoffCriteria(30_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                    .build()
            )
        }

        private fun executeRoot(app: ProfileToolsApp, action: String, deadlineMs: Long): Result {
            val timeLeft = deadlineMs - android.os.SystemClock.elapsedRealtime()
            if (timeLeft <= 0) return Result(emptyMap(), "timeout")
            val directory = File(app.filesDir, "restore").absolutePath
            val quotedDirectory = "'" + directory.replace("'", "'\\''") + "'"
            val temp = File.createTempFile("profile-result-", ".txt", app.cacheDir)
            return try {
                val script = app.assets.open("profiles.sh").use { it.readBytes() }
                val process = ProcessBuilder("su", "-c", "/system/bin/sh -s -- $action $quotedDirectory")
                    .redirectErrorStream(true).redirectOutput(temp).start()
                try {
                    process.outputStream.use { it.write(script) }
                    if (!process.waitFor(timeLeft, TimeUnit.MILLISECONDS)) return Result(emptyMap(), "timeout")
                    val output = temp.readLines().mapNotNull { line ->
                        val split = line.indexOf('=')
                        if (split < 0) null else line.substring(0, split) to line.substring(split + 1)
                    }.toMap()
                    val error = if (process.exitValue() == 0) null else output["ERROR"] ?: "command"
                    Result(output, error)
                } finally {
                    if (process.isAlive) process.destroyForcibly()
                }
            } catch (_: java.io.IOException) {
                Result(emptyMap(), "root")
            } finally {
                temp.delete()
            }
        }
    }
}
