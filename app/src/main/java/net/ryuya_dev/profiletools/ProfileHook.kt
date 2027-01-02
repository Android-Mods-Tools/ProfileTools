package net.ryuya_dev.profiletools

import android.content.res.Resources
import android.app.Application
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import dev.ryuya.xposedkit.AutoDeoptSession
import dev.ryuya.xposedkit.CancelHandle
import dev.ryuya.xposedkit.CrashGuardPolicy
import dev.ryuya.xposedkit.HookTransaction
import dev.ryuya.xposedkit.HotReloadGate
import dev.ryuya.xposedkit.PendingOldHooks
import dev.ryuya.xposedkit.ProcessGuards
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** オプションの OEM リソースのみを上書きする。その他の利用可否判定は UserManager 本体に委ねる。 */
class ProfileHook : XposedModule() {
    @Volatile private var systemLoader: ClassLoader? = null
    @Volatile private var secureFolderLoader: ClassLoader? = null

    private val pendingOldHooks = PendingOldHooks { error -> Log.w(TAG, "Failed to unhook old handle", error) }
    private val hotReloadGate = HotReloadGate { error -> Log.w(TAG, "Failed to run retire action", error) }
    private val healthTimer = HealthCheckTimer()

    private val overrides = OverrideCache {
        ParcelFileDescriptor.AutoCloseInputStream(openRemoteFile(OVERRIDE_FILE)).use { it.read() == 1 }
    }

    init {
        hotReloadGate.track()
        hotReloadGate.addRequiredRetireAction { healthTimer.shutdown() }
        hotReloadGate.addRequiredRetireAction { overrides.shutdown() }
    }

