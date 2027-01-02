package net.ryuya_dev.profiletools

import android.app.Application
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import com.google.android.material.color.DynamicColors
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

internal const val OEM_PRIVATE_BOOLEAN = "zz_moto_config_private_space_enabled"
internal const val OVERRIDE_FILE = "private-space-oem"
internal const val SECURE_FOLDER_OVERRIDE_FILE = "secure-folder-allow"
internal const val GALAXY_STORE_OVERRIDE_FILE = "galaxy-store-show"

/** 保存失敗後も同じ接続のキャッシュに残る値を、確定済みの世代から除外する。 */
internal class GuardEpochTracker {
    private val failed = mutableSetOf<Long>()
    private var generation = 0L
    @Volatile var confirmed = 0L
        private set

    @Synchronized
    fun reconnect() {
        generation++
        failed.clear()
    }

    @Synchronized
    fun currentGeneration() = generation

    @Synchronized
    fun observe(connection: Long, value: Long): Long {
        if (connection == generation && value !in failed) confirmed = maxOf(confirmed, value)
        return confirmed
    }

    @Synchronized
    fun committed(connection: Long, value: Long, success: Boolean): Boolean {
        if (connection != generation) return false
        if (success) {
            failed.remove(value)
            confirmed = maxOf(confirmed, value)
        } else {
            failed.add(value)
        }
        return success
    }
}

class ProfileToolsApp : Application() {
    internal data class SecureFolderUpdate(val saved: Boolean, val synced: Boolean, val restarted: Boolean)
    internal val profiles by lazy { ProfileState(this) }
    internal val oemResourceId by lazy { DexKitScanner.requiredOemResource() }
    private val service = AtomicReference<XposedService?>()
    @Volatile private var secureFolderSynced = false
    @Volatile private var galaxyStoreSynced = false
    private val epochs = GuardEpochTracker()
    private val scanner = Executors.newSingleThreadExecutor()
    internal val lastKnownResetEpoch get() = epochs.confirmed
    private val checks = mutableListOf<(ProfileState.Result, Long) -> Unit>()

