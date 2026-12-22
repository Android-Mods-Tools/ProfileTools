package net.ryuya_dev.profiletools

import android.content.SharedPreferences
import dev.ryuya.xposedkit.CrashGuardPolicy
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** ProfileTools のクラッシュガードおよび DexKit キャッシュ仕様を検証する単体テスト。 */
class CrashGuardAndDexSpecTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    /** commit/apply 呼び出し回数を記録するテスト用 SharedPreferences。 */
    private class MemoryPrefs : SharedPreferences {
        val data = LinkedHashMap<String, Any?>()
        var commitCount = 0
        var applyCount = 0

        override fun getAll(): MutableMap<String, *> = data
        override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = LinkedHashMap<String, Any?>()
            override fun putString(key: String?, value: String?) = apply { pending[key!!] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = this
            override fun putInt(key: String?, value: Int) = apply { pending[key!!] = value }
            override fun putLong(key: String?, value: Long) = apply { pending[key!!] = value }
            override fun putFloat(key: String?, value: Float) = apply { pending[key!!] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { pending[key!!] = value }
            override fun remove(key: String?) = apply { pending[key!!] = null }
            override fun clear() = apply { data.clear() }
            override fun commit(): Boolean {
                commitCount++
                for ((k, v) in pending) if (v == null) data.remove(k) else data[k] = v
                return true
            }

            override fun apply() {
                applyCount++
                for ((k, v) in pending) if (v == null) data.remove(k) else data[k] = v
            }
        }

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    }

    @Test
    fun crashGuardBlocksAfterMaxStrikesAndResetsOnVersionChange() {
        var state = CrashGuard.State()
        repeat(CrashGuard.MAX_STRIKES) {
            val (allowed, next) = CrashGuard.evaluateBegin(state, moduleVersion = 10, fingerprint = "fp-1")
            assertTrue(allowed)
            state = next
        }
        val (blocked, blockedState) = CrashGuard.evaluateBegin(state, moduleVersion = 10, fingerprint = "fp-1")
        assertFalse(blocked)
        assertTrue(blockedState.disabled)

        val (afterUpgrade, upgradedState) = CrashGuard.evaluateBegin(
            blockedState,
            moduleVersion = 11,
            fingerprint = "fp-1",
        )
        assertTrue(afterUpgrade)
        assertEquals(1, upgradedState.strikes)
        assertFalse(upgradedState.disabled)

        val (afterOsUpdate, osUpdatedState) = CrashGuard.evaluateBegin(
            blockedState,
            moduleVersion = 10,
            fingerprint = "fp-2",
        )
        assertTrue(afterOsUpdate)
        assertEquals(1, osUpdatedState.strikes)
    }

    @Test
    fun crashGuardKeepsOriginalWindowAcrossWrites() {
        val file = tempFolder.newFile()
        val start = 1_000L
        val end = start + CrashGuardPolicy.DEFAULT_STRIKE_WINDOW_MS
        val first = CrashGuard.evaluateBegin(CrashGuard.State(), 11, "fp-1", nowMs = start).second
        val second = CrashGuard.evaluateBegin(first, 11, "fp-1", nowMs = end).second
        assertEquals(2, second.strikes)
        assertTrue(CrashGuard.writeState(file, second))

        val restored = CrashGuard.readState(file)
        assertEquals(second, restored)
        assertEquals(start, restored.windowStartAtMs)
        assertEquals(end, restored.lastAttemptAtMs)

        // 最後の試行からは 1 ミリ秒でも、最初の試行からの時間窓を過ぎれば数え直す。
        val (allowed, restarted) = CrashGuard.evaluateBegin(restored, 11, "fp-1", nowMs = end + 1L)
        assertTrue(allowed)
        assertEquals(1, restarted.strikes)
        assertEquals(end + 1L, restarted.windowStartAtMs)
    }

    @Test
    fun crashGuardMarkHealthyClearsStrikes() {
        val healthy = CrashGuard.evaluateHealthy(moduleVersion = 10, fingerprint = "fp-1")
        assertEquals(0, healthy.strikes)
        assertFalse(healthy.disabled)
    }

    @Test
    fun crashGuardResetsWhenGuiEpochAdvances() {
        val blocked = CrashGuard.State(
            moduleVersion = 10,
            fingerprint = "fp-1",
            strikes = CrashGuard.MAX_STRIKES,
            disabled = true,
            resetEpoch = 100L,
        )
        val (stillBlocked, _) = CrashGuard.evaluateBegin(
            blocked,
            moduleVersion = 10,
            fingerprint = "fp-1",
            resetEpoch = 100L,
        )
        assertFalse(stillBlocked)

        val (afterReset, resetState) = CrashGuard.evaluateBegin(
            blocked,
            moduleVersion = 10,
            fingerprint = "fp-1",
            resetEpoch = 200L,
        )
        assertTrue(afterReset)
        assertEquals(1, resetState.strikes)
        assertFalse(resetState.disabled)
        assertEquals(200L, resetState.resetEpoch)
    }

    @Test
    fun crashGuardPersistsAtomicallyAndLogsWriteErrors() {
        val dir = tempFolder.newFolder("system_guard")
        val guardFile = File(dir, "profiletools_crash_guard.properties")
        val warnings = mutableListOf<String>()
        val logger: (String, Throwable?) -> Unit = { message, _ -> warnings += message }

        assertTrue(CrashGuard.beginAttempt(guardFile, moduleVersion = 11, fingerprint = "fp:16:test", warnLogger = logger))
        assertEquals(1, CrashGuard.readState(guardFile, logger).strikes)
        assertTrue(CrashGuard.markHealthy(guardFile, moduleVersion = 11, fingerprint = "fp:16:test", warnLogger = logger))
        assertEquals(0, CrashGuard.readState(guardFile, logger).strikes)
        assertTrue(warnings.isEmpty())

        // 書込不能パス（親が通常ファイル）に対して書込エラーが黙殺されずログ記録されることを検証
        val blockingFile = tempFolder.newFile("not_a_directory")
        val invalidTarget = File(blockingFile, "guard.properties")
        assertFalse(CrashGuard.writeState(invalidTarget, CrashGuard.State(moduleVersion = 11), logger))
        assertTrue(warnings.isNotEmpty())

        // 保存できない場合も起動は許可し、正常起動の記録は失敗として返す。
        assertTrue(CrashGuard.beginAttempt(invalidTarget, 11, "fp:16:test", warnLogger = logger))
        assertFalse(CrashGuard.markHealthy(invalidTarget, 11, "fp:16:test", warnLogger = logger))
    }

    @Test
    fun crashGuardUiStatusParsesEscapedPropertiesAndDetectsBlockedOrResetPending() {
        val dir = tempFolder.newFolder("report_guard")
        val guardFile = File(dir, "profiletools_crash_guard.properties")
        val fingerprint = "motorola/fogo/fogo:16/BP2A.250605/12345:user/release-keys"
        assertTrue(
            CrashGuard.writeState(
                guardFile,
                CrashGuard.State(
                    moduleVersion = 11,
                    fingerprint = fingerprint,
                    strikes = CrashGuard.MAX_STRIKES,
                    disabled = true,
                    resetEpoch = 1000L,
                ),
            ),
        )

        // profiles.sh が出力するのと同じ形式で生行を収集
        val reportFields = LinkedHashMap<String, String>()
        reportFields["guard_checked"] = "true"
        reportFields["guard_present"] = "true"
        guardFile.readLines().forEach { line ->
            if (line.isBlank() || line.startsWith("#")) return@forEach
            val idx = line.indexOf('=')
            if (idx > 0) {
                reportFields["guard_prop_${line.substring(0, idx)}"] = line.substring(idx + 1)
            }
        }

        // 未確認時は UNKNOWN
        assertEquals(
            CrashGuard.UiStatus.UNKNOWN,
            CrashGuard.evaluateUiStatus(emptyMap(), currentModuleVersion = 11, currentFingerprint = fingerprint).status,
        )
        // ファイル未作成時は HEALTHY
        assertEquals(
            CrashGuard.UiStatus.HEALTHY,
            CrashGuard.evaluateUiStatus(
                mapOf("guard_checked" to "true", "guard_present" to "false"),
                currentModuleVersion = 11,
                currentFingerprint = fingerprint,
            ).status,
        )
        // コロンを含む指紋が正しく復元され、ブロック中として判定される
        assertEquals(
            CrashGuard.UiStatus.BLOCKED,
            CrashGuard.evaluateUiStatus(
                reportFields,
                currentModuleVersion = 11,
                currentFingerprint = fingerprint,
                remoteResetEpoch = 1000L,
            ).status,
        )
        // GUI でリセットエポックが進めば RESET_PENDING へ遷移する
        assertEquals(
            CrashGuard.UiStatus.RESET_PENDING,
            CrashGuard.evaluateUiStatus(
                reportFields,
                currentModuleVersion = 11,
                currentFingerprint = fingerprint,
                remoteResetEpoch = 2000L,
            ).status,
        )
        // モジュール更新でも RESET_PENDING へ遷移する
        assertEquals(
            CrashGuard.UiStatus.RESET_PENDING,
            CrashGuard.evaluateUiStatus(
                reportFields,
                currentModuleVersion = 12,
                currentFingerprint = fingerprint,
                remoteResetEpoch = 1000L,
            ).status,
        )
    }

    @Test
    fun dexKitScannerRejectsAmbiguousFallbackCandidatesWithSingleOrNull() {
        val candidateA = DexKitScanner.MethodCandidate(
            declaredClassName = "com.android.server.pm.UserManagerService",
            name = "isUserTypeEnabledOem",
            param0ClassName = "com.android.server.pm.UserTypeDetails",
            usingStrings = emptyList(),
        )
        val candidateB = DexKitScanner.MethodCandidate(
            declaredClassName = "com.android.server.pm.UserManagerService",
            name = "isPrivateProfileEnabled",
            param0ClassName = "com.android.server.pm.UserTypeDetails",
            usingStrings = listOf("PRIVATE_SPACE"),
        )
        val unrelated = DexKitScanner.MethodCandidate(
            declaredClassName = "com.android.server.pm.UserManagerService",
            name = "dumpUserType",
            param0ClassName = "com.android.server.pm.UserTypeDetails",
            usingStrings = listOf("DUMP"),
        )

        // 一意ヒット時のみ採用される
        val unique = DexKitScanner.selectUniqueEligibilityCandidate(listOf(candidateA, unrelated))
        assertNotNull(unique)
        assertEquals("isUserTypeEnabledOem", unique!!.methodName)

        // 複数候補に一致する場合は誤 deoptimize() を防ぐため null を返す
        val ambiguous = DexKitScanner.selectUniqueEligibilityCandidate(listOf(candidateA, candidateB, unrelated))
        assertNull(ambiguous)

        // 一致ゼロでも null
        assertNull(DexKitScanner.selectUniqueEligibilityCandidate(listOf(unrelated)))
    }

    @Test
    fun dexKitScannerIncludesSchemaVersionAndCommitsSynchronously() {
        val sigV1 = DexKitScanner.buildSignature(
            jarLength = 12345L,
            jarLastModified = 67890L,
            fingerprint = "fp-1",
            moduleVersion = 10,
            schemaVersion = 1,
        )
        val sigV2 = DexKitScanner.buildSignature(
            jarLength = 12345L,
            jarLastModified = 67890L,
            fingerprint = "fp-1",
            moduleVersion = 10,
            schemaVersion = 2,
        )
        assertTrue(sigV1.startsWith("s1|"))
        assertNotEquals(sigV1, sigV2)

        val prefs = MemoryPrefs()
        val spec = DexKitScanner.MethodSpec(
            className = "com.android.server.pm.UserManagerService",
            methodName = "isUserTypeEnabledOem",
            param0ClassName = "com.android.server.pm.UserTypeDetails",
            fromCache = true,
        )
        assertTrue(DexKitScanner.saveSpecToPrefs(prefs, sigV1, spec))
        assertEquals(1, prefs.commitCount)
        assertEquals(0, prefs.applyCount)

        val cached = DexKitScanner.readSpecFromMap(
            values = prefs.data.mapValues { it.value as? String },
            expectedSignature = sigV1,
        )
        assertTrue(cached.fromCache)
        assertEquals("isUserTypeEnabledOem", cached.methodName)

        // スキーマバージョン変化時はキャッシュミスとなり既定へフォールバックする
        val schemaMismatch = DexKitScanner.readSpecFromMap(
            values = prefs.data.mapValues { it.value as? String },
            expectedSignature = sigV2,
        )
        assertFalse(schemaMismatch.fromCache)
        assertEquals("isUserTypeEnabled", schemaMismatch.methodName)
    }
}
