package net.ryuya_dev.profiletools

import android.content.res.Resources
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.util.TypedValue
import dev.ryuya.xposedkit.InlineDeoptimizer
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** オプションの OEM リソースのみを上書きする。その他の利用可否判定は UserManager 本体に委ねる。 */
class ProfileHook : XposedModule() {
    private var systemLoader: ClassLoader? = null
    @Volatile private var enabled = false
    @Volatile private var nextReadAt = 0L

    private val timerLock = Any()
    private val sessionCounter = AtomicLong(0L)
    private var pendingHealthCheck: ScheduledFuture<*>? = null
    private val healthScheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "ProfileTools-Health").apply { isDaemon = true }
    }

    override fun onSystemServerStarting(param: SystemServerStartingParam) {
        install(param.classLoader)
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean {
        val loader = systemLoader ?: return false
        val cancelTimer = Runnable { cancelPendingHealthTimer() }
        param.setSavedInstanceState(arrayOf<Any?>(loader, cancelTimer))
        return true
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        if (!param.isSystemServer) return
        val state = param.savedInstanceState
        val stateArray = state as? Array<*>
        // 旧インスタンスで待機中の遅延 markHealthy タスクを確実にキャンセルする。
        (stateArray?.getOrNull(1) as? Runnable)?.run()
        val loader = when (state) {
            is Array<*> -> state.getOrNull(0) as? ClassLoader
            is ClassLoader -> state
            else -> null
        } ?: return
        if (install(loader)) param.oldHookHandles.forEach { it.unhook() }
    }

    private fun install(loader: ClassLoader): Boolean {
        cancelPendingHealthTimer()
        val sessionId = sessionCounter.incrementAndGet()
        systemLoader = loader
        val prefs = runCatching { getRemotePreferences(DexKitScanner.PREFS_GROUP) }.getOrNull()
        val resetEpoch = runCatching { prefs?.getLong(CrashGuard.GUARD_RESET_EPOCH_KEY, 0L) ?: 0L }.getOrDefault(0L)
        if (!CrashGuard.beginAttempt(resetEpoch = resetEpoch)) return false
        return runCatching {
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
            hook(getBoolean).setId("private-space-oem-resource")
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    if (chain.getArg(0) == resourceId && overrideEnabled()) true else chain.proceed()
                }
            // system_server 起動安定後にのみ markHealthy() を記録し、起動中クラッシュを確実に検知する。
            scheduleHealthCheck(sessionId, resetEpoch)
            Log.i(
                TAG,
                "Framework resource override ready for $OEM_PRIVATE_BOOLEAN via ${eligibility.name} " +
                    "(healthy check in ${HEALTHY_DELAY_SECONDS}s)",
            )
            true
        }.getOrElse {
            Log.w(TAG, "Could not register the framework resource override", it)
            false
        }
    }

    private fun scheduleHealthCheck(sessionId: Long, resetEpoch: Long) {
        synchronized(timerLock) {
            pendingHealthCheck?.cancel(false)
            pendingHealthCheck = healthScheduler.schedule({
                if (sessionCounter.get() != sessionId) return@schedule
                CrashGuard.markHealthy(resetEpoch = resetEpoch)
                Log.i(TAG, "CrashGuard marked healthy after ${HEALTHY_DELAY_SECONDS}s stability window")
            }, HEALTHY_DELAY_SECONDS, TimeUnit.SECONDS)
        }
    }

    private fun cancelPendingHealthTimer() {
        synchronized(timerLock) {
            pendingHealthCheck?.cancel(false)
            pendingHealthCheck = null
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

    private companion object {
        const val TAG = "ProfileTools"
        const val HEALTHY_DELAY_SECONDS = 50L
    }
}
