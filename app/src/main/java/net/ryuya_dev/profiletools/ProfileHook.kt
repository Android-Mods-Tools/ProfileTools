package net.ryuya_dev.profiletools

import android.content.res.Resources
import android.os.SystemClock
import android.os.ParcelFileDescriptor
import android.util.Log
import android.util.TypedValue
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam

/** オプションの OEM リソースのみを上書きする。その他の利用可否判定は UserManager 本体に委ねる。 */
class ProfileHook : XposedModule() {
    private var systemLoader: ClassLoader? = null
    @Volatile private var enabled = false
    @Volatile private var nextReadAt = 0L

    override fun onSystemServerStarting(param: SystemServerStartingParam) {
        install(param.classLoader)
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean {
        val loader = systemLoader ?: return false
        param.setSavedInstanceState(loader)
        return true
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        if (!param.isSystemServer) return
        val loader = param.savedInstanceState as? ClassLoader ?: return
        if (install(loader)) param.oldHookHandles.forEach { it.unhook() }
    }

    private fun install(loader: ClassLoader): Boolean {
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
            deoptimize(eligibility)
            val getBoolean = Resources::class.java.getDeclaredMethod("getBoolean", Int::class.javaPrimitiveType)
            hook(getBoolean).setId("private-space-oem-resource")
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    if (chain.getArg(0) == resourceId && overrideEnabled()) true else chain.proceed()
                }
            CrashGuard.markHealthy(resetEpoch = resetEpoch)
            Log.i(TAG, "Framework resource override ready for $OEM_PRIVATE_BOOLEAN via ${eligibility.name}")
            true
        }.getOrElse {
            Log.w(TAG, "Could not register the framework resource override", it)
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

    private companion object {
        const val TAG = "ProfileTools"
    }
}
