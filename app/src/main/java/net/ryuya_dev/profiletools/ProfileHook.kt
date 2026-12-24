package net.ryuya_dev.profiletools

import android.content.res.Resources
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.util.TypedValue
import dev.ryuya.xposedkit.CancelHandle
import dev.ryuya.xposedkit.HookTransaction
import dev.ryuya.xposedkit.HotReloadGate
import dev.ryuya.xposedkit.InlineDeoptimizer
import dev.ryuya.xposedkit.PendingOldHooks
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** オプションの OEM リソースのみを上書きする。その他の利用可否判定は UserManager 本体に委ねる。 */
class ProfileHook : XposedModule() {
    @Volatile private var systemLoader: ClassLoader? = null
    @Volatile private var enabled = false
    @Volatile private var nextReadAt = 0L

    private val pendingOldHooks = PendingOldHooks { error -> Log.w(TAG, "Failed to unhook old handle", error) }
    private val hotReloadGate = HotReloadGate { error -> Log.w(TAG, "Failed to run retire action", error) }
    private val healthTimer = HealthCheckTimer()

    init {
        hotReloadGate.addRetireAction { healthTimer.shutdown() }
    }

    override fun onSystemServerStarting(param: SystemServerStartingParam) {
        install(param.classLoader)
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean {
        val loader = systemLoader ?: return false
        return hotReloadGate.tryRetire { param.setSavedInstanceState(loader) }
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        handleHotReloaded(
            param.isSystemServer,
            param.savedInstanceState,
            param.oldHookHandles,
            pendingOldHooks,
            ::install,
        )
    }

    private fun install(loader: ClassLoader): Boolean {
        healthTimer.cancelPending()
        systemLoader = loader
        if (hotReloadGate.isRetired) return false
        val prefs = runCatching { getRemotePreferences(DexKitScanner.PREFS_GROUP) }.getOrNull()
        val resetEpoch = runCatching { prefs?.getLong(CrashGuard.GUARD_RESET_EPOCH_KEY, 0L) ?: 0L }.getOrDefault(0L)
        if (!CrashGuard.beginAttempt(resetEpoch = resetEpoch)) return false
        val tx = HookTransaction { error -> Log.w(TAG, "HookTransaction rollback cleanup failed", error) }
        return try {
            val resources = Resources.getSystem()
            val resourceId = resources.getIdentifier(OEM_PRIVATE_BOOLEAN, "bool", "android")
            if (resourceId == 0) {
                CrashGuard.markHealthy(resetEpoch = resetEpoch)
                return true
            }
            val stockValue = TypedValue()
            resources.getValue(resourceId, stockValue, true)
            if (stockValue.type != TypedValue.TYPE_INT_BOOLEAN || stockValue.data != 0) {
                CrashGuard.markHealthy(resetEpoch = resetEpoch)
                return true
            }
            val eligibility = DexKitScanner.resolveEligibilityMethod(loader, prefs)
            val getBoolean = Resources::class.java.getDeclaredMethod("getBoolean", Int::class.javaPrimitiveType)
            // system_server では DexKit をロードせず、リフレクションだけで両クラスの最適化を解除する。
            InlineDeoptimizer.deoptimizeClasses(
                this,
                getBoolean.declaringClass,
                eligibility.declaringClass,
                onError = { member, error -> Log.w(TAG, "deoptimize failed: $member", error) },
            )
            hotReloadGate.track()
            tx.addHook(
                hook(getBoolean).setId("private-space-oem-resource")
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        hotReloadGate.invoke(chain) {
                            if (chain.getArg(0) == resourceId && overrideEnabled()) true else chain.proceed()
                        }
                    },
            )
            // system_server の起動が安定してから正常動作を記録する。
            tx.addCleanup(
                healthTimer.schedule(TimeUnit.SECONDS.toMillis(HEALTHY_DELAY_SECONDS)) {
                    CrashGuard.markHealthy(resetEpoch = resetEpoch)
                    Log.i(TAG, "CrashGuard marked healthy after ${HEALTHY_DELAY_SECONDS}s stability window")
                },
            )
            if (hotReloadGate.isRetired) {
                tx.rollback()
                return false
            }
            tx.commit()
            runCatching {
                Log.i(
                    TAG,
                    "Framework resource override ready for $OEM_PRIVATE_BOOLEAN via ${eligibility.name} " +
                        "(healthy check in ${HEALTHY_DELAY_SECONDS}s)",
                )
            }
            true
        } catch (error: Throwable) {
            tx.rollback()
            Log.w(TAG, "Could not register the framework resource override", error)
            false
        }
    }

    private fun overrideEnabled(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (nextReadAt == 0L || now >= nextReadAt) {
            synchronized(this) {
                if (nextReadAt == 0L || now >= nextReadAt) {
                    enabled = runCatching {
                        ParcelFileDescriptor.AutoCloseInputStream(openRemoteFile(OVERRIDE_FILE)).use { it.read() == 1 }
                    }.getOrDefault(false)
                    nextReadAt = now + 500
                }
            }
        }
        return enabled
    }

    companion object {
        private const val TAG = "ProfileTools"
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

/** 現在の世代で最後に予約されたヘルスチェックだけを実行する。 */
internal class HealthCheckTimer {
    private val lock = Any()
    private val sessionCounter = AtomicLong(0L)
    private var retired = false
    private var pendingTask: ScheduledFuture<*>? = null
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
            pendingTask?.cancel(false)
            pendingTask = null
        }
    }

    fun schedule(delayMs: Long, action: () -> Unit): CancelHandle = synchronized(lock) {
        if (retired) return CancelHandle.NO_OP
        val sessionId = sessionCounter.incrementAndGet()
        pendingTask?.cancel(false)
        val exec = executor ?: createExecutor().also { executor = it }
        val future = exec.schedule({
            val active = synchronized(lock) { sessionCounter.get() == sessionId && !retired }
            if (active) action()
        }, delayMs, TimeUnit.MILLISECONDS)
        pendingTask = future
        CancelHandle {
            synchronized(lock) {
                // 古いハンドルを取り消しても、後から予約したタスクは無効にしない。
                sessionCounter.compareAndSet(sessionId, sessionId + 1)
                future.cancel(false)
                if (pendingTask === future) pendingTask = null
            }
        }
    }

    fun shutdown() {
        synchronized(lock) {
            if (retired) return
            retired = true
            cancelPending()
            executor?.shutdownNow()
            executor = null
        }
    }

    private fun createExecutor() = ScheduledThreadPoolExecutor(1) { runnable ->
        Thread(runnable, "ProfileTools-Health").apply { isDaemon = true }
    }.apply {
        setKeepAliveTime(5L, TimeUnit.SECONDS)
        allowCoreThreadTimeOut(true)
        removeOnCancelPolicy = true
    }
}
