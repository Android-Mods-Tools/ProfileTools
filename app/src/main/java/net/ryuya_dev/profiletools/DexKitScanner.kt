package net.ryuya_dev.profiletools

import android.content.SharedPreferences
import android.content.res.Resources
import android.os.Build
import android.util.TypedValue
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
    internal const val SCHEMA_VERSION = 1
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

    /** DexKit 探索候補メソッドのテスト可能な表現。 */
    internal data class MethodCandidate(
        val declaredClassName: String,
        val name: String,
        val param0ClassName: String?,
        val usingStrings: List<String>,
    )

    internal fun buildSignature(
        jarLength: Long,
        jarLastModified: Long,
        fingerprint: String,
        moduleVersion: Int,
        schemaVersion: Int = SCHEMA_VERSION,
    ): String = "s$schemaVersion|$moduleVersion|$fingerprint|$jarLength|$jarLastModified"

    internal fun currentServicesSignature(
        jarPath: String = SERVICES_JAR,
        fingerprint: String = runCatching { Build.FINGERPRINT ?: "" }.getOrDefault(""),
        moduleVersion: Int = BuildConfig.VERSION_CODE,
        schemaVersion: Int = SCHEMA_VERSION,
    ): String? {
        val jar = File(jarPath).takeIf { it.isFile && it.canRead() } ?: return null
        return buildSignature(jar.length(), jar.lastModified(), fingerprint, moduleVersion, schemaVersion)
    }

    /** 標準値が偽の対象リソースがあるときだけ解析とフックを行う。 */
    fun requiredOemResource(): Int = runCatching {
        val resources = Resources.getSystem()
        val id = resources.getIdentifier(OEM_PRIVATE_BOOLEAN, "bool", "android")
        if (id == 0) return 0
        val value = TypedValue()
        resources.getValue(id, value, true)
        if (value.type == TypedValue.TYPE_INT_BOOLEAN && value.data == 0) id else 0
    }.getOrDefault(0)

    @Synchronized
    private fun ensureNativeLoaded() {
        if (nativeLoaded) return
        System.loadLibrary("dexkit")
        nativeLoaded = true
    }

    /**
     * モジュールアプリプロセス側で services.jar を DexKit 解析し、
     * 結果を RemotePreferences へ同期 commit() で永続保存する。
     */
    fun syncSystemServerFeatures(service: XposedService, isCurrent: () -> Boolean) {
        if (!isCurrent() || requiredOemResource() == 0) return
        val jar = File(SERVICES_JAR).takeIf { it.isFile && it.canRead() } ?: return
        val signature = buildSignature(
            jarLength = jar.length(),
            jarLastModified = jar.lastModified(),
            fingerprint = runCatching { Build.FINGERPRINT ?: "" }.getOrDefault(""),
            moduleVersion = BuildConfig.VERSION_CODE,
            schemaVersion = SCHEMA_VERSION,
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
            runCatching { Log.w(TAG, "DEXKIT_SCAN_FAILED feature=$FEATURE_PRIVATE_SPACE_OEM", error) }
        }.getOrNull() ?: return

        if (!isCurrent()) return
        val committed = saveSpecToPrefs(prefs, signature, resolved)
        if (!committed) {
            runCatching { Log.w(TAG, "DEXKIT_CACHE_COMMIT_FAILED feature=$FEATURE_PRIVATE_SPACE_OEM") }
            return
        }
        runCatching {
            Log.i(
                TAG,
                "DEXKIT_SYNCED feature=$FEATURE_PRIVATE_SPACE_OEM " +
                    "${resolved.className}.${resolved.methodName}(${resolved.param0ClassName})",
            )
        }
    }

    /** RemotePreferences へキャッシュ仕様を同期 commit() で保存する。 */
    internal fun saveSpecToPrefs(
        prefs: SharedPreferences,
        signature: String,
        spec: MethodSpec,
    ): Boolean = runCatching {
        prefs.edit()
            .putString(KEY_SIGNATURE, signature)
            .putString(KEY_CLASS, spec.className)
            .putString(KEY_METHOD, spec.methodName)
            .putString(KEY_PARAM0, spec.param0ClassName)
            .commit()
    }.getOrDefault(false)

    /**
     * フォールバック探索の候補群から条件に一意一致するメソッドのみを選出する。
     * 複数候補に一致した場合は誤 deoptimize() を防ぐため null を返す。
     */
    internal fun selectUniqueEligibilityCandidate(candidates: List<MethodCandidate>): MethodSpec? {
        val matched = candidates.filter { candidate ->
            candidate.name.contains("Enabled", ignoreCase = true) ||
                candidate.usingStrings.any { it.contains("PRIVATE", ignoreCase = true) }
        }.singleOrNull() ?: return null
        return MethodSpec(
            className = matched.declaredClassName,
            methodName = matched.name,
            param0ClassName = matched.param0ClassName ?: FALLBACK_PARAM0,
            fromCache = true,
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
        }.singleOrNull()
        if (byNameAndParam != null) {
            return MethodSpec(
                className = byNameAndParam.declaredClassName,
                methodName = byNameAndParam.name,
                param0ClassName = byNameAndParam.paramTypeNames.firstOrNull() ?: FALLBACK_PARAM0,
                fromCache = true,
            )
        }

        // メソッド名が難読化・改名された場合に備え、引数型・戻り値・文字列参照で一意探索する。
        val candidates = bridge.findMethod {
            searchPackages("com.android.server.pm")
            matcher {
                declaredClass(FALLBACK_CLASS)
                returnType = "boolean"
                paramTypes(FALLBACK_PARAM0)
            }
        }.map { candidate ->
            MethodCandidate(
                declaredClassName = candidate.declaredClassName,
                name = candidate.name,
                param0ClassName = candidate.paramTypeNames.firstOrNull(),
                usingStrings = candidate.usingStrings,
            )
        }
        return selectUniqueEligibilityCandidate(candidates)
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