    override fun onSystemServerStarting(param: SystemServerStartingParam) {
        install(param.classLoader)
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (param.packageName != SECURE_FOLDER_PACKAGE ||
            !ProcessGuards.isEligibleAppProcess(
                packageName = param.packageName,
                processName = Application.getProcessName(),
                isFirstPackage = param.isFirstPackage,
                requireMainProcess = true,
            )
        ) return
        installSecureFolder(param.classLoader)
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean {
        systemLoader?.let { loader ->
            return healthTimer.retireAfterStability(hotReloadGate) { param.setSavedInstanceState(loader) }
        }
        val loader = secureFolderLoader ?: return false
        return hotReloadGate.tryRetire { param.setSavedInstanceState(loader) }
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        if (param.isSystemServer) {
            handleHotReloaded(true, param.savedInstanceState, param.oldHookHandles,
                pendingOldHooks, ::install)
        } else {
            pendingOldHooks.track(param.oldHookHandles)
            pendingOldHooks.unhookAfter {
                (param.savedInstanceState as? ClassLoader)?.let(::installSecureFolder)
            }
        }
    }

    /** Samsung の作成前検査だけを対象アプリ内で解除する。Knox 側の検査は変更しない。 */
    private fun installSecureFolder(loader: ClassLoader): Boolean =
        hotReloadGate.runOrBypass({ false }) {
            try {
                val resultClass = loader.loadClass("$CHECKER_PACKAGE.ProvisioningResult")
                val tx = HookTransaction { error -> Log.w(TAG, "Secure Folder hook rollback failed", error) }
                try {
                    for (name in listOf("DOEnabledChecker", "DeviceOwnedManagedProfileChecker")) {
                        val method = loader.loadClass("$CHECKER_PACKAGE.$name")
                            .getDeclaredMethod("isPossibleToSetup", resultClass)
                        check(method.returnType == Boolean::class.javaPrimitiveType)
                        tx.addHook(
                            hook(method).setId("secure-folder-$name")
                                .setExceptionMode(ExceptionMode.PROTECTIVE)
                                .intercept { chain ->
                                    if (hotReloadGate.isRetired) chain.proceed()
                                    else hotReloadGate.invoke(chain) {
                                        if (secureFolderOverrideEnabled()) true else chain.proceed()
                                    }
                                },
                        )
                    }
                    tx.commit()
                    true
                } catch (error: Throwable) {
                    tx.rollback()
                    Log.w(TAG, "Secure Folder checker contract unavailable", error)
                    false
                }
            } finally {
                secureFolderLoader = loader
            }
        }

    private fun secureFolderOverrideEnabled(): Boolean = runCatching {
        ParcelFileDescriptor.AutoCloseInputStream(openRemoteFile(SECURE_FOLDER_OVERRIDE_FILE))
            .use { it.read() == 1 }
    }.getOrDefault(false)

    private fun install(loader: ClassLoader): Boolean =
        hotReloadGate.runOrBypass({ false }) {
            try {
                installActive(loader)
            } finally {
                systemLoader = loader
            }
        }

    private fun installActive(loader: ClassLoader): Boolean {
        if (Build.MANUFACTURER.equals("samsung", ignoreCase = true)) {
            return installGalaxyStoreHook(loader)
        }
        val resourceId = DexKitScanner.requiredOemResource()
        if (resourceId == 0) return true
        val prefs = runCatching { getRemotePreferences(DexKitScanner.PREFS_GROUP) }.getOrNull()
        val epoch = runCatching { prefs?.getLong(CrashGuard.GUARD_RESET_EPOCH_KEY, 0L) ?: 0L }.getOrDefault(0L)
        val attempt = CrashGuard.beginAttempt(resetEpoch = epoch) ?: return false
        val tx = HookTransaction { error -> Log.w(TAG, "フックの巻き戻しに失敗しました", error) }
        return try {
            val eligibility = DexKitScanner.resolveEligibilityMethod(loader, prefs)
            val getBoolean = Resources::class.java.getDeclaredMethod("getBoolean", Int::class.javaPrimitiveType)
            val session = AutoDeoptSession(
                this, loader, moduleVersion = BuildConfig.VERSION_CODE,
                feature = DexKitScanner.FEATURE_PRIVATE_SPACE_OEM, logTag = TAG,
                onError = { message, error -> Log.w(TAG, message, error) },
            )
            hotReloadGate.addRequiredRetireAction(session.asRetireHandle())
            tx.addCleanup { session.awaitRetire() }
            tx.addHook(
                hook(getBoolean).setId("private-space-oem-resource")
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        if (hotReloadGate.isRetired || (chain.getArg(0) as Int) != resourceId) {
                            chain.proceed()
                        } else {
                            hotReloadGate.invoke(chain) {
                                if (overrides.enabled(SystemClock.elapsedRealtime())) true else chain.proceed()
                            }
                        }
                    },
            )
            // フレームワーク全体の最適化は維持し、対象と判定元だけを同じ試行済み集合で処理する。
            session.record(getBoolean)
            session.deoptimizeSync(listOf(getBoolean, eligibility))
            overrides.enabled(SystemClock.elapsedRealtime())
            tx.addCleanup(
                healthTimer.scheduleSystemHealthy(
                    maxDelayMs = TimeUnit.SECONDS.toMillis(HEALTHY_DELAY_SECONDS),
                ) {
                    if (CrashGuard.markHealthy(attempt)) {
                        Log.i(TAG, "正常起動を記録しました")
                    } else {
                        Log.w(TAG, "正常起動を記録できませんでした")
                    }
                },
            )
            tx.commit()
            true
        } catch (error: Throwable) {
            tx.rollback()
            Log.w(TAG, "端末固有の設定用フックを登録できません", error)
            false
        }
    }

