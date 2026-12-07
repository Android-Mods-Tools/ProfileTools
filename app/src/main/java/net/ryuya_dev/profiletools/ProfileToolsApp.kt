package net.ryuya_dev.profiletools

import android.app.Application
import android.os.ParcelFileDescriptor
import com.google.android.material.color.DynamicColors
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper

internal const val OEM_PRIVATE_BOOLEAN = "zz_moto_config_private_space_enabled"
internal const val OVERRIDE_FILE = "private-space-oem"

class ProfileToolsApp : Application() {
    internal val profiles by lazy { ProfileState(this) }
    @Volatile private var service: XposedService? = null

    override fun onCreate() {
        super.onCreate()
        DynamicColors.applyToActivitiesIfAvailable(this)
        XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
            override fun onServiceBind(bound: XposedService) {
                service = bound
                ProfileState.commands.execute {
                    if (service === bound) {
                        setOemOverride(profiles.wantsPrivate())
                        DexKitScanner.syncSystemServerFeatures(bound)
                    }
                }
            }

            override fun onServiceDied(dead: XposedService) {
                if (service === dead) service = null
            }
        })
    }

    internal fun setOemOverride(enabled: Boolean): Boolean {
        val bound = service ?: return false
        return runCatching {
            ParcelFileDescriptor.AutoCloseOutputStream(bound.openRemoteFile(OVERRIDE_FILE)).use { out ->
                out.write(if (enabled) 1 else 0)
            }
            true
        }.getOrDefault(false)
    }

    /** RemotePreferences のリセットエポックを更新し、system_server のクラッシュ保護ブロックを解除する。 */
    internal fun resetCrashGuard(): Boolean {
        val bound = service ?: return false
        return runCatching {
            val prefs = bound.getRemotePreferences(DexKitScanner.PREFS_GROUP)
            val nextEpoch = maxOf(
                System.currentTimeMillis(),
                prefs.getLong(CrashGuard.GUARD_RESET_EPOCH_KEY, 0L) + 1L,
            )
            prefs.edit().putLong(CrashGuard.GUARD_RESET_EPOCH_KEY, nextEpoch).commit()
        }.getOrDefault(false)
    }
}
