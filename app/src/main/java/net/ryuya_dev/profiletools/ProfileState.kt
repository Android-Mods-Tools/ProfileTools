package net.ryuya_dev.profiletools

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.content.SharedPreferences
import java.util.concurrent.Executors

internal class ProfileState internal constructor(
    private val prefs: SharedPreferences,
    private val cancelRecoveryJob: () -> Unit,
    private val scheduleRecoveryJob: () -> Boolean,
    private val setOemOverride: (Boolean) -> Boolean,
    private val needsOemOverride: () -> Boolean = { false },
    private val privateSpaceSupported: () -> Boolean = { true },
    private val runRoot: (String, Long, CommandCancellation) -> Result,
) {
    constructor(app: ProfileToolsApp) : this(
        prefs = app.getSharedPreferences("requested_profiles", Context.MODE_PRIVATE),
        cancelRecoveryJob = { app.getSystemService(JobScheduler::class.java).cancel(RECOVERY_JOB_ID) },
        scheduleRecoveryJob = { enqueueRecovery(app) },
        setOemOverride = app::setOemOverride,
        needsOemOverride = { app.oemResourceId != 0 },
        privateSpaceSupported = { !Build.MANUFACTURER.equals("samsung", ignoreCase = true) },
        runRoot = { action, deadline, cancellation -> RootCommand.execute(app, action, deadline, cancellation) },
    )

    data class Result(
        val fields: Map<String, String>,
        val error: String? = null,
        val sectionErrors: Map<String, String> = emptyMap(),
        val reportError: String? = null,
        val scheduleFailed: Boolean = false,
    ) {
        val shouldRetry: Boolean get() = error in transientErrors || reportError in transientErrors ||
            sectionErrors.values.any { it in transientErrors }
    }

    // commit が失敗してもメモリ上の値は変わり得る。次の処理前に必ず再保存する。
    private val pendingSaves = mutableMapOf<String, Boolean>()

    private fun command(action: String, deadlineMs: Long, cancellation: CommandCancellation): Result {
        if (cancellation.isStopped) return Result(emptyMap(), "cancelled")
        val result = runRoot(action, deadlineMs, cancellation)
        if (result.error != null || result.reportError != null) return result
        if (!RootCommand.validReport(result.fields)) {
            return if (action == "status") Result(emptyMap(), "unreadable")
                else Result(emptyMap(), reportError = "unreadable")
        }
        return result
    }

    private fun Result.withRequests(): Result {
        if (fields.isEmpty()) return this
        return copy(fields = fields + keys.associate { "${it}_requested" to prefs.getBoolean(it, false).toString() })
    }

    fun execute(action: String, deadlineMs: Long): Result {
        if (action == "status" || action == "resume") return readState(action == "resume", deadlineMs)
        val key = action.substringBefore('_')
        require(key in keys && action in listOf("${key}_enable", "${key}_restore"))
        require(key != "private" || privateSpaceSupported())
        val enable = action.endsWith("_enable")
        val cancellation = CommandCancellation()
        if (!retrySaves()) return Result(emptyMap(), "save")
        var result = command(action, deadlineMs, cancellation)
        if (result.error != null) {
            if (result.error in commonErrors) return result
            val latest = command("status", deadlineMs, cancellation)
            return result.copy(fields = latest.fields, reportError = latest.error).withRequests()
        }

        // 操作完了後の表示取得に失敗しても、復元済みの要求を再適用しない。
        val oem = key == "private" && (needsOemOverride() || result.fields["private_oem"] == "false" ||
            prefs.getBoolean(OEM_REQUIRED, false))
        if (!save(key, enable, oem)) return result.copy(error = "save").withRequests()
        if (oem) {
            val error = syncOem(enable)
            if (error != null) return result.copy(sectionErrors = mapOf(key to error)).withRequests()
            val latest = command("status", deadlineMs, cancellation)
            result = Result(latest.fields, reportError = latest.error)
        }
        return result.withRequests()
    }

    fun readState(
        restoreAllowed: Boolean,
        deadlineMs: Long,
        cancellation: CommandCancellation = CommandCancellation(),
    ): Result {
        if (cancellation.isStopped) return Result(emptyMap(), "cancelled")
        if (!retrySaves()) return Result(emptyMap(), "save")
        var result = command("status", deadlineMs, cancellation)
        if (result.error != null) return result
        val errors = mutableMapOf<String, String>()
        for (key in keys) {
            if (key == "private" && !privateSpaceSupported()) continue
            if (cancellation.isStopped) return Result(emptyMap(), "cancelled", errors)
            val requested = prefs.getBoolean(key, false)
            val fields = result.fields
            val max = fields.getValue("max").toInt()
            val needsApply = fields[key] == "true" || (key != "work" && max < 2) ||
                (key == "regular" && (fields["switchable"] != "true" || fields["switch"] != "1"))
            if (restoreAllowed && requested && needsApply) {
                val applied = command("${key}_enable", deadlineMs, cancellation)
                if (applied.error != null) {
                    if (applied.error in commonErrors) return applied.copy(sectionErrors = errors)
                    errors[key] = applied.error
                    continue
                }
                if (applied.reportError != null) return applied.copy(sectionErrors = errors)
                result = applied
            }
            if (key != "private" || cancellation.isStopped) continue
            val pending = prefs.getBoolean(OEM_PENDING, false)
            if (pending || (restoreAllowed && requested && result.fields["private_oem"] == "false")) {
                val error = syncOem(requested)
                if (error != null) {
                    errors[key] = error
                } else {
                    val latest = command("status", deadlineMs, cancellation)
                    if (latest.error != null) return Result(emptyMap(), sectionErrors = errors, reportError = latest.error)
                    result = latest
                }
            }
        }
        return result.copy(sectionErrors = errors).withRequests()
    }

    fun wantsPrivate() = prefs.getBoolean("private", false)

    @Synchronized
    fun hasRequestedProfiles() = pendingSaves.isNotEmpty() ||
        (privateSpaceSupported() && prefs.getBoolean(OEM_PENDING, false)) ||
        keys.any { (it != "private" || privateSpaceSupported()) && prefs.getBoolean(it, false) }

    fun syncOnConnection(write: (Boolean) -> Boolean): String? {
        if (!retrySaves()) return "save"
        return syncOem(privateSpaceSupported() && wantsPrivate(), write)
    }

    private fun syncOem(enabled: Boolean, write: (Boolean) -> Boolean = setOemOverride): String? {
        val pending = prefs.getBoolean(OEM_PENDING, false)
        if (!write(enabled)) {
            if (!pending && !persist(mapOf(OEM_PENDING to true, OEM_REQUIRED to true))) return "save"
            return "oem"
        }
        if (pending && !persist(mapOf(OEM_PENDING to false, OEM_REQUIRED to enabled))) return "save"
        return null
    }

    @Synchronized
    private fun save(key: String, allowed: Boolean, oem: Boolean): Boolean {
        val changes = mutableMapOf(key to allowed)
        if (oem) {
            changes[OEM_REQUIRED] = true
            changes[OEM_PENDING] = true
        }
        return persist(changes)
    }

    @Synchronized
    private fun retrySaves() = pendingSaves.isEmpty() || persist(pendingSaves.toMap())

    @Synchronized
    private fun persist(changes: Map<String, Boolean>): Boolean {
        pendingSaves.putAll(changes)
        val saved = runCatching {
            val editor = prefs.edit()
            for ((key, value) in pendingSaves) editor.putBoolean(key, value)
            // 同値の再保存でもディスク書き込みを省略させない。
            if (retrying) editor.putBoolean(WRITE_TOGGLE, !prefs.getBoolean(WRITE_TOGGLE, false))
            editor.commit()
        }.getOrDefault(false)
        retrying = !saved
        if (saved) {
            pendingSaves.clear()
            if (!hasRequestedProfiles()) cancelRecoveryJob()
        }
        return saved
    }

    private var retrying = false

    @Synchronized
    fun scheduleRecovery(): Boolean {
        if (!hasRequestedProfiles()) return true
        return runCatching(scheduleRecoveryJob).getOrDefault(false)
    }

    companion object {
        const val RECOVERY_JOB_ID = 1
        private const val OEM_REQUIRED = "oem_required"
        private const val OEM_PENDING = "oem_pending"
        private const val WRITE_TOGGLE = "write_toggle"
        private val keys = listOf("work", "private", "regular")
        private val commonErrors = setOf("root", "timeout", "command", "cancelled", "primary", "unreadable")
        private val transientErrors = setOf("root", "timeout", "command", "unreadable", "save")
        val commands = Executors.newSingleThreadExecutor()

        private fun enqueueRecovery(app: ProfileToolsApp): Boolean {
            val scheduler = app.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(RECOVERY_JOB_ID) != null) return true
            return scheduler.schedule(
                JobInfo.Builder(RECOVERY_JOB_ID, ComponentName(app, ProfileRecoveryJob::class.java))
                    .setMinimumLatency(2_000L)
                    .setBackoffCriteria(30_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                    .build()
            ) == JobScheduler.RESULT_SUCCESS
        }
    }
}
