package net.ryuya_dev.profiletools

import android.content.SharedPreferences
import android.os.Build
import android.util.Log
import io.github.libxposed.service.XposedService
import java.io.File
import java.lang.reflect.Method
import org.luckypray.dexkit.DexKitBridge

/**
 * 機能別 DexKit 解析と RemotePreferences 永続キャッシュを管理するスキャナー。
 * SELinux 制約を守るため DexKit ネイティブ実行はモジュールアプリプロセス内でのみ行い、
 * system_server 側は保存済みキャッシュを参照して対象メソッドを解決する。
 */
internal object DexKitScanner {
    private const val TAG = "ProfileTools"
    const val PREFS_GROUP = "dexkit_feature_cache"
    const val SERVICES_JAR = "/system/framework/services.jar"
    const val FEATURE_PRIVATE_SPACE_OEM = "private_space_oem_resource"

    private const val KEY_SIGNATURE = "cache_signature"
    private const val KEY_CLASS = "feature.$FEATURE_PRIVATE_SPACE_OEM.class"
    private const val KEY_METHOD = "feature.$FEATURE_PRIVATE_SPACE_OEM.method"
    private const val KEY_PARAM0 = "feature.$FEATURE_PRIVATE_SPACE_OEM.param0"

    private const val FALLBACK_CLASS = "com.android.server.pm.UserManagerService"
    private const val FALLBACK_METHOD = "isUserTypeEnabled"
    private const val FALLBACK_PARAM0 = "com.android.server.pm.UserTypeDetails"

    @Volatile private var nativeLoaded = false

    internal data class MethodSpec(
        val className: String,
        val methodName: String,
        val param0ClassName: String,
        val fromCache: Boolean,
    )

    internal fun buildSignature(
        jarLength: Long,
        jarLastModified: Long,
        fingerprint: String,
        moduleVersion: Int,
    ): String = "$moduleVersion|$fingerprint|$jarLength|$jarLastModified"

    internal fun currentServicesSignature(
        jarPath: String = SERVICES_JAR,
        fingerprint: String = Build.FINGERPRINT ?: "",
        moduleVersion: Int = BuildConfig.VERSION_CODE,
    ): String? {
        val jar = File(jarPath).takeIf { it.isFile && it.canRead() } ?: return null
        return buildSignature(jar.length(), jar.lastModified(), fingerprint, moduleVersion)
    }

    @Synchronized
    private fun ensureNativeLoaded() {
        if (nativeLoaded) return
        System.loadLibrary("dexkit")
        nativeLoaded = true
    }

    /**
     * モジュールアプリプロセス側で services.jar を DexKit 解析し、
     * 結果を RemotePreferences に永続保存する。
     */
    fun syncSystemServerFeatures(service: XposedService) {
        val jar = File(SERVICES_JAR).takeIf { it.isFile && it.canRead() } ?: return
        val signature = buildSignature(
            jarLength = jar.length(),
            jarLastModified = jar.lastModified(),
            fingerprint = Build.FINGERPRINT ?: "",
            moduleVersion = BuildConfig.VERSION_CODE,
        )
        val prefs = runCatching { service.getRemotePreferences(PREFS_GROUP) }.getOrNull() ?: return
        if (prefs.getString(KEY_SIGNATURE, null) == signature &&
            !prefs.getString(KEY_METHOD, null).isNullOrEmpty()
        ) {
            return
        }

        val resolved = runCatching {
            ensureNativeLoaded()
            DexKitBridge.create(jar.path).use { bridge ->
                bridge.setThreadNum(2)
                scanPrivateSpaceEligibility(bridge)
            }
        }.onFailure { error ->
            Log.w(TAG, "DEXKIT_SCAN_FAILED feature=$FEATURE_PRIVATE_SPACE_OEM", error)
        }.getOrNull() ?: return

        prefs.edit()
            .putString(KEY_SIGNATURE, signature)
            .putString(KEY_CLASS, resolved.className)
            .putString(KEY_METHOD, resolved.methodName)
            .putString(KEY_PARAM0, resolved.param0ClassName)
            .apply()
        Log.i(
            TAG,
            "DEXKIT_SYNCED feature=$FEATURE_PRIVATE_SPACE_OEM " +
                "${resolved.className}.${resolved.methodName}(${resolved.param0ClassName})",
        )
    }