    override fun onCreate() {
        super.onCreate()
        DynamicColors.applyToActivitiesIfAvailable(this)
        XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
            override fun onServiceBind(bound: XposedService) {
                val generation = synchronized(epochs) {
                    if (service.get() === bound) return
                    service.set(bound)
                    epochs.reconnect()
                    epochs.currentGeneration()
                }
                ProfileState.commands.execute {
                    if (!isCurrent(bound, generation)) return@execute
                    if (oemResourceId != 0) {
                        val syncError = profiles.syncOnConnection { enabled ->
                            writeOemOverride(bound, generation, enabled)
                        }
                        if (syncError != null) Log.w("ProfileTools", "メーカー設定の同期に失敗しました ($syncError)")
                        scanner.execute {
                            if (isCurrent(bound, generation)) {
                                runCatching { DexKitScanner.syncSystemServerFeatures(bound) { isCurrent(bound, generation) } }
                            }
                        }
                    }
                    syncSecureFolderOverride(bound, generation)
                    syncGalaxyStoreOverride(bound, generation)
                    readGuardResetEpoch()
                }
            }

            override fun onServiceDied(dead: XposedService) {
                synchronized(epochs) {
                    if (service.compareAndSet(dead, null)) {
                        secureFolderSynced = false
                        galaxyStoreSynced = false
                        epochs.reconnect()
                    }
                }
            }
        })
    }

    private fun isCurrent(bound: XposedService, generation: Long) = synchronized(epochs) {
        service.get() === bound && epochs.currentGeneration() == generation
    }

    private fun connection() = synchronized(epochs) {
        service.get()?.let { it to epochs.currentGeneration() }
    }

    internal fun setOemOverride(enabled: Boolean): Boolean {
        val (bound, generation) = connection() ?: return false
        return writeOemOverride(bound, generation, enabled)
    }

    private fun writeOemOverride(bound: XposedService, generation: Long, enabled: Boolean): Boolean {
        if (!isCurrent(bound, generation)) return false
        return runCatching {
            ParcelFileDescriptor.AutoCloseOutputStream(bound.openRemoteFile(OVERRIDE_FILE)).use { out ->
                out.write(if (enabled) 1 else 0)
            }
            isCurrent(bound, generation)
        }.getOrDefault(false)
    }

    internal fun secureFolderRequested(): Boolean =
        getSharedPreferences("secure_folder", MODE_PRIVATE).getBoolean("allow", false)

    internal fun secureFolderConnected(): Boolean = service.get() != null
    internal fun secureFolderSynced(): Boolean = secureFolderSynced

    /** ローカル保存後に Vector へ同期する。接続が戻れば再同期する。 */
    internal fun setSecureFolderOverride(enabled: Boolean): SecureFolderUpdate {
        val saved = getSharedPreferences("secure_folder", MODE_PRIVATE)
            .edit().putBoolean("allow", enabled).commit()
        if (!saved) return SecureFolderUpdate(false, false, false)
        val (bound, generation) = connection() ?: return SecureFolderUpdate(true, false, false)
        if (!syncSecureFolderOverride(bound, generation)) return SecureFolderUpdate(true, false, false)
        val refreshed = RootCommand.execute(this, "secure_folder_refresh",
            SystemClock.elapsedRealtime() + 30_000L, CommandCancellation())
        // operation_done 後の状態取得だけが失敗しても、プロセス再起動は完了している。
        return SecureFolderUpdate(true, true, refreshed.error == null)
    }

    private fun syncSecureFolderOverride(bound: XposedService, generation: Long): Boolean {
        if (!isCurrent(bound, generation)) return false
        val synced = runCatching {
            ParcelFileDescriptor.AutoCloseOutputStream(bound.openRemoteFile(SECURE_FOLDER_OVERRIDE_FILE))
                .use { it.write(if (secureFolderRequested()) 1 else 0) }
            isCurrent(bound, generation)
        }.getOrDefault(false)
        secureFolderSynced = synced
        return synced
    }

    internal fun galaxyStoreRequested(): Boolean =
        getSharedPreferences("galaxy_store", MODE_PRIVATE).getBoolean("show", false)

    internal fun galaxyStoreConnected(): Boolean = service.get() != null
    internal fun galaxyStoreSynced(): Boolean = galaxyStoreSynced

    internal data class GalaxyStoreUpdate(val saved: Boolean, val synced: Boolean, val applied: Boolean)

    internal fun setGalaxyStoreOverride(show: Boolean): GalaxyStoreUpdate {
        val saved = getSharedPreferences("galaxy_store", MODE_PRIVATE)
            .edit().putBoolean("show", show).commit()
        if (!saved) return GalaxyStoreUpdate(false, false, false)
        val (bound, generation) = connection() ?: return GalaxyStoreUpdate(true, false, false)
        if (!syncGalaxyStoreOverride(bound, generation)) return GalaxyStoreUpdate(true, false, false)
        val action = if (show) "galaxy_store_show" else "galaxy_store_restore"
        val result = RootCommand.execute(this, action,
            SystemClock.elapsedRealtime() + 30_000L, CommandCancellation())
        return GalaxyStoreUpdate(true, true, result.error == null && result.reportError == null)
    }

    private fun syncGalaxyStoreOverride(bound: XposedService, generation: Long): Boolean {
        if (!isCurrent(bound, generation)) return false
        val synced = runCatching {
            ParcelFileDescriptor.AutoCloseOutputStream(bound.openRemoteFile(GALAXY_STORE_OVERRIDE_FILE))
                .use { it.write(if (galaxyStoreRequested()) 1 else 0) }
            isCurrent(bound, generation)
        }.getOrDefault(false)
        galaxyStoreSynced = synced
        return synced
    }

    internal fun readGuardResetEpoch(): Long {
        val (bound, generation) = connection() ?: return lastKnownResetEpoch
        val epoch = runCatching {
            bound.getRemotePreferences(DexKitScanner.PREFS_GROUP)
                .getLong(CrashGuard.GUARD_RESET_EPOCH_KEY, 0L)
        }.getOrElse { return lastKnownResetEpoch }
        return epochs.observe(generation, epoch)
    }

    internal fun resetCrashGuard(): Boolean {
        val (bound, generation) = connection() ?: return false
        return runCatching {
            val prefs = bound.getRemotePreferences(DexKitScanner.PREFS_GROUP)
            val last = maxOf(lastKnownResetEpoch, prefs.getLong(CrashGuard.GUARD_RESET_EPOCH_KEY, 0L))
            if (last == Long.MAX_VALUE) return false
            val next = maxOf(System.currentTimeMillis(), last + 1L)
            val saved = runCatching {
                prefs.edit().putLong(CrashGuard.GUARD_RESET_EPOCH_KEY, next).commit()
            }.getOrDefault(false)
            epochs.committed(generation, next, saved)
        }.getOrDefault(false)
    }

    /** 画面を作り直した場合も進行中の状態確認を共有する。受付と通知はメインスレッドに限定する。 */
    internal fun request(action: String, callback: (ProfileState.Result, Long) -> Unit) {
        val checking = action == "resume" || action == "status"
        if (checking) {
            checks.add(callback)
            if (checks.size > 1) return
        }
        ProfileState.commands.execute {
            val outcome = runCatching {
                profiles.execute(action, SystemClock.elapsedRealtime() + 30_000L)
            }.getOrElse { ProfileState.Result(emptyMap(), "command") }
            // 登録失敗を登録済みとして記憶せず、次回の起動時にも復旧の要否を再判定する。
            val result = if (outcome.shouldRetry && !profiles.scheduleRecovery()) {
                outcome.copy(scheduleFailed = true)
            } else outcome
            val epoch = readGuardResetEpoch()
            mainExecutor.execute {
                if (checking) {
                    val listeners = checks.toList()
                    checks.clear()
                    listeners.forEach { it(result, epoch) }
                } else {
                    callback(result, epoch)
                }
            }
        }
    }
}
