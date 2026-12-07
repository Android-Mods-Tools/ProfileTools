package net.ryuya_dev.profiletools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** ProfileTools のクラッシュガードおよび DexKit キャッシュ仕様を検証する単体テスト。 */
class CrashGuardAndDexSpecTest {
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
    fun dexKitScannerReadsMatchingCacheAndFallsBackOnMismatch() {
        val signature = DexKitScanner.buildSignature(
            jarLength = 12345L,
            jarLastModified = 67890L,
            fingerprint = "fp-1",
            moduleVersion = 10,
        )
        val cached = DexKitScanner.readSpecFromMap(
            values = mapOf(
                "cache_signature" to signature,
                "feature.${DexKitScanner.FEATURE_PRIVATE_SPACE_OEM}.class" to "com.android.server.pm.UserManagerService",
                "feature.${DexKitScanner.FEATURE_PRIVATE_SPACE_OEM}.method" to "isUserTypeEnabledOem",
                "feature.${DexKitScanner.FEATURE_PRIVATE_SPACE_OEM}.param0" to "com.android.server.pm.UserTypeDetails",
            ),
            expectedSignature = signature,
        )
        assertTrue(cached.fromCache)
        assertEquals("isUserTypeEnabledOem", cached.methodName)

        val fallback = DexKitScanner.readSpecFromMap(
            values = mapOf(
                "cache_signature" to "stale-signature",
                "feature.${DexKitScanner.FEATURE_PRIVATE_SPACE_OEM}.class" to "com.android.server.pm.UserManagerService",
                "feature.${DexKitScanner.FEATURE_PRIVATE_SPACE_OEM}.method" to "isUserTypeEnabledOem",
                "feature.${DexKitScanner.FEATURE_PRIVATE_SPACE_OEM}.param0" to "com.android.server.pm.UserTypeDetails",
            ),
            expectedSignature = signature,
        )
        assertFalse(fallback.fromCache)
        assertEquals("isUserTypeEnabled", fallback.methodName)
    }
}
