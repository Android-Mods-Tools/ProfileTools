package net.ryuya_dev.profiletools

import android.os.Build
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Properties

/**
 * system_server 起動時の連続失敗から保護するバージョン認識型クラッシュガード。
 * モジュールバージョンまたは OS ビルド更新時にブロック状態を自動リセットする。
 */
internal object CrashGuard {
    private const val TAG = "ProfileTools"
    private const val DEFAULT_PATH = "/data/system/profiletools_crash_guard.properties"
    internal const val MAX_STRIKES = 3
    internal const val GUARD_RESET_EPOCH_KEY = "guard_reset_epoch"

    internal data class State(
        val moduleVersion: Int = 0,
        val fingerprint: String = "",
        val strikes: Int = 0,
        val disabled: Boolean = false,
        val resetEpoch: Long = 0L,
    )

    internal fun evaluateBegin(
        current: State,
        moduleVersion: Int,
        fingerprint: String,
        resetEpoch: Long = 0L,
    ): Pair<Boolean, State> {
        val versionChanged = current.moduleVersion != moduleVersion || current.fingerprint != fingerprint
        val epochChanged = resetEpoch > 0L && resetEpoch != current.resetEpoch
        val base = if (versionChanged || epochChanged) {
            State(
                moduleVersion = moduleVersion,
                fingerprint = fingerprint,
                strikes = 0,
                disabled = false,
                resetEpoch = maxOf(current.resetEpoch, resetEpoch),
            )
        } else {
            current
        }
        if (base.disabled || base.strikes >= MAX_STRIKES) {
            return false to base.copy(disabled = true)
        }
        val nextStrikes = base.strikes + 1
        return true to base.copy(
            moduleVersion = moduleVersion,
            fingerprint = fingerprint,
            strikes = nextStrikes,
            disabled = nextStrikes >= MAX_STRIKES,
            resetEpoch = maxOf(base.resetEpoch, resetEpoch),
        )
    }

    internal fun evaluateHealthy(
        moduleVersion: Int,
        fingerprint: String,
        resetEpoch: Long = 0L,
    ): State = State(
        moduleVersion = moduleVersion,
        fingerprint = fingerprint,
        strikes = 0,
        disabled = false,
        resetEpoch = resetEpoch,
    )

    @Synchronized
    fun beginAttempt(
        file: File = File(DEFAULT_PATH),
        moduleVersion: Int = BuildConfig.VERSION_CODE,
        fingerprint: String = Build.FINGERPRINT ?: "",
        resetEpoch: Long = 0L,
    ): Boolean {
        val current = readState(file)
        val (allowed, next) = evaluateBegin(current, moduleVersion, fingerprint, resetEpoch)
        if (!allowed) {
            Log.w(
                TAG,
                "CRASH_GUARD_BLOCKED module=$moduleVersion strikes=${current.strikes}",
            )
            return false
        }
        writeState(file, next)
        return true
    }

    @Synchronized
    fun markHealthy(
        file: File = File(DEFAULT_PATH),
        moduleVersion: Int = BuildConfig.VERSION_CODE,
        fingerprint: String = Build.FINGERPRINT ?: "",
        resetEpoch: Long = 0L,
    ) {
        val effectiveEpoch = maxOf(readState(file).resetEpoch, resetEpoch)
        writeState(file, evaluateHealthy(moduleVersion, fingerprint, effectiveEpoch))
    }

    internal fun readState(file: File): State = runCatching {
        if (!file.isFile || !file.canRead()) return@runCatching State()
        val props = Properties()
        FileInputStream(file).use { props.load(it) }
        State(
            moduleVersion = props.getProperty("moduleVersion", "0").toIntOrNull() ?: 0,
            fingerprint = props.getProperty("fingerprint", ""),
            strikes = props.getProperty("strikes", "0").toIntOrNull() ?: 0,
            disabled = props.getProperty("disabled", "false").toBoolean(),
            resetEpoch = props.getProperty("resetEpoch", "0").toLongOrNull() ?: 0L,
        )
    }.getOrDefault(State())

    internal fun writeState(file: File, state: State) {
        runCatching {
            val parent = file.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()
            val props = Properties().apply {
                setProperty("moduleVersion", state.moduleVersion.toString())
                setProperty("fingerprint", state.fingerprint)
                setProperty("strikes", state.strikes.toString())
                setProperty("disabled", state.disabled.toString())
                if (state.resetEpoch > 0L) {
                    setProperty("resetEpoch", state.resetEpoch.toString())
                }
            }
            val temp = File(file.parentFile, "${file.name}.tmp")
            FileOutputStream(temp).use { props.store(it, "ProfileTools CrashGuard") }
            if (!temp.renameTo(file)) temp.delete()
        }
    }
}
