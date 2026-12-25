package net.ryuya_dev.profiletools

import android.os.Build
import android.util.Log
import dev.ryuya.xposedkit.CrashGuardPolicy
import dev.ryuya.xposedkit.CrashGuardState
import dev.ryuya.xposedkit.CrashGuardStorage
import dev.ryuya.xposedkit.SystemServerCrashGuard as KitSystemServerCrashGuard
import java.io.File
import java.io.StringReader
import java.nio.file.Files
import java.nio.file.NoSuchFileException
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
        MISSING,
        UNREADABLE,
        INVALID,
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
        when (reportFields["guard_status"]) {
            "missing" -> return UiSummary(UiStatus.MISSING)
            "unreadable" -> return UiSummary(UiStatus.UNREADABLE)
            "invalid" -> return UiSummary(UiStatus.INVALID)
            "present" -> Unit
            else -> return UiSummary(UiStatus.UNKNOWN)
        }
        val record = parseStateFromReport(reportFields) ?: return UiSummary(UiStatus.INVALID)
        val state = record.state
        val changed = state.moduleVersion != currentModuleVersion || state.fingerprint != currentFingerprint ||
            remoteResetEpoch > state.resetEpoch
        val blocked = state.disabled || state.strikes >= MAX_STRIKES
        return when {
            blocked && changed -> UiSummary(UiStatus.RESET_PENDING, state.strikes)
            // 上限に達した試行も許可される。実際に次の起動を拒否した時点で試行番号を消す。
            blocked && record.attemptId == 0L -> UiSummary(UiStatus.BLOCKED, state.strikes)
            state.strikes > 0 -> UiSummary(UiStatus.ATTEMPTING, state.strikes)
            else -> UiSummary(UiStatus.HEALTHY)
        }
    }

    internal data class Record(val state: State, val attemptId: Long)

    internal class Attempt(
        val file: File,
        val guard: KitSystemServerCrashGuard,
        val record: Record?,
        val warn: (String, Throwable?) -> Unit,
    )

    private fun parseStateFromReport(reportFields: Map<String, String>): Record? {
        val raw = buildString {
            for ((key, value) in reportFields) {
                if (key.startsWith("guard_prop_")) appendLine("${key.removePrefix("guard_prop_")}=$value")
            }
        }
        return runCatching { parse(Properties().apply { load(StringReader(raw)) }) }.getOrNull()
    }

    private fun parse(props: Properties): Record {
        fun number(key: String, fallback: Long? = null): Long {
            val raw = props.getProperty(key) ?: return requireNotNull(fallback)
            return raw.toLong().also { require(it >= 0L) }
        }
        fun required(key: String) = requireNotNull(props.getProperty(key)).also { require(it.isNotBlank()) }
        val last = number("lastAttemptAtMs", 0L)
        val state = State(
            moduleVersion = required("moduleVersion").toInt().also { require(it > 0) },
            fingerprint = required("fingerprint"),
            strikes = required("strikes").toInt().also { require(it in 0..MAX_STRIKES) },
            disabled = required("disabled").toBooleanStrict(),
            resetEpoch = number("resetEpoch"),
            lastAttemptAtMs = last,
            windowStartAtMs = number("windowStartAtMs", last),
        )
        val id = number("attemptId", 0L)
        require(state.strikes > 0 || id == 0L)
        return Record(state, id)
    }

    private fun readRecord(file: File): Record? {
        val props = Properties()
        try {
            Files.newInputStream(file.toPath()).use { props.load(it) }
        } catch (_: NoSuchFileException) {
            return null
        }
        return parse(props)
    }

    internal fun readState(file: File): State = readRecord(file)?.state ?: State()

    // キットによる更新と前後の検証を、異なるクラスローダー間でもひとまとまりにする。
    private fun monitor(file: File) = "ProfileTools:guard:${file.absolutePath}".intern()

    fun beginAttempt(
        file: File = File(DEFAULT_PATH),
        moduleVersion: Int = BuildConfig.VERSION_CODE,
        fingerprint: String = safeBuildFingerprint(),
        resetEpoch: Long = 0L,
        warnLogger: (String, Throwable?) -> Unit = ::defaultWarnLog,
    ): Attempt? = synchronized(monitor(file)) {
        val previous = try {
            readRecord(file)
        } catch (error: Exception) {
            warnLogger("クラッシュ保護の記録を確認できません", error)
            return@synchronized null
        }
        val guard = KitSystemServerCrashGuard(file.path, TAG, onWarn = warnLogger)
        val epoch = maxOf(resetEpoch, previous?.state?.resetEpoch ?: 0L)
        if (!guard.beginAttempt(moduleVersion, fingerprint, epoch, file = file)) {
            if (previous != null && previous.attemptId != 0L) {
                writeState(file, previous.state.copy(disabled = true), warnLogger)
            }
            return@synchronized null
        }
        // キットは保存失敗時も起動を許可するため、実際に新しい番号が保存されたことを確認する。
        val saved = runCatching { readRecord(file) }.getOrNull()?.takeIf {
            it.attemptId > 0L && it.attemptId != previous?.attemptId &&
                it.state.moduleVersion == moduleVersion && it.state.fingerprint == fingerprint &&
                it.state.resetEpoch == epoch
        }
        if (saved == null) warnLogger("クラッシュ保護の試行を保存できません", null)
        Attempt(file, guard, saved, warnLogger)
    }

    fun markHealthy(attempt: Attempt): Boolean = synchronized(monitor(attempt.file)) {
        val expected = attempt.record ?: return@synchronized false
        val state = expected.state
        try {
            if (readRecord(attempt.file) != expected) return@synchronized false
            attempt.guard.markHealthy(state.moduleVersion, state.fingerprint, state.resetEpoch, attempt.file)
            val saved = readRecord(attempt.file)
            saved?.attemptId == 0L && saved.state == evaluateHealthy(state.moduleVersion, state.fingerprint, state.resetEpoch)
        } catch (error: Exception) {
            attempt.warn("正常起動を記録できません", error)
            false
        }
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

    internal fun safeBuildFingerprint(): String =
        runCatching { Build.FINGERPRINT ?: "" }.getOrDefault("")

    private fun defaultWarnLog(message: String, error: Throwable?) {
        runCatching {
            if (error != null) Log.w(TAG, message, error) else Log.w(TAG, message)
        }
    }
}
