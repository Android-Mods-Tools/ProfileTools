package net.ryuya_dev.profiletools

import android.os.Build
import android.util.Log
import dev.ryuya.xposedkit.CrashGuardPolicy
import dev.ryuya.xposedkit.CrashGuardState
import dev.ryuya.xposedkit.CrashGuardStorage
import dev.ryuya.xposedkit.SystemServerCrashGuard as KitSystemServerCrashGuard
import java.io.File
import java.io.StringReader
import java.util.Properties

/**
 * system_server 起動時の連続失敗から保護するバージョン認識型クラッシュガード。
 * モジュールバージョン・OS ビルド指紋の更新、または GUI リセットエポック更新時にブロック状態を自動リセットする。
 */
internal object CrashGuard {
    private const val TAG = "ProfileTools"
    internal const val DEFAULT_PATH = "/data/system/profiletools_crash_guard.properties"
    internal const val MAX_STRIKES = CrashGuardPolicy.DEFAULT_MAX_STRIKES
    internal const val GUARD_RESET_EPOCH_KEY = "guard_reset_epoch"

    internal data class State(
        val moduleVersion: Int = 0,
        val fingerprint: String = "",
        val strikes: Int = 0,
        val disabled: Boolean = false,
        val resetEpoch: Long = 0L,
        val lastAttemptAtMs: Long = 0L,
        val windowStartAtMs: Long = lastAttemptAtMs,
    )

    private fun State.toKit(): CrashGuardState = CrashGuardState(
        moduleVersion = moduleVersion,
        scopeSignature = fingerprint,
        strikes = strikes,
        disabled = disabled,
        resetEpoch = resetEpoch,
        lastAttemptAtMs = lastAttemptAtMs,
        windowStartAtMs = windowStartAtMs,
    )

    private fun CrashGuardState.toState(): State = State(
        moduleVersion = moduleVersion,
        fingerprint = scopeSignature,
        strikes = strikes,
        disabled = disabled,
        resetEpoch = resetEpoch,
        lastAttemptAtMs = lastAttemptAtMs,
        windowStartAtMs = windowStartAtMs,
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
        nowMs: Long = System.currentTimeMillis(),
    ): Pair<Boolean, State> {
        val (allowed, next) = CrashGuardPolicy.evaluateBegin(
            current.toKit(), moduleVersion, fingerprint, resetEpoch, nowMs,
        )
        return allowed to next.toState()
    }

    internal fun evaluateHealthy(
        moduleVersion: Int,
        fingerprint: String,
        resetEpoch: Long = 0L,
    ): State = CrashGuardPolicy.evaluateHealthy(moduleVersion, fingerprint, resetEpoch).toState()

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
    ): Boolean = KitSystemServerCrashGuard(file.path, TAG, onWarn = warnLogger)
        .beginAttempt(moduleVersion, fingerprint, resetEpoch, file = file)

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
        if (!file.isFile || !file.canRead()) {
            warnLogger("CRASH_GUARD_READ_UNAVAILABLE path=${file.path}", null)
            return State()
        }
        return CrashGuardStorage.read(file, signatureKey = "fingerprint", onWarn = warnLogger).toState()
    }

    /** 一時ファイルへ書き出し fd.sync() 後に原子リネームし、I/O・SELinux 例外は必ずログに記録する。 */
    internal fun writeState(
        file: File,
        state: State,
        warnLogger: (String, Throwable?) -> Unit = ::defaultWarnLog,
    ): Boolean = CrashGuardStorage.write(
        file,
        state.toKit(),
        signatureKey = "fingerprint",
        comment = "ProfileTools CrashGuard",
        onWarn = warnLogger,
    )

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