    /** Knox の Galaxy Store 起動口だけを対象にする。他の企業ポリシーは変更しない。 */
    private fun installGalaxyStoreHook(loader: ClassLoader): Boolean {
        val method = runCatching {
            loader.loadClass("com.samsung.android.knox.property.KnoxPropertyManager")
                .getDeclaredMethod("setStoreEntryPointsVisible",
                    Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType)
        }.getOrNull() ?: return true // 対象のKnox実装がない版では何もしない。
        if (method.returnType != Void.TYPE) return true
        val prefs = runCatching { getRemotePreferences(DexKitScanner.PREFS_GROUP) }.getOrNull()
        val epoch = runCatching { prefs?.getLong(CrashGuard.GUARD_RESET_EPOCH_KEY, 0L) ?: 0L }.getOrDefault(0L)
        val attempt = CrashGuard.beginAttempt(resetEpoch = epoch) ?: return false
        val tx = HookTransaction { error -> Log.w(TAG, "Galaxy Store hook rollback failed", error) }
        return try {
            tx.addHook(
                hook(method).setId("galaxy-store-visibility")
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        if (hotReloadGate.isRetired) chain.proceed()
                        else hotReloadGate.invoke(chain) {
                            val hidingPrimaryStore = chain.getArg(0) == 0 && chain.getArg(1) == false
                            if (hidingPrimaryStore && galaxyStoreOverrideEnabled()) null
                            else chain.proceed()
                        }
                    },
            )
            tx.addCleanup(
                healthTimer.scheduleSystemHealthy(
                    maxDelayMs = TimeUnit.SECONDS.toMillis(HEALTHY_DELAY_SECONDS),
                ) { CrashGuard.markHealthy(attempt) },
            )
            tx.commit()
            true
        } catch (error: Throwable) {
            tx.rollback()
            Log.w(TAG, "Galaxy Store policy contract unavailable", error)
            false
        }
    }

    private fun galaxyStoreOverrideEnabled(): Boolean = runCatching {
        ParcelFileDescriptor.AutoCloseInputStream(openRemoteFile(GALAXY_STORE_OVERRIDE_FILE))
            .use { it.read() == 1 }
    }.getOrDefault(false)

    companion object {
        private const val TAG = "ProfileTools"
        private const val SECURE_FOLDER_PACKAGE = "com.samsung.knox.securefolder"
        private const val CHECKER_PACKAGE =
            "com.samsung.knox.securefolder.provisioning.setup.viewmodel.preprovisioningchecker"
        private const val HEALTHY_DELAY_SECONDS = 50L

        internal fun handleHotReloaded(
            isSystemServer: Boolean,
            savedInstanceState: Any?,
            oldHookHandles: Collection<XposedInterface.HookHandle>,
            pendingOldHooks: PendingOldHooks,
            install: (ClassLoader) -> Boolean,
        ) {
            pendingOldHooks.track(oldHookHandles)
            pendingOldHooks.unhookAfter {
                if (!isSystemServer) return@unhookAfter
                val stateArray = savedInstanceState as? Array<*>
                // 旧バージョンから引き継いだタイマーの取消処理が失敗しても、登録を続ける。
                runCatching { (stateArray?.getOrNull(1) as? Runnable)?.run() }
                val loader = when (savedInstanceState) {
                    is Array<*> -> savedInstanceState.getOrNull(0) as? ClassLoader
                    is ClassLoader -> savedInstanceState
                    else -> null
                } ?: return@unhookAfter
                install(loader)
            }
        }
    }
}

/** 現在の世代で最後に予約された処理だけを実行する。 */
internal class HealthCheckTimer(private val name: String = "ProfileTools-Health") {
    private val lock = Any()
    private val sessionCounter = AtomicLong(0L)
    private var retired = false
    private var pendingHandle: CancelHandle? = null
    private var executor: ScheduledThreadPoolExecutor? = null

    internal val isRetired: Boolean
        get() = synchronized(lock) { retired }

    internal val hasActiveExecutor: Boolean
        get() = synchronized(lock) { executor?.isShutdown == false }

    internal val hasQueuedTask: Boolean
        get() = synchronized(lock) { executor?.queue?.isNotEmpty() == true }

    fun cancelPending() {
        synchronized(lock) {
            sessionCounter.incrementAndGet()
            pendingHandle?.cancel()
            pendingHandle = null
        }
    }

    fun schedule(delayMs: Long, action: () -> Unit): CancelHandle = scheduleTask(action) { exec, task ->
        val future = exec.schedule(task, delayMs, TimeUnit.MILLISECONDS)
        CancelHandle { future.cancel(false) }
    }