    private fun scanPrivateSpaceEligibility(bridge: DexKitBridge): MethodSpec? {
        val byNameAndParam = bridge.findMethod {
            searchPackages("com.android.server.pm")
            matcher {
                declaredClass(FALLBACK_CLASS)
                name = FALLBACK_METHOD
                returnType = "boolean"
                paramTypes(FALLBACK_PARAM0)
            }
        }.firstOrNull()
        if (byNameAndParam != null) {
            return MethodSpec(
                className = byNameAndParam.declaredClassName,
                methodName = byNameAndParam.name,
                param0ClassName = byNameAndParam.paramTypeNames.firstOrNull() ?: FALLBACK_PARAM0,
                fromCache = true,
            )
        }

        // メソッド名が難読化・改名された場合に備え、引数型・戻り値・文字列参照で探索する。
        val bySignature = bridge.findMethod {
            searchPackages("com.android.server.pm")
            matcher {
                declaredClass(FALLBACK_CLASS)
                returnType = "boolean"
                paramTypes(FALLBACK_PARAM0)
            }
        }.firstOrNull { candidate ->
            candidate.name.contains("Enabled", ignoreCase = true) ||
                candidate.usingStrings.any { it.contains("PRIVATE", ignoreCase = true) }
        } ?: return null

        return MethodSpec(
            className = bySignature.declaredClassName,
            methodName = bySignature.name,
            param0ClassName = bySignature.paramTypeNames.firstOrNull() ?: FALLBACK_PARAM0,
            fromCache = true,
        )
    }

    internal fun readSpecFromMap(
        values: Map<String, String?>,
        expectedSignature: String?,
    ): MethodSpec {
        val storedSignature = values[KEY_SIGNATURE]
        val className = values[KEY_CLASS]
        val methodName = values[KEY_METHOD]
        val param0 = values[KEY_PARAM0]
        if (expectedSignature != null &&
            storedSignature == expectedSignature &&
            !className.isNullOrBlank() &&
            !methodName.isNullOrBlank() &&
            !param0.isNullOrBlank()
        ) {
            return MethodSpec(className, methodName, param0, fromCache = true)
        }
        return MethodSpec(FALLBACK_CLASS, FALLBACK_METHOD, FALLBACK_PARAM0, fromCache = false)
    }

    /** system_server 側からキャッシュ済み仕様を読み出し、未同期時は既定 AOSP シンボルへフォールバックする。 */
    fun resolveEligibilityMethod(
        loader: ClassLoader,
        prefs: SharedPreferences?,
    ): Method {
        val expectedSignature = currentServicesSignature()
        val values = if (prefs != null) {
            mapOf(
                KEY_SIGNATURE to runCatching { prefs.getString(KEY_SIGNATURE, null) }.getOrNull(),
                KEY_CLASS to runCatching { prefs.getString(KEY_CLASS, null) }.getOrNull(),
                KEY_METHOD to runCatching { prefs.getString(KEY_METHOD, null) }.getOrNull(),
                KEY_PARAM0 to runCatching { prefs.getString(KEY_PARAM0, null) }.getOrNull(),
            )
        } else {
            emptyMap()
        }
        val spec = readSpecFromMap(values, expectedSignature)
        return runCatching {
            val clazz = loader.loadClass(spec.className)
            val param0 = loader.loadClass(spec.param0ClassName)
            clazz.getDeclaredMethod(spec.methodName, param0)
        }.getOrElse {
            val fallbackClass = loader.loadClass(FALLBACK_CLASS)
            val fallbackParam = loader.loadClass(FALLBACK_PARAM0)
            fallbackClass.getDeclaredMethod(FALLBACK_METHOD, fallbackParam)
        }
    }
}
