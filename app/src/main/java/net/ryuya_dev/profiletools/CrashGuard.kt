package net.ryuya_dev.profiletools

import android.os.Build
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.StringReader
import java.util.Properties

/**
 * system_server 起動時の連続失敗から保護するバージョン認識型クラッシュガード。
 * モジュールバージョン・OS ビルド指紋の更新、または GUI リセットエポック更新時にブロック状態を自動リセットする。
 */
internal object CrashGuard {
    private const val TAG = "ProfileTools"
    internal const val DEFAULT_PATH = "/data/system/profiletools_crash_guard.properties"
    internal const val MAX_STRIKES = 3
    internal const val GUARD_RESET_EPOCH_KEY = "guard_reset_epoch"

    internal data class State(
        val moduleVersion: Int = 0,
        val fingerprint: String = "",
        val strikes: Int = 0,
        val disabled: Boolean = false,
        val resetEpoch: Long = 0L,
    )

    /** MainActivity に表示するための保護ステータス区分。 */
    internal enum class UiStatus {
        UNKNOWN,
        HEALTHY,
        ATTEMPTING,
        BLOCKED,
        RESET_PENDING,
    }

    /** UI ステータス評価結果。 */
    internal data class UiSummary(
        val status: UiStatus,
        val strikes: Int = 0,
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

    /**
     * profiles.sh が報告したフィールド群と現在のバージョン・RemotePreferences のリセットエポックから、
     * UI に表示すべきクラッシュ保護状態を判定する。
     */
    internal fun evaluateUiStatus(
        reportFields: Map<String, String>,
        currentModuleVersion: Int = BuildConfig.VERSION_CODE,
        currentFingerprint: String = safeBuildFingerprint(),
        remoteResetEpoch: Long = 0L,
    ): UiSummary {
        if (reportFields["guard_checked"] != "true") {
            return UiSummary(UiStatus.UNKNOWN)
        }
        if (reportFields["guard_present"] != "true") {
            return UiSummary(UiStatus.HEALTHY)
        }
        val state = parseStateFromReport(reportFields)
        val versionChanged = state.moduleVersion != currentModuleVersion ||
            state.fingerprint != currentFingerprint
        val epochChanged = remoteResetEpoch > 0L && remoteResetEpoch != state.resetEpoch
        val rawBlocked = state.disabled || state.strikes >= MAX_STRIKES
        return when {
            rawBlocked && (versionChanged || epochChanged) -> UiSummary(UiStatus.RESET_PENDING, state.strikes)
            rawBlocked -> UiSummary(UiStatus.BLOCKED, state.strikes)
            !versionChanged && !epochChanged && state.strikes > 0 -> UiSummary(UiStatus.ATTEMPTING, state.strikes)
            else -> UiSummary(UiStatus.HEALTHY, 0)
        }
    }

    /** profiles.sh が出力した Properties 生行群を Java Properties パーサーで厳密に復元する。 */
    internal fun parseStateFromReport(reportFields: Map<String, String>): State {
        val rawLines = buildString {
            for ((key, value) in reportFields) {
                if (!key.startsWith("guard_prop_")) continue
                val propName = key.removePrefix("guard_prop_")
                if (propName.isNotEmpty()) {
                    append(propName)
                    append('=')
                    append(value)
                    append('\n')
                }
            }
        }
        if (rawLines.isEmpty()) return State()
        val props = Properties()
        runCatching { props.load(StringReader(rawLines)) }
        return stateFromProperties(props)
    }

    @Synchronized
    fun beginAttempt(
        file: File = File(DEFAULT_PATH),
        moduleVersion: Int = BuildConfig.VERSION_CODE,
        fingerprint: String = safeBuildFingerprint(),
        resetEpoch: Long = 0L,
        warnLogger: (String, Throwable?) -> Unit = ::defaultWarnLog,
    ): Boolean {
        val current = readState(file, warnLogger)
        val (allowed, next) = evaluateBegin(current, moduleVersion, fingerprint, resetEpoch)
        if (!allowed) {
            warnLogger(
                "CRASH_GUARD_BLOCKED module=$moduleVersion strikes=${current.strikes}",
                null,
            )
            return false
        }
        writeState(file, next, warnLogger)
        return true
    }

    @Synchronized
    fun markHealthy(
        file: File = File(DEFAULT_PATH),
        moduleVersion: Int = BuildConfig.VERSION_CODE,
        fingerprint: String = safeBuildFingerprint(),
        resetEpoch: Long = 0L,
        warnLogger: (String, Throwable?) -> Unit = ::defaultWarnLog,
    ): Boolean {
        val effectiveEpoch = maxOf(readState(file, warnLogger).resetEpoch, resetEpoch)
        return writeState(file, evaluateHealthy(moduleVersion, fingerprint, effectiveEpoch), warnLogger)
    }

    internal fun readState(
        file: File,
        warnLogger: (String, Throwable?) -> Unit = ::defaultWarnLog,
    ): State {
        if (!file.exists()) return State()
        return runCatching {
            if (!file.isFile || !file.canRead()) {
                warnLogger("CRASH_GUARD_READ_UNAVAILABLE path=${file.path}", null)
                return@runCatching State()
            }
            val props = Properties()
            FileInputStream(file).use { props.load(it) }
            stateFromProperties(props)
        }.getOrElse { error ->
            warnLogger("CRASH_GUARD_READ_FAILED path=${file.path}", error)
            State()
        }
    }

    /** 一時ファイルへ書き出し fd.sync() 後に原子リネームし、I/O・SELinux 例外は必ずログに記録する。 */
    internal fun writeState(
        file: File,
        state: State,
        warnLogger: (String, Throwable?) -> Unit = ::defaultWarnLog,
    ): Boolean = runCatching {
        val parent = file.parentFile
        if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.exists()) {
            warnLogger("CRASH_GUARD_MKDIR_FAILED path=${parent.path}", null)
            return false
        }
        val props = Properties().apply {
            setProperty("moduleVersion", state.moduleVersion.toString())
            setProperty("fingerprint", state.fingerprint)
            setProperty("strikes", state.strikes.toString())
            setProperty("disabled", state.disabled.toString())
            if (state.resetEpoch > 0L) {
                setProperty("resetEpoch", state.resetEpoch.toString())
            }
        }
        val temp = File(parent, "${file.name}.tmp")
        FileOutputStream(temp).use { out ->
            props.store(out, "ProfileTools CrashGuard")
            out.flush()
            out.fd.sync()
        }
        if (!temp.renameTo(file)) {
            temp.delete()
            warnLogger("CRASH_GUARD_RENAME_FAILED path=${file.path}", null)
            return false
        }
        true
    }.getOrElse { error ->
        warnLogger("CRASH_GUARD_WRITE_FAILED path=${file.path}", error)
        false
    }

    private fun stateFromProperties(props: Properties): State = State(
        moduleVersion = props.getProperty("moduleVersion", "0").toIntOrNull() ?: 0,
        fingerprint = props.getProperty("fingerprint", ""),
        strikes = props.getProperty("strikes", "0").toIntOrNull() ?: 0,
        disabled = props.getProperty("disabled", "false").toBoolean(),
        resetEpoch = props.getProperty("resetEpoch", "0").toLongOrNull() ?: 0L,
    )

    internal fun safeBuildFingerprint(): String =
        runCatching { Build.FINGERPRINT ?: "" }.getOrDefault("")

    private fun defaultWarnLog(message: String, error: Throwable?) {
        runCatching {
            if (error != null) Log.w(TAG, message, error) else Log.w(TAG, message)
        }
    }
}