    fun scheduleSystemHealthy(
        maxDelayMs: Long,
        minDelayMs: Long = CrashGuardPolicy.DEFAULT_SYSTEM_BOOT_HEALTHY_MIN_DELAY_MS,
        pollIntervalMs: Long = CrashGuardPolicy.DEFAULT_SYSTEM_BOOT_POLL_INTERVAL_MS,
        isBootCompleted: () -> Boolean = CrashGuardPolicy::isSystemBootCompleted,
        action: () -> Unit,
    ): CancelHandle = scheduleTask(action) { exec, onHealthy ->
        CrashGuardPolicy.scheduleSystemHealthy(
            executor = exec,
            onHealthy = onHealthy,
            minDelayMs = minDelayMs,
            maxDelayMs = maxDelayMs,
            pollIntervalMs = pollIntervalMs,
            isBootCompleted = isBootCompleted,
        )
    }

    /** 起動確認はポーリングを含めて一件の予約として扱う。 */
    private fun scheduleTask(
        action: () -> Unit,
        submit: (ScheduledThreadPoolExecutor, Runnable) -> CancelHandle,
    ): CancelHandle = synchronized(lock) {
        if (retired) return CancelHandle.NO_OP
        val sessionId = sessionCounter.incrementAndGet()
        pendingHandle?.cancel()
        pendingHandle = null
        val exec = executor ?: createExecutor().also { executor = it }
        // 遅延がゼロでも、ワーカーはハンドルの登録が終わるまで同じロックで待つ。
        lateinit var handle: CancelHandle
        handle = submit(exec, Runnable {
            synchronized(lock) {
                if (sessionCounter.get() != sessionId || retired) return@Runnable
                if (pendingHandle === handle) pendingHandle = null
            }
            action()
        })
        pendingHandle = handle
        CancelHandle {
            synchronized(lock) {
                // 古いハンドルを取り消しても、後から予約したタスクは無効にしない。
                sessionCounter.compareAndSet(sessionId, sessionId + 1)
                handle.cancel()
                if (pendingHandle === handle) pendingHandle = null
            }
        }
    }

    fun retireAfterStability(gate: HotReloadGate, save: () -> Unit): Boolean {
        // 同一プロセス内の起動確認中は世代交代を延期し、短時間の再読込をクラッシュに数えない。
        if (synchronized(lock) { pendingHandle != null }) return false
        // 書き込み開始後は必須解除処理で実際の終了を待つ。
        return gate.tryRetire(save)
    }

    fun shutdown(timeoutMs: Long = 1_000L): Boolean {
        val worker = synchronized(lock) {
            retired = true
            cancelPending()
            executor ?: return true
        }
        // 終了確認までは参照を保持し、時間切れなら次の必須解除で同じワーカーを待つ。
        worker.shutdownNow()
        return try {
            worker.awaitTermination(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
    }

    private fun createExecutor() = ScheduledThreadPoolExecutor(1) { runnable ->
        Thread(runnable, name).apply { isDaemon = true }
    }.apply {
        setKeepAliveTime(5L, TimeUnit.SECONDS)
        allowCoreThreadTimeOut(true)
        removeOnCancelPolicy = true
    }
}

/** 参照側は直近の値を使い、再取得は期限ごとに一件だけ別スレッドで行う。 */
internal class OverrideCache(private val read: () -> Boolean) {
    private val worker = HealthCheckTimer("ProfileTools-OEM")
    private val queued = AtomicBoolean()
    @Volatile private var nextReadAt = 0L
    @Volatile private var value = false

    fun enabled(now: Long): Boolean {
        if (now >= nextReadAt && queued.compareAndSet(false, true)) {
            if (now < nextReadAt) {
                queued.set(false)
            } else {
                worker.schedule(0L) {
                    try {
                        value = runCatching(read).getOrDefault(false)
                        nextReadAt = now + 500L
                    } finally {
                        queued.set(false)
                    }
                }
            }
        }
        return value
    }

    fun shutdown(timeoutMs: Long = 1_000L) = worker.shutdown(timeoutMs)
}
